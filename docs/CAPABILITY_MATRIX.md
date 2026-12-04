# Matriz de Capacidades Reales — MiniCPM Local Runtime

> Inventario auditado directamente sobre el código fuente real de:
> - `OpenBMB/MiniCPM-V-Apps@a7e37b7f4d0e` (`MiniCPM-V-demo-Android`)
> - `tc-mb/llama.cpp-omni@eefebf4e399a3cc99119cb097d6f4c9e8f329365`

Estados:
- `EXPUESTO_EN_ANDROID`: implementado y conectado de extremo a extremo hoy en `MiniCPM-V-demo-Android`.
- `SOPORTADO_EN_MOTOR_NO_EXPUESTO`: confirmado en el código de `llama.cpp-omni@eefebf4e399a` (`include/llama.h` / `common/` / `src/`), pero aún no cableado en `llama_jni.cpp` / Kotlin.
- `PARCIAL_EN_MOTOR`: existe parcialmente (requiere bridge C++ interno, flag CMake o validación empírica en hardware antes de exponer).
- `NO_SOPORTADO_ACTUAL`: ausente en la compilación/hardware objetivo o incompatible con restricciones de 8 GB / Snapdragon 888.
- `PENDIENTE_FASE_FUNCIONAL`: responsabilidad nueva de capa Android (servidor HTTP, FGS inferencia, perfiles, enrutamiento multimodal).

---

## 1. Parámetros del modelo y generación (Sección 5.1)

| Capacidad | Estado real | Evidencia en código fuente | Plan / Restricción |
| :--- | :--- | :--- | :--- |
| Longitud de contexto (`n_ctx`) | `EXPUESTO_EN_ANDROID` *(solo por código OCR; sin UI)* | `llama_jni.cpp:83,333-335,351` (`setInferenceProfileNative`) -> `ctx_params.n_ctx` | Fase 1: UI con opciones `1024..524288` + validador de presupuesto RAM vs `llama_model_n_ctx_train()` y bloqueo ante riesgo OOM en 8 GB |
| Máximo de tokens de generación (`max_tokens`) | `EXPUESTO_EN_ANDROID` *(fijo en `1024` para chat)* | `LlamaEngine.kt:65,1313` -> `llama_jni.cpp:809,915` (`stop_generation_position`) | Fase 1: configurable en UI y por solicitud API |
| Activación/desactivación modo Thinking | `EXPUESTO_EN_ANDROID` | `MainActivity.kt:170`, `LlamaEngine.kt:1168`, `llama_jni.cpp:97-111,279` | Fase 1: integrar con configuración unificada y API |
| Presupuesto de razonamiento (`reasoning_budget_tokens`) | `SOPORTADO_EN_MOTOR_NO_EXPUESTO` | `llama.cpp-omni/common/common.h:277-281` (`reasoning_budget_tokens`, `start/end/forced`) en `common_sampler` | Fase 1: cablear a través de `llama_jni.cpp` distinguiéndolo de `n_ctx` y `max_tokens` |
| `temperature`, `top_k`, `top_p` | `EXPUESTO_EN_ANDROID` *(fijos `0.7 / 0 / 1.0` en chat; parametrizados en OCR)* | `llama_jni.cpp:84-86,315-320,351` | Fase 1: exponer en configuración avanzada + recarga/recreación de sampler |
| `min_p` | `SOPORTADO_EN_MOTOR_NO_EXPUESTO` | `common/common.h:220` (`min_p`, default `0.05f` en struct; `llama_jni.cpp` no lo asigna explícitamente) | Fase 1: cablear en `new_sampler()` (cuidado: alinear default `0.0f` con MiniCPM5 `sampling` en iOS) |
| `repeat_penalty`, `frequency_penalty`, `presence_penalty` | `SOPORTADO_EN_MOTOR_NO_EXPUESTO` | `common/common.h:227-230` (`penalty_last_n`, `penalty_repeat`, `penalty_freq`, `penalty_present`) | Fase 1: cablear en `new_sampler()`; notar semántica de ventana `penalty_last_n` |
| `seed` | `SOPORTADO_EN_MOTOR_NO_EXPUESTO` | `common/common.h:213` (`seed = LLAMA_DEFAULT_SEED`) | Fase 1: cablear en `new_sampler()` (esencial también para benchmarks deterministas) |
| System Prompt personalizado | `EXPUESTO_EN_ANDROID` *(API Kotlin existe, no usada por UI chat)* | `LlamaEngine.kt:1174` -> `llama_jni.cpp:473` (`processSystemPrompt`) | Fase 1: exponer en UI/perfiles y por solicitud API |
| Plantillas de conversación (Chat Templates) | `EXPUESTO_EN_ANDROID` *(solo plantilla por defecto del GGUF)* | `llama_jni.cpp:344` (`common_chat_templates_init(g_model, "")`) | Fase 1: permitir override opcional validado y soporte multi-mensaje completo en API |
| Tokens y secuencias de parada (`stop`) | `SOPORTADO_EN_MOTOR_NO_EXPUESTO` | Hoy `llama_jni.cpp:960-979` solo detiene por `stop_generation_position` y `llama_vocab_is_eog` | Fase 1/3: implementar holdback buffer UTF-8 + detección exacta de stop strings y `finish_reason` |

