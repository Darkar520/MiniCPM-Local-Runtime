#!/usr/bin/env python3
"""Chequeo solo-lectura de enlaces y anclas en los Markdown del proyecto.

`sync_agent_infra.py --check` comprueba que exista el archivo destino de los enlaces de una
lista fija de documentos (`REQUIRED_DOCS`) y de los handoffs archivados. No comprueba anclas
ni los documentos añadidos después de esa lista (auditoría, contrato, informes, README de
`tests/`). Este chequeo cubre la documentación propia del proyecto y valida también las
anclas, al estilo de GitHub.

La raíz mezcla el árbol de `OpenBMB/MiniCPM-V-Apps` con los archivos de este proyecto, así que
el alcance por defecto es positivo: `AGENTS.md` y los Markdown de `docs/`, `coordination/`,
`tests/`, `benchmarks/` y de los tres subdirectorios propios de `scripts/` (`diagnostics`,
`validation` y `sync`). Otros archivos se pasan de forma explícita.

Solo comprueba destinos locales (rutas relativas y anclas del mismo archivo); omite http,
https, mailto y esquemas similares. No resuelve enlaces de referencia (`[x]: destino`) ni
destinos con paréntesis. Salida: `0` sin enlaces rotos, `1` con alguno, `2` error de uso.
"""

from __future__ import annotations

import argparse
import json
import re
import subprocess
import sys
import unicodedata
from pathlib import Path
from typing import Any

LINK = re.compile(r"(?<!!)\[[^\]]*\]\(([^)\s]+)(?:\s+\"[^\"]*\")?\)")
HEADING = re.compile(r"^#{1,6}\s+(.*?)\s*#*\s*$")
ANCHOR = re.compile(r"<a\s+(?:name|id)=\"([^\"]+)\"")
SCHEME = re.compile(r"^[a-z][a-z0-9+.-]*:", re.IGNORECASE)
# Documentación propia del proyecto; el resto de la raíz pertenece al árbol upstream.
ROOT_FILES = ("AGENTS.md",)
INCLUDED_DIRS = ("docs", "coordination", "tests", "benchmarks",
                 "scripts/diagnostics", "scripts/validation", "scripts/sync")


def git(root: Path, *args: str) -> tuple[int, str]:
    proc = subprocess.run(["git", "-C", str(root), *args], capture_output=True, text=True,
                          encoding="utf-8", errors="replace")
    return proc.returncode, proc.stdout


def slug(text: str) -> str:
    """Ancla de un título: minúsculas, sin puntuación, espacios como guiones."""
    text = re.sub(r"`([^`]*)`", r"\1", text)
    text = re.sub(r"\[([^\]]*)\]\([^)]*\)", r"\1", text)
    kept = []
    for char in text.strip().lower():
        category = unicodedata.category(char)
        if char in "-_":
            kept.append(char)
        elif char == " ":
            kept.append("-")
        elif category[0] in "LN" or category in ("Mn", "Mc"):
            kept.append(char)
    return "".join(kept)


def unfenced_lines(text: str) -> list[str]:
    """Líneas fuera de bloques de código delimitados por ``` o ~~~."""
    lines, fence = [], False
    for line in text.splitlines():
        if line.lstrip().startswith(("```", "~~~")):
            fence = not fence
            continue
        if not fence:
            lines.append(line)
    return lines


def anchors(path: Path) -> set[str]:
    found, seen = set(), {}
    for line in unfenced_lines(path.read_text(encoding="utf-8")):
        match = HEADING.match(line)
        if not match:
            continue
        base = slug(match.group(1))
        count = seen.get(base, 0)
        found.add(base if count == 0 else f"{base}-{count}")
        seen[base] = count + 1
    return found | set(ANCHOR.findall(path.read_text(encoding="utf-8")))


def project_markdown(root: Path) -> list[Path]:
    found = [root / name for name in ROOT_FILES if (root / name).is_file()]
    for name in INCLUDED_DIRS:
        found.extend(sorted((root / name).rglob("*.md")))
    return found


def changed_markdown(root: Path) -> list[Path]:
    code, output = git(root, "status", "--porcelain")
    if code != 0:
        return []
    names = [line[3:].strip().strip('"') for line in output.splitlines()]
    return [(root / name).resolve() for name in names if name.endswith(".md") and (root / name).is_file()]


def check(root: Path, files: list[Path]) -> dict[str, Any]:
    broken, links, cache = [], 0, {}

    for path in files:
        relative = str(path.relative_to(root))
        for number, line in enumerate(unfenced_lines(path.read_text(encoding="utf-8")), 1):
            for target in LINK.findall(line):
                if SCHEME.match(target) or target.startswith("//"):
                    continue
                links += 1
                file_part, _, anchor = target.partition("#")
                dest = path if not file_part else (path.parent / file_part).resolve()
                if file_part and not dest.exists():
                    broken.append({"file": relative, "line": number, "target": target,
                                   "reason": "file_missing"})
                elif anchor and dest.suffix.lower() == ".md":
                    if dest not in cache:
                        cache[dest] = anchors(dest)
                    if anchor not in cache[dest]:
                        broken.append({"file": relative, "line": number, "target": target,
                                       "reason": "anchor_missing"})
    return {"files": len(files), "links": links, "broken": broken}


def main() -> int:
    parser = argparse.ArgumentParser(description="Verifica enlaces y anclas de los Markdown del proyecto.")
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parents[2])
    parser.add_argument("--json", action="store_true")
    parser.add_argument("--changed", action="store_true",
                        help="solo los Markdown modificados o nuevos según git status")
    parser.add_argument("files", nargs="*", help="rutas Markdown concretas, relativas a la raíz")
    args = parser.parse_args()

    root = args.root.resolve()
    if args.files:
        files = [(root / name).resolve() for name in args.files]
        missing = [str(path) for path in files if not path.is_file()]
        if missing:
            print(f"ERROR: no existen: {', '.join(missing)}", file=sys.stderr)
            return 2
    elif args.changed:
        files = changed_markdown(root)
    else:
        files = project_markdown(root)

    result = check(root, files)
    if args.json:
        print(json.dumps(result, indent=2, ensure_ascii=False))
    else:
        for item in result["broken"]:
            print(f"[{item['reason']}] {item['file']}:{item['line']} -> {item['target']}")
        print(f"RESULT files={result['files']} links={result['links']} broken={len(result['broken'])}")
    return 1 if result["broken"] else 0


if __name__ == "__main__":
    sys.exit(main())
