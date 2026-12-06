# Handoff activo — `LAB-001` físico, optimización ARMv8.2-a (`v82`), afinidad `BIG_PRIME`, guarda RAM `CPU_REPACK` e inspector GGUF

- **Fecha**: 2026-12-04
- **Plataforma saliente**: Google Antigravity (caracterización física `LAB-001`, implementación nativa/Kotlin, build incremental en `E:` y ablación A/B en Huawei P50 Pro)
- **Rama y base**: `dev/minicpm-local-runtime` @ `58a413ae813157f02449ffc50e54deaf37d1b062` (cambios locales sin commit ni push; submódulo `tc-mb/llama.cpp-omni@eefebf4e399a3cc99119cb097d6f4c9e8f329365` intacto)
- **Handoff previo archivado**: [20261204_FUNC-001_antigravity_ui_runtime.md](../history/20261204_FUNC-001_antigravity_ui_runtime.md)
- **Informe experimental completo**: [20261204_58a413a_p50_lab001_perf_ab.md](../../benchmarks/results/20261204_58a413a_p50_lab001_perf_ab.md) · [datos JSON](../../benchmarks/results/20261204_58a413a_p50_lab001_perf_ab.json)

---

## 1. Alcance implementado y promovido (sobre `FUNC-001` preservado)

Todos los cambios previos de `FUNC-001` quedaron intactos y se extendieron con cuatro entregables verificados en host y hardware físico:

1. **Caracterización física `LAB-001` sin root (Huawei P50 Pro `JAD-LX9`, Snapdragon 888, EMUI 14.2 / Android 12)**:
   - Topología real `cpu0–3` Cortex-A55 (`1.80 GHz`), `cpu4–6` Cortex-A78 (`2.42 GHz`), `cpu7` Cortex-X1 (`2.84 GHz`); `dotprod=true, fp16=true, i8mm=false, bf16=false`; `sched_setaffinity(0, 4-7)` viable sin root (`rc=0`); `MemTotal=7 623 492 KiB`, `SwapTotal=4 194 300 KiB` (ZRAM).
   - Microbenchmark UFS 3.1 en frío (solo lectura, sin copiar GGUFs): secuencial `1 MiB` `/data O_DIRECT = 1 006.89 MiB/s` vs. `/sdcard FUSE = 997.16 MiB/s`; aleatorias en `/sdcard` FUSE sufren **penalización de `2.1×–3.4×`** (`4 KiB`: `13.87` vs. `47.22 MiB/s`; `256 KiB`: `280.78` vs. `697.09 MiB/s`; `1 MiB`: `524.97` vs. `1 273.55 MiB/s`).
   - **Hallazgo crítico EMUI para `FUNC-002`**: con pantalla apagada (`mWakefulness=Dozing`), EMUI bloquea A78 a `710.4 MHz` y X1 a `844.8 MHz` incluso en `/foreground`, causando una caída medida de **`2.05×`** (`C3_6T_default_emui_dozing`).
2. **Inspector rápido de cabecera GGUF (`GgufHeaderInspector.kt`)**:
   - Lector solo lectura (`pread` sobre `FileChannel` / `ParcelFileDescriptor`, `24–36 ms` en 6.19 GB, `1 ms` en archivo incompatible, cero copias, cero `mmap`).
   - Clasifica `COMPATIBLE_LES` (`les.moe.layout`), `COMPATIBLE_STANDARD` e `INCOMPATIBLE_FORMAT` (`PTQ1_0` / `ggml_type=143`, `prism.hadamard.*`, `magic`/versión inválida o truncado).
   - Rechaza archivos incompatibles **antes de llamar a JNI** en `MainActivity`, `ModelManagerActivity`, `RuntimeSettingsActivity` y `LlamaEngine`, preservando intacto cualquier modelo ya cargado y mostrando resumen de cabecera y política `extra_bufts` en UI.
