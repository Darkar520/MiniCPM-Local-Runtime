#!/usr/bin/env python3
"""Suite de validación integral de Fase 0 (controles positivos y negativos aislados).

Ejecuta:
  1. Validación real SSOT: scripts/sync/sync_agent_infra.py --check
  2. Control negativo 1 (aislado en copia temporal): deriva en .zcode/skills/ -> debe devolver DRIFT (rc=2)
  3. Control negativo 2 (aislado en copia temporal): frontmatter inválido en SKILL.md -> debe fallar (rc=2)
  4. Control negativo 3 (aislado en copia temporal): enlace local roto en AGENTS.md -> debe fallar (rc=2)
  5. Diagnósticos JSON válidos: check_env.py, check_git_state.py, check_adb_device.py
"""

from __future__ import annotations

import json
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path
from typing import Any


def run_py(script: Path, args: list[str]) -> tuple[int, str, str]:
    proc = subprocess.run(
        [sys.executable, str(script), *args],
        capture_output=True,
        text=True,
        errors="replace",
    )
    return proc.returncode, proc.stdout, proc.stderr


def copy_repo_for_control(root: Path, dst: Path) -> None:
    """Copia únicamente la infraestructura agéntica y documental para controles negativos rápidos."""
    dst.mkdir(parents=True, exist_ok=True)
    for rel in ("AGENTS.md",):
        src = root / rel
        if src.exists():
            shutil.copy2(src, dst / rel)
    for dname in (".agents", ".zcode", ".codex", "docs", "coordination", "benchmarks"):
        src_dir = root / dname
        if src_dir.exists():
            shutil.copytree(src_dir, dst / dname)


def main() -> int:
    root = Path(__file__).resolve().parents[2]
    sync_script = root / "scripts" / "sync" / "sync_agent_infra.py"
    env_script = root / "scripts" / "diagnostics" / "check_env.py"
    git_script = root / "scripts" / "diagnostics" / "check_git_state.py"
    adb_script = root / "scripts" / "diagnostics" / "check_adb_device.py"

    results: list[dict[str, Any]] = []

    # 1. Positive SSOT check on real repo
    rc, out, err = run_py(sync_script, ["--root", str(root), "--check", "--json"])
    passed = rc == 0
    results.append({"test": "ssot_check_real_repo", "passed": passed, "rc": rc, "detail": (out or err).strip()[:300]})

    # 2-4. Negative controls in isolated temp directory (never modifies workspace)
    with tempfile.TemporaryDirectory(prefix="minicpm_negctrl_") as tmp:
        tmp_base = Path(tmp)

        # Negative Control 1: Tamper with derived ZCode skill mirror
        c1 = tmp_base / "ctrl_drift"
        copy_repo_for_control(root, c1)
        target = c1 / ".zcode" / "skills" / "android-native-engineering" / "SKILL.md"
        target.write_text(target.read_text(encoding="utf-8") + "\n<!-- tampered -->\n", encoding="utf-8")
        rc1, out1, _ = run_py(sync_script, ["--root", str(c1), "--check", "--json"])
        p1 = rc1 == 2 and "DRIFT" in out1
        results.append({"test": "neg_control_derived_drift_detected", "passed": p1, "rc": rc1, "detail": "Esperado rc=2 y DRIFT"})

        # Negative Control 2: Invalid skill frontmatter name mismatch
        c2 = tmp_base / "ctrl_bad_skill"
        copy_repo_for_control(root, c2)
        bad_skill = c2 / ".agents" / "skills" / "local-api-engineering" / "SKILL.md"
        bad_skill.write_text(
            bad_skill.read_text(encoding="utf-8").replace("name: local-api-engineering", "name: wrong-name", 1),
            encoding="utf-8",
        )
        rc2, out2, _ = run_py(sync_script, ["--root", str(c2), "--check", "--json"])
        p2 = rc2 == 2 and "no coincide" in out2
        results.append({"test": "neg_control_skill_name_mismatch_detected", "passed": p2, "rc": rc2, "detail": "Esperado rc=2 y error de nombre"})

        # Negative Control 3: Broken markdown link in AGENTS.md
        c3 = tmp_base / "ctrl_broken_link"
        copy_repo_for_control(root, c3)
        ag = c3 / "AGENTS.md"
        ag.write_text(ag.read_text(encoding="utf-8") + "\nVer [roto](docs/NO_EXISTE_999.md).\n", encoding="utf-8")
        rc3, out3, _ = run_py(sync_script, ["--root", str(c3), "--check", "--json"])
        p3 = rc3 == 2 and "Enlace roto" in out3
        results.append({"test": "neg_control_broken_link_detected", "passed": p3, "rc": rc3, "detail": "Esperado rc=2 y enlace roto"})

    # 5-7. Diagnostic scripts JSON smoke checks
    for label, scr, extra in (
        ("diag_check_env_json", env_script, ["--root", str(root), "--json"]),
        ("diag_check_git_state_json", git_script, ["--root", str(root), "--json"]),
        ("diag_check_adb_device_json", adb_script, ["--json"]),
    ):
        rc_d, out_d, err_d = run_py(scr, extra)
        ok_json = False
        if rc_d == 0:
            try:
                json.loads(out_d)
                ok_json = True
            except Exception:
                ok_json = False
        results.append({"test": label, "passed": ok_json, "rc": rc_d, "detail": (err_d.strip() or "JSON válido")[:200]})

    all_ok = all(r["passed"] for r in results)
    print("=== VALIDACIÓN INTEGRAL FASE 0 ===")
    for r in results:
        tag = "PASS" if r["passed"] else "FAIL"
        print(f"  [{tag}] {r['test']} (rc={r['rc']})")
        if not r["passed"]:
            print(f"         -> {r['detail']}")
    print(f"RESULTADO GLOBAL: {'PASS' if all_ok else 'FAIL'} ({sum(1 for r in results if r['passed'])}/{len(results)})")
    return 0 if all_ok else 1


if __name__ == "__main__":
    sys.exit(main())
