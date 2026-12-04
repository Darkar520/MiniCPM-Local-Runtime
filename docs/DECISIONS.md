# Registro de Decisiones Arquitectónicas (ADRs) — MiniCPM Local Runtime

> **Regla 19 (`AGENTS.md`)**: No descartar decisiones anteriores sin comprender su contexto. Las decisiones históricas nunca se borran; si cambian, se añade una nueva ADR marcando la anterior como `REEMPLAZADA por ADR-NNN`.

---

## ADR-001: Single Source of Truth con espejo verificado por SHA-256 para ZCode y sin enlaces simbólicos

- **Fecha**: 2026-12-04
- **Estado**: `ACEPTADA`
- **Contexto**: OpenAI Codex (Desktop `0.171.0-alpha.13.2`), Google Antigravity (`2.34.0`) y GLM/Z.ai vía ZCode (`4.0.0`) comparten el mismo repositorio en Windows 11. Antigravity y Codex moderno descubren `.agents/skills/` y `AGENTS.md` de forma nativa. ZCode 4.0.0 descubre `AGENTS.md` en la raíz, pero su ruta oficial documentada de skills de workspace es `.zcode/skills/`. Además, `git config` en esta máquina tiene `core.symlinks=false`.
- **Decisión**:
  1. Mantener `AGENTS.md`, `.agents/skills/` y `.agents/roles/ROLES.json` como únicas fuentes editables.
  2. No crear `GEMINI.md` ni `.codex/skills/` (redundantes: Antigravity y Codex consumen directamente `AGENTS.md` y `.agents/skills/`).
  3. No usar symlinks en Windows/Git.
  4. Generar y verificar deterministamente `.zcode/skills/`, `.zcode/agents/` y `.codex/agents/` mediante `scripts/sync/sync_agent_infra.py` respaldado por hashes SHA-256 en `.agents/manifests/agent_infra.manifest.json`.
- **Alternativas descartadas**:
  - Enlaces simbólicos Windows/Git (frágiles con `core.symlinks=false` y OneDrive).
  - Tres copias editables independientes por plataforma (deriva garantizada).
  - Daemon en segundo plano para sincronizar archivos (complejidad innecesaria).
- **Consecuencias**: Cualquier cambio en skills o roles exige ejecutar `python scripts/sync/sync_agent_infra.py --sync` y verificar `--check`; la deriva se detecta automáticamente con exit code `2`.

---

## ADR-002: Estrategia de incorporación futura de `OpenBMB/MiniCPM-V-Apps` sin repositorios Git anidados

- **Fecha**: 2026-12-04
- **Estado**: `ACEPTADA`
- **Contexto**: La fase preparatoria prohíbe iniciar la app o clonar masivamente repositorios, pero la inspección vía GitHub API de `OpenBMB/MiniCPM-V-Apps@a7e37b7f4d0e` reveló que el repositorio upstream ya contiene un `AGENTS.md` raíz (13 KB), `.gitignore`, `scripts/` y el submódulo `llama.cpp-omni`.
- **Decisión**:
  1. Inicializar este directorio como repositorio Git limpio en la rama `main` (evitando el default del sistema `RCICI-X`).
  2. Aislar nuestros scripts en subdirectorios `scripts/{diagnostics,validation,sync}/` para evitar colisiones con los scripts raíz upstream.
  3. Al recibir el prompt maestro, incorporar `OpenBMB/MiniCPM-V-Apps` mediante remoto solo-lectura en rama dedicada `integration/upstream-initial` (`git merge --allow-unrelated-histories --no-commit`), preservando nuestro `AGENTS.md` universal en la raíz, archivando el `AGENTS.md` upstream en `docs/upstream/UPSTREAM_MINICPM_V_APPS_AGENTS.md`, fusionando `.gitignore` e inicializando el submódulo `llama.cpp-omni` con `--depth 1 --single-branch`.
- **Alternativas descartadas**:
  - Clonar `MiniCPM-V-Apps` dentro de una subcarpeta con su propio `.git` (generaría repositorios anidados y rompería trazabilidad).
  - Esperar sin inicializar Git hasta después del prompt maestro (impediría versionar y coordinar la Fase 0).
- **Consecuencias**: Continuidad completa de historia Git desde Fase 0 y cero pérdida de documentación ni reglas al traer upstream.

---

## ADR-003: Preservación estricta del motor `tc-mb/llama.cpp-omni` y su ruta LES/MoE/LCO

