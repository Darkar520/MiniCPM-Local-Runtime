#!/usr/bin/env python3
"""Sincronizador y validador SSOT de la infraestructura agéntica multiplataforma.

Fuente única de verdad:
  - AGENTS.md
  - .agents/skills/<skill>/SKILL.md
  - .agents/roles/ROLES.json
  - .agents/manifests/{tools.inventory.json,mcp.logical.json}
  - docs/, coordination/, benchmarks/protocols/

Adaptadores derivados generados de forma determinista y verificados por SHA-256:
  - .zcode/skills/<skill>/...      (ZCode 4.0.0 workspace skill discovery)
  - .zcode/agents/<role>.md        (ZCode 4.0.0 subagentes desde ROLES.json)
  - .codex/agents/<role>.toml      (Codex subagentes desde ROLES.json)
  - .opencode/skills/<skill>/...   (opcional solo con --include-opencode)

Códigos de salida:
  0 = PASS (o sincronización completada limpiamente)
  2 = DRIFT o fallo de validación
"""

from __future__ import annotations

import argparse
import hashlib
import json
import re
import shutil
import sys
from pathlib import Path
from typing import Any

REQUIRED_SKILLS = [
    "android-native-engineering",
    "llm-inference-engineering",
    "mobile-performance-optimization",
    "local-api-engineering",
    "android-background-runtime",
    "model-lifecycle-management",
    "runtime-testing-validation",
    "architecture-security-review",
    "multi-agent-coordination",
    "project-knowledge-management",
    "upstream-integration",
]

REQUIRED_DOCS = [
    "docs/PROJECT_CONTEXT.md",
    "docs/ARCHITECTURE.md",
    "docs/DEVELOPMENT_STATE.md",
    "docs/ROADMAP.md",
    "docs/DECISIONS.md",
    "docs/CAPABILITY_MATRIX.md",
    "docs/RISKS.md",
    "docs/TESTING.md",
    "docs/PERFORMANCE_BASELINE.md",
    "docs/REFERENCES.md",
    "docs/AGENT_PROTOCOL.md",
    "docs/PLATFORM_COMPATIBILITY.md",
    "coordination/TASKS.md",
    "coordination/HANDOFF.md",
    "benchmarks/protocols/benchmark_protocol.v1.md",
]

AGENTS_MD_HARD_LIMIT_BYTES = 24000
AGENTS_MD_RECOMMENDED_LIMIT_BYTES = 20000
SKILL_NAME_RE = re.compile(r"^[a-z0-9]+(?:-[a-z0-9]+)*$")
MD_LINK_RE = re.compile(r"\[[^\]]+\]\(([^)]+)\)")


def sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def sha256_file(path: Path) -> str:
    return sha256_bytes(path.read_bytes())


def rel_posix(path: Path, root: Path) -> str:
    return path.relative_to(root).as_posix()


def parse_frontmatter(text: str) -> tuple[dict[str, Any] | None, str]:
    """Parser ligero sin dependencias externas para frontmatter YAML de SKILL.md."""
    lines = text.splitlines()
    if not lines or lines[0].strip() != "---":
        return None, "Falta delimitador inicial '---' de frontmatter YAML"
    end_idx = None
    for i in range(1, len(lines)):
        if lines[i].strip() == "---":
            end_idx = i
            break
    if end_idx is None:
        return None, "Falta delimitador de cierre '---' de frontmatter YAML"

    fm_lines = lines[1:end_idx]
    data: dict[str, Any] = {}
    i = 0
    while i < len(fm_lines):
        raw = fm_lines[i]
        if not raw.strip() or raw.lstrip().startswith("#"):
            i += 1
            continue
        if raw.startswith(" ") or raw.startswith("\t"):
            i += 1
            continue
        if ":" not in raw:
            return None, f"Línea YAML inválida en frontmatter: {raw!r}"
        key, rest = raw.split(":", 1)
        key = key.strip()
        val = rest.strip()
        if val in (">-", ">", "|-", "|"):
            buf: list[str] = []
            i += 1
            while i < len(fm_lines) and (fm_lines[i].startswith(" ") or fm_lines[i].startswith("\t") or not fm_lines[i].strip()):
                buf.append(fm_lines[i].strip())
                i += 1
            data[key] = " ".join(x for x in buf if x).strip()
            continue
        if val == "":
            nested: dict[str, str] = {}
            i += 1
            while i < len(fm_lines) and (fm_lines[i].startswith(" ") or fm_lines[i].startswith("\t")):
                sub = fm_lines[i].strip()
                if ":" in sub:
                    sk, sv = sub.split(":", 1)
                    nested[sk.strip()] = sv.strip().strip('"').strip("'")
                i += 1
            data[key] = nested
            continue
        data[key] = val.strip('"').strip("'")
        i += 1
    return data, ""


