# Matriz de Capacidades Reales — MiniCPM Local Runtime

Estado del árbol local sobre `58a413a`. «Expuesto en Android» describe código conectado para la variante indicada. La aceptación física y la promoción requieren su propia evidencia. Incluye el diseño de contexto de `PLAN-003`, el inventario de especulación de `PLAN-004` y el artefacto DSpark de `PLAN-005`. [Auditoría](IMPLEMENTATION_AUDIT.md) · [Línea base](PERFORMANCE_BASELINE.md).

> Inventario auditado directamente sobre el código fuente real de:
> - `OpenBMB/MiniCPM-V-Apps@a7e37b7f4d0e` (`MiniCPM-V-demo-Android`)
> - `tc-mb/llama.cpp-omni@eefebf4e399a3cc99119cb097d6f4c9e8f329365`

Estados:
- `EXPUESTO_EN_ANDROID`: implementado y conectado de extremo a extremo hoy en `MiniCPM-V-demo-Android`.
- `SOPORTADO_EN_MOTOR_NO_EXPUESTO`: confirmado en el código de `llama.cpp-omni@eefebf4e399a` (`include/llama.h` / `common/` / `src/`), pero aún no cableado en `llama_jni.cpp` / Kotlin.
- `PARCIAL_EN_MOTOR`: existe parcialmente (requiere bridge C++ interno, flag CMake o validación empírica en hardware antes de exponer).
- `NO_SOPORTADO_ACTUAL`: ausente en la compilación/hardware objetivo o incompatible con restricciones de 8 GB / Snapdragon 888.
- `PENDIENTE_FASE_FUNCIONAL`: responsabilidad nueva de capa Android (servidor HTTP, FGS inferencia, calibración de perfiles, enrutamiento multimodal).
- `EXPERIMENTAL_LAB`: control o artefacto de laboratorio con alcance verificado específico, pendiente de la puerta para promoverlo.

---

## 1. Parámetros del modelo y generación (Sección 5.1)

