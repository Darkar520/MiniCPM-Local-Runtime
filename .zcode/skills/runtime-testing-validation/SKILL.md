---
name: runtime-testing-validation
description: >-
  Especialización en pruebas unitarias, integración, instrumentadas Android,
  validación de API local (SSE/concurrencia/cancelación), estabilidad, benchmarks
  reproducibles (tok/s, TTFT, prefill, RAM máxima y sostenida, temperatura, tiempo
  de carga, sesiones largas, calidad de respuesta y comportamiento en segundo plano)
  y detección de regresiones. Usar al diseñar, ejecutar o auditar cualquier verificación.
compatibility: >-
  Portable entre Codex, Antigravity y GLM/ZCode. Las tres plataformas deben aplicar
  el mismo protocolo experimental en benchmarks/protocols/benchmark_protocol.v1.md.
metadata:
  project: minicpm-local-runtime
  version: "1.0.0"
  canonical_source: .agents/skills/runtime-testing-validation/SKILL.md
---

# Runtime Testing & Validation

## Propósito técnico

Establecer un protocolo común, reproducible e independiente del agente para pruebas funcionales, pruebas de integración/API, pruebas instrumentadas Android y benchmarks cuantitativos de rendimiento, memoria, térmica y calidad de respuesta que impidan regresiones silenciosas.

## Alcance y especialización

- **Pruebas unitarias (JVM / nativas)**: parsers de configuración, chat templates, lógica de colas/SSE, lector de cabecera GGUF/LCO, máquina de estados de `RuntimeService` y validación de contratos sin hardware físico.
- **Pruebas de integración**: contratos HTTP/OpenAI API, streaming SSE, autenticación `401`, límites de cola `429`/`503`, cancelación en vuelo y flujos de importación/verificación SHA-256.
- **Pruebas instrumentadas Android (`androidTest`)**: ciclo de vida de `Service`, permisos, carga de librerías JNI `arm64-v8a`, almacenamiento Scoped Storage y recuperación tras recreación de `Activity`.
- **Pruebas de estabilidad y segundo plano**: sesiones prolongadas multi-turno, pantalla apagada bajo EMUI, alternancia foreground/background y ciclos repetidos de `load -> infer -> cancel -> unload`.
- **Protocolo común de benchmarks** (las 10 métricas obligatorias):
  1. Velocidad de generación (**tokens/s** en decode).
  2. Tiempo hasta el primer token (**TTFT**, ms).
  3. Velocidad de procesamiento del prompt (**prefill tokens/s**).
  4. **RAM máxima** (`VmHWM` / pico Total PSS en MB).
  5. **RAM sostenida** (mediana `VmRSS` / PSS durante generación estable).
  6. **Temperatura** inicial, pico y final (batería / zonas térmicas disponibles en °C).
  7. **Tiempo de carga del modelo** (cold load vs warm page-cache load, ms).
  8. **Estabilidad de sesiones largas** (tasa de finalización sin OOM/LMK/crash en N turnos o M minutos).
  9. **Calidad de respuesta y evaluación de razonamiento** (batería determinista de prompts de verificación con `seed` fijo y `temperature=0` o baja, comparando contra baseline).
  10. **Comportamiento en segundo plano** (continuidad de generación y estado `ApplicationExitInfo` tras pantalla apagada).

## Procedimiento de trabajo

1. **Seleccionar el nivel de validación correcto para el cambio**:
   - Cambio documental/infraestructura agéntica: `python scripts/sync/sync_agent_infra.py --check`.
   - Cambio Kotlin puro / API HTTP sin JNI: unit tests + integration tests + validación de contratos.
   - Cambio JNI / CMake / `llama.cpp-omni` / rendimiento / background EMUI: exige compilación `arm64-v8a` + ejecución real en Huawei P50 Pro vía ADB.
2. **Aplicar el protocolo experimental común**:
   - Seguir `benchmarks/protocols/benchmark_protocol.v1.md` y registrar resultados con el esquema estándar en `benchmarks/results/`.
   - Registrar siempre: commit SHA, plataforma ejecutora (Codex/Antigravity/GLM), modelo exacto y SHA-256/tamaño, configuración completa (`n_ctx`, `n_threads`, `n_batch`, backend, flags LES), estado térmico inicial y memoria libre previa.
3. **Incluir controles negativos en toda verificación**:
   - No validar solo el "happy path": incluir pruebas de clave inválida, archivo GGUF truncado, cancelación abrupta de socket SSE, petición con imagen a modelo solo-texto y carga sin espacio suficiente.
4. **Comparar contra línea base y detectar regresiones**:
   - Contrastar contra `docs/PERFORMANCE_BASELINE.md`. Señalar como regresión cualquier caída relevante en `tok/s`, aumento significativo en RAM máxima o degradación cualitativa en la batería de razonamiento.
5. **Alternativa cuando falta hardware físico o SDK/NDK**:
   - Ejecutar todas las validaciones locales viables, documentar explícitamente qué niveles pasaron y cuáles quedan en estado `PENDIENTE_HARDWARE_FISICO` o `BLOQUEADO_DEPENDENCIA`.

## Restricciones

- **Regla 8**: prohibido fabricar, extrapolar sin etiqueta o redondear a favor resultados experimentales.
- **Regla 9**: una compilación exitosa nunca equivale a validación funcional.
- **Regla 10**: un resultado en emulador o PC nunca sustituye validación en hardware físico Huawei P50 Pro.
- **Regla 11**: prohibido alterar silenciosamente precisión, cuantización o prompt para mejorar números de benchmark.

## Estrategias de diagnóstico

- **Variabilidad alta entre corridas de benchmark**:
  - Comprobar si el dispositivo estaba caliente (esperar enfriamiento a la temperatura base del protocolo), si hubo apps en segundo plano o si la primera corrida fue cold-load (sin page cache UFS) y la segunda warm-load.
- **Pruebas de API pasan localmente pero fallan desde cliente externo**:
  - Verificar diferencias entre `adb forward` (`127.0.0.1`) y red real, timeouts de socket, encoding UTF-8 y framing `\n\n` de SSE.
- **Regresión de calidad tras ajuste de inferencia**:
  - Ejecutar la batería determinista con `seed` fijo y `temperature=0` sobre el commit anterior y el nuevo para aislar cambios en chat template, tokenizer, KV cache o LES.

## Criterios de aceptación

- Evidencia verificable (comando exacto, exit code, métricas crudas y commit) registrada en `coordination/HANDOFF.md` y, cuando corresponda, en `benchmarks/results/` y `docs/PERFORMANCE_BASELINE.md`.
- Separación explícita entre validado en JVM/local, validado en dispositivo físico y pendiente.

## Referencias oficiales y del proyecto

- [Android Testing Fundamentals](https://developer.android.com/training/testing/fundamentals)
- `docs/TESTING.md`, `docs/PERFORMANCE_BASELINE.md`, `benchmarks/protocols/benchmark_protocol.v1.md`
- `scripts/validation/`, `scripts/diagnostics/check_adb_device.py`
