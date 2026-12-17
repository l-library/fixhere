"""AC-08 duplicate evaluation. No configuration, network or Java needed unless --live."""
import argparse
import csv
from datetime import datetime
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
SAMPLES = ROOT / "docs/ai4se/evidence/report-duplicates.csv"
FIELDS = ("id", "area", "location", "description", "candidate_area", "candidate_status",
          "candidate_location", "candidate_description", "human_label")
STATUSES = {"UNCLAIMED", "IN_PROGRESS", "PENDING_ACCEPTANCE", "CLOSED"}
# Only the reviewed fictional pairs may leave this machine. Human labels do not enter this hash.
SAMPLE_HASH = "b705ab3abfe69aa11583a0f1d0be4a13f89cc4bdef173a271c285c4a8e15079b"


def load_samples():
    with SAMPLES.open(encoding="utf-8-sig", newline="") as source:
        table = csv.DictReader(source, strict=True)
        if table.fieldnames != list(FIELDS):
            raise ValueError("样本表头错误")
        rows = sorted(table, key=lambda r: r["id"])
    if [row["id"] for row in rows] != [f"D{i:03}" for i in range(1, 31)]:
        raise ValueError("样本编号须为 D001 至 D030，各一行")
    pairs, labels, filtered = [], {}, []
    for row in rows:
        key = row["id"]
        label = row.pop("human_label")
        if (None in row or not all(v and v.strip() for v in row.values())
                or row["candidate_status"] not in STATUSES or label not in ("", "0", "1")):
            raise ValueError(f"{key} 字段或标签错误")
        if row["area"] != row["candidate_area"] or row["candidate_status"] == "CLOSED":
            if label:
                raise ValueError(f"{key} 应过滤，标签须留空")
            filtered.append(key)
            continue
        labels[key] = label
        pairs.append(dict(id=key, description=row["description"], location=row["location"],
                          candidateDescription=row["candidate_description"], candidateLocation=row["candidate_location"]))
    if filtered != [f"D{i:03}" for i in range(25, 31)]:
        raise ValueError("业务过滤结果与 D025 至 D030 不一致，已停止")
    # Bind predictions to the sample text and business inputs, independently of later human labels.
    digest = hashlib.sha256(json.dumps(rows, sort_keys=True, ensure_ascii=False).encode()).hexdigest()
    return pairs, labels, filtered, digest


def source_digest():
    source = ROOT / "backend/src/main/java/com/fixhere"
    digest = hashlib.sha256()
    for path in (source / "ai/ReportAssistant.java", source / "ai/MatchAnswer.java", source / "ai/DuplicateFeatures.java",
                 source / "ai/FaultEvidence.java", source / "ai/PlaceEvidence.java",
                 source / "ai/Seating.java", source / "ai/AssetPosition.java", source / "ai/IncidentEvidence.java",
                 source / "ai/CandidateSemantics.java", source / "ai/RoutePosition.java",
                 source / "ai/LocatedFault.java", source / "ai/ObservationSummary.java",
                 source / "ai/ReferenceEvidence.java", source / "ai/FailureSequence.java",
                 source / "config/AiProperties.java",
                 source / "tickets/ReportSuggestions.java", ROOT / "backend/pom.xml",
                 ROOT / "backend/src/test/java/com/fixhere/tickets/DuplicateEvaluation.java",
                 ROOT / "scripts/demo.py", Path(__file__).resolve()):
        digest.update(path.relative_to(ROOT).as_posix().encode() + b"\0" + path.read_bytes() + b"\0")
    return digest.hexdigest()


