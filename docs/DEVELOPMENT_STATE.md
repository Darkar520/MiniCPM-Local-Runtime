# Estado de Desarrollo — MiniCPM Local Runtime

- **Fecha de corte**: 2026-12-04
- **Fase actual**: Fase 0 — Infraestructura agéntica unificada multiplataforma (**COMPLETADA**)
- **Rama activa**: `main`
- **Commit base de infraestructura**: `bccd938` (`chore(infra): establish unified multi-platform agentic infrastructure (Phase 0)`)
- **Desarrollo funcional de la app**: **NO INICIADO** (detenido a la espera del prompt maestro)

---

## 1. Resumen de estado técnico

| Área | Estado | Evidencia / Detalle |
| :--- | :--- | :--- |
| Repositorio Git local | Consolidado en `main` | Commit inicial `bccd938` (81 archivos, rama `main` explícita evitando `init.defaultbranch=RCICI-X`); `.gitattributes` con `eol=lf` para determinismo SHA-256 entre Windows y WSL2 |
| Contrato universal `AGENTS.md` | **Validado** | Raíz del proyecto, 21 reglas obligatorias, `11,903` bytes (< 20 KB recomendados, < 24 KB límite Antigravity, < 32 KiB Codex) |
| Biblioteca de 11 skills canónicas | **Validada** | `.agents/skills/<11 skills>/SKILL.md` conformes a `agentskills.io` |
| Roles agénticos universales | **Validados** | 10 roles en `.agents/roles/ROLES.json` independientes de proveedor |
| Adaptadores multiplataforma | **Configurados y sellados SHA-256** | Antigravity nativo (validado); Codex nativo + `.codex/agents/*.toml` (pendiente smoke test vivo); ZCode `.zcode/skills/` + `.zcode/agents/*.md` (pendiente smoke test vivo); 34 archivos derivados verificados |
| Documentación persistente (`docs/`) | **Validada** | 12 documentos modulares con cero enlaces locales rotos |
| Coordinación (`coordination/`) | **Activa** | `TASKS.md` (`PREP-001` cerrada), `HANDOFF.md` actualizado y copia archivada en `coordination/history/` |
| Scripts diagnóstico, sync y validación | **Validados (`7/7 PASS`)** | `sync_agent_infra.py` (`--sync` idempotente + `--check`), `check_env.py`, `check_git_state.py`, `check_adb_device.py` y `validate_all.py` (incluye 3 controles negativos aislados con `rc=2`) |
| Código upstream (`MiniCPM-V-Apps` + `llama.cpp-omni`) | **No clonado aún** (metadatos y `build.gradle.kts` auditados vía API) | Se incorporará tras el prompt maestro siguiendo ADR-002 |
| Compilación nativa ARM64 local | **Bloqueada por dependencias faltantes** | Faltan **Android NDK `27.0.12077973`** y **CMake `4.1.2`** en `E:\AndroidToolchain\sdk`, además de exportar `ANDROID_HOME` y `JAVA_HOME` |
| Dispositivo físico Huawei P50 Pro vía ADB | **No conectado durante la inspección** | `adb devices -l` devolvió lista vacía (`NO_DEVICE_CONNECTED`) |

---

## 2. Índice de conocimiento del proyecto (para carga selectiva)

Para minimizar consumo de tokens, consultar únicamente el archivo requerido por la tarea:

- **Reglas e invariantes**: `AGENTS.md`
- **Contexto, hardware y alcance**: `docs/PROJECT_CONTEXT.md`
- **Arquitectura real vs. propuesta**: `docs/ARCHITECTURE.md`
- **Fases y criterios de salida**: `docs/ROADMAP.md`
- **Decisiones arquitectónicas (ADRs)**: `docs/DECISIONS.md`
- **Capacidades verificadas vs. pendientes**: `docs/CAPABILITY_MATRIX.md`
- **Riesgos y mitigaciones**: `docs/RISKS.md`
- **Protocolos de prueba y comandos**: `docs/TESTING.md`
- **Línea base de rendimiento**: `docs/PERFORMANCE_BASELINE.md`
- **Repositorios, licencias y revisiones**: `docs/REFERENCES.md`
- **Protocolo multiagente (inicio, cierre, paralelo, revisión cruzada)**: `docs/AGENT_PROTOCOL.md`
- **Compatibilidad Codex / Antigravity / GLM y prompts de smoke test**: `docs/PLATFORM_COMPATIBILITY.md`
- **Tablero de tareas y última transferencia**: `coordination/TASKS.md`, `coordination/HANDOFF.md`
- **Inventario de herramientas y evaluación MCP**: `.agents/manifests/tools.inventory.json`, `.agents/manifests/mcp.logical.json`

---

## 3. Dependencias locales detectadas vs. faltantes

- **Disponibles**: Windows 11 x64 (`10.0.26200`), Git `2.51.0`, GitHub CLI `2.95.0`, Python `3.11.9`, Node `24.6.0` / npm `11.5.1`, Ninja `1.13.0`, `curl.exe 8.21.0`, PowerShell `5.1`, JDK Temurin `21.0.12.1+1` (`E:\Tools\jdk-21.0.12.1+1`, fuera de PATH), Android SDK (`E:\AndroidToolchain\sdk`: `cmdline-tools 19.0`, `platform-tools / adb 37.0.1`, `build-tools 35.0.0`, `platforms/android-36`, fuera de PATH), Gradle `8.13` (`E:\AndroidToolchain\gradle-8.13`), WSL2 Ubuntu (`cmake 4.2.3`, `ninja 1.13.2`, `clang 21.1.8`, `gcc 15.2.0`).
- **Faltantes / desajustes**:
  1. **Android NDK `27.0.12077973`** no instalado en `E:\AndroidToolchain\sdk\ndk\`.
  2. **CMake `4.1.2`** (requerido por `app/build.gradle.kts` upstream) no instalado en `E:\AndroidToolchain\sdk\cmake\` ni en Windows PATH.
  3. Variables de entorno `ANDROID_HOME`, `JAVA_HOME`, `GRADLE_USER_HOME` no definidas; Android Studio 2025.3 apunta a `C:\Users\irisp\AppData\Local\Android\Sdk` (inexistente).
  4. Unidad `C:` tiene solo **6.0 GB libres** frente a **251.66 GB libres en `E:`**.
  5. Divergencia de versiones en Codex: `codex-cli 0.27.0` global en npm vs `codex-cli 0.171.0-alpha.13.2` empaquetado en Codex Desktop `26.1120.6357.0`.
