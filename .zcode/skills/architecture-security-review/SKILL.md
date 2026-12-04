---
name: architecture-security-review
description: >-
  Especialización en revisión arquitectónica y de seguridad independiente:
  arquitectura modular, contratos entre capas, concurrencia, seguridad de API local,
  permisos Android, gestión de secretos, seguridad de dependencias, análisis de
  riesgos, compatibilidad upstream y prevención de regresiones. Usar al auditar
  diseños, revisar diffs críticos o ejecutar revisión cruzada entre modelos.
compatibility: >-
  Portable entre Codex, Antigravity y GLM/ZCode. Diseñada para auditorías
  independientes sin sesgo hacia el agente que escribió la implementación.
metadata:
  project: minicpm-local-runtime
  version: "1.0.0"
  canonical_source: .agents/skills/architecture-security-review/SKILL.md
---

# Architecture & Security Review

## Propósito técnico

Ejecutar auditorías arquitectónicas, de seguridad y de prevención de regresiones de forma sistemática e independiente de la plataforma que implementó los cambios, protegiendo la modularidad del runtime, la seguridad del dispositivo y la compatibilidad con `OpenBMB/MiniCPM-V-Apps` y `tc-mb/llama.cpp-omni`.

## Alcance y especialización

- **Arquitectura modular y contratos**: separación estricta entre UI Android, capa de dominio/sesiones, `RuntimeService`, servidor HTTP local, gestor de modelos y puente nativo JNI/`llama.cpp-omni`.
- **Gestión de dependencias**: justificación técnica obligatoria, licencias compatibles (MIT/Apache-2.0), pinning de versiones, huella en APK/RAM y superficie de ataque.
- **Concurrencia**: condiciones de carrera entre UI, servidor HTTP, cancelaciones, `RuntimeService` y hilos C++/JNI; deadlocks y ciclo de vida de punteros nativos.
- **Seguridad de API local**: enlace `127.0.0.1` por defecto, autenticación Bearer, validación estricta de entradas, límites de tamaño/tasa/cola, cabeceras seguras (sin CORS `*` abierto por defecto en modo LAN), prevención de SSRF/path traversal al seleccionar modelos.
- **Permisos Android y privacidad**: principio de mínimo privilegio en `AndroidManifest.xml`, Scoped Storage sin solicitar `MANAGE_EXTERNAL_STORAGE` injustificado, ausencia de telemetría oculta.
- **Gestión de secretos**: prevención de API keys, tokens, keystores o rutas privadas en código, logs, commits o artefactos de diagnóstico.
- **Compatibilidad upstream y prevención de regresiones**: minimizar diffs invasivos sobre archivos upstream de `MiniCPM-V-Apps` y `llama.cpp-omni` para mantener viables futuras actualizaciones.

## Procedimiento de trabajo

1. **Establecer alcance de auditoría desde Git (no desde resúmenes conversacionales)**:
   - Inspeccionar `git diff`, `git log`, archivos afectados, `docs/ARCHITECTURE.md`, `docs/DECISIONS.md` y `docs/RISKS.md`.
2. **Ejecutar checklist de arquitectura y contratos**:
   - ¿El cambio respeta la frontera entre módulos o acopla UI/API directamente a detalles internos de JNI?
   - ¿Todo parámetro nuevo tiene trazabilidad completa hasta su efecto real (Regla 5)?
   - ¿Se respeta el presupuesto de 8 GB RAM y la protección de LES/MoE (Reglas 1, 2, 6, 7)?
3. **Ejecutar checklist de seguridad y privacidad**:
   - Buscar exposición accidental en `0.0.0.0`, ausencia de auth, CORS permisivo, traversal de rutas (`../`) en nombres de modelos, ejecución de scripts externos no auditados o fugas de secretos/prompts en `logcat`/archivos.
   - Revisar cambios en `AndroidManifest.xml`, permisos, `exported="true"` en componentes Android (`Service`, `Receiver`, `Activity`, `Provider`) y dependencias en `libs.versions.toml` / `build.gradle.kts`.
4. **Verificar evidencia real y controles negativos**:
   - Contrastar toda afirmación de "probado" con comandos y resultados reproducibles. Si falta prueba real en hardware o control negativo, marcarlo explícitamente como hallazgo abierto.
5. **Emitir dictamen estructurado sin reescrituras unilaterales**:
   - Clasificar hallazgos por severidad (`CRÍTICO`, `ALTO`, `MEDIO`, `BAJO`) con archivo/línea exacta, impacto concreto y remediación recomendada.
   - No sobrescribir masivamente el trabajo del agente autor sin coordinación explícita (ver `docs/AGENT_PROTOCOL.md`).

## Restricciones

- **Regla 14**: el revisor no modifica unilateralmente componentes extensos implementados por otro agente sin coordinación previa.
- **Regla 15, 16, 17**: tolerancia cero con exposición automática de red, secretos versionados/loggeados o ejecución ciega de scripts externos.
- **Regla 19**: no descartar ADRs existentes sin documentar el contexto y alternativa superior.
- El consenso entre dos modelos jamás sustituye evidencia de código, pruebas o medición.

## Estrategias de diagnóstico

- **Escaneo rápido de riesgos en diff**:
  - Revisar `git diff` buscando `0.0.0.0`, `exported="true"`, `TrustAll`, `HostnameVerifier`, `Runtime.getRuntime().exec`, `MODE_WORLD_`, tokens/keys hardcodeados, `System.exit`, `mlock`, copias de archivos `.gguf` y cambios no justificados en `llama.cpp-omni/`.
- **Auditoría de deriva de configuración agéntica**:
  - Ejecutar `python scripts/sync/sync_agent_infra.py --check` y `python scripts/diagnostics/check_git_state.py`.

## Criterios de aceptación

- Dictamen documentado con severidades, evidencia de archivo/línea, pruebas verificadas y estado (`APROBADO`, `APROBADO_CON_OBSERVACIONES`, `BLOQUEADO`).
- Todos los hallazgos `CRÍTICO` y `ALTO` tienen remediación verificada antes de consolidar en `main`.
- Riesgos nuevos o mitigados actualizados en `docs/RISKS.md` y decisiones en `docs/DECISIONS.md`.

## Referencias oficiales y del proyecto

- [Android Security Best Practices](https://developer.android.com/privacy-and-security/security-tips)
- [OWASP Mobile Application Security (MASVS)](https://mas.owasp.org/MASVS/)
- `AGENTS.md`, `docs/ARCHITECTURE.md`, `docs/RISKS.md`, `docs/DECISIONS.md`, `docs/AGENT_PROTOCOL.md`
