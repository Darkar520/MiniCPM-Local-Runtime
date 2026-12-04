---
name: mobile-performance-optimization
description: >-
  Especialización en optimización de rendimiento móvil para Huawei P50 Pro
  (Snapdragon 888, Adreno 660, ARM64, 8 GB RAM, Android 12/EMUI): memoria virtual,
  mmap, I/O de almacenamiento, multihilo big.LITTLE, Vulkan/OpenCL/NPU verificable,
  cuantización de KV cache, perfilado, consumo energético y control térmico.
  Usar al diseñar benchmarks, investigar cuellos de botella o ajustar perfiles de rendimiento.
compatibility: >-
  Portable entre Codex, Antigravity y GLM/ZCode. Las mediciones reales requieren
  dispositivo físico ARM64 conectado vía ADB; sin dispositivo solo se diseñan hipótesis y protocolos.
metadata:
  project: minicpm-local-runtime
  version: "1.0.0"
  canonical_source: .agents/skills/mobile-performance-optimization/SKILL.md
---

# Mobile Performance Optimization (Snapdragon 888 / 8 GB RAM / EMUI)

## Propósito técnico

Maximizar el rendimiento sostenido (`tok/s`, TTFT, prefill y estabilidad de sesiones largas) de modelos MoE de gran tamaño (`MiniCPM5-15B-A2.5B Q3_gud-LCO`, ~6.8 GB) dentro del estricto presupuesto físico de **8 GB de RAM** y envolvente térmica del **Huawei P50 Pro (Snapdragon 888 + Adreno 660)**.

## Alcance y especialización

- **CPU Snapdragon 888 (Kryo 680 / ARMv8.2-a)**: 1× Prime Cortex-X1 (2.84 GHz) + 3× Performance Cortex-A78 (2.42 GHz) + 4× Efficiency Cortex-A55 (1.80 GHz); soporta `dotprod` y `fp16`; **no soporta `i8mm` ni `bf16`**.
- **GPU Adreno 660**: evaluación empírica de Vulkan y OpenCL (cuando el motor y drivers de EMUI lo soporten de forma estable y sin elevar presión de memoria unificada).
- **NPU / Hexagon / QNN**: solo considerar cuando exista soporte verificable en el binario/SDK y para el modelo concreto (ej. `qnn_vit` en multimodal; no asumir aceleración NPU para texto MoE/LCO sin evidencia).
- **RAM física (8 GB) y memoria virtual**: RSS, PSS, Anonymous RAM vs File-backed page cache (`mmap`), presión de ZRAM/swap y umbrales del Low Memory Killer (LMK) de Android 12/EMUI.
- **Almacenamiento interno y archivos mapeados**: ancho de banda secuencial/aleatorio UFS para streaming de expertos MoE/LES, `madvise`/prefetch y mitigación de page-fault stalls.
- **Multihilo**: barrido controlado de `n_threads` (decodificación) y `n_threads_batch` (prefill) respetando la topología 1+3+4 para evitar que hilos lentos en Cortex-A55 frenen barreras de sincronización.
- **KV Cache**: impacto real de `n_ctx` y cuantización de caché KV en RAM y calidad (solo bajo elección explícita y validación de calidad).
- **Perfilado, energía y térmica**: `dumpsys meminfo`, `/proc/<pid>/status`, `VmRSS`/`VmHWM`, `thermal`/`dumpsys battery`, frecuencias CPU/GPU y degradación tras 5–15 min de carga continua (thermal throttling).

## Procedimiento de trabajo

1. **Establecer línea base antes de optimizar**:
   - Registrar el estado térmico inicial del dispositivo (batería/CPU temp), memoria libre (`MemAvailable`), carga en segundo plano y configuración exacta del motor.
   - Ejecutar el protocolo estándar definido en `docs/TESTING.md` y `benchmarks/protocols/` para poblar `docs/PERFORMANCE_BASELINE.md`.
