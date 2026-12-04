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
8. Identificar la tarea asignada (o reclamar una tarea libre registrando plataforma, rama, commit base y archivos de alcance).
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
5. Actualizar el estado de la tarea en `coordination/TASKS.md` (nunca marcar `DONE` sin evidencia suficiente).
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

Cuando sea necesario paralelizar trabajo en módulos disjuntos:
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
