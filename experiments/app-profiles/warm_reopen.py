"""Re-use verified app APKs; run only preparedLibraryReopen in balanced order."""
import hashlib
import json
import os
from pathlib import Path
import subprocess
import time
import shutil
import csv

from run import ROOT, PACKAGE, command, apk_in, verify_benchmark_target
from verify import distribution

INPUT = ROOT / "reuse-inputs"
OUT = ROOT / "verification/warm-reopen"
SOURCE = "d68eee81fb2b2df66d4faaefc920fc31ca8cb609"
HARNESS = ROOT / "experiments/warm-reopen-harness"
HASHES = {
    "no-startup": "b6c365fa698738c661e2c37a41398f023daecb337b7b1e64be6ec14d2d6f3eed",
    "startup": "84383461c481a532bd783472c529c5de6ee6fe4ecea17fb1cb35518d8f1d6d36",
}


def build_test_only():
    """Refuse a task graph that would rebuild the application or regenerate profiles."""
    # A standalone instrumentation host avoids AGP targetProjectPath pulling
    # the application back into the test APK's build dependency graph.
    source = ROOT / "baselineprofile/src/main/java/com/alananasss/kittytune/baselineprofile"
    generated = HARNESS / "build/generated/warm-src/com/alananasss/kittytune/baselineprofile"
    generated.mkdir(parents=True, exist_ok=True)
    for name in ("Journeys.kt", "WarmReopenBenchmark.kt"):
        shutil.copyfile(source / name, generated / name)
    gradle = ["./gradlew", "-p", str(HARNESS), "--console=plain", "--no-daemon", "--no-configuration-cache",
              "--max-workers=2", "-Dorg.gradle.jvmargs=-Xmx3g -Dfile.encoding=UTF-8",
              "-Pkotlin.compiler.execution.strategy=in-process",
              ":assembleDebug"]
    plan = command(gradle + ["--dry-run"], ROOT / "test-apk-plan.log")
    tasks = [line.split()[0] for line in plan.splitlines() if line.startswith(":" )]
    if ":assembleDebug" not in tasks or any(task.count(":") != 1 for task in tasks):
        raise ValueError("Refusing non-test tasks; inspect test-apk-plan.log")
    command(gradle, ROOT / "test-apk-build.log")


def summarize(output):
    result = {}
    for folder in sorted(output.glob("round-*/*")):
        files = list(folder.rglob("*benchmarkData.json"))
        if len(files) != 1:
            raise ValueError(f"Expected exactly one result JSON in {folder}")
        data = json.loads(files[0].read_text())
        benchmarks = data["benchmarks"]
        if len(benchmarks) != 1 or benchmarks[0]["name"] != "preparedLibraryReopen":
            raise ValueError("Unexpected benchmark workload")
        samples = benchmarks[0]["metrics"]["timeToInitialDisplayMs"]["runs"]
        if len(samples) != 5:
            raise ValueError("Expected five measured reopens")
        # WARM also performs an initial unmeasured measureBlock, so six setup
        # blocks are expected: three rehearsals each, without selective warming.
        preparation = list(csv.reader((folder / "preparation.csv").read_text().splitlines()))
        if preparation and preparation[0] == ["iteration", "rehearsal", "elapsedMs", "pid"]:
            preparation = preparation[1:]
        expected = [(str(iteration), str(rehearsal)) for iteration in ("null", 0, 1, 2, 3, 4)
                    for rehearsal in range(3)]
        if len(preparation) != 18 or any(len(row) != 4 for row in preparation):
            raise ValueError(f"Expected 18 preparation launches in {folder}")
        if [(row[0], row[1]) for row in preparation] != expected:
            raise ValueError(f"Wrong preparation sequence in {folder}")
        if any(not row[2].isdigit() or int(row[2]) <= 0 or not row[3].isdigit() for row in preparation):
            raise ValueError(f"Invalid preparation duration/PID in {folder}")
        if len({row[3] for row in preparation}) != 1:
            raise ValueError(f"Prepared process changed in {folder}")
        result[folder.relative_to(output).as_posix()] = distribution(samples)
    if len(result) != 6:
        raise ValueError("Expected two balanced rounds x three conditions")
    return {"scenario": "prepared graphics; TTID only; emulator; not ordinary warm-start evidence",
            "source_app_commit": SOURCE, "rounds": result,
            "review_required": "Inspect traces for first-frame GL work and compare per-round distributions; no automatic no-regression claim"}


