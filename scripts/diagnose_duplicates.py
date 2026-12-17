"""Paired, label-free input to the test-only grouped runner. No credentials outside explicit live mode."""
import argparse
from datetime import datetime
import hashlib
from http.server import BaseHTTPRequestHandler, HTTPServer
import json
import os
from pathlib import Path
import subprocess
import tempfile
import threading
import xml.etree.ElementTree as ET

from demo import BASE, ROOT
from evaluate_grouped_duplicates import source_digest

INPUTS = {"统一输入.json": "5c387529a5aa98ca2f891b54b525fd0199f118f5ac76fb3722073c381b4b1dd6",
          "历史提示.json": "a672f727ac196fcedd4c5782a2d0d9e116271e0097829fef4a0bdb8579ef9d6b",
          "人工标签.json": "1faa1d20ffcc71d955e4bd6d8d54d5f2c7e29f1634e23e5bcf478713c9f6a34d"}
MODEL = "DeepSeek-V4.1-Flash"
RUNNER = "com.fixhere.tickets.GroupedDuplicateEvaluation"


def check(ok, message):
    if not ok:
        raise ValueError(message)


def load(folder, datasets):
    data = {}
    for name, checksum in INPUTS.items():
        raw = (folder / name).read_bytes()
        check(hashlib.sha256(raw).hexdigest() == checksum, "冻结数据已改变 " + name)
        data[name] = json.loads(raw)
    groups = data["统一输入.json"]
    check(len(groups) == 48 and len({g["id"] for g in groups}) == 48, "请求重复或缺失")
    check(set(datasets) <= set("GHIJ") and len(set(datasets)) == len(datasets) > 0, "数据集错误或重复")
    ordered = sorted((g for g in groups if g["id"][0] in datasets), key=lambda g: g["id"][1:] + g["id"][0])
    return ordered, data["历史提示.json"]


def plan(groups, mode, limit, experiment):
    cost = len(groups) if mode == "live" else 0
    print(f"{len(groups)} 组，预计校内调用 {cost} 次，重试 0 次", flush=True)
    if mode == "live":
        check(experiment == "fixed" and 0 < cost <= limit <= 48, "实测只允许固定候选并须指定足够的调用上限")
    return cost


def layouts(path, groups):
    """Keep only two order bits from each reference batch. Never replay the old content."""
    if not path:
        return [(False, False)] * (len(groups) // 12)
    meta, *records = (json.loads(line) for line in path.read_bytes().splitlines())
    order = [g["id"] for g in groups]
    check(meta["hashes"] == INPUTS and meta["order"] == order == [r["id"] for r in records], "参考组顺序不同")
    result = []
    for i in range(0, len(order), 12):
        keys = set()
        for row in records[i:i+12]:
            body = json.loads(row["request"]["messages"][1]["content"])
            check(set(body) == {"report", "candidates"}, "参考消息字段异常")
            fields = list(body["report"])
            check(set(fields) == {"description", "locationText"}, "参考报修字段异常")
            for i, candidate in enumerate(body["candidates"]):
                expected = fields
                if "candidate" in candidate:
                    offset = candidate["candidate"]
                    check(type(offset) is int and offset == i, "参考候选下标异常")
                    expected = ["candidate", *fields]
                    if "comparison" in candidate:
                        expected.append("comparison")
                check(list(candidate) == expected, "参考候选字段顺序不一致")
            keys.add((next(iter(body)) == "candidates", fields[0] == "locationText"))
        check(len(keys) == 1, "同批次字段顺序不一致")
        result.append(keys.pop())
    return result


class Replay(HTTPServer):
    """Ignore report text and labels. Reply only with precomputed indices for this exact order."""
    def __init__(self, groups, historical, experiment, complete=False):
        super().__init__(("127.0.0.1", 0), Handler)
        self.complete = complete
        self.replies = []
        self.received = []
        for g in groups:
            ids = [item["id"] for item in g["candidates"]]
            picked = {"fixed": historical[g["id"]], "empty": [], "all": ids}[experiment]
            if complete:
                # A historical omission is not an explicit negative.
                self.replies.append([dict(candidate=i, decision="SAME_FIXTURE" if k in picked else "UNKNOWN")
                                     for i, k in enumerate(ids)])
            else:
                self.replies.append([dict(candidate=ids.index(k), reason="SAME_FIXTURE") for k in picked])


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *_):
        pass

    def do_POST(self):
        i = len(self.server.received)
        if (self.path != "/v1/chat/completions" or self.headers.get("Authorization") != "Bearer mock"
                or i >= len(self.server.replies)):
            self.send_error(403)
            return
        payload = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        self.server.received.append(payload)
        reply = json.dumps({"decisions" if self.server.complete else "matches": self.server.replies[i]})
        data = json.dumps({"choices": [{"message": {"content": reply}, "finish_reason": "stop"}]}).encode()
        self.send_response(200)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)


def compile_runner(out):
    backend = ROOT / "backend"
    xml = backend / "target/surefire-reports/TEST-com.fixhere.config.AiPropertiesTest.xml"
    cp = ET.parse(xml).find("./properties/property[@name='java.class.path']").get("value")
    check(all(Path(p).is_absolute() and Path(p).exists() for p in cp.split(os.pathsep)), "请先离线运行 AiPropertiesTest")
    main = backend / "src/main/java/com/fixhere"
    tests = backend / "src/test/java/com/fixhere"
    sources = [*sorted((main/"ai").glob("*.java")), main/"config/AiProperties.java",
               main/"tickets/ReportSuggestions.java", main/"tickets/ReportCandidates.java",
               tests/"ai/DiagnosticAssistant.java", tests/"tickets/DuplicateEvaluation.java",
               tests/"tickets/GroupedDuplicateEvaluation.java"]
    subprocess.run(["javac", "--release", "21", "-proc:none", "-encoding", "UTF-8",
                    "-cp", cp, "-d", out, *sources], env=BASE, check=True)
    return out + os.pathsep + cp


