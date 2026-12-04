#!/usr/bin/env python3
"""Diagnóstico solo-lectura del entorno de desarrollo, Android SDK/NDK y plataformas IA.

No modifica archivos, no altera configuraciones globales ni recopila credenciales o secretos.
"""

from __future__ import annotations

import argparse
import ctypes
import json
import os
import platform
import shutil
import subprocess
import sys
from pathlib import Path
from typing import Any

REQUIRED_NDK = "27.0.12077973"
REQUIRED_CMAKE = "4.1.2"
REQUIRED_PLATFORM = "android-36.1"


def run_first_line(cmd: list[str], env: dict[str, str] | None = None, timeout: int = 12) -> str | None:
    try:
        proc = subprocess.run(
            cmd,
            capture_output=True,
            text=True,
            timeout=timeout,
            env=env,
            errors="replace",
        )
        out = (proc.stdout + "\n" + proc.stderr).strip()
        for line in out.splitlines():
            if line.strip():
                return line.strip()
        return ""
    except Exception:
        return None


def get_ram_gb() -> float | None:
    if platform.system() == "Windows":
        class MEMORYSTATUSEX(ctypes.Structure):
            _fields_ = [
                ("dwLength", ctypes.c_ulong),
                ("dwMemoryLoad", ctypes.c_ulong),
                ("ullTotalPhys", ctypes.c_ulonglong),
                ("ullAvailPhys", ctypes.c_ulonglong),
                ("ullTotalPageFile", ctypes.c_ulonglong),
                ("ullAvailPageFile", ctypes.c_ulonglong),
                ("ullTotalVirtual", ctypes.c_ulonglong),
                ("ullAvailVirtual", ctypes.c_ulonglong),
                ("ullAvailExtendedVirtual", ctypes.c_ulonglong),
            ]
        stat = MEMORYSTATUSEX()
        stat.dwLength = ctypes.sizeof(MEMORYSTATUSEX)
        if ctypes.windll.kernel32.GlobalMemoryStatusEx(ctypes.byref(stat)):
            return round(stat.ullTotalPhys / (1024 ** 3), 2)
    else:
        meminfo = Path("/proc/meminfo")
        if meminfo.exists():
            for line in meminfo.read_text(errors="replace").splitlines():
                if line.startswith("MemTotal:"):
                    kb = int(line.split()[1])
                    return round(kb / (1024 ** 2), 2)
    return None


def disk_free_gb(path: Path) -> float | None:
    try:
        usage = shutil.disk_usage(path)
        return round(usage.free / (1024 ** 3), 2)
    except Exception:
        return None


def find_first_existing(candidates: list[Path]) -> Path | None:
    for c in candidates:
        if c.exists():
            return c
    return None


def detect_android_sdk() -> dict[str, Any]:
    env_home = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    candidates: list[Path] = []
    if env_home:
        candidates.append(Path(env_home))
    if platform.system() == "Windows":
        local_app = Path(os.environ.get("LOCALAPPDATA", ""))
        candidates.extend([
            Path(r"E:\AndroidToolchain\sdk"),
            local_app / "Android" / "Sdk",
            Path(r"C:\Android\Sdk"),
        ])
    else:
        candidates.extend([Path.home() / "Android" / "Sdk", Path("/opt/android-sdk")])

    sdk_root = find_first_existing(candidates)
    info: dict[str, Any] = {
        "env_ANDROID_HOME": os.environ.get("ANDROID_HOME"),
        "env_ANDROID_SDK_ROOT": os.environ.get("ANDROID_SDK_ROOT"),
        "detected_sdk_root": str(sdk_root) if sdk_root else None,
        "adb_path": None,
        "adb_version": None,
        "platforms": [],
        "build_tools": [],
        "ndk_versions": [],
        "cmake_versions": [],
        "required_ndk_present": False,
        "required_cmake_present": False,
        "required_platform_present": False,
    }
    if not sdk_root:
        return info

    adb_bin = sdk_root / "platform-tools" / ("adb.exe" if platform.system() == "Windows" else "adb")
    if adb_bin.exists():
        info["adb_path"] = str(adb_bin)
        info["adb_version"] = run_first_line([str(adb_bin), "version"])

    for key, sub in (
        ("platforms", "platforms"),
        ("build_tools", "build-tools"),
        ("ndk_versions", "ndk"),
        ("cmake_versions", "cmake"),
    ):
        d = sdk_root / sub
        if d.exists():
            info[key] = sorted(p.name for p in d.iterdir() if p.is_dir())

    info["required_ndk_present"] = REQUIRED_NDK in info["ndk_versions"]
    info["required_cmake_present"] = REQUIRED_CMAKE in info["cmake_versions"]
    info["required_platform_present"] = REQUIRED_PLATFORM in info["platforms"]
    return info


