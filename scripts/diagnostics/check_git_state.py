#!/usr/bin/env python3
"""Auditoría solo-lectura del estado de Git, worktrees, conflictos y coherencia de coordinación."""

from __future__ import annotations

import argparse
import json
import subprocess
import sys
from pathlib import Path
from typing import Any


def git(root: Path, *args: str) -> tuple[int, str, str]:
    proc = subprocess.run(
        ["git", "-C", str(root), *args],
        capture_output=True,
        text=True,
        errors="replace",
    )
    return proc.returncode, proc.stdout.strip(), proc.stderr.strip()


def main() -> int:
    parser = argparse.ArgumentParser(description="Verifica estado Git, worktrees y conflictos.")
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parents[2])
    parser.add_argument("--json", action="store_true")
    args = parser.parse_args()

    root = args.root.resolve()
    rc_top, top_out, top_err = git(root, "rev-parse", "--show-toplevel")
    if rc_top != 0:
        out = {"is_git_repo": False, "error": top_err or "No es un repositorio Git"}
        print(json.dumps(out, indent=2, ensure_ascii=False) if args.json else f"ERROR: {out['error']}")
        return 1

    _, branch, _ = git(root, "branch", "--show-current")
    rc_head, head_sha, _ = git(root, "rev-parse", "HEAD")
    _, status_porcelain, _ = git(root, "status", "--porcelain")
    _, worktrees_raw, _ = git(root, "worktree", "list", "--porcelain")
    _, stash_raw, _ = git(root, "stash", "list")
    _, remotes_raw, _ = git(root, "remote", "-v")
    _, submod_raw, _ = git(root, "submodule", "status")
    _, symlinks_cfg, _ = git(root, "config", "--get", "core.symlinks")
    _, autocrlf_cfg, _ = git(root, "config", "--get", "core.autocrlf")

    status_lines = [ln for ln in status_porcelain.splitlines() if ln.strip()]
    conflict_prefixes = ("UU", "AA", "DD", "AU", "UA", "DU", "UD")
    conflicts = [ln for ln in status_lines if ln[:2] in conflict_prefixes]
    dirty = len(status_lines) > 0

    worktrees: list[str] = [
        ln.split(" ", 1)[1] for ln in worktrees_raw.splitlines() if ln.startswith("worktree ")
    ]

    report: dict[str, Any] = {
        "is_git_repo": True,
        "toplevel": top_out,
        "branch": branch or "(detached)",
        "head_commit": head_sha if rc_head == 0 else None,
        "has_commits": rc_head == 0,
        "working_tree_clean": not dirty,
        "changed_files_count": len(status_lines),
        "changed_files_sample": status_lines[:20],
        "merge_conflicts": conflicts,
        "worktrees_count": len(worktrees),
        "worktrees": worktrees,
        "stash_count": len([ln for ln in stash_raw.splitlines() if ln.strip()]),
        "remotes": [ln for ln in remotes_raw.splitlines() if ln.strip()],
        "submodules": [ln for ln in submod_raw.splitlines() if ln.strip()],
        "core_symlinks": symlinks_cfg or "unset",
        "core_autocrlf": autocrlf_cfg or "unset",
        "handoff_exists": (root / "coordination" / "HANDOFF.md").exists(),
        "tasks_exists": (root / "coordination" / "TASKS.md").exists(),
        "development_state_exists": (root / "docs" / "DEVELOPMENT_STATE.md").exists(),
    }

    if args.json:
        print(json.dumps(report, indent=2, ensure_ascii=False))
    else:
        print("=== ESTADO GIT Y COORDINACIÓN ===")
        print(f"Repo: {report['toplevel']}")
        print(f"Rama: {report['branch']} | HEAD: {report['head_commit'] or '(sin commits)'}")
        print(f"Árbol limpio: {report['working_tree_clean']} (cambios: {report['changed_files_count']}) | Conflictos: {len(conflicts)}")
        print(f"Worktrees: {report['worktrees_count']} | Stashes: {report['stash_count']} | Remotos: {len(report['remotes'])}")
        print(f"Config: core.symlinks={report['core_symlinks']}, core.autocrlf={report['core_autocrlf']}")
        if conflicts:
            print("  [CONFLICTO] Resolver antes de continuar:")
            for c in conflicts:
                print(f"    {c}")
        elif dirty:
            print("  [AVISO] Hay cambios locales sin consolidar; revisar antes de sobrescribir trabajo de otro agente.")

    return 2 if conflicts else 0


if __name__ == "__main__":
    sys.exit(main())
