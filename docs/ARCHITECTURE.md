# Arquitectura — MiniCPM Local Runtime

> Este documento separa estrictamente (1) la **arquitectura real verificada en upstream y en el repositorio actual**, frente a (2) la **arquitectura objetivo preliminar** (pendiente de especificación definitiva en el prompt maestro).

---

## 1. Arquitectura real verificada hoy (Fase 0)

### 1.1 Infraestructura agéntica local (este repositorio)

```text
MiniCPM Local Runtime/
├── AGENTS.md                         # Contrato universal SSOT (< 20 KB)
├── .agents/
│   ├── skills/<11 skills>/SKILL.md   # Biblioteca canónica (estándar agentskills.io)
│   ├── roles/ROLES.json              # 10 roles universales independientes de proveedor
│   ├── adapters/<plataforma>/        # Guías de compatibilidad Codex / Antigravity / GLM-ZCode
│   └── manifests/                    # Inventario de herramientas, evaluación MCP y sello SHA-256
├── .zcode/{skills,agents}/           # Adaptadores derivados generados y verificados por SHA-256
├── .codex/agents/                    # Subagentes derivados generados desde ROLES.json
├── docs/                             # Memoria técnica persistente modular (12 documentos)
├── coordination/                     # TASKS.md, HANDOFF.md, history/
├── scripts/{diagnostics,validation,sync}/ # Diagnósticos, validación y sincronizador idempotente
├── benchmarks/{protocols,results}/   # Protocolo experimental común y resultados
└── tests/{integration,fixtures}/     # Estructura base para pruebas futuras
```

### 1.2 Arquitectura real verificada en upstream (sin clonar todavía en este directorio)

Inspección directa solo-lectura de `OpenBMB/MiniCPM-V-Apps@a7e37b7f4d0e` (2026-12-01) y `tc-mb/llama.cpp-omni` (`eefebf4e39` pineado en upstream; `7bee43349f` en `master` el 2026-11-30):

- **Estructura raíz upstream (`OpenBMB/MiniCPM-V-Apps`)**:
  - `MiniCPM-V-demo-Android/` — aplicación Android Kotlin + NDK/CMake.
  - `MiniCPM-V-demo/` y `MiniCPM-V-demo.xcodeproj/` — cliente iOS (fuera de alcance Android).
  - `MiniCPM-V-demo-HarmonyOS/` — cliente HarmonyOS (fuera de alcance Android).
  - `llama.cpp-omni/` — submódulo Git (`https://github.com/tc-mb/llama.cpp-omni.git`, rama `master`, `shallow = true`), pineado a `eefebf4e399a3cc99119cb097d6f4c9e8f329365`.
  - `AGENTS.md` (13,102 bytes), `.gitmodules`, `LICENSE` (MIT), `README.md`, `DOWNLOAD.md`, `scripts/`.
- **Módulo Android upstream (`MiniCPM-V-demo-Android/app`)**:
  - Identidad: `namespace = "com.example.minicpm_v_demo"`, `applicationId = "com.tianchi.minicpmv"`.
  - SDK/Build: `compileSdk = 36 (minorApiLevel = 1)`, `minSdk = 24`, `targetSdk = 36`, `ndkVersion = "27.0.12077973"`, `abiFilters = ["arm64-v8a"]`, AGP `9.1.1`, Gradle wrapper `9.3.1`, Java 11 source/target, `viewBinding = true`.
  - CMake: `app/src/main/cpp/CMakeLists.txt`, `version = "4.1.2"` en `build.gradle.kts` (discrepancia detectada respecto al `README.md`, que aún menciona `3.22.1`).
  - Banderas CMake verificadas: `Release`, `BUILD_SHARED_LIBS=ON`, `LLAMA_BUILD_COMMON=ON`, `LLAMA_BUILD_TOOLS=ON`, `LLAMA_OPENSSL=OFF`, `GGML_NATIVE=OFF`, `GGML_LLAMAFILE=ON`, `LLAMA_CURL=OFF`, `ANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON`.
  - Despacho CPU dinámico: tarea Gradle `buildGgmlCpu_v86` compila `libggml-cpu-v86.so` (`armv8.6-a+dotprod+i8mm+fp16+bf16`) junto con `libggml-cpu.so` baseline; `CpuFeatures` elige en runtime. En Snapdragon 888 (ARMv8.2-a) debe operar el binario baseline.
  - Puentes C++/JNI verificados en `app/src/main/cpp/`: `llama_jni.cpp`, `omni_jni.cpp`, `qnn_vit.cpp`, `qnn_vit.h`, `qnn_vit_jni.cpp`, `qnn_vit_stub.cpp`, `logging.h`.
  - Recursos sin compresión: `noCompress` para `.gguf`, `.bin`, `.onnx`; dependencia `com.microsoft.onnxruntime:onnxruntime-android:1.22.0` y Markwon `4.6.2`.
