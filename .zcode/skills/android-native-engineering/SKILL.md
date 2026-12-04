---
name: android-native-engineering
description: >-
  Especialización en ingeniería Android nativa (Kotlin/Java, Gradle/AGP, SDK/NDK,
  JNI, C/C++, CMake/Ninja, ARM64 arm64-v8a, ABI, depuración nativa y Android 12/EMUI).
  Usar al configurar toolchains, diagnosticar errores de compilación Gradle/CMake/NDK,
  diseñar puentes JNI o depurar fallos nativos en bibliotecas .so.
compatibility: >-
  Portable entre Codex, Antigravity y GLM/ZCode. Requiere Android SDK, NDK 27.0.12077973,
  CMake 4.1.2, Ninja, JDK 21 y ADB para compilación y depuración en dispositivo físico.
metadata:
  project: minicpm-local-runtime
  version: "1.0.0"
  canonical_source: .agents/skills/android-native-engineering/SKILL.md
---

# Android Native Engineering

## Propósito técnico

Garantizar compilaciones reproducibles, integraciones JNI seguras y estabilidad nativa para Android (`arm64-v8a`) sobre la base de `OpenBMB/MiniCPM-V-Apps` (`MiniCPM-V-demo-Android`) y el submódulo `tc-mb/llama.cpp-omni`, con validación objetivo en **Huawei P50 Pro (Snapdragon 888, Android 12 / EMUI, 8 GB RAM)**.

## Alcance y especialización

- Arquitectura Android modular (Kotlin/Java, ViewModel/Coroutines, aislamiento de capas JNI y runtime).
- Gradle, Gradle Wrapper (`9.3.1` en upstream), Android Gradle Plugin (`9.1.1`) y compatibilidad JDK (`21 LTS`).
- Android SDK (`compileSdk 36`, `minSdk 24`, `targetSdk 36`) y NDK (`27.0.12077973`).
- JNI seguro: ciclo de vida de punteros nativos, `GlobalRef`/`LocalRef`, limpieza de excepciones JNI, hilos adjuntos (`AttachCurrentThread`/`DetachCurrentThread`) y prevención de UAF/leaks.
- C/C++, CMake (`4.1.2` en `app/build.gradle.kts`) y Ninja en Windows y WSL2.
- Compilación `arm64-v8a`, ABIs, alineación de página de 16 KB (`-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON`) y carga dinámica de variantes CPU (`libggml-cpu.so` vs `libggml-cpu-v86.so`).
- Gestión de bibliotecas compartidas `.so` (`BUILD_SHARED_LIBS=ON`, `libllama`, `libggml`, `onnxruntime-android`, stubs QNN ViT).
- Depuración nativa: `logcat`, `tombstone`, `ndk-stack`, `llvm-symbolizer`, `readelf`/`llvm-readobj`, sanitizers cuando proceda.
- Concurrencia entre coroutines Kotlin y threads nativos C++ (`std::thread`, thread pools de ggml).
- Compatibilidad específica con **Android 12 (API 31/32)** y particularidades de **EMUI** (LMK agresivo, permisos de almacenamiento y carga de librerías).

## Procedimiento de trabajo

1. **Verificar toolchain antes de tocar código**:
   - Ejecutar `python scripts/diagnostics/check_env.py` y confirmar `JAVA_HOME`, `ANDROID_HOME`/`local.properties`, NDK `27.0.12077973`, CMake `4.1.2`, Ninja y espacio libre en disco.
   - En Windows, comprobar si la ruta del proyecto contiene espacios o sincronización OneDrive; si falla CMake/Ninja por rutas o bloqueos, aislar `buildDir` o usar un worktree en unidad rápida sin espacios (ej. `E:`).
2. **Inspeccionar el contrato Gradle/CMake vigente**:
   - Revisar `app/build.gradle.kts`, `gradle/libs.versions.toml`, `gradle/wrapper/gradle-wrapper.properties` y `app/src/main/cpp/CMakeLists.txt`.
   - Verificar tareas custom (como `buildGgmlCpu_v86` en upstream): comprobar que invocan `cmake.exe` en Windows con generador Ninja explícito y respetan `ANDROID_ABI=arm64-v8a`.
3. **Respetar el mapa de capacidades CPU del hardware objetivo**:
   - Snapdragon 888 (Kryo 680: Cortex-X1/A78/A55) es **ARMv8.2-a** (`dotprod`, `fp16`), **sin** `i8mm` ni `bf16`. No forzar flags ARMv8.6-a sobre la biblioteca base `libggml-cpu.so`; preservar el despacho dinámico en tiempo de ejecución (`CpuFeatures`).
