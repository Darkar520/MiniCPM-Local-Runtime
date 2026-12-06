---
name: phase-gated-execution
description: >-
  Clasifica encargos en fases y puertas de MiniCPM Local Runtime, registra adendas,
  encauza excepciones explícitas a worktrees y verifica todo criterio de cierre con evidencia.
compatibility: >-
  Codex y Antigravity desde .agents/skills y GLM/ZCode desde el espejo generado
  .zcode/skills. Usa Git y los documentos del proyecto.
metadata:
  project: minicpm-local-runtime
  version: "1.0.0"
  canonical_source: .agents/skills/phase-gated-execution/SKILL.md
---

# Ejecución gobernada por fases

## Propósito técnico

Mantener una secuencia de integración verificable para Codex, Antigravity y GLM/ZCode. El [roadmap](../../../docs/ROADMAP.md#control-de-avance-por-fases) define fases, puertas y criterios. El [tablero](../../../coordination/TASKS.md) registra la activación y los veredictos. La [especificación](../../../docs/UNIVERSAL_EDGE_RUNTIME_SPEC.md) define requisitos y pruebas por puerta. El [protocolo multiagente](../../../docs/AGENT_PROTOCOL.md) conserva la coordinación y el reparto.

## Procedimiento de trabajo

1. **Clasificar**. Antes de editar, anotar la petición, su fase, tarea, puerta, dependencias exactas, superficie de código y tipo de trabajo. Leer los cierres previos y comprobar el árbol local. Un cambio documental puede preparar fases futuras sin habilitar su implementación.
2. **Enrutar**. Para la fase activa, asignar la tarea en el tablero con dependencias satisfechas y aplicar sus criterios. Para una fase futura, registrar alcance y dependencias en roadmap y tablero, explicar al usuario los criterios que aún bloquean la fase activa y continuar la secuencia. Para una fase en cierre o ya cerrada, incorporar una adenda en esa misma fase con prueba de aceptación, regresión y reapertura explícita de los criterios afectados. Si la adenda afecta fases que ya avanzaron, preservar sus recibos y suspender nuevas integraciones dependientes hasta revalidar.
3. **Cumplir una excepción explícita**. Si el usuario ordena ejecutar ya una tarea de fase futura, registrar la instrucción, responsable, límites, base y dependencias en el tablero. Usar rama y worktree dedicados, acordar alcance de artefactos y pruebas, y entregar un resultado de prototipo. La orden habilita el encargo aislado. La integración y el cierre siguen exigiendo sus puertas y autorizaciones.
4. **Verificar**. Desglosar salida, pruebas host, prueba física P50 Pro exigible, no regresión, revisión, documentación y referencia restaurable según el roadmap. En el tablero registrar por criterio ID o enunciado, veredicto `PASS`/`FAIL`/`PENDIENTE`, enlace a recibos y referencia del código, motor, APK y pesos cuando apliquen. Un `NO APLICA` requiere alcance explícito, justificación verificable y aceptación de Antigravity. Si recorta un compromiso, registrar además la decisión acordada con el usuario. Un criterio de evidencia ausente queda pendiente.
5. **Cerrar y activar**. Antigravity coteja todo criterio exigible y la revisión independiente donde corresponda. Solo con todos en `PASS` se cierra la fase y se habilita la siguiente. Registrar referencia de restauración antes de avanzar y el veredicto en tablero y handoff. Si faltan pruebas, mantener fase abierta, con responsable y próxima acción. El éxito técnico de un prototipo se conserva como evidencia de su propio alcance.

## Restricciones

- Aplican las 21 invariantes de [AGENTS.md](../../../AGENTS.md). Las autorizaciones sobre Git, dispositivo y artefactos son independientes de la activación de una fase.
- Las puertas transversales tienen tramos explícitos en el roadmap. La evidencia de un tramo acredita ese tramo y la de un candidato o laboratorio acredita el APK y configuración probados.
- Un experimento con resultado negativo puede cumplir un criterio de caracterización. La activación de una mejora exige el criterio positivo definido en su puerta.
- Las tareas dependientes y la rama de producto conservan el orden aunque haya prototipos o evidencia histórica de una fase posterior.

## Criterios de aceptación

- Cada solicitud deja un destino inequívoco y trazable en roadmap/tablero o una adenda vinculada a la fase de origen.
- Todo cierre muestra criterios con veredictos y evidencia reproducible, incluyendo resultado negativo donde el criterio sea de caracterización.
- Verificar con cuatro casos de escritorio: tarea de fase activa, tarea futura sin excepción, orden expresa de prototipo aislado y remediación de fase cerrada con prueba física pendiente. En los cuatro casos registrar el destino, el alcance permitido y si la próxima fase puede activarse.
