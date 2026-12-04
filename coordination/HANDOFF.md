# Handoff Activo — MiniCPM Local Runtime

> Última transferencia técnica para continuidad inmediata entre **OpenAI Codex**, **Google Antigravity** y **GLM / Z.ai (ZCode)** sin depender de historiales conversacionales previos.

---

- **Identificador de tarea**: `PREP-001`
- **Plataforma que realizó el trabajo**: Google Antigravity (`Antigravity 2.34.0`)
- **Rama**: `main`
- **Commit base**: `(repositorio recién inicializado en main)`
- **Commit resultante**: `bccd938` (infraestructura completa, 81 archivos) + commit de cierre documental/LF en `main` (sin `git push`)
- **Objetivo de la tarea**: Construir y validar la infraestructura agéntica unificada multiplataforma (Single Source of Truth) y diagnosticar el entorno local antes de recibir el prompt maestro de **MiniCPM Local Runtime**.

## Modificaciones realizadas

- Inicializado repositorio Git local en `main` (evitando `init.defaultbranch=RCICI-X` del sistema) con `.gitignore` y `.gitattributes` (`eol=lf` para determinismo SHA-256 entre Windows y WSL2).
- Creado `AGENTS.md` universal en la raíz (`11,903` bytes) con las 21 reglas obligatorias y restricciones reales de hardware (`Huawei P50 Pro`, `Snapdragon 888`, `Adreno 660`, `8 GB RAM`, `Android 12/EMUI`, `MiniCPM5-15B-A2.5B Q3_gud-LCO`).
- Creadas las 11 skills canónicas en `.agents/skills/` conforme al estándar `agentskills.io`.
- Definidos los 10 roles universales en `.agents/roles/ROLES.json`, guías de adaptadores en `.agents/adapters/` y manifiestos `tools.inventory.json`, `mcp.logical.json` y `agent_infra.manifest.json`.
- Generados y sellados por SHA-256 los 34 archivos derivados en `.zcode/{skills,agents}/` y `.codex/agents/` mediante `scripts/sync/sync_agent_infra.py --sync`.
- Redactados los 12 documentos persistentes en `docs/`, el protocolo de benchmark en `benchmarks/protocols/benchmark_protocol.v1.md`, estructura `tests/` y coordinación (`TASKS.md`, `HANDOFF.md`, `history/`).
- Implementados scripts portables (Python 3 stdlib + wrappers PowerShell) de sincronización, diagnóstico de entorno/Git/ADB y validación integral con 3 controles negativos aislados.

## Archivos afectados

- `AGENTS.md`, `.gitignore`, `.gitattributes`
- `.agents/skills/<11 skills>/SKILL.md`
- `.agents/roles/{ROLES.json,README.md}`
- `.agents/adapters/{codex,antigravity,glm-zcode}/ADAPTER.md`
- `.agents/manifests/{tools.inventory.json,mcp.logical.json,agent_infra.manifest.json}`
- `.zcode/{README.md,skills/*,agents/*}`, `.codex/{README.md,agents/*}` *(generados automáticamente)*
- `docs/*.md` (12 documentos)
- `coordination/{TASKS.md,HANDOFF.md,history/README.md,history/20261204_PREP-001_antigravity.md}`
- `benchmarks/{protocols/benchmark_protocol.v1.md,results/README.md}`
- `tests/{integration/README.md,fixtures/README.md}`
- `scripts/sync/{sync_agent_infra.py,sync_agent_infra.ps1}`
- `scripts/diagnostics/{check_env.py,check_env.ps1,check_git_state.py,check_adb_device.py}`
- `scripts/validation/validate_all.py`

## Validaciones ejecutadas

1. `python scripts/sync/sync_agent_infra.py --sync` (2 corridas consecutivas para idempotencia)
2. `python scripts/sync/sync_agent_infra.py --check`
3. `powershell -NoProfile -ExecutionPolicy Bypass -File scripts\sync\sync_agent_infra.ps1 -Check`
4. `powershell -NoProfile -ExecutionPolicy Bypass -File scripts\diagnostics\check_env.ps1`
5. `python scripts/diagnostics/check_git_state.py`
6. `python scripts/diagnostics/check_adb_device.py`
7. `python scripts/validation/validate_all.py` (1 validación positiva SSOT + 3 controles negativos aislados en directorio temporal + 3 verificaciones JSON de diagnósticos)

