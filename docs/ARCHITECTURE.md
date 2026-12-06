# Arquitectura — MiniCPM Local Runtime

> Auditoría basada directamente en el código fuente integrado en este repositorio:
> - Upstream base: `OpenBMB/MiniCPM-V-Apps@a7e37b7f4d0e` (commit local de integración `95d8ca8`, tag `upstream-baseline-a7e37b7`, rama de desarrollo `dev/minicpm-local-runtime`)
> - Submódulo protegido: `tc-mb/llama.cpp-omni@eefebf4e399a3cc99119cb097d6f4c9e8f329365` (`minicpm5moe : add trained expert predictor for lookahead prefetch (#163)`)

---

## 1. Mapa técnico real del sistema encontrado (Fase 0 — sin modificar)

### 1.1 Estructura del repositorio unificado

```text
MiniCPM Local Runtime/
├── AGENTS.md                         # Contrato SSOT universal (upstream archivado en docs/upstream/)
├── .agents/ .zcode/ .codex/          # Infraestructura agéntica SSOT + adaptadores SHA-256
├── docs/ coordination/ scripts/      # Memoria persistente, coordinación y scripts de validación
├── MiniCPM-V-demo-Android/           # Aplicación Android base (Kotlin + Gradle 9.3.1 + AGP 9.1.1 + CMake 4.1.2 + NDK 27)
│   └── app/src/main/
│       ├── AndroidManifest.xml       # 4 Activities, FileProvider, ModelDownloadService (FGS dataSync), permisos
│       ├── cpp/                      # libminicpm_v_demo.so: CMakeLists.txt, llama_jni.cpp, omni_jni.cpp, qnn_vit*.cpp
│       └── java/com/example/minicpm_v_demo/  # 26 archivos Kotlin (UI, LlamaEngine, TtsEngine, OcrEngine, QnnVit, ModelDownloadService)
├── llama.cpp-omni/                   # Submódulo Git (tc-mb/llama.cpp-omni @ eefebf4e399a)
│   ├── include/llama.h               # API C del motor + extensiones LES/MoE
│   ├── src/llama-moe-slot.{h,cpp}    # Planificador LES, slot bank, ventana decode por capa, prefetch lookahead, park/prewarm
│   ├── src/llama-moe-experts.{h,cpp} # Lector de layout `les.moe.layout` en archivos GGUF/LCO
│   ├── src/models/minicpm5-moe.cpp   # Arquitectura MiniCPM5-15B-A2.5B MoE + predictor de expertos entrenado
│   ├── common/                       # common_sampler (incluye reasoning_budget_tokens y common_grammar), chat templates
│   ├── tools/mtmd/ & tools/omni/     # Visión multimodal (`mtmd`) y TTS (`voxcpm2_runtime`)
│   └── tools/server/                 # `llama-server` / `server-context` / `cpp-httplib` (NO compilado hoy en Android)
├── MiniCPM-V-demo/                   # App iOS (referencia valiosa de Memory Saver / Fastest / Predictor en MiniCPMModelConst.swift)
└── MiniCPM-V-demo-HarmonyOS/         # App HarmonyOS (no modificar)
```

### 1.2 Capas reales de la aplicación Android (`MiniCPM-V-demo-Android`)

