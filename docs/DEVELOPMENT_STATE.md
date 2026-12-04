# Estado de Desarrollo — MiniCPM Local Runtime

- **Fecha de corte**: 2026-12-04
- **Fase actual**: **Fase 0 — Auditoría y Baseline COMPLETADA** (listas para iniciar Fase 1 tras revisión del usuario)
- **Rama activa**: `dev/minicpm-local-runtime` (creada desde `main` tras integrar `upstream-baseline-a7e37b7`)
- **Commits de referencia clave**:
  - Infraestructura preparatoria SSOT: `bccd938`, `07eff17` (tag `pre-upstream-import`)
  - Integración upstream `OpenBMB/MiniCPM-V-Apps@a7e37b7f4d0e`: `95d8ca8` (tag `upstream-baseline-a7e37b7`)
  - Submódulo `tc-mb/llama.cpp-omni` pineado: `eefebf4e399a3cc99119cb097d6f4c9e8f329365` (`minicpm5moe : add trained expert predictor for lookahead prefetch (#163)`)
- **Cambios funcionales sobre el código upstream**: **NINGUNO TODAVÍA** (base reproducible 100 % original validada)

---

## 1. Resumen de estado técnico

| Área | Estado | Evidencia / Detalle |
| :--- | :--- | :--- |
| Infraestructura agéntica SSOT | **Validada** | `AGENTS.md` (`11,903` bytes), 11 skills canónicas, 10 roles, 34 derivados sellados SHA-256 (`sync_agent_infra.py --check`: `PASS`) |
| Integración upstream (`MiniCPM-V-Apps` + `llama.cpp-omni`) | **Completada** | Commit `95d8ca8` en `main`, submódulo `eefebf4e399a` shallow/single-branch, `AGENTS.md` upstream archivado en `docs/upstream/UPSTREAM_MINICPM_V_APPS_AGENTS.md` |
| Auditoría de arquitectura Android, JNI y motor | **Completada** | Mapa real en `docs/ARCHITECTURE.md`, inventario real de capacidades en `docs/CAPABILITY_MATRIX.md`, plan basado en código en `docs/ROADMAP.md`, ADRs `ADR-008` y `ADR-009` |
| Toolchain nativa ARM64 en `E:\AndroidToolchain\sdk` | **Lista (`arm64_native_build_ready=True`)** | Instalados `ndk;27.0.12077973`, `cmake;4.1.2`, `platforms;android-36.1`, `build-tools;36.1.0` en `E:` (245 GB libres) |
| Pruebas unitarias JVM upstream (`:app:testDebugUnitTest`) | **Validado (`25/25 PASS`)** | `ExampleUnitTest` (1/1), `OcrTableTest` (17/17), `VisionSizeTest` (7/7), 0 fallos/errores |
| Compilación base ARM64 sin modificar (`:app:assembleDebug`) | **Validada (`BUILD SUCCESSFUL`)** | APK `38.27 MB` (`com.tianchi.minicpmv` v2.6 / `versionCode 18`, `arm64-v8a`, 18 `.so`, alineación ELF `0x4000` / 16 KB verificada) en worktree aislado `E:\worktrees\minicpm-baseline-build` con `-x buildGgmlCpu_v86` por deadlock Windows `ProcessBuilder.inheritIO()` en `app/build.gradle.kts:150` |
| Validación funcional y benchmarks en Huawei P50 Pro | **`PENDIENTE_HARDWARE_FISICO`** | Ningún dispositivo conectado por ADB durante esta sesión; la compilación verde no equivale a validación funcional (Reglas 9 y 10) |
| Smoke tests vivos en Codex Desktop y ZCode 4.0.0 | **`PENDIENTE_VALIDACION`** | Prompts listos en `docs/PLATFORM_COMPATIBILITY.md` (`PREP-002`, `PREP-003`) |

---

## 2. Índice de conocimiento del proyecto (para carga selectiva)

- **Reglas e invariantes**: `AGENTS.md`
- **Contexto y hardware objetivo**: `docs/PROJECT_CONTEXT.md`
- **Mapa técnico real (Android, JNI, LES, background, HTTP server) y arquitectura objetivo**: `docs/ARCHITECTURE.md`
- **Inventario real de capacidades del motor `llama.cpp-omni@eefebf4e399a`**: `docs/CAPABILITY_MATRIX.md`
- **Plan de implementación basado en código (Fases 0–7)**: `docs/ROADMAP.md`
- **Decisiones arquitectónicas (`ADR-001` a `ADR-009`)**: `docs/DECISIONS.md`
- **Riesgos reales y mitigaciones (`R-01` a `R-12`)**: `docs/RISKS.md`
- **Comandos de compilación base y pruebas**: `docs/TESTING.md`
- **Línea base de rendimiento (pendiente hardware físico)**: `docs/PERFORMANCE_BASELINE.md`
- **Repositorios, licencias y revisiones**: `docs/REFERENCES.md`
- **Protocolo multiagente y compatibilidad**: `docs/AGENT_PROTOCOL.md`, `docs/PLATFORM_COMPATIBILITY.md`
- **Tablero de tareas y última transferencia**: `coordination/TASKS.md`, `coordination/HANDOFF.md`

---

## 3. Worktree aislado de compilación base

- Ubicación: `E:\worktrees\minicpm-baseline-build` (detached HEAD `95d8ca8` = `upstream-baseline-a7e37b7`, sin espacios ni OneDrive, sobre unidad `E:` con ~245 GB libres).
- Artefacto APK base listo para prueba en dispositivo físico vía `adb install`:
  `E:\worktrees\minicpm-baseline-build\MiniCPM-V-demo-Android\app\build\outputs\apk\debug\app-debug.apk` (`38.27 MB`).
- Nota de disco en host: unidad `C:` dispone de ~`5.38 GB` libres; mantener siempre `GRADLE_USER_HOME=E:\AndroidToolchain\gradle-cache`, `ANDROID_HOME=E:\AndroidToolchain\sdk` y compilaciones pesadas en `E:\worktrees\`.
