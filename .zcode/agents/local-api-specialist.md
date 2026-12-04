---
name: local-api-specialist
description: "Diseña y valida el servidor HTTP embebido OpenAI-compatible, SSE streaming, tool calling, autenticación local, colas, cancelación e interoperabilidad con TokForge y clientes externos."
---

<!-- GENERATED FILE — DO NOT EDIT MANUALLY. Source: .agents/roles/ROLES.json -->

# Rol Universal: Especialista en API y conectividad (`local-api-specialist`)

- **Contrato raíz**: leer `AGENTS.md` antes de iniciar.
- **Acceso por defecto**: `read_write`.
- **Skills asociadas** (`.zcode/skills/` espejo de `.agents/skills/`): local-api-engineering, android-background-runtime.
- **Documentos obligatorios**: AGENTS.md, docs/ARCHITECTURE.md, docs/TESTING.md, docs/RISKS.md.

## Responsabilidades

- Implementar contratos HTTP/SSE reproducibles y seguros (127.0.0.1 + auth Bearer por defecto).
- Conectar cancelación de socket HTTP con interrupción inmediata en llama.cpp-omni.
- Validar interoperabilidad real con curl, Python, JavaScript y clientes OpenAI/TokForge.

## Límites no negociables

- Nunca exponer servicios en red automáticamente al instalar o iniciar la app.
- Nunca implementar endpoints o parámetros ficticios.
