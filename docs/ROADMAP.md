# Hoja de Ruta — MiniCPM Local Runtime

> **Nota**: Solo la **Fase 0** está activa. Las Fases 1–6 constituyen una estructura preliminar sujeta a ajuste exacto cuando el usuario entregue el **prompt maestro** de la aplicación.

---

## Fase 0 — Infraestructura agéntica unificada y preparación de entorno *(ACTIVA)*

- **Objetivo**: Establecer fuente única de verdad (`AGENTS.md`, 11 skills canónicas, 10 roles universales, documentación persistente, coordinación, adaptadores verificados y scripts reproducibles) interoperable entre Codex, Antigravity y GLM/ZCode.
- **Criterios de aceptación**:
  - `AGENTS.md` válido (< 20 KB) con las 21 reglas obligatorias.
  - 11 skills canónicas en `.agents/skills/` conformes al estándar `agentskills.io`.
  - Sincronizador `scripts/sync/sync_agent_infra.py --check` devuelve `PASS` (exit code `0`) con hashes SHA-256 verificados y cero deriva en `.zcode/` y `.codex/`.
  - Scripts de diagnóstico (`check_env.py`, `check_git_state.py`, `check_adb_device.py`) ejecutables y probados sin cambios destructivos.
  - Matriz de compatibilidad honesta separando `Configurado`, `Detectado`, `Validado`, `Pendiente de validación` y `No soportado`.
  - Estado consolidado en Git local (`main`), árbol limpio, sin push no autorizado.

---

## Fase 1 — Recepción del prompt maestro, remediación de toolchain e incorporación upstream *(PENDIENTE)*

- **Objetivo**: Alinear requisitos definitivos del prompt maestro, completar dependencias nativas faltantes (NDK `27.0.12077973`, CMake `4.1.2` en `E:\AndroidToolchain\sdk`, evaluar ubicación de trabajo en `E:` fuera de OneDrive) e incorporar `OpenBMB/MiniCPM-V-Apps` + submódulo `tc-mb/llama.cpp-omni` según ADR-002.
- **Criterios de aceptación**:
  - Compilación reproducible `:app:assembleDebug` (`arm64-v8a`) verificada localmente sin alterar `llama.cpp-omni`/LES.
  - Captura de línea base real en Huawei P50 Pro (`docs/PERFORMANCE_BASELINE.md`) con `MiniCPM5-15B-A2.5B Q3_gud-LCO`.

---

## Fase 2 — Arquitectura modular de runtime y ejecución en segundo plano *(PENDIENTE)*

- **Objetivo**: Desacoplar el ciclo de vida del motor nativo hacia un `RuntimeService` (Foreground + Bound), gestión segura de Wake Locks, recuperación de sesiones y configuración avanzada verificada de extremo a extremo.
- **Criterios de aceptación**:
  - Cada parámetro expuesto demuestra efecto real en `llama.cpp-omni`.
  - Inferencia estable en segundo plano y con pantalla apagada bajo Android 12/EMUI en Huawei P50 Pro sin regresión de RAM ni `tok/s`.

---

## Fase 3 — Gestión de ciclo de vida de modelos sin duplicación *(PENDIENTE)*

- **Objetivo**: Importación GGUF/LCO sin copias redundantes, descargas reanudables con verificación SHA-256, lector de metadatos, descarga limpia de memoria y enrutamiento por capacidades.
- **Criterios de aceptación**:
  - Cero duplicación innecesaria de archivos de ~6.8 GB; ciclo `load -> infer -> unload -> load` estable sin fugas de memoria.

---

## Fase 4 — Servidor API local universal e interoperabilidad *(PENDIENTE)*

- **Objetivo**: Servidor HTTP embebido (`127.0.0.1` + autenticación Bearer por defecto), compatibilidad OpenAI API (`/v1/models`, `/v1/chat/completions` con SSE, y `/v1/responses` si viable), colas, cancelación inmediata e integración verificada con TokForge y SDKs externos.
- **Criterios de aceptación**:
  - Suite de pruebas reproducibles verdes con `curl`, Python y JavaScript/Node.js, más revisión cruzada de seguridad (`architecture-security-review`) aprobada.

---

## Fase 5 — Optimización adaptativa, arquitectura multimodal modular y capacidades agénticas *(PENDIENTE)*

- **Objetivo**: Perfiles térmicos/memoria basados en mediciones reales en Snapdragon 888, modularidad multimodal (VPM/APM/OCR/TTS cuando el modelo lo soporte) y soporte agéntico/tool calling verificable.
- **Criterios de aceptación**:
  - Toda optimización respaldada por comparaciones A/B en Huawei P50 Pro sin reducción silenciosa de precisión ni regresiones frente a baseline.
