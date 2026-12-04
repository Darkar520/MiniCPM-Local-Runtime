# Plan de Implementación Basado en el Código Real — MiniCPM Local Runtime

> Plan refinado tras auditar `OpenBMB/MiniCPM-V-Apps@a7e37b7f4d0e` (`MiniCPM-V-demo-Android`) y `tc-mb/llama.cpp-omni@eefebf4e399a`.
> **Principio rector**: cambios incrementales por fase, pruebas reproducibles antes de avanzar, preservación estricta de `llama.cpp-omni`/LES y una sola instancia compartida del motor en RAM.

---

## Fase 0 — Auditoría y baseline *(EN CURSO — ÚNICA FASE EJECUTADA AHORA)*

- **Objetivo**: Integrar `OpenBMB/MiniCPM-V-Apps` + submódulo `llama.cpp-omni`, auditar todas las capas reales (Android, JNI, LES/MoE, segundo plano, `tools/server`), preparar toolchain ARM64 en `E:\AndroidToolchain\sdk`, compilar y validar la versión original sin modificaciones (`:app:assembleDebug` + `:app:testDebugUnitTest`), crear rama independiente `dev/minicpm-local-runtime` y documentar el mapa técnico, inventario real de capacidades y plan.
- **Criterios de salida**:
  - Commits de referencia registrados (`a7e37b7f4d0e`, `eefebf4e399a`, tag `upstream-baseline-a7e37b7`).
  - Compilación base ARM64 reproducible verificada (o bloqueos documentados con evidencia exacta) + verificación de bibliotecas `.so` y alineación 16 KB.
  - Documentación viva y `sync_agent_infra.py --check` en `PASS`.

---

## Fase 1 — Centro de configuración avanzada y exposición real de `llama.cpp-omni` *(PENDIENTE)*

- **Alcance basado en el código auditado**:
  - Introducir módulo `runtime/config/` (`InferenceConfig`, `SettingsPersistence`, `PerformanceProfile`, `MemoryBudgetEstimator`).
  - Extender `llama_jni.cpp` y `LlamaEngine.kt` para exponer parámetros **reales ya confirmados en `llama.cpp-omni`**:
    - **Modelo/Generación**: `n_ctx` (`1024..524288` con estimador de KV RAM y bloqueo de riesgo OOM), `max_tokens`, `reasoning_budget_tokens` (`common_params_sampling`), `enable_thinking`, `temperature`, `top_p`, `top_k`, `min_p`, `penalty_repeat`, `penalty_freq`, `penalty_present`, `seed`, `system_prompt`, plantilla de chat y `stop` sequences con holdback UTF-8.
    - **Motor/LES**: **Memory Saver** (`moe_slot_bank > 0`, p. ej. `256`) vs **Fastest Mode** (`moe_slot_bank = 0`) manteniendo siempre `use_extra_bufts = false` en archivos LCO, **Expert Predictor** (`moe_expert_predictor`), **Lookahead Prefetch Depth** (`llama_set_moe_lookahead_prefetch_depth`, `0..16`), ventana decode por capa (`LLAMA_MOE_DECODE_WINDOW`), `llama_moe_park_expert_memory` / `llama_moe_prewarm_experts`, `n_threads`, `n_threads_batch`, `n_batch`, `n_ubatch`, `use_mmap`, `use_mlock` (con guardia OOM), `flash_attn_type`, cuantización KV (`type_k`, `type_v`).
    - **Safety net de crash en 8 GB** (inspirado en `MiniCPMModelConst.swift:1450-1491`): detectar si `Fastest` fue terminado por LMK antes de completar el primer turno y revertir automáticamente a `Memory Saver` con aviso visible.
    - **No exponer controles ficticios**: ocultar Vulkan/OpenCL/NPU-LLM mientras no tengan backend compilado y verificado para el dispositivo.
  - Implementar 5 perfiles persistentes (`Ahorro de memoria`, `Equilibrado`, `Máximo rendimiento`, `Razonamiento profundo`, `Personalizado`) con recomendación automática por hardware (8 GB RAM + ARMv8.2-a).
  - Corregir fuga/doble-free potencial en `llama_jni.cpp:unload()` (poner punteros globales a `nullptr`).
- **Validación**: pruebas unitarias de estimación de memoria, persistencia y validación de rangos; pruebas de efecto real en JNI (incluyendo `seed` determinista) y benchmark en Huawei P50 Pro comparando `Fastest` vs `Memory Saver + Predictor`.

---

## Fase 2 — Runtime persistente en segundo plano *(PENDIENTE)*

- **Alcance basado en la causa raíz hallada**:
  - Desacoplar `LlamaEngine` de `MainActivity` eliminando `generationJob?.cancel()` en `MainActivity.onStop()` y `engine.destroy()` destructivo en `onDestroy()`.
  - Introducir `BackgroundInferenceService` (`Foreground Service` + `StateFlow` / binder, siguiendo y ampliando el patrón probado de `ModelDownloadService.kt`), notificación persistente con estado vivo y acción de **Cancelar / Detener**, y `PARTIAL_WAKE_LOCK` acotado estrictamente a inferencia activa o servidor autorizado.
  - Introducir `SessionManager` (sesión de chat persistida en memoria de proceso/disco ligero para recuperar respuestas al volver a `MainActivity`) y `GenerationScheduler` (concurrencia=1, cola FIFO acotada).
  - Cablear `llama_set_abort_callback()` (`llama.h:1054`) para interrumpir inmediatamente incluso durante prefill largo.
  - Capturar `ApplicationExitInfo` (`API 30+`) al arrancar para diagnosticar cierres LMK/PowerGenie bajo EMUI y mostrar guía honesta de exención de batería.