| Capa | Archivos clave reales | Responsabilidad actual | Limitaciones / Hallazgos críticos |
| :--- | :--- | :--- | :--- |
| **Aplicación** | `MiniCPMApplication.kt` (10 líneas) | Solo llama a `LocaleManager.applyOnAppStart(this)`. | No hospeda servicio ni repositorio de runtime. |
| **Interfaz (4 Activities)** | `MainActivity.kt` (788 L), `ModelManagerActivity.kt` (440 L), `OcrActivity.kt` (498 L), `TtsActivity.kt` (698 L), `ChatAdapter.kt`, `ModelAdapter.kt` | Chat texto/imagen/vídeo, gestor de descargas del catálogo fijo, OCR por página/PDF y síntesis de voz VoxCPM2. | `MainActivity` posee directamente `messages`, `fullResponse`, `generationJob` y controla el ciclo de vida del motor (`onStop` cancela; `onDestroy` destruye). Sin `ViewModel`, sin pantalla de configuración avanzada, sin API local. |
| **Motor Kotlin (Singleton)** | `LlamaEngine.kt` (1,420 L), `CpuFeatures.kt`, `TtsEngine.kt`, `OcrEngine.kt`, `QnnVit.kt`, `LayoutDetector.kt` | Singleton `LlamaEngine` con `StateFlow<LlamaState>`, dispatcher serial `Dispatchers.IO.limitedParallelism(1)`, descarga multi-fuente (HF vs ModelScope race + HTTP `Range` resume + MD5), migración de archivos legacy y despacho dinámico `libggml-cpu-v86.so` vs baseline. | Mezcla gestión de descargas HTTP, rutas de archivos, preferencias `SharedPreferences` y puente JNI en una clase monolítica de 1,420 líneas. Almacena modelos en `context.filesDir/models/<id>/` (almacenamiento interno privado), no en `getExternalFilesDir`. `TtsEngine` carga su propio runtime `VoxCPM2Runtime` independiente de `LlamaEngine`. |
| **Servicio en segundo plano existente** | `ModelDownloadService.kt` (297 L) + `ModelDownloadController` | **Foreground Service (`dataSync`) + `PARTIAL_WAKE_LOCK` (timeout 30 min)** exclusivamente para descargar modelos. | Patrón excelente ya presente en el proyecto, pero **NO cubre inferencia ni servidor API**. |
| **Puente JNI C++** | `llama_jni.cpp` (1,044 L), `omni_jni.cpp` (211 L), `qnn_vit_jni.cpp`, `qnn_vit.cpp` / `qnn_vit_stub.cpp`, `logging.h` | Enlaza `llama`, `llama-common`, `mtmd`, `voxcpm2_runtime`. Mantiene estado global estático (`g_model`, `g_context`, `g_batch`, `g_sampler`, `g_chat_templates`, `g_ctx_vision`, `chat_msgs`, `current_position`). | `N_THREADS=4`, `BATCH_SIZE=2048`, `DEFAULT_CONTEXT_SIZE=4096` (`V46_CONTEXT_SIZE=8192`), `n_gpu_layers=0`, `penalty_repeat=1.0` están fijos o parcialmente parametrizados (`setInferenceProfileNative` solo acepta `nCtx`, `temp`, `topK`, `topP`, `nUbatch`). `unload()` no pone a `nullptr` `g_model`/`g_context`/`g_sampler` tras liberarlos (riesgo de double-free). Sin `abort_callback` nativo para interrumpir `llama_decode` durante prefill largo. |
| **Build nativo** | `app/build.gradle.kts`, `app/src/main/cpp/CMakeLists.txt`, `gradle/libs.versions.toml` | `compileSdk 36 (minor 1)`, `minSdk 24`, `targetSdk 36`, `abiFilters = arm64-v8a`, NDK `27.0.12077973`, CMake `4.1.2`, AGP `9.1.1`, Gradle wrapper `9.3.1`, `GGML_CPU_KLEIDIAI=ON`, `GGML_OPENMP=ON`, `GGML_LLAMAFILE=ON`, `ANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON`. | GPU/Vulkan desactivado explícitamente en `CMakeLists.txt:49-51`; QNN compila `qnn_vit_stub.cpp` sin cabeceras propietarias QAIRT 2.51.200. Tarea `buildGgmlCpu_v86` añade `libggml-cpu-v86.so` (`i8mm+bf16`, no usada en Snapdragon 888 ARMv8.2-a). |

---

## 2. Hallazgos técnicos profundos de la Fase 0

### 2.1 Implementación real de LES, Memory Saver, Fastest Mode y Expert Predictor

Verificado en `llama.cpp-omni/include/llama.h`, `src/llama-moe-slot.{h,cpp}`, `src/llama-moe-experts.{h,cpp}`, `src/models/minicpm5-moe.cpp`, `MiniCPM-V-demo-Android/.../ModelInfo.kt` y la implementación de referencia iOS (`MiniCPMModelConst.swift:1380-1628`):

