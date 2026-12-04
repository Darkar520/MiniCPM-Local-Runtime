# Roles Agénticos Universales — MiniCPM Local Runtime

La fuente canónica de roles es [ROLES.json](ROLES.json). Ningún rol está vinculado permanentemente a un proveedor o modelo de IA: **OpenAI Codex**, **Google Antigravity** y **GLM / Z.ai (ZCode)** pueden asumir cualquiera de los 10 roles según la tarea, las herramientas disponibles y los resultados demostrados.

| ID de rol | Título | Acceso por defecto | Skills primarias |
| :--- | :--- | :--- | :--- |
| `principal-architect` | Arquitecto principal | `read_write` | `architecture-security-review`, `project-knowledge-management`, `upstream-integration` |
| `android-jni-specialist` | Especialista Android y JNI | `read_write` | `android-native-engineering`, `android-background-runtime` |
| `llm-inference-specialist` | Especialista en inferencia LLM | `read_write` | `llm-inference-engineering`, `model-lifecycle-management` |
| `mobile-performance-specialist` | Especialista en optimización móvil | `read_write` | `mobile-performance-optimization`, `runtime-testing-validation` |
| `local-api-specialist` | Especialista en API y conectividad | `read_write` | `local-api-engineering`, `android-background-runtime` |
| `ux-specialist` | Especialista en experiencia de usuario | `read_write` | `android-native-engineering`, `android-background-runtime`, `model-lifecycle-management` |
| `testing-benchmarks-specialist` | Especialista en pruebas y benchmarks | `read_write` | `runtime-testing-validation`, `mobile-performance-optimization` |
| `upstream-integration-specialist` | Especialista en integración upstream | `read_write` | `upstream-integration`, `android-native-engineering` |
| `security-reviewer` | Revisor de seguridad | `read_only` | `architecture-security-review`, `multi-agent-coordination` |
| `integration-coordinator` | Coordinador de integración | `read_write` | `multi-agent-coordination`, `project-knowledge-management` |

## Consumo por plataforma (sin duplicación independiente)

- **Google Antigravity**: lee directamente `.agents/roles/ROLES.json` (y puede pasar el rol correspondiente a `define_subagent` / `invoke_subagent` cuando delegue subtareas).
- **OpenAI Codex**: utiliza los adaptadores generados automáticamente en `.codex/agents/<rol>.toml` mediante `python scripts/sync/sync_agent_infra.py --sync` (sin fijar modelo propietario; heredan el modelo configurado por el usuario).
- **GLM / Z.ai (ZCode)**: utiliza los adaptadores generados automáticamente en `.zcode/agents/<rol>.md` mediante `python scripts/sync/sync_agent_infra.py --sync` (respetando la restricción documentada de ZCode de no anidar subagentes y sin fijar modelo propietario).

> **Regla SSOT**: editar únicamente `.agents/roles/ROLES.json` y regenerar los adaptadores ejecutando `python scripts/sync/sync_agent_infra.py --sync`. Nunca editar manualmente los archivos generados bajo `.codex/agents/` ni `.zcode/agents/`.
