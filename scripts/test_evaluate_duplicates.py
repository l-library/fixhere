"""Offline checks with synthetic statuses. No predictions or labels are written."""
import json
import unittest
from unittest.mock import Mock, mock_open

import evaluate_duplicates as evaluation


class DuplicateEvaluationTest(unittest.TestCase):
    def test_only_eligible_pairs_are_prepared_without_labels(self):
        pairs, labels, filtered, digest = evaluation.load_samples()
        self.assertEqual(digest, evaluation.SAMPLE_HASH)
        self.assertEqual(list(labels), [f"D{i:03}" for i in range(1, 25)])
        self.assertEqual(filtered, [f"D{i:03}" for i in range(25, 31)])
        self.assertEqual([pair["id"] for pair in pairs], list(labels))
        self.assertTrue(all("human_label" not in pair for pair in pairs))

    def test_only_successful_labeled_cases_can_count_as_errors(self):
        labels = {"a": "0", "b": "1", "c": "", "d": "1", "e": "1", "f": "1", "g": "1", "h": "0"}
        statuses = {"a": "MATCH", "b": "NO_MATCH", "c": "NO_MATCH", "d": "TIMEOUT",
                    "e": "INVALID_RESPONSE", "g": "MATCH", "h": "NO_MATCH"}
        self.assertEqual(evaluation.score(labels, statuses), {
            "误报": ["a"], "漏报": ["b"], "未标注": ["c"], "超时": ["d"], "不可用": ["e"],
            "无记录": ["f"], "正确提示": ["g"], "正确排除": ["h"],
        })

    def test_replay_rejects_changed_samples_duplicate_and_unknown_ids(self):
        header = json.dumps({"samples_sha256": "same"}) + "\n"
        result = json.dumps({"id": "a", "status": "MATCH"}) + "\n"
        for digest, labels, rows in (("changed", {"a": ""}, result), ("same", {"a": ""}, result * 2),
                                     ("same", {"b": ""}, result)):
            path = Mock(open=mock_open(read_data=header + rows))
            with self.assertRaises(ValueError):
                evaluation.read_results(path, labels, digest)
