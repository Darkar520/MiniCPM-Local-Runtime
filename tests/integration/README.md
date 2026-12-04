# Pruebas de Integración (`tests/integration/`)

Directorio reservado para suites reproducibles de integración independientes del proveedor de IA:

- Contratos HTTP OpenAI API (`/v1/models`, `/v1/chat/completions`, SSE streaming, cancelación, colas y autenticación `401`).
- Validación reproducible con Python, JavaScript/Node.js y `curl` vía `adb forward`.
- Controles negativos de seguridad y ciclo de vida de modelos.

Estado actual (Fase 0): **estructura preparada; pruebas funcionales pendientes del prompt maestro**. Las validaciones ejecutables de Fase 0 residen en `scripts/validation/validate_all.py`.
