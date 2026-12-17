"""Replay archived final suggestions through the current rules, using only a loopback stub."""
import argparse
import hashlib
from http.server import BaseHTTPRequestHandler, HTTPServer
from itertools import permutations
import json
from pathlib import Path
import subprocess
from threading import Thread
import unicodedata
import xml.etree.ElementTree as ET

from demo import BASE, ROOT
from evaluate_grouped_duplicates import LABELS, inputs, source_digest
import score_grouped_duplicates as scoring

ARCHIVES = {
    1: (scoring.SAMPLES.with_name("report-duplicate-groups-2026-12-16.json"),
        "42654d7fe86ac11b47879275e87cca0a940d163b78858baf9dcbc34a2bebd53c"),
    2: (scoring.SAMPLES.with_name("report-duplicate-groups-2026-12-16-r2.json"),
        "0babe25344795d72816fbd4d2420beccc2332f021e7d3ff126591b219260b366"),
}
FOCUS = (scoring.SAMPLES.with_name("report-duplicate-groups-2026-12-16-focus4.json"),
         "a475bb67ec4f9c815ab9987d82bde564cc4bd581019815304cbc9b6c76af64c4")


def responses(planned, archived):
    replies = []
    for group in planned:
        ids = [c["id"] for c in group["candidates"]]
        previous = archived[group["id"]]
        if previous["retrieved"] != ids:
            raise ValueError("候选顺序有变化，不能映射旧下标")
        # No raw provider text was saved. Only reconstruct the final list of matches.
        reply = [{"candidate": ids.index(k), "reason": "SAME_FIXTURE"} for k in previous["matches"]]
        replies.append(reply if previous["status"] == "OK" else None)
    return replies


def classpath():
    backend = ROOT / "backend"
    subprocess.run(["./mvnw", "-o", "-B", "-ntp", "-q", "-Dtest=AiPropertiesTest", "test"],
                   cwd=backend, env=BASE, check=True)
    report = backend / "target/surefire-reports/TEST-com.fixhere.config.AiPropertiesTest.xml"
    return ET.parse(report).find("./properties/property[@name='java.class.path']").get("value")


def replay(planned, archived, cp):
    replies = responses(planned, archived)
    seen = []

    class Gateway(BaseHTTPRequestHandler):
        def log_message(self, *_):
            pass

        def do_POST(self):
            if len(seen) >= len(planned):
                self.send_error(400)
                return
            row = planned[len(seen)]
            body = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
            request = json.loads(body["messages"][1]["content"])
            report = {"description": unicodedata.normalize("NFKC", row["description"]),
                      "locationText": unicodedata.normalize("NFKC", row["location"])}
            if (self.path != "/v1/chat/completions" or self.headers.get("Authorization") != "Bearer mock"
                    or set(request) != {"report", "candidates"} or request["report"] != report
                    or len(request["candidates"]) != len(row["candidates"])
                    or any(set(c) != {"description", "locationText"} for c in request["candidates"])):
                self.send_error(400)
                return
            reply = replies[len(seen)]
            seen.append(row["id"])
            if reply is None:
                # Exercise the unavailable path immediately. Keep the original status for scoring.
                self.send_error(503)
                return
            answer = json.dumps({"matches": reply})
            data = json.dumps({"choices": [{"message": {"content": answer}}]}).encode()
            self.send_response(200)
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

    with HTTPServer(("127.0.0.1", 0), Gateway) as server:
        thread = Thread(target=server.serve_forever, args=(0.05,), daemon=True)
        thread.start()
        try:
            raw = subprocess.run(["java", "-cp", cp, "com.fixhere.tickets.GroupedDuplicateEvaluation",
                                  "--loopback", str(server.server_port)], env=BASE, cwd=ROOT / "backend",
                                 input=json.dumps(planned).encode(), capture_output=True, timeout=60, check=True)
        finally:
            server.shutdown()
            thread.join()
    if seen != [g["id"] for g in planned]:
        raise ValueError("模拟请求次数不符")
    results = {}
    for group, line in zip(planned, raw.stdout.splitlines(), strict=True):
        row = json.loads(line)
        key = group["id"]
        previous = archived[key]
        expected = "OK" if previous["status"] == "OK" else "HTTP_503"
        if (row["id"] != key or row["retrieved"] != previous["retrieved"] or row["status"] != expected
                or expected != "OK" and row["matches"]):
            raise ValueError(f"{key} 回放状态或顺序异常")
        results[key] = dict(status=previous["status"], retrieved=row["retrieved"], matches=row["matches"])
    return results