- **Estado de inspección profunda de código Kotlin/C++**: `PENDIENTE` (se realizará tras incorporar el repositorio upstream en la fase siguiente, sin asumir detalles internos de clases Kotlin ni structs C++ no leídos).

---

## 2. Arquitectura objetivo preliminar (propuesta — pendiente de prompt maestro)

> **Estado**: `PROPUESTA_PRELIMINAR`. No implementar nada de esta sección hasta recibir y aprobar el prompt maestro.

```mermaid
flowchart TD
    UI["Capa UI Android (Activities/Fragments/ViewModels)"] --> RT["RuntimeService (Foreground + Bound Service)"]
    API["Servidor HTTP Local Embebido (127.0.0.1 + Auth Bearer + SSE)"] --> RT
    EXT["Clientes Externos / TokForge / SDK OpenAI"] --> API
    RT --> ORCH["Orquestador de Sesiones, Colas y Cancelación"]
    RT --> MOD["Gestor de Ciclo de Vida de Modelos (GGUF/LCO, SAF/FD, SHA-256)"]
    ORCH --> CFG["Configuración Verificada de Inferencia & Perfiles"]
    ORCH --> JNI["Puente JNI Seguro (llama_jni / omni_jni)"]
    JNI --> ENGINE["Submódulo Protegido: tc-mb/llama.cpp-omni (LES, Expert Predictor, MoE, LCO)"]
```

### Principios estructurales obligatorios

1. **Separación UI / Runtime**: la UI observa estado y envía comandos al `RuntimeService`; nunca posee directamente handles nativos ni la vida del modelo cargado.
2. **Aislamiento frente a upstream**: las extensiones de MiniCPM Local Runtime se encapsulan en paquetes/módulos propios para minimizar conflictos al incorporar futuras actualizaciones de `OpenBMB/MiniCPM-V-Apps`.
3. **Protección del núcleo `llama.cpp-omni`**: toda configuración y API se conecta a capacidades verificadas de `llama.cpp-omni`, conservando LES, Expert Predictor, MoE y LCO.
4. **Presupuesto estricto de 8 GB RAM**: política por defecto de 1 modelo pesado cargado y 1 inferencia activa serializada, con cola acotada y cancelación cooperativa inmediata.

---

## 3. Estrategia de incorporación futura de `OpenBMB/MiniCPM-V-Apps`

Ver `docs/DECISIONS.md` (ADR-002) y `.agents/skills/upstream-integration/SKILL.md`: integración mediante rama dedicada `integration/upstream-initial`, preservación de nuestro `AGENTS.md` en la raíz (archivando el upstream en `docs/upstream/UPSTREAM_MINICPM_V_APPS_AGENTS.md`), fusión aditiva de `.gitignore` e inicialización del submódulo `llama.cpp-omni` con `--depth 1 --single-branch` sin repositorios Git anidados accidentales.
