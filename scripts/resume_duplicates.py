"""Resume an AC-08 run that stopped at an access or connection error. --check is offline."""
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

import evaluate_duplicates as evaluation

STOP = {"HTTP_401", "HTTP_403", "HTTP_429", "TLS", "DNS", "CONNECT"}


def plan(previous):
    pairs, labels, _, digest = evaluation.load_samples()
    header, recorded = evaluation.read_results(previous, labels, digest)
    if digest != evaluation.SAMPLE_HASH or header["source_sha256"] != evaluation.source_digest():
        raise ValueError("样本或查重源码指纹已变化，拒绝续测")
    if not re.fullmatch(r"[\w./-]{1,100}", header["model"]):
        raise ValueError("原模型标识无效")
    if list(recorded) != list(labels)[:len(recorded)]:
        raise ValueError("已记录的样本编号不连续，无法判断哪些已尝试")
    if len(recorded) == len(pairs):
        raise ValueError("全部样本均已尝试，不再调用")
    # A process killed between sending a request and saving its status cannot safely be resumed.
    stops = [key for key, status in recorded.items() if status in STOP]
    history = header.get("resumes", [])
    if (not stops or stops[-1] != next(reversed(recorded))
            or [entry["after"] for entry in history] != stops[:-1]):
        raise ValueError("缺少明确的自动停止记录，不能排除已有在途请求，拒绝续测")
    for run in history:
        if any(run[key] != header[key] for key in ("model", "source_sha256", "samples_sha256")):
            raise ValueError("历次模型、源码或样本指纹不一致")
    return header, pairs[len(recorded):], previous.with_name(previous.stem + "-resume.jsonl")


def resume(previous, target=None):
    previous = previous.resolve(strict=True)
    snapshot = previous.read_bytes()
    header, remaining, expected = plan(previous)
    if previous.read_bytes() != snapshot or not snapshot.endswith(b"\n"):
        raise ValueError("原始记录有变化或不完整")
    if expected.exists() or expected.is_symlink():
        raise ValueError("已有续测文件，禁止再次调用。请核对最新记录")
    print(f"未尝试 {len(remaining)} 组，起始编号 {remaining[0]['id']}，目标文件 {expected.name}", flush=True)
    if target is None:
        return
    if target.resolve() != expected:
        raise ValueError("续测文件必须在原目录，文件名按提示追加 -resume")

    from demo import BASE, campus_settings, run

    try:
        ai = campus_settings(True)
    except SystemExit:
        raise ValueError("请核对同济服务配置") from None
    model = header["model"]
    if ai["FIXHERE_AI_MODEL"] != model or ai["FIXHERE_AI_API_KEY"] in model:
        raise ValueError("模型与原记录不一致或配置无效")
    backend = evaluation.ROOT / "backend"
    commit = run("git", "rev-parse", "HEAD", capture_output=True, text=True).stdout.strip()
    run("./mvnw", "-o", "-B", "-ntp", "-q", "-Dtest=AiPropertiesTest", "test", cwd=backend)
    report = backend / "target/surefire-reports/TEST-com.fixhere.config.AiPropertiesTest.xml"
    cp = ET.parse(report).find("./properties/property[@name='java.class.path']").get("value")
    if previous.read_bytes() != snapshot or header["source_sha256"] != evaluation.source_digest():
        raise ValueError("构建期间原记录或源码发生变化，已停止")

    entry = dict(after=json.loads(snapshot.splitlines()[-1])["id"], model=model,
                 date=datetime.now().astimezone().isoformat(timespec="seconds"), commit=commit,
                 source_sha256=header["source_sha256"], samples_sha256=header["samples_sha256"],
                 previous_sha256=hashlib.sha256(snapshot).hexdigest(),
                 resume_sha256=hashlib.sha256(Path(__file__).read_bytes()).hexdigest())
    header.setdefault("resumes", []).append(entry)
    # Keep the original outcome lines byte-for-byte. The JVM flushes each new status before moving on.
    with expected.open("xb") as output:
        output.write(json.dumps(header).encode() + b"\n" + snapshot.split(b"\n", 1)[1])
        output.flush()
        run("java", "-Djdk.httpclient.disableRetryConnect=true", "-cp", cp,
            "com.fixhere.tickets.DuplicateEvaluation", "--live", cwd=backend, env={**BASE, **ai},
            input=json.dumps(remaining).encode(), stdout=output, stderr=subprocess.DEVNULL)
    _, labels, _, digest = evaluation.load_samples()
    _, recorded = evaluation.read_results(expected, labels, digest)
    print(f"累计记录 {len(recorded)} 组，未记录 {len(labels) - len(recorded)} 组。")


def main():
    parser = argparse.ArgumentParser(description=__doc__, allow_abbrev=False)
    modes = parser.add_mutually_exclusive_group(required=True)
    modes.add_argument("--check", type=Path, metavar="PREVIOUS.jsonl", help="仅离线核对可续测范围")
    modes.add_argument("--live", type=Path, nargs=2, metavar=("PREVIOUS.jsonl", "NEW.jsonl"),
                       help="仅调用未尝试的样本，消耗校内额度")
    args = parser.parse_args()
    if args.check:
        resume(args.check)
    else:
        resume(*args.live)


if __name__ == "__main__":
    os.umask(0o077)
    try:
        main()
    except (OSError, ValueError, KeyError, TypeError, csv.Error, subprocess.CalledProcessError) as exc:
        raise SystemExit(str(exc) if type(exc) is ValueError else "续测中止，请保留已有文件并核查执行状态。")