def execute(args):
    groups, historical = load(args.data, args.datasets)
    cost = plan(groups, args.mode, args.max_calls, args.experiment)
    layout = layouts(args.layout_from, groups)
    source = source_digest()
    print("源码", source, flush=True)
    if args.mode == "plan":
        return
    check(args.out is not None and not args.out.resolve().is_relative_to(ROOT), "请将新结果目录指定在仓库外")
    check(not args.out.exists(), "拒绝覆盖已存在的记录")
    with tempfile.TemporaryDirectory() as temp:
        cp = compile_runner(temp)
        check(source == source_digest(), "编译期间源码已改变")
        server = None
        if cost:
            from demo import campus_settings
            settings = campus_settings(True)
            check(settings["FIXHERE_AI_MODEL"] == MODEL, "模型不符")
            settings["FIXHERE_AI_TIMEOUT"] = "60s"
            flags = ["--live"]
        else:
            settings = {}
            server = Replay(groups, historical, args.experiment, args.complete_decisions)
            flags = ["--loopback", str(server.server_port)]
        args.out.mkdir(mode=0o700, parents=True, exist_ok=False)
        if server:
            threading.Thread(target=server.serve_forever, args=(0.05,), daemon=True).start()
        try:
            cmd = ["java", "-Djdk.httpclient.disableRetryConnect=true", "-Djdk.httpclient.enableAllMethodRetry=false",
                   "-Dfixhere.test.complete-decisions=" + str(args.complete_decisions).lower(),
                   "-Dfixhere.ai.general-evidence=" + str(args.general_evidence).lower(),
                   "-cp", cp, RUNNER, *flags, "--diagnostics"]
            meta = dict(mode=args.mode, experiment=args.experiment, model=MODEL if cost else "mock",
                        timeout_seconds=60 if cost else 3, retries=0, planned_calls=cost, max_calls=args.max_calls,
                        date=datetime.now().astimezone().isoformat(timespec="seconds"), source=source, hashes=INPUTS,
                        order=[g["id"] for g in groups], version="diagnostic-1", general_evidence=args.general_evidence,
                        complete_decisions=args.complete_decisions, layout=layout)
            path = args.out/"trace.jsonl"
            with path.open("x", encoding="utf-8") as output:
                print(json.dumps(meta, ensure_ascii=False), file=output, flush=True)
                for start in range(0, len(groups), 12):
                    batch = groups[start:start+12]
                    check(source == source_digest(), "源码有变化")
                    # Persist each completed group immediately. No resume or automatic retry.
                    before = path.stat().st_size
                    candidates_first, location_first = layout[start // 12]
                    invocation = [cmd[0], "-Dfixhere.test.candidates-first=" + str(candidates_first).lower(),
                                  "-Dfixhere.test.location-first=" + str(location_first).lower(), *cmd[1:]]
                    subprocess.run(invocation, input=json.dumps(batch).encode(), stdout=output, env={**BASE, **settings},
                                   stderr=subprocess.DEVNULL, check=True)
                    with path.open("rb") as log:
                        log.seek(before)
                        rows = [json.loads(line) for line in log]
                    for g, row in zip(batch, rows):
                        key = g["id"]
                        check(key == row["id"] and row["retrieved"] == [c["id"] for c in g["candidates"]], key+" 排序异常")
                        check(row["matches"] == row["projected"] and row["matchingAvailable"] == (row["status"]=="OK"),
                              key+" 返回投影异常")
                        if server:
                            check(row["request"] == server.received[meta["order"].index(key)], key+" 请求记录不一致")
                        print(key, row["status"], row["elapsed_ms"], row["matches"], flush=True)
                        check(row["status"] not in {"HTTP_401", "HTTP_403", "HTTP_429", "TLS", "DNS", "CONNECT"},
                              "网关异常，已停止，禁止自动重跑")
                    check(len(rows) == len(batch), "中途停止，保留日志，禁止重跑")
            check(not server or len(server.received) == len(groups), "模拟请求数不符")
            check(source == source_digest(), "评估期间源码改变")
        finally:
            if server:
                server.shutdown()
                server.server_close()


if __name__ == "__main__":
    os.umask(0o077)
    parser = argparse.ArgumentParser(description=__doc__, allow_abbrev=False)
    parser.add_argument("--data", type=Path, required=True)
    parser.add_argument("--out", type=Path)
    parser.add_argument("--mode", choices=["plan", "offline", "live"], default="plan")
    parser.add_argument("--experiment", choices=["fixed", "empty", "all"], default="fixed")
    parser.add_argument("--datasets", default="GHIJ")
    parser.add_argument("--max-calls", type=int, default=0)
    parser.add_argument("--general-evidence", action="store_true", help="启用受控通用观察摘要，默认关闭")
    parser.add_argument("--complete-decisions", action="store_true", help="逐项判定。离线模拟时未列项按 UNKNOWN 处理")
    parser.add_argument("--layout-from", type=Path, help="从同序基线 trace.jsonl 复用 JSON 字段排列")
    try:
        execute(parser.parse_args())
    except (OSError, ValueError, subprocess.CalledProcessError) as exc:
        raise SystemExit(str(exc) if type(exc) is ValueError else "诊断中止，保留原日志，禁止自动重跑。") from None
