"""Compare two AC-08 result files offline. Never request a prediction."""
import argparse
import hashlib
from pathlib import Path

import evaluate_duplicates as evaluation


def valid(labels, results):
    return {key for key, label in labels.items() if label and results.get(key) in ("MATCH", "NO_MATCH")}


def metrics(labels, results, keys):
    outcomes = evaluation.score({key: labels[key] for key in keys}, results)
    tp, tn, fp, fn = (len(outcomes[k]) for k in ("正确提示", "正确排除", "误报", "漏报"))
    return {"正确率": (tp + tn, tp + tn + fp + fn), "误报率": (fp, fp + tn), "漏报率": (fn, fn + tp),
            "查准率": (tp, tp + fp), "召回率": (tp, tp + fn)}


def changes(labels, before, after):
    left, right = valid(labels, before), valid(labels, after)
    expected = {key: "MATCH" if value == "1" else "NO_MATCH" for key, value in labels.items()}
    return {"纠正": sorted(k for k in left & right if before[k] != expected[k] == after[k]),
            "新增错误": sorted(k for k in left & right if before[k] == expected[k] != after[k]),
            "仅前轮有效": sorted(left - right), "仅后轮有效": sorted(right - left)}


def ratio(count, total):
    return f"{count}/{total}（{count / total:.1%}）" if total else "无法计算"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("before", type=Path)
    parser.add_argument("after", type=Path)
    args = parser.parse_args()
    _, labels, _, digest = evaluation.load_samples()
    label_hash = hashlib.sha256(evaluation.SAMPLES.read_bytes()).hexdigest()
    old, before = evaluation.read_results(args.before, labels, digest)
    new, after = evaluation.read_results(args.after, labels, digest)
    if any(header.get("labels_csv_sha256") != label_hash for header in (old, new)):
        raise SystemExit("需要两份与当前人工标注文件指纹一致的汇总记录。")
    left, right = valid(labels, before), valid(labels, after)
    common = left & right
    print(f"已标注 {sum(bool(v) for v in labels.values())}，前轮有效 {len(left)}，"
          f"后轮有效 {len(right)}，共同有效 {len(common)}")
    for title, a, b in (("共同有效", common, common), ("各轮有效", left, right)):
        print(title)
        first, second = metrics(labels, before, a), metrics(labels, after, b)
        for key in first:
            print(key, ratio(*first[key]), "→", ratio(*second[key]))
    for name, ids in changes(labels, before, after).items():
        print(name, len(ids), *ids)


if __name__ == "__main__":
    main()
