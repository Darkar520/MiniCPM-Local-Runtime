# Línea Base de Rendimiento — MiniCPM Local Runtime

> **Regla 8 y 10 (`AGENTS.md`)**: Prohibido inventar resultados experimentales o presentar métricas de emulador/PC como resultados del dispositivo objetivo. Todas las métricas de ejecución de esta tabla se encuentran actualmente en estado **`PENDIENTE_HARDWARE_FISICO`** hasta incorporar el código upstream y ejecutar el protocolo común en el **Huawei P50 Pro**.

---

## 1. Configuración de referencia objetivo

| Campo | Valor conocido / fijado | Estado |
| :--- | :--- | :--- |
| Dispositivo objetivo | Huawei P50 Pro | Confirmado |
| SoC / CPU | Qualcomm Snapdragon 888 (`arm64-v8a`, ARMv8.2-a: 1×X1 + 3×A78 + 4×A55) | Confirmado |
| GPU | Qualcomm Adreno 660 | Confirmado |
| RAM física | 8 GB | Confirmado |
| Sistema operativo | Android 12 / EMUI (compilación exacta pendiente de `adb shell getprop`) | Parcial (`build fingerprint` `DESCONOCIDO`) |
| Modelo de referencia | `MiniCPM5-15B-A2.5B Q3_gud-LCO` (~6.8 GB) | Confirmado (SHA-256 exacto `DESCONOCIDO` hasta inspección en dispositivo) |
| Motor de referencia | `tc-mb/llama.cpp-omni` (con LES + Expert Predictor + MoE + LCO) | Revisión baseline pendiente de captura tras Fase 1 |
| Ejecución previa confirmada | Ejecutado correctamente en Huawei P50 Pro mediante la app oficial | Confirmado por el usuario (métricas exactas aún no instrumentadas) |

---

## 2. Tabla de métricas de línea base (10 indicadores obligatorios)

Protocolo de medición: [`benchmarks/protocols/benchmark_protocol.v1.md`](../benchmarks/protocols/benchmark_protocol.v1.md).

| # | Métrica | Unidad | Baseline oficial (`MiniCPM-V-Apps`) | Estado | Etiqueta |
| :--- | :--- | :--- | :--- | :--- | :--- |
| 1 | Velocidad de generación (decode) | `tok/s` | `PENDIENTE_HARDWARE_FISICO` | No medido | `[PENDIENTE]` |
| 2 | Tiempo hasta el primer token (TTFT) | `ms` | `PENDIENTE_HARDWARE_FISICO` | No medido | `[PENDIENTE]` |
| 3 | Velocidad de procesamiento del prompt (prefill) | `tok/s` | `PENDIENTE_HARDWARE_FISICO` | No medido | `[PENDIENTE]` |
| 4 | RAM máxima (`VmHWM` / pico Total PSS) | `MB` | `PENDIENTE_HARDWARE_FISICO` | No medido | `[PENDIENTE]` |
| 5 | RAM sostenida (mediana `VmRSS` / PSS) | `MB` | `PENDIENTE_HARDWARE_FISICO` | No medido | `[PENDIENTE]` |
| 6 | Temperatura (inicial / pico / final batería y CPU) | `°C` | `PENDIENTE_HARDWARE_FISICO` | No medido | `[PENDIENTE]` |
| 7 | Tiempo de carga del modelo (cold / warm) | `ms` | `PENDIENTE_HARDWARE_FISICO` | No medido | `[PENDIENTE]` |
| 8 | Estabilidad de sesiones largas (N turnos / 10 min) | `tasa éxito / LMK` | `PENDIENTE_HARDWARE_FISICO` | No medido | `[PENDIENTE]` |
| 9 | Calidad de respuesta y razonamiento (batería fija `seed`) | `puntuación / diff` | `PENDIENTE_HARDWARE_FISICO` | No medido | `[PENDIENTE]` |
| 10 | Comportamiento en segundo plano (pantalla apagada EMUI) | `PASS / FAIL + ExitInfo` | `PENDIENTE_HARDWARE_FISICO` | No medido | `[PENDIENTE]` |

---

## 3. Reglas de actualización de línea base

1. Solo actualizar esta tabla con corridas reales ejecutadas bajo `benchmarks/protocols/benchmark_protocol.v1.md` y archivadas como JSON/Markdown en `benchmarks/results/`.
2. Vincular cada fila al **commit SHA exacto** del repositorio y al **SHA del submódulo `llama.cpp-omni`**.
3. Nunca reemplazar una línea base histórica sin preservar la comparación antes/después en `benchmarks/results/`.