- **Fecha**: 2026-12-04
- **Estado**: `ACEPTADA`
- **Contexto**: `MiniCPM5-15B-A2.5B Q3_gud-LCO` (~6.8 GB) funciona en el Huawei P50 Pro (8 GB RAM) gracias a las extensiones de `tc-mb/llama.cpp-omni` (LES, Expert Predictor, carga dinámica MoE, formato LCO y soporte omni), que no existen de forma equivalente en `ggml-org/llama.cpp` estándar.
- **Decisión**: Proteger `tc-mb/llama.cpp-omni` (rama `master`, submódulo oficial) como motor obligatorio del proyecto. Prohibir su reemplazo por `ggml-org/llama.cpp` convencional y requerir auditoría explícita de commits LES/MoE antes de avanzar el SHA del submódulo.
- **Alternativas descartadas**: Migrar a `ggml-org/llama.cpp` por mayor facilidad de servidor HTTP integrado (rompería LES/LCO y la viabilidad en 8 GB RAM).
- **Consecuencias**: El servidor HTTP local y las extensiones de runtime se diseñan sobre `llama.cpp-omni` usando `ggml-org/llama.cpp` únicamente como referencia conceptual de contratos API/SSE.

---

## ADR-004: Diferimiento deliberado de servidores MCP a nivel proyecto (`deferred_by_design`)

- **Fecha**: 2026-12-04
- **Estado**: `ACEPTADA`
- **Contexto**: La fase preparatoria y el desarrollo Android/NDK local requieren Git, GitHub CLI, ADB, Gradle, CMake, Python, Node y curl. Todas estas herramientas ya operan localmente (o se instalan vía Android SDK) de forma determinista y sin capas extra de red o procesos.
- **Decisión**: No activar servidores MCP obligatorios a nivel proyecto en Fase 0. Documentar el contrato lógico y mapeos futuros en `.agents/manifests/mcp.logical.json` y mantener intactos los MCP globales existentes de cada plataforma.
- **Alternativas descartadas**: Instalar servidores MCP redundantes (filesystem, git, github) que duplican herramientas nativas y añaden puntos de fallo y gestión de tokens.
- **Consecuencias**: Cero credenciales externas requeridas, arranque rápido en las tres plataformas y arquitectura lista para adoptar MCP solo cuando aporte ventaja demostrable.

---

## ADR-005: No instalar skills externas redundantes tras auditar `openai/skills`

