# Protocolo Experimental Común de Benchmarks v1 — MiniCPM Local Runtime

Todas las plataformas (**Codex**, **Antigravity** y **GLM / ZCode**) deben ejecutar exactamente este protocolo al medir rendimiento, memoria, térmica, estabilidad o calidad en hardware físico.

Para `BASE-001`, preservar primero el APK de referencia y capturar instalación/carga/generación y las señales que este exponga. Cuando una señal exija instrumentación, documentar una variante con SHA de APK, commit, diff de instrumentación y control de sobrecoste. Una métrica sin fuente se deja como `null` con motivo. La instalación de referencia requiere valorar la firma y los datos locales para evitar sustituir o borrar la instalación oficial. Véanse las [puertas de aceptación](../../docs/UNIVERSAL_EDGE_RUNTIME_SPEC.md#6-aceptación-y-objetivos-cuantitativos).

---

## 1. Precondiciones obligatorias

1. Dispositivo físico conectado vía ADB (`python scripts/diagnostics/check_adb_device.py`): **Huawei P50 Pro (Snapdragon 888, Adreno 660, 8 GB RAM, Android 12/EMUI)**.
2. Registrar carga en segundo plano, alimentación, red, temperatura y estado térmico inicial. Para una comparación controlada, cerrar aplicaciones pesadas y esperar condiciones térmicas comparables. La referencia de 35 °C corresponde a una condición inicial de batería, no a un límite de seguridad documentado. Mantener activas las protecciones y detener o registrar corridas interrumpidas por térmica o presión.
3. Fijar configuración completa y reproducible:
   - Commit SHA del repositorio + SHA exacto del submódulo `llama.cpp-omni`.
   - Nombre exacto del modelo, tamaño en bytes y SHA-256 (p. ej. `MiniCPM5-15B-A2.5B Q3_gud-LCO`).
   - Parámetros explícitos: `n_ctx`, `n_batch`, `n_ubatch`, `n_threads`, `n_threads_batch`, backend (`cpu` / `vulkan` / etc.), flags LES/Expert Predictor, tipo de KV cache, `temperature`, `top_p`, `seed` fijo y modo thinking (`on`/`off`).
4. Registrar estado inicial: `MemTotal`, `MemAvailable`, temperatura de batería y zonas térmicas disponibles.

---

## 2. Suite obligatoria de 10 métricas

1. **Tiempo de carga (estado de proceso y caché)**: medir carga en `ms` y registrar proceso reiniciado, page cache caliente, frío observado o caché desconocida. Reiniciar proceso por sí solo deja posible residencia en page cache.
2. **Prefill (`tok/s`)**: prompt estándar de longitud fija (p. ej. ~512 tokens y ~2048 tokens) reportando `prompt_eval_count / prompt_eval_duration`.
3. **TTFT (`ms`)**: medir desde recepción de solicitud, separando espera de cola cuando aplique. Registrar primer token interno y primer fragmento visible por separado si ambos son observables.
4. **Decode (`tok/s`)**: generación determinista (`seed=42`, `temperature=0.0`, `max_tokens=256`), promedio de 3 corridas tras 1 corrida de calentamiento (descartando la corrida de calentamiento solo para steady-state, documentando ambas).
5. **RAM máxima (`MB`)**: pico `VmHWM` (`/proc/<pid>/status`) y pico `TOTAL PSS` (`adb shell dumpsys meminfo <pkg>`).
6. **RAM sostenida**: mediana de muestreos cada 5 s de `VmRSS` y `TOTAL PSS` durante generación continua. Registrar `RssAnon`, `RssFile` y `RssShmem` cuando estén disponibles y la unidad original. El máximo de PSS muestreado es un máximo observado, distinto de `VmHWM`.
7. **Temperatura (`°C`)**: batería y sensores térmicos accesibles en `t=0`, `t=120 s`, `t=300 s` y fin de sesión.
8. **Estabilidad de sesión larga**: sesión continua de 10 turnos o 10 minutos con monitoreo de `tok/s` por turno (detección de thermal throttling) y `ApplicationExitInfo` al finalizar.
9. **Calidad de respuesta y razonamiento**: batería fija de prompts (aritmética/lógica, seguimiento estricto de formato JSON, extracción fiel sin alucinación y resumen estructurado) con `seed=42` y `temperature=0.0`, comparando salida contra el baseline del commit anterior.
10. **Comportamiento en segundo plano (EMUI)**: iniciar generación larga (`max_tokens >= 256`), enviar la app a segundo plano y apagar pantalla durante 2–5 min; verificar continuidad, ausencia de muerte LMK/PowerGenie, reconexión UI sin recargar el modelo y cancelación limpia desde notificación.

En el punto 10, la referencia upstream puede fallar y carece de cancelación desde una notificación de inferencia. Registrar continuidad, error y controles disponibles. Prueba con pantalla apagada debe garantizar que la generación sigue activa al iniciar la intervención.

---

## 3. Formato estándar de registro de resultados

Guardar cada corrida validada en `benchmarks/results/<YYYYMMDD>_<commit7>_<tag>.json` con estos campos obligatorios:
- `schema_version`, `timestamp_utc`, `executor_platform`, `git_commit`, `submodule_commit`
- `device` (`model`, `abi`, `android_version`, `ram_total_mb`, `battery_temp_start_c`, `mem_available_start_mb`)
- `model` (`name`, `quantization`, `size_bytes`, `sha256`)
- `config` (`n_ctx`, `n_batch`, `n_ubatch`, `n_threads`, `n_threads_batch`, `backend`, `les_enabled`, predictor y modo efectivo, `kv_type`, `thinking_mode`, límite de tokens/razonamiento, seed, sampling, ID o hash de prompts, APK e instrumentación)
- `metrics` (10 indicadores con valor, unidad, definición, fuente y estado. Usar `"source": "measured_hardware"` para valores medidos en ese hardware. Declarar estimaciones separadamente. Campos no observables como `null` con motivo).
- `notes` y `regressions_detected`

> Nunca guardar en `docs/PERFORMANCE_BASELINE.md` valores estimados o de emulador como si fueran resultados medidos en Huawei P50 Pro.

## 4. Comparación, optimización y reproducibilidad

- Hacer al menos tres corridas comparables por condición cuando sea razonable. Fijar antes el efecto mínimo de interés y el criterio de regresión según ruido/objetivo. Alternar o balancear orden A/B, reportar medianas, dispersión, percentiles con tamaño muestral y fallos. Aumentar repeticiones si existe incertidumbre material. Para perfiles avanzados intentar medir al menos 30 minutos representativos mientras el estado térmico lo permita. Reportar fases inicial, estable y final.
- Mantener dos comparaciones distintas. Mismo artefacto y cuantización contra el motor de referencia para evaluar correctitud; referencia de mayor precisión cuando exista para cuantificar la degradación del artefacto. Verificar rutas de expertos, logits y estados con tolerancias justificadas y suites reproducibles de tareas. Una prueba determinista es un control de regresión, y una garantía de muestreo especulativo exige pruebas adicionales.
- Ablar por separado PLE, streaming, caché/prefetch, backend/KV y MTP según el modelo, y probar combinaciones si son admisibles. Qwen4 requiere ablación 2×2 PLE/expertos, con estados de memoria inviables registrados. En MiniCPM, contrastar modos y predictor con el mismo LCO. Para especulación, fijar el control `k=0`, mantener sampler y registro de contexto y aplicar la [aceptación de LAB-003](../../docs/ROADMAP.md#decodificación-especulativa-de-minicpm5-en-lab-003).
- Controles negativos mínimos por cambio: caché/oráculo con traza pequeña verificable o sin localidad, predictor permutado, archivo metadatos incoherentes o truncado, cancelación con nueva tarea, sesión de segundo plano interrumpida y peticiones API inválidas cuando apliquen. Separar corpus de ajuste y reservados, señalar fuente de tráfico UFS y medir el overhead de instrumentación. Conservar resultados negativos.
- Resultados ajenos y ensayos de E/S de expertos (añadido en `PLAN-002`, GLM/ZCode, 2026-12-04): un valor publicado por un tercero se cita siempre con artefacto y hash, equipo, límite de memoria y unidad, configuración, orden de las pruebas, bytes físicos y alcance, y nunca se anota como medida del Huawei P50 Pro. El diseño mínimo de precarga de expertos para Qwen4 (precarga apagada, por operación y agrupada, con comprobación de tokens, pico de memoria, bytes físicos por token, TTFT y decode sostenido) está en [docs/QWEN4_UPDATE_CONTRAST.md, sección 8](../../docs/QWEN4_UPDATE_CONTRAST.md#8-propuesta-de-prueba-mínima-para-codex).
