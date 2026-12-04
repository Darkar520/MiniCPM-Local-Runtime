# Matriz de Capacidades — MiniCPM Local Runtime

Estados permitidos (sin ambigüedad):
- `IMPLEMENTADO_Y_VERIFICADO`: existe en este repositorio y se verificó su ejecución real.
- `CONFIGURADO_PENDIENTE_VALIDACION`: existe configurado en este repositorio, pendiente de prueba viva en la plataforma o hardware objetivo.
- `DISPONIBLE_UPSTREAM`: confirmado en los archivos inspeccionados de `OpenBMB/MiniCPM-V-Apps@a7e37b7f4d0e` / `tc-mb/llama.cpp-omni@7bee43349f06` (aún no incorporado localmente).
- `PENDIENTE`: planificado para fases funcionales tras recibir el prompt maestro.
- `BLOQUEADO_DEPENDENCIA`: requiere instalar o conectar una dependencia faltante antes de poder ejecutarse.
- `NO_SOPORTADO`: no soportado por hardware o por la revisión inspeccionada.

---

## 1. Infraestructura agéntica y entorno de ingeniería (Fase 0)

| Capacidad | Estado | Evidencia / Notas |
| :--- | :--- | :--- |
| Contrato universal `AGENTS.md` | `IMPLEMENTADO_Y_VERIFICADO` | Raíz del proyecto, 21 reglas obligatorias, < 20 KB |
| Biblioteca de 11 skills canónicas (`.agents/skills/`) | `IMPLEMENTADO_Y_VERIFICADO` | Validación automatizada de frontmatter, nombres y referencias |
| 10 roles universales (`.agents/roles/ROLES.json`) | `IMPLEMENTADO_Y_VERIFICADO` | Desacoplados de proveedor; adaptadores generados |
| Sincronización y verificación SHA-256 (`.zcode/` y `.codex/`) | `IMPLEMENTADO_Y_VERIFICADO` | `scripts/sync/sync_agent_infra.py --sync` y `--check` |
| Diagnóstico de entorno, Git y ADB | `IMPLEMENTADO_Y_VERIFICADO` | `scripts/diagnostics/{check_env,check_git_state,check_adb_device}.py` |
| Memoria técnica persistente (`docs/` + `coordination/`) | `IMPLEMENTADO_Y_VERIFICADO` | 12 docs + `TASKS.md` + `HANDOFF.md` + protocolos |
| Validación viva de descubrimiento en Antigravity | `IMPLEMENTADO_Y_VERIFICADO` | Ejecutado y verificado desde esta sesión Antigravity |
| Validación viva de descubrimiento en Codex Desktop / CLI | `CONFIGURADO_PENDIENTE_VALIDACION` | Adaptadores listos; requiere smoke test desde sesión Codex |
| Validación viva de descubrimiento en GLM / ZCode 4.0.0 | `CONFIGURADO_PENDIENTE_VALIDACION` | Espejo `.zcode/skills/` y `.zcode/agents/` sellados; requiere smoke test desde ZCode |
| Compilación nativa Android `arm64-v8a` en esta máquina | `BLOQUEADO_DEPENDENCIA` | Faltan NDK `27.0.12077973` y CMake `4.1.2` en `E:\AndroidToolchain\sdk` |
| Pruebas/perfilado en Huawei P50 Pro vía ADB | `BLOQUEADO_DEPENDENCIA` | ADB `37.0.1` disponible en `E:`, pero ningún dispositivo conectado actualmente |

---

## 2. Motor de inferencia, hardware y runtime funcional (referencia para fases futuras)

| Capacidad | Estado | Evidencia / Notas |
| :--- | :--- | :--- |
| Inferencia offline Android `arm64-v8a` vía `llama.cpp-omni` | `DISPONIBLE_UPSTREAM` | Verificado en `OpenBMB/MiniCPM-V-Apps@a7e37b7f4d0e` |
| Soporte `MiniCPM5-15B-A2.5B` (MoE + LES + Expert Predictor + LCO) | `DISPONIBLE_UPSTREAM` | Submódulo pineado `eefebf4e39`; fixes LES adicionales en `master` (`49dc920b01`, `d364fca45a`) |
| Ejecución `libggml-cpu-v86.so` (`i8mm` + `bf16`) en Huawei P50 Pro | `NO_SOPORTADO` | Snapdragon 888 es ARMv8.2-a (`dotprod`/`fp16`, sin `i8mm`/`bf16`); debe usar `libggml-cpu.so` baseline |
| Aceleración GPU Vulkan / OpenCL en Adreno 660 bajo EMUI | `PENDIENTE` | Requiere verificación de build, estabilidad y presión de RAM en hardware físico |
| Aceleración NPU / QNN para texto MoE/LCO | `NO_SOPORTADO` *(hasta prueba en contrario)* | En upstream solo se observó `qnn_vit*.cpp` (codificador visual); no asumir soporte NPU para LLM MoE |
| Configuración avanzada de inferencia conectada al motor | `PENDIENTE` | Fase funcional posterior al prompt maestro |
| Ejecución persistente en segundo plano (Foreground/Bound Service) | `PENDIENTE` | Fase funcional; requiere validación real en Huawei P50 Pro (Android 12/EMUI) |
| Servidor HTTP local OpenAI-compatible (Chat Completions + SSE) | `PENDIENTE` | Fase funcional; apagado por defecto y en `127.0.0.1` |
| Endpoint OpenAI Responses API (`/v1/responses`) | `PENDIENTE` | Sujeto a viabilidad y paridad real; prohibido simular |
| Tool Calling + JSON Schema | `PENDIENTE` | Sujeto a soporte real de plantilla/gramática del modelo cargado |
| Integración con TokForge y runtimes propios | `PENDIENTE` | Fase funcional posterior al prompt maestro |
| Gestión multimodelo sin duplicación (SAF/FD + SHA-256 + descargas reanudables) | `PENDIENTE` | Fase funcional posterior al prompt maestro |
| Arquitectura multimodal modular (VPM/APM/OCR/TTS) | `DISPONIBLE_UPSTREAM` *(demo)* / `PENDIENTE` *(modular runtime)* | Depende del modelo cargado y presupuesto de 8 GB RAM |
