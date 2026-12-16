import unittest

from compare_duplicates import changes, metrics, ratio, valid


class ComparisonTest(unittest.TestCase):
    def test_timeout_is_not_a_correction_or_a_regression(self):
        labels = {"a": "1", "b": "0", "c": "1", "d": "0", "e": "", "f": "1"}
        before = {"a": "NO_MATCH", "b": "MATCH", "c": "MATCH", "d": "TIMEOUT", "e": "MATCH"}
        after = {"a": "TIMEOUT", "b": "NO_MATCH", "c": "NO_MATCH", "d": "NO_MATCH", "e": "NO_MATCH"}
        shared = valid(labels, before) & valid(labels, after)
        self.assertEqual(shared, {"b", "c"})
        self.assertEqual(changes(labels, before, after),
                         {"纠正": ["b"], "新增错误": ["c"], "仅前轮有效": ["a"], "仅后轮有效": ["d"]})
        self.assertEqual(metrics(labels, after, shared)["正确率"], (1, 2))
        self.assertEqual(metrics(labels, after, shared)["误报率"], (0, 1))
        self.assertEqual(metrics(labels, after, shared)["漏报率"], (1, 1))

    def test_absent_negatives_and_empty_overlap_have_no_rate(self):
        result = metrics({"a": "1"}, {"a": "MATCH"}, {"a"})
        self.assertEqual(ratio(*result["误报率"]), "无法计算")
        self.assertEqual(ratio(*metrics({}, {}, set())["正确率"]), "无法计算")
