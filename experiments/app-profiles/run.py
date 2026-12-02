"""Capture real profiles, build two R8 APKs, then run a balanced comparison on an emulator.

Requires a disposable connected API 35 device. Never installs the production application.
"""
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import time
import zipfile

from verify import summarize, validate_apk, validate_profiles

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / "verification/app-profiles"
PROFILES = ROOT / "app/src/main/generated/baselineProfiles"
PACKAGE = "com.alananasss.kittytune.benchmark"
GRADLE = [
    "./gradlew", "--stacktrace", "--console=plain", "--no-daemon",
    "--no-configuration-cache", "--max-workers=2",
    "-Dorg.gradle.jvmargs=-Xmx3g -XX:MaxMetaspaceSize=768m -Dfile.encoding=UTF-8",
    "-Pkotlin.compiler.execution.strategy=in-process",
    "-PkittytuneVersionCode=60000000",
]


def command(args, log=None):
    print("+", " ".join(map(str, args)), flush=True)
    if log:
        log.parent.mkdir(parents=True, exist_ok=True)
        # Stream compilation/instrumentation progress and preserve the original error,
        # even when a long Gradle stack trace follows it or cleanup is interrupted.
        lines = []
        with log.open("w", encoding="utf-8") as destination:
            with subprocess.Popen(list(map(str, args)), cwd=ROOT, text=True,
                                  stdout=subprocess.PIPE, stderr=subprocess.STDOUT) as process:
                for line in process.stdout:
                    destination.write(line)
                    destination.flush()
                    sys.stdout.write(line)
                    sys.stdout.flush()
                    lines.append(line)
                process.wait()
        output = "".join(lines)
    else:
        process = subprocess.run(list(map(str, args)), cwd=ROOT, text=True,
                                 stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=120)
        output = process.stdout
    if process.returncode:
        if not log:
            print(output, flush=True)
        raise RuntimeError(f"Command failed with exit code {process.returncode}")
    return output


def apk_in(folder, universal=False):
    candidates = [p for p in folder.rglob("*.apk") if not universal or "universal" in p.name]
    if len(candidates) != 1:
        raise ValueError(f"Expected one APK in {folder}, got {candidates}")
    return candidates[0]


def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def verify_benchmark_target(tools, apk):
    application_id = command([tools, "manifest", "application-id", apk]).strip()
    if application_id != PACKAGE:
        raise ValueError(f"Refusing to install unexpected package: {application_id}")
    if command([tools, "manifest", "debuggable", apk]).strip() != "false":
        raise ValueError("Benchmark target must be non-debuggable")
    manifest = command([tools, "manifest", "print", apk])
    if "FixtureReceiver" not in manifest or "profileable" not in manifest:
        raise ValueError("Benchmark target is missing fixture/profileable configuration")
    fixture = "com.alananasss.kittytune.benchmark.FixtureReceiver"
    bytecode = command([tools, "dex", "code", "--class", fixture, apk])
    if ".class" not in bytecode or "Lcom/alananasss/kittytune/benchmark/FixtureReceiver;" not in bytecode:
        raise ValueError("FixtureReceiver is declared in the manifest but missing from DEX")


