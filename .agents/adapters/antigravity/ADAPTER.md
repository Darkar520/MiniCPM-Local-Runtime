# Adaptador de Plataforma — Google Antigravity

## Entorno detectado en esta máquina

- **Antigravity Desktop / IDE**: `Antigravity 2.34.0` (`%LOCALAPPDATA%\Programs\Antigravity`).
- **Antigravity CLI (`agy`)**: `1.3.4` (`%LOCALAPPDATA%\agy\bin\agy.exe`).
- **Documentación interna verificada**: `agy-customizations` (`SKILL.md`, `docs/rules.md`, `docs/skills.md`, `docs/json_configs.md`, `docs/mcp_servers.md`, `docs/hooks.md`).

## Mecanismos de descubrimiento usados

| Componente | Ruta / mecanismo | Tipo |
| :--- | :--- | :--- |
| Instrucciones canónicas | `AGENTS.md` (raíz del repositorio; < 20 KB, dentro del límite por archivo de `24,000` bytes) | Nativo (sin adaptador) |
| Skills canónicas | `.agents/skills/<nombre>/SKILL.md` (carga progresiva automática) | Nativo (sin copia duplicada) |
| Roles universales | `.agents/roles/ROLES.json` (consumo directo para `define_subagent` / `invoke_subagent`) | Nativo (sin adaptador) |
| Configuración global | `~/.gemini/config/` | No modificada (regla de aislamiento global) |

## Decisiones de diseño del adaptador

1. **No se crea `GEMINI.md`**: Antigravity descubre `AGENTS.md` de forma nativa y deduplica reglas por ruta resuelta (`docs/rules.md`). Crear un `GEMINI.md` adicional no es necesario y se evita conforme a la regla de crear adaptadores únicamente cuando exista necesidad comprobada.
2. **No se crean directorios heredados `.agent/` ni `.agents/rules/` redundantes**: la estructura canónica `.agents/skills/` + `AGENTS.md` es la ubicación de primera clase en Antigravity 2.x.
3. **No se añaden hooks ni MCP a nivel proyecto en fase preparatoria**: ver `.agents/manifests/mcp.logical.json`. Si se requieren en fases funcionales, se declararán desde manifiestos canónicos sin almacenar secretos en Git.
4. **Cuidado con reglas globales existentes**: el usuario mantiene reglas globales de otro ecosistema (`qicn-user-workflow`) en `~/.gemini/config/plugins/`. En sesiones dentro de `MiniCPM Local Runtime`, las reglas de workspace (`AGENTS.md` en la raíz de este proyecto) delimitan estrictamente el ámbito al presente repositorio sin mezclar artefactos de otros proyectos.
