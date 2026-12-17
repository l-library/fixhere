import csv
import hashlib
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import evaluate_grouped_duplicates as runner
import replay_grouped_duplicates as offline
import score_grouped_duplicates as grouped


class GroupedTest(unittest.TestCase):
    def test_replay_uses_archived_decisions_without_labels_or_timeout_guesses(self):
        planned = [{"id": "X", "candidates": [{"id": i} for i in ["b", "c", "a"]]},
                   {"id": "Y", "candidates": [{"id": "y"}]}]
        before = {"X": dict(status="OK", retrieved=["b", "c", "a"], matches=["a", "b"]),
                  "Y": dict(status="TIMEOUT", retrieved=["y"], matches=[])}
        with patch.object(offline, "LABELS", None):
            hits, failure = offline.responses(planned, before)
        self.assertEqual([h["candidate"] for h in hits], [2, 0])
        self.assertIsNone(failure)
        planned[0]["candidates"].reverse()
        with self.assertRaises(ValueError):
            offline.responses(planned, before)

    def test_replay_preserves_each_rounds_inputs_and_timeouts(self):
        planned = runner.inputs()
        expected = {1: {"G01", "G02", "G08"}, 2: {"G02", "G06", "G08"}}
        self.assertEqual(set(offline.ARCHIVES), set(expected))
        for number, (path, fingerprint) in offline.ARCHIVES.items():
            with self.subTest(round=number):
                raw = path.read_bytes()
                self.assertEqual(hashlib.sha256(raw).hexdigest(), fingerprint)
                data = json.loads(raw)
                self.assertEqual(data["samples_sha256"], runner.SAMPLE_HASH)
                self.assertEqual(data["labels_csv_sha256"], hashlib.sha256(runner.LABELS.read_bytes()).hexdigest())
                responses = offline.responses(planned, data["groups"])
                self.assertEqual({g["id"] for g, r in zip(planned, responses, strict=True) if r is None}, expected[number])
                self.assertEqual(responses[0], None if number == 1 else [])
                self.check_selections(data["groups"])

    def test_focus_replays_the_four_archived_groups_in_candidate_order(self):
        path, fingerprint = offline.FOCUS
        raw = path.read_bytes()
        self.assertEqual(hashlib.sha256(raw).hexdigest(), fingerprint)
        data = json.loads(raw)
        groups, _, digest = grouped.load_groups()
        self.assertEqual(data["samples_sha256"], digest)
        self.assertEqual(data["labels_csv_sha256"], hashlib.sha256(runner.LABELS.read_bytes()).hexdigest())
        labels = grouped.read_labels(runner.LABELS, set().union(*groups.values()), digest)
        subset, truth = grouped.selected_cases(groups, labels, data["selected_groups"])
        self.assertEqual(list(subset), ["G01", "G02", "G06", "G08"])
        self.assertCountEqual(truth.values(), "1" * 4 + "0" * 7 + "?")
        self.assertEqual(truth["G02C"], "?")
        planned = [g for g in runner.inputs() if g["id"] in subset]
        responses = offline.responses(planned, data["groups"])
        self.assertEqual([[m["candidate"] for m in r] for r in responses], [[1], [], [0, 2], [2]])
        self.assertEqual(len(list(offline.selections({"G08": data["groups"]["G08"]}))), 16)
        counts, errors, unavailable = grouped.evaluate(subset, truth, data["groups"])
        self.assertEqual(counts["正确率"], (9, 11))
        self.assertEqual((errors["漏报"], errors["误报"], unavailable), (["G08B"], ["G08C"], {}))

    def test_focus_requires_a_nonempty_unique_ordered_selection_of_known_groups(self):
        groups, _, _ = grouped.load_groups()
        for selection in [[], ["G08", "G08"], ["G08", "G01"], ["G13"], "G08", None]:
            with self.subTest(selection=selection), self.assertRaises(ValueError):
                grouped.selected_cases(groups, {}, selection)

    def check_selections(self, before):
        cases = list(offline.selections(before))
        for key, row in before.items():
            chosen = [tuple(batch[key]) for batch in cases if key in batch]
            if row["status"] != "OK":
                self.assertEqual(chosen, [])
                continue
            self.assertEqual(len(set(chosen)), {2: 5, 3: 16}[len(row["retrieved"])])
            self.assertEqual(len(chosen), len(set(chosen)))
            self.assertIn((), chosen)
            self.assertIn(tuple(reversed(row["retrieved"])), chosen)
        self.assertEqual(sum(map(len, cases)), 89)

    def test_group_plan_is_scoped_and_independent_of_labels(self):
        groups, _, digest = grouped.load_groups()
        with patch.object(runner, "LABELS", None):
            requests = runner.inputs()
        self.assertEqual([r["id"] for r in requests], sorted(groups))
        for request in requests:
            self.assertEqual(set(request), {"id", "description", "location", "candidates"})
            self.assertCountEqual([c["id"] for c in request["candidates"]], groups[request["id"]])
            for candidate in request["candidates"]:
                self.assertEqual(set(candidate), {"id", "category", "description", "location"})
        labels = grouped.read_labels(runner.LABELS, set().union(*groups.values()), digest)
        self.assertEqual({k for k, v in labels.items() if v == "?"}, {"G02C", "G04B", "G05A", "G09C"})
        self.assertCountEqual(labels.values(), "1" * 11 + "0" * 16 + "?" * 4)

    def test_changed_sample_and_existing_journal_prevent_requests(self):
        with tempfile.TemporaryDirectory() as d:
            sample = Path(d) / "modified.csv"
            sample.write_bytes(grouped.SAMPLES.read_bytes() + b"\n")
            with patch.object(grouped, "SAMPLES", sample), self.assertRaises(ValueError):
                runner.inputs()
            target = Path(d) / "run.json"
            target.with_suffix(".jsonl").touch()
            with patch("demo.campus_settings") as settings, self.assertRaises(ValueError):
                runner.live(target, [])
            settings.assert_not_called()

    def test_frozen_fictional_inputs_and_business_filters(self):
        groups, filtered, digest = grouped.load_groups()
        self.assertEqual(len(groups), 12)
        self.assertEqual(filtered, {"G03C", "G04C", "G07A", "G11C", "G12C"})
        self.assertEqual(sum(map(len, groups.values())), 31)
        self.assertEqual(digest, "049b2af980e905a2e01d0b0e85a71de9b4ec82f7cfd9b214b4313fcd374c8533")

    def test_separates_retrieval_misses_model_errors_unknowns_and_timeouts(self):
        groups = {"X": {"a", "b", "c", "d"}, "Y": {"e"}, "Z": {"f"}}
        labels = {"a": "1", "b": "0", "c": "1", "d": "?", "e": "1", "f": "0"}
        results = {
            "X": dict(status="OK", retrieved=["a", "b", "d"], matches=["a", "b", "d"]),
            "Y": dict(status="TIMEOUT", retrieved=["e"], matches=[]),
            "Z": dict(status="UNAVAILABLE", retrieved=["f"], matches=[]),
        }
        counts, outcomes, unavailable = grouped.evaluate(groups, labels, results)
        self.assertEqual(counts["候选召回率"], (2, 3))
        self.assertEqual(counts["有效判定覆盖率"], (3, 5))
        self.assertEqual(counts["正确率"], (1, 3))
        self.assertEqual(outcomes["误报"], ["b"])
        self.assertEqual(outcomes["漏报"], ["c"])
        self.assertEqual(unavailable, {"Y": "TIMEOUT", "Z": "UNAVAILABLE"})

    def test_checks_membership_duplicates_status_and_missing_labels(self):
        for status, retrieved, matches, label in [
            ("OK", [], ["a"], "1"), ("OK", ["other"], [], "1"), ("OK", ["a", "a"], [], "1"),
            ("OK", ["a"], ["a", "a"], "1"), ("TIMEOUT", ["a"], ["a"], "1"),
            ("OK", ["a"], [], ""), ("BAD", [], [], "0"),
        ]:
            with self.subTest(status=status, retrieved=retrieved, matches=matches), self.assertRaises(ValueError):
                grouped.evaluate({"X": {"a"}}, {"a": label},
                                 {"X": dict(status=status, retrieved=retrieved, matches=matches)})

    def test_labels_must_match_expected_ids_and_sample_hash(self):
        with tempfile.TemporaryDirectory() as d:
            path = Path(d) / "review.csv"
            for rows in [[["a", "0", "bad"]], [["b", "1", "ok"]], [["a", "1", "ok"]] * 2, []]:
                with path.open("w", newline="", encoding="utf-8") as output:
                    csv.writer(output).writerows([grouped.LABEL_FIELDS, *rows])
                with self.assertRaises(ValueError):
                    grouped.read_labels(path, {"a"}, "ok")
