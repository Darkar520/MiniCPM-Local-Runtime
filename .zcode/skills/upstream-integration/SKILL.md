---
name: upstream-integration
description: >-
  Especialización en gestión de forks, submódulos Git (tc-mb/llama.cpp-omni),
  incorporación controlada y seguimiento de OpenBMB/MiniCPM-V-Apps, compatibilidad
  binaria/JNI, revisión de cambios nativos, protección de modificaciones locales,
  resolución de conflictos y reproducibilidad de compilaciones. Usar al clonar,
  integrar o actualizar código upstream sin perder nuestra infraestructura ni cambios.
compatibility: >-
  Portable entre Codex, Antigravity y GLM/ZCode. Requiere Git con soporte de
  submódulos y autorización explícita antes de operaciones remotas de escritura.
metadata:
  project: minicpm-local-runtime
  version: "1.0.0"
  canonical_source: .agents/skills/upstream-integration/SKILL.md
---

# Upstream Integration (`MiniCPM-V-Apps` & `llama.cpp-omni`)

## Propósito técnico

Permitir la incorporación inicial y las futuras actualizaciones de **`OpenBMB/MiniCPM-V-Apps`** y su submódulo **`tc-mb/llama.cpp-omni`** de forma auditable, reversible y sin sobrescribir la infraestructura agéntica unificada ni perder las extensiones desarrolladas en **MiniCPM Local Runtime**.

## Alcance y especialización

- **Incorporación controlada del repositorio upstream** sobre la base preparatoria ya versionada en Git (evitando repositorios Git anidados accidentales y colisiones en `AGENTS.md`, `.gitignore` y `scripts/`).
- **Gestión del submódulo `llama.cpp-omni`**: clonación superficial (`--depth 1 --single-branch`, rama `master`, alineado con `.gitmodules` upstream `shallow = true`), fijación exacta de SHA y verificación de commits LES/MoE/LCO antes de avanzar el puntero.
- **Aislamiento de modificaciones locales**: diseñar extensiones propias en paquetes/módulos claramente separados de los archivos upstream para minimizar conflictos de merge.
- **Revisión de cambios nativos y compatibilidad binaria**: auditoría de cambios en `CMakeLists.txt`, `app/build.gradle.kts`, `llama_jni.cpp`, `omni_jni.cpp`, `qnn_vit*.cpp`, firmas JNI y versiones de NDK/CMake/AGP/Gradle.
- **Resolución de conflictos y reproducibilidad**: commits de integración dedicados en rama `upstream-sync/<fecha>`, validación completa antes de fusionar a `main` y registro en `docs/REFERENCES.md` y `docs/DECISIONS.md`.

## Procedimiento de trabajo

1. **Integración inicial controlada de `OpenBMB/MiniCPM-V-Apps` (cuando llegue el prompt maestro)**:
   - Nunca clonar `OpenBMB/MiniCPM-V-Apps` dentro de una subcarpeta con un segundo `.git` sin relación.
   - Crear primero punto de restauración (tag/rama `pre-upstream-import`) en el estado limpio actual.
   - Añadir remoto solo-lectura `upstream-minicpm` (`https://github.com/OpenBMB/MiniCPM-V-Apps.git`), ejecutar `git fetch upstream-minicpm main` en una rama dedicada `integration/upstream-initial`.
   - Antes de fusionar (`git merge --allow-unrelated-histories --no-commit upstream-minicpm/main`), resolver conscientemente las 3 colisiones ya identificadas:
     1. **`AGENTS.md`**: conservar nuestro `AGENTS.md` universal en la raíz y guardar la versión upstream en `docs/upstream/UPSTREAM_MINICPM_V_APPS_AGENTS.md` como referencia trazable.
     2. **`.gitignore`**: combinar ambas listas de exclusiones sin perder reglas de `.gguf`/secretos/build.
     3. **`scripts/`**: nuestros scripts viven en `scripts/{diagnostics,validation,sync}/`, sin colisión con scripts raíz upstream (`build_xcframework.sh`, etc.); verificar que no se sobrescriba ningún archivo.
   - Inicializar el submódulo exactamente en el SHA pineado por upstream:
     `git submodule update --init --recursive --depth 1 --single-branch`