4. **Diseñar cambios JNI de forma defensiva**:
   - Encapsular handles nativos (`jlong`) detrás de clases Kotlin con `AutoCloseable` y estado atómico (`AtomicBoolean` / `ReentrantReadWriteLock`) para impedir llamadas concurrentes tras `release()`.
   - Mantener R8/ProGuard seguro respecto a símbolos JNI (`isMinifyEnabled = false` o reglas `-keep` explícitas verificadas).
   - Evitar copiar buffers de varios MB en cada callback de token; usar buffers acotados UTF-8 válidos.
5. **Compilar y verificar artefactos nativos**:
   - Compilar con `./gradlew assembleDebug` (o `.\gradlew.bat assembleDebug` en Windows).
   - Inspeccionar el APK resultante (sin asumir éxito funcional por compilación verde): comprobar `lib/arm64-v8a/*.so`, dependencias `DT_NEEDED` y alineación `LOAD` de 16 KB.
6. **Alternativa cuando falte NDK/CMake o dispositivo físico**:
   - Si NDK o CMake no están instalados, ejecutar análisis estático de `CMakeLists.txt`/`build.gradle.kts`/JNI y documentar exactamente el bloqueante en `coordination/HANDOFF.md` sin declarar compilación validada.

## Restricciones

- No sustituir `llama.cpp-omni` ni desactivar `GGML_LLAMAFILE` o flags requeridas por LES/MoE sin ADR en `docs/DECISIONS.md`.
- No confundir compilación Gradle verde con validación funcional en dispositivo físico (Reglas 9 y 10 de `AGENTS.md`).
- No modificar archivos fuera del módulo asignado ni guardar rutas absolutas de máquina o keystores dentro de archivos versionados.
- No asumir que `README.md` upstream coincide con `build.gradle.kts`: verificar siempre el archivo de build real (ejemplo verificado: README indica CMake `3.22.1`, pero `app/build.gradle.kts` exige `4.1.2`).

## Estrategias de diagnóstico

- **Error de SDK/NDK/CMake**:
  - Ejecutar `python scripts/diagnostics/check_env.py --json` y verificar `local.properties` y `sdkmanager --list_installed`.
  - Si `buildGgmlCpu_v86` falla en Windows, revisar la extensión `.exe` de `cmake` y la selección del generador (`-G Ninja`).
- **`UnsatisfiedLinkError` / símbolo faltante**:
  - Verificar nombres JNI (`Java_<pkg>_<Class>_<method>`), `System.loadLibrary(...)` orden de carga y `DT_NEEDED` con `llvm-readobj --needed-libs <lib>.so`.
- **Crash nativo (`SIGSEGV`, `SIGILL`, `SIGABRT`, `SIGBUS`)**:
  - `SIGILL` en Snapdragon 888 suele indicar instrucción ARMv8.6 (`i8mm`/`bf16`) emitida en la biblioteca baseline o despacho CPU erróneo.
  - `SIGBUS` suele indicar fallo en `mmap` o archivo truncado/desmontado bajo Scoped Storage.
  - Capturar logs con `scripts/diagnostics/check_adb_device.py --logcat` y simbolizar con `ndk-stack -sym <obj/arm64-v8a> -dump <crash.log>`.
- **OOM / LMK en 8 GB RAM**:
  - Inspeccionar `adb shell dumpsys meminfo <package>` y `dmesg` / `logcat -b events | grep am_kill` (ver skill `mobile-performance-optimization`).

## Criterios de aceptación

- Compilación reproducible de `:app:assembleDebug` (y variante objetivo) para `arm64-v8a` sin advertencias críticas de ABI o símbolos sin resolver.
- Verificación explícita de bibliotecas `.so` empaquetadas (sin librerías de ABIs no deseadas ni dependencias faltantes).
- Pruebas unitarias JVM y pruebas instrumentadas/carga nativa ejecutadas en hardware físico ARM64 cuando se modifique JNI o CMake, con evidencia registrada en `coordination/HANDOFF.md`.

## Referencias oficiales y del proyecto

- [Android NDK Documentation](https://developer.android.com/ndk)
- [Android NDK Samples](https://github.com/android/ndk-samples)
- [Android 16 KB Page Sizes Guide](https://developer.android.com/guide/practices/page-sizes)
- `docs/ARCHITECTURE.md`, `docs/TESTING.md`, `docs/RISKS.md`, `scripts/diagnostics/check_env.py`
