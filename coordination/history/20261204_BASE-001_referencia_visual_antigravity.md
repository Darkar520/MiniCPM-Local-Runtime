# Handoff activo — MiniCPM Local Runtime

- **Identificador de tarea**: Referencia visual física `BASE-001` (app oficial) y aceptación visual UI / señales Runtime → UI de `FUNC-001`
- **Plataforma que realizó el trabajo**: Google Antigravity (`2.34.0`), roles `ui-ux-architect` y `testing-benchmarks-specialist`
- **Fecha**: 2026-12-04
- **Rama**: `dev/minicpm-local-runtime`
- **Commit base**: `58a413ae813157f02449ffc50e54deaf37d1b062` (baseline integrado `95d8ca8`, pin `llama.cpp-omni` `eefebf4e399a3cc99119cb097d6f4c9e8f329365`)
- **Commit resultante**: Sin commit (trabajo secuencial local sobre los cambios sin consolidar de `PLAN-001`, `COORD-001`, `PLAN-002` y el piloto de Codex; no se solicitó commit ni push). El [handoff previo de Codex](20261204_BASE-001_piloto_codex.md) se archivó con enlaces ajustados a `history/`; su SHA-256 original fue `5b3a9afd36b78837130fc05fd0f22979940697a6ba5000e09b996ac2dcb77ed1`. Todo el código Android/C++/motor, los arneses/contrato de GLM y los artefactos del piloto de Codex se conservaron intactos.

---

## Objetivo de la tarea

1. Completar la referencia visual física en el Huawei P50 Pro (`com.tianchi.minicpmv`, `PID 7112`) cubriendo únicamente los recorridos no documentados en el [piloto de Codex](../../benchmarks/results/20261204_58a413a_p50_piloto.md): modelo listo, generación/texto complementario, cancelación durante la generación, recuperación del campo de entrada y navegación de ida y vuelta al chat, manteniendo estricta separación entre el piloto/referencia oficial y el cierre pendiente de `BASE-001`.
2. Preparar la aceptación visual de interfaz para la variante de laboratorio de `FUNC-001` (estados `cargando`, `listo`, `generando`, `cancelado` y `error recuperable`, recorrido reproducible de fallo de *prefill* inyectado + recuperación `GLM-01`/`GLM-02`, y lista exacta de señales que la UI necesita del runtime de Codex).

---

## Modificaciones realizadas

- Se ejecutaron en vivo en el Huawei P50 Pro (tras desbloqueo autorizado por el usuario, sin instalar APKs, sin descargar pesos ni alterar ajustes) los recorridos faltantes sobre `com.tianchi.minicpmv` v2.6 (`PID 7112` constante):
  - **Modelo listo**: captura completa de `ModelManagerActivity` (`MiniCPM5-15B-A2.5B`, `Q3_K · 2.5B 激活`, `●`, `Model ready`, `Reload`) y `MainActivity` limpia (`Welcome to MiniCPM`, `et_input`/`btn_send` `enabled="true"`).
  - **Cancelación durante la generación**: verificada en dos fases — en *prefill* (`Stop` desapareció en `[0.000, 2.844] s`, emitió `"one"` antes de frenar, corroborando `GLM-04`) y en pleno *decode* activo (`1 one ... 26 twenty-six`, `Stop` desapareció en `[0.000, 0.469] s`, texto congelado en `"... 27 twenty-seven 28 twenty"` tras 2,5 s, sin distintivo visual de cancelación).
  - **Recuperación del campo de entrada**: inmediatamente tras cancelar (sin `Clear Chat`), `et_input` y `btn_send` volvieron a `enabled="true"`, se escribió y envió `Compute 12 plus 30 and reply with only the integer`, completó en `11.50 s` con respuesta exacta **`42`** en `PID 7112`, y el campo volvió a habilitarse.
  - **Navegación de ida y vuelta al chat**: con los 3 turnos activos en pantalla, se navegó `MainActivity` → `ModelManagerActivity` (`Model ready`) → flecha `Up` de regreso a `MainActivity`, preservando los 3 mensajes de usuario y 3 de asistente, `et_input`/`btn_send` habilitados y `PID 7112` sin recarga; se cerró limpiando con `Clear Chat` a `WelcomeCard`.
- Se documentó la especificación de aceptación visual y las 9 señales exactas Runtime → UI (`S1–S9`) para la futura variante de laboratorio de `FUNC-001`, incorporando los hallazgos del código actual (`MainActivity.kt`, `LlamaEngine.kt`, `ModelManagerActivity.kt`, `ChatAdapter.kt`) y los defectos UX medidos en vivo (`Stop` como blanco móvil al crecer la burbuja, burbuja vacía ancha de `739 px` en *prefill* y ausencia de marca visual de cancelación).

