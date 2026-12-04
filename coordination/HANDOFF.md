# Handoff Activo — MiniCPM Local Runtime

> Última transferencia técnica para continuidad inmediata entre **OpenAI Codex**, **Google Antigravity** y **GLM / Z.ai (ZCode)** sin depender de historiales conversacionales previos.

---

- **Identificador de tarea**: `PREP-001`
- **Plataforma que realizó el trabajo**: Google Antigravity (`Antigravity 2.34.0`)
- **Rama**: `main`
- **Commit base**: `(repositorio recién inicializado en main)`
- **Commit resultante**: `PENDIENTE_CONSOLIDACION` *(se actualizará inmediatamente tras ejecutar `validate_all.py` y el commit consolidado de Fase 0)*
- **Objetivo de la tarea**: Construir y validar la infraestructura agéntica unificada multiplataforma (Single Source of Truth) y diagnosticar el entorno local antes de recibir el prompt maestro de **MiniCPM Local Runtime**.

## Modificaciones realizadas

- Inicializado repositorio Git local en `main` (evitando el valor global `init.defaultbranch=RCICI-X`) con `.gitignore` adaptado a modelos GGUF/LCO, secretos y artefactos Android/NDK.
- Creado `AGENTS.md` universal en la raíz (< 20 KB) con las 21 reglas obligatorias y restricciones reales de hardware (`Huawei P50 Pro`, `Snapdragon 888`, `Adreno 660`, `8 GB RAM`, `Android 12/EMUI`, `MiniCPM5-15B-A2.5B Q3_gud-LCO`).
- Creadas las 11 skills canónicas en `.agents/skills/` conforme al estándar `agentskills.io`.
- Definidos los 10 roles universales en `.agents/roles/ROLES.json` independientes de proveedor, las guías de adaptadores en `.agents/adapters/` y los manifiestos de herramientas y evaluación MCP en `.agents/manifests/`.
- Redactados los 12 documentos de memoria persistente en `docs/`, protocolos de benchmark en `benchmarks/protocols/`, estructura `tests/` y archivos de coordinación en `coordination/`.
- *(En curso)* Implementación y validación de scripts portables en `scripts/{diagnostics,validation,sync}/`, generación sellada SHA-256 de `.zcode/{skills,agents}/` y `.codex/agents/`, y consolidación final en Git.

## Archivos afectados

- `AGENTS.md`, `.gitignore`
- `.agents/skills/<11 skills>/SKILL.md`
- `.agents/roles/{ROLES.json,README.md}`
- `.agents/adapters/{codex,antigravity,glm-zcode}/ADAPTER.md`
- `.agents/manifests/{tools.inventory.json,mcp.logical.json,agent_infra.manifest.json}`
- `.zcode/{skills,agents}/*`, `.codex/agents/*` *(generados por `sync_agent_infra.py --sync`)*
- `docs/*.md` (12 documentos)
- `coordination/{TASKS.md,HANDOFF.md,history/README.md}`
- `benchmarks/{protocols/benchmark_protocol.v1.md,results/README.md}`
- `tests/{integration/README.md,fixtures/README.md}`
- `scripts/{diagnostics,validation,sync}/*`

## Validaciones ejecutadas

*(Pendiente de completar tras implementar y ejecutar la suite de scripts en Step 7–8.)*

## Resultados

*(Pendiente de completar tras Step 7–8.)*

## Bloqueos

- **Bloqueos para compilación nativa ARM64 (Fase 1, no bloquean Fase 0)**:
  1. Faltan **Android NDK `27.0.12077973`** y **CMake `4.1.2`** en `E:\AndroidToolchain\sdk`.
  2. Variables de entorno `ANDROID_HOME` y `JAVA_HOME` no exportadas; Android Studio apunta a `C:\Users\irisp\AppData\Local\Android\Sdk` (inexistente).
  3. Dispositivo físico **Huawei P50 Pro** no conectado por ADB durante esta inspección.
- **Desarrollo funcional**: detenido deliberadamente hasta recibir el **prompt maestro**.

## Riesgos

- Unidad `C:` con solo **6.02 GB libres** y workspace dentro de **OneDrive** con espacios en la ruta (`MiniCPM Local Runtime`); ver `docs/RISKS.md` (R-01) y `docs/DECISIONS.md` (ADR-007).
- Divergencia entre `codex-cli 0.27.0` global (npm) y Codex Desktop `26.1120.6357.0` (`codex-cli 0.171.0-alpha.13.2`); ver R-10.
- Discrepancia upstream en `OpenBMB/MiniCPM-V-Apps`: `README.md` cita CMake `3.22.1`, pero `app/build.gradle.kts` exige `4.1.2` y `buildGgmlCpu_v86` puede fallar en Windows sin `.exe`/`-G Ninja`; ver R-03.

## Trabajo pendiente

1. Ejecutar smoke tests de solo lectura desde **OpenAI Codex Desktop** (`PREP-002`) y **ZCode 4.0.0 / GLM** (`PREP-003`) usando los prompts en `docs/PLATFORM_COMPATIBILITY.md`.
2. Cuando el usuario lo autorice, completar `ENV-001` (NDK `27.0.12077973`, CMake `4.1.2` en `E:\AndroidToolchain\sdk` y evaluar ruta de trabajo en `E:` fuera de OneDrive).
3. Recibir el **prompt maestro** para iniciar Fase 1 (`FUNC-000`).

## Siguiente acción recomendada

Ejecutar los prompts de comprobación solo-lectura de `docs/PLATFORM_COMPATIBILITY.md` en **Codex Desktop** y **ZCode 4.0.0** para pasar su compatibilidad de `Configurado / Pendiente de validación` a `Validado`, y posteriormente entregar el **prompt maestro** de **MiniCPM Local Runtime**.
