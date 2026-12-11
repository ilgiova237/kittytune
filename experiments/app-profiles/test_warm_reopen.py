import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import warm_reopen


class FocusedReopenTests(unittest.TestCase):
    def test_build_rejects_application_tasks_before_execution(self):
        with patch.object(warm_reopen, "command", return_value=":app:compileBenchmarkReleaseKotlin SKIPPED\n") as command:
            with self.assertRaisesRegex(ValueError, "Refusing non-test tasks"):
                warm_reopen.build_test_only()
            self.assertEqual(command.call_count, 1)

    def test_test_only_task_graph_can_build(self):
        with patch.object(warm_reopen, "command", side_effect=[":assembleDebug SKIPPED\n", "done"]) as command:
            warm_reopen.build_test_only()
            self.assertEqual(command.call_count, 2)

    def make_results(self, root):
        for i in (1, 2):
            for case in ("no-startup-none", "no-startup-baseline", "startup-baseline"):
                folder = root / f"round-{i}" / case
                folder.mkdir(parents=True)
                (folder / "sample-benchmarkData.json").write_text(json.dumps({"benchmarks": [{
                    "name": "preparedLibraryReopen", "metrics": {
                        "timeToInitialDisplayMs": {"runs": [10, 11, 12, 13, 14]}
                    }}]}))
                (folder / "preparation.csv").write_text("iteration,rehearsal,elapsedMs,pid\n" +
                    "".join(f"{iteration},{rehearsal},100,123\n" for iteration in ("null", 0, 1, 2, 3, 4) for rehearsal in range(3)))

    def test_retains_all_samples_and_rejects_missing_preparation(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            self.make_results(root)
            report = warm_reopen.summarize(root)
            self.assertEqual(len(report["rounds"]), 6)
            self.assertEqual(report["rounds"]["round-1/no-startup-none"]["samples"], [10, 11, 12, 13, 14])
            (root / "round-1/no-startup-none/preparation.csv").write_text("header\n")
            with self.assertRaisesRegex(ValueError, "18 preparation"):
                warm_reopen.summarize(root)

    def test_incomplete_comparison_is_not_success(self):
        with tempfile.TemporaryDirectory() as temporary:
            with self.assertRaisesRegex(ValueError, "two balanced rounds"):
                warm_reopen.summarize(Path(temporary))

    def test_headerless_real_output_is_validated_without_weakening_sequence(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            self.make_results(root)
            for path in root.rglob("preparation.csv"):
                path.write_text("\n".join(path.read_text().splitlines()[1:]) + "\n")
            self.assertEqual(len(warm_reopen.summarize(root)["rounds"]), 6)
            path = root / "round-1/no-startup-none/preparation.csv"
            path.write_text(path.read_text().replace("0,1,100,123", "0,0,100,123"))
            with self.assertRaisesRegex(ValueError, "Wrong preparation sequence"):
                warm_reopen.summarize(root)


if __name__ == "__main__":
    unittest.main()