---

## Archivos afectados

- **Nuevos (evidencia visual y aceptación UI)**:
  - [benchmarks/results/20261204_58a413a_p50_ui_reference.md](../../benchmarks/results/20261204_58a413a_p50_ui_reference.md)
  - [benchmarks/results/20261204_58a413a_p50_ui_reference.json](../../benchmarks/results/20261204_58a413a_p50_ui_reference.json)
  - [benchmarks/results/20261204_58a413a_p50_ui_reference.jpg](../../benchmarks/results/20261204_58a413a_p50_ui_reference.jpg) (334 667 B, SHA-256 `63c664c271c1469ee2ab9e66d7a4df58d545c19bea3878e53d7c0cc25ce3f4d2`; PNG/XML crudos fuera del repo en `E:\worktrees\minicpm-p50-ui-ref-20261204`)
  - [docs/UI_ACCEPTANCE_FUNC001.md](../../docs/UI_ACCEPTANCE_FUNC001.md)
  - [coordination/history/20261204_BASE-001_piloto_codex.md](20261204_BASE-001_piloto_codex.md)
- **Actualizados (coordinación e índices)**:
  - [benchmarks/results/README.md](../../benchmarks/results/README.md)
  - [docs/DEVELOPMENT_STATE.md](../../docs/DEVELOPMENT_STATE.md)
  - [coordination/TASKS.md](../TASKS.md)
  - [coordination/HANDOFF.md](../HANDOFF.md) (este archivo)
- **Sin cambios**: `MiniCPM-V-demo-Android/`, `llama.cpp-omni/`, `AGENTS.md`, `.agents/`, `.zcode/`, `.codex/`, `tests/`, `scripts/`, `docs/ROADMAP.md`, `docs/API_CONTRACT.md`, `docs/PLAN_002_GLM_REVIEW.md`, `benchmarks/results/20261204_58a413a_p50_piloto.*`.

---

## Validaciones ejecutadas

1. Preflight Git y entorno: `git status -sb`, `git log -n 5 --oneline`, `git worktree list`, `python scripts/diagnostics/check_git_state.py`, `python scripts/diagnostics/check_env.py --json` — exit 0 (`arm64_native_build_ready=True`, `C:` 3.65 GB libres, `E:` 240.68 GB libres).
2. Preflight ADB: `python scripts/diagnostics/check_adb_device.py` — exit 0 (`DEVICE_READY`, `HUAWEI JAD-LX9`, API 31, `EmotionUI_14.2.0`), `adb -d shell pm list packages minicpm` (solo `com.tianchi.minicpmv`; sin variante `.lab`), `adb -d shell pidof com.tianchi.minicpmv` (`7112`).
3. Recorridos visuales en P50 Pro:
   - Runner principal (J1 modelo listo, J2/J3 *prefill* y cancelación temprana, J4 recuperación de entrada + turno `"42"`, J5 ida y vuelta `Chat ↔ ModelManager` + `Clear Chat`): exit 0 en `78.69 s`, `PID 7112` constante.
   - Captura enfocada de cancelación en *decode* guiada por `screencap -p` (evitando el bloqueo de `uiautomator dump` en streaming): exit 0, `Stop` detenido en `[0.000, 0.469] s`, texto congelado en `"... 27 twenty-seven 28 twenty"`, `et_input`/`btn_send` en `enabled="true"`, `Clear Chat` limpio, `PID 7112` constante.
4. Validadores de cierre del repositorio:
   - `python scripts/sync/sync_agent_infra.py --check` — exit 0 (`PASS`; `AGENTS.md` 12 018 B, 11 skills, 10 roles, 34 derivados).
   - `python scripts/diagnostics/check_doc_links.py` — exit 0 (`36` archivos, `266` enlaces, `0` rotos).
   - `python scripts/validation/validate_all.py` — exit 0 (`7/7 PASS`, 3 controles negativos con `rc=2`).
   - `git diff --check` — exit 0; comprobación Python de JSON, LF (`0` CRLF), ausencia de serial en claro (`0` fugas) y `git diff --exit-code a7e37b7f4d0e -- MiniCPM-V-demo-Android llama.cpp-omni .gitmodules` — exit 0.

---

## Resultados

