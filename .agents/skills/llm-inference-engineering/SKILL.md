---
name: llm-inference-engineering
description: >-
  Especialización en el motor tc-mb/llama.cpp-omni, formatos GGUF y LCO, modelos MoE,
  Lookahead Expert Scheduling (LES), Expert Predictor, cuantización, KV Cache,
  contextos extensos, tokenización, sampling, modo thinking, chat templates, stop
  conditions, streaming y gestión de sesiones. Usar al auditar, exponer o modificar
  la capa de inferencia LLM sin degradar LES/MoE.
compatibility: >-
  Portable entre Codex, Antigravity y GLM/ZCode. Requiere inspección directa del
  submódulo llama.cpp-omni pineado en el repositorio antes de cualquier diseño.
metadata:
  project: minicpm-local-runtime
  version: "1.0.0"
  canonical_source: .agents/skills/llm-inference-engineering/SKILL.md
---

# LLM Inference Engineering (`llama.cpp-omni` / LES / MoE)

## Propósito técnico

Diseñar, configurar, auditar y extender el subsistema de inferencia local sobre **`tc-mb/llama.cpp-omni`** preservando estrictamente sus mecanismos diferenciales (**LES**, **Expert Predictor**, carga dinámica **MoE**, formato **LCO** y arquitectura omni multimodal) para ejecutar `MiniCPM5-15B-A2.5B Q3_gud-LCO` (~6.8 GB) y modelos futuros dentro de 8 GB de RAM.

## Alcance y especialización

- Motor **`tc-mb/llama.cpp-omni`** (no equivalente a `ggml-org/llama.cpp` estándar): diferenciar explícitamente APIs heredadas de `llama.cpp` frente a extensiones omni/LES/LCO.
- Formatos **GGUF** y **LCO** (Layout/Cache Optimized para expertos MoE) y validación de metadatos de tensores sin alterar pesos.
- **MoE** (Mixture of Experts), **Lookahead Expert Scheduling (LES)**, **Expert Predictor** (prefetch predictivo de expertos por capa/ventana de decodificación), protección contra expulsión prematura de expertos predichos y modo `experts mapped in place` sin slot bank cuando aplique.
- Cuantización (`Q3_gud-LCO`, `Q4_K_M`, `Q8_0`, etc.) y restricción de no degradar precisión automáticamente.
- **KV Cache**: tipos de cuantización de K/V, tamaño de ventana de contexto (`n_ctx`), `n_batch`/`n_ubatch`, reutilización de prefijo, desplazamiento/truncado explícito y presupuesto estricto de RAM.
- Tokenización, tokens especiales, **chat templates** (Jinja/formato nativo del modelo), modo **Thinking / No-Think**, separación de bloques de razonamiento y **stop conditions** (EOG, secuencias personalizadas, límites de tokens).
- **Streaming** de tokens UTF-8 seguro (manejo de secuencias multibyte partidas entre tokens), cancelación cooperativa por token y gestión de sesiones/estados de contexto.

## Procedimiento de trabajo

1. **Auditar la revisión exacta del submódulo `llama.cpp-omni`**:
   - Ejecutar `git submodule status` y revisar el commit exacto pineado (en `OpenBMB/MiniCPM-V-Apps@a7e37b7f4d0e` está pineado a `eefebf4e399a3cc99119cb097d6f4c9e8f329365`; `master` en `tc-mb/llama.cpp-omni` incluye además fixes LES posteriores como `49dc920b01` y `d364fca45a`).
   - Verificar en los encabezados (`include/llama.h`, `src/`, `common/`, `app/src/main/cpp/llama_jni.cpp` y `omni_jni.cpp`) qué símbolos, parámetros LES/MoE y samplers existen **realmente** en esa revisión.
2. **Mapear cada parámetro de configuración de extremo a extremo**:
   - Para cualquier parámetro nuevo (temperatura, `top_p`, `top_k`, `min_p`, `repeat_penalty`, `seed`, `n_ctx`, `n_batch`, `n_threads`, `n_threads_batch`, opciones LES/KV, modo thinking, stop sequences): documentar su ruta completa `Config/API -> Kotlin -> JNI -> llama.cpp-omni struct/call -> efecto observable`.
   - Si un parámetro no existe en la revisión exacta de `llama.cpp-omni`, marcarlo como **no soportado** en `docs/CAPABILITY_MATRIX.md` y no exponerlo como control falso.