def render_codex_agent_toml(role: dict[str, Any]) -> str:
    skills_list = ", ".join(role["primary_skills"])
    docs_list = ", ".join(role["mandatory_docs"])
    resp_lines = "\n".join(f"- {r}" for r in role["responsibilities"])
    bound_lines = "\n".join(f"- {b}" for b in role["boundaries"])
    access_note = (
        "Opera estrictamente en modo SOLO LECTURA: audita y reporta hallazgos sin modificar archivos."
        if role["write_access"] == "read_only"
        else "Respeta estrictamente el alcance de archivos asignado en coordination/TASKS.md."
    )
    desc = role["description"].replace('"', '\\"')
    return (
        "# GENERATED FILE — DO NOT EDIT MANUALLY.\n"
        "# Source of truth: .agents/roles/ROLES.json\n"
        "# Regenerate via: python scripts/sync/sync_agent_infra.py --sync\n\n"
        f'name = "{role["id"]}"\n'
        f'description = "{desc}"\n'
        'instructions = """\n'
        f'Asumes el rol universal: {role["title"]} (`{role["id"]}`).\n'
        "Fuente única de verdad: lee AGENTS.md en la raíz del proyecto antes de actuar.\n"
        f"Modo de acceso por defecto: {role['write_access']}. {access_note}\n\n"
        f"Skills canónicas a consultar en .agents/skills/: {skills_list}\n"
        f"Documentación obligatoria: {docs_list}\n\n"
        "Responsabilidades clave:\n"
        f"{resp_lines}\n\n"
        "Límites no negociables:\n"
        f"{bound_lines}\n"
        '"""\n'
    )


def render_zcode_agent_md(role: dict[str, Any]) -> str:
    skills_list = ", ".join(role["primary_skills"])
    docs_list = ", ".join(role["mandatory_docs"])
    resp_lines = "\n".join(f"- {r}" for r in role["responsibilities"])
    bound_lines = "\n".join(f"- {b}" for b in role["boundaries"])
    ro_line = (
        'disallowedTools: ["Edit", "Write", "MultiEdit"]\n'
        if role["write_access"] == "read_only"
        else ""
    )
    desc = role["description"].replace('"', '\\"')
    return (
        "---\n"
        f'name: {role["id"]}\n'
        f'description: "{desc}"\n'
        f"{ro_line}"
        "---\n\n"
        "<!-- GENERATED FILE — DO NOT EDIT MANUALLY. Source: .agents/roles/ROLES.json -->\n\n"
        f"# Rol Universal: {role['title']} (`{role['id']}`)\n\n"
        "- **Contrato raíz**: leer `AGENTS.md` antes de iniciar.\n"
        f"- **Acceso por defecto**: `{role['write_access']}`.\n"
        f"- **Skills asociadas** (`.zcode/skills/` espejo de `.agents/skills/`): {skills_list}.\n"
        f"- **Documentos obligatorios**: {docs_list}.\n\n"
        "## Responsabilidades\n\n"
        f"{resp_lines}\n\n"
        "## Límites no negociables\n\n"
        f"{bound_lines}\n"
    )


