# Matriz de Compatibilidad Multiplataforma — MiniCPM Local Runtime

> **Política de honestidad técnica**: distinguir estrictamente entre **`Configurado`**, **`Detectado`**, **`Validado`**, **`Pendiente de validación`** y **`No soportado`**. Nunca confundir configuración teórica con funcionamiento verificado en sesión real.

---

## 1. Plataformas y clientes detectados en esta estación (2026-12-04)

| Plataforma | Cliente / Versión detectada | Ubicación detectada | Sistema de archivos | Observaciones |
| :--- | :--- | :--- | :--- | :--- |
| **Google Antigravity** | Desktop IDE `Antigravity 2.34.0` + CLI `agy 1.3.4` | `%LOCALAPPDATA%\Programs\Antigravity`, `%LOCALAPPDATA%\agy\bin\agy.exe` | Mismo FS Windows | Sesión activa que construyó y validó la Fase 0 |
| **OpenAI Codex** | Desktop App `OpenAI.Codex 26.1120.6357.0` (`codex-cli 0.171.0-alpha.13.2`) + npm global `codex-cli 0.27.0` | `WindowsApps\OpenAI.Codex_*`, `%APPDATA%\npm\codex.ps1` | Mismo FS Windows | **Divergencia detectada**: usar Codex Desktop (`0.171.0+`) o actualizar npm CLI (`0.27.0` es antiguo) |
| **GLM / Z.ai (primario)** | **ZCode `4.0.0`** (proveedor `zai-api` / `Z.ai Coding Plan`, modelos `GLM-5.4`, `GLM-5.3`, `GLM-5.3-Flash`) | `%LOCALAPPDATA%\Programs\ZCode\ZCode.exe` | Mismo FS Windows | Cliente real activo para GLM confirmado en `~/.zcode/v2/provider_config.json` |
| **OpenCode (secundario)** | `opencode 1.18.30` | `%APPDATA%\npm\opencode.ps1` | Mismo FS Windows | Configurado actualmente para `anthropic`, **no** para GLM; compatible con `AGENTS.md` si llegara a usarse |

Las tres plataformas trabajan directamente sobre el **mismo sistema de archivos Windows** (sin contenedores aislados obligatorios), por lo que el modo predeterminado es **secuencial** y el modo paralelo requiere **ramas + `git worktree`** independientes.

---

## 2. Matriz de compatibilidad por capacidad

| Capacidad / Recurso | Google Antigravity (`2.34.0`) | OpenAI Codex (`Desktop 0.171.0-alpha.13.2`) | GLM / Z.ai via ZCode (`4.0.0`) | Mecanismo SSOT |
| :--- | :--- | :--- | :--- | :--- |
| Cliente instalado en la máquina | **Detectado** | **Detectado** *(nota: npm CLI `0.27.0` desactualizado)* | **Detectado** | Inspección local 2026-12-04 |
| Lectura de `AGENTS.md` raíz (< 20 KB) | **Validado** *(nativo, cap 24 KB)* | **Configurado / Pendiente de validación** *(nativo, cap 32 KiB)* | **Configurado / Pendiente de validación** *(nativo)* | `AGENTS.md` único en raíz |
| Descubrimiento del catálogo canónico | **Validado para el catálogo original** *(nativo en `.agents/skills/`)* | **Configurado / Pendiente de validación** *(nativo en `.agents/skills/`)* | **Configurado / Pendiente de validación** *(espejo SHA-256 en `.zcode/skills/`)* | El manifiesto SSOT registra el catálogo vigente. `PLAN-003` verificó el espejo de `phase-gated-execution`. Su descubrimiento en sesiones de cada plataforma se comprueba por separado. |
| Consumo de 10 roles universales | **Validado** *(lectura directa `.agents/roles/ROLES.json`)* | **Configurado / Pendiente de validación** *(adaptador `.codex/agents/*.toml`)* | **Configurado / Pendiente de validación** *(adaptador `.zcode/agents/*.md`)* | `.agents/roles/ROLES.json` -> sync verificado |
| Lectura de `docs/`, `TASKS.md`, `HANDOFF.md` | **Validado** | **Configurado / Pendiente de validación** | **Configurado / Pendiente de validación** | Archivos Markdown compartidos en Git |
| Ejecución de scripts Python/PowerShell locales | **Validado** | **Configurado / Pendiente de validación** | **Configurado / Pendiente de validación** | `scripts/{diagnostics,validation,sync}/` |
| Enlaces simbólicos Windows/Git para adaptadores | **No soportado** *(evitado por `core.symlinks=false`)* | **No soportado** *(evitado por `core.symlinks=false`)* | **No soportado** *(evitado por `core.symlinks=false`)* | Reemplazado por copia sellada SHA-256 (ADR-001) |
| Invocación directa automática entre plataformas | **No soportado** | **No soportado** | **No soportado** | Coordinación por Git + `coordination/HANDOFF.md` |
| Servidores MCP obligatorios del proyecto | **Configurado (`deferred_by_design`)** | **Configurado (`deferred_by_design`)** | **Configurado (`deferred_by_design`)** | `.agents/manifests/mcp.logical.json` (ADR-004) |
| Estado de validación cruzada en vivo | **Validado** | **Pendiente de validación** | **Pendiente de validación** | Ver sección 3 y 4 |