1. **Formato LCO y metadatos `les.moe.layout`**:
   - Los expertos MoE enrutados se empaquetan de forma contigua por experto (`gate|up|down`, expert-major) en el propio `.gguf` (`blk.N.moe_exps_packed.weight`), descritos por el metadato `les.moe.layout`.
   - `llama_moe_experts_geometry_from_file(path, &out)` (`llama.h:636`) lee `n_layer`, `n_expert`, `n_expert_used` y `bytes_per_slot` **sin cargar los pesos en RAM**.
   - **Invariante crítica**: tanto en modo `mmap` como en modo `slot`, **`model_params.use_extra_bufts` debe ser `false`** (`noExtraBufts = true`), porque el weight repacking de CPU reordena bytes y corrompe las vistas strided de expertos (`llama_jni.cpp:153-157`).
2. **Dos modos reales sobre el mismo archivo `MiniCPM5-15B-A2.5B-Q3_gud-LCO.gguf`**:
   - **Fastest Mode (`moe_slot_bank = 0`, `use_extra_bufts = false`)**: mapea el archivo completo en memoria virtual (`mmap` / OS page cache). **Esto es lo único que Android tiene codificado hoy en `ModelInfo.kt:200`**. En teléfonos de 8 GB RAM puede disparar presión crítica de memoria / LMK bajo carga concurrente.
   - **Memory Saver (`moe_slot_bank > 0`, p. ej. `256`, `use_extra_bufts = false`)**: lee expertos bajo demanda desde flash hacia un banco de slots compartido para prefill y ventanas por capa para decode (`LLAMA_MOE_DECODE_WINDOW`, p. ej. `64` slots/capa), acotando el uso de RAM (~4 GB en referencia iOS). **Existe en `llama.cpp-omni` y en la app iOS, pero NO está expuesto todavía en Android.**
3. **Expert Predictor y Lookahead Prefetch**:
   - `model_params.moe_expert_predictor = true` (`llama.h:330`, requiere `moe_slot_bank > 0`): usa el predictor entrenado incluido dentro del archivo `MiniCPM5-15B-A2.5B-Q3_gud-LCO.gguf` para decidir qué expertos precargar antes de llegar a la capa siguiente (solo afecta prefetch, nunca altera logits ni salida).
   - `llama_set_moe_lookahead_prefetch_depth(ctx, depth)` (`llama.h:1022`, rango `0..16`, `16` por defecto en iOS): controla la profundidad de prefetch anticipado por capa.
   - `llama_moe_park_expert_memory(ctx)` y `llama_moe_prewarm_experts(ctx)` (`llama.h:1028-1035`): estacionan/precalientan memoria de expertos en transiciones ociosas.
   - **Diagnósticos internos LES**: `llama_moe_slot_runtime::counters_snapshot()` (`llama-moe-slot.h:64-73`) mide `process`, `readids`, `install`, `writeids`, `miss`, `bytes` y `unique` por paso, aunque **no está expuesto aún como símbolo público en `include/llama.h`** (hoy requiere bridge mínimo o logs `LLAMA_MOE_LOG_EVERY_STEP` si se desean estadísticas LES en telemetría de Fase 5).

### 2.2 Configuración actual de contexto, generación y condiciones de parada

- **Contexto (`n_ctx`)**: `4096` por defecto (`DEFAULT_CONTEXT_SIZE`), `8192` solo para `MiniCPM-V-4.6` (`V46_CONTEXT_SIZE`), `12288` para `OcrActivity`. Cuando `current_position >= g_n_ctx - 4`, `llama_jni.cpp:408-415` ejecuta `shift_context()` descartando la mitad del historial tras `system_prompt_position` (solo si el tipo de memoria KV permite shift).
- **Lotes e hilos**: `N_THREADS = 4` (hardcoded para `n_threads`, `n_threads_batch` y `mtmd`), `BATCH_SIZE = 2048` (hardcoded), `g_n_ubatch = 2048` (solo sobreescrito a `512` por OCR).
- **Generación y sampling**: `DEFAULT_PREDICT_LENGTH = 1024`, `temperature = 0.7`, `top_k = 0`, `top_p = 1.0`, `penalty_repeat = 1.0`. No se configuran desde UI `min_p`, `penalty_freq`, `penalty_present`, `seed`, `reasoning_budget_tokens` ni secuencias de parada personalizadas.
- **Modo Thinking y plantillas**: `apply_minicpm5_thinking_suffix()` (`llama_jni.cpp:97-111`) añade `<|im_start|>assistant\n<think>\n` o `<|im_start|>assistant\n<think>\n\n</think>\n\n` según `g_enable_thinking`. Al terminar un turno con EOG (`llama_jni.cpp:981-988`), recorta lo anterior a `</think>` antes de añadir el turno al historial `chat_msgs`.
- **Condiciones de parada actuales**: únicamente (1) `current_position >= stop_generation_position` (`current_position + n_predict`), (2) `llama_vocab_is_eog(vocab, token)`, (3) error de `llama_decode` o (4) `_cancelGeneration` en el bucle Kotlin. **No existen stop strings configurables ni presupuesto separado de tokens de razonamiento expuesto desde Kotlin**, pese a que `common_params_sampling::reasoning_budget_tokens` ya existe en `llama-common`.