def render_derived_readme(target: str) -> str:
    return (
        f"# Adaptador Derivado ({target}) — NO EDITAR MANUALMENTE\n\n"
        "Los archivos en este directorio se generan automáticamente a partir de la fuente única de verdad:\n"
        "- Skills canónicas: `.agents/skills/`\n"
        "- Roles universales: `.agents/roles/ROLES.json`\n\n"
        "Para regenerar tras editar la fuente canónica:\n\n"
        "```powershell\n"
        "python scripts/sync/sync_agent_infra.py --sync\n"
        "```\n\n"
        "Para verificar integridad SHA-256 y ausencia de deriva:\n\n"
        "```powershell\n"
        "python scripts/sync/sync_agent_infra.py --check\n"
        "```\n"
    )


def collect_canonical_skills(root: Path) -> tuple[list[Path], dict[str, list[Path]]]:
    skills_root = root / ".agents" / "skills"
    if not skills_root.exists():
        return [], {}
    skill_dirs = sorted(p for p in skills_root.iterdir() if p.is_dir() and not p.name.startswith("."))
    files_by_skill: dict[str, list[Path]] = {}
    for sd in skill_dirs:
        files = sorted(p for p in sd.rglob("*") if p.is_file())
        files_by_skill[sd.name] = files
    return skill_dirs, files_by_skill


def compute_expected_derived(
    root: Path,
    roles_data: dict[str, Any],
    files_by_skill: dict[str, list[Path]],
    include_opencode: bool = False,
) -> dict[str, bytes]:
    expected: dict[str, bytes] = {}

    # 1. ZCode skills mirror (.zcode/skills/<skill>/...)
    mirror_entries: dict[str, str] = {}
    for skill_name, files in files_by_skill.items():
        for src in files:
            rel_in_skill = src.relative_to(root / ".agents" / "skills" / skill_name).as_posix()
            dst_rel = f".zcode/skills/{skill_name}/{rel_in_skill}"
            content = src.read_bytes()
            expected[dst_rel] = content
            mirror_entries[dst_rel] = sha256_bytes(content)

    expected[".zcode/README.md"] = render_derived_readme("ZCode 4.0.0 / GLM").encode("utf-8")
    expected[".zcode/skills/.generated-from-agents-manifest.json"] = (
        json.dumps(
            {
                "generated_by": "scripts/sync/sync_agent_infra.py",
                "canonical_source": ".agents/skills",
                "do_not_edit_manually": True,
                "skill_count": len(files_by_skill),
                "files_sha256": mirror_entries,
            },
            indent=2,
            sort_keys=True,
        )
        + "\n"
    ).encode("utf-8")

    # 2. ZCode agents (.zcode/agents/<role>.md)
    for role in roles_data.get("roles", []):
        expected[f".zcode/agents/{role['id']}.md"] = render_zcode_agent_md(role).encode("utf-8")

    # 3. Codex agents (.codex/agents/<role>.toml)
    expected[".codex/README.md"] = render_derived_readme("OpenAI Codex").encode("utf-8")
    for role in roles_data.get("roles", []):
        expected[f".codex/agents/{role['id']}.toml"] = render_codex_agent_toml(role).encode("utf-8")

    # 4. Optional OpenCode mirror
    if include_opencode:
        for skill_name, files in files_by_skill.items():
            for src in files:
                rel_in_skill = src.relative_to(root / ".agents" / "skills" / skill_name).as_posix()
                expected[f".opencode/skills/{skill_name}/{rel_in_skill}"] = src.read_bytes()

    return expected