## Resultados

- `sync_agent_infra.py --sync` (x2): `EXIT=0` (`SYNC OK: 11 skills canónicas, 10 roles, 34 archivos derivados generados y sellados`).
- `sync_agent_infra.py --check` (Python y wrapper PowerShell): `EXIT=0`, `STATUS: PASS`, `AGENTS.md: 11903 bytes`, cero errores y cero deriva.
- `validate_all.py`: `EXIT=0`, **`PASS (7/7)`**:
  - `ssot_check_real_repo`: `PASS (rc=0)`
  - `neg_control_derived_drift_detected`: `PASS (rc=2)`
  - `neg_control_skill_name_mismatch_detected`: `PASS (rc=2)`
  - `neg_control_broken_link_detected`: `PASS (rc=2)`
  - `diag_check_env_json`, `diag_check_git_state_json`, `diag_check_adb_device_json`: `PASS (rc=0)`
- `check_env.ps1`: `EXIT=0`; detectó Windows 11 x64, 9.94 GB RAM, 8 CPUs, `C:` 6.0 GB libres / `E:` 251.66 GB libres, JDK 21 (`E:\Tools\jdk-21.0.12.1+1`), Android SDK (`E:\AndroidToolchain\sdk`, `android-36`, `build-tools 35.0.0`, `adb 37.0.1`), `arm64_native_build_ready=False` (faltan `Android NDK 27.0.12077973` y `SDK CMake 4.1.2`), Antigravity (`2.34.0` / `agy 1.3.4`), Codex (`npm 0.27.0` + Desktop `0.171.0-alpha.13.2`), ZCode (`4.0.0`) y OpenCode (`1.18.30`).
- `check_adb_device.py`: `EXIT=0`, `NO_DEVICE_CONNECTED` (ADB listo en `E:\AndroidToolchain\sdk\platform-tools\adb.exe`).

## Bloqueos

- **Para Fase 1 (no bloquean Fase 0)**:
  1. Faltan **Android NDK `27.0.12077973`** y **CMake `4.1.2`** en `E:\AndroidToolchain\sdk`.
  2. `ANDROID_HOME` y `JAVA_HOME` sin exportar; Android Studio apunta a `C:\Users\irisp\AppData\Local\Android\Sdk` (inexistente).
  3. Dispositivo físico **Huawei P50 Pro** no conectado por USB/ADB durante esta sesión.
- **Desarrollo funcional**: detenido expresamente hasta recibir el **prompt maestro**.

## Riesgos

- **R-01 (Crítico)**: `C:` con solo 6.0 GB libres y workspace actual dentro de OneDrive con espacios (`MiniCPM Local Runtime`); ver `docs/RISKS.md` y ADR-007.
- **R-03 (Alto)**: Discrepancia upstream (`README.md` cita CMake `3.22.1`, `app/build.gradle.kts` exige `4.1.2`) y posible fallo en Windows de la tarea `buildGgmlCpu_v86`.
- **R-10 (Medio)**: `codex-cli 0.27.0` (npm) desactualizado frente a Codex Desktop (`codex-cli 0.171.0-alpha.13.2`).

## Trabajo pendiente

1. Ejecutar `PREP-002` (smoke test solo-lectura en **OpenAI Codex Desktop `26.1120+`**) y `PREP-003` (smoke test solo-lectura en **ZCode 4.0.0 / GLM**) usando los prompts en `docs/PLATFORM_COMPATIBILITY.md`.
2. Con autorización del usuario, ejecutar `ENV-001` (instalar NDK `27.0.12077973` y CMake `4.1.2` en `E:\AndroidToolchain\sdk` y evaluar mover/clonar el proyecto a `E:` fuera de OneDrive antes de compilaciones nativas).
3. Recibir el **prompt maestro** de **MiniCPM Local Runtime** para iniciar `FUNC-000`.

## Siguiente acción recomendada

Ejecutar los dos prompts de comprobación solo-lectura de `docs/PLATFORM_COMPATIBILITY.md` desde **Codex Desktop** y **ZCode 4.0.0** para validar el descubrimiento real en las tres plataformas y, a continuación, entregar el **prompt maestro** de la aplicación.
