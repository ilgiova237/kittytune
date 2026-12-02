"""Validate captured profiles and retain unaggregated Macrobenchmark/PSS samples."""
import argparse
import json
import math
from pathlib import Path
import re
import statistics
import zipfile


def profile_rules(path):
    rules = set()
    for line in path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line or line.startswith("#"):
            continue
        if not re.match(r"^[HSP]*L[^;]+;", line) or "*" in line:
            raise ValueError(f"Invalid or overly broad profile rule in {path}: {line}")
        if "com/alananasss/kittytune/benchmark/" in line:
            raise ValueError("Benchmark fixture leaked into the application profile")
        rules.add(re.sub(r"^[HSP]+(?=L)", "", line))
    if not rules:
        raise ValueError(f"Empty profile: {path}")
    return rules


def validate_profiles(directory):
    baseline = profile_rules(directory / "baseline-prof.txt")
    startup = profile_rules(directory / "startup-prof.txt")
    if not startup <= baseline:
        raise ValueError("Startup rules must also be present in the Baseline Profile")
    if not any("Lcom/alananasss/kittytune/MainActivity;" in r for r in startup):
        raise ValueError("Startup Profile did not capture MainActivity")
    return {"baseline_rules": len(baseline), "startup_rules": len(startup)}


def validate_apk(path):
    with zipfile.ZipFile(path) as apk:
        size = apk.getinfo("assets/dexopt/baseline.prof").file_size
        if not 0 < size < 1_500_000:
            raise ValueError(f"Invalid binary Baseline Profile size: {size}")
        if apk.getinfo("assets/dexopt/baseline.profm").file_size == 0:
            raise ValueError("Missing profile metadata")
    return {"apk_bytes": path.stat().st_size, "binary_profile_bytes": size}


def distribution(values):
    values = [float(v) for v in values]
    if not values or not all(math.isfinite(v) for v in values):
        raise ValueError("Expected nonempty, finite numeric samples")
    ordered = sorted(values)
    return {
        "samples": values,
        "count": len(values),
        "median": statistics.median(values),
        "p95_nearest_rank": ordered[math.ceil(0.95 * len(ordered)) - 1],
        "min": ordered[0],
        "max": ordered[-1],
    }


def summarize(directory):
    results = {}
    for condition_dir in sorted(directory.glob("round-*/*")):
        if not condition_dir.is_dir():
            continue
        metrics = {}
        for path in sorted(condition_dir.rglob("*benchmarkData.json")):
            data = json.loads(path.read_text(encoding="utf-8"))
            for benchmark in data["benchmarks"]:
                for name, value in benchmark.get("metrics", {}).items():
                    key = f'{benchmark["name"]}/{name}'
                    metrics.setdefault(key, []).extend(value["runs"])
                # Frame metrics have one list per iteration, rather than one scalar.
                for name, value in benchmark.get("sampledMetrics", {}).items():
                    key = f'{benchmark["name"]}/{name}'
                    metrics.setdefault(key, []).extend(
                        frame for iteration in value["runs"] for frame in iteration
                    )
        if not metrics:
            raise ValueError(f"No Macrobenchmark metrics in {condition_dir}")
        pss = []
        for path in sorted(condition_dir.rglob("pss-*.txt")):
            match = re.search(r"TOTAL PSS:\s+(\d+)", path.read_text(encoding="utf-8"))
            if not match:
                raise ValueError(f"Missing TOTAL PSS in {path}")
            pss.append(int(match[1]))
        if len(pss) != 3:
            raise ValueError(f"Expected 3 fresh-process PSS samples in {condition_dir}")
        results[condition_dir.relative_to(directory).as_posix()] = {
            "metrics": {key: distribution(values) for key, values in metrics.items()},
            "totalPssKb": distribution(pss),
        }
    if len(results) != 9:
        raise ValueError(f"Expected 3 alternating rounds x 3 conditions; got {len(results)}")
    return {
        "environment": "API 35 x86_64 emulator; exploratory, not physical-device evidence",
        "startup_metric": "TTID; the app does not currently report TTFD",
        "notes": [
            "Compare rounds separately; no automatic speedup or memory-reduction claim.",
            "Frame p95 is a distribution of rendered frames, not a startup percentile.",
            "Cold means process-cold; fixture setup and filesystem caches are shared.",
            "none vs baseline uses the same APK; startup layout uses two APKs.",
            "no-startup excludes only the new app Startup Profile, not library profiles.",
        ],
        "rounds": results,
    }


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("command", choices=["profiles", "apk", "summarize"])
    parser.add_argument("path", type=Path)
    args = parser.parse_args()
    functions = {"profiles": validate_profiles, "apk": validate_apk, "summarize": summarize}
    print(json.dumps(functions[args.command](args.path), indent=2, allow_nan=False))