def check_markdown_links(root: Path, md_files: list[Path]) -> list[str]:
    errors: list[str] = []
    for f in md_files:
        text = f.read_text(encoding="utf-8", errors="replace")
        # Ignore fenced code blocks
        in_fence = False
        for lineno, line in enumerate(text.splitlines(), start=1):
            stripped = line.lstrip()
            if stripped.startswith("```"):
                in_fence = not in_fence
                continue
            if in_fence:
                continue
            for match in MD_LINK_RE.finditer(line):
                target = match.group(1).strip()
                if not target or target.startswith(("http://", "https://", "mailto:", "#", "file://")):
                    continue
                path_part = target.split("#", 1)[0].strip()
                if not path_part or "<" in path_part or ">" in path_part:
                    continue
                resolved = (f.parent / path_part).resolve()
                if not resolved.exists():
                    # Also allow repo-root relative references
                    alt = (root / path_part).resolve()
                    if not alt.exists():
                        errors.append(
                            f"Enlace roto en {rel_posix(f, root)}:{lineno} -> {target}"
                        )
    return errors


def validate_canonical(root: Path) -> tuple[list[str], list[str], dict[str, Any], dict[str, list[Path]]]:
    errors: list[str] = []
    warnings: list[str] = []

    # 1. AGENTS.md
    agents_md = root / "AGENTS.md"
    if not agents_md.exists():
        errors.append("Falta AGENTS.md en la raíz del proyecto.")
    else:
        raw_bytes = agents_md.read_bytes()
        if len(raw_bytes) == 0:
            errors.append("AGENTS.md está vacío.")
        if len(raw_bytes) > AGENTS_MD_HARD_LIMIT_BYTES:
            errors.append(
                f"AGENTS.md excede el límite duro de Antigravity ({len(raw_bytes)} > {AGENTS_MD_HARD_LIMIT_BYTES} bytes)."
            )
        elif len(raw_bytes) > AGENTS_MD_RECOMMENDED_LIMIT_BYTES:
            warnings.append(
                f"AGENTS.md supera el umbral recomendado ({len(raw_bytes)} > {AGENTS_MD_RECOMMENDED_LIMIT_BYTES} bytes)."
            )
        text = raw_bytes.decode("utf-8", errors="strict")
        for token in ("llama.cpp-omni", "LES", "HANDOFF.md", "TASKS.md"):
            if token not in text:
                errors.append(f"AGENTS.md no menciona elemento obligatorio: {token}")
        for rule_num in range(1, 22):
            if not re.search(rf"(?m)^\s*{rule_num}\.\s+", text):
                errors.append(f"AGENTS.md no contiene la regla obligatoria numerada {rule_num}.")

    # 2. Canonical skills
    skill_dirs, files_by_skill = collect_canonical_skills(root)
    seen_names: dict[str, str] = {}
    found_dir_names = {d.name for d in skill_dirs}

    for req in REQUIRED_SKILLS:
        if req not in found_dir_names:
            errors.append(f"Falta skill canónica obligatoria: .agents/skills/{req}")

    for sd in skill_dirs:
        skill_md = sd / "SKILL.md"
        if not skill_md.exists():
            errors.append(f"Falta SKILL.md en .agents/skills/{sd.name}")
            continue
        text = skill_md.read_text(encoding="utf-8", errors="strict")
        fm, fm_err = parse_frontmatter(text)
        if fm is None:
            errors.append(f".agents/skills/{sd.name}/SKILL.md: {fm_err}")
            continue
        name = str(fm.get("name", "")).strip()
        desc = str(fm.get("description", "")).strip()
        if not name:
            errors.append(f".agents/skills/{sd.name}/SKILL.md: falta campo frontmatter 'name'")
        else:
            if len(name) > 64 or not SKILL_NAME_RE.match(name):
                errors.append(f".agents/skills/{sd.name}/SKILL.md: 'name' inválido ({name!r})")
            if name != sd.name:
                errors.append(
                    f".agents/skills/{sd.name}/SKILL.md: 'name' ({name!r}) no coincide con el directorio ({sd.name!r})"
                )
            if name in seen_names:
                errors.append(f"Skill duplicada detectada: {name!r} en {seen_names[name]} y {sd.name}")
            seen_names[name] = sd.name
        if not desc:
            errors.append(f".agents/skills/{sd.name}/SKILL.md: falta campo frontmatter 'description'")
        elif len(desc) > 1024:
            errors.append(f".agents/skills/{sd.name}/SKILL.md: 'description' excede 1024 caracteres ({len(desc)})")

        for required_heading in ("Propósito técnico", "Procedimiento de trabajo", "Restricciones", "Criterios de aceptación"):
            if required_heading not in text:
                errors.append(f".agents/skills/{sd.name}/SKILL.md: falta sección '{required_heading}'")

    # 3. Roles
    roles_path = root / ".agents" / "roles" / "ROLES.json"
    roles_data: dict[str, Any] = {}
    if not roles_path.exists():
        errors.append("Falta .agents/roles/ROLES.json")
    else:
        try:
            roles_data = json.loads(roles_path.read_text(encoding="utf-8"))
        except json.JSONDecodeError as exc:
            errors.append(f"JSON inválido en .agents/roles/ROLES.json: {exc}")
        roles = roles_data.get("roles", [])
        if len(roles) < 10:
            errors.append(f"Se esperaban al menos 10 roles universales en ROLES.json; encontrados: {len(roles)}")
        role_ids: set[str] = set()
        for r in roles:
            rid = r.get("id", "")
            if not rid or rid in role_ids:
                errors.append(f"ID de rol faltante o duplicado en ROLES.json: {rid!r}")
            role_ids.add(rid)
            for sk in r.get("primary_skills", []):
                if sk not in found_dir_names:
                    errors.append(f"Rol {rid!r} referencia skill inexistente: {sk!r}")
            for doc in r.get("mandatory_docs", []):
                if not (root / doc).exists():
                    errors.append(f"Rol {rid!r} referencia documento inexistente: {doc!r}")

    # 4. Required docs and manifests
    for rel_doc in REQUIRED_DOCS:
        if not (root / rel_doc).exists():
            errors.append(f"Falta documento obligatorio: {rel_doc}")

    for rel_manifest in (".agents/manifests/tools.inventory.json", ".agents/manifests/mcp.logical.json"):
        mp = root / rel_manifest
        if not mp.exists():
            errors.append(f"Falta manifiesto obligatorio: {rel_manifest}")
        else:
            try:
                json.loads(mp.read_text(encoding="utf-8"))
            except json.JSONDecodeError as exc:
                errors.append(f"JSON inválido en {rel_manifest}: {exc}")

    # 5. Local markdown link check across canonical docs & AGENTS.md
    md_to_check: list[Path] = []
    if agents_md.exists():
        md_to_check.append(agents_md)
    for folder in (root / "docs", root / "coordination", root / ".agents" / "roles", root / ".agents" / "adapters"):
        if folder.exists():
            md_to_check.extend(sorted(folder.rglob("*.md")))
    for sd in skill_dirs:
        if (sd / "SKILL.md").exists():
            md_to_check.append(sd / "SKILL.md")
    errors.extend(check_markdown_links(root, md_to_check))

    # 6. Ensure no stray duplicate skills in .codex/skills
    codex_skills = root / ".codex" / "skills"
    if codex_skills.exists() and any(codex_skills.iterdir()):
        errors.append("Se encontró .codex/skills/ no vacío; Codex debe consumir .agents/skills/ sin duplicar.")

    return errors, warnings, roles_data, files_by_skill


