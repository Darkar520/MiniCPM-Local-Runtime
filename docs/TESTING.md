# Protocolo de Pruebas y Validación — MiniCPM Local Runtime

Este documento concentra los comandos reproducibles y niveles de validación compartidos por **OpenAI Codex**, **Google Antigravity** y **GLM / Z.ai (ZCode)**.

---

## 1. Niveles de validación (sin confundir capas)

| Nivel | Qué demuestra | Qué NO demuestra | Estado actual |
| :--- | :--- | :--- | :--- |
| **Nivel 0 — Infraestructura agéntica SSOT** | Validez de `AGENTS.md`, 11 `SKILL.md`, 10 roles, enlaces internos, hashes SHA-256 y paridad de adaptadores `.zcode/` y `.codex/`. | No valida código Android ni motor nativo. | **VALIDADO (`PASS`, `7/7`)** |
| **Nivel 1 — Entorno y Git** | Disponibilidad de herramientas (`arm64_native_build_ready=True`), espacio en disco, rama/worktrees, ausencia de deriva y detección ADB. | No compila APK ni ejecuta inferencia. | **VALIDADO (`PASS`)** |
| **Nivel 2 — Pruebas unitarias JVM (`:app:testDebugUnitTest`)** | Tests unitarios Kotlin/JVM (`ExampleUnitTest`, `OcrTableTest`, `VisionSizeTest`). | No valida ABI ARM64, JNI ni LES en dispositivo. | **VALIDADO (`25/25 PASS`)** |
| **Nivel 3 — Compilación nativa `arm64-v8a` (`:app:assembleDebug`)** | Gradle 9.3.1 + AGP 9.1.1 + NDK `27.0.12077973` + CMake `4.1.2` + 18 bibliotecas `.so` con páginas de 16 KB (`0x4000`) y `DT_NEEDED` consistentes. | No valida ejecución funcional, RAM ni EMUI (Regla 9). | **VALIDADO (`BUILD SUCCESSFUL`, APK `38.27 MB`, `-x buildGgmlCpu_v86`)** |
| **Nivel 4 — Validación funcional y benchmarks en Huawei P50 Pro** | Carga real de `MiniCPM5-15B-A2.5B Q3_gud-LCO`, `tok/s`, TTFT, prefill, RAM máxima/sostenida, temperatura, segundo plano EMUI y calidad de razonamiento. | Nivel autoritativo final (Regla 10). | **`PENDIENTE_HARDWARE_FISICO`** |

---

## 2. Comandos reproducibles de infraestructura y diagnóstico

```powershell
# Validar infraestructura agéntica SSOT (AGENTS.md, 11 skills, roles, docs, adaptadores SHA-256)
python scripts/sync/sync_agent_infra.py --check

# Regenerar adaptadores derivados (.zcode/skills, .zcode/agents, .codex/agents) y actualizar manifiesto
python scripts/sync/sync_agent_infra.py --sync

# Diagnósticos solo-lectura de entorno, Git y ADB
python scripts/diagnostics/check_env.py
python scripts/diagnostics/check_git_state.py
python scripts/diagnostics/check_adb_device.py

# Suite integral de infraestructura (incluye 3 controles negativos aislados)
python scripts/validation/validate_all.py
```

---

## 3. Comando reproducible de compilación base Android en Windows (en unidad `E:`)

> Usar un worktree sin espacios ni OneDrive (p. ej. `E:\worktrees\minicpm-baseline-build`) y cachés en `E:\AndroidToolchain` debido al espacio limitado de `C:` (~5.4 GB libres).
> Nota sobre Windows: la tarea upstream `:app:buildGgmlCpu_v86` (`app/build.gradle.kts:150`) se bloquea en Windows por `ProcessBuilder.inheritIO()`; excluirla con `-x buildGgmlCpu_v86` compila sin modificar código fuente todas las librerías ARM64 requeridas por Snapdragon 888 (ARMv8.2-a).

```powershell
$env:JAVA_HOME = "E:\Tools\jdk-21.0.12.1+1"
$env:ANDROID_HOME = "E:\AndroidToolchain\sdk"
$env:ANDROID_SDK_ROOT = "E:\AndroidToolchain\sdk"
$env:GRADLE_USER_HOME = "E:\AndroidToolchain\gradle-cache"
$env:ANDROID_USER_HOME = "E:\AndroidToolchain\android-user"
$env:TEMP = "E:\AndroidToolchain\temp"
$env:TMP = "E:\AndroidToolchain\temp"
$env:PATH = "E:\Tools\jdk-21.0.12.1+1\bin;E:\AndroidToolchain\sdk\cmake\4.1.2\bin;E:\AndroidToolchain\sdk\platform-tools;" + $env:PATH

Set-Location "E:\worktrees\minicpm-baseline-build\MiniCPM-V-demo-Android"
cmd /c 'gradlew.bat --no-daemon "-Dorg.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8" :app:testDebugUnitTest :app:assembleDebug -x buildGgmlCpu_v86 --console=plain'
```

### Verificación post-compilación de APK y alineación ELF de 16 KB

```powershell
$apk = "E:\worktrees\minicpm-baseline-build\MiniCPM-V-demo-Android\app\build\outputs\apk\debug\app-debug.apk"
& "E:\AndroidToolchain\sdk\build-tools\36.1.0\aapt2.exe" dump badging $apk | Select-String -Pattern '^package:|sdkVersion:|targetSdkVersion:|native-code:'
$readelf = "E:\AndroidToolchain\sdk\ndk\27.0.12077973\toolchains\llvm\prebuilt\windows-x86_64\bin\llvm-readelf.exe"
& $readelf -l <ruta-a-libminicpm_v_demo.so> | Select-String -Pattern 'LOAD'
```

### Instalación en Huawei P50 Pro (cuando el dispositivo esté conectado por ADB)

```powershell
& "E:\AndroidToolchain\sdk\platform-tools\adb.exe" devices -l
& "E:\AndroidToolchain\sdk\platform-tools\adb.exe" install -r "E:\worktrees\minicpm-baseline-build\MiniCPM-V-demo-Android\app\build\outputs\apk\debug\app-debug.apk"
```

---

## 4. Controles negativos obligatorios

- **Infraestructura agéntica (activos en `validate_all.py`)**: deriva en `.zcode/skills/`, desajuste de `name` en `SKILL.md` y enlace local roto en `AGENTS.md` verificados en copias temporales aisladas (`rc=2`).
- **Fases funcionales futuras (Fases 1–7)**:
  - Configuración `n_ctx` o `use_mlock` peligrosa para 8 GB RAM -> advertencia/bloqueo verificable.
  - Petición sin token o token inválido -> HTTP `401`.
  - Petición concurrente por encima del límite de cola -> HTTP `429`/`503` sin corromper sesión activa.
  - Desconexión abrupta SSE -> abort nativo vía `llama_set_abort_callback()` y liberación limpia.
  - GGUF/LCO corrupto o truncado -> rechazo controlado mediante validación de cabecera / `llama_moe_experts_geometry_from_file()`.
