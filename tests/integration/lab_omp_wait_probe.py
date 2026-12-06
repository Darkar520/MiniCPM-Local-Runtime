"""Run the ARM64 OpenMP wait probe with the libomp from a known lab APK."""

import argparse
import hashlib
import json
from pathlib import Path
import re
import statistics
import subprocess
import tempfile
import zipfile


def sha256(data):
    return hashlib.sha256(data).hexdigest()


def adb(executable, *arguments):
    return subprocess.run(
        [str(executable), "-d", *arguments], check=True, timeout=30,
        text=True, capture_output=True, encoding="utf-8", errors="replace",
    )


def measure(executable, remote, policy, blocktime):
    assignments = [f"LD_LIBRARY_PATH={remote}", f"OMP_WAIT_POLICY={policy}"]
    if blocktime is not None:
        assignments.append(f"KMP_BLOCKTIME={blocktime}")
    command = " ".join(["env", "-i", *assignments, f"{remote}/probe"])
    result = adb(executable, "shell", command)
    meta = next(line for line in result.stdout.splitlines() if line.startswith("META "))
    metadata = dict(field.split("=", 1) for field in meta.split()[1:])
    samples = {}
    for match in re.finditer(r"^WAIT round=(\d+) worker=(\d+) wall_ns=(\d+) cpu_ns=(\d+)$",
                             result.stdout, re.MULTILINE):
        round_number, worker, wall_ns, cpu_ns = map(int, match.groups())
        samples[round_number, worker] = (cpu_ns, wall_ns)
    expected_samples = {(round_number, worker) for round_number in range(9) for worker in range(1, 4)}
    if set(samples) != expected_samples or not all(0 <= cpu_ns <= wall_ns and wall_ns > 0
                                                   for cpu_ns, wall_ns in samples.values()):
        raise ValueError(f"Invalid wait samples at {policy}/{blocktime}:\n{result.stdout}")
    expected_blocktime = "unset" if blocktime is None else str(blocktime)
    if metadata["requested_policy"] != policy or metadata["requested_blocktime"] != expected_blocktime:
        raise ValueError(f"Unexpected policy receipt: {meta}")
    ratio = statistics.median(cpu_ns / wall_ns for (round_number, _), (cpu_ns, wall_ns) in samples.items()
                              if round_number > 0)
    return {"command": command, "metadata": metadata, "median_cpu_to_wall": ratio,
            "stdout": result.stdout, "stderr": result.stderr}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--adb", type=Path, required=True)
    parser.add_argument("--apk", type=Path, required=True)
    parser.add_argument("--probe", type=Path, required=True)
    parser.add_argument("--evidence", type=Path, required=True)
    args = parser.parse_args()

    with zipfile.ZipFile(args.apk) as apk:
        library = apk.read("lib/arm64-v8a/libomp.so")
    library_hash = sha256(library)
    if library_hash != "268e38fc67be1ca5159b04d2ddfc6ded1e417bb1d00ec3e3f8f832f432319cd3":
        raise SystemExit(f"Unexpected libomp: {library_hash}")

    device = adb(args.adb, "shell", "getprop ro.product.model").stdout.strip()
    if device != "JAD-LX9":
        raise SystemExit(f"Expected the Huawei P50 Pro, found {device!r}")
    remote = adb(args.adb, "shell", "mktemp -d /data/local/tmp/minicpm-omp.XXXXXX").stdout.strip()
    if re.fullmatch(r"/data/local/tmp/minicpm-omp\.[A-Za-z0-9]{6}", remote) is None:
        raise SystemExit(f"Unexpected temporary directory: {remote!r}")

    probe_hash = sha256(args.probe.read_bytes())
    evidence = {"device": device, "apk_sha256": sha256(args.apk.read_bytes()), "libomp_sha256": library_hash,
                "probe_sha256": probe_hash, "trials": []}
    trials = evidence["trials"]
    try:
        with tempfile.TemporaryDirectory(prefix="minicpm-omp-") as staging:
            local_library = Path(staging) / "libomp.so"
            local_library.write_bytes(library)
            adb(args.adb, "push", str(local_library), f"{remote}/libomp.so")
            adb(args.adb, "push", str(args.probe), f"{remote}/probe")
        hashes = adb(args.adb, "shell", f"sha256sum {remote}/probe {remote}/libomp.so").stdout.splitlines()
        if [line.split()[0] for line in hashes] != [probe_hash, library_hash]:
            raise ValueError(f"Unexpected probe and library receipts: {hashes}")
        evidence["device_hashes"] = hashes
        adb(args.adb, "shell", f"chmod 700 {remote}/probe")
        for policy, blocktime in [("ACTIVE", None), ("PASSIVE", None), ("PASSIVE", None),
                                  ("ACTIVE", None), ("ACTIVE", 0)]:
            trials.append(measure(args.adb, remote, policy, blocktime))
    except (ValueError, StopIteration, subprocess.SubprocessError) as error:
        evidence["measurement_error"] = str(error)
        if getattr(error, "stderr", None):
            evidence["measurement_stderr"] = error.stderr
        return 2
    finally:
        try:
            adb(args.adb, "shell", f"rm -f {remote}/probe {remote}/libomp.so && rmdir {remote}")
        except subprocess.SubprocessError as error:
            evidence["cleanup_error"] = str(error)
        args.evidence.write_text(json.dumps(evidence, indent=2) + "\n", encoding="utf-8")

    active_first, passive_first, passive_second, active_second, active_zero = trials
    checks = {
        "new_process_each_time": len({row["metadata"]["pid"] for row in trials}) == len(trials),
        "passive_default_blocktime_zero": all(row["metadata"]["effective_blocktime_ms"] == "0"
                                             for row in (passive_first, passive_second)),
        "lower_passive_cpu_wait_both_pairs": all(passive["median_cpu_to_wall"] < active["median_cpu_to_wall"]
                                                for passive, active in [(passive_first, active_first),
                                                                        (passive_second, active_second)]),
        "explicit_zero_reduced_active_wait": active_zero["metadata"]["effective_blocktime_ms"] == "0"
        and active_zero["median_cpu_to_wall"] < min(active_first["median_cpu_to_wall"],
                                                    active_second["median_cpu_to_wall"]),
    }
    evidence["checks"] = checks
    args.evidence.write_text(json.dumps(evidence, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(checks, indent=2))
    return 0 if all(checks.values()) and "cleanup_error" not in evidence else 1


if __name__ == "__main__":
    raise SystemExit(main())