def detect_jdk() -> dict[str, Any]:
    candidates: list[Path] = []
    if os.environ.get("JAVA_HOME"):
        candidates.append(Path(os.environ["JAVA_HOME"]))
    java_in_path = shutil.which("java")
    if java_in_path:
        candidates.append(Path(java_in_path).resolve().parent.parent)
    if platform.system() == "Windows":
        candidates.extend([
            Path(r"E:\Tools\jdk-21.0.12.1+1"),
            Path(r"C:\Program Files\Android\Android Studio\jbr"),
        ])
    jdk_home = find_first_existing(candidates)
    java_exe = None
    version = None
    if jdk_home:
        candidate_bin = jdk_home / "bin" / ("java.exe" if platform.system() == "Windows" else "java")
        if candidate_bin.exists():
            java_exe = str(candidate_bin)
            version = run_first_line([java_exe, "-version"])
    return {
        "env_JAVA_HOME": os.environ.get("JAVA_HOME"),
        "detected_jdk_home": str(jdk_home) if jdk_home else None,
        "java_exe": java_exe,
        "version": version,
    }


def detect_ai_platforms() -> dict[str, Any]:
    local_app = Path(os.environ.get("LOCALAPPDATA", ""))
    home = Path.home()

    codex_cli = shutil.which("codex")
    agy_cli = shutil.which("agy")
    opencode_cli = shutil.which("opencode")

    antigravity_app = local_app / "Programs" / "Antigravity" / "Antigravity.exe"
    zcode_app = local_app / "Programs" / "ZCode" / "ZCode.exe"

    # Detect Codex Desktop via WindowsApps (fallback to Get-AppxPackage because WindowsApps denies directory listing)
    codex_desktop_exe = None
    codex_desktop_cli_ver = None
    codex_desktop_pkg_ver = None
    if platform.system() == "Windows":
        appx_out = run_first_line(
            [
                "powershell",
                "-NoProfile",
                "-Command",
                "Get-AppxPackage OpenAI.Codex | Select-Object -First 1 | ForEach-Object { $_.Version + '|' + $_.InstallLocation }",
            ],
            timeout=10,
        )
        if appx_out and "|" in appx_out:
            codex_desktop_pkg_ver, install_loc = appx_out.split("|", 1)
            candidate = Path(install_loc.strip()) / "app" / "resources" / "codex.exe"
            if candidate.exists():
                codex_desktop_exe = str(candidate)
                codex_desktop_cli_ver = run_first_line([str(candidate), "--version"])

    return {
        "antigravity": {
            "desktop_detected": antigravity_app.exists(),
            "cli_path": agy_cli,
            "cli_version": run_first_line([agy_cli, "--version"]) if agy_cli else None,
            "global_config_dir_exists": (home / ".gemini" / "config").exists(),
        },
        "codex": {
            "npm_cli_path": codex_cli,
            "npm_cli_version": run_first_line([codex_cli, "--version"]) if codex_cli else None,
            "desktop_app_version": codex_desktop_pkg_ver,
            "desktop_bundled_cli_path": codex_desktop_exe,
            "desktop_bundled_cli_version": codex_desktop_cli_ver,
            "global_config_dir_exists": (home / ".codex").exists(),
        },
        "glm_zcode": {
            "desktop_detected": zcode_app.exists(),
            "desktop_path": str(zcode_app) if zcode_app.exists() else None,
            "global_config_dir_exists": (home / ".zcode").exists(),
            "secondary_opencode_path": opencode_cli,
            "secondary_opencode_version": run_first_line([opencode_cli, "--version"]) if opencode_cli else None,
        },
    }


