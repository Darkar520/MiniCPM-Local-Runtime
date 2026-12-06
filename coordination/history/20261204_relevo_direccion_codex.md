# Handoff activo — MiniCPM Local Runtime

- **Tarea y fecha**. Auditoría de la entrega visual y relevo de dirección, 2026-12-04, Codex Desktop (GPT-6).
- **Rama y commit**. `dev/minicpm-local-runtime` sobre `58a413ae813157f02449ffc50e54deaf37d1b062`. Pin Omni `eefebf4e399a3cc99119cb097d6f4c9e8f329365`; worktree de compilación en `95d8ca8`. Cambios documentales locales sin commit ni push.
- **Objetivo**. Contrastar los resultados de Antigravity, fijar qué está implementado y entregar el mandato de dirección, auditoría integradora y aceptación general que asignó el usuario a Antigravity.
- **Archivos afectados**. [Auditoría](../../docs/AUDITORIA_RELEVO_ANTIGRAVITY_20261204.md), [prompts de relevo](../RELEVO_ANTIGRAVITY.md), [protocolo de responsabilidades](../../docs/AGENT_PROTOCOL.md#6-responsabilidad-principal-por-plataforma-en-este-proyecto), [tablero](../TASKS.md) y [estado](../../docs/DEVELOPMENT_STATE.md). El [handoff de Antigravity](20261204_BASE-001_referencia_visual_antigravity.md) se preserva con rutas de enlaces ajustadas. SHA-256 del original `9bea1293217c0d51c0a2699d346980fc10acf851c53294ab6113a27bde6ee344`.

## Validaciones y resultados

- `git status --porcelain=v1`, `git worktree list --porcelain`, `git submodule status` y `git diff --exit-code a7e37b7f4d0e -- MiniCPM-V-demo-Android llama.cpp-omni .gitmodules` conformes. 45 entradas locales al arranque, cero diff de producto contra upstream en las rutas verificadas.
- Python cotejó el JPEG y 18 PNG con SHA-256 original, la secuencia de recuperación y los mensajes visibles en los XML. `adb -d shell pm list packages minicpm` y `getprop ro.product.model` confirmaron `com.tianchi.minicpmv` y `JAD-LX9`. La auditoría leyó la evidencia existente y no relanzó las corridas.
- `python tests/integration/api_contract_check.py --fixtures tests/fixtures/api_contract_v0.json`, exit 0 con 32 casos aceptados y 21 rechazados por el motivo esperado. Evidencia del contrato, con implementación del servidor pendiente. Los comprobantes históricos del APK y pruebas JVM pertenecen a `FUNC-000`.
- Cierre documental. `python scripts/sync/sync_agent_infra.py --check`, exit 0 con 11 skills, 10 roles y 34 derivados. `python scripts/validation/validate_all.py`, exit 0 con 7/7. `python scripts/diagnostics/check_doc_links.py` detectó dos enlaces históricos de GLM hacia el handoff activo tras archivarlo. Se redirigieron al [handoff histórico de GLM](20261204_PLAN-002_glm.md#validaciones-ejecutadas), y la repetición dio exit 0 con 39 archivos, 301 enlaces y 0 rotos. `git diff --check` dio exit 0. La auditoría por SHA-256 confirmó que los cambios previos se conservaron fuera de los cuatro archivos de coordinación editados y los dos enlaces reparados.
- Aceptadas la referencia visual del APK oficial y la especificación `P0–P6` / `S1–S9`. `Stop`, el turno posterior `42` y el historial visible están respaldados. Las cotas temporales pertenecen a UI. Siguen pendientes la fase nativa al tap temprano, la limpieza del estado KV, la recarga sin reinicio en laboratorio y la verificación del GGUF privado.

## Bloqueos y riesgos

- `BASE-001` sigue abierto por identidad del GGUF cargado y referencia física del checkout con ID aislado. `FUNC-001` requiere construir la variante de laboratorio, corregir el fallo de prefill y la liberación/reutilización de recursos, y ejercerlos con el mismo proceso. El acceso al modelo en la variante debe ser por una ruta soportada.
- `GLM-01` / `GLM-02` siguen presentes en Kotlin/JNI. Los fallos son inferencias de revisión de código y se comprobarán con inyección controlada. Alinear el significado de terminal, rollback y disponibilidad entre la UI y el contrato de GLM antes de propagarlos. `FUNC-003` sigue dependiendo de `FUNC-002`.

## Siguiente acción

Antigravity recupera el estado y coordina el primer corte de `FUNC-001` con Codex como autor del núcleo. Codex entrega el test control → fallo de prefill → error tipado → descarga repetida → recarga → control en el mismo PID y Activity, y prepara el APK aislado. Antigravity audita diff y pruebas, coordina con GLM el contrato de señales, y ejecuta `P0–P6` cuando el APK y los pesos sean verificables. Si Antigravity es autor de un cambio crítico, Codex o GLM aporta el dictamen independiente. El orden físico sigue MiniCPM, Prism pequeño antes de Bonsai 2.5 27B, y Qwen4-35B-A3B. [Prompts de relevo](../RELEVO_ANTIGRAVITY.md).