---

## 2. Motor de inferencia, LES, memoria y backends (Sección 5.2)

| Capacidad | Estado real | Evidencia en código fuente | Plan / Restricción |
| :--- | :--- | :--- | :--- |
| **Fastest Mode** (`moe_slot_bank = 0`, full `mmap`, `noExtraBufts = true`) | `EXPUESTO_EN_ANDROID` *(hardcoded para MiniCPM5-15B)* | `ModelInfo.kt:200-201`, `llama_jni.cpp:152-157`, `minicpm5-moe.cpp:100-105` | Preservar + añadir advertencia y crash-safe fallback en 8 GB (patrón iOS `applyMmapCrashRecoveryIfNeeded`) |
| **Memory Saver** (`moe_slot_bank > 0`, p. ej. `256`, `noExtraBufts = true`) | `SOPORTADO_EN_MOTOR_NO_EXPUESTO` | `llama.h:325`, `llama-moe-slot.cpp`, `minicpm5-moe.cpp:68-138`, iOS `MiniCPMModelConst.swift:1399,1572` | **Prioridad alta Fase 1** para estabilidad en Huawei P50 Pro (8 GB RAM) |
| **Expert Predictor** (`moe_expert_predictor`) | `SOPORTADO_EN_MOTOR_NO_EXPUESTO` | `llama.h:330` (requiere `moe_slot_bank > 0` y predictor embebido en GGUF) | Fase 1: exponer solo cuando el modelo tiene `les.moe.layout` y está en modo Memory Saver |
| **Configuración LES / Lookahead Prefetch Depth** | `SOPORTADO_EN_MOTOR_NO_EXPUESTO` | `llama.h:1022-1023` (`llama_set_moe_lookahead_prefetch_depth`, `0..16`) + env `LLAMA_MOE_DECODE_WINDOW` | Fase 1: exponer `lookahead_prefetch_depth` y tamaño de caché/ventana decode por capa (`c`) |
| **Precarga / estacionamiento de expertos** (`prewarm` / `park`) | `SOPORTADO_EN_MOTOR_NO_EXPUESTO` | `llama.h:1028,1035` (`llama_moe_park_expert_memory`, `llama_moe_prewarm_experts`) | Fase 1/5: evaluar `park` tras fin de turno en memoria limitada |
| **Hilos de CPU** (`n_threads`, `n_threads_batch`) | `SOPORTADO_EN_MOTOR_NO_EXPUESTO` *(fijo en `4`)* | `llama_jni.cpp:35,303-304`, `llama.h:1011` (`llama_set_n_threads`) | Fase 1: configurable (recomendado 4 en Snapdragon 888 1×X1+3×A78; validar en P50 Pro) |
| **Batch Size y Micro Batch Size** (`n_batch`, `n_ubatch`) | `PARCIAL_EN_MOTOR` *(en Android `n_batch=2048` fijo, `n_ubatch` parametrizable)* | `llama_jni.cpp:44,301-302,343` (`llama_batch_init` debe coincidir con `n_batch`) | Fase 1: parametrizar ambos validando `n_ubatch <= n_batch` |
| **Memory Mapping (`use_mmap`) y Direct I/O (`use_direct_io`)** | `SOPORTADO_EN_MOTOR_NO_EXPUESTO` | `llama.h:334-335` (`llama_model_params`) | Fase 1: exponer con advertencia (desactivar `mmap` en 6.8 GB / 8 GB RAM causa OOM inmediato) |
| **Memory Locking (`use_mlock`)** | `SOPORTADO_EN_MOTOR_NO_EXPUESTO` | `llama.h:336` | **Bloquear/desaconsejar fuertemente en 8 GB con modelos grandes** (causa muerte LMK/OOM) |
| **Flash Attention (`flash_attn_type`)** | `SOPORTADO_EN_MOTOR_NO_EXPUESTO` | `llama.h:192,364` (`LLAMA_FLASH_ATTN_TYPE_AUTO/DISABLED/ENABLED`) | Fase 1: exponer y validar efecto real en CPU ARM64 |
| **Cuantización de KV Cache (`type_k`, `type_v`)** | `SOPORTADO_EN_MOTOR_NO_EXPUESTO` | `llama.h:379-380` (`ggml_type`: `F16`, `Q8_0`, `Q4_0`, etc.; marcado `[EXPERIMENTAL]`) | Fase 1: exponer como opción explícita del usuario (nunca degradación silenciosa, Regla 11) |
| **Abort nativo durante `llama_decode`** | `SOPORTADO_EN_MOTOR_NO_EXPUESTO` | `llama.h:385,1054` (`llama_set_abort_callback`, funciona en CPU) | **Prioridad alta Fase 2/3**: permite abortar prefill largo al cancelar desde UI o API |
| **Backend CPU ARM64 (`arm64-v8a` + KleidiAI + OpenMP)** | `EXPUESTO_EN_ANDROID` | `CMakeLists.txt:16-19`, `CpuFeatures.kt` (`baseline` en Snapdragon 888 ARMv8.2-a; `v86` excluida) | Activo y principal para Huawei P50 Pro |
| **Backend GPU Vulkan / OpenCL (`n_gpu_layers`, Adreno 660)** | `NO_SOPORTADO_ACTUAL` *(en build Android actual; código existe en `ggml/src/ggml-vulkan` y `ggml-opencl`)* | `CMakeLists.txt:49-51` lo desactiva deliberadamente; `llama_jni.cpp:148` fija `n_gpu_layers=0` | **NO mostrar en UI** salvo que en Fase 5 se compile, pruebe y certifique estabilidad/RAM en Adreno 660 (EMUI) |
| **Aceleración NPU (Hexagon QNN)** | `NO_SOPORTADO_ACTUAL` *(para LLM/MoE; stub en build open-source para OCR ViT)* | `QnnVit.kt:86` mapea `SM8350` -> `v73` **solo para OCR 1.0 ViT**, y `CMakeLists.txt:65-70` compila `qnn_vit_stub.cpp` sin SDK propietario QAIRT 2.51.200 | **NO mostrar aceleración NPU para MiniCPM5/LLM** (Regla 4 y 5) |

