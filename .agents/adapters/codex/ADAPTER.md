# Adaptador de Plataforma — OpenAI Codex

## Entorno detectado en esta máquina

- **Codex Desktop App**: `OpenAI.Codex` `26.1120.6357.0` + `OpenAI.CodexPrimaryRuntime` `26.1130.87.0` (incluye binario CLI `codex-cli 0.171.0-alpha.13.2`).
- **Codex CLI global (npm)**: `codex-cli 0.27.0` (`%APPDATA%\npm\codex.ps1`).
- **Advertencia de versión**: el CLI global npm (`0.27.0`) es significativamente anterior al runtime empaquetado en Codex Desktop (`0.171.0-alpha.13.2`, que incorpora comandos modernos `agents`, `review`, `plugin`, `doctor`, `features` y soporte completo de `.agents/skills/` y `.codex/agents/`). Para este proyecto, **usar Codex Desktop App o actualizar el CLI npm** antes de operar desde terminal.

## Mecanismos de descubrimiento usados

| Componente | Ruta / mecanismo | Tipo |
| :--- | :--- | :--- |
| Instrucciones canónicas | `AGENTS.md` (raíz del repositorio; ~10 KB, muy por debajo del presupuesto por defecto de 32 KiB) | Nativo (sin adaptador) |
| Skills canónicas | `.agents/skills/<nombre>/SKILL.md` | Nativo (sin copia duplicada) |
| Subagentes por rol | `.codex/agents/<rol>.toml` | Adaptador ligero generado desde `.agents/roles/ROLES.json` |
| Configuración global de usuario | `~/.codex/config.toml` | No modificada (regla de aislamiento global) |

## Decisiones de diseño del adaptador

1. **No se duplica conocimiento en `.codex/skills/`**: Codex moderno descubre `.agents/skills/` directamente desde el directorio de trabajo hasta la raíz del repositorio Git.
2. **No se versiona un `.codex/config.toml` restrictivo**: evitar sobrescribir preferencias locales del usuario (`model`, `approval_policy`, `sandbox_mode`, plugins) ni fijar rutas absolutas de máquina.
3. **Subagentes generados y auditables**: `.codex/agents/*.toml` se generan exclusivamente con `python scripts/sync/sync_agent_infra.py --sync` y solo enlazan a `AGENTS.md`, `docs/` y `.agents/skills/`.
4. **Sin MCP obligatorio a nivel proyecto**: ver `.agents/manifests/mcp.logical.json`. Si en una fase futura se añade MCP, se mapeará a bloques `[mcp_servers.<id>]` desde la configuración lógica común sin credenciales versionadas.

## Validación manual recomendada desde Codex

Abrir este directorio en **Codex Desktop App** (o con `codex.exe` `0.171.0+`) y ejecutar el prompt de verificación de `docs/PLATFORM_COMPATIBILITY.md`.