| Capacidad | Estado real | Evidencia en código fuente | Plan / Restricción |
| :--- | :--- | :--- | :--- |
| Longitud de contexto (`n_ctx`) | `EXPUESTO_EN_ANDROID` · ajustes locales acotados | `RuntimeSettingsActivity.kt` ofrece 2048/4096/8192. `RuntimeConfig.MAX_N_CTX=8192`. El pin exporta `llama_model_n_ctx_train()` y JNI consulta el contexto entrenado. | Fase 1 `FUNC-001` (A/H) · escalera dinámica y guardas físicas. Fase 4 `FUNC-004` (B) · geometría por motor. Fase 5 `FUNC-005` (I/J/G) · calibración. [Contrato de contexto](UNIVERSAL_EDGE_RUNTIME_SPEC.md#41-admisión-física-de-contexto-y-límite-de-generación). |
| Máximo de tokens de generación (`max_tokens`) | `EXPUESTO_EN_ANDROID` · tope fijo | `RuntimeConfig.kt` define default 1024 y máximo 2048. `RequestOutcome` usa hoy `Length` sin distinguir los dos presupuestos. | Fase 1 `FUNC-001` · ampliar en contexto admitido, «Hasta límite de contexto» y causa tipada. Fase 3 · mapear a contrato HTTP en Puerta F. |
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
| **Memory Saver** (`moe_slot_bank > 0`, `noExtraBufts=true`) | `EXPERIMENTAL_LAB` | El pin CPU requiere el [puerto aislado](../benchmarks/results/20261204_58a413a_p50_q3gud_lco_extreme_ab.md#límite-del-banco-les-en-el-backend-cpu-pineado). Banco 256 generó en el Huawei. Por FD el banco positivo queda deshabilitado. | Fase 1 `FUNC-001/LAB-001` (A/H) · rechazar 1–255 en ese backend, validar H4 e I/O 4 antes de integrar. |
| **Expert Predictor** (`moe_expert_predictor`) | `EXPERIMENTAL_LAB` | Control `RuntimeConfig` para Memory Saver compatible; requiere banco positivo y pesos predictor. El arnés LES registró selección efectiva. | Fase 1 A/H · verificar disponibilidad y fallback. Su efecto causal y la activación junto con prefetch en Fase 5 requieren I/J. |
| **Lookahead y ventana LES por capa** | `EXPERIMENTAL_LAB` | Profundidad lookahead en el pin y arnés de LES. `LLAMA_MOE_DECODE_WINDOW` dispone de ruta separada para caché persistente; el barrido principal la mantuvo apagada. | Fase 1 `LAB-001` (H) · conservar evidencia del barrido. Fase 5 `LAB-002/FUNC-005` (I/J) · ventana, pool I/O y prefetch con admisión y contraste causal. |
| **Precarga / estacionamiento de expertos** (`prewarm` / `park`) | `SOPORTADO_EN_MOTOR_NO_EXPUESTO` | `llama.h:1028,1035` (`llama_moe_park_expert_memory`, `llama_moe_prewarm_experts`) | Fase 1/5: evaluar `park` tras fin de turno en memoria limitada |
| **Hilos de CPU** (`n_threads`, `n_threads_batch`) | `SOPORTADO_EN_MOTOR_NO_EXPUESTO` *(fijo en `4`)* | `llama_jni.cpp:35,303-304`, `llama.h:1011` (`llama_set_n_threads`) | Fase 1: configurable (recomendado 4 en Snapdragon 888 1×X1+3×A78; validar en P50 Pro) |
| **Batch Size y Micro Batch Size** (`n_batch`, `n_ubatch`) | `PARCIAL_EN_MOTOR` *(en Android `n_batch=2048` fijo, `n_ubatch` parametrizable)* | `llama_jni.cpp:44,301-302,343` (`llama_batch_init` debe coincidir con `n_batch`) | Fase 1: parametrizar ambos validando `n_ubatch <= n_batch` |
| **Memory Mapping (`use_mmap`) y Direct I/O (`use_direct_io`)** | `SOPORTADO_EN_MOTOR_NO_EXPUESTO` | `llama.h:334-335` (`llama_model_params`) | Fase 1: exponer con advertencia (desactivar `mmap` en 6.8 GB / 8 GB RAM causa OOM inmediato) |
| **Memory Locking (`use_mlock`)** | `SOPORTADO_EN_MOTOR_NO_EXPUESTO` | `llama.h:336` | **Bloquear/desaconsejar fuertemente en 8 GB con modelos grandes** (causa muerte LMK/OOM) |
| **Flash Attention (`flash_attn_type`)** | `EXPERIMENTAL_LAB` | `llama.h:192,364`; precedentes físicos con flash habilitada en el contraste F16/Q8_0. | Fase 1: contabilizar grafo del backend en el presupuesto. Fase 5: validar efecto y variantes del grafo antes de ampliar su exposición. |
| **Cuantización de KV Cache (`type_k`, `type_v`)** | `EXPERIMENTAL_LAB` | `llama.h:379-380`; F16 y Q8_0 instrumentadas en P50 Pro, con diferencia de prefijo a 2048. | Mantener F16 predeterminada. Contrato multimotor en Fase 4 y calibración/elección explícita por modelo en Fase 5 (Regla 11). |
| **Abort nativo durante `llama_decode`** | `SOPORTADO_EN_MOTOR_NO_EXPUESTO` | `llama.h:385,1054` (`llama_set_abort_callback`, funciona en CPU) | **Prioridad alta Fase 2/3**: permite abortar prefill largo al cancelar desde UI o API |
| **Backend CPU ARM64 (`arm64-v8a` + OpenMP)** | `EXPUESTO_EN_ANDROID` · v82 verificado en laboratorio | `CpuFeatures.kt` y Gradle seleccionan por ISA; recibos registran `libggml-cpu-v82.so` en Snapdragon 888. Las pruebas físicas del corte excluyeron v86. | Fase 1 A/H · restauración de afinidad y calibración OpenMP (H5/H7). KleidiAI depende de compatibilidad efectiva y kernel. |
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

## 4. Líneas prioritarias de investigación

| Capacidad | Estado local | Referencia y validación pendiente |
| :--- | :--- | :--- |
| Qwen4-35B-A3B con PLE/Engram | `PENDIENTE_FASE_FUNCIONAL` | Soporte Qwen4 y carga externa PLE publicados por ggml-org. Verificar referencia ARM64 y residencia conjunta de pesos/PLE/expertos. Nota de `PLAN-002` (GLM/ZCode): el pin Omni no tiene `qwen4exp`, `--load-mode` ni `--lazy-mode`; el preset de precarga de AtomicChat exige Linux x86_64 y systemd, y el publicador declara que Android no se ha probado. Inventario por cabecera de siete archivos, cotas de memoria y diseño de prueba en el [contraste](QWEN4_UPDATE_CONTRAST.md). |
| Captura, replay, simulación, auto-tuning y Extreme Performance | `PENDIENTE_FASE_FUNCIONAL` | Protocolo definido. Aceptación por puertas H–K en la [especificación](UNIVERSAL_EDGE_RUNTIME_SPEC.md). |

### Estado de las extensiones de PLAN-003

| Capacidad | Alcance actual y puerta de activación |
| :--- | :--- |
| Presupuesto dinámico y perfiles | Hay ajustes fijos y persistencia de perfil en laboratorio probada en host. La [admisión dinámica](UNIVERSAL_EDGE_RUNTIME_SPEC.md#41-admisión-física-de-contexto-y-límite-de-generación) es diseño de Fase 1, con extensión multimotor/KV en Fases 4/5. Los valores recomendados requieren calidad, memoria, térmica/rendimiento y, cuando se afirme, energía medida. |
| Memoria por niveles y PLE | El banco LES de MiniCPM es evidencia experimental aislada (A/H). B exige el contrato general. Qwen4 requiere motor separado, inventario de núcleo/expertos/PLE y primer texto ARM64 en C. La prueba de intercambio de B se ejecuta tras aceptar ese motor. |
| Caché persistente y prefetch | Ventana y prewarm existen en el pin con requisitos por layout. El barrido compartido dejó la ventana apagada y no acreditó ganancia reproducible de lookahead. En Fase 5, I/J exigen trazas, pools efectivos y aislamiento del efecto. Qwen4 suma D/J y adaptación Bionic de su motor. |
| PLD y borradores neuronales | Consultar el [inventario del pin](#especulación-en-llama-common). El primer candidato para MiniCPM5 es n-gram sin pesos de borrador. Qwen4 entra después de MiniCPM y su MTP se ensaya tras C con MTP apagado. |

[Ubicación por fase, tarea, modelo y puerta](ROADMAP.md#técnicas-inspiradas-en-strata).

### Especulación en llama-common

**Confirmado por código** en `llama.cpp-omni@eefebf4e399a`. [common/speculative.h](../llama.cpp-omni/common/speculative.h#L23) declara la API `common_speculative_*` de creación, propuesta, actualización, aceptación y liberación. [common/CMakeLists.txt](../llama.cpp-omni/common/CMakeLists.txt#L103) incorpora la implementación a `llama-common` y el [CMake de Android](../MiniCPM-V-demo-Android/app/src/main/cpp/CMakeLists.txt#L105) enlaza esa biblioteca. La ruta de generación JNI del checkout aún no invoca esa API. La integración, Clase C, memoria y rendimiento siguen pendientes en `LAB-003`.

| Familia | Modos implementados en el pin | Alcance en Android |
| :--- | :--- | :--- |
| N-gram / prompt lookup | `NGRAM_SIMPLE`, `NGRAM_MAP_K`, `NGRAM_MAP_K4V`, `NGRAM_MOD`, `NGRAM_CACHE`. [Selección de implementaciones](../llama.cpp-omni/common/speculative.cpp#L2223). | `SOPORTADO_EN_MOTOR_NO_EXPUESTO`. Candidatos directos para MiniCPM5 en LAB-003, una vez habilitada la fase. Consumen **0 MB de pesos de borrador adicionales**. La RAM de tablas, cachés, KV y verificación se presupuesta y mide por separado. |
| Borradores neuronales | `DRAFT_SIMPLE`, `DRAFT_EAGLE3`, `DRAFT_DFLASH`, `DRAFT_DSPARK`, `DRAFT_MTP`. [Selección de implementaciones](../llama.cpp-omni/common/speculative.cpp#L2202). | `SOPORTADO_EN_MOTOR_NO_EXPUESTO`. Requieren artefacto o cabezal con hash y compatibilidad comprobada con el modelo objetivo, contexto/estado y backend efectivos y presupuesto total que quepa en el P50 Pro de 8 GB. El código del pin no acredita compatibilidad específica con MiniCPM5 o Qwen4. |

**[derivado]** `NGRAM_MOD` del pin reserva 4 194 304 entradas `int32_t`. Son **16 MiB** para la tabla, además del estado y los buffers de verificación. `NGRAM_CACHE` también mantiene estado de caché por secuencia. [Constructor y tamaño de NGRAM_MOD](../llama.cpp-omni/common/speculative.cpp#L1674) · [Tipo de entrada](../llama.cpp-omni/common/ngram-mod.h#L14) · [Estado de NGRAM_CACHE](../llama.cpp-omni/common/speculative.cpp#L1831).

**Adjunto oficial MiniCPM5 DSpark.** `openbmb/MiniCPM5-15B-A2.5B-DSpark-GGUF@fbb7871fae0a29ca526185497e6aafe15e024e99` (2026-12-01, `apache-2.0`). `MiniCPM5-15B-A2.5B-DSpark.gguf`, **862 445 472 bytes (822,49 MiB)** y SHA-256 LFS `13841d58795d722acfe260b30f8ef2bcd7dfa83709309287d399bb7ecd46df9e`, verificados por metadatos. Base BF16 `openbmb/MiniCPM5-15B-A2.5B-DSpark@085c6980b4773cfb99335368ea07603f66559505`. [Registro primario](REFERENCES.md#artefacto-oficial-minicpm5-dspark).

| Uso en el plan | Estado |
| :--- | :--- |
| `NGRAM_CACHE` para MiniCPM5 | `SOPORTADO_EN_MOTOR_NO_EXPUESTO`. Nivel 1 de prompt lookup sin pesos de borrador. Cuando se habilite en `LAB-003`, presupuestar caché y verificador. |
| `DRAFT_DSPARK` con el GGUF oficial | `SOPORTADO_EN_MOTOR_NO_EXPUESTO`. El pin implementa DFlash con cabezales Markov y confianza. El adjunto existe por metadatos. Verificar en Fase 4 (B) su contrato de vocabulario, rasgos del objetivo y memoria, y en `LAB-003` (K) su funcionamiento con la referencia Q3_gud-LCO. [Cargador DFlash/DSpark](../llama.cpp-omni/src/models/dflash.cpp#L42). |

Antes de exponer el control en `FUNC-005`, aplicar [Clase C y calibración de LAB-003](ROADMAP.md#decodificación-especulativa-de-minicpm5-en-lab-003). La prueba registra la unión de expertos MoE, `n_max` efectivo, aceptación, memoria y coste por token comprometido.
