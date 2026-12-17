import contextlib
import io
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import diagnose_duplicates as runner


class DiagnosticTest(unittest.TestCase):
    def test_live_requires_sufficient_budget_and_unchanged_candidate_sets(self):
        with contextlib.redirect_stdout(io.StringIO()):
            for size, budget, experiment in [(12, 0, "fixed"), (48, 47, "fixed"), (12, 49, "fixed"),
                                             (12, 12, "all"), (12, 12, "empty")]:
                with self.assertRaises(ValueError):
                    runner.plan([None] * size, "live", budget, experiment)
            self.assertEqual(48, runner.plan([None] * 48, "live", 48, "fixed"))
            self.assertEqual(0, runner.plan([None] * 48, "offline", 0, "all"))

    def test_pin_checked_before_any_model_configuration(self):
        with tempfile.TemporaryDirectory() as d, patch("demo.campus_settings") as campus:
            (Path(d) / "统一输入.json").write_text("[]", encoding="utf-8")
            with self.assertRaises(ValueError):
                runner.load(Path(d), "J")
            campus.assert_not_called()

    def test_layout_only_selects_two_booleans_and_rejects_mixed_batch(self):
        groups = [{"id": "G01"}, {"id": "J01"}]
        meta = {"hashes": runner.INPUTS, "order": ["G01", "J01"]}

        def trace(key, reverse):
            fields = dict(locationText="west", description="example")
            payload = dict(candidates=[fields], report=fields)
            if reverse:
                payload = dict(reversed(list(payload.items())))
            messages = [{}, {"content": json.dumps(payload)}]
            return dict(id=key, request=dict(messages=messages))

        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "trace.jsonl"
            for reverse in (False, True):
                records = [meta, trace("G01", False), trace("J01", reverse)]
                path.write_text("\n".join(map(json.dumps, records)), encoding="utf-8")
                if reverse:
                    with self.assertRaises(ValueError):
                        runner.layouts(path, groups)
                else:
                    self.assertEqual([(True, True)], runner.layouts(path, groups))

    def test_only_the_fixed_ids_define_mock_answers(self):
        group = dict(id="Z", candidates=[dict(id="Z72"), dict(id="Z24"), dict(id="Z01")])
        with patch.object(runner.HTTPServer, "__init__", return_value=None):
            replay = runner.Replay([group], {"Z": ["Z01", "Z72"]}, "fixed")
        self.assertEqual([2, 0], [v["candidate"] for v in replay.replies[0]])

    def test_layout_reads_complete_protocol_without_importing_any_comparison_text(self):
        fields = dict(description="example", locationText="west")
        candidate = dict(candidate=0, **fields, comparison="local comparison")
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "trace.jsonl"
            for i in [0, 1, False]:
                candidate["candidate"] = i
                payload = dict(report=fields, candidates=[candidate])
                records = [dict(hashes=runner.INPUTS, order=["H01"]),
                           dict(id="H01", request=dict(messages=[{}, dict(content=json.dumps(payload))]))]
                path.write_text("\n".join(map(json.dumps, records)), encoding="utf-8")
                if type(i) is int and i == 0:
                    self.assertEqual([(False, False)], runner.layouts(path, [{"id": "H01"}]))
                else:
                    with self.assertRaises(ValueError):
                        runner.layouts(path, [{"id": "H01"}])

    def test_complete_fixture_covers_all_indices_without_inventing_explicit_negatives(self):
        group = dict(id="Z", candidates=[dict(id="Z72"), dict(id="Z24"), dict(id="Z01")])
        with patch.object(runner.HTTPServer, "__init__", return_value=None):
            for experiment, expected in [("fixed", ["UNKNOWN", "SAME_FIXTURE", "UNKNOWN"]),
                                         ("all", ["SAME_FIXTURE"] * 3), ("empty", ["UNKNOWN"] * 3)]:
                replay = runner.Replay([group], {"Z": ["Z24"]}, experiment, complete=True)
                self.assertEqual([dict(candidate=i, decision=value) for i, value in enumerate(expected)],
                                 replay.replies[0])
