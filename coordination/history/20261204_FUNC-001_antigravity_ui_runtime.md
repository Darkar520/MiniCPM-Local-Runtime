# Handoff activo — FUNC-001, extensión de configuración real JNI, UI de runtime y APK `.lab` actualizado

- **Fecha**: 2026-12-04
- **Plataforma saliente**: Google Antigravity (Dirección técnica + continuación del corte `FUNC-001` tras el agotamiento de tokens de Codex)
- **Rama y base**: `dev/minicpm-local-runtime` @ `58a413ae813157f02449ffc50e54deaf37d1b062` (cambios locales sin commit ni push; motor `tc-mb/llama.cpp-omni@eefebf4e399a3cc99119cb097d6f4c9e8f329365`)
- **Handoff previo archivado**: [20261204_FUNC-001_codex_core.md](20261204_FUNC-001_codex_core.md)

---

## 1. Contexto y alcance ejecutado

Codex dejó completada y compilada la primera base interna de `FUNC-001` (RAII JNI, `Mutex` serializado, `RuntimeOutcome.kt`, `buildTypes.lab` con `com.tianchi.minicpmv.lab` y ganchos de fallo inyectado). Sin embargo, ese primer corte no modificó ningún layout XML y dejó el panel `Runtime lab` oculto tras una pulsación larga sobre `tv_title`, por lo que visualmente la app `.lab` parecía idéntica a la oficial.

Antigravity completó la segunda mitad de `FUNC-001` sobre el núcleo de Codex, asegurando que cada parámetro expuesto se propague realmente hasta `llama_jni.cpp` / `llama.cpp-omni` (`AGENTS.md` regla 5) y que la interfaz refleje en vivo las señales `S1–S9` de [UI_ACCEPTANCE_FUNC001.md](../../docs/UI_ACCEPTANCE_FUNC001.md):

1. **Capa nativa JNI (`MiniCPM-V-demo-Android/app/src/main/cpp/llama_jni.cpp`)**:
   - Exposición real de `min_p` (cierra `GLM-06`), `repeat_penalty`, `n_threads`, `les_prefetch_depth` (`llama_set_moe_lookahead_prefetch_depth`), `moe_slot_bank` y `moe_expert_predictor` (aplicado solo con `moe_slot_bank > 0`).
   - Nuevo `applyLiveInferenceParamsNative(...)`: actualiza sampler atómicamente vía `SamplerOwner` (con rollback seguro si falla `new_sampler`), hilos (`llama_set_n_threads`) y profundidad lookahead LES sin recargar pesos.
   - Nuevo `getEffectiveConfigNative()`: consulta en vivo `llama_n_ctx`, `llama_model_n_ctx_train`, `llama_n_batch`, `llama_n_ubatch`, `llama_n_threads`, `llama_n_threads_batch`, `llama_get_moe_lookahead_prefetch_depth`, `llama_model_desc`, `llama_model_size` y `current_position`.
   - `armLabFaultNative` y `labResourceFlagsNative` permanecen estrictamente aislados bajo `#if defined(MINICPM_RUNTIME_LAB)` (`0` símbolos filtrados al binario estándar).
   - Arnés `tests/integration/func001_native_ownership.cpp` ampliado para cubrir actualización en vivo y rollback ante fallo de asignación de sampler.
2. **Dominio Kotlin (`RuntimeConfig.kt`, `RuntimeOutcome.kt`, `LlamaEngine.kt`)**:
   - `RuntimeConfig` con sanitización, persistencia en `SharedPreferences`, reglas explícitas `effectiveSlotBankFor` / `effectivePredictorFor` (desactivando `moe_slot_bank` en cargas SAF FD porque LES reabre ruta para `pread`), partición `requiresReloadComparedTo()` (`[Live]` vs `[Reload]`) y `EffectiveRuntimeConfig.parse()`.
   - `LlamaEngine`: `effectiveConfig: StateFlow<EffectiveRuntimeConfig?>`, `applyRuntimeConfigLive()`, `refreshEffectiveConfig()`, `getLocalGgufUri/Name/setLocalGguf`, propagación completa de `RuntimeConfig` en `loadModel()` y telemetría real por turno en `RequestOutcome` (`ttftMs`, `totalMs`, `decodeTokPerSec` monotónicos; nunca valores inventados).
