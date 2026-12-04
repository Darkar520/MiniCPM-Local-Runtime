# Adaptador Derivado (ZCode 4.0.0 / GLM) — NO EDITAR MANUALMENTE

Los archivos en este directorio se generan automáticamente a partir de la fuente única de verdad:
- Skills canónicas: `.agents/skills/`
- Roles universales: `.agents/roles/ROLES.json`

Para regenerar tras editar la fuente canónica:

```powershell
python scripts/sync/sync_agent_infra.py --sync
```

Para verificar integridad SHA-256 y ausencia de deriva:

```powershell
python scripts/sync/sync_agent_infra.py --check
```
