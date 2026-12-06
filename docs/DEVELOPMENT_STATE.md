# Estado de Desarrollo — MiniCPM Local Runtime

- **Fecha de corte**: 2026-12-05
- **Estado**. Primer piloto oficial y aceptación de recuperación canónica por SAF en `.lab` de Antigravity completados. El SHA-256 del GGUF canónico está comprobado en Descargas y en una copia privada autorizada. `BASE-001` conserva la línea base instrumentada del checkout remediado. `FUNC-001` ya verificó P0–P6 en la variante remediada por ruta privada y mantiene la aceptación visual. `PLAN-002` preserva el contrato API v0 y el contraste Qwen4.
- **Corte físico de LAB-001**. G001–G100 verificados en el Huawei. El seguimiento se detuvo por alcance con siete resultados completos y el octavo cancelado. Terminaron el contraste inverso de E/S, el bloque KV de contexto 2048 y el primer Q8_0 de 4096. G091 y G084 quedaron como candidatos exploratorios sin repetición independiente. El SHA-256 de la app oficial coincidió antes y después de la sesión. [Resultados del Huawei](../benchmarks/results/20261204_58a413a_p50_q3gud_lco_extreme_ab.md#cierre-de-las-repeticiones-adicionales).
- **Gobernanza de avance (PLAN-003)**. Rigen [ADR-011](DECISIONS.md#adr-011-cierre-verificable-de-fases-y-admisión-física-de-contexto) y el [cierre por fase](ROADMAP.md#control-de-avance-por-fases). Fase 0 conserva las pendientes de referencia canónica. Fase 1 tiene recuperación instrumentada y conserva la [adenda obligatoria H1–H7 y contexto](ROADMAP.md#adenda-de-cierre-de-fase-1). No se habilitó `FUNC-002`.
- **Alcance de modelos (PLAN-004)**. MiniCPM5 se consolida y optimiza primero por evidencia y Qwen4-35B-A3B es el siguiente modelo. La [ADR-012](DECISIONS.md#adr-012-secuencia-minicpm5--qwen4-y-especulación-por-evidencia) actualiza dependencias y el contrato de intercambio. Fase 1 sigue en cierre.
- **Adjunto DSpark (PLAN-005)**. El GGUF oficial de OpenBMB está identificado por revisión, tamaño y SHA-256 LFS. Se incorpora como candidato a `FUNC-004` (B) y `LAB-003` (K), con pruebas de Clase C y memoria pendientes. [ADR-013](DECISIONS.md#adr-013-admisión-de-dspark-y-propuesta-especulativa-secuencial). La Fase 1 conserva sus criterios de cierre.
- **Rama activa**: `dev/minicpm-local-runtime` (creada desde `main` tras integrar `upstream-baseline-a7e37b7`)
- **Dirección técnica**. Antigravity coordina el desarrollo, la auditoría integradora y la aceptación general. Codex conserva la implementación del núcleo y GLM los contratos y el backend. [Responsabilidades y revisión cruzada](AGENT_PROTOCOL.md#6-responsabilidad-principal-por-plataforma-en-este-proyecto) · [Auditoría de relevo](AUDITORIA_RELEVO_ANTIGRAVITY_20261204.md).
- **Expediente para aceptación integradora**. Autoría, builds, pruebas físicas, candidatos aislados y criterios que faltan para el cierre de Fase 1. [Traspaso de Codex a Antigravity](../coordination/history/20261205_relevo_auditoria_codex.md).
- **Commits de referencia clave**:
  - Infraestructura preparatoria SSOT: `bccd938`, `07eff17` (tag `pre-upstream-import`)
  - Integración upstream `OpenBMB/MiniCPM-V-Apps@a7e37b7f4d0e`: `95d8ca8` (tag `upstream-baseline-a7e37b7`)
  - Submódulo `tc-mb/llama.cpp-omni` pineado: `eefebf4e399a3cc99119cb097d6f4c9e8f329365` (`minicpm5moe : add trained expert predictor for lookahead prefetch (#163)`)
- **Punto de partida upstream**. El diff de Android y del gitlink contra `a7e37b7f4d0e` resultó vacío al iniciar `PLAN-001`. El estado Android actual incluye cambios de runtime sin consolidar. El puerto CPU LES tiene un worktree aislado sobre el mismo pin.

---

## 1. Resumen de estado técnico

| Área | Estado | Evidencia / Detalle |
| :--- | :--- | :--- |
| Infraestructura agéntica SSOT | **Validada en PLAN-003** | `AGENTS.md` 12 646 B, 12 skills, 10 roles y 35 derivados con verificación SHA-256. Se incorporó [phase-gated-execution](../.agents/skills/phase-gated-execution/SKILL.md). [Registro de validación](../coordination/history/20261205_1640_PLAN-003_codex.md). |
| Integración upstream (`MiniCPM-V-Apps` + `llama.cpp-omni`) | **Completada** | Commit `95d8ca8` en `main`, submódulo `eefebf4e399a` shallow/single-branch, `AGENTS.md` upstream archivado en `docs/upstream/UPSTREAM_MINICPM_V_APPS_AGENTS.md` |
| Auditoría de arquitectura Android, JNI y motor | **Completada** | Mapa real en `docs/ARCHITECTURE.md`, inventario real de capacidades en `docs/CAPABILITY_MATRIX.md`, plan basado en código en `docs/ROADMAP.md`, ADRs `ADR-008` y `ADR-009` |
| Toolchain nativa ARM64 en `E:\AndroidToolchain\sdk` | **Lista (`arm64_native_build_ready=True`)** | Instalados `ndk;27.0.12077973`, `cmake;4.1.2`, `platforms;android-36.1`, `build-tools;36.1.0` en `E:` (~241 GB libres al cierre de `PLAN-002`) |
| Pruebas unitarias JVM upstream (`:app:testDebugUnitTest`) | **Validado (`25/25 PASS`)** | `ExampleUnitTest` (1/1), `OcrTableTest` (17/17), `VisionSizeTest` (7/7), 0 fallos/errores |
| Compilación base ARM64 sin modificar (`:app:assembleDebug -x buildGgmlCpu_v86`) | **Validada históricamente; artefacto revalidado** | APK 40 130 916 bytes (~38.27 MiB), 18 ELF AArch64 y alineación ZIP/ELF de 16 KiB. El atasco reportado al incluir la tarea v86 está abierto. [Evidencia y hash](IMPLEMENTATION_AUDIT.md#1-qué-existe-y-qué-respalda-la-evidencia). |
| Validación funcional y benchmarks en Huawei P50 Pro | **Piloto físico oficial 3/3 + referencia visual completa; `BASE-001` pendiente** | Selección `MiniCPM5-15B-A2.5B`, APK 2.6 (18) verificado por SHA-256 (`PID 7112`). Piloto ([resultados](../benchmarks/results/20261204_58a413a_p50_piloto.md)) complementado con [referencia visual física](../benchmarks/results/20261204_58a413a_p50_ui_reference.md) (modelo listo, streaming, cancelación en *prefill* y *decode*, recuperación de entrada e ida y vuelta). El SHA-256 del archivo privado de la app oficial sigue pendiente. La variante de laboratorio remediada ya tiene un expediente canónico independiente. |
| Recuperación del núcleo y optimizaciones (`FUNC-001` + `LAB-001`) | **P0–P6 canónico pasó por SAF en el APK de Antigravity y por ruta privada en el remediado** | Control exacto, fallo real inyectado de prefill, rechazo antes de recuperar, doble descarga, reinicio del modelo en la misma Activity/PID y limpieza tras fallo de preparación. Hilo dedicado y equipo 4T observado por TID en `/proc`. La transición 4T → 3T → DEFAULT pasó en el APK experimental. El A/B FASTEST por ruta completó seis corridas por brazo. Los cuatro bloques de afinidad sostenida en orden alterno llegaron a estado térmico 3 tras dos o tres turnos medidos. El usuario limitó el barrido LES al corte G001–G100 del orden de pruebas original. Los resultados llevan referencia térmica y la aceptación de finalistas sigue pendiente. El piloto histórico AD-IQ3_XXS tiene factores confundidos. [Auditoría](AUDITORIA_CODEX_FUNC001_LAB001_20261204.md) · [Evidencia](../benchmarks/results/20261204_58a413a_p50_q3gud_lco_extreme_ab.md). |
| Aceptación visual UI y contrato Runtime → UI (`FUNC-001`) | **Implementada y humo visual validado en P50 Pro; ejecución `P0–P6` con modelo cargado pendiente** | [Aceptación visual `FUNC-001`](UI_ACCEPTANCE_FUNC001.md) implementada en `MainActivity`, `RuntimeSettingsActivity`, `ModelManagerActivity` y `ChatAdapter` (señales `S1–S9`, 5 estados, `Stop` estacionario y tarjeta `FUNC-001 Runtime Lab`). Verificado estado sin modelo y pantallas de configuración/modelos en `PID 14155`; falta ejercitar `P0–P6` con modelo cargado. |
| Perfiles de rendimiento (FUNC-005) | **Selector y persistencia implementados en laboratorio** | Normal conserva las preferencias existentes. Máximo y Ahorro tienen valores editables y aplicación explícita. La compilación Kotlin de laboratorio, los 44 tests JVM y el APK firmado de perfiles pasaron en host. El artefacto conserva 19 ELF ARM64 alineados a 16 KiB. La instrumentación ya exige un recibo nativo compatible con `ACTIVE` o `PASSIVE` cuando se solicita una de esas políticas. La validación física y la calibración de valores recomendados siguen pendientes. [ADR-010](DECISIONS.md#adr-010-perfiles-de-rendimiento-persistentes-en-laboratorio) · [Recorrido físico](UI_ACCEPTANCE_FUNC001.md#6-aceptación-física-del-selector-de-perfiles). |
| Smoke tests vivos en Codex Desktop y ZCode 4.0.0 | **`PENDIENTE_VALIDACION`** | Prompts listos en `docs/PLATFORM_COMPATIBILITY.md` (`PREP-002`, `PREP-003`). Los cinco puntos del prompt 4.2 de ZCode quedaron ejecutados en `PLAN-002`; falta su `/reload`. |
| Revisión independiente (`PLAN-002`, GLM/ZCode) | **Completada, con continuación; cambios sin commit** | [Informe](PLAN_002_GLM_REVIEW.md): veredicto de preparación, dieciséis hallazgos, contraste A01–A12, cinco hipótesis rivales y doce cambios de plan propuestos, aún sin aplicar. El [informe adjunto](QWEN4_UPDATE_CONTRAST.md#10-contraste-con-el-informe-adjunto) de la actualización Qwen4 quedó revisado y contrastado en la continuación. |
| Contrato API local v0 (`/health`, `/ready`, `/v1/models`, `/v1/chat/completions`) | **Especificado; arneses verificados contra un doble de prueba** | [Contrato](API_CONTRACT.md), 53 [vectores](../tests/fixtures/api_contract_v0.json) y [arneses](../tests/integration/README.md) para `curl`, SDK `openai`, `httpx` y `fetch`. `T14` mide la latencia de cancelación por fase antes de fijar límite y `T15` añade comprobación de estado de sesión e historiales distinguibles. No hay servidor: depende de `FUNC-002` y `FUNC-003`. |
| Actualización Qwen4 como insumo de `QWEN-001` | **Contrastada con el informe adjunto y con los artefactos primarios; evidencia externa solo x86/Linux** | [Contraste](QWEN4_UPDATE_CONTRAST.md): registro por resultado, dependencias del preset, siete archivos inventariados por cabecera, escenarios de 3 a 6 GB recalculados, hipótesis de acierto frente a fracción residente, [contraste con el informe adjunto](QWEN4_UPDATE_CONTRAST.md#10-contraste-con-el-informe-adjunto) y prueba mínima de precarga propuesta. Nada medido en el P50 Pro. |
| Contexto dinámico, niveles de memoria y técnicas STRATA | **Diseñados en PLAN-003** | n_ctx de 2048/4096/8192 y límite de generación 2048 siguen en el código. [Admisión física](UNIVERSAL_EDGE_RUNTIME_SPEC.md#41-admisión-física-de-contexto-y-límite-de-generación) en Fase 1, extensión por motor/KV en Fases 4/5. [Cuatro técnicas](ROADMAP.md#técnicas-inspiradas-en-strata) y estado por puerta. |
| Qwen4 | **Siguiente modelo; ejecución experimental pendiente** | `QWEN-001` sigue al tramo de optimización de MiniCPM5. El inventario externo y el presupuesto se contrastarán con el artefacto y motor aislados. [Orden](ROADMAP.md). |
| Especulación nativa en Omni | **Confirmada en llama-common; integración y aceptación pendientes** | `NGRAM_CACHE` primero y el GGUF DSpark oficial como adjunto candidato para MiniCPM5. `LAB-003` exige Clase C, unión de expertos, límites efectivos y medición separada de Memory Saver/FASTEST para pasar a UI/perfiles de `FUNC-005`. [Inventario](CAPABILITY_MATRIX.md#especulación-en-llama-common). |

---

## 2. Índice de conocimiento del proyecto (para carga selectiva)

- **Reglas e invariantes**: `AGENTS.md`
- **Contexto y hardware objetivo**: `docs/PROJECT_CONTEXT.md`
- **Mapa técnico real (Android, JNI, LES, background, HTTP server) y arquitectura objetivo**: `docs/ARCHITECTURE.md`
- **Inventario real de capacidades del motor `llama.cpp-omni@eefebf4e399a`**: `docs/CAPABILITY_MATRIX.md`
- **Requisitos consolidados**: [especificación maestra](UNIVERSAL_EDGE_RUNTIME_SPEC.md).
- **Plan de implementación**: [fases de producto e investigación](ROADMAP.md).
- **Contrato API local y su matriz de pruebas**: [contrato v0](API_CONTRACT.md) y [arneses](../tests/integration/README.md).
- **Actualización Qwen4, insumo de `QWEN-001`**: [contraste de fuentes y diseño experimental](QWEN4_UPDATE_CONTRAST.md).
- **Hallazgos y revisión cruzada**: [auditoría](IMPLEMENTATION_AUDIT.md), [prompt para GLM](../coordination/GLM_AUDIT_PROMPT.md) e [informe de revisión `PLAN-002`](PLAN_002_GLM_REVIEW.md).
- **Decisiones arquitectónicas (`ADR-001` a `ADR-013`)**: `docs/DECISIONS.md`
- **Riesgos reales y mitigaciones (`R-01` a `R-17`)**: `docs/RISKS.md`
- **Comandos de compilación base y pruebas**: `docs/TESTING.md`
- **Línea base de rendimiento y piloto físico oficial**: `docs/PERFORMANCE_BASELINE.md`
- **Aceptación visual UI y señales Runtime → UI (`FUNC-001`)**: [especificación `FUNC-001`](UI_ACCEPTANCE_FUNC001.md) y [referencia visual P50 Pro](../benchmarks/results/20261204_58a413a_p50_ui_reference.md)
- **Repositorios, licencias y revisiones**: `docs/REFERENCES.md`
- **Responsables, protocolo multiagente y compatibilidad**: [reparto por plataforma](AGENT_PROTOCOL.md#6-responsabilidad-principal-por-plataforma-en-este-proyecto), [versiones y capacidades](PLATFORM_COMPATIBILITY.md#6-capacidades-pertinentes-para-el-reparto).
- **Tablero de tareas y última transferencia**: `coordination/TASKS.md`, `coordination/HANDOFF.md`

---

## 3. Worktree aislado de compilación base

- Ubicación: `E:\worktrees\minicpm-baseline-build` (detached HEAD `95d8ca8` = `upstream-baseline-a7e37b7`, sin espacios ni OneDrive, sobre unidad `E:` con ~241 GB libres al cierre de `PLAN-002`).
- Artefacto histórico verificado; la instalación paralela requiere un build de laboratorio con ID propio:
  `E:\worktrees\minicpm-baseline-build\MiniCPM-V-demo-Android\app\build\outputs\apk\debug\app-debug.apk` (~38.27 MiB).
- Nota de disco en host: la unidad `C:` bajó de ~`5.38 GB` libres (cierre de `PLAN-001`) a ~`3.84 GB` (99 % de uso) al cierre de `PLAN-002`, tras borrar los temporales de esa sesión; el descenso no tiene causa atribuida. Mantener siempre `GRADLE_USER_HOME=E:\AndroidToolchain\gradle-cache`, `ANDROID_HOME=E:\AndroidToolchain\sdk` y compilaciones pesadas en `E:\worktrees\`.