2. **Formular hipótesis y aislar una sola variable por experimento**:
   - Cambiar un único parámetro por corrida (ej. `n_threads` en `{2, 3, 4, 6}`, `n_batch`, backend CPU vs Vulkan, configuración LES o tamaño de KV cache).
   - Mantener idénticos prompt, `seed`, longitud de generación, temperatura térmica inicial y revisión de código.
3. **Clasificar el cuello de botella con evidencia**:
   - **I/O / page-cache bound**: alto tiempo de espera en fallos de página (`majflt`) o lectura UFS durante selección de expertos MoE.
   - **Memory-bandwidth bound**: saturación de ancho de banda LPDDR5 durante decode (típico en LLM autoregresivo; más hilos no siempre mejoran y aumentan calor).
   - **Compute bound**: prefill largo o encoders visuales.
   - **Thermal bound**: caída progresiva de `tok/s` tras 60–300 s acompañada de aumento de temperatura y recorte de frecuencias en X1/A78.
4. **Etiquetar rigurosamente toda cifra**:
   - Toda afirmación en documentos o informes debe clasificarse como **`[MEDIDO]`** (con hardware, commit, comando y log), **`[ESTIMADO]`** (con fórmula explícita) o **`[TEÓRICO]`** (sin medición en dispositivo).
5. **Alternativa sin hardware conectado**:
   - Usar únicamente análisis de presupuesto teórico de memoria (`modelo residente + expertos activos + KV cache + runtime JVM/JNI + margen SO`) y scripts de preparación de protocolos; marcar toda métrica de ejecución como `PENDIENTE_HARDWARE_FISICO`.

## Restricciones

- **Regla 6**: prohibido aumentar consumo de RAM sin presupuesto y justificación medible.
- **Regla 8 y 10**: prohibido inventar benchmarks o presentar datos de PC/emulador como métricas de Huawei P50 Pro.
- **Regla 11**: nunca bajar cuantización o precisión de forma automática/silenciosa para mejorar `tok/s`.
- No asumir soporte Vulkan/OpenCL/QNN en Adreno 660 / Snapdragon 888 bajo EMUI sin prueba real de compilación, carga y estabilidad térmica/memoria.

## Estrategias de diagnóstico

- **Inspección de dispositivo vía ADB**:
  - Ejecutar `python scripts/diagnostics/check_adb_device.py` para capturar modelo, ABI, Android/EMUI, `MemTotal`/`MemAvailable`, almacenamiento libre y estado térmico/batería.
- **Seguimiento de memoria durante inferencia**:
  - `adb shell dumpsys meminfo <pkg>` (comparar Native Heap, Code/mmap, Graphics y Total PSS).
  - `adb shell cat /proc/<pid>/status` (`VmHWM`, `VmRSS`, `RssAnon`, `RssFile`, `VmSwap`).
- **Detección de throttling térmico**:
  - Registrar temperatura de batería (`dumpsys battery | findstr temperature`) y zonas térmicas accesibles al inicio, a los 2 min y a los 10 min junto con la serie temporal de `tok/s`.
- **Contención de hilos**:
  - Si `n_threads=8` es más lento o más caliente que `n_threads=4` en Snapdragon 888, confirmar afinidad/uso sobre los 4 núcleos grandes (1×X1 + 3×A78) vs los 4 pequeños (A55).

## Criterios de aceptación

- Toda optimización propuesta incluye comparación A/B reproducible sobre hardware físico con el mismo commit base, mismo modelo y protocolo común (`benchmarks/protocols/`).
- Se reportan simultáneamente `tok/s`, TTFT, prefill `tok/s`, RAM máxima/sostenida, temperatura y verificación de que no hay degradación silenciosa de calidad.
- Los resultados verificados se archivan en `benchmarks/results/` y actualizan `docs/PERFORMANCE_BASELINE.md` vinculados al commit exacto.

## Referencias oficiales y del proyecto

- [Android Performance & Profiling](https://developer.android.com/topic/performance)
- [Vulkan on Android](https://developer.android.com/ndk/guides/graphics)
- `docs/PERFORMANCE_BASELINE.md`, `docs/TESTING.md`, `benchmarks/protocols/benchmark_protocol.v1.md`, `scripts/diagnostics/check_adb_device.py`
