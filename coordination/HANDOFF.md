# Handoff Activo — MiniCPM Local Runtime

> Última transferencia técnica para continuidad inmediata entre **OpenAI Codex**, **Google Antigravity** y **GLM / Z.ai (ZCode)** sin depender de historiales conversacionales previos.

---

- **Identificador de tarea**: `FUNC-000` (Fase 0 — Auditoría y establecimiento de baseline del prompt maestro)
- **Plataforma que realizó el trabajo**: Google Antigravity (`Antigravity 2.34.0`)
- **Rama**: `dev/minicpm-local-runtime` (creada desde `main @ 95d8ca8`, tag `upstream-baseline-a7e37b7`)
- **Commit base**: `07eff17` (tag de restauración `pre-upstream-import`)
- **Commit resultante**: `95d8ca8` (integración upstream `OpenBMB/MiniCPM-V-Apps@a7e37b7` + submódulo `llama.cpp-omni@eefebf4e399a`) + commit de cierre documental Fase 0 en `dev/minicpm-local-runtime` (sin `git push`)
- **Objetivo de la tarea**: Clonar/integrar `OpenBMB/MiniCPM-V-Apps` con sus submódulos, completar toolchain nativa ARM64 en `E:`, auditar arquitectura Android/JNI/`llama.cpp-omni`/LES/segundo plano/servidor HTTP, compilar y validar la versión original sin modificaciones y producir el mapa técnico, inventario real de capacidades y plan basado en código.

## Modificaciones realizadas

- Integrado `OpenBMB/MiniCPM-V-Apps@a7e37b7f4d0e` por `ADR-002` (`integration/upstream-initial` -> `main @ 95d8ca8`, remoto `upstream-minicpm` con push deshabilitado), preservando `AGENTS.md` universal, archivando el upstream en `docs/upstream/UPSTREAM_MINICPM_V_APPS_AGENTS.md` y fusionando `.gitignore` aditivamente.
- Inicializado submódulo `llama.cpp-omni` (`--depth 1 --single-branch`) exactamente en `eefebf4e399a3cc99119cb097d6f4c9e8f329365`.
- Instalados en `E:\AndroidToolchain\sdk`: `ndk;27.0.12077973`, `cmake;4.1.2`, `platforms;android-36.1`, `build-tools;36.1.0` (`SDK_INSTALL_EXIT=0`), alcanzando `arm64_native_build_ready=True` sin tocar `C:` ni configuraciones globales.
- Creado worktree aislado de compilación en `E:\worktrees\minicpm-baseline-build` (`95d8ca8` + submódulo `eefebf4e399a`) y compilado el APK base original sin modificar una sola línea de código upstream.
- Auditado código completo de Android (`MainActivity`, `LlamaEngine`, `ModelInfo`, `ModelDownloadService`, `ModelManagerActivity`, `OcrActivity`/`OcrEngine`, `TtsActivity`/`TtsEngine`, `QnnVit`, `CpuFeatures`, `AndroidManifest`, `CMakeLists.txt`, `build.gradle.kts`, `llama_jni.cpp`, `omni_jni.cpp`) y `llama.cpp-omni` (`llama.h`, `common.h`, `llama-moe-slot.{h,cpp}`, `llama-moe-experts.h`, `minicpm5-moe.cpp`, `tools/server/`).
- Documentados hallazgos reales, `ADR-008`, `ADR-009`, riesgos actualizados y plan por fases (`docs/ARCHITECTURE.md`, `CAPABILITY_MATRIX.md`, `ROADMAP.md`, `DECISIONS.md`, `RISKS.md`, `REFERENCES.md`, `TESTING.md`, `DEVELOPMENT_STATE.md`, `.agents/manifests/tools.inventory.json`).

## Archivos afectados

- Integración upstream (`95d8ca8`): `MiniCPM-V-demo-Android/`, `llama.cpp-omni` (submódulo), `MiniCPM-V-demo/`, `MiniCPM-V-demo-HarmonyOS/`, `LICENSE`, `README.md`, `DOWNLOAD.md`, `.gitmodules`, `.gitignore`, `docs/upstream/UPSTREAM_MINICPM_V_APPS_AGENTS.md`
- Cierre documental Fase 0 (`dev/minicpm-local-runtime`): `docs/{ARCHITECTURE,CAPABILITY_MATRIX,ROADMAP,DECISIONS,RISKS,REFERENCES,TESTING,DEVELOPMENT_STATE}.md`, `scripts/diagnostics/check_env.py`, `.agents/manifests/{tools.inventory.json,agent_infra.manifest.json}`, `coordination/{TASKS.md,HANDOFF.md,history/20261204_FUNC-000_phase0_baseline_antigravity.md}`

## Validaciones ejecutadas