def selections(archived):
    # At most three candidates per frozen group. Include empty, partial, full and reversed replies.
    cases = {}
    for key, row in archived.items():
        ids = row["retrieved"]
        if row["status"] == "OK":
            cases[key] = [list(p) for n in range(len(ids) + 1) for p in permutations(ids, n)]
    for i in range(max(map(len, cases.values()))):
        yield {k: options[i] for k, options in cases.items() if i < len(options)}


def check_orders(planned, archived, groups, labels, cp):
    tested = 0
    for saved in selections(archived):
        changed = {k: dict(v, matches=saved.get(k, v["matches"])) for k, v in archived.items()}
        results = replay(planned, changed, cp)
        # Scoring checks membership and duplicate IDs. No labels enter the simulated replies.
        scoring.evaluate(groups, labels, results)
        for key, chosen in saved.items():
            retrieved, final = results[key]["retrieved"], results[key]["matches"]
            ordered = chosen + [k for k in retrieved if k not in chosen]
            if final != [k for k in ordered if k in final]:
                raise ValueError(f"{key} 未保持返回顺序或补充顺序")
            for k in retrieved:
                if labels[k] != "?" and (k in final) != (labels[k] == "1"):
                    raise ValueError(f"{key} 模拟返回 {chosen} 时 {k} 与已知标签不符")
            tested += 1
    print(f"有效组共 {tested} 种有序返回组合通过，无法判定项不计对错。")


def main():
    parser = argparse.ArgumentParser(description=__doc__, allow_abbrev=False)
    source_group = parser.add_mutually_exclusive_group()
    source_group.add_argument("--round", type=int, choices=ARCHIVES, default=1, help="选择已归档的实测轮次，默认第一轮")
    source_group.add_argument("--focus", action="store_true", help="只回放四组校内复测的归档结果")
    parser.add_argument("--output", type=Path, help="另存离线结果，不覆盖已有文件")
    parser.add_argument("--check-orders", nargs="*", metavar="GROUP", help="枚举指定组的所有有序选择，省略组号时检查全部有效组")
    args = parser.parse_args()
    if args.output and args.output.exists():
        parser.error("输出文件已存在")
    archive, fingerprint = FOCUS if args.focus else ARCHIVES[args.round]
    raw = archive.read_bytes()
    if hashlib.sha256(raw).hexdigest() != fingerprint:
        raise ValueError("归档结果指纹不符")
    data = json.loads(raw)
    groups, _, digest = scoring.load_groups()
    if digest != data["samples_sha256"] or hashlib.sha256(LABELS.read_bytes()).hexdigest() != data["labels_csv_sha256"]:
        raise ValueError("请使用本轮冻结样本和标注")
    labels = scoring.read_labels(LABELS, set().union(*groups.values()), digest)
    if args.focus:
        groups, labels = scoring.selected_cases(groups, labels, data["selected_groups"])
    before = data["groups"]
    source = source_digest()
    planned = [g for g in inputs() if g["id"] in groups]
    if args.check_orders is not None:
        available = sorted(k for k in groups if before[k]["status"] == "OK")
        orders = args.check_orders or available
        if orders != [k for k in available if k in orders]:
            parser.error("请按组号升序选择有有效返回的组，不能重复")
        subset, truth = scoring.selected_cases(groups, labels, orders)
    cp = classpath()
    results = replay(planned, before, cp)
    print("仅回放已归档的提示，不调用模型。", *groups)
    for title, values in [("原始实测", before), ("离线回放", results)]:
        counts, errors, unavailable = scoring.evaluate(groups, labels, values)
        print(title, "判对", scoring.ratio(*counts["正确率"]), "有效覆盖", scoring.ratio(*counts["有效判定覆盖率"]),
              "不可用组", *unavailable)
        for kind in ("误报", "漏报"):
            print(kind, len(errors[kind]), *errors[kind])
    for key in sorted(groups):
        if results[key]["matches"] != before[key]["matches"]:
            print(key, before[key]["matches"], "→", results[key]["matches"])
    if args.check_orders is not None:
        print("枚举组", *subset)
        check_orders([g for g in planned if g["id"] in subset], {k: before[k] for k in subset}, subset, truth, cp)
    if source != source_digest() or data["labels_csv_sha256"] != hashlib.sha256(LABELS.read_bytes()).hexdigest():
        raise ValueError("回放期间源码或标注有变，停止写入")
    if args.output:
        record = dict(mode="mock", replay_of_sha256=fingerprint, samples_sha256=digest,
                      labels_csv_sha256=data["labels_csv_sha256"], source_sha256=source,
                      replay_sha256=hashlib.sha256(Path(__file__).read_bytes()).hexdigest(), groups=results)
        if args.focus:
            record["selected_groups"] = data["selected_groups"]
        with args.output.open("x", encoding="utf-8") as target:
            print(json.dumps(record, ensure_ascii=False, indent=2), file=target)


if __name__ == "__main__":
    main()
