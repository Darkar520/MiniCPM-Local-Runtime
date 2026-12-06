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

**Nota de evidencia de PLAN-001 (2026-12-04).** Las consecuencias de ADR-008 y ADR-009 sobre OOM/LMK y estabilidad son hipótesis de diseño. Ni el tamaño de archivo ni la coexistencia de dos procesos cuantifican por sí mismos memoria residente. Se conservan el contrato de instancia compartida y los modos LES, sujetos a medición y controles de las Fases 1–3. [Auditoría](IMPLEMENTATION_AUDIT.md).

## ADR-010: Perfiles de rendimiento persistentes en laboratorio

- **Estado**. Implementación de laboratorio en revisión. Aceptación física pendiente.
- **Decisión**. Mostrar Rendimiento máximo, Normal y Ahorro en los ajustes de la variante de laboratorio. Cada perfil guarda sus propios controles de runtime y se activa con una acción de aplicación explícita. Normal utiliza las preferencias históricas en su ruta original. Máximo y Ahorro parten de la configuración Normal cuando aún no tienen ajustes guardados. La pantalla distingue el perfil editado del guardado y conserva el recibo nativo de la configuración efectiva.
- **Transiciones**. Aplicar en vivo exige que los parámetros estructurales sean compatibles con el contexto cargado. Las recargas guardan el nuevo perfil después de que el modelo vuelva a cargar. Si no hay un modelo disponible, Guardar deja seleccionada la configuración para la próxima carga. La recarga por SAF inspecciona y carga el mismo descriptor. Una importación SAF nueva cambia la URI seleccionada después de cargar. Para aplicar en vivo, el motor compara bajo su mutex la estructura solicitada en la carga que tuvo éxito, conservando aparte el valor efectivo si el backend lo ajustó. Cada perfil conserva hilos, afinidad, microbatch, LES, contexto y ajustes de inferencia que ya existen en el runtime.
- **Evaluación**. Rendimiento máximo se calibrará por decode sostenido y TTFT bajo las restricciones de calidad y del sistema. Normal conserva los ajustes previos del usuario. Ahorro deberá separar reducción de memoria de reducción de energía por token. Los candidatos de laboratorio pueden editarse, y los valores recomendados requieren la evidencia de las puertas G/K. Los perfiles respetan la regulación térmica de Android. [Thermal API](https://developer.android.com/games/optimize/adpf/thermal) · [Protocolo experimental](../benchmarks/protocols/benchmark_protocol.v1.md).

## ADR-011: Cierre verificable de fases y admisión física de contexto

- **Fecha y estado**. 2026-12-05. Aceptada para el plan. La implementación y aceptación de runtime quedan en sus fases.
- **Decisión de gobernanza**. Las tres plataformas usan la misma [skill de fases](../.agents/skills/phase-gated-execution/SKILL.md). El [roadmap](ROADMAP.md#control-de-avance-por-fases) conserva el orden y los criterios. El [tablero](../coordination/TASKS.md) conserva responsables, estado y resultados por criterio. Una orden explícita de adelanto habilita únicamente la ejecución aislada con un worktree. Las remediaciones reabren los criterios afectados. Antigravity certifica evidencia, restauración y autorización de avance.
- **Decisión de contexto**. Admitir `n_ctx` por capacidades del modelo y del motor, coste incremental en las condiciones presentes y margen calibrado del dispositivo. `max_tokens` queda como presupuesto por solicitud, subordinado al contexto efectivo libre. La [especificación física](UNIVERSAL_EDGE_RUNTIME_SPEC.md#41-admisión-física-de-contexto-y-límite-de-generación) define cálculo, límites y aceptación. `FUNC-001` entrega el contrato y el primer recorrido Omni. `FUNC-004` y `FUNC-005` lo extienden a motores, formatos KV y perfiles validados.
- **Decisión sobre STRATA**. Tomar las cuatro técnicas como hipótesis de diseño por modelo, tal como las ubica el [roadmap](ROADMAP.md#técnicas-inspiradas-en-strata). La referencia externa corresponde a otro motor y plataformas de escritorio. Cualquier adaptación exige revisión, licencia, control negativo y validación por puerta. Se conserva ADR-003 y el pin Omni. [Notas técnicas de Strata v0.2.26](https://github.com/Niko1221/Strata/blob/v0.2.26/docs/DETAILS.md) · [Publicación de la versión](https://github.com/Niko1221/Strata/releases/tag/v0.2.26).
- **Alcance respecto a ADR-009 y ADR-010**. Se mantiene la consolidación de LES/Q3_gud-LCO en Fase 1 y su guardia de recuperación. La ventana persistente y el prefetch experimental requieren admisión física y evidencia de Fase 5. El perfil inicial conserva la precisión KV y sus protecciones. Los tres perfiles de ADR-010 se calibran bajo G/J/K según su alcance.
- **Alternativas evaluadas**. Una regla extensa en `AGENTS.md` mezclaría política con procedimiento. Documentar cada plataforma por separado produciría deriva. Un tope global para el contexto ignora la geometría y el estado de memoria. Se usa una regla breve, una skill compartida y un calculador que puede rechazar por presupuesto o capacidad.

## ADR-012: Secuencia MiniCPM5 → Qwen4 y especulación por evidencia

- **Fecha y estado**. 2026-12-05. Aceptada para el plan por decisión del usuario. Sustituye el orden histórico MiniCPM → Prism/Bonsai → Qwen4. Se retiran `BONSAI-001`, los perfiles asociados y el alcance de Puerta E. Los archivos de auditoría y los controles de rechazo de formatos incompatibles conservan su valor histórico y defensivo.
- **Orden aprobado**. Consolidar y optimizar MiniCPM5 fase por fase, con resultados comparables de `LAB-001/002/003`. Tras el veredicto del tramo MiniCPM de Fase 5, el siguiente frente de modelo es Qwen4. El plan mantiene motor Qwen4 aislado, inventario y medición de presupuesto físico antes de probar `QWEN-002`. La decisión de alcance no implica que los otros modelos sean inviables en cualquier dispositivo.
- **Puerta B**. Fase 4 demuestra importación, configuración, cambio de modelo y liberación en Omni. El intercambio de dos motores se verifica físicamente después de C con Omni y Qwen4. Solo entonces se puede declarar compatibilidad de intercambio. Así se preserva la exigencia de evidencia sin depender de Qwen4 para entrar a su propia fase.
- **Especulación**. El [inventario del pin](CAPABILITY_MATRIX.md#especulación-en-llama-common) distingue propuestas n-gram sin pesos de borrador y modos que requieren borrador/cabezal compatible y presupuesto en 8 GB. [LAB-003](ROADMAP.md#decodificación-especulativa-de-minicpm5-en-lab-003) evalúa n-gram en MiniCPM5 primero. Puerta K exige Clase C, unión de expertos y control adaptativo de `k` con mejora repetible antes de ofrecer el modo en `FUNC-005`.

## ADR-013: Admisión de DSpark y propuesta especulativa secuencial

- **Fecha y estado**. 2026-12-05. Aceptada para el plan. El [adjunto DSpark publicado](REFERENCES.md#artefacto-oficial-minicpm5-dspark) entra en el inventario. La integración y las puertas físicas quedan pendientes. Se conserva el orden MiniCPM5 → Qwen4 de ADR-012.
- **Contrato**. Fase 4 admite adjuntos verificados por objetivo, identidad, vocabulario, rasgos y presupuesto. `LAB-003` ensaya n-gram primero. Tras admitir el auxiliar, permite una cadena con un solo borrador entrenado por familia y primer resultado por secuencia. El [diseño de K](ROADMAP.md#decodificación-especulativa-de-minicpm5-en-lab-003) distingue coste de actualización de estado, propuesta y verificación.
- **Promoción**. `FUNC-005` requiere equivalencia de Clase C, ganancia neta sostenida y margen térmico y de memoria por perfil. El tamaño GGUF sirve para cribado. El presupuesto final se calibra con la huella incremental y la presión del dispositivo en cada modo. Un adjunto presente en el catálogo habilita su identificación y evaluación en fase, no su carga por defecto.