def main():
    if OUT.exists() and any(OUT.iterdir()):
        raise ValueError(f"Use a fresh checkout/output directory to avoid mixing old results: {OUT}")
    OUT.mkdir(parents=True, exist_ok=True)
    tools = Path(os.environ["ANDROID_HOME"]) / "cmdline-tools/latest/bin/apkanalyzer"
    command(["adb", "shell", "cmd", "connectivity", "airplane-mode", "enable"])
    command(["adb", "shell", "svc", "wifi", "disable"])
    command(["adb", "shell", "svc", "data", "disable"])
    command(["adb", "shell", "getprop"], OUT / "device-properties.log")
    command(["git", "rev-parse", "HEAD"], OUT / "source-commit.log")
    # Fail before instrumentation if a source-set/configuration error leaves only
    # the fixture's manifest declaration in the APK, without its Kotlin class.
    command(GRADLE + [":app:assembleNonMinifiedRelease"], OUT / "build-capture-target.log")
    capture_target = apk_in(ROOT / "app/build/outputs/apk/nonMinifiedRelease", universal=True)
    verify_benchmark_target(tools, capture_target)
    command(GRADLE + [":app:generateBaselineProfile"], OUT / "generate.log")
    validation = validate_profiles(PROFILES)
    shutil.copytree(PROFILES, OUT / "generated-profiles", dirs_exist_ok=True)

    # Keep Baseline rules and all other inputs identical. Removing only the app's
    # startup input avoids relying on obsolete/experimental AGP feature switches.
    startup = PROFILES / "startup-prof.txt"
    saved_startup = startup.read_bytes()
    apks = {}
    try:
        for label in ["no-startup", "startup"]:
            if label == "no-startup":
                startup.unlink()
            else:
                startup.write_bytes(saved_startup)
            command(GRADLE + [":app:assembleBenchmarkRelease", ":baselineprofile:assembleBenchmarkRelease"],
                    OUT / f"build-{label}.log")
            apk = apk_in(ROOT / "app/build/outputs/apk/benchmarkRelease", universal=True)
            target = OUT / f"{label}.apk"
            shutil.copyfile(apk, target)
            verify_benchmark_target(tools, target)
            apks[label] = target
            with zipfile.ZipFile(target) as archive:
                dex_hashes = {
                    name: hashlib.sha256(archive.read(name)).hexdigest()
                    for name in archive.namelist() if name.endswith(".dex")
                }
            validation[label] = {**validate_apk(target), "sha256": sha(target), "dex_sha256": dex_hashes}
    finally:
        startup.write_bytes(saved_startup)
    validation["dex_changed"] = validation["no-startup"]["dex_sha256"] != validation["startup"]["dex_sha256"]

    # The release build must consume these profiles without including test entry points.
    command(GRADLE + [":app:assembleRelease"], OUT / "build-release.log")
    release = apk_in(ROOT / "app/build/outputs/apk/release", universal=True)
    manifest = command([tools, "manifest", "print", release])
    if "FixtureReceiver" in manifest or "FixtureActivity" in manifest or ".benchmark\"" in manifest:
        raise ValueError("Benchmark-only configuration leaked into release")
    validation["release"] = validate_apk(release)
    (OUT / "validation.json").write_text(json.dumps(validation, indent=2), encoding="utf-8")

    test_apk = apk_in(ROOT / "baselineprofile/build/outputs/apk/benchmarkRelease")
    test_id = command([tools, "manifest", "application-id", test_apk]).strip()
    command(["adb", "install", "-r", "-t", test_apk])
    cases = [("no-startup-none", "no-startup", "none"),
             ("no-startup-baseline", "no-startup", "baseline"),
             ("startup-baseline", "startup", "baseline")]
    for round_index in range(3):
        order = cases[round_index:] + cases[:round_index]
        for label, apk_label, compilation in order:
            directory = OUT / f"round-{round_index + 1}" / label
            directory.mkdir(parents=True, exist_ok=True)
            command(["adb", "install", "-r", "-d", apks[apk_label]])
            remote = f"/sdcard/Android/media/{test_id}/{directory.parent.name}-{label}"
            command(["adb", "shell", "mkdir", "-p", remote])
            started = time.time()
            result = command([
                "adb", "shell", "am", "instrument", "-w", "-r", "--no-isolated-storage",
                "-e", "class", "com.alananasss.kittytune.baselineprofile.AppBenchmarks",
                "-e", "compilation", compilation,
                "-e", "androidx.benchmark.suppressErrors", "EMULATOR",
                "-e", "additionalTestOutputDir", remote,
                f"{test_id}/androidx.test.runner.AndroidJUnitRunner",
            ], directory / "instrumentation.log")
            # am instrument may return exit code zero even for failing JUnit tests.
            if "OK (5 tests)" not in result or "FAILURES!!!" in result:
                raise ValueError(f"Instrumentation failed; see {directory}")
            command(["adb", "pull", f"{remote}/.", directory])
            (directory / "context.json").write_text(json.dumps({
                "apk_sha256": sha(apks[apk_label]), "compilation": compilation,
                "started_unix": started, "finished_unix": time.time(),
                "round": round_index + 1, "condition": label,
            }, indent=2), encoding="utf-8")
    (OUT / "summary.json").write_text(json.dumps(summarize(OUT), indent=2), encoding="utf-8")
    print(f"Raw results, profiles and comparison: {OUT}", flush=True)


if __name__ == "__main__":
    try:
        main()
    finally:
        # android-emulator-runner shuts the emulator down as soon as the script
        # returns. Collect diagnostics here, with a bound, while it still exists.
        if OUT.is_dir():
            with (OUT / "emulator.log").open("w", encoding="utf-8") as device_log:
                try:
                    subprocess.run(["adb", "logcat", "-d"], stdout=device_log,
                                   stderr=subprocess.STDOUT, timeout=15, check=False)
                except (subprocess.TimeoutExpired, OSError) as error:
                    device_log.write(f"\nDiagnostic capture unavailable: {error}\n")