3. **Proteger la ruta crítica LES / Expert Predictor / LCO**:
   - Antes de cambiar opciones de `mmap`, `mlock`, hilos, `n_batch`, `n_ctx` o descarga de capas, comprobar cómo interactúan con el predictor de expertos y el planificador LES.
   - Evitar activar `mlock` sobre modelos de ~6.8 GB en un dispositivo de 8 GB RAM (provocará muerte inmediata por LMK/OOM).
4. **Gestionar sesiones, plantillas y streaming con precisión**:
   - Verificar que el acumulador UTF-8 retiene bytes incompletos hasta completar el codepoint antes de emitir a UI o SSE.
   - Garantizar que las stop sequences detienen la generación antes de filtrar el delimitador al cliente, y que los bloques `<think>...</think>` (si el modelo los usa) se parsean de forma determinista y configurable.
   - Implementar cancelación cooperativa verificada en el loop de decodificación C++ y liberar estado de turno sin corromper la sesión ni fugar memoria nativa.
5. **Alternativa si el submódulo aún no está clonado**:
   - Consultar los archivos exactos del commit pineado vía historial/metadatos verificados y dejar marcados como `pendiente de verificación en código local` los símbolos no inspeccionados directamente.

## Restricciones

- **Regla 1 y 2**: nunca sustituir `llama.cpp-omni` por `ggml-org/llama.cpp` convencional ni deshabilitar LES/Expert Predictor/LCO.
- **Regla 3**: jamás modificar los archivos GGUF/LCO de pesos originales.
- **Regla 5**: prohibido añadir controles de inferencia decorativos o desconectados del motor nativo.
- **Regla 11**: prohibido reducir silenciosamente cuantización, `n_ctx` o precisión del KV cache para inflar `tok/s`; cualquier cambio de compromiso memoria/calidad debe ser explícito y medido.
- No asumir compatibilidad 1:1 de flags CLI, structs o APIs entre `ggml-org/llama.cpp` y `tc-mb/llama.cpp-omni`.

## Estrategias de diagnóstico

- **Degradación brusca de `tok/s` en MoE**:
  - Verificar si LES / Expert Predictor sigue activo en los logs nativos (`llama_jni` / `ggml`), si cambió `mmap`/direct I/O, si el número de hilos satura núcleos little (Cortex-A55) o si el KV cache desalojó páginas de expertos de la caché de página del kernel.
- **Respuestas incoherentes o bucles infinitos**:
  - Comprobar chat template aplicado (tokens BOS/EOS/turn delimiters exactos del modelo), cadena de samplers (`seed`, `temperature`, `top_p`, `repeat_penalty`), y estado de limpieza del KV cache entre sesiones.
- **Caracteres rotos o stop sequences fugadas en streaming**:
  - Validar buffering UTF-8 incremental y ventana de retención (`holdback buffer`) de longitud igual a la stop sequence más larga.
- **Fallos al cargar modelo LCO/GGUF**:
  - Revisar versión de cabecera GGUF, arquitectura declarada en metadatos, permisos de lectura/descriptor de archivo (FD) y memoria libre real antes de `llama_model_load`.

## Criterios de aceptación

- Matriz actualizada en `docs/CAPABILITY_MATRIX.md` distinguiendo capacidades verificadas en la revisión exacta de `llama.cpp-omni` frente a pendientes o no soportadas.
- Cada parámetro expuesto tiene prueba reproducible que demuestra cambio real en la llamada nativa y efecto observable.
- Regresión cero en carga y generación con `MiniCPM5-15B-A2.5B Q3_gud-LCO` sobre hardware físico cuando se valide la fase funcional (TTFT, `tok/s`, pico de RAM y coherencia de salida frente a `docs/PERFORMANCE_BASELINE.md`).

## Referencias oficiales y del proyecto

- [tc-mb/llama.cpp-omni](https://github.com/tc-mb/llama.cpp-omni)
- [OpenBMB/MiniCPM-V-Apps](https://github.com/OpenBMB/MiniCPM-V-Apps)
- [ggml-org/llama.cpp](https://github.com/ggml-org/llama.cpp) (solo referencia conceptual/API base; no intercambiable automáticamente)
- `docs/CAPABILITY_MATRIX.md`, `docs/PERFORMANCE_BASELINE.md`, `docs/DECISIONS.md`