3. **Interfaz visible (`MainActivity`, `RuntimeSettingsActivity`, `ModelManagerActivity`, `ChatAdapter`, layouts y strings)**:
   - `MainActivity`: título explícito `MiniCPM Runtime · Lab` (o `MiniCPM Runtime` en estándar), botón directo `Runtime & Inference` (`ic_tune`), tarjeta persistente `card_runtime_status` para los 5 estados de `UI_ACCEPTANCE_FUNC001.md` (con recuperación en un toque aun si se cierra el diálogo), botón `Stop` estacionario `btn_stop_bar` en la barra de entrada (resuelve el botón móvil sobre la burbuja), placeholder `"Processing prompt…"` y pie de telemetría/aviso real por turno.
   - `RuntimeSettingsActivity`: lectura en vivo `Effective Native Configuration (JNI)`, controles reales `[Live]` y `[Reload]` (contexto, max tokens, hilos, temperatura, top-p, top-k, min-p, repeat penalty, modo LES Fastest/Memory Saver, slot bank, expert predictor, prefetch depth, `Apply Live`, `Save & Reload`, `Unload from RAM`) y tarjeta visible `FUNC-001 Runtime Lab` (solo en `.lab`, con `PID`, `sessionVersion`, `Native handles`, estado de error, `Import local GGUF (no copy)`, `Arm next prefill fault (GLM-01)`, `Arm next preparation fault (GLM-02)` y `Unload x2 + Reload`).
   - `ModelManagerActivity`: botón visible `Import local GGUF (no copy)` vía SAF solo lectura sin duplicar gigabytes (`AGENTS.md` regla 7) y corrección de `updateLoadButtonState()` para recargas SAF.
   - Pruebas unitarias JVM nuevas: `MiniCPM-V-demo-Android/app/src/test/java/com/example/minicpm_v_demo/RuntimeConfigTest.kt` (`6/6 PASS`).

---

## 2. Evidencia verificada (separando host vs. hardware físico)

### Host (WSL Clang ASan/UBSan + NDK ARM64 + Gradle)
- **ASan/UBSan nativo**: `sh tests/integration/run_func001_native_ownership.sh /mnt/e/Tools/jdk-21.0.12.1+1/include /mnt/e/worktrees/minicpm-func001-validation/native-asan-antigravity` → exit `0` (`PASS: replacement, repeated release, injected partial preparation, and sampler failure`).
- **Enlace AArch64 estándar y control negativo de aislamiento**: `python E:\worktrees\minicpm-func001-validation\link-jni-check-standard.py` → exit `0`; `llvm-nm -D --defined-only` confirmó `LAB_SYMBOL_LEAKS=0` y exportación de `applyLiveInferenceParamsNative`, `getEffectiveConfigNative` y `setInferenceProfileNative`.
- **Sincronización con worktree `E:`**: 21 archivos modificados/creados copiados a `E:\worktrees\minicpm-func001-validation\src` con paridad SHA-256 verificada.
- **Pruebas JVM + ensamblado ARM64**: `gradlew.bat --offline --no-daemon --no-watch-fs --max-workers=2 "-Dorg.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8" :app:testDebugUnitTest :app:assembleLab -x buildGgmlCpu_v86 --console=plain` → exit `0` (`BUILD SUCCESSFUL in 10m 6s`).
  - JUnit (`31/31 PASS`, 0 fallos, 0 errores): `ExampleUnitTest` (1/1), `OcrTableTest` (17/17), `RuntimeConfigTest` (6/6), `VisionSizeTest` (7/7).
- **Verificación de artefacto APK**:
  - Ruta: `E:\worktrees\minicpm-func001-validation\src\MiniCPM-V-demo-Android\app\build\outputs\apk\lab\app-lab.apk`
  - Tamaño: `41 283 989` bytes; SHA-256: `63081cd28c63549afadffe6663f8b96e06fdc1b9003ef90f1c86cc7c899a0a47`
  - `verify-lab-apk.py` → exit `0` (`com.tianchi.minicpmv.lab`, `com.tianchi.minicpmv.lab.fileprovider`, `zipalign -c -P 16 4`, 18 ELF AArch64 todos con `PT_LOAD` alineado a `16384`).
  - `apksigner verify --print-certs` → exit `0` (certificado `CN=Android Debug`, digest SHA-256 `00eebec29c515b5e130b435bc420290ff7141389659a87c06ff6ed6d9aab115e`).