3. **Política automática `noExtraBufts` con guarda de presupuesto RAM (`45 %`)**:
   - Elimina el `noExtraBufts = true` fijo en SAF. Mantiene `noExtraBufts = true` obligatorio en modelos LES (`AGENTS.md` regla 1), activa `CPU_REPACK`/`KleidiAI` automáticamente en GGUFs estándar `≤ 45 %` de la RAM física y desactiva `CPU_REPACK` por seguridad (`RAM-guarded`) cuando `fileSizeBytes > 45 %` de la RAM física (previniendo el `lmkd SIGKILL` medido en `C2b` con `+746 MiB` de `RssAnon` en `6.19 GB / 8 GB`).
4. **Despacho ARMv8.2-a `libggml-cpu-v82.so` (`DOTPROD + FP16`) + hilos `decode`/`prefill` + afinidad `BIG_PRIME`**:
   - `app/build.gradle.kts`: nueva variante `buildGgmlCpu_v82` (`-DGGML_CPU_ARM_ARCH=armv8.2-a+dotprod+fp16`, Ninja, `16 KiB` ELF, sin atasco Windows). `CpuFeatures.bestGgmlCpuVariant()` despacha `v86 → v82 → baseline`.
   - `llama_jni.cpp` + `CMakeLists.txt`: `n_threads` y `n_threads_batch` separados, `seed` real, `nativePerfMetrics()` (`llama_perf_context`), captura de `native_buffers` (`CPU_Mapped` / `CPU_REPACK`) y `apply_cpu_affinity()` con descubrimiento sysfs y `#pragma omp parallel` (resuelve el `#elif defined(__gnu_linux__)` que deja inactiva la afinidad upstream en Android Bionic sin modificar `llama.cpp-omni`).
   - **Defaults promovidos tras ablación `C0–C3`**: `v82` automático + `4T/4B` + `CpuAffinityMode.BIG_PRIME` (`cpu4–7`, con fallback seguro en SoCs homogéneos) + guarda RAM `45 %` para `CPU_REPACK`.

---

## 2. Evidencia verificada (host y Huawei P50 Pro)

### Host (worktree `E:\worktrees\minicpm-func001-validation\src`, paridad SHA-256 en 28 archivos)
- **Pruebas unitarias JVM (`:app:testDebugUnitTest`)**: **`40/40 PASS`** (`CpuFeaturesTest` 3/3, `ExampleUnitTest` 1/1, `GgufHeaderInspectorTest` 5/5, `OcrTableTest` 17/17, `RuntimeConfigTest` 7/7, `VisionSizeTest` 7/7).
- **WSL Clang ASan/UBSan**: `tests/integration/run_func001_native_ownership.sh` → exit `0` (`PASS`).
- **Enlace AArch64 estándar + aislamiento `.lab`**: `link-jni-check-standard.py` → exit `0`; `llvm-nm` confirmó **`LAB_SYMBOL_LEAKS=0`** y exportación de los 4 nuevos símbolos JNI.
- **APK `.lab` final**: `app-lab.apk` (`58 389 935` B, SHA-256 `4cd0e083935ecb29a2c6599d13edd8113577bcf3d2f96c56f55176f52dfd920d`, `verify-lab-apk.py` exit `0` con `19` ELFs `16384` incluyendo `libggml-cpu-v82.so`, `apksigner verify` exit `0` con `00eebec2...`).