### 2.3 Diagnóstico exacto: por qué se interrumpe la generación al pasar a segundo plano

Verificado directamente en el código fuente (`MainActivity.kt` + `LlamaEngine.kt` + `AndroidManifest.xml`):

1. **Cancelación explícita en `MainActivity.onStop()` (`MainActivity.kt:773-776`)**:
   ```kotlin
   override fun onStop() {
       generationJob?.cancel()
       super.onStop()
   }
   ```
   Cuando la Activity pasa por `onStop()`, se solicita cancelar la corrutina de generación. El tiempo efectivo de retorno depende de la etapa nativa en curso.
2. **Acoplamiento de la corrutina y estado de chat a la `Activity` (`MainActivity.kt:53, 60, 663`)**: `generationJob` corre en `lifecycleScope`, y tanto `fullResponse` como `messages` viven como campos locales de `MainActivity` sin `ViewModel` ni repositorio persistente de sesión; al recrearse o cerrarse la `Activity` se pierde el flujo y el texto parcial.
3. **Cancelación incompleta hacia nativo**: `onStop()` cancela `generationJob` (provocando `CancellationException` en el `Flow` de `LlamaEngine.kt:1346-1349`), sin llamar a `nativeCancelGeneration()` ni a `llama_set_abort_callback()`; si el motor estaba en prefill largo dentro de `processUserPrompt()`, el hilo nativo sigue bloqueado sin abortarse limpiamente.
4. **Ausencia de `ForegroundService` de inferencia**: el proyecto ya tiene `ModelDownloadService` (`foregroundServiceType="dataSync"` + `PARTIAL_WAKE_LOCK`) solo para descargas, pero no existe ningún servicio foreground que proteja el proceso durante inferencia activa o servidor API frente a Doze, Cached App Freezer (Android 12) y PowerGenie/LMK de EMUI.
5. **Destrucción del motor al cerrar la Activity (`MainActivity.kt:778-783`)**: cuando `isFinishing` es verdadero, `MainActivity.onDestroy()` ejecuta `engine.destroy()`, liberando el modelo de ~6.8 GB aunque el usuario o un cliente API necesitara mantener el runtime activo.

### 2.4 Auditoría de capacidades de servidor HTTP en `llama.cpp-omni`

