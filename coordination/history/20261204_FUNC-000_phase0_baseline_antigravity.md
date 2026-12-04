# Handoff Archivado — `FUNC-000` / Fase 0 Auditoría y Baseline (Google Antigravity, 2026-12-04)

- **Identificador**: `FUNC-000` (Fase 0 — Auditoría y baseline del prompt maestro)
- **Plataforma**: Google Antigravity (`Antigravity 2.34.0`)
- **Rama**: `main` (`95d8ca8`, tag `upstream-baseline-a7e37b7`) -> `dev/minicpm-local-runtime`
- **Upstream**: `OpenBMB/MiniCPM-V-Apps@a7e37b7f4d0e` + submódulo `tc-mb/llama.cpp-omni@eefebf4e399a3cc99119cb097d6f4c9e8f329365`
- **Compilación base sin modificaciones**: `:app:testDebugUnitTest` (`25/25 PASS`) y `:app:assembleDebug -x buildGgmlCpu_v86` (`BUILD SUCCESSFUL`, APK `38.27 MB`, `arm64-v8a`, 18 `.so`, ELF `0x4000` 16 KB verificado) en `E:\worktrees\minicpm-baseline-build`.
- **Bloqueo Windows documentado**: `buildGgmlCpu_v86` (`app/build.gradle.kts:150`) sufre deadlock por `ProcessBuilder.inheritIO()`.
- **Pendiente hardware físico**: validación funcional y baseline de rendimiento en Huawei P50 Pro (`BASE-001`).