def build_manifest(
    root: Path,
    roles_data: dict[str, Any],
    files_by_skill: dict[str, list[Path]],
    expected_derived: dict[str, bytes],
) -> dict[str, Any]:
    canonical_files: dict[str, str] = {}
    canonical_paths: list[Path] = [
        root / "AGENTS.md",
        root / ".agents" / "roles" / "ROLES.json",
        root / ".agents" / "roles" / "README.md",
        root / ".agents" / "manifests" / "tools.inventory.json",
        root / ".agents" / "manifests" / "mcp.logical.json",
    ]
    for ad in sorted((root / ".agents" / "adapters").rglob("*.md")):
        canonical_paths.append(ad)
    for files in files_by_skill.values():
        canonical_paths.extend(files)

    for p in sorted(set(canonical_paths)):
        if p.exists():
            canonical_files[rel_posix(p, root)] = sha256_file(p)

    derived_files = {k: sha256_bytes(v) for k, v in sorted(expected_derived.items())}

    return {
        "schema_version": "1.0.0",
        "project": "minicpm-local-runtime",
        "generator": "scripts/sync/sync_agent_infra.py",
        "canonical_root": ".agents/skills",
        "skill_names": sorted(files_by_skill.keys()),
        "role_ids": [r["id"] for r in roles_data.get("roles", [])],
        "platform_targets": {
            "antigravity": {
                "instructions": "AGENTS.md (native)",
                "skills": ".agents/skills/ (native)",
                "roles": ".agents/roles/ROLES.json (native)",
                "adapter_files": [],
            },
            "codex": {
                "instructions": "AGENTS.md (native)",
                "skills": ".agents/skills/ (native)",
                "roles": ".codex/agents/*.toml (generated)",
                "adapter_files": sorted(k for k in derived_files if k.startswith(".codex/")),
            },
            "glm-zcode": {
                "instructions": "AGENTS.md (native)",
                "skills": ".zcode/skills/ (generated SHA-256 mirror)",
                "roles": ".zcode/agents/*.md (generated)",
                "adapter_files": sorted(k for k in derived_files if k.startswith(".zcode/")),
            },
        },
        "canonical_sha256": canonical_files,
        "derived_sha256": derived_files,
    }