---

## 3. API local, segundo plano, modelos, multimodalidad y telemetría

| Capacidad | Estado real | Evidencia en código fuente | Plan |
| :--- | :--- | :--- | :--- |
| Servidor HTTP embebido OpenAI API (`/v1/models`, `/v1/chat/completions`, `/health`, `/ready`) | `PENDIENTE_FASE_FUNCIONAL` | `llama.cpp-omni/tools/server/` existe como binario CLI separado; Android no tiene servidor embebido aún | Fase 3: servidor HTTP Kotlin embebido compartiendo la única instancia `InferenceEngineAdapter` |
| Gramática JSON Schema y Tool Calling nativos | `SOPORTADO_EN_MOTOR_NO_EXPUESTO` | `common/common.h:175-209`, `common/chat.h`, `llama-common` ya enlazado | Fase 3b / 6: reutilizar `common_grammar` y `common_chat_*` desde JNI sin reinventar parsers |
| Embeddings (`ctx_params.embeddings`) | `SOPORTADO_EN_MOTOR_NO_EXPUESTO` | `llama.h:389,1039` (solo en modelos compatibles con embeddings) | Fase 3b: exponer solo si el modelo cargado soporta embeddings |
| Inferencia persistente en segundo plano (FGS) | `PENDIENTE_FASE_FUNCIONAL` *(roto hoy en `MainActivity.onStop()`)* | `MainActivity.kt:773-776` cancela `generationJob`; `ModelDownloadService.kt` prueba que FGS + WakeLock funciona para descargas | Fase 2: `BackgroundInferenceService` + `SessionManager` + `GenerationScheduler` |
| Importación manual GGUF/LCO sin duplicar + geometría pre-carga | `PARCIAL_EN_MOTOR` | `llama.h:636` (`llama_moe_experts_geometry_from_file`) ya lee metadatos sin cargar pesos; Android hoy solo soporta catálogo fijo `ModelInfo.AVAILABLE_MODELS` en `filesDir/models/` | Fase 4: lector de cabecera GGUF/LCO, importación SAF/FD o directorio externo sin copias redundantes |
| Telemetría nativa (`tok/s`, prefill, TTFT, load time) | `SOPORTADO_EN_MOTOR_NO_EXPUESTO` | `llama.h:1596-1617` (`llama_perf_context_data`: `t_load_ms`, `t_p_eval_ms`, `t_eval_ms`, `n_p_eval`, `n_eval`) | Fase 5: exponer vía JNI + `/proc/self/status` + `ActivityManager.MemoryInfo` + `PowerManager.getCurrentThermalStatus()` |
| Estadísticas internas LES (`miss`, `bytes`, `install_ns`) | `PARCIAL_EN_MOTOR` | `llama-moe-slot.h:64-73` (`counters_snapshot()`, actualmente no exportado en `llama.h`) | Fase 5: evaluar exposición limpia o marcar como `no disponible` si no se parchea el submódulo |
| Multimodalidad (VLM, OCR, TTS VoxCPM2) | `EXPUESTO_EN_ANDROID` *(en Activities separadas)* | `MainActivity.kt` (VLM/video), `OcrActivity.kt` + `OcrEngine.kt` + `LayoutDetector.kt`, `TtsActivity.kt` + `TtsEngine.kt` + `omni_jni.cpp` | Fase 6: `MultimodalTaskRouter` secuencial (1 modelo pesado en RAM a la vez) |
