# Protocolo Universal de Trabajo Multiagente — MiniCPM Local Runtime

Este protocolo rige por igual a **OpenAI Codex**, **Google Antigravity** y **GLM / Z.ai (ZCode)** para garantizar continuidad sin memoria conversacional compartida, cero sobrescrituras y trazabilidad total en Git.

---

## 1. Protocolo universal de inicio de sesión (14 pasos obligatorios)

1. Leer `AGENTS.md` en la raíz del proyecto.
2. Confirmar la raíz efectiva del repositorio (`git rev-parse --show-toplevel`).
3. Comprobar rama activa, commit actual y estado de Git (`python scripts/diagnostics/check_git_state.py` o `git status -sb && git log -n 5 --oneline`).
4. Identificar cambios locales no consolidados o `git worktree list` activos. **Si otro agente dejó cambios sin committear, detenerse y no sobrescribir.**
5. Leer `docs/DEVELOPMENT_STATE.md`.
6. Leer `coordination/HANDOFF.md`.
7. Consultar `coordination/TASKS.md`.
8. Clasificar el encargo con [phase-gated-execution](../.agents/skills/phase-gated-execution/SKILL.md) y el [roadmap](ROADMAP.md#control-de-avance-por-fases). Reclamar una tarea habilitada registrando plataforma, rama, commit base y archivos de alcance.
9. Consultar las ADRs relevantes en `docs/DECISIONS.md` y los riesgos aplicables en `docs/RISKS.md`.
10. Activar únicamente las skills necesarias de `.agents/skills/` (o `.zcode/skills/` en ZCode) según el dominio de la tarea.
11. Comprobar disponibilidad de herramientas requeridas (`python scripts/diagnostics/check_env.py` si implica compilación/ADB; `python scripts/sync/sync_agent_infra.py --check` si implica infraestructura agéntica).
12. Identificar posibles conflictos con ramas o tareas activas de otros agentes.
13. Determinar qué validación reproducible aplicará al cierre (`docs/TESTING.md`).
14. Continuar estrictamente desde el estado técnico real del repositorio.

> **Regla de discrepancia**: si el código o Git contradicen a la documentación, el repositorio real manda; documentar la inconsistencia antes de implementar cambios funcionales. No cambiar ramas ni descartar cambios locales automáticamente.

---

## 2. Protocolo universal de cierre de sesión (12 pasos obligatorios)

1. Revisar `git status` y `git diff --stat` para listar con exactitud las modificaciones realizadas.
2. Confirmar que no se tocaron archivos ajenos al ámbito de la tarea (Regla 13).
3. Ejecutar las validaciones aplicables al cambio (incluyendo `python scripts/sync/sync_agent_infra.py --check` si cambiaron `AGENTS.md`, `.agents/`, `docs/` o scripts).
4. Registrar los comandos exactos ejecutados, sus códigos de salida y resultados verificables.
5. Actualizar el estado de la tarea y el veredicto por criterio en `coordination/TASKS.md`. Aplicar la [disciplina de fases](../.agents/skills/phase-gated-execution/SKILL.md) para adendas, excepciones y activación siguiente.
6. Registrar decisiones arquitectónicas nuevas en `docs/DECISIONS.md` (si aplica).
7. Registrar errores, bloqueos o limitaciones pendientes con honestidad.
8. Evaluar explícitamente posibles regresiones (LES/MoE, RAM, ABI, seguridad, compatibilidad upstream).
9. Actualizar `docs/DEVELOPMENT_STATE.md` cuando cambie el estado técnico o el commit base.
10. Archivar el handoff anterior en `coordination/history/` al cerrar una tarea completa y escribir el nuevo `coordination/HANDOFF.md`.
11. Registrar el commit resultante (o el estado exacto del working tree si el usuario no pidió commit).
12. Definir claramente la siguiente acción recomendada para que cualquier otra plataforma continúe de inmediato.

---

## 3. Contrato mínimo obligatorio de `coordination/HANDOFF.md`

Todo handoff debe contener como mínimo estos 14 campos:

1. `Identificador de tarea`
2. `Plataforma que realizó el trabajo` (y modelo/cliente)
3. `Rama`
4. `Commit base`
5. `Commit resultante` (o `sin commit` con justificación)
6. `Objetivo de la tarea`
7. `Modificaciones realizadas`
8. `Archivos afectados`
9. `Validaciones ejecutadas` (comandos exactos)
10. `Resultados` (exit codes y hechos observados)
11. `Bloqueos`
12. `Riesgos`
13. `Trabajo pendiente`
14. `Siguiente acción recomendada`

---

## 4. Coordinación secuencial vs. trabajo paralelo

### Modo secuencial (predeterminado)

Cuando Codex, Antigravity y GLM/ZCode trabajan sobre el mismo directorio local:
- Solo una plataforma edita activamente a la vez.
- Consolida su avance (commit local y/o handoff explícito) y actualiza `TASKS.md`, `DEVELOPMENT_STATE.md` y `HANDOFF.md`.
- La siguiente plataforma inicia desde ese estado siguiendo los 14 pasos de inicio.

### Modo paralelo (ramas + Git worktrees)

Cuando la [disciplina de fases](../.agents/skills/phase-gated-execution/SKILL.md) habilite trabajo en módulos disjuntos o un prototipo por orden explícita del usuario:
1. Cada agente trabaja en una rama propia (`agent/<plataforma>/<tema>`, p. ej. `agent/codex/native-engine`, `agent/antigravity/ui-settings`, `agent/glm/api-server`) y en un `git worktree` independiente fuera del árbol principal (preferentemente en `E:\worktrees\minicpm-<tema>`, sin espacios ni OneDrive):
   ```powershell
   git worktree add -b agent/<plataforma>/<tema> E:\worktrees\minicpm-<tema> main
   ```
2. Cada tarea activa en `coordination/TASKS.md` declara obligatoriamente: ID único, agente responsable, rama, commit base, módulos/archivos exclusivos, dependencias, criterios de aceptación, estado y riesgo de conflicto.
3. **Prohibición de solapamiento**: dos agentes no modifican simultáneamente los mismos archivos sin coordinación explícita.
4. **Integración controlada**: prohibido fusionar automáticamente ante conflictos, ejecutar `git reset --hard`, `git push --force` o limpiezas destructivas. Tras integrar una rama a `main`, ejecutar `python scripts/sync/sync_agent_infra.py --sync` (si cambiaron skills/roles) y `--check`, consolidar `TASKS.md`/`HANDOFF.md` y registrar el merge en Git.

---

## 5. Revisión cruzada entre modelos

Reservar la revisión cruzada para cambios críticos, riesgos altos o decisiones relevantes (motor nativo `llama.cpp-omni`/LES, puentes JNI, gestión de memoria/8 GB, `RuntimeService`/EMUI, servidor API/seguridad, integración upstream); **no** exigir las tres plataformas en tareas triviales.

Flujo obligatorio:
1. **Autor** (plataforma A): diseña/implementa, ejecuta validaciones y documenta evidencia en `HANDOFF.md`.
2. **Revisor independiente** (plataforma B, asumiendo rol `security-reviewer` y skill `architecture-security-review`): audita `git diff`, contratos, pruebas y riesgos sin reescribir unilateralmente componentes extensos.
3. **Contraste empírico**: toda observación se contrasta contra código real, pruebas ejecutables y mediciones (la evidencia experimental siempre prima sobre el consenso entre modelos).
4. **Remediación**: se corrigen hallazgos `CRÍTICO`/`ALTO` y se re-ejecutan validaciones.
5. **Registro y consolidación**: se documenta el veredicto en `HANDOFF.md` (y en `docs/DECISIONS.md` si es una ADR) y se consolida en Git.

## 6. Responsabilidad principal por plataforma en este proyecto

Desde el 2026-12-04, por decisión del usuario, **Antigravity dirige el desarrollo general y la auditoría integradora** de MiniCPM Local Runtime. Ordena el trabajo en `TASKS.md`, asigna entregables, revisa los diffs y la evidencia de Codex, GLM y sus propias tareas, coordina la aceptación y mantiene el handoff. Las plataformas conservan sus responsabilidades técnicas. [Compatibilidad y versiones](PLATFORM_COMPATIBILITY.md).

| Plataforma | Dueño principal | Interfaz con las otras plataformas | Evidencia de salida |
| :--- | :--- | :--- | :--- |
| **Codex** | Implementación especializada de arquitectura, contratos internos, Kotlin de dominio, lifecycle/FGS, JNI/C++, Omni/LES/LCO, pruebas físicas del núcleo y modelo de memoria/E/S. Ejecuta `BASE-001`, el núcleo de `FUNC-001/002/004/005` y los frentes `LAB-*` y `QWEN-*` según el orden y las dependencias del tablero. | Entrega a Antigravity diffs, pruebas, capacidades y límites del runtime. Hace revisión cruzada de cambios críticos de otros autores cuando le corresponda. | Diff reproducible, pruebas de ciclo de vida, guardas de memoria, perfil/experimento y comparación por versión. |
| **Antigravity** | Dirección del proyecto, auditoría integradora y aceptación general. Autor de Android UI/UX y recursos. Lidera presentación de `FUNC-001/002/003/004/005` y UX/pipelines de usuario en `FUNC-006`. | Prioriza, fija criterios, coordina revisiones independientes y registra el veredicto. Consume estados reales de runtime/API y ejecuta aceptación visual de la variante de laboratorio. | Veredicto por requisito, referencia de código y evidencia, riesgos y pendientes. Recorridos Android, capturas y accesibilidad para las entregas visuales. |
| **GLM / ZCode** | `PLAN-002` como revisor independiente con foco en contratos y pruebas. Backend HTTP local y compatibilidad de `FUNC-003` cuando se habilite esa tarea. Diseño documental de casos de contrato como propuesta hasta habilitar su fase. | Usa la frontera de runtime de Codex; controla HTTP/SSE, errores, auth, límites y ciclo de solicitud. Entrega a Antigravity el estado real consumible por el centro API. Escala cambios de JNI, memoria o ownership a Codex. | Veredicto independiente, casos reproducibles por endpoint, pruebas de cancelación/aislamiento y compatibilidad con clientes. |

**Entrega compartida**. Antigravity coordina la aceptación integral de `FUNC-007`, con pruebas de núcleo de Codex y de interoperabilidad de GLM. Cuando Antigravity es autor de un cambio crítico, revisa y prueba su propia entrega y encarga la revisión independiente a Codex o GLM según el dominio. Aplica la misma separación de autor y revisor a las demás plataformas. El cierre se apoya en resultados reproducibles y `TASKS.md` mantiene la autoridad de activación y dependencias. Las autorizaciones del usuario siguen rigiendo operaciones como `git push`.

**Primer traspaso**. GLM revisa [el prompt actualizado](../coordination/GLM_AUDIT_PROMPT.md) y produce un contrato API propuesto y un dictamen de riesgos sin empezar el servidor antes de `FUNC-002`. Codex entrega la frontera del estado y el ciclo de vida. Antigravity diseña sobre esos contratos y conecta pantallas cuando existan controles efectivos. Una sola plataforma usa el P50 Pro durante una corrida, registra build/ID/configuración y libera el dispositivo al cerrar.

**Verificación del reparto**. Evaluar el primer entregable de cada frente por criterios ejecutados, regresiones observadas, hallazgos confirmados y retrabajo de integración. Registrar modelo, versión y herramientas efectivas en el handoff. Ajustar la asignación según evidencia del proyecto y disponibilidad, evitando repetir la misma implementación.