- **Hallazgo real**: `llama.cpp-omni/tools/server/` **sí incluye** el servidor completo heredado de `llama.cpp` (`server.cpp`, `server-context.{h,cpp}`, `server-http.{h,cpp}`, `server-chat.{h,cpp}`, `server-task.{h,cpp}`, `server-queue.{h,cpp}`, `server-tools.{h,cpp}`, `server-omni.cpp`, `server-voxcpm2.cpp`, `vendor/cpp-httplib` y `vendor/nlohmann/json`), con rutas OpenAI (`/v1/models`, `/v1/chat/completions`, `/v1/completions`, `/v1/responses`, `/v1/embeddings`, `/health`, tool calling y JSON Schema).
- **Por qué NO debe lanzarse como binario `llama-server` independiente en Android**:
  1. `LLAMA_BUILD_SERVER` está desactivado en Android y `server.cpp` es un ejecutable CLI autónomo (`main()`) que carga su propia instancia `llama_model` y `server_context`.
  2. Un segundo proceso con su propio modelo y contexto violaría el contrato de instancia compartida. Las páginas mapeadas pueden compartirse parcialmente y los contextos, estados y buffers compiten por memoria. La presión resultante necesita medición. [Contrato](UNIVERSAL_EDGE_RUNTIME_SPEC.md#2-contrato-de-runtime).
  3. Además, `server-http` no se integra directamente con permisos Android, `AndroidKeystore`, lifecycle de `ForegroundService`, UI de control en vivo ni enrutamiento multimodal `TtsEngine`/`OcrEngine`.
- **Estrategia arquitectónica recomendada (híbrida y limpia)**:
  - **Capa HTTP en Kotlin/JVM dentro del proceso `RuntimeService`** (servidor embebido ligero, p. ej. Ktor CIO o NanoHTTPD/socket HTTP streaming evaluado por huella de RAM y control real de flush SSE/cancelación; decidir en ADR de Fase 3), enlazado a `127.0.0.1` por defecto con autenticación Bearer en almacenamiento seguro.
  - **Capa de inferencia compartida única**: tanto la UI Android como el servidor HTTP envían tareas al **mismo `GenerationScheduler` / `InferenceEngineAdapter`**, que posee la única instancia de `llama_model`/`llama_context` en `llama_jni.cpp`.
  - **Reutilización selectiva de `llama-common` (ya enlazado en `libminicpm_v_demo.so`)**: aprovechar directamente desde JNI las capacidades ya compiladas en `llama-common` (`common_chat_templates_*`, `common_chat_format_*`, `common_grammar` para JSON Schema y Tool Calling, `common_params_sampling::reasoning_budget_tokens`, `llama_perf_context()`), sin duplicar parsers complejos en Kotlin ni duplicar el modelo en RAM.

---

## 3. Arquitectura objetivo para MiniCPM Local Runtime (Fases 1–7)

El diagrama describe la ruta de producto inicial sobre Omni, con nombres provisionales. El [plan multimotor](ROADMAP.md#fase-4--gestión-de-modelos-y-contrato-multimotor-func-004) añade un contrato mínimo y exige demostrar aislamiento de versiones/ABI y liberación de memoria antes de integrar otro motor.

```mermaid
flowchart TD
    UI["Activities UI (Main, Settings, ApiCenter, Models, OCR, TTS)"] --> RT["BackgroundInferenceService (Foreground + Bound + WakeLock acotado)"]
    API["LocalApiServer (HTTP/SSE 127.0.0.1 + AuthManager + Rate/Queue)"] --> SCHED
    EXT["Clientes Externos (TokForge, QICN-System, OpenAI SDK, curl, Python/JS)"] --> API
    RT --> SCHED["GenerationScheduler (cola FIFO acotada, concurrencia=1, cancelación nativa)"]
    SCHED --> SESS["SessionManager (sesiones UI y API aisladas + KV reset/prefix)"]
    SCHED --> ADAPTER["InferenceEngineAdapter (única instancia compartida sobre LlamaEngine/JNI)"]
    ADAPTER --> JNI["Puente JNI extendido (llama_jni.cpp + omni_jni.cpp)"]
    JNI --> OMNI["Submódulo Protegido: tc-mb/llama.cpp-omni (LES, Memory Saver, Predictor, LCO, common_grammar)"]
    RT --> MOD["ModelLifecycleManager + ModelRegistry (catálogo + importación GGUF/LCO sin copia + SAF/FD)"]
    RT --> CFG["InferenceConfig + SettingsPersistence + PerformanceProfiles"]
    RT --> TEL["PerformanceMonitor + MemoryManager + AdaptiveOptimizer (telemetría medida vs estimada)"]
    SCHED --> ROUTER["MultimodalTaskRouter + CapabilityRegistry (Fase 6: ejecución secuencial 1 modelo en RAM)"]
```

### Reglas de aislamiento frente a upstream
- Mantener cambios en archivos upstream (`MainActivity.kt`, `LlamaEngine.kt`, `llama_jni.cpp`, `ModelInfo.kt`) lo más delgados e incrementales posible, delegando la nueva lógica a subpaquetes dedicados (`runtime/config`, `runtime/service`, `runtime/api`, `runtime/models`, `runtime/telemetry`, `runtime/router`).
- Nunca modificar archivos dentro de `MiniCPM-V-demo/` (iOS), `MiniCPM-V-demo-HarmonyOS/` ni el submódulo `llama.cpp-omni/` salvo ADR aprobada y verificada.
