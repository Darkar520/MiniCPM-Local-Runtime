# Tablero de Tareas — MiniCPM Local Runtime

> Autoridad de estado de tareas compartida entre **OpenAI Codex**, **Google Antigravity** y **GLM / Z.ai (ZCode)**.
> Regla: ninguna tarea pasa a `DONE` sin evidencia verificable en `coordination/HANDOFF.md`. Dos agentes no editan simultáneamente los mismos archivos sin coordinación y worktree dedicado.

---

## Tareas activas (`IN_PROGRESS`)

*(Fase 0 cerrada; listo para arrancar Fase 1 en `dev/minicpm-local-runtime`.)*

---

## Tareas pendientes (`PENDING`)

| ID | Título | Rol sugerido | Rama sugerida | Dependencias | Criterios de aceptación | Estado | Riesgo de conflicto |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `PREP-002` | Smoke test de solo lectura en OpenAI Codex Desktop (`26.1120+`) | `integration-coordinator` | `dev/minicpm-local-runtime` (solo lectura) | `PREP-001` | Prompt 4.1 de `docs/PLATFORM_COMPATIBILITY.md` verificado | `PENDING` | Nulo |
| `PREP-003` | Smoke test de solo lectura en GLM / Z.ai vía ZCode `4.0.0` | `integration-coordinator` | `dev/minicpm-local-runtime` (solo lectura) | `PREP-001` | `/reload` + prompt 4.2 de `docs/PLATFORM_COMPATIBILITY.md` verificado | `PENDING` | Nulo |
| `BASE-001` | Instalar APK base original (`app-debug.apk`) en Huawei P50 Pro vía ADB y capturar línea base de rendimiento con `MiniCPM5-15B-A2.5B Q3_gud-LCO` | `testing-benchmarks-specialist` | `dev/minicpm-local-runtime` | Huawei P50 Pro conectado vía ADB | 10 métricas de `docs/PERFORMANCE_BASELINE.md` medidas y archivadas en `benchmarks/results/` | `PENDING` | Bajo |
| `FUNC-001` | **Fase 1**: Centro de configuración avanzada + exposición JNI real de parámetros `llama.cpp-omni` (Memory Saver, Expert Predictor, LES depth, sampling, `reasoning_budget_tokens`, 5 perfiles, fix `unload()` y fix `buildGgmlCpu_v86` en Windows) | `llm-inference-specialist` + `android-jni-specialist` | `dev/minicpm-local-runtime` | `FUNC-000` | Controles conectados a efecto real en nativo, tests unitarios + compilación ARM64 verde y verificación de no-regresión | `PENDING` | Medio |
| `FUNC-002` | **Fase 2**: Runtime persistente en segundo plano (`BackgroundInferenceService` FGS, `SessionManager`, `GenerationScheduler`, `llama_set_abort_callback()`, `ApplicationExitInfo`) | `android-jni-specialist` | `dev/minicpm-local-runtime` | `FUNC-001` | Generación continúa al cambiar de app y con pantalla apagada en P50 Pro; cancelación limpia | `PENDING` | Medio |
| `FUNC-003` | **Fase 3**: Servidor API local universal OpenAI-compatible (`127.0.0.1` + auth Bearer + SSE + cola/concurrencia) y pantalla API Center (ADR-008) | `local-api-specialist` + `security-reviewer` | `dev/minicpm-local-runtime` | `FUNC-002` | Pruebas verdes con `curl`, Python (OpenAI SDK), Node.js, controles negativos `401`/`429`/cancelación y revisión cruzada aprobada | `PENDING` | Medio |
| `FUNC-004` | **Fase 4**: Gestión avanzada de modelos sin duplicación (importación GGUF/LCO, SAF/FD, `llama_moe_experts_geometry_from_file`, descargas reanudables, descarga explícita de RAM) | `android-jni-specialist` | `dev/minicpm-local-runtime` | `FUNC-001` | Importación sin copia redundante, lector de cabecera verificado y ciclo `load -> unload -> load` estable | `PENDING` | Medio |
| `FUNC-005` | **Fase 5**: Optimización adaptativa y telemetría local (`llama_perf_context`, TTFT, memoria, térmica, perfiles inteligentes) | `mobile-performance-specialist` | `dev/minicpm-local-runtime` | `FUNC-002` | Métricas medidas vs estimadas claramente etiquetadas y comparaciones A/B en P50 Pro | `PENDING` | Bajo |
| `FUNC-006` | **Fase 6**: Arquitectura multimodal modular (`CapabilityRegistry`, `MultimodalTaskRouter` secuencial 1 modelo en RAM) | `principal-architect` | `dev/minicpm-local-runtime` | `FUNC-003`, `FUNC-004` | Pipeline secuencial validado sin coexistencia de modelos pesados en 8 GB RAM | `PENDING` | Medio |
| `FUNC-007` | **Fase 7**: Validación integral (rendimiento, estabilidad, seguridad, interoperabilidad TokForge/QICN-System/OpenAI y APK ARM64 final) | `testing-benchmarks-specialist` + `security-reviewer` | `dev/minicpm-local-runtime` | `FUNC-005`, `FUNC-006` | Todos los criterios de aceptación de la Sección 14 del prompt maestro cumplidos | `PENDING` | Bajo |

---

## Tareas bloqueadas (`BLOCKED`)

- `BASE-001`: a la espera de conexión física del **Huawei P50 Pro** vía ADB (`adb devices -l` actualmente vacío).

---

## Tareas completadas (`DONE`)

| ID | Título | Agente responsable | Rama | Commit base / resultante | Evidencia verificada | Fecha cierre |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `PREP-001` | Infraestructura agéntica unificada multiplataforma (Fase preparatoria) | Google Antigravity (`2.34.0`) | `main` | `(root)` -> `bccd938`, `07eff17` | `sync_agent_infra.py --check` (`PASS`), `validate_all.py` (`7/7 PASS`), paridad SHA-256 Windows + WSL2 | 2026-12-04 |
| `ENV-001` | Instalar NDK `27.0.12077973`, CMake `4.1.2`, `platforms;android-36.1` y `build-tools;36.1.0` en `E:\AndroidToolchain\sdk` | Google Antigravity (`2.34.0`) | N/A (`E:`) | N/A | `sdkmanager` `SDK_INSTALL_EXIT=0`; `check_env.py` -> `arm64_native_build_ready=True` | 2026-12-04 |
| `FUNC-000` | **Fase 0 — Auditoría y baseline**: integración `OpenBMB/MiniCPM-V-Apps@a7e37b7` + submódulo `llama.cpp-omni@eefebf4e399a`, auditoría completa Android/JNI/LES/background/HTTP, compilación base sin modificaciones y rama `dev/minicpm-local-runtime` | Google Antigravity (`2.34.0`) | `main` -> `dev/minicpm-local-runtime` | `07eff17` -> `95d8ca8` (tag `upstream-baseline-a7e37b7`) + cierre documental Fase 0 | `:app:testDebugUnitTest` (`25/25 PASS`), `:app:assembleDebug -x buildGgmlCpu_v86` (`BUILD SUCCESSFUL`, APK `38.27 MB`, 18 `.so` ARM64, ELF `0x4000` 16 KB verificado), `validate_all.py` (`7/7 PASS`) | 2026-12-04 |
