# Protocolo de Pruebas y Validación — MiniCPM Local Runtime

Este documento concentra los comandos reproducibles y niveles de validación compartidos por **OpenAI Codex**, **Google Antigravity** y **GLM / Z.ai (ZCode)**.

---

## 1. Niveles de validación (sin confundir capas)

| Nivel | Qué demuestra | Qué NO demuestra | Estado actual (Fase 0) |
| :--- | :--- | :--- | :--- |
| **Nivel 0 — Infraestructura agéntica SSOT** | Validez de `AGENTS.md`, 11 `SKILL.md`, 10 roles, enlaces internos, hashes SHA-256 y paridad de adaptadores `.zcode/` y `.codex/`. | No valida código Android ni motor nativo. | **ACTIVO Y EJECUTABLE** |
| **Nivel 1 — Entorno y Git** | Disponibilidad de herramientas, espacio en disco, rama/worktrees, ausencia de deriva y detección ADB. | No compila APK ni ejecuta inferencia. | **ACTIVO Y EJECUTABLE** |
| **Nivel 2 — Pruebas unitarias JVM y contratos API** | Lógica Kotlin, parsers GGUF/config, colas, SSE, auth, controles negativos sin hardware físico. | No valida ABI ARM64, JNI ni LES en dispositivo. | `PENDIENTE_FASE_FUNCIONAL` |
| **Nivel 3 — Compilación nativa `arm64-v8a`** | Gradle + AGP + NDK `27.0.12077973` + CMake `4.1.2` + bibliotecas `.so` empaquetadas con páginas de 16 KB. | No valida ejecución funcional, RAM ni EMUI (Regla 9). | `BLOQUEADO_DEPENDENCIA` (faltan NDK/CMake y código upstream) |
| **Nivel 4 — Validación funcional y benchmarks en Huawei P50 Pro** | Carga real de `MiniCPM5-15B-A2.5B Q3_gud-LCO`, `tok/s`, TTFT, prefill, RAM máxima/sostenida, temperatura, segundo plano EMUI y calidad de razonamiento. | Es el nivel autoritativo final (Regla 10). | `PENDIENTE_HARDWARE_FISICO` |

---

## 2. Comandos reproducibles activos hoy (Fase 0)

Ejecutar desde la raíz del repositorio (válido en PowerShell y en shells POSIX/WSL con Python 3.11+):

```powershell
# 1. Validar infraestructura agéntica SSOT (AGENTS.md, 11 skills, roles, docs, adaptadores SHA-256)
python scripts/sync/sync_agent_infra.py --check

# 2. Regenerar adaptadores derivados (.zcode/skills, .zcode/agents, .codex/agents) y actualizar manifiesto
python scripts/sync/sync_agent_infra.py --sync

# 3. Inspeccionar entorno de desarrollo, Android SDK/NDK/JDK/Gradle/CMake/Ninja y disco
python scripts/diagnostics/check_env.py

# 4. Verificar estado de Git, worktrees, conflictos y coherencia con HANDOFF.md
python scripts/diagnostics/check_git_state.py

# 5. Consultar dispositivo ADB conectado (ABI, RAM, almacenamiento, batería/temperatura)
python scripts/diagnostics/check_adb_device.py

# 6. Ejecutar suite completa de validación de Fase 0 (incluye controles negativos de deriva)
python scripts/validation/validate_all.py
```

Wrappers PowerShell equivalentes disponibles: `scripts/sync/sync_agent_infra.ps1` y `scripts/diagnostics/check_env.ps1`.

---

## 3. Controles negativos obligatorios

- **Infraestructura agéntica**: `scripts/validation/validate_all.py` incluye un control negativo en memoria/directorio temporal aislado que introduce deriva deliberada en una copia y verifica que el validador devuelve error (`DRIFT`, código `2`) en lugar de falso `PASS`.
- **Fases funcionales futuras** (ver skills `local-api-engineering`, `model-lifecycle-management`, `runtime-testing-validation`):
  - Petición sin token o con token inválido -> HTTP `401`.
  - Petición concurrente por encima del límite de cola -> HTTP `429` o `503` sin corromper sesión activa.
  - Desconexión abrupta de cliente SSE -> cancelación nativa real y liberación de recurso.
  - Archivo GGUF/LCO corrupto o truncado -> fallo controlado sin crash nativo ni copia parcial huérfana.
  - Imagen enviada a modelo solo-texto (`MiniCPM5-15B-A2.5B`) -> error explícito, nunca respuesta inventada.

---

## 4. Plantilla de validación de API local (fases futuras)

Cuando exista el servidor HTTP local en fases posteriores (vía `adb forward tcp:8080 tcp:<PORT>` sin exponer Wi-Fi):

- **curl**: validar `/v1/models`, `/v1/chat/completions` (`stream: false` y `stream: true`), auth `401` y cancelación.
- **Python**: cliente reproducible con `urllib` / SDK oficial `openai` apuntando a `http://127.0.0.1:8080/v1`.
- **JavaScript / Node.js**: cliente reproducible con `fetch` + `ReadableStream` SSE y SDK `openai`.

---

## 5. Regla de registro de evidencias

Ninguna tarea se marca como `DONE` en `coordination/TASKS.md` sin anotar en `coordination/HANDOFF.md`: comando exacto ejecutado, código de salida, plataforma ejecutora, commit/referencia y alcance real de lo validado frente a lo pendiente.
