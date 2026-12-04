---
name: project-knowledge-management
description: >-
  Especialización en gestión de memoria técnica persistente, registro de decisiones
  (DECISIONS.md), matriz de capacidades (CAPABILITY_MATRIX.md), context engineering,
  indexación modular de documentación, trazabilidad de evidencias vinculadas a commits,
  eliminación de redundancias y detección de documentación desactualizada. Usar al
  actualizar docs/, registrar ADRs o auditar coherencia código-documentación.
compatibility: >-
  Portable entre Codex, Antigravity y GLM/ZCode. Sin bases vectoriales ni RAG
  innecesarios; prioriza Markdown/JSON estructurados, índices compactos y verificación SHA-256.
metadata:
  project: minicpm-local-runtime
  version: "1.0.0"
  canonical_source: .agents/skills/project-knowledge-management/SKILL.md
---

# Project Knowledge Management & Context Engineering

## Propósito técnico

Mantener una memoria técnica persistente, modular, concisa y trazable al código real para que Codex, Antigravity y GLM compartan exactamente el mismo estado del proyecto con el menor consumo posible de ventana de contexto y sin contradicciones entre documentos.

## Alcance y especialización

- **Memoria técnica persistente**: gobierno de `docs/` (`PROJECT_CONTEXT.md`, `ARCHITECTURE.md`, `DEVELOPMENT_STATE.md`, `ROADMAP.md`, `DECISIONS.md`, `CAPABILITY_MATRIX.md`, `RISKS.md`, `TESTING.md`, `PERFORMANCE_BASELINE.md`, `REFERENCES.md`, `AGENT_PROTOCOL.md`, `PLATFORM_COMPATIBILITY.md`).
- **Registro de decisiones (ADRs)** en `docs/DECISIONS.md`: contexto, decisión, alternativas descartadas, consecuencias y estado (`PROPUESTA`, `ACEPTADA`, `REEMPLAZADA`).
- **Inventario de capacidades** en `docs/CAPABILITY_MATRIX.md`: separación estricta entre `DISPONIBLE_UPSTREAM`, `IMPLEMENTADO`, `VERIFICADO_LOCAL`, `VERIFICADO_HARDWARE`, `PENDIENTE`, `NO_SOPORTADO`.
- **Context engineering**: mantener `AGENTS.md` compacto (< 20 KB), activar skills bajo demanda, evitar logs masivos en documentación permanente y referenciar evidencia por ruta y commit SHA.
- **Indexación y trazabilidad**: mantener `.agents/manifests/agent_infra.manifest.json` y el mapa de conocimiento en `docs/DEVELOPMENT_STATE.md` sin duplicar contenido entre archivos.
- **Detección de desactualización**: contrastar afirmaciones documentales frente a archivos reales del repositorio y salidas de `sync_agent_infra.py --check`.

## Procedimiento de trabajo

1. **Aplicar la regla de responsabilidad única documental**:
   - Antes de escribir información nueva, ubicar el documento canónico que le corresponde (no copiar el mismo texto en `AGENTS.md`, `ARCHITECTURE.md` y `HANDOFF.md`).
   - En los demás documentos, enlazar al archivo canónico en lugar de duplicar párrafos.
2. **Registrar evidencias vinculadas a hechos verificables**:
   - Toda entrada de estado o capacidad debe incluir fecha, commit SHA (o estado `pre-commit` si aún no se consolidó), herramienta/plataforma y distinción entre `configurado`, `detectado`, `validado`, `pendiente` o `no soportado`.
   - Marcar explícitamente como `DESCONOCIDO` o `PENDIENTE` cualquier dato no observado directamente (Regla 8).
3. **Registrar ADRs ante decisiones no triviales**:
   - Añadir una nueva entrada en `docs/DECISIONS.md` siempre que se elija arquitectura, servidor HTTP, estrategia de almacenamiento GGUF, versión de NDK/CMake, política de adaptadores o integración upstream.
4. **Podar redundancias y evitar sobrecarga de contexto**:
   - Nunca pegar logs largos de Gradle, CMake o `logcat` dentro de `docs/` o `HANDOFF.md`; resumir causas/métricas y almacenar artefactos crudos en `benchmarks/results/` (o temporales ignorados por Git).
   - Mantener los archivos de documentación escaneables con tablas y listas concisas.
5. **Auditar coherencia**:
   - Ejecutar `python scripts/sync/sync_agent_infra.py --check` para comprobar enlaces locales rotos, presencia de documentos requeridos y vigencia del manifiesto.

## Restricciones

- **Regla 8 y 18**: prohibido inventar detalles de código o capacidades para "llenar" secciones vacías.
- **Regla 19**: prohibido borrar ADRs históricas; marcar como `REEMPLAZADA por ADR-NNN`.
- No introducir sistemas RAG, bases vectoriales ni motores de indexación pesados mientras la documentación sea gestionable con Markdown, JSON y scripts ligeros.

## Estrategias de diagnóstico

- **Contradicción entre dos documentos o entre código y `docs/`**:
  - Tratar el código ejecutable, el historial Git y las salidas reales de herramientas como autoridad primaria sobre el estado real; corregir el documento desactualizado y registrar el ajuste en `HANDOFF.md`.
- **Crecimiento excesivo de `AGENTS.md` (riesgo de truncado > 24 KB)**:
  - Mover detalles procedimentales a la skill correspondiente en `.agents/skills/` y detalles descriptivos a `docs/`.

## Criterios de aceptación

- Ninguna referencia interna rota detectada por `scripts/sync/sync_agent_infra.py --check`.
- `AGENTS.md` permanece por debajo de 20,000 bytes.
- Cada documento de `docs/` mantiene su responsabilidad única sin contradicciones ni datos inventados.

## Referencias oficiales y del proyecto

- [AGENTS.md Open Standard](https://agents.md/)
- [Agent Skills Specification](https://agentskills.io/)
- `docs/DEVELOPMENT_STATE.md`, `docs/DECISIONS.md`, `docs/CAPABILITY_MATRIX.md`, `.agents/manifests/agent_infra.manifest.json`
