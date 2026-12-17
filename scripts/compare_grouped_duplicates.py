"""Offline paired comparison of two AC-08 grouped campus runs and their JSONL journals."""
import argparse
import csv
import hashlib
import json
from pathlib import Path

from compare_duplicates import changes, metrics, ratio
from evaluate_grouped_duplicates import LABELS, inputs
import score_grouped_duplicates as scoring


def read_live(path, planned, sample_hash, label_hash):
    data = json.loads(path.read_text(encoding="utf-8"))
    groups = data["groups"]
    if (data["mode"] != "live" or data["samples_sha256"] != sample_hash
            or data["labels_csv_sha256"] != label_hash):
        raise ValueError("需要同一批样本、同一份人工标签的校内实测文件")
    if set(groups) != {g["id"] for g in planned}:
        raise ValueError("实测范围与计划不一致")
    lines = path.with_suffix(".jsonl").read_text(encoding="utf-8").splitlines()
    if not lines or json.loads(lines[0]) != {k: v for k, v in data.items() if k != "groups"}:
        raise ValueError("汇总和逐组记录的元数据不一致")
    for group, line in zip(planned, lines[1:], strict=True):
        raw = json.loads(line)
        key = group["id"]
        if raw.pop("id") != key or raw["retrieved"] != [c["id"] for c in group["candidates"]]:
            raise ValueError(f"{key} 组号、候选范围或顺序有变化")
        if raw["status"] not in ("OK", "TIMEOUT"):
            raw["failure"], raw["status"] = raw["status"], "UNAVAILABLE"
        if groups[key] != raw:
            raise ValueError(f"{key} 汇总和逐组记录不一致")
    return data


def predictions(groups, labels, results):
    # Exclude abstentions and failed requests. Score even a missing candidate in a valid group.
    return {key: "MATCH" if key in results[group]["matches"] else "NO_MATCH"
            for group, keys in groups.items() if results[group]["status"] == "OK"
            for key in keys if labels[key] in ("0", "1")}


def comparison_rows(before, after, selected=False):
    groups, _, digest = scoring.load_groups()
    labels = scoring.read_labels(LABELS, set().union(*groups.values()), digest)
    label_hash = hashlib.sha256(LABELS.read_bytes()).hexdigest()
    planned = inputs()
    first = read_live(before, planned, digest, label_hash)
    if selected:
        # Require an explicit, baseline-bound scope. Intersecting successes would hide timeouts.
        meta = json.loads(after.read_text(encoding="utf-8"))
        keys = meta.get("selected_groups")
        if (not isinstance(keys, list) or not keys or meta.get("max_calls") != len(keys)
                or meta.get("baseline_sha256") != hashlib.sha256(before.read_bytes()).hexdigest()):
            raise ValueError("缺少复测范围或前轮指纹不符")
        planned = [r for r in planned if r["id"] in keys]
        if keys != [r["id"] for r in planned]:
            raise ValueError("复测组号重复、未知或次序变化")
        groups = {k: groups[k] for k in keys}
        labels = {k: labels[k] for k in sorted(set().union(*groups.values()))}
    second = read_live(after, planned, digest, label_hash)
    if any(first[k] != second[k] for k in ("model", "timeout_seconds", "retries")):
        raise ValueError("模型、超时上限或重试设置不同")
    return groups, labels, [{k: run["groups"][k] for k in groups} for run in (first, second)]


def compare(before, after, *, selected=False):
    return summarize(*comparison_rows(before, after, selected))


def summarize(groups, labels, runs):
    totals = [scoring.evaluate(groups, labels, run) for run in runs]
    left, right = [predictions(groups, labels, run) for run in runs]
    common = left.keys() & right.keys()
    paired = [metrics(labels, p, common) for p in (left, right)]
    return totals, paired, changes(labels, left, right)


def timing_lines(runs):
    def display(row):
        ms = row["elapsed_ms"]
        if type(ms) is not int or ms < 0:
            raise ValueError("耗时必须是非负整数毫秒")
        hits = " ".join(row["matches"]) or "无提示"
        return f"{ms / 1000:.3f} 秒 " + (hits if row["status"] == "OK" else row["status"])

    for key in runs[0]:
        yield key + " " + " → ".join(display(run[key]) for run in runs)
    for name, run in zip(("前轮", "后轮"), runs, strict=True):
        elapsed = sum(r["elapsed_ms"] for r in run.values())
        within = sum(r["status"] == "OK" and r["elapsed_ms"] <= 25000 for r in run.values())
        yield f"{name}累计等待（含超时）{elapsed / 1000:.3f} 秒，25 秒内成功 {within}/{len(run)}"


def main():
    parser = argparse.ArgumentParser(description=__doc__, allow_abbrev=False)
    parser.add_argument("before", type=Path)
    parser.add_argument("after", type=Path)
    parser.add_argument("--selected", action="store_true", help="按后轮明确记录的复测组对比，显示各组耗时和提示")
    args = parser.parse_args()
    groups, labels, runs = comparison_rows(args.before, args.after, args.selected)
    totals, paired, delta = summarize(groups, labels, runs)
    if args.selected:
        for line in timing_lines(runs):
            print(line)
    for name, (_, errors, unavailable) in zip(("前轮", "后轮"), totals):
        print(name, "不可用组", unavailable)
        for kind in ("误报", "漏报"):
            print(kind, len(errors[kind]), *errors[kind])
    for title, (left, right) in (("共同有效", paired), ("各轮有效", [t[0] for t in totals])):
        print(title)
        for key in left:
            print(key, ratio(*left[key]), "→", ratio(*right[key]))
    for name, ids in delta.items():
        if args.selected and name in ("纠正", "新增错误"):
            name = "共同有效范围内" + name
        print(name, len(ids), *ids)


if __name__ == "__main__":
    try:
        main()
    except (OSError, LookupError, TypeError, ValueError, csv.Error) as error:
        raise SystemExit(f"无法完成离线对比，{error}") from None
