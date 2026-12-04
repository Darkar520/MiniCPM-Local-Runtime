---
name: multi-agent-coordination
description: >-
  Especialización en coordinación multiplataforma entre OpenAI Codex, Google
  Antigravity y GLM/Z.ai (ZCode): inicio y cierre de sesión, transferencia de tareas
  (HANDOFF.md), recuperación de contexto sin memoria conversacional, ramas y Git
  worktrees en modo paralelo, detección de conflictos, revisión cruzada entre modelos
  y auditoría de sincronización. Usar al iniciar/cerrar sesiones, coordinar trabajo
  paralelo o transferir trabajo entre plataformas.
compatibility: >-
  Portable entre Codex, Antigravity y GLM/ZCode. Basada en Git, archivos Markdown
  compartidos y scripts Python/PowerShell independientes del proveedor.
metadata:
  project: minicpm-local-runtime
  version: "1.0.0"
  canonical_source: .agents/skills/multi-agent-coordination/SKILL.md
---

# Multi-Agent Coordination (Codex / Antigravity / GLM-ZCode)

## Propósito técnico

Garantizar continuidad técnica sin pérdidas entre **OpenAI Codex**, **Google Antigravity** y **GLM/Z.ai (ZCode)** sobre un mismo repositorio Git, eliminando la dependencia de historiales conversacionales privados y previniendo sobrescrituras, divergencias de configuración o conflictos destructivos.

## Alcance y especialización

- Protocolos universales de **inicio de sesión** y **cierre de sesión** (`docs/AGENT_PROTOCOL.md`).
- **Transferencia de tareas** mediante `coordination/HANDOFF.md`, historial inmutable en `coordination/history/` y tablero vivo en `coordination/TASKS.md`.
- **Modo secuencial** (predeterminado en directorio de trabajo compartido) y **modo paralelo** mediante ramas dedicadas (`agent/<plataforma>/<tema>`) y `git worktree` aislados.
- **Asignación de roles universales** (`.agents/roles/ROLES.json`) sin acoplar roles a una marca de IA específica.
- **Prevención y resolución de conflictos**: propiedad explícita de archivos por tarea activa, detección temprana de cambios sin consolidar y merges controlados.
- **Revisión cruzada entre modelos**: flujo autor -> revisor independiente -> verificación empírica -> decisión registrada -> consolidación.
- **Detección de divergencias**: verificación automatizada de `AGENTS.md`, `.agents/skills/`, adaptadores `.zcode/skills/` / `.codex/agents/` y manifiesto SHA-256.

## Procedimiento de trabajo

1. **Al iniciar una sesión en cualquier plataforma**:
   - Ejecutar `python scripts/diagnostics/check_git_state.py` (o `git status -sb && git log -n 5 --oneline`).
   - Leer `AGENTS.md`, `docs/DEVELOPMENT_STATE.md`, `coordination/HANDOFF.md` y `coordination/TASKS.md`.
   - Comprobar si existen cambios locales sin committear o worktrees activos (`git worktree list`). Si hay trabajo sin consolidar de otro agente, **detenerse y coordinar** antes de editar.
   - Si existe desfase entre el commit actual y `DEVELOPMENT_STATE.md`/`HANDOFF.md`, documentarlo primero.
2. **Modo secuencial vs. modo paralelo**:
   - **Secuencial (predeterminado)**: reclamar una tarea en `coordination/TASKS.md` (estado `IN_PROGRESS`, agente responsable, rama, commit base y alcance de archivos), ejecutar, validar y cerrar con handoff completo.
   - **Paralelo**: crear rama + worktree aislado fuera del árbol principal (preferentemente en una ruta corta sin espacios ni OneDrive, ej. `E:\worktrees\minicpm-<tema>`):
     `git worktree add -b agent/<plataforma>/<tema> <ruta_worktree> main`
   - Registrar en `coordination/TASKS.md` el conjunto de módulos/archivos exclusivos de cada rama para impedir ediciones superpuestas.
3. **Revisión cruzada en cambios críticos**:
   - El agente autor deja rama o commit con evidencia de pruebas y `HANDOFF.md`.
   - Un segundo modelo (con skill `architecture-security-review`) audita contra el código, las reglas de `AGENTS.md` y las pruebas reales.
   - Los desacuerdos se resuelven con experimentos, compilación, tests o verificación del código fuente (nunca por mayoría de modelos).
4. **Al cerrar sesión**:
   - Ejecutar `python scripts/sync/sync_agent_infra.py --check` si se modificó infraestructura agéntica.
   - Archivar el handoff anterior en `coordination/history/` cuando cierre una tarea completa y escribir el nuevo `coordination/HANDOFF.md` con todos los campos obligatorios.
   - Actualizar `coordination/TASKS.md` y `docs/DEVELOPMENT_STATE.md`.
5. **Integración controlada de ramas**:
   - Antes de fusionar a `main`, comprobar árbol limpio, ejecutar validaciones y verificar que no haya conflictos silenciosos en `TASKS.md`, `HANDOFF.md` ni adaptadores generados (regenerar adaptadores con `--sync` tras merge si cambiaron skills/roles).

## Restricciones

- **Regla 14**: nunca sobrescribir trabajo de otro agente ni fusionar automáticamente cuando existan conflictos.
- **Regla 20 y 21**: prohibido depender de memoria conversacional; prohibido cerrar sesión sin actualizar `HANDOFF.md` y `TASKS.md`.
- Prohibido `git reset --hard`, `git clean -fd`, `git push --force` o `git push` sin autorización explícita del usuario.
- No asumir que Codex, Antigravity y ZCode pueden invocarse mutuamente de forma automática; el canal autoritativo de coordinación es Git + `coordination/`.

## Estrategias de diagnóstico

- **Detección de conflictos o trabajo concurrente**:
  - Ejecutar `python scripts/diagnostics/check_git_state.py` para inspeccionar rama, estado sucio, worktrees, stash y divergencia frente a `HANDOFF.md`.
- **Desincronización de skills o adaptadores entre plataformas**:
  - Ejecutar `python scripts/sync/sync_agent_infra.py --check`. Si devuelve `DRIFT`, inspeccionar qué archivo canónico o derivado divergió antes de ejecutar `--sync`.

## Criterios de aceptación

- Otro agente (en una plataforma distinta y sin acceso al chat original) puede reanudar la tarea en < 2 minutos leyendo `AGENTS.md`, `DEVELOPMENT_STATE.md`, `HANDOFF.md` y `TASKS.md`.
- `check_git_state.py` y `sync_agent_infra.py --check` reportan estado limpio y coherente.

## Referencias oficiales y del proyecto

- `AGENTS.md`, `docs/AGENT_PROTOCOL.md`, `docs/PLATFORM_COMPATIBILITY.md`
- `coordination/TASKS.md`, `coordination/HANDOFF.md`, `.agents/roles/ROLES.json`
- `scripts/diagnostics/check_git_state.py`, `scripts/sync/sync_agent_infra.py`
