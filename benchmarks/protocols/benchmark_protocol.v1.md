# Protocolo Experimental Común de Benchmarks v1 — MiniCPM Local Runtime

Todas las plataformas (**Codex**, **Antigravity** y **GLM / ZCode**) deben ejecutar exactamente este protocolo al medir rendimiento, memoria, térmica, estabilidad o calidad en hardware físico.

---

## 1. Precondiciones obligatorias

1. Dispositivo físico conectado vía ADB (`python scripts/diagnostics/check_adb_device.py`): **Huawei P50 Pro (Snapdragon 888, Adreno 660, 8 GB RAM, Android 12/EMUI)**.
2. Cerrar aplicaciones pesadas en segundo plano, activar modo avión o Wi-Fi estable sin descargas activas, y esperar a que la temperatura de batería sea `<= 35 °C` (registrar temperatura exacta si difiere).
3. Fijar configuración completa y reproducible:
   - Commit SHA del repositorio + SHA exacto del submódulo `llama.cpp-omni`.
   - Nombre exacto del modelo, tamaño en bytes y SHA-256 (p. ej. `MiniCPM5-15B-A2.5B Q3_gud-LCO`).
   - Parámetros explícitos: `n_ctx`, `n_batch`, `n_ubatch`, `n_threads`, `n_threads_batch`, backend (`cpu` / `vulkan` / etc.), flags LES/Expert Predictor, tipo de KV cache, `temperature`, `top_p`, `seed` fijo y modo thinking (`on`/`off`).
4. Registrar estado inicial: `MemTotal`, `MemAvailable`, temperatura de batería y zonas térmicas disponibles.

---

## 2. Suite obligatoria de 10 métricas

1. **Tiempo de carga (cold y warm)**: medir carga en frío (tras limpieza de proceso/caché cuando sea posible o primer arranque tras reinicio) y carga en caliente (segundo inicio), en `ms`.
2. **Prefill (`tok/s`)**: prompt estándar de longitud fija (p. ej. ~512 tokens y ~2048 tokens) reportando `prompt_eval_count / prompt_eval_duration`.
3. **TTFT (`ms`)**: tiempo desde envío de la solicitud hasta recepción del primer token visible/decodificado.
4. **Decode (`tok/s`)**: generación determinista (`seed=42`, `temperature=0.0`, `max_tokens=256`), promedio de 3 corridas tras 1 corrida de calentamiento (descartando la corrida de calentamiento solo para steady-state, documentando ambas).
5. **RAM máxima (`MB`)**: pico `VmHWM` (`/proc/<pid>/status`) y pico `TOTAL PSS` (`adb shell dumpsys meminfo <pkg>`).
6. **RAM sostenida (`MB`)**: mediana de muestreos cada 5 s de `VmRSS` (`RssAnon` + `RssFile`) y `TOTAL PSS` durante generación continua.
7. **Temperatura (`°C`)**: batería y sensores térmicos accesibles en `t=0`, `t=120 s`, `t=300 s` y fin de sesión.
8. **Estabilidad de sesión larga**: sesión continua de 10 turnos o 10 minutos con monitoreo de `tok/s` por turno (detección de thermal throttling) y `ApplicationExitInfo` al finalizar.
9. **Calidad de respuesta y razonamiento**: batería fija de prompts (aritmética/lógica, seguimiento estricto de formato JSON, extracción fiel sin alucinación y resumen estructurado) con `seed=42` y `temperature=0.0`, comparando salida contra el baseline del commit anterior.
10. **Comportamiento en segundo plano (EMUI)**: iniciar generación larga (`max_tokens >= 256`), enviar la app a segundo plano y apagar pantalla durante 2–5 min; verificar continuidad, ausencia de muerte LMK/PowerGenie, reconexión UI sin recargar el modelo y cancelación limpia desde notificación.

---

## 3. Formato estándar de registro de resultados

Guardar cada corrida validada en `benchmarks/results/<YYYYMMDD>_<commit7>_<tag>.json` con estos campos obligatorios:
- `schema_version`, `timestamp_utc`, `executor_platform`, `git_commit`, `submodule_commit`
- `device` (`model`, `abi`, `android_version`, `ram_total_mb`, `battery_temp_start_c`, `mem_available_start_mb`)
- `model` (`name`, `quantization`, `size_bytes`, `sha256`)
- `config` (`n_ctx`, `n_batch`, `n_threads`, `n_threads_batch`, `backend`, `les_enabled`, `kv_type`, `thinking_mode`, `seed`, `temperature`)
- `metrics` (los 10 indicadores con etiqueta `"source": "measured_hardware"`)
- `notes` y `regressions_detected`

> Nunca guardar en `docs/PERFORMANCE_BASELINE.md` valores estimados o de emulador como si fueran resultados medidos en Huawei P50 Pro.
