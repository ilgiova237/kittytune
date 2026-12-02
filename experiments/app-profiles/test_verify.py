import json
from pathlib import Path
import tempfile
import unittest
import zipfile

from verify import distribution, profile_rules, summarize, validate_apk, validate_profiles


class VerificationTests(unittest.TestCase):
    def test_profile_subset_ignores_execution_flags(self):
        with tempfile.TemporaryDirectory() as temporary:
            directory = Path(temporary)
            method = "Lcom/alananasss/kittytune/MainActivity;->onCreate()V\n"
            (directory / "baseline-prof.txt").write_text("HS" + method)
            (directory / "startup-prof.txt").write_text("S" + method)
            self.assertEqual(validate_profiles(directory)["startup_rules"], 1)
            (directory / "startup-prof.txt").write_text("SLmissing/Class;\n")
            with self.assertRaises(ValueError):
                validate_profiles(directory)

    def test_empty_broad_and_fixture_profiles_are_rejected(self):
        with tempfile.TemporaryDirectory() as temporary:
            path = Path(temporary) / "profile.txt"
            for content in ["# empty", "HLcom/example/**;", "HLcom/alananasss/kittytune/benchmark/FixtureActivity;"]:
                path.write_text(content)
                with self.assertRaises(ValueError):
                    profile_rules(path)

    def test_binary_limit_and_missing_metadata(self):
        with tempfile.TemporaryDirectory() as temporary:
            path = Path(temporary) / "app.apk"
            for size, metadata in [(1, True), (1_500_000, True), (1, False)]:
                with zipfile.ZipFile(path, "w") as apk:
                    apk.writestr("assets/dexopt/baseline.prof", b"p" * size)
                    if metadata:
                        apk.writestr("assets/dexopt/baseline.profm", b"m")
                if size == 1 and metadata:
                    self.assertEqual(validate_apk(path)["binary_profile_bytes"], 1)
                else:
                    with self.assertRaises((ValueError, KeyError)):
                        validate_apk(path)

    def test_percentiles_keep_raw_samples_and_reject_nonfinite(self):
        self.assertEqual(distribution([4, 1, 3, 2])["median"], 2.5)
        self.assertEqual(distribution([4, 1, 3, 2])["samples"], [4, 1, 3, 2])
        self.assertEqual(distribution(range(1, 21))["p95_nearest_rank"], 19)
        for samples in [[], [float("nan")], [float("inf")]]:
            with self.assertRaises(ValueError):
                distribution(samples)

    def test_summary_separates_rounds_and_frame_metrics(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            for round_number in range(1, 4):
                for condition in ["no-startup-none", "no-startup-baseline", "startup-baseline"]:
                    directory = root / f"round-{round_number}" / condition
                    directory.mkdir(parents=True)
                    data = {"benchmarks": [{"name": "coldLibrary", "metrics": {
                        "timeToInitialDisplayMs": {"runs": [10, 12, 14]}
                    }, "sampledMetrics": {"frameDurationCpuMs": {"runs": [[1, 2], [3]]}}}]}
                    (directory / "test-benchmarkData.json").write_text(json.dumps(data))
                    for sample in range(3):
                        (directory / f"pss-{sample}.txt").write_text(f"TOTAL PSS: {100 + sample}\n")
            result = summarize(root)["rounds"]
            self.assertEqual(len(result), 9)
            metrics = result["round-1/no-startup-none"]["metrics"]
            self.assertEqual(metrics["coldLibrary/frameDurationCpuMs"]["samples"], [1, 2, 3])
            self.assertEqual(result["round-1/no-startup-none"]["totalPssKb"]["median"], 101)
            (root / "round-1/no-startup-none/pss-0.txt").write_text("No process found")
            with self.assertRaises(ValueError):
                summarize(root)

    def test_incomplete_measurement_is_not_reported_as_success(self):
        with tempfile.TemporaryDirectory() as temporary:
            with self.assertRaises(ValueError):
                summarize(Path(temporary))


if __name__ == "__main__":
    unittest.main()