def do_sync(root: Path, include_opencode: bool) -> int:
    errors, warnings, roles_data, files_by_skill = validate_canonical(root)
    if errors:
        print("SYNC ABORTED — errores en fuente canónica:")
        for e in errors:
            print(f"  [ERROR] {e}")
        return 2

    expected = compute_expected_derived(root, roles_data, files_by_skill, include_opencode=include_opencode)

    # Clean managed derived folders cleanly before writing (idempotent & removes stale files)
    managed_dirs = [
        root / ".zcode" / "skills",
        root / ".zcode" / "agents",
        root / ".codex" / "agents",
    ]
    if include_opencode:
        managed_dirs.append(root / ".opencode" / "skills")

    for d in managed_dirs:
        if d.exists():
            shutil.rmtree(d)
        d.mkdir(parents=True, exist_ok=True)

    written = 0
    for rel_path, content in sorted(expected.items()):
        dst = root / rel_path
        dst.parent.mkdir(parents=True, exist_ok=True)
        dst.write_bytes(content)
        written += 1

    manifest = build_manifest(root, roles_data, files_by_skill, expected)
    manifest_path = root / ".agents" / "manifests" / "agent_infra.manifest.json"
    manifest_path.parent.mkdir(parents=True, exist_ok=True)
    manifest_path.write_text(json.dumps(manifest, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")

    print(
        f"SYNC OK: {len(files_by_skill)} skills canónicas, {len(roles_data.get('roles', []))} roles, "
        f"{written} archivos derivados generados y sellados en {rel_posix(manifest_path, root)}."
    )
    for w in warnings:
        print(f"  [WARN] {w}")
    return 0


def do_check(root: Path, as_json: bool) -> int:
    errors, warnings, roles_data, files_by_skill = validate_canonical(root)
    include_opencode = (root / ".opencode" / "skills").exists()
    expected = compute_expected_derived(root, roles_data, files_by_skill, include_opencode=include_opencode)

    drift: list[str] = []

    # Check every expected derived file exists and matches exact bytes
    for rel_path, exp_bytes in sorted(expected.items()):
        p = root / rel_path
        if not p.exists():
            drift.append(f"Falta archivo derivado: {rel_path}")
        else:
            actual_bytes = p.read_bytes()
            if actual_bytes != exp_bytes:
                drift.append(
                    f"DRIFT en archivo derivado {rel_path} "
                    f"(actual={sha256_bytes(actual_bytes)[:12]}, esperado={sha256_bytes(exp_bytes)[:12]})"
                )

    # Check for unexpected/orphaned files inside managed derived dirs
    managed_roots = [root / ".zcode" / "skills", root / ".zcode" / "agents", root / ".codex" / "agents"]
    if include_opencode:
        managed_roots.append(root / ".opencode" / "skills")
    for mr in managed_roots:
        if mr.exists():
            for p in sorted(mr.rglob("*")):
                if p.is_file():
                    rp = rel_posix(p, root)
                    if rp not in expected:
                        drift.append(f"Archivo huérfano/no gestionado en directorio derivado: {rp}")

    # Check manifest SHA-256 parity
    manifest_path = root / ".agents" / "manifests" / "agent_infra.manifest.json"
    if not manifest_path.exists():
        drift.append("Falta .agents/manifests/agent_infra.manifest.json (ejecute --sync).")
    else:
        try:
            stored = json.loads(manifest_path.read_text(encoding="utf-8"))
            computed = build_manifest(root, roles_data, files_by_skill, expected)
            if stored.get("canonical_sha256") != computed.get("canonical_sha256"):
                drift.append("DRIFT en manifest canonical_sha256 (ejecute --sync tras editar fuentes canónicas).")
            if stored.get("derived_sha256") != computed.get("derived_sha256"):
                drift.append("DRIFT en manifest derived_sha256 (ejecute --sync).")
        except json.JSONDecodeError as exc:
            errors.append(f"JSON inválido en agent_infra.manifest.json: {exc}")

    status = "PASS" if (not errors and not drift) else "DRIFT" if (not errors and drift) else "FAIL"
    agents_size = (root / "AGENTS.md").stat().st_size if (root / "AGENTS.md").exists() else 0

    report = {
        "status": status,
        "root": str(root),
        "agents_md_bytes": agents_size,
        "canonical_skills_count": len(files_by_skill),
        "roles_count": len(roles_data.get("roles", [])),
        "derived_files_checked": len(expected),
        "errors": errors,
        "drift": drift,
        "warnings": warnings,
        "platforms": {
            "antigravity": "native_configured_and_validated",
            "codex": "configured_pending_live_smoke_test",
            "glm-zcode": "configured_pending_live_smoke_test",
        },
    }

    if as_json:
        print(json.dumps(report, indent=2, ensure_ascii=False))
    else:
        print(f"STATUS: {status}")
        print(
            f"AGENTS.md: {agents_size} bytes | Skills canónicas: {len(files_by_skill)} | "
            f"Roles: {len(roles_data.get('roles', []))} | Derivados verificados: {len(expected)}"
        )
        for e in errors:
            print(f"  [ERROR] {e}")
        for d in drift:
            print(f"  [DRIFT] {d}")
        for w in warnings:
            print(f"  [WARN] {w}")

    return 0 if status == "PASS" else 2


def main() -> int:
    parser = argparse.ArgumentParser(description="Validador y sincronizador SSOT de MiniCPM Local Runtime.")
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parents[2], help="Raíz del repositorio")
    group = parser.add_mutually_exclusive_group()
    group.add_argument("--check", action="store_true", help="Valida SSOT, skills, roles, enlaces y deriva (solo lectura)")
    group.add_argument("--sync", action="store_true", help="Regenera adaptadores derivados y actualiza manifiesto SHA-256")
    parser.add_argument("--include-opencode", action="store_true", help="Incluye espejo opcional en .opencode/skills/")
    parser.add_argument("--json", action="store_true", help="Salida JSON en modo --check")
    args = parser.parse_args()

    root = args.root.resolve()
    if args.sync:
        return do_sync(root, include_opencode=args.include_opencode)
    return do_check(root, as_json=args.json)


if __name__ == "__main__":
    sys.exit(main())
