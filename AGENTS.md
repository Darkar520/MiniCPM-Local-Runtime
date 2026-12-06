# AGENTS.md — MiniCPM Local Runtime

> Contrato universal de ingeniería (Single Source of Truth) para **OpenAI Codex**, **Google Antigravity** y **GLM / Z.ai (ZCode)**.
> Este archivo define las invariantes, restricciones y protocolos obligatorios del proyecto. Los procedimientos especializados viven en `.agents/skills/` y la documentación técnica detallada en `docs/`.

---

## 1. Objetivo general y alcance

Transformar la aplicación oficial Android de [`OpenBMB/MiniCPM-V-Apps`](https://github.com/OpenBMB/MiniCPM-V-Apps) (respaldada por [`tc-mb/llama.cpp-omni`](https://github.com/tc-mb/llama.cpp-omni)) en **MiniCPM Local Runtime**: una plataforma local de inferencia IA en Android modular, configurable, interoperable y optimizada para hardware móvil con memoria limitada.

- **Estado y fase activa**: consultar [el plan](docs/ROADMAP.md#control-de-avance-por-fases), [el tablero](coordination/TASKS.md) y [la evidencia vigente](docs/DEVELOPMENT_STATE.md). La [especificación maestra](docs/UNIVERSAL_EDGE_RUNTIME_SPEC.md) define el contrato técnico.
- **Fuente única de verdad (SSOT)**: Todo conocimiento persistente, reglas, skills, decisiones, tareas y evidencias reside en archivos versionados en Git dentro de este repositorio. Ninguna plataforma puede depender de su memoria conversacional.

---

## 2. Restricciones técnicas críticas (hardware y motor)

- **Dispositivo de validación principal**: Huawei P50 Pro — Qualcomm Snapdragon 888 (ARMv8.2-a: `dotprod`, `fp16`; **sin** `i8mm`/`bf16`), GPU Adreno 660, **8 GB de RAM**, Android 12 / EMUI, arquitectura `arm64-v8a`, almacenamiento interno limitado.
- **Modelo de referencia**: `MiniCPM5-15B-A2.5B Q3_gud-LCO` (~6.8 GB), verificado por hash y ejecutado en `.lab` en el P50 Pro. La [línea base](docs/PERFORMANCE_BASELINE.md) conserva por separado el piloto oficial y la identidad pendiente de su archivo privado.
- **Motor protegido**: `tc-mb/llama.cpp-omni` con **LES** (Lookahead Expert Scheduling), **Expert Predictor**, carga dinámica **MoE** y formato **LCO**. Preservar estas capacidades es una restricción dura de arquitectura.
- **Requisitos upstream verificados** (`OpenBMB/MiniCPM-V-Apps@a7e37b7f4d0e`): `compileSdk 36 (minor 1)`, `minSdk 24`, `targetSdk 36`, `abiFilters = arm64-v8a`, `ndkVersion = 27.0.12077973`, CMake `4.1.2` en `app/build.gradle.kts` (el README upstream aún menciona `3.22.1`), AGP `9.1.1`, Gradle wrapper `9.3.1`, página flexible 16 KB (`-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON`).

---

## 3. Reglas obligatorias (21 invariantes no negociables)

1. **Preservar `llama.cpp-omni` y LES**: mantener intactos Lookahead Expert Scheduling, Expert Predictor, carga dinámica MoE y soporte LCO.
2. **No sustituir el motor especializado por `llama.cpp` convencional**: nunca reemplazar `llama.cpp-omni` por upstream `ggml-org/llama.cpp` sin verificación explícita de paridad omni/LES/LCO y decisión aprobada en `docs/DECISIONS.md`.
3. **No modificar los pesos originales de los modelos**: los archivos GGUF/LCO de referencia son inmutables.
4. **No introducir funcionalidades ficticias**: prohibido simular endpoints, métricas, aceleradores o modos no implementados.
5. **No crear parámetros de configuración sin efecto real**: todo parámetro expuesto en UI, config o API debe propagarse y verificarse hasta la capa nativa o de runtime correspondiente.
6. **No aumentar innecesariamente el consumo de RAM**: toda asignación de buffers, caché KV, hilos o servicios debe presupuestarse respecto al límite físico de 8 GB (RAM utilizable real menor bajo Android 12/EMUI).
7. **No duplicar archivos GGUF de varios gigabytes sin justificación**: evitar copias redundantes en almacenamiento interno o durante importación (usar referencias/FD nativos o movimiento controlado).
8. **No inventar resultados experimentales**: distinguir siempre entre **medido**, **estimado** y **teórico**; marcar explícitamente los datos desconocidos o pendientes.
9. **No confundir compilación con validación funcional**: un `assembleDebug` verde solo prueba compilación, nunca ejecución correcta de inferencia ni estabilidad.
10. **No confundir validación en emulador con validación en hardware físico**: solo las pruebas sobre dispositivo ARM64 físico (Huawei P50 Pro) certifican rendimiento, memoria, temperatura y comportamiento en segundo plano bajo EMUI.
11. **No reducir automáticamente la precisión del modelo para mejorar métricas**: prohibido degradar cuantización, contexto o precisión de forma silenciosa.
12. **No introducir cambios masivos sin puntos de restauración**: crear commits atómicos o ramas/tags de respaldo antes de refactorizaciones amplias.
13. **No modificar archivos ajenos al ámbito de la tarea**: respetar estrictamente el alcance definido en `coordination/TASKS.md`.
14. **No sobrescribir trabajo realizado por otro agente**: revisar `git status`, `git log` y `coordination/HANDOFF.md` antes de editar.
15. **No exponer servicios de red automáticamente**: todo futuro servidor HTTP local debe quedar desactivado por defecto y enlazado a `127.0.0.1` salvo activación explícita del usuario con autenticación.
16. **No registrar secretos, credenciales ni información sensible**: prohibido escribir API keys, tokens, keystores o datos personales en código, logs o archivos versionados.
17. **No ejecutar scripts externos sin inspección previa**: leer y auditar cualquier script o dependencia externa antes de ejecutarlo.
18. **No asumir capacidades de una dependencia sin verificar su documentación o código**: comprobar la revisión exacta instalada o pineada antes de diseñar sobre ella.
19. **No descartar decisiones arquitectónicas anteriores sin comprender su contexto**: consultar `docs/DECISIONS.md` antes de proponer cambios estructurales; toda reversión exige una nueva ADR justificada.
20. **No depender exclusivamente de la memoria conversacional**: toda decisión, hallazgo, bloqueo y estado técnico debe quedar reflejado en los archivos del repositorio.
21. **Actualizar el estado persistente al finalizar cada sesión de trabajo**: cerrar toda sesión actualizando `coordination/HANDOFF.md`, `coordination/TASKS.md` y, cuando corresponda, `docs/DEVELOPMENT_STATE.md`.

---

## 4. Convenciones de ingeniería y estructura SSOT

- **Instrucciones canónicas**: `AGENTS.md` (este archivo; mantener < 20 KB para evitar truncado en Antigravity [límite 24 KB] y Codex [32 KiB]).
- **Skills canónicas**: `.agents/skills/<nombre>/SKILL.md` (estándar `agentskills.io`). Cargar bajo demanda según el dominio de la tarea.
- **Adaptadores derivados**: si una plataforma requiere una ruta específica (ej. `.zcode/skills/` para ZCode 4.0.0 o `.codex/agents/` para subagentes de Codex), los archivos derivados se generan únicamente mediante `python scripts/sync/sync_agent_infra.py --sync` y se verifican con `--check`. **Nunca editar manualmente archivos derivados.**
- **Documentación modular**: `docs/` (`PROJECT_CONTEXT.md`, `ARCHITECTURE.md`, `DEVELOPMENT_STATE.md`, `ROADMAP.md`, `DECISIONS.md`, `CAPABILITY_MATRIX.md`, `RISKS.md`, `TESTING.md`, `PERFORMANCE_BASELINE.md`, `REFERENCES.md`, `AGENT_PROTOCOL.md`, `PLATFORM_COMPATIBILITY.md`).
- **Coordinación**: `coordination/TASKS.md`, `coordination/HANDOFF.md`, `coordination/history/`.
- **Roles universales**: `.agents/roles/` (asumibles por Codex, Antigravity o GLM según tarea y herramientas).
- **Idioma**: documentación técnica e informes en español claro; identificadores técnicos, código, rutas, comandos, banderas CMake/Gradle y salidas de verificadores en inglés/verbatim.

---

## 5. Protocolo obligatorio de inicio de sesión

Al iniciar cualquier sesión en Codex, Antigravity o GLM/ZCode (detalle completo en `docs/AGENT_PROTOCOL.md`):

1. Leer `AGENTS.md` y confirmar la raíz efectiva del repositorio.
2. Ejecutar `git status -sb` y `git log -n 5 --oneline` (detectar rama, commit base y trabajo sin consolidar).
3. Leer `docs/DEVELOPMENT_STATE.md`, `coordination/HANDOFF.md` y `coordination/TASKS.md`.
4. Consultar las ADRs relevantes en `docs/DECISIONS.md` y riesgos en `docs/RISKS.md`.
5. Activar únicamente las skills pertinentes de `.agents/skills/` (carga progresiva).
6. Ejecutar `python scripts/sync/sync_agent_infra.py --check` si se modificó o sospecha deriva en infraestructura agéntica, y `python scripts/diagnostics/check_env.py` si la tarea requiere compilación o ADB.
7. Si existe discrepancia entre código/Git y documentación, **registrarla antes de implementar**. No sobrescribir cambios locales ni cambiar de rama destructivamente.

---

## 6. Protocolo obligatorio de cierre de sesión

Antes de concluir cualquier tarea:

1. Ejecutar las validaciones aplicables al alcance modificado (y `python scripts/sync/sync_agent_infra.py --check` si se tocaron reglas, skills, roles, docs o adaptadores).
2. Registrar comandos ejecutados y resultados reales (exit code + resumen verificable).
3. Actualizar `coordination/TASKS.md`, `docs/DECISIONS.md` (si hubo decisión nueva), `docs/DEVELOPMENT_STATE.md` (si cambió el estado técnico) y `coordination/HANDOFF.md` con todos los campos obligatorios.
4. No marcar tareas como completadas sin evidencia reproducible. Indicar explícitamente el commit/referencia y el siguiente paso concreto.

---

## 7. Coordinación, Git, seguridad y prevención de regresiones

- **Modo secuencial (predeterminado)** cuando las tres plataformas comparten el mismo directorio de trabajo: una plataforma actúa, valida y actualiza `HANDOFF.md` antes de que otra retome.
- **Modo paralelo**: usar ramas dedicadas y `git worktree` independientes (`agent/<plataforma>/<tema>`), sin editar simultáneamente los mismos archivos ni hacer merges automáticos ante conflictos.
- **Avance por fases**. Codex, Antigravity y GLM/ZCode clasifican cada encargo por fase, tarea y puerta. La rama de producto solo avanza cuando todos los criterios exigibles tienen evidencia y veredicto. Una orden explícita para adelantar ejecución abre un prototipo aislado. Una solicitud de una fase previa o en cierre se atiende como remediación de esa fase. Aplicar [phase-gated-execution](.agents/skills/phase-gated-execution/SKILL.md).
- **Control de versiones**: prohibido `git push` sin autorización explícita del usuario; prohibido `--force`, `reset --hard` o limpiezas destructivas que puedan borrar trabajo de otro agente.
- **Revisión cruzada**: para cambios críticos (motor nativo, LES/MoE, servidor API/seguridad, ciclos de vida Android/EMUI, integración upstream), un segundo modelo audita con evidencia y pruebas (ver `docs/AGENT_PROTOCOL.md` y skill `multi-agent-coordination`). La evidencia experimental siempre prevalece sobre el consenso entre agentes.
- **Criterios de aceptación**: toda entrega exige (a) alcance respetado, (b) ausencia de regresiones en `llama.cpp-omni`/LES y memoria, (c) pruebas o validaciones ejecutadas con evidencia trazable y (d) documentación/handoff sincronizados.

---

## 8. Mapa rápido de skills (`.agents/skills/`)

| Skill | Cuándo activarla |
| :--- | :--- |
| `android-native-engineering` | Arquitectura Android, Kotlin/Java, Gradle/AGP, NDK, JNI, CMake/Ninja, ARM64, Android 12/EMUI |
| `llm-inference-engineering` | `llama.cpp-omni`, GGUF/LCO, MoE, LES, Expert Predictor, KV Cache, sampling, thinking, streaming |
| `mobile-performance-optimization` | Snapdragon 888, Adreno 660, RAM/mmap, threading, Vulkan/OpenCL, térmico, rendimiento sostenido |
| `local-api-engineering` | Servidor HTTP embebido, OpenAI API, SSE streaming, tool calling, auth local, colas y cancelación |
| `android-background-runtime` | Lifecycle Android, Foreground/Bound Services, Wake Locks, Doze, gestión de energía EMUI |
| `model-lifecycle-management` | Importación GGUF/LCO, descargas reanudables, SHA-256, Scoped Storage/SAF, carga/descarga multi-modelo |
| `runtime-testing-validation` | Tests unit/integración/instrumentados, benchmarks reproducibles (tok/s, TTFT, RAM, temp) y regresiones |
| `architecture-security-review` | Contratos modulares, concurrencia, seguridad API local, permisos, secretos, revisión independiente |
| `phase-gated-execution` | Enrutar peticiones y certificar el cierre de fases y puertas con evidencia |
| `multi-agent-coordination` | Handoffs Codex/Antigravity/GLM, worktrees, conflictos, revisión cruzada y continuidad |
| `project-knowledge-management` | Memoria viva, ADRs, matriz de capacidades, higiene de contexto y detección de desactualización |
| `upstream-integration` | Forks, submódulo `llama.cpp-omni`, seguimiento de `MiniCPM-V-Apps`, conflictos nativos y reproducibilidad |