1. `sdkmanager --sdk_root=E:\AndroidToolchain\sdk "ndk;27.0.12077973" "cmake;4.1.2" "platforms;android-36.1" "build-tools;36.1.0"` -> `SDK_INSTALL_EXIT=0`
2. `python scripts/diagnostics/check_env.py` -> `ARM64 native build ready: True`
3. `:app:testDebugUnitTest` en `E:\worktrees\minicpm-baseline-build\MiniCPM-V-demo-Android` -> `25/25 PASS` (`ExampleUnitTest` 1/1, `OcrTableTest` 17/17, `VisionSizeTest` 7/7)
4. `:app:assembleDebug` sin flags extra -> `:app:buildCMakeRelease[arm64-v8a]` compiló las 16 `.so` nativas, pero `:app:buildGgmlCpu_v86` se colgó en Windows (`cmake.exe` PID 14816 bloqueado en `ProcessBuilder.inheritIO()` de `app/build.gradle.kts:150`)
5. `:app:assembleDebug -x buildGgmlCpu_v86` -> `BUILD SUCCESSFUL` (`ASSEMBLE_EXIT=0`), APK `38.27 MB`
6. `aapt2 dump badging` + inspección ZIP `lib/arm64-v8a/*.so` + `llvm-readelf -l/-d` -> `com.tianchi.minicpmv` v2.6 (`versionCode 18`), `minSdk 24`, `targetSdk 36`, `arm64-v8a`, 18 `.so`, alineación `LOAD 0x4000` (16 KB) verificada
7. `python scripts/sync/sync_agent_infra.py --sync` + `--check` + `python scripts/validation/validate_all.py` (ejecutados en el cierre de Fase 0)

## Resultados

- **Base compilable y pruebas JVM**: **VALIDADO** (`25/25` unit tests, APK ARM64 `38.27 MB`, 16 KB ELF verificado, sin modificar código upstream).
- **Causa raíz de corte en segundo plano**: **IDENTIFICADA EN CÓDIGO** (`MainActivity.kt:773-776` `onStop()` cancela `generationJob`; corrutina en `lifecycleScope`; estado en Activity; sin FGS de inferencia; `onDestroy()` destruye el motor).
- **Motor `llama.cpp-omni@eefebf4e399a`**: **AUDITADO** — soporta nativamente `moe_slot_bank` (Memory Saver), `moe_expert_predictor`, `llama_set_moe_lookahead_prefetch_depth`, `llama_moe_experts_geometry_from_file`, `reasoning_budget_tokens`, `common_grammar` (JSON Schema/Tool Calling), `llama_set_abort_callback`, `llama_perf_context`, cuantización KV `type_k`/`type_v` y `flash_attn_type`; Vulkan/OpenCL están desactivados en `CMakeLists.txt:49-51` y QNN es solo stub/OCR ViT.
- **Validación física en Huawei P50 Pro**: **`PENDIENTE_HARDWARE_FISICO`** (ADB listo pero sin dispositivo conectado).

## Bloqueos

- **Validación en dispositivo físico (`BASE-001`)**: requiere conectar el **Huawei P50 Pro** con Depuración USB autorizada para instalar `E:\worktrees\minicpm-baseline-build\MiniCPM-V-demo-Android\app\build\outputs\apk\debug\app-debug.apk` y medir `docs/PERFORMANCE_BASELINE.md`.
- **No hay bloqueos técnicos de compilación** para iniciar Fase 1 (`FUNC-001`).

## Riesgos

- **R-01 (Crítico)**: `C:` tiene solo ~`5.38 GB` libres y el workspace principal está en OneDrive con espacios -> mantener compilaciones en worktrees de `E:\worktrees\` y `GRADLE_USER_HOME` en `E:\AndroidToolchain\gradle-cache`.
- **R-03 (Alto, confirmado)**: `app/build.gradle.kts:150` (`runCmd` con `ProcessBuilder.inheritIO()`) provoca deadlock en Windows durante `buildGgmlCpu_v86` -> corregir al abrir Fase 1.
- **R-04 (Crítico)**: Android upstream hoy corre `MiniCPM5-15B-A2.5B` en modo `Fastest` (`moeSlotBank = 0`, full `mmap`), arriesgando OOM/LMK en 8 GB RAM -> priorizar `Memory Saver` + `Expert Predictor` en Fase 1 (`ADR-009`).
- **R-10 (Alto)**: `llama_jni.cpp:1024-1038` (`unload()`) no nulifica punteros liberados (`g_model`, `g_context`, `g_sampler`).

## Trabajo pendiente

1. *(Recomendado antes o en paralelo con Fase 1)* Conectar Huawei P50 Pro vía ADB para instalar el APK base y capturar `BASE-001` (`docs/PERFORMANCE_BASELINE.md`).
2. *(Opcional)* Ejecutar smoke tests solo-lectura en Codex Desktop (`PREP-002`) y ZCode 4.0.0 (`PREP-003`).
3. Iniciar **Fase 1 (`FUNC-001`)** en `dev/minicpm-local-runtime`: centro de configuración avanzada + exposición real de parámetros `llama.cpp-omni`/LES + fix `unload()` + fix `buildGgmlCpu_v86` en Windows.

## Siguiente acción recomendada

Revisar el informe de Fase 0 y confirmar si deseas: (a) conectar el **Huawei P50 Pro** para instalar el APK base y capturar las métricas reales de `PERFORMANCE_BASELINE.md`, o (b) autorizar directamente el arranque de la **Fase 1 (`FUNC-001`)** sobre la rama `dev/minicpm-local-runtime`.
