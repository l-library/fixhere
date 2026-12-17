import json
from pathlib import Path
import tempfile
import unittest

import compare_grouped_duplicates as comparison
from compare_duplicates import changes, metrics


class GroupedComparisonTest(unittest.TestCase):
    evidence = comparison.LABELS.parent
    prior = evidence / "report-duplicate-groups-2026-12-16-r2.json"
    focus = evidence / "report-duplicate-groups-2026-12-16-focus4.json"

    def test_focused_run_distinguishes_paired_predictions_from_new_coverage(self):
        totals, paired, changeset = comparison.compare(self.prior, self.focus, selected=True)
        self.assertEqual([r[0]["有效判定覆盖率"] for r in totals], [(3, 11), (11, 11)])
        self.assertEqual([r["正确率"] for r in paired], [(2, 3), (3, 3)])
        self.assertEqual(changeset["纠正"], ["G01A"])
        self.assertEqual(len(changeset["仅后轮有效"]), 8)
        self.assertEqual(totals[1][0]["正确率"], (9, 11))
        self.assertEqual(totals[1][1]["漏报"], ["G08B"])
        self.assertEqual(totals[1][1]["误报"], ["G08C"])
        _, _, runs = comparison.comparison_rows(self.prior, self.focus, selected=True)
        times = list(comparison.timing_lines(runs))
        self.assertEqual(len(times), 6)
        self.assertIn("60.003 秒 TIMEOUT → 0.989 秒 G08C", times[3])
        self.assertIn("220.197 秒，25 秒内成功 0/4", times[4])
        self.assertIn("4.059 秒，25 秒内成功 4/4", times[5])
        runs[1]["G08"]["elapsed_ms"] = -1
        with self.assertRaises(ValueError):
            list(comparison.timing_lines(runs))

    def test_refuses_unannounced_subset_wrong_baseline_and_changed_group_order(self):
        with self.assertRaises(ValueError):
            comparison.compare(self.prior, self.focus)
        with self.assertRaises(ValueError):
            comparison.compare(self.evidence / "report-duplicate-groups-2026-12-16.json", self.focus, selected=True)
        meta = json.loads(self.focus.read_text(encoding="utf-8"))
        with tempfile.TemporaryDirectory() as d:
            altered = Path(d) / "run.json"
            for order in ([], ["G01"] * 4, ["G01", "G06", "G02", "G08"], ["G01", "G02", "G06", "G99"]):
                altered.write_text(json.dumps(dict(meta, selected_groups=order)), encoding="utf-8")
                with self.subTest(order=order), self.assertRaises(ValueError):
                    comparison.compare(self.prior, altered, selected=True)

    def test_pairs_only_scored_candidates_without_changing_coverage(self):
        groups = {"A": {"a", "b", "c"}, "B": {"d"}, "C": {"e"}}
        labels = {"a": "1", "b": "0", "c": "?", "d": "1", "e": "0"}
        before = {"A": dict(status="OK", matches=["b", "c"]), "B": dict(status="TIMEOUT", matches=[]),
                  "C": dict(status="OK", matches=[])}
        after = {"A": dict(status="OK", matches=["a"]), "B": dict(status="OK", matches=[]),
                 "C": dict(status="UNAVAILABLE", matches=[])}
        left = comparison.predictions(groups, labels, before)
        right = comparison.predictions(groups, labels, after)
        shared = left.keys() & right.keys()
        self.assertEqual(shared, {"a", "b"})
        self.assertEqual(metrics(labels, right, shared)["正确率"], (2, 2))
        self.assertEqual(metrics(labels, right, right.keys())["正确率"], (2, 3))
        self.assertEqual(changes(labels, left, right),
                         {"纠正": ["a", "b"], "新增错误": [], "仅前轮有效": ["e"], "仅后轮有效": ["d"]})

    def test_refuses_mock_mismatched_hash_or_divergent_journal(self):
        planned = [{"id": "A", "candidates": [{"id": "b"}, {"id": "a"}]}]
        header = dict(mode="live", samples_sha256="sample", labels_csv_sha256="labels")
        row = dict(status="OK", retrieved=["b", "a"], matches=["a"])
        with tempfile.TemporaryDirectory() as d:
            file = Path(d) / "test.json"
            log = file.with_suffix(".jsonl")
            file.write_text(json.dumps(dict(header, groups={"A": row})))
            log.write_text(json.dumps(header) + "\n" + json.dumps(dict(row, id="A")))
            self.assertEqual(comparison.read_live(file, planned, "sample", "labels")["groups"]["A"], row)
            for changeset in (dict(mode="mock"), dict(samples_sha256="other"), dict(labels_csv_sha256="other")):
                meta = dict(header, **changeset)
                file.write_text(json.dumps(dict(meta, groups={"A": row})))
                log.write_text(json.dumps(meta) + "\n" + json.dumps(dict(row, id="A")))
                with self.subTest(changeset=changeset), self.assertRaises(ValueError):
                    comparison.read_live(file, planned, "sample", "labels")
            file.write_text(json.dumps(dict(header, groups={"A": row})))
            for lines in ([], [dict(row, matches=[])], [dict(row, retrieved=["a", "b"])], [row, row]):
                log.write_text(json.dumps(header) + "".join("\n" + json.dumps(dict(r, id="A")) for r in lines))
                with self.subTest(lines=lines), self.assertRaises(ValueError):
                    comparison.read_live(file, planned, "sample", "labels")