- **Validación**: pruebas unitarias de máquina de estados y cancelación; prueba real en Huawei P50 Pro cambiando de app y apagando pantalla durante generación larga.

---

## Fase 3 — Servidor API local universal y centro de configuración API *(PENDIENTE)*

- **Alcance (ver ADR-008)**:
  - Servidor HTTP embebido ligero en Kotlin dentro de `BackgroundInferenceService` compartiendo **la misma instancia única del motor** (`GenerationScheduler` -> `InferenceEngineAdapter`), apagado por defecto y enlazado a `127.0.0.1:8080` por defecto.
  - Fase 3a (núcleo OpenAI): `GET /v1/models`, `POST /v1/chat/completions` (streaming SSE con flush inmediato por token y modo no-streaming), `GET /health`, `GET /ready`, `Authorization: Bearer <key>` almacenada de forma segura, CORS seguro, timeouts, límites de cola (`429`/`503`), errores estructurados, `request_id`, cancelación por desconexión de socket propagada a `llama_set_abort_callback()`.
  - Fase 3b (extensiones verificadas): `POST /v1/completions`, `POST /v1/responses` (si semánticamente completo), JSON Schema y Tool Calling apoyados en `common_grammar` / `common_chat_*` de `llama-common`, cancelación explícita por ID y endpoint de estadísticas reales.
  - UI **API Server / Local API**: interruptor activar/desactivar, selector `localhost` vs `LAN` (con advertencia explícita y auth obligatoria), puerto, IP local, Base URL, Model ID, gestión de API keys (generar/revocar/regenerar/copiar), conexiones activas, cola, límites y estadísticas sin loggear prompts ni claves por defecto.
  - Revisar `network_security_config.xml` para evitar `cleartextTrafficPermitted="true"` global injustificado.
- **Validación**: suite automatizada con `curl`, Python (SDK OpenAI), Node.js (`fetch` SSE), controles negativos (`401`, `429`, desconexión mid-stream) y revisión cruzada de seguridad (`architecture-security-review`).

---

## Fase 4 — Gestión avanzada de modelos sin duplicación *(PENDIENTE)*

- **Alcance**:
  - Ampliar `ModelRegistry` y `ModelLifecycleManager` preservando el catálogo oficial `ModelInfo.AVAILABLE_MODELS` y la descarga racing HF/ModelScope con `Range` resume + MD5.
  - Añadir importación manual de `.gguf` y archivos LCO sin duplicar gigabytes: evaluar apertura por FD nativo (`ParcelFileDescriptor` / `/proc/self/fd/<fd>`) o directorio externo compartido según restricciones Scoped Storage/Android 12.
  - Exponer `llama_moe_experts_geometry_from_file()` (`llama.h:636`) + lector ligero de cabecera GGUF (arquitectura, cuantización, `les.moe.layout`, tamaño, estimación de RAM) antes de aceptar o cargar un modelo.
  - Configuraciones individuales por modelo, verificación SHA-256/MD5 incremental, descarga explícita de RAM (`unload` garantizado antes de cargar otro) y detección de archivos incompatibles.
- **Validación**: tests con fixtures GGUF sintéticos pequeños + prueba real en dispositivo sin copia redundante de `MiniCPM5-15B-A2.5B Q3_gud-LCO`.

---

## Fase 5 — Optimización adaptativa y telemetría local *(PENDIENTE)*

- **Alcance**:
  - `PerformanceMonitor`: exponer `llama_perf_context()` (`t_load_ms`, `t_p_eval_ms`, `t_eval_ms`, `n_p_eval`, `n_eval`), TTFT real, `/proc/self/status` (`VmRSS`, `VmHWM`, `RssAnon`, `RssFile`), `ActivityManager.MemoryInfo`, estado térmico (`PowerManager.getCurrentThermalStatus()` + temperatura batería), duración y `finish_reason`.
  - Evaluar exposición segura de `llama_moe_slot_runtime::counters_snapshot()` (o etiquetar estadísticas LES como no expuestas si se mantiene el submódulo sin parchear).
  - `AdaptiveOptimizer`: recomendaciones transparentes y reversibles (con aprobación/control del usuario) según memoria libre y nivel térmico.
  - Evaluar opcionalmente backend OpenCL/Vulkan en Adreno 660 solo mediante experimento aislado A/B (nunca habilitar por defecto sin demostrar estabilidad y mejora real en Huawei P50 Pro).
- **Validación**: comparaciones A/B según `benchmarks/protocols/benchmark_protocol.v1.md` en Huawei P50 Pro.

---

## Fase 6 — Integración multimodal modular *(PENDIENTE)*

- **Alcance**:
  - `CapabilityRegistry` y `MultimodalTaskRouter` sobre los modelos ya soportados por el motor (`MiniCPM5` texto/razonamiento, `MiniCPM-V` visión, `MiniCPM-OCR` + `LayoutDetector` documentos, `VoxCPM2` TTS).
  - Política estricta de **ejecución secuencial** en 8 GB RAM: descargar completamente el modelo A (`unload` + verificación de liberación) antes de cargar el modelo B en pipelines encadenados (`Imagen -> VLM/OCR -> MiniCPM5 -> VoxCPM2`).
- **Validación**: pruebas de pipeline secuencial verificando pico de RAM y ausencia de cargas simultáneas.

---

## Fase 7 — Validación integral y entrega APK ARM64 *(PENDIENTE)*

- **Alcance**: suite completa de regresión funcional, estabilidad de sesiones largas, seguridad (revisión cruzada multiagente), interoperabilidad con clientes externos (TokForge, QICN-System, OpenAI SDK), benchmarks finales contra `docs/PERFORMANCE_BASELINE.md` en Huawei P50 Pro y generación de APK ARM64 instalable y verificada.