2. **Seguimiento de actualizaciones posteriores de `MiniCPM-V-Apps` y `llama.cpp-omni`**:
   - Consultar commits nuevos entre el SHA actual y upstream (`git log <old>..<new> --oneline`) poniendo foco especial en:
     - Cambios en `les:`, `minicpm5moe`, `ggml`, `llama_jni.cpp`, `omni_jni.cpp` y `build.gradle.kts`.
     - Cambios en versión de NDK (`27.0.12077973`), CMake (`4.1.2`), AGP (`9.1.1`) o `compileSdk`.
   - Nunca cambiar el submódulo `llama.cpp-omni` a una rama lateral ni sustituirlo por `ggml-org/llama.cpp`.
3. **Proteger modificaciones locales**:
   - Ubicar nuevos subsistemas (servidor HTTP, gestión avanzada de configuración, `RuntimeService`, contratos API, tests propios) en paquetes/directorios propios con adaptadores delgados hacia el código upstream.
   - Si se requiere parchear `llama.cpp-omni`, documentar la razón en `docs/DECISIONS.md` y mantener el parche mínimo, auditable y rebasable.
4. **Verificar reproducibilidad tras cualquier actualización upstream**:
   - Confirmar `git submodule status`, compilar `arm64-v8a`, ejecutar `scripts/sync/sync_agent_infra.py --check`, ejecutar suite de pruebas y validar benchmark contra `docs/PERFORMANCE_BASELINE.md` en hardware físico.

## Restricciones

- **Regla 1 y 2**: preservar `tc-mb/llama.cpp-omni` (rama `master`) y todas sus optimizaciones LES/MoE/LCO; nunca mezclar parches de `ggml-org/llama.cpp` sin auditar incompatibilidades.
- **Regla 12**: prohibido integrar cambios upstream masivos sin rama dedicada y punto de restauración.
- **Regla 18**: verificar siempre los commits exactos y `build.gradle.kts` en lugar de confiar solo en el `README.md` upstream.
- Prohibido hacer `git push` a repositorios upstream o remotos privados sin autorización explícita del usuario.

## Estrategias de diagnóstico

- **Submódulo `llama.cpp-omni` vacío o en estado dirty/detached inesperado**:
  - Ejecutar `git submodule status --recursive` y comparar el SHA con el registrado en `docs/DEVELOPMENT_STATE.md` y `docs/REFERENCES.md`.
- **Rotura de compilación tras bump de `llama.cpp-omni`**:
  - Revisar firmas cambiadas en `include/llama.h` y `common/` contra `MiniCPM-V-demo-Android/app/src/main/cpp/llama_jni.cpp` y `omni_jni.cpp`.
  - Confirmar si upstream actualizó versión de CMake o NDK en `app/build.gradle.kts`.

## Criterios de aceptación

- Integración ejecutada en rama dedicada sin pérdida de `AGENTS.md`, `.agents/skills/`, adaptadores ni extensiones locales.
- `git submodule status` limpio con SHA exacto registrado en `docs/REFERENCES.md` y `docs/DEVELOPMENT_STATE.md`.
- Compilación `arm64-v8a` y pruebas de no-regresión verificadas tras la integración.

## Referencias oficiales y del proyecto

- [OpenBMB/MiniCPM-V-Apps](https://github.com/OpenBMB/MiniCPM-V-Apps)
- [tc-mb/llama.cpp-omni](https://github.com/tc-mb/llama.cpp-omni)
- [Git Submodules Documentation](https://git-scm.com/book/en/v2/Git-Tools-Submodules)
- `docs/DECISIONS.md` (ADR-002), `docs/REFERENCES.md`, `docs/RISKS.md`
