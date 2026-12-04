# Adaptador de Plataforma — GLM / Z.ai (ZCode)

## Cliente real detectado en esta máquina

- **Cliente principal para GLM**: **ZCode 4.0.0** (`%LOCALAPPDATA%\Programs\ZCode\ZCode.exe`).
  - Proveedor verificado en `~/.zcode/v2/provider_config.json` (lectura sanitizada): `zai-api` (`Z.ai Coding Plan`), habilitado, con orden de modelos `GLM-5.4`, `GLM-5.3`, `GLM-5.3-Flash`.
- **Cliente secundario detectado (no configurado actualmente para GLM)**: **OpenCode 1.18.30** (`%APPDATA%\npm\opencode.ps1`), configurado actualmente en `~/.config/opencode/opencode.json` para el proveedor `anthropic` (`https://api.synterolink.com`). Se documenta como cliente secundario compatible con `AGENTS.md`, sin duplicar árboles `.opencode/skills/` mientras no se utilice con GLM.

## Mecanismos de descubrimiento en ZCode 4.0.0

| Componente | Ruta / mecanismo | Tipo |
| :--- | :--- | :--- |
| Instrucciones canónicas | `AGENTS.md` (raíz del repositorio) | Nativo (sin adaptador) |
| Skills de workspace | `.zcode/skills/<nombre>/SKILL.md` | **Espejo derivado verificado por SHA-256** desde `.agents/skills/` |
| Subagentes por rol | `.zcode/agents/<rol>.md` | Adaptador ligero generado desde `.agents/roles/ROLES.json` |
| Recarga en caliente | Comando `/reload` en el compositor de ZCode | Nativo de ZCode |
| Configuración global | `~/.zcode/` | No modificada (regla de aislamiento global) |

## Justificación del espejo verificado `.zcode/skills/`

1. La documentación oficial vigente de ZCode especifica `.zcode/skills/<skill-name>/SKILL.md` como ruta oficial de descubrimiento de skills a nivel workspace (invocables con `$<skill>` o automáticamente por descripción).
2. En esta estación Windows 11, Git tiene configurado `core.symlinks=false`, por lo que usar enlaces simbólicos entre `.zcode/skills/` y `.agents/skills/` rompería la portabilidad en Git y Windows.
3. Por ello, `scripts/sync/sync_agent_infra.py --sync` genera deterministamente `.zcode/skills/` desde `.agents/skills/` junto con el sello `.zcode/skills/.generated-from-agents-manifest.json`, y `scripts/sync/sync_agent_infra.py --check` falla con código de error `2` (`DRIFT`) si alguien edita manualmente un archivo derivado o modifica una skill canónica sin sincronizar.
4. **Sin colisión entre plataformas**: Antigravity y Codex no escanean `.zcode/skills/`, y ZCode descubre las 11 skills canónicas de forma inmediata al abrir la carpeta del proyecto.

## Reglas de uso con OpenCode (si llegara a emplearse en el futuro)

Si en algún momento se decide usar GLM mediante OpenCode en lugar de ZCode, OpenCode lee `AGENTS.md` de forma nativa y puede generar su espejo opcional con `python scripts/sync/sync_agent_infra.py --sync --include-opencode` (desactivado por defecto para evitar directorios innecesarios).