### Hardware físico (Huawei P50 Pro `JAD-LX9`, `MiniCPM5-15B-A2.5B-AD-IQ3_XXS.gguf` no-LCO, `n_ctx=2048/4096`)
- **Integridad de app oficial**: `com.tianchi.minicpmv` **intacta antes y después** (`7a3ff4cf67dd1030d6d4305d6dea2e00828e08d829de662e5a4a221f28393ad8`). `com.tianchi.minicpmv.lab` instalada con SHA-256 exacto `4cd0e083...`. `svc power stayon false` restaurado al cerrar.
- **Ablación A/B (`seed=42`, `temp=0.0`, `117` in / `128` out, `Awake`, 1 calentamiento + 3 corridas)**:
  - `C0_repeat_baseline_awake` (`armv8-a`, `4T`): prefill **`6.120 tok/s`**, TTFT `19 657 ms`, decode **`3.798 tok/s`**. *(Baseline inicial sin `stayon` `C0_baseline_pre_full`: `5.171 / 2.309 tok/s`).*
  - `C1` (`baseline` + `noExtraBufts=false`): neutro (`0 MiB CPU_REPACK`, requiere `DOTPROD=1`).
  - `C2a` (`v82`, `4T default`, `noExtraBufts=true`): prefill **`6.983 tok/s` (+14.1 %)**, TTFT `17 617 ms` (−10.4 %), decode **`3.895 tok/s` (+2.6 %)**, `0` RAM extra, `0` LMK.
  - `C2b` (`v82`, `4T default`, `noExtraBufts=false`): `745.92 MiB CPU_REPACK` (`RssAnon 852–928 MiB`) → **`lmkd SIGKILL` en corrida 3** *(hallazgo negativo preservado; motivó la guarda RAM 45 %)*.
  - `C3_4T_bigprime` (`v82`, `4T/4B BIG_PRIME [4-7]`): prefill **`7.305 tok/s` (+19.4 %)**, TTFT `16 641 ms` (−15.3 %), decode **`4.484 tok/s` (+18.1 %, pico `4.637`)**, `RssAnon 37.9 MiB`, `0` LMK.
  - `C3_promoted_auto_4T_bigprime` (APK final `4cd0e083...`, `affinity=auto`, `no_extra_bufts=auto` RAM-guarded): prefill **`6.936 tok/s`**, decode **`3.893 tok/s`** (`0` LMK; varianza explicada por reclamación `RssFile` y `1 725–2 122 majflt` sobre `/sdcard` FUSE). Agrupado `n=6`: **`7.032 tok/s` (+14.9 %)** prefill, **`4.070 tok/s` (+7.2 %)** decode.
  - `C3_4T_bigprime_ctx4096` (`n_ctx=4096`, `43.5 → 45.7 °C`): prefill **`6.792 tok/s`**, decode **`4.020 tok/s`**, `0` LMK.
  - `C3_6T_default` (`3.006 tok/s`, −20.9 %) y `C3_8T_default` (`2.164 tok/s`, −43.0 %): rechazados por arrastre de Cortex-A55.
- **Control negativo físico (`NEG_CTRL_PROMOTED`, `rc=0`, `24.33 s`)**: validó defaults promovidos en vivo (`v82`, `4T/4B`, `BIG_PRIME [4-7]`, `use_extra_bufts=false` RAM-guarded) y rechazó pre-JNI dos cabeceras sintéticas diminutas (`qwen35`/`PTQ1_0`/`prism.hadamard.*` y truncada de 10 B, sin ejecutar ni tocar Bonsai) preservando intacto `MiniCPM5` (`Q1` exacto `"703 alpha beta gamma delta epsilon zeta eta theta"`, `flags=0` tras descarga).

---

## 3. Pendientes explícitos y siguiente paso concreto

1. **Revisión cruzada independiente obligatoria (`docs/AGENT_PROTOCOL.md#6`)**: dictamen de Codex o GLM sobre el diff acumulado de `FUNC-001` + `LAB-001`/`v82`/`BIG_PRIME`/`GgufHeaderInspector` antes de consolidar/commitear en `dev/minicpm-local-runtime` (sin `git push`).
2. **Cierre de `BASE-001` y `FUNC-001` (`P0–P6`) sobre el artefacto canónico**: sigue pendiente medir el checkout con `MiniCPM5-15B-A2_5B-Q3_gud-LCO.gguf` (`6 819 610 624` B, SHA-256 `eaf2ebe8...`, en `/data` con LES + Expert Predictor) para cerrar `BASE-001` y la corrida física `P0–P6` de `FUNC-001`.
3. **Prioridades actualizadas con el usuario**: no ejecutar Bonsai 2.5 27B en el P50 Pro por inviabilidad práctica de modelo denso 27B; no descargar aún Qwen4-35B-A3B (21.27 GB) hasta contar con `FUNC-002` y el backend separado `llama.cpp@72a780e6` con prefetch portado a Bionic. Siguiente paso: revisión cruzada del diff y prueba física sobre `Q3_gud-LCO` en `/data` o inicio de `FUNC-002` (FGS + wake/EMUI). [Tablero](../TASKS.md) · [Estado](../../docs/DEVELOPMENT_STATE.md).
