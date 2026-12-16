"""Exercise resumption using temporary evidence and a simulated JVM only."""
from contextlib import redirect_stdout
import hashlib
import io
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import Mock, patch

import demo
import evaluate_duplicates as evaluation
import resume_duplicates as resume


class ResumeTest(unittest.TestCase):
    def setUp(self):
        directory = TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.original = Path(directory.name) / "sample.jsonl"
        self.target = self.original.with_name("sample-resume.jsonl")
        self.header = dict(model="unit-test", date="2000-01-01T00:00:00+00:00", commit="a" * 40,
                           source_sha256=evaluation.source_digest(), samples_sha256=evaluation.SAMPLE_HASH)
        self.write_original("HTTP_403")
        self.config = self.enter_patch(demo, "campus_settings", return_value={
            "FIXHERE_AI_MODEL": "unit-test", "FIXHERE_AI_API_KEY": "fake-test-key"})
        self.runner = self.enter_patch(demo, "run", side_effect=self.fake_run)
        self.enter_patch(resume.ET, "parse", return_value=resume.ET.fromstring(
            '<testsuite><properties><property name="java.class.path" value="test"/></properties></testsuite>'))
        self.batches = []

    def enter_patch(self, obj, name, **kwargs):
        p = patch.object(obj, name, **kwargs)
        self.addCleanup(p.stop)
        return p.start()

    def write_original(self, *statuses):
        lines = [self.header] + [dict(id=f"D{i:03}", status=s) for i, s in enumerate(statuses, 1)]
        self.original.write_text("".join(json.dumps(line) + "\n" for line in lines), encoding="utf-8")

    def fake_run(self, command, *args, **kwargs):
        if command == "java":
            pairs = json.loads(kwargs["input"])
            self.batches.append([r["id"] for r in pairs])
            self.assertTrue(all("human_label" not in pair for pair in pairs))
            for pair, status in zip(pairs, ("MATCH", "TIMEOUT", "HTTP_429")):
                kwargs["stdout"].write((json.dumps(dict(id=pair["id"], status=status)) + "\n").encode())
        return Mock(stdout="b" * 40)

    def test_offline_check_does_not_read_config_or_launch_processes(self):
        with redirect_stdout(io.StringIO()) as text:
            resume.resume(self.original)
        self.assertIn("D002", text.getvalue())
        self.config.assert_not_called()
        self.runner.assert_not_called()
        self.assertFalse(self.target.exists())

    def test_network_failures_stop_without_repeating_the_failed_row(self):
        for status in ("TLS", "DNS", "CONNECT"):
            self.write_original("MATCH", status)
            _, remaining, _ = resume.plan(self.original)
            self.assertEqual(remaining[0]["id"], "D003")
            self.assertEqual(len(remaining), 22)
        self.config.assert_not_called()
        self.runner.assert_not_called()

    def test_chain_preserves_all_attempts_and_never_retries_existing_numbers(self):
        snapshot = self.original.read_bytes()
        with redirect_stdout(io.StringIO()):
            resume.resume(self.original, self.target)
            with self.assertRaises(ValueError):
                resume.resume(self.original, self.target)
            follow = self.target.with_name("sample-resume-resume.jsonl")
            resume.resume(self.target, follow)
        self.assertEqual(self.original.read_bytes(), snapshot)
        self.assertIn(snapshot.split(b"\n", 1)[1], self.target.read_bytes())
        _, labels, _, digest = evaluation.load_samples()
        self.assertEqual(self.batches, [list(labels)[1:], list(labels)[4:]])
        header, results = evaluation.read_results(follow, labels, digest)
        runs = header.pop("resumes")
        self.assertEqual(header, self.header)
        self.assertEqual([run["after"] for run in runs], ["D001", "D004"])
        self.assertEqual(runs[0]["previous_sha256"], hashlib.sha256(snapshot).hexdigest())
        self.assertEqual(list(results.values()), ["HTTP_403"] + ["MATCH", "TIMEOUT", "HTTP_429"] * 2)
        self.assertNotIn("fake-test-key", follow.read_text(encoding="utf-8"))

    def test_rejects_uncertain_stop_stale_inputs_or_unexpected_filename(self):
        with redirect_stdout(io.StringIO()), self.assertRaises(ValueError):
            resume.resume(self.original, self.target.with_name("other.jsonl"))
        for statuses in [(), ("TIMEOUT",), ("HTTP_403", "HTTP_429")]:
            self.write_original(*statuses)
            with self.assertRaises(ValueError):
                resume.resume(self.original, self.target)
        for key in ("samples_sha256", "source_sha256"):
            with patch.dict(self.header, {key: "changed"}):
                self.write_original("HTTP_403")
                with self.assertRaises(ValueError):
                    resume.resume(self.original, self.target)
        self.config.assert_not_called()
        self.runner.assert_not_called()
        self.assertFalse(self.target.exists())

    def test_rejects_model_change_before_build(self):
        self.config.return_value["FIXHERE_AI_MODEL"] = "different"
        with redirect_stdout(io.StringIO()), self.assertRaises(ValueError):
            resume.resume(self.original, self.target)
        self.runner.assert_not_called()
        self.assertFalse(self.target.exists())