### Hardware físico (Huawei P50 Pro `JAD-LX9`, ADB `VJV0222506000013`)
- **Instalación aislada y preservación de app oficial**:
  - `adb -d install -r app-lab.apk` → `Success` (`INSTALL_RC=0`).
  - SHA-256 instalado de `com.tianchi.minicpmv.lab`: `63081cd28c63549afadffe6663f8b96e06fdc1b9003ef90f1c86cc7c899a0a47` (coincide byte a byte).
  - SHA-256 de la app oficial `com.tianchi.minicpmv` **intacto antes y después**: `7a3ff4cf67dd1030d6d4305d6dea2e00828e08d829de662e5a4a221f28393ad8`.
- **Verificación visual y arranque nativo en vivo (`PID 14155`)**:
  - `logcat` confirmó carga nativa sin errores en 9 ms (`dotprod=true fp16=true i8mm=false bf16=false`, `NEON=1 | ARM_FMA=1 | LLAMAFILE=1 | OPENMP=1 | KLEIDIAI=1 | REPACK=1`), cero excepciones `AndroidRuntime:E` / `LlamaEngine:E`.
  - Capturas reales verificadas visualmente en [20261204_58a413a_p50_lab_ui_smoke.jpg](../../benchmarks/results/20261204_58a413a_p50_lab_ui_smoke.jpg) (SHA-256 `60f2d9c0687f91bd6de661981b80c13a8007c5a690c1824de3a34c2b9aa4df82`, `201 912` B): `MainActivity` con barra de estado persistente e `Import GGUF`, `RuntimeSettingsActivity` (configuración efectiva JNI + controles `[Live]`/`[Reload]` + tarjeta `FUNC-001 Runtime Lab` con `PID 14155` y `Native handles: 0 (all released)`) y `ModelManagerActivity` con `Import local GGUF (no copy)`.

---

## 3. Pendientes explícitos y requisito de revisión cruzada

1. **Revisión cruzada independiente obligatoria (`docs/AGENT_PROTOCOL.md#6`)**: al haber extendido Antigravity código crítico en JNI (`llama_jni.cpp`) y ciclo de vida (`LlamaEngine.kt`, `RuntimeConfig.kt`, UI), se requiere dictamen independiente de **Codex o GLM** sobre este diff antes de consolidar/cerrar `FUNC-001`.
2. **Prueba física `P0–P6` y cierre de `BASE-001` / `FUNC-001`**:
   - Sigue pendiente ejecutar la corrida física completa `P0–P6` (control → fallo inyectado de *prefill* `GLM-01` → rechazo antes de recuperar → doble descarga → recarga en el mismo `PID` → control exacto) y medir la referencia del checkout sobre el artefacto canónico `MiniCPM5-15B-A2_5B-Q3_gud-LCO.gguf` (`6 819 610 624` B, SHA-256 `eaf2ebe86871055a18785b2dc2ab57879db6da36bf6d01bf0a5742aef5870e17`).
   - En `/sdcard/Download/JUEGOS/` existen actualmente `MiniCPM5-15B-A2.5B-AD-IQ3_XXS.gguf` (`6 192 101 696` B, cuantización distinta de la canónica) y `Ternary-Bonsai-2.5-27B-PTQ1_0.gguf`. El usuario puede importar cualquiera vía `Import GGUF` para probar la UI y los controles inmediatamente, pero **no** sustituyen la identidad canónica requerida para cerrar `BASE-001`.
3. **Siguiente paso concreto**: revisión cruzada del diff por Codex/GLM + autorización/provisión de la copia accesible del GGUF canónico `Q3_gud-LCO` (o descarga oficial desde `Model Management` dentro de `com.tianchi.minicpmv.lab`) para ejecutar `P0–P6`, verificar cambios `[Live]`/`[Reload]` sobre un modelo cargado y cerrar `BASE-001` y `FUNC-001`. Prioridad de modelos sin cambio: MiniCPM → Prism pequeño antes de Bonsai 2.5 27B → Qwen4-35B-A3B. [Tablero](../TASKS.md) · [Estado](../../docs/DEVELOPMENT_STATE.md) · [Aceptación visual](../../docs/UI_ACCEPTANCE_FUNC001.md).