def main() -> int:
    parser = argparse.ArgumentParser(description="Diagnóstico de entorno para MiniCPM Local Runtime.")
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parents[2])
    parser.add_argument("--json", action="store_true")
    args = parser.parse_args()

    root = args.root.resolve()
    cli_versions: dict[str, dict[str, Any]] = {}
    for name, flag in (
        ("git", "--version"),
        ("gh", "--version"),
        ("python", "--version"),
        ("node", "--version"),
        ("npm", "--version"),
        ("ninja", "--version"),
        ("cmake", "--version"),
        ("gradle", "--version"),
        ("curl.exe" if platform.system() == "Windows" else "curl", "--version"),
    ):
        found = shutil.which(name)
        cli_versions[name] = {
            "path": found,
            "version": run_first_line([found, flag]) if found else None,
        }

    android_sdk = detect_android_sdk()
    jdk = detect_jdk()
    platforms = detect_ai_platforms()

    missing_native: list[str] = []
    if not android_sdk["detected_sdk_root"]:
        missing_native.append("Android SDK")
    if not android_sdk["required_ndk_present"]:
        missing_native.append(f"Android NDK {REQUIRED_NDK}")
    if not android_sdk["required_cmake_present"]:
        missing_native.append(f"SDK CMake {REQUIRED_CMAKE}")
    if not android_sdk["required_platform_present"]:
        missing_native.append(f"Android Platform {REQUIRED_PLATFORM}")
    if not jdk["java_exe"]:
        missing_native.append("JDK 21")

    ws_str = str(root)
    path_warnings: list[str] = []
    if " " in ws_str:
        path_warnings.append("La ruta del workspace contiene espacios (riesgo en CMake/NDK Windows).")
    if "onedrive" in ws_str.lower():
        path_warnings.append("El workspace está dentro de OneDrive (riesgo de bloqueos de archivos en compilaciones Gradle/NDK).")

    disks: dict[str, float | None] = {"workspace_drive_free_gb": disk_free_gb(root)}
    if platform.system() == "Windows":
        for drv in ("C:\\", "E:\\"):
            if Path(drv).exists():
                disks[f"{drv[0]}_free_gb"] = disk_free_gb(Path(drv))
        if disks.get("C_free_gb") is not None and (disks["C_free_gb"] or 0) < 20.0:
            path_warnings.append(f"Espacio libre bajo en C: ({disks['C_free_gb']} GB < 20 GB recomendados para builds Android/NDK).")

    os_release = platform.release()
    os_ver = platform.version()
    if platform.system() == "Windows" and os_release == "10":
        try:
            build_num = int(os_ver.split(".")[-1])
            if build_num >= 22000:
                os_release = "11"
        except ValueError:
            pass

    report = {
        "os": {
            "system": platform.system(),
            "release": os_release,
            "version": os_ver,
            "arch": platform.machine(),
            "ram_gb": get_ram_gb(),
            "cpu_count": os.cpu_count(),
        },
        "workspace": {
            "path": ws_str,
            "disks": disks,
            "warnings": path_warnings,
        },
        "cli_tools": cli_versions,
        "jdk": jdk,
        "android_sdk": android_sdk,
        "arm64_native_build_ready": len(missing_native) == 0,
        "missing_native_dependencies": missing_native,
        "ai_platforms": platforms,
    }

    if args.json:
        print(json.dumps(report, indent=2, ensure_ascii=False))
    else:
        print("=== ENTORNO MINI-CPM LOCAL RUNTIME ===")
        print(f"OS: {report['os']['system']} {report['os']['release']} ({report['os']['arch']}) | RAM: {report['os']['ram_gb']} GB | CPUs: {report['os']['cpu_count']}")
        print(f"Workspace: {ws_str}")
        print(f"Discos libres (GB): {disks}")
        print(f"JDK detectado: {jdk['detected_jdk_home']} | JAVA_HOME={jdk['env_JAVA_HOME'] or '<UNSET>'}")
        print(f"Android SDK: {android_sdk['detected_sdk_root']} | ANDROID_HOME={android_sdk['env_ANDROID_HOME'] or '<UNSET>'}")
        print(f"  Platforms: {android_sdk['platforms']} | Build-Tools: {android_sdk['build_tools']}")
        print(f"  NDK: {android_sdk['ndk_versions']} (requerido {REQUIRED_NDK}: {android_sdk['required_ndk_present']})")
        print(f"  CMake: {android_sdk['cmake_versions']} (requerido {REQUIRED_CMAKE}: {android_sdk['required_cmake_present']})")
        print(f"  ADB: {android_sdk['adb_path']} ({android_sdk['adb_version']})")
        print(f"ARM64 native build ready: {report['arm64_native_build_ready']}")
        if missing_native:
            print(f"Dependencias nativas faltantes: {', '.join(missing_native)}")
        for w in path_warnings:
            print(f"  [WARN] {w}")
        print("Plataformas IA detectadas:")
        print(f"  Antigravity: desktop={platforms['antigravity']['desktop_detected']}, agy={platforms['antigravity']['cli_version']}")
        print(f"  Codex: npm={platforms['codex']['npm_cli_version']}, desktop_cli={platforms['codex']['desktop_bundled_cli_version']}")
        print(f"  GLM/ZCode: desktop={platforms['glm_zcode']['desktop_detected']}, opencode_sec={platforms['glm_zcode']['secondary_opencode_version']}")

    return 0


if __name__ == "__main__":
    sys.exit(main())