- **Referencia visual oficial (5 recorridos)**: completados y trazados con hoja de contactos 2×4, JSON y PNG/XML crudos en `E:`. Teléfono devuelto en estado limpio (`Welcome to MiniCPM`, 0 mensajes, `PID 7112` vivo, sin cambios en paquetes ni ajustes).
- **Aceptación visual `FUNC-001`**: especificados los 5 estados obligatorios, el recorrido reproducible de fallo de *prefill* inyectado y recuperación (`P0–P6`), y las 9 señales exactas `S1–S9` que la UI espera del runtime.
- **No regresión**: cero cambios en código nativo, Kotlin, `llama.cpp-omni`/LES, seguridad ni artefactos de Codex/GLM.

---

## Bloqueos

1. **Variante de laboratorio `FUNC-001` pendiente de Codex**: en el repositorio y en el P50 Pro solo existe `com.tianchi.minicpmv` (oficial, no depurable). Faltan el APK con ID separado (p. ej. `applicationIdSuffix = ".lab"`), la corrección JNI (`GLM-01`/`GLM-02`/`GLM-03`/`GLM-04`), el gancho de fallo inyectado de *prefill* y la emisión de señales `S1–S9`.
2. **Cierre de `BASE-001`**: sigue abierta la verificación SHA-256 del archivo GGUF privado cargado por la app oficial y la corrida de referencia del checkout en la variante de ID separado.

---

## Riesgos

- **R-17 (`GLM-01`) y `GLM-02`**: sin las correcciones JNI/lifecycle de Codex, un fallo de *prefill* deja `_state` atascado en `ProcessingUserPrompt` mientras `MainActivity.kt:666-681` re-habilita falsamente `et_input`, causando cierre de la app en el siguiente envío; `unloadModel()` ignora llamadas fuera de `ModelReady`.
- **UX de cancelación observada en vivo**: `btn_stop_generating` dentro del ítem de `RecyclerView` se mueve hacia abajo durante el streaming (blanco móvil) y tras detener no existe indicador visual de cancelación ni de fase *prefill*.
- **Disco `C:` (R-01)**: `C:` reportó `3.65 GB` libres (`E:` `240.68 GB`); todos los PNG/XML crudos se guardaron en `E:\worktrees\minicpm-p50-ui-ref-20261204`.

---

## Trabajo pendiente

1. **Codex (`FUNC-001` núcleo + variante de laboratorio)**:
   - Implementar corrección JNI/ownership (`GLM-01`/`GLM-02`/`GLM-03`/`GLM-04`), `unload()` idempotente, gancho controlado de fallo inyectado de *prefill* y señales `S1–S9` ([UI_ACCEPTANCE_FUNC001.md §4](../../docs/UI_ACCEPTANCE_FUNC001.md#4-lista-exacta-de-señales-que-la-interfaz-necesita-del-runtime-contrato-runtime--ui)).
   - Construir la variante de laboratorio con `applicationId` separado que coexista con `com.tianchi.minicpmv` y coordinar el acceso a los pesos MiniCPM sin duplicación innecesaria.
2. **Antigravity (UI de `FUNC-001` tras entrega de Codex)**:
   - Conectar `MainActivity`, `ModelManagerActivity` y `ChatAdapter` a las señales reales `S1–S9` (banner de carga/error con acción de recuperación, `Stop` estacionario con estado «Deteniendo…», marca visual de cancelación, supresión de `isModelReady` duplicado).
   - Ejecutar el recorrido reproducible `P0–P6` de [UI_ACCEPTANCE_FUNC001.md §3](../../docs/UI_ACCEPTANCE_FUNC001.md#3-recorrido-reproducible-fallo-de-prefill-inyectado-y-recuperación-glm-01--glm-02) sobre la variante de laboratorio en el P50 Pro y adjuntar capturas/JSON.
3. **Cierre de `BASE-001` y secuencia de modelos**: cerrar identidad SHA-256 de MiniCPM y referencia del checkout antes de pasar al orden fijado: **Prism pequeño → Bonsai 27B → Qwen4-35B-A3B**.
4. Consolidación Git (commit del bloque local) cuando el usuario lo autorice, más pendientes previos de `PLAN-002` y `PREP-002`/`PREP-003`.

---

## Siguiente acción recomendada

**Turno de Codex**: implementar el núcleo de `FUNC-001` (`GLM-01`/`GLM-02`, fallo inyectado de *prefill*, `unload → unload → load` idempotente, y frontera de señales `S1–S9` compatible con [API_CONTRACT.md §13](../../docs/API_CONTRACT.md#13-lo-que-debe-entregar-codex)) en una variante de laboratorio con ID separado (`applicationIdSuffix = ".lab"`), dejando el P50 Pro coordinado y listo para que Antigravity conecte y valide visualmente los 5 estados y el recorrido `P0–P6`.