def main():
    if OUT.exists():
        raise ValueError("Use a fresh output directory")
    OUT.mkdir(parents=True)
    tools = Path(os.environ["ANDROID_HOME"]) / "cmdline-tools/latest/bin/apkanalyzer"
    if (INPUT / "source-commit.log").read_text().strip() != SOURCE:
        raise ValueError("Wrong source app revision")
    for label, digest in HASHES.items():
        apk = INPUT / f"{label}.apk"
        if hashlib.sha256(apk.read_bytes()).hexdigest() != digest:
            raise ValueError(f"Wrong APK: {label}")
        verify_benchmark_target(tools, apk)
    test_apk = apk_in(HARNESS / "build/outputs/apk/debug")
    test_id = command([tools, "manifest", "application-id", test_apk]).strip()
    if test_id != "com.alananasss.kittytune.baselineprofile":
        raise ValueError("Unexpected test package")
    code = command([tools, "dex", "code", "--class",
                    "com.alananasss.kittytune.baselineprofile.WarmReopenBenchmark", test_apk])
    if ".class" not in code or "preparedLibraryReopen" not in code:
        raise ValueError("Focused benchmark class is missing from the test APK")
    command(["adb", "install", "-r", "-t", test_apk])
    command(["adb", "shell", "cmd", "connectivity", "airplane-mode", "enable"])
    command(["adb", "shell", "svc", "wifi", "disable"])
    command(["adb", "shell", "svc", "data", "disable"])
    command(["adb", "shell", "getprop"], OUT / "device.log")
    cases = [("no-startup-none", "no-startup", "none"),
             ("no-startup-baseline", "no-startup", "baseline"),
             ("startup-baseline", "startup", "baseline")]
    for round_index, order in enumerate((cases, list(reversed(cases))), 1):
        for label, apk_label, compilation in order:
            folder = OUT / f"round-{round_index}" / label
            remote = f"/sdcard/Android/media/{test_id}/warm-{round_index}-{label}"
            command(["adb", "install", "-r", "-d", INPUT / f"{apk_label}.apk"])
            command(["adb", "shell", "mkdir", "-p", remote])
            start = time.time()
            text = command(["adb", "shell", "am", "instrument", "-w", "-r", "--no-isolated-storage",
                            "-e", "class", "com.alananasss.kittytune.baselineprofile.WarmReopenBenchmark",
                            "-e", "compilation", compilation,
                            "-e", "androidx.benchmark.suppressErrors", "EMULATOR",
                            "-e", "additionalTestOutputDir", remote,
                            f"{test_id}/androidx.test.runner.AndroidJUnitRunner"], folder / "instrumentation.log")
            if "OK (1 test)" not in text or "FAILURES!!!" in text:
                raise ValueError(f"Reopening test failed: {folder}")
            command(["adb", "pull", f"{remote}/.", folder])
            (folder / "context.json").write_text(json.dumps({
                "app_commit": SOURCE, "apk_sha256": HASHES[apk_label],
                "test_apk_sha256": hashlib.sha256(test_apk.read_bytes()).hexdigest(),
                "compilation": compilation, "started": start, "finished": time.time(),
                "preparation_launches_per_setup": 3, "settle_ms": 1500,
            }, indent=2))
    report = summarize(OUT)
    (OUT / "summary.json").write_text(json.dumps(report, indent=2))
    print(json.dumps(report, indent=2))


if __name__ == "__main__":
    if os.environ.get("WARM_BUILD_TEST_ONLY") == "1":
        build_test_only()
    else:
        try:
            main()
        finally:
            if OUT.exists():
                with (OUT / "logcat.txt").open("w") as log:
                    try:
                        subprocess.run(["adb", "logcat", "-d"], stdout=log, stderr=subprocess.STDOUT, timeout=15)
                    except (subprocess.TimeoutExpired, OSError) as error:
                        log.write(str(error))