- **Fecha**: 2026-12-04
- **Estado**: `ACEPTADA`
- **Contexto**: Se auditó el catálogo oficial completo [`openai/skills@49f948faa925`](https://github.com/openai/skills) (39 skills en `.curated` y 5 en `.system`) y la especificación [`agentskills/agentskills@83021e2be457`](https://github.com/agentskills/agentskills).
- **Decisión**: No importar skills externas al repositorio. Las 11 skills creadas en `.agents/skills/` cubren de forma exacta el dominio del proyecto (Android NDK/JNI, `llama.cpp-omni`/LES/MoE, Snapdragon 888/Adreno 660, API local OpenAI, background EMUI, ciclo de vida GGUF/LCO, testing/benchmarks, seguridad, coordinación multiagente, gestión de conocimiento e integración upstream), mientras que las skills de `openai/skills` están orientadas a otros ecosistemas (Figma, Notion, Cloudflare, Netlify, Vercel, ASP.NET, WinUI, etc.).
- **Alternativas descartadas**: Copiar colecciones genéricas de seguridad o skills globales de `~/.codex/skills` (1,460 entradas heterogéneas) al repositorio del proyecto.
- **Consecuencias**: Biblioteca liviana, 100% relevante, auditable y con bajo consumo de tokens en descubrimiento.

---

## ADR-006: Roles universales desacoplados de proveedor y generación controlada de subagentes

- **Fecha**: 2026-12-04
- **Estado**: `ACEPTADA`
- **Contexto**: El proyecto requiere 10 roles reutilizables asumibles por Codex, Antigravity o GLM/ZCode sin crear tres definiciones contradictorias ni atar un rol a una marca.
- **Decisión**: Definir los 10 roles una sola vez en `.agents/roles/ROLES.json`. Antigravity los consume directamente; para Codex y ZCode el sincronizador genera adaptadores ligeros (`.codex/agents/*.toml` y `.zcode/agents/*.md`) sin fijar modelos propietarios y validados por SHA-256.
- **Alternativas descartadas**: Escribir prompts de subagente independientes a mano para cada plataforma.
- **Consecuencias**: Un único punto de mantenimiento para responsabilidades, skills asociadas y permisos de solo lectura (`security-reviewer`).

---

## ADR-007: Mitigación de ruta OneDrive, espacios en el directorio y espacio limitado en `C:`

- **Fecha**: 2026-12-04
- **Estado**: `ACEPTADA`
- **Contexto**: El workspace preparatorio actual reside en `C:\Users\irisp\OneDrive\Escritorio\MiniCPM Local Runtime` (dentro de OneDrive, con espacios en el nombre y en una unidad `C:` con solo **6.02 GB libres**). En cambio, la unidad `E:` tiene **251.66 GB libres** y ya aloja `E:\AndroidToolchain` y `E:\Tools\jdk-21.0.12.1+1`.
- **Decisión**:
  1. Completar la Fase 0 en la carpeta actual solicitada por el usuario sin mover ni alterar carpetas externas sin autorización.
  2. Registrar formalmente el riesgo en `docs/RISKS.md` y exigir en scripts de diagnóstico la comprobación de espacio libre en `C:` y `E:`.
  3. Recomendar al iniciar Fase 1 (antes de clonar `MiniCPM-V-Apps`, compilar NDK/CMake o usar cachés Gradle) operar en una ruta corta sin espacios ni OneDrive en `E:` (p. ej. `E:\Projects\minicpm-local-runtime`) y configurar `GRADLE_USER_HOME` y el SDK/NDK íntegramente en `E:\AndroidToolchain`.
- **Alternativas descartadas**: Ignorar el límite de 6 GB en `C:` y compilar NDK/CMake dentro de OneDrive (fallos casi seguros por espacio insuficiente, bloqueos de sincronización y rutas con espacios en CMake/Ninja).
- **Consecuencias**: Fase 0 limpia en el directorio actual y transición segura y planificada a Fase 1.

---

## ADR-008: Servidor HTTP local embebido en Kotlin compartiendo instancia única de `llama.cpp-omni` (en lugar de proceso `llama-server` separado)

- **Fecha**: 2026-12-04
- **Estado**: `ACEPTADA`
- **Contexto**: La auditoría de `llama.cpp-omni/tools/server/` confirmó que el submódulo hereda `llama-server` (`server.cpp`, `server-context`, `cpp-httplib`), pero está diseñado como un ejecutable CLI autónomo que carga su propia instancia de `llama_model` (`LLAMA_BUILD_SERVER=OFF` en Android). En el Huawei P50 Pro (8 GB RAM) con `MiniCPM5-15B-A2.5B Q3_gud-LCO` (~6.8 GB), lanzar un segundo proceso o cargar una segunda copia del modelo provocaría OOM/LMK inmediato y violaría el requisito de motor compartido entre UI y API.
- **Decisión**:
  1. Implementar el servidor HTTP local (Fase 3) dentro del proceso Android (`BackgroundInferenceService`) en Kotlin/JVM con cola serializada (`GenerationScheduler`), compartiendo exactamente la misma instancia única de `llama_model`/`llama_context` que la interfaz de chat.
  2. Reutilizar desde JNI las piezas de `llama-common` ya enlazadas en `libminicpm_v_demo.so` (`common_chat_templates_*`, `common_grammar` para JSON Schema/Tool Calling, `common_params_sampling::reasoning_budget_tokens`, `llama_perf_context()`), evitando duplicar lógica crítica del motor.
- **Alternativas descartadas**:
  - Compilar y ejecutar el binario `llama-server` como subproceso separado (duplica RAM, rompe control Android de ciclo de vida/notificaciones/auth/multimodalidad).
  - Envolver `cpp-httplib` de `server-http.cpp` directamente vía JNI (acoplamiento frágil a internals de `tools/server`, peor integración con `AndroidKeystore`, lifecycle Android y depuración).
- **Consecuencias**: Instancia única compartida en RAM, cancelación de socket conectada directamente a `llama_set_abort_callback()`, seguridad nativa Android y menor superficie de conflicto con actualizaciones de `llama.cpp-omni`.

---

## ADR-009: Exponer Memory Saver (`moe_slot_bank > 0`), Expert Predictor y guardia crash-safe de `mmap` como controles de primera clase en Android

- **Fecha**: 2026-12-04
- **Estado**: `ACEPTADA`
- **Contexto**: La auditoría comparativa de `ModelInfo.kt:200` (Android) frente a `MiniCPMModelConst.swift:1391-1595` (iOS) y `llama.cpp-omni/include/llama.h:318-331,1022-1035` demostró que el motor ya implementa **Memory Saver** (`moe_slot_bank > 0`), **Expert Predictor** (`moe_expert_predictor`), **Lookahead Prefetch Depth** (`llama_set_moe_lookahead_prefetch_depth`) y **park/prewarm**, pero Android actualmente hardcodea `moeSlotBank = 0` (`Fastest` / full `mmap`), que en 8 GB RAM presenta riesgo de OOM/LMK bajo carga sostenida.
- **Decisión**: Priorizar en Fase 1 la exposición completa y validada de los controles reales de LES (`Memory Saver` vs `Fastest`, `moe_slot_bank`, `moe_expert_predictor`, `lookahead_prefetch_depth`, ventana decode) junto con un mecanismo de recuperación automática ante cierre LMK durante carga en modo `Fastest`, garantizando siempre `use_extra_bufts = false` para archivos LCO.
- **Alternativas descartadas**: Mantener `moeSlotBank = 0` fijo como en la demo Android actual (inestable en 8 GB al sumar `RuntimeService`, API local y contextos largos).
- **Consecuencias**: Estabilidad sustancialmente mayor en el Huawei P50 Pro sin modificar pesos ni sacrificar el formato LCO ni el motor `llama.cpp-omni`.