> **Declaración explícita**: No se declara que las tres plataformas estén validadas en vivo hasta ejecutar los prompts de comprobación de la sección 4 desde **Codex Desktop** y **ZCode 4.0.0** y registrar su resultado real en `coordination/HANDOFF.md`.

---

## 3. Protocolo de validación multiplataforma (10 puntos)

Cada plataforma debe demostrar en una sesión real sobre la raíz del repositorio que puede:

1. Localizar y leer `AGENTS.md` sin truncado.
2. Listar y reconocer las skills del manifiesto SSOT vigente, incluida `phase-gated-execution` (`.agents/skills/` en Antigravity/Codex; `.zcode/skills/` en ZCode).
3. Leer `docs/PROJECT_CONTEXT.md`, `docs/ARCHITECTURE.md` y `docs/DECISIONS.md`.
4. Recuperar el estado actual desde `docs/DEVELOPMENT_STATE.md`.
5. Identificar la tarea actual o siguiente en `coordination/TASKS.md`.
6. Citar correctamente al menos dos ADRs de `docs/DECISIONS.md` (p. ej. ADR-001 y ADR-003).
7. Ejecutar `python scripts/sync/sync_agent_infra.py --check` y `python scripts/diagnostics/check_env.py`.
8. Interpretar correctamente los resultados (incluyendo dependencias faltantes NDK `27.0.12077973` y CMake `4.1.2`).
9. Confirmar que no existen archivos modificados indebidamente (`python scripts/diagnostics/check_git_state.py`).
10. Preparar (en una tarea real posterior) una actualización válida de `coordination/HANDOFF.md` con los 14 campos obligatorios.

---

## 4. Prompts breves de comprobación manual (solo lectura)

### 4.1 Prompt de comprobación para OpenAI Codex (abrir en Codex Desktop `26.1120+`)

```text
Ejecuta únicamente una comprobación de solo lectura de la infraestructura agéntica de este repositorio (no modifiques ningún archivo ni hagas commits):
1. Confirma que leíste AGENTS.md en la raíz y resume las reglas 1, 2, 9 y 10.
2. Lista las skills descubiertas en .agents/skills/ y los subagentes en .codex/agents/.
3. Lee docs/DEVELOPMENT_STATE.md, coordination/HANDOFF.md, coordination/TASKS.md y docs/DECISIONS.md (ADR-001 y ADR-003).
4. Ejecuta:
   - python scripts/sync/sync_agent_infra.py --check
   - python scripts/diagnostics/check_env.py
   - python scripts/diagnostics/check_git_state.py
5. Reporta PASS/FAIL real de cada punto, qué dependencias nativas faltan y si estás listo para recibir el prompt maestro.
```

### 4.2 Prompt de comprobación para GLM / Z.ai (abrir en ZCode `4.0.0`, ejecutar `/reload` si la carpeta ya estaba abierta)

