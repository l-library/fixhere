"""Evaluate the fixed AC-08 groups. Only --live opens the campus connection."""
import argparse
import csv
from datetime import datetime
import hashlib
import io
import json
import os
from pathlib import Path
import re
import subprocess
import xml.etree.ElementTree as ET

import evaluate_duplicates as single
import score_grouped_duplicates as scoring

SAMPLE_HASH = "049b2af980e905a2e01d0b0e85a71de9b4ec82f7cfd9b214b4313fcd374c8533"
# Captured with ReportCandidates on isolated PostgreSQL. Break equal ranks by A newest, then B, C.
ORDER = ("CAB", "CAB", "AB", "AB", "ABC", "BCA", "BC", "ABC", "ABC", "ABC", "AB", "BA")
LABELS = scoring.SAMPLES.with_name("report-duplicate-groups-review.csv")


def inputs():
    sample = scoring.SAMPLES.read_bytes()
    if hashlib.sha256(sample).hexdigest() != SAMPLE_HASH:
        raise ValueError("样本指纹不符，禁止外发")
    eligible, _, _ = scoring.load_groups()
    rows = {r["id"]: r for r in csv.DictReader(io.StringIO(sample.decode("utf-8-sig")))}
    requests = []
    for i, order in enumerate(ORDER, 1):
        group = f"G{i:02}"
        keys = [group + suffix for suffix in order]
        if len(set(keys)) != len(keys) or set(keys) != eligible[group]:
            raise ValueError("候选顺序与业务范围不符")
        report = rows[keys[0]]
        items = [dict(id=k, category=rows[k]["candidate_category"],
                      description=rows[k]["candidate_description"], location=rows[k]["candidate_location"])
                 for k in keys]
        requests.append(dict(id=group, description=report["description"], location=report["location"],
                             candidates=items))
    return requests


def source_digest():
    digest = hashlib.sha256(single.source_digest().encode())
    for path in ("backend/src/test/java/com/fixhere/tickets/GroupedDuplicateEvaluation.java",
                 "backend/src/test/java/com/fixhere/ai/DiagnosticAssistant.java",
                 "backend/src/main/java/com/fixhere/tickets/ReportCandidates.java",
                 "scripts/score_grouped_duplicates.py", "scripts/evaluate_grouped_duplicates.py"):
        digest.update((single.ROOT / path).read_bytes())
    return digest.hexdigest()


def live(target, requests):
    from demo import BASE, campus_settings

    journal = target.with_suffix(".jsonl")
    if target.suffix != ".json" or target.exists() or journal.exists():
        raise ValueError("请指定新 .json 文件，已有结果或请求记录不能覆盖")
    groups, _, digest = scoring.load_groups()
    label_hash = hashlib.sha256(LABELS.read_bytes()).hexdigest()
    labels = scoring.read_labels(LABELS, set().union(*groups.values()), digest)
    if "" in labels.values():
        raise ValueError("先完成人工标注")
    ai = campus_settings(True)
    model = ai["FIXHERE_AI_MODEL"]
    if not re.fullmatch(r"DeepSeek[\w.-]*", model, re.I) or ai["FIXHERE_AI_API_KEY"] in model:
        raise ValueError("需使用已配置的校内 DeepSeek 模型")
    ai["FIXHERE_AI_TIMEOUT"] = "60s"
    backend = single.ROOT / "backend"
    source = source_digest()
    head = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=backend, env=BASE, text=True).strip()
    subprocess.run(["./mvnw", "-o", "-B", "-ntp", "-q", "-Dtest=AiPropertiesTest", "test"],
                   cwd=backend, env=BASE, check=True)
    xml = backend / "target/surefire-reports/TEST-com.fixhere.config.AiPropertiesTest.xml"
    cp = ET.parse(xml).find("./properties/property[@name='java.class.path']").get("value")
    if (source != source_digest() or requests != inputs()
            or label_hash != hashlib.sha256(LABELS.read_bytes()).hexdigest()):
        raise ValueError("源码或评估输入有变，已停止")
    meta = dict(mode="live", model=model, date=datetime.now().astimezone().isoformat(timespec="seconds"),
                commit=head, source_sha256=source, samples_sha256=digest, labels_csv_sha256=label_hash,
                timeout_seconds=60, retries=0)
    # The exclusive journal also prevents replaying the same run after an interruption.
    with journal.open("x", encoding="utf-8") as output:
        print(json.dumps(meta), file=output, flush=True)
        subprocess.run(["java", "-Djdk.httpclient.disableRetryConnect=true", "-Djdk.httpclient.enableAllMethodRetry=false",
                        "-cp", cp, "com.fixhere.tickets.GroupedDuplicateEvaluation", "--live"],
                       cwd=backend, env={**BASE, **ai}, input=json.dumps(requests).encode(),
                       stdout=output, stderr=subprocess.DEVNULL, check=True)
    result = {}
    lines = journal.read_text(encoding="utf-8").splitlines()[1:]
    if len(lines) != len(requests):
        raise ValueError(f"已记录 {len(lines)} 组，提前停止。已保留日志，勿重跑")
    for line, request in zip(lines, requests, strict=True):
        record = json.loads(line)
        key = record.pop("id")
        if key != request["id"] or record["retrieved"] != [c["id"] for c in request["candidates"]]:
            raise ValueError("记录与输入不一致")
        if record["status"] not in ("OK", "TIMEOUT"):
            record["failure"] = record["status"]
            record["status"] = "UNAVAILABLE"
        result[key] = record
    scoring.evaluate(groups, labels, result)
    with target.open("x", encoding="utf-8") as output:
        print(json.dumps({**meta, "groups": result}, indent=2), file=output)


if __name__ == "__main__":
    os.umask(0o077)
    parser = argparse.ArgumentParser(description=__doc__, allow_abbrev=False)
    parser.add_argument("--live", type=Path, metavar="NEW.json", help="校内真实查重，最多 12 次，不重试")
    args = parser.parse_args()
    try:
        planned = inputs()
        print(f"{len(planned)} 组，共 {sum(len(g['candidates']) for g in planned)} 条候选", flush=True)
        if args.live:
            live(args.live, planned)
        else:
            print("已离线核对固定样本与候选范围，未调用模型。")
    except (OSError, LookupError, ValueError, csv.Error, subprocess.CalledProcessError) as exc:
        raise SystemExit(str(exc) if type(exc) is ValueError else "评估中止，请保留已有记录，勿重跑。") from None
