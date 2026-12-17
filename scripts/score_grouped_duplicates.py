"""Offline AC-08 scoring for grouped candidates. This script has no live mode."""
import argparse
import csv
import hashlib
import json
from pathlib import Path

from compare_duplicates import metrics, ratio, valid
from evaluate_duplicates import STATUSES, score

SAMPLES = Path(__file__).resolve().parents[1] / "docs/ai4se/evidence/report-duplicate-groups.csv"
LABEL_FIELDS = ["id", "human_label", "samples_sha256"]


def load_groups():
    groups, reports, filtered = {}, {}, set()
    with SAMPLES.open(encoding="utf-8-sig", newline="") as source:
        for row in csv.DictReader(source, strict=True):
            key = row["id"]
            group = key[:-1]
            report = (row["area"], row["location"], row["description"])
            if (None in row or not all(v and v.strip() for v in row.values())
                    or row["candidate_status"] not in STATUSES
                    or reports.setdefault(group, report) != report):
                raise ValueError(f"{key} 报修信息不一致或字段错误")
            candidates = groups.setdefault(group, set())
            if key in filtered or key in candidates:
                raise ValueError(f"重复的候选编号 {key}")
            if row["area"] != row["candidate_area"] or row["candidate_status"] == "CLOSED":
                filtered.add(key)
            else:
                candidates.add(key)
    expected = {f"G{i:02}{letter}" for i in range(1, 13) for letter in "ABC"}
    if filtered.union(*groups.values()) != expected:
        raise ValueError("多候选样本编号不完整")
    return groups, filtered, hashlib.sha256(SAMPLES.read_bytes()).hexdigest()


def read_labels(path, keys, digest):
    labels = {}
    with path.open(encoding="utf-8-sig", newline="") as source:
        rows = csv.DictReader(source, strict=True)
        if rows.fieldnames != LABEL_FIELDS:
            raise ValueError("标签表头错误")
        for row in rows:
            key, label = row["id"], row["human_label"]
            if (None in row or row["samples_sha256"] != digest or key not in keys
                    or key in labels or label not in ("0", "1", "?", "")):
                raise ValueError(f"{key} 标签、样本指纹或编号错误")
            labels[key] = label
    if labels.keys() != keys:
        raise ValueError("标签表缺少候选")
    return labels


def selected_cases(groups, labels, selection):
    if (not isinstance(selection, list) or not selection
            or selection != [key for key in sorted(groups) if key in selection]):
        raise ValueError("复测组号为空、重复、未知或顺序不符")
    subset = {key: groups[key] for key in selection}
    keys = set().union(*subset.values())
    return subset, {k: v for k, v in labels.items() if k in keys}


def evaluate(groups, labels, results):
    if set(results) != set(groups) or "" in labels.values():
        raise ValueError("需要每组结果和完整人工复核，无法判定请填 ?")
    known = {key: label for key, label in labels.items() if label != "?"}
    hits, predictions, unavailable = set(), {}, {}
    for group, candidates in groups.items():
        record = results[group]
        status, retrieved, matches = record["status"], record["retrieved"], record["matches"]
        for ids in (retrieved, matches):
            if not isinstance(ids, list) or len(ids) != len(set(ids)) or not set(ids) <= candidates:
                raise ValueError(f"{group} 存在重复、越区、已关闭或未知候选")
        if not set(matches) <= set(retrieved) or len(retrieved) > 20:
            raise ValueError(f"{group} 命中不在候选中或数量超限")
        hits.update(retrieved)
        if status == "OK":
            for key in sorted(candidates):
                predictions[key] = "MATCH" if key in matches else "NO_MATCH"
        elif status in ("TIMEOUT", "UNAVAILABLE") and not matches:
            unavailable[group] = status
        else:
            raise ValueError(f"{group} 状态与结果不一致")
    positive = {key for key in known if known[key] == "1"}
    judged = valid(known, predictions)
    counts = metrics(known, predictions, judged)
    counts["候选召回率"] = (len(positive & hits), len(positive))
    counts["有效判定覆盖率"] = (len(judged), len(known))
    return counts, score(known, predictions), unavailable


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--template", type=Path, help="导出空白标签表，不覆盖已有文件")
    parser.add_argument("--labels", type=Path)
    parser.add_argument("--results", type=Path)
    args = parser.parse_args()
    groups, filtered, digest = load_groups()
    keys = set().union(*groups.values())
    print(f"{len(groups)} 组报修，{len(keys)} 个可标注候选，已过滤", *sorted(filtered))
    print("样本 SHA-256", digest)
    if args.template:
        if args.labels or args.results:
            parser.error("--template 不能与计分参数一起使用")
        with args.template.open("x", newline="", encoding="utf-8-sig") as target:
            writer = csv.writer(target)
            writer.writerow(LABEL_FIELDS)
            writer.writerows((key, "", digest) for key in sorted(keys))
        return
    if not args.labels:
        if args.results:
            parser.error("--results 需要 --labels")
        return
    labels = read_labels(args.labels, keys, digest)
    print("未标注", list(labels.values()).count(""), "无法判定", list(labels.values()).count("?"))
    if not args.results:
        return
    data = json.loads(args.results.read_text(encoding="utf-8"))
    if data["samples_sha256"] != digest or data["mode"] not in ("mock", "live"):
        raise ValueError("结果来源或样本指纹有误")
    if ((data["mode"] == "live" or "labels_csv_sha256" in data)
            and data.get("labels_csv_sha256") != hashlib.sha256(args.labels.read_bytes()).hexdigest()):
        raise ValueError("请使用该轮冻结的人工标签文件")
    if "selected_groups" in data:
        groups, labels = selected_cases(groups, labels, data["selected_groups"])
        print("本次仅计分", *groups, "候选", len(labels), "无法判定", list(labels.values()).count("?"))
    counts, outcomes, unavailable = evaluate(groups, labels, data["groups"])
    print("结果来源", data["mode"], "不可用分组", unavailable)
    for name, pair in counts.items():
        print(name, ratio(*pair))
    for name in ("误报", "漏报"):
        print(name, len(outcomes[name]), *outcomes[name])


if __name__ == "__main__":
    try:
        main()
    except (OSError, LookupError, TypeError, ValueError, csv.Error) as exc:
        raise SystemExit(f"无法完成离线计分，{exc}") from None