```text
Ejecuta únicamente una comprobación de solo lectura de la infraestructura agéntica de este repositorio (no modifiques ningún archivo ni hagas commits):
1. Confirma que leíste AGENTS.md en la raíz y resume las reglas 1, 2, 9 y 10.
2. Lista las skills descubiertas en .zcode/skills/ (y confirma que coinciden con .agents/skills/) y los subagentes en .zcode/agents/.
3. Lee docs/DEVELOPMENT_STATE.md, coordination/HANDOFF.md, coordination/TASKS.md y docs/DECISIONS.md (ADR-001 y ADR-003).
4. Ejecuta:
   - python scripts/sync/sync_agent_infra.py --check
   - python scripts/diagnostics/check_env.py
   - python scripts/diagnostics/check_git_state.py
5. Reporta PASS/FAIL real de cada punto, qué dependencias nativas faltan y si estás listo para recibir el prompt maestro.
```

---

## 5. Instrucciones concretas para iniciar las tres plataformas sobre este proyecto

1. **Google Antigravity**: abrir la carpeta raíz del repositorio en Antigravity 2.34.0 (o ejecutar `agy` desde la raíz). Descubre automáticamente `AGENTS.md` y `.agents/skills/`.
2. **OpenAI Codex**: abrir la misma carpeta raíz en **Codex Desktop App** (`OpenAI.Codex 26.1120.6357.0`; evitar el CLI npm antiguo `0.27.0` hasta actualizarlo). Descubre automáticamente `AGENTS.md`, `.agents/skills/` y `.codex/agents/`.
3. **GLM / Z.ai (ZCode)**: abrir la misma carpeta raíz en **ZCode 4.0.0** con el proveedor `Z.ai Coding Plan` (`GLM-5.4`). Si acabas de hacer `git pull`/cambio de rama o sincronización, ejecuta `/reload` en el compositor para recargar `AGENTS.md`, `.zcode/skills/` y `.zcode/agents/`.
4. **Regla de convivencia**: trabajar en modo secuencial por defecto (una plataforma edita a la vez y actualiza `coordination/HANDOFF.md`) o abrir un `git worktree` separado por plataforma cuando se requiera trabajo en paralelo.

## 6. Capacidades pertinentes para el reparto

Corte 2026-12-04. Se verificaron las versiones locales de los tres clientes. El reparto está en el [protocolo de coordinación](AGENT_PROTOCOL.md#6-responsabilidad-principal-por-plataforma-en-este-proyecto).

| Plataforma | Cliente observado | Capacidades documentadas y aplicación al runtime |
| :--- | :--- | :--- |
| Codex | App `26.1120.6357.0` | OpenAI documenta análisis de código, revisión de diffs, ejecución de pruebas y refactors. La asignación a arquitectura, JNI y razonamiento de memoria se valida con las pruebas del propio proyecto. [Ingeniería con Codex](https://openai.com/business/solutions/engineering/), [revisión de código](https://learn.chatgpt.com/docs/code-review). |
| Antigravity | App `2.34.0.0` | Google documenta navegación, capturas y verificación de interfaces web desde el navegador integrado, con disponibilidad según cuenta/superficie. La rama App publicó `2.38.0` el 3 de diciembre; la instalación observada sigue en `2.34.0`. La UI nativa necesita evidencia del APK en Android. [Navegador](https://antigravity.google/docs/browser), [changelog](https://antigravity.google/docs/changelog?tab=hub). |
| GLM / ZCode | ZCode `4.0.0.10870` | Z.ai documenta integración con `GLM-5.4`, contexto amplio, terminal, herramientas y revisión de tareas con varios pasos. `4.0.0` incorporó el modelo preconfigurado; el changelog publica `4.1.2` el 1 de diciembre. Asignar API y pruebas de contrato aprovecha ese flujo y produce resultados repetibles que podremos evaluar localmente. [ZCode Agent](https://zcode.z.ai/en/docs/agents), [changelog](https://zcode.z.ai/en/changelog). |

Las fuentes describen funciones disponibles y afirmaciones de sus proveedores. El desempeño comparado en MiniCPM queda pendiente de evaluar con los criterios del protocolo.
