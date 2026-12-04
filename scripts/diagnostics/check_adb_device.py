#!/usr/bin/env python3
"""Diagnóstico solo-lectura de dispositivo Android físico vía ADB.

Consulta ABI, modelo, Android/EMUI, memoria RAM, almacenamiento /data y estado
térmico/batería sin realizar cambios ni recopilar información personal.
"""

from __future__ import annotations

import argparse
import json
import os
import platform
import shutil
import subprocess
import sys
from pathlib import Path
from typing import Any


def locate_adb() -> str | None:
    found = shutil.which("adb")
    if found:
        return found
    candidates: list[Path] = []
    for env_key in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        if os.environ.get(env_key):
            candidates.append(Path(os.environ[env_key]) / "platform-tools" / ("adb.exe" if platform.system() == "Windows" else "adb"))
    if platform.system() == "Windows":
        candidates.extend([
            Path(r"E:\AndroidToolchain\sdk\platform-tools\adb.exe"),
            Path(r"E:\AndroidToolchain\usb-tools\platform-tools\adb.exe"),
            Path(os.environ.get("LOCALAPPDATA", "")) / "Android" / "Sdk" / "platform-tools" / "adb.exe",
        ])
    for c in candidates:
        if c.exists():
            return str(c)
    return None


def run_adb(adb: str, args: list[str], timeout: int = 12) -> tuple[int, str]:
    try:
        proc = subprocess.run([adb, *args], capture_output=True, text=True, timeout=timeout, errors="replace")
        return proc.returncode, (proc.stdout + "\n" + proc.stderr).strip()
    except Exception as exc:
        return 1, str(exc)


def parse_devices(raw: str) -> list[dict[str, str]]:
    devices: list[dict[str, str]] = []
    for line in raw.splitlines():
        line = line.strip()
        if not line or line.startswith("List of devices") or line.startswith("*"):
            continue
        parts = line.split()
        if len(parts) >= 2:
            devices.append({"serial": parts[0], "state": parts[1], "details": " ".join(parts[2:])})
    return devices


def query_device(adb: str, serial: str, package: str | None, logcat_tail: int) -> dict[str, Any]:
    def shell(cmd: str) -> str:
        _, out = run_adb(adb, ["-s", serial, "shell", cmd])
        return out

    props = {
        "manufacturer": shell("getprop ro.product.manufacturer"),
        "model": shell("getprop ro.product.model"),
        "device": shell("getprop ro.product.device"),
        "android_release": shell("getprop ro.build.version.release"),
        "sdk_int": shell("getprop ro.build.version.sdk"),
        "emui_version": shell("getprop ro.build.version.emui"),
        "abi_primary": shell("getprop ro.product.cpu.abi"),
        "abi_list": shell("getprop ro.product.cpu.abilist"),
        "hardware": shell("getprop ro.hardware"),
    }

    mem_lines = shell("grep -E '^(MemTotal|MemFree|MemAvailable|SwapTotal|SwapFree):' /proc/meminfo")
    storage_data = shell("df -h /data")
    battery = shell("dumpsys battery | grep -E 'level:|temperature:|status:|powered:'")

    info: dict[str, Any] = {
        "serial": serial,
        "properties": props,
        "meminfo_summary": mem_lines.splitlines(),
        "storage_data": storage_data.splitlines(),
        "battery_thermal": battery.splitlines(),
    }

    if package:
        info["package_meminfo_head"] = shell(f"dumpsys meminfo {package}").splitlines()[:30]
        info["package_exit_info_head"] = shell(f"dumpsys activity exit-info {package}").splitlines()[:25]

    if logcat_tail > 0:
        _, lc = run_adb(adb, ["-s", serial, "logcat", "-d", "-t", str(logcat_tail), "*:W"])
        info["logcat_warn_tail"] = lc.splitlines()[-logcat_tail:]

    return info


def main() -> int:
    parser = argparse.ArgumentParser(description="Diagnóstico ADB solo-lectura para dispositivo objetivo.")
    parser.add_argument("--package", default=None, help="Opcional: paquete Android para consultar meminfo y exit-info")
    parser.add_argument("--logcat-tail", type=int, default=0, help="Opcional: últimas N líneas >= WARN de logcat")
    parser.add_argument("--json", action="store_true")
    args = parser.parse_args()

    adb = locate_adb()
    if not adb:
        report: dict[str, Any] = {
            "adb_available": False,
            "adb_path": None,
            "status": "ADB_NOT_FOUND",
            "connected_devices": 0,
            "devices": [],
        }
        print(json.dumps(report, indent=2, ensure_ascii=False) if args.json else "ADB_NOT_FOUND: adb no detectado en PATH ni SDK.")
        return 0

    _, ver_out = run_adb(adb, ["version"])
    _, dev_out = run_adb(adb, ["devices", "-l"])
    devices = parse_devices(dev_out)
    online = [d for d in devices if d["state"] == "device"]

    details = [query_device(adb, d["serial"], args.package, args.logcat_tail) for d in online]

    report = {
        "adb_available": True,
        "adb_path": adb,
        "adb_version": ver_out.splitlines()[0] if ver_out else None,
        "status": "DEVICE_READY" if online else ("DEVICE_UNAUTHORIZED_OR_OFFLINE" if devices else "NO_DEVICE_CONNECTED"),
        "connected_devices": len(online),
        "raw_devices": devices,
        "devices": details,
    }

    if args.json:
        print(json.dumps(report, indent=2, ensure_ascii=False))
    else:
        print("=== DIAGNÓSTICO ADB ===")
        print(f"ADB: {adb} ({report['adb_version']})")
        print(f"Estado: {report['status']} | Dispositivos listos: {len(online)}")
        for d in details:
            p = d["properties"]
            print(f"- {d['serial']}: {p['manufacturer']} {p['model']} | Android {p['android_release']} (SDK {p['sdk_int']}) | EMUI: {p['emui_version']} | ABI: {p['abi_list']}")
            for m in d["meminfo_summary"]:
                print(f"    {m}")
            for b in d["battery_thermal"]:
                print(f"    {b}")
        if not online:
            print("Nota: conecta el Huawei P50 Pro por USB con Depuración USB autorizada para capturar métricas físicas.")

    return 0


if __name__ == "__main__":
    sys.exit(main())