def live(path, pairs, sample_hash):
    from demo import BASE, campus_settings

    if sample_hash != SAMPLE_HASH:
        raise ValueError("样本原文或业务字段有变化，拒绝外发")
    if path.exists():
        raise ValueError("结果文件已存在，请用 --score 读取")
    try:
        ai = campus_settings(True)
    except SystemExit:
        raise ValueError("请在 .env 核对同济服务地址、模型名和密钥") from None
    model = ai["FIXHERE_AI_MODEL"]
    if not re.fullmatch(r"[\w./-]{1,100}", model) or ai["FIXHERE_AI_API_KEY"] in model:
        raise ValueError("请核对模型名")
    backend = ROOT / "backend"
    commit = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=ROOT, env=BASE, text=True).strip()
    source_hash = source_digest()
    subprocess.run(["./mvnw", "-o", "-B", "-ntp", "-q", "-Dtest=AiPropertiesTest", "test"],
                   cwd=backend, env=BASE, check=True)
    report = backend / "target/surefire-reports/TEST-com.fixhere.config.AiPropertiesTest.xml"
    cp = ET.parse(report).find("./properties/property[@name='java.class.path']").get("value")
    if source_hash != source_digest():
        raise ValueError("构建期间源码已变化，已停止")
    with path.open("x", encoding="utf-8") as output:
        header = dict(model=model, date=datetime.now().astimezone().isoformat(timespec="seconds"),
                      commit=commit, source_sha256=source_hash, samples_sha256=sample_hash)
        print(json.dumps(header), file=output, flush=True)
        # Only the JVM receives credentials. Preserve completed rows if the run is interrupted.
        subprocess.run(["java", "-Djdk.httpclient.disableRetryConnect=true", "-cp", cp,
                        "com.fixhere.tickets.DuplicateEvaluation", "--live"],
                       cwd=backend, env={**BASE, **ai}, input=json.dumps(pairs).encode(),
                       stdout=output, stderr=subprocess.DEVNULL, check=True)


def read_results(path, labels, sample_hash):
    predictions = {}
    with path.open(encoding="utf-8") as source:
        header = json.loads(source.readline())
        if header["samples_sha256"] != sample_hash:
            raise ValueError("样本内容与评估时不一致，无法计分")
        for line in source:
            row = json.loads(line)
            key, status = row["id"], row["status"]
            if key not in labels or key in predictions or not re.fullmatch(r"[A-Z_0-9]{1,24}", status):
                raise ValueError("结果包含重复、越界或格式错误的记录")
            predictions[key] = status
    return header, predictions


def score(labels, predictions):
    outcomes = {key: [] for key in ("误报", "漏报", "正确提示", "正确排除", "未标注", "超时", "不可用", "无记录")}
    for key, label in labels.items():
        if not label:
            outcomes["未标注"].append(key)
        status = predictions.get(key)
        if status is None:
            outcomes["无记录"].append(key)
        elif status == "TIMEOUT":
            outcomes["超时"].append(key)
        elif status not in ("MATCH", "NO_MATCH"):
            outcomes["不可用"].append(key)
        elif label:
            if status == "MATCH":
                outcomes["正确提示" if label == "1" else "误报"].append(key)
            else:
                outcomes["漏报" if label == "1" else "正确排除"].append(key)
    return outcomes


def main():
    parser = argparse.ArgumentParser(description=__doc__, allow_abbrev=False)
    modes = parser.add_mutually_exclusive_group()
    modes.add_argument("--live", type=Path, metavar="NEW.jsonl", help="调用同济模型，最多 24 次，消耗校内额度")
    modes.add_argument("--score", type=Path, metavar="RESULTS.jsonl", help="用当前人工标签离线计分")
    args = parser.parse_args()
    pairs, labels, filtered, digest = load_samples()
    print(f"候选 {len(pairs)}，人工已标 {sum(bool(v) for v in labels.values())}，过滤 {len(filtered)} 组", *filtered)
    if not args.live and not args.score:
        print("仅校验样本，未调用模型。")
        return
    if args.live:
        live(args.live, pairs, digest)
    header, results = read_results(args.live or args.score, labels, digest)
    print(header["date"], header["model"], "Git", header["commit"], "源码 SHA-256", header["source_sha256"])
    outcomes = score(labels, results)
    valid = sum(len(outcomes[k]) for k in ("误报", "漏报", "正确提示", "正确排除"))
    print(f"可计分 {valid} 组" if valid else "没有可计分样本，不能评估效果。")
    for name, ids in outcomes.items():
        if valid or name in ("未标注", "超时", "不可用", "无记录"):
            print(name, len(ids), *ids)


if __name__ == "__main__":
    os.umask(0o077)
    try:
        main()
    except (OSError, ValueError, KeyError, TypeError, csv.Error, subprocess.CalledProcessError) as exc:
        raise SystemExit(str(exc) if type(exc) is ValueError else "无法完成评估，请核对输入、配置与构建环境。")
