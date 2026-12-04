# Tablero de Tareas — MiniCPM Local Runtime

> Autoridad de estado de tareas compartida entre **OpenAI Codex**, **Google Antigravity** y **GLM / Z.ai (ZCode)**.
> Regla: ninguna tarea pasa a `DONE` sin evidencia verificable en `coordination/HANDOFF.md`. Dos agentes no editan simultáneamente los mismos archivos sin coordinación y worktree dedicado.

---

## Tareas activas (`IN_PROGRESS`)

| ID | Título | Agente responsable | Rama | Commit base | Archivos / módulos afectados | Dependencias | Criterios de aceptación | Estado | Riesgo de conflicto |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `PREP-001` | Infraestructura agéntica unificada multiplataforma (Fase 0) | Google Antigravity | `main` | `(root initial)` | `AGENTS.md`, `.agents/`, `.zcode/`, `.codex/`, `docs/`, `coordination/`, `scripts/`, `benchmarks/`, `tests/`, `.gitignore` | Ninguna | `validate_all.py` y `sync_agent_infra.py --check` en `PASS`, adaptadores sellados SHA-256, commit limpio en `main`, informe final con 26 entregables | `IN_PROGRESS` | Bajo (modo secuencial) |

---

## Tareas pendientes (`PENDING`)

| ID | Título | Rol sugerido | Rama sugerida | Dependencias | Criterios de aceptación | Estado | Riesgo de conflicto |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `PREP-002` | Smoke test de solo lectura en OpenAI Codex Desktop (`26.1120+`) | `integration-coordinator` | `main` (solo lectura) | `PREP-001` | Ejecutar prompt 4.1 de `docs/PLATFORM_COMPATIBILITY.md`, confirmar `PASS` de los 10 puntos y actualizar estado en `PLATFORM_COMPATIBILITY.md` | `PENDING` | Nulo (solo lectura) |
| `PREP-003` | Smoke test de solo lectura en GLM / Z.ai vía ZCode `4.0.0` | `integration-coordinator` | `main` (solo lectura) | `PREP-001` | Ejecutar `/reload` + prompt 4.2 de `docs/PLATFORM_COMPATIBILITY.md`, confirmar `PASS` de los 10 puntos y actualizar estado en `PLATFORM_COMPATIBILITY.md` | `PENDING` | Nulo (solo lectura) |
| `ENV-001` | Instalar NDK `27.0.12077973` y CMake `4.1.2` en `E:\AndroidToolchain\sdk` + definir `ANDROID_HOME`/`JAVA_HOME` + evaluar workspace fuera de OneDrive en `E:` | `android-jni-specialist` | N/A (entorno local) | Autorización explícita del usuario | `python scripts/diagnostics/check_env.py` reporta `arm64_native_build_ready=true` y espacio libre suficiente | `PENDING` | Bajo |
| `FUNC-000` | Recibir prompt maestro de MiniCPM Local Runtime e incorporar `OpenBMB/MiniCPM-V-Apps` + submódulo `llama.cpp-omni` según ADR-002 | `upstream-integration-specialist` + `principal-architect` | `integration/upstream-initial` | Prompt maestro + `ENV-001` | Integración limpia sin Git anidados ni pérdida de `AGENTS.md`, compilación `arm64-v8a` verde y captura de línea base en Huawei P50 Pro | `BLOCKED` *(esperando prompt maestro)* | Alto (merge inicial) |

---

## Tareas bloqueadas (`BLOCKED`)

- `FUNC-000`: bloqueada por diseño hasta recibir el **prompt maestro** del usuario y autorización para completar dependencias nativas (`ENV-001`).

---

## Tareas completadas (`DONE`)

*(Se actualizará al cerrar `PREP-001` tras ejecutar todas las validaciones y el commit consolidado.)*
