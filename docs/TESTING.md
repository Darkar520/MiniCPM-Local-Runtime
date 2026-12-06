# Protocolo de Pruebas y Validación — MiniCPM Local Runtime

Este documento concentra los comandos reproducibles y niveles de validación compartidos por **OpenAI Codex**, **Google Antigravity** y **GLM / Z.ai (ZCode)**.

---

## 1. Niveles de validación (sin confundir capas)

| Nivel | Qué demuestra | Qué NO demuestra | Estado actual |
| :--- | :--- | :--- | :--- |
| **Nivel 0 — Infraestructura agéntica SSOT** | Validez de `AGENTS.md`, 11 `SKILL.md`, 10 roles, enlaces internos, hashes SHA-256 y paridad de adaptadores `.zcode/` y `.codex/`. | No valida código Android ni motor nativo. | **VALIDADO (`PASS`, `7/7`)** |
| **Nivel 1 — Entorno y Git** | Disponibilidad de herramientas (`arm64_native_build_ready=True`), espacio en disco, rama/worktrees, ausencia de deriva y detección ADB. | No compila APK ni ejecuta inferencia. | **VALIDADO (`PASS`)** |
| **Nivel 2 — Pruebas unitarias JVM (`:app:testDebugUnitTest`)** | Tests unitarios Kotlin/JVM (`ExampleUnitTest`, `OcrTableTest`, `VisionSizeTest`). | No valida ABI ARM64, JNI ni LES en dispositivo. | **VALIDADO (`25/25 PASS`)** |
| **Nivel 2b — Contrato API en el cable (host)** | Que los vectores del contrato son coherentes, que el validador rechaza 21 violaciones por su motivo y que `curl`, el SDK `openai` y `fetch` de Node aceptan el formato contra un doble de prueba. | No demuestra que exista un servidor, runtime ni dispositivo: vectores, doble y validador salen del mismo contrato. | **VALIDADO contra el doble (`PLAN-002`)**; servidor pendiente de `FUNC-003` |
| **Nivel 3 — Compilación nativa `arm64-v8a`** | Artefacto histórico de `:app:assembleDebug -x buildGgmlCpu_v86`. APK ~38.27 MiB, 18 bibliotecas AArch64, segmentos ELF y ZIP alineados a 16 KiB. | La aceptación funcional, RAM y EMUI requieren dispositivo. | **BUILD histórico exitoso, artefacto revalidado** |
| **Nivel 4 — Validación funcional y benchmarks en Huawei P50 Pro** | Carga real de `MiniCPM5-15B-A2.5B Q3_gud-LCO`, `tok/s`, TTFT, prefill, RAM máxima/sostenida, temperatura, segundo plano EMUI y calidad de razonamiento. | Nivel autoritativo final (Regla 10). | **`PENDIENTE_HARDWARE_FISICO`** |

---

## 2. Comandos reproducibles de infraestructura y diagnóstico

```powershell
# Validar infraestructura agéntica SSOT (AGENTS.md, catálogo vigente, roles, docs, adaptadores SHA-256)
python scripts/sync/sync_agent_infra.py --check

# Regenerar adaptadores derivados (.zcode/skills, .zcode/agents, .codex/agents) y actualizar manifiesto
python scripts/sync/sync_agent_infra.py --sync

# Diagnósticos solo-lectura de entorno, Git y ADB
python scripts/diagnostics/check_env.py
python scripts/diagnostics/check_git_state.py
python scripts/diagnostics/check_adb_device.py

# Enlaces y anclas de la documentación propia (AGENTS.md, docs/, coordination/, tests/, benchmarks/ y scripts/{diagnostics,validation,sync}/)
python scripts/diagnostics/check_doc_links.py
python scripts/diagnostics/check_doc_links.py --changed

# Suite integral de infraestructura (incluye 3 controles negativos aislados)
python scripts/validation/validate_all.py
```

---

## 3. Comando reproducible de compilación base Android en Windows (en unidad `E:`)

> Usar un worktree sin espacios ni OneDrive (p. ej. `E:\worktrees\minicpm-baseline-build`) y cachés en `E:\AndroidToolchain` debido al espacio limitado de `C:` (~5.4 GB libres).
> Nota sobre Windows: se reportó un atasco en `:app:buildGgmlCpu_v86`. El workaround excluye la tarea para el objetivo ARMv8.2-a. Falta reproducir el atasco y separar la hipótesis de `ProcessBuilder.inheritIO()` de otras causas. [Auditoría A02](IMPLEMENTATION_AUDIT.md#2-hallazgos-y-decisiones-pendientes).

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
& "E:\AndroidToolchain\sdk\build-tools\36.1.0\zipalign.exe" -c -P 16 4 $apk
Get-FileHash -Algorithm SHA256 -LiteralPath $apk
$readelf = "E:\AndroidToolchain\sdk\ndk\27.0.12077973\toolchains\llvm\prebuilt\windows-x86_64\bin\llvm-readelf.exe"
& $readelf -l <ruta-a-libminicpm_v_demo.so> | Select-String -Pattern 'LOAD'
```

### Preparación para pruebas en Huawei P50 Pro

El P50 Pro está conectado. El APK de host comparte el ID `com.tianchi.minicpmv` con el instalado y la firma difiere. Conservar ambos carriles del [preflight](PERFORMANCE_BASELINE.md#2-preflight-físico-e-instalación): referencia con la app actualmente instalada y variante de laboratorio con identificador propio para el checkout. Ejecutar instalación solo tras verificar el identificador y hash del artefacto separado. El comando que sigue inspecciona el teléfono y el APK existente.

```powershell
& "E:\AndroidToolchain\sdk\platform-tools\adb.exe" devices -l
& "E:\AndroidToolchain\sdk\platform-tools\adb.exe" -d shell pm path com.tianchi.minicpmv
& "E:\AndroidToolchain\sdk\build-tools\36.1.0\apksigner.bat" verify --print-certs $apk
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

## 5. Arneses del contrato API (añadido en `PLAN-002`, GLM/ZCode)

Contrato: [`docs/API_CONTRACT.md`](API_CONTRACT.md). Detalle de archivos y alcance: [`tests/integration/README.md`](../tests/integration/README.md).

```bash
python tests/integration/api_contract_check.py --fixtures tests/fixtures/api_contract_v0.json
python tests/integration/api_contract_curl.py
python tests/integration/api_contract_clients.py
node tests/integration/api_contract_client.mjs
```

| Comando | Resultado el 2026-12-04 | Qué cubre |
| :--- | :--- | :--- |
| `api_contract_check.py --fixtures` | exit 0: 32 vectores aceptados y 21 controles negativos rechazados | Valida el propio validador con sus mutaciones |
| `api_contract_curl.py` | exit 0: 32 de 32 | `curl` real contra el doble, captura estricta; repetido con `curl` 8.15.0 de Git for Windows y `curl` 8.21.0 de Windows |
| `api_contract_clients.py` | exit 0: 34 de 34 | SDK `openai` 2.24.0 e `httpx` 0.28.1; además caracteriza los 16 controles de flujo |
| `api_contract_client.mjs` | exit 0: 9 de 9 | `fetch` de Node v24.6.0; caracteriza los 16 controles de flujo |

Contra un servidor real (`FUNC-003`), con el token fuera del repositorio:

```bash
python tests/integration/api_contract_check.py --fixtures tests/fixtures/api_contract_v0.json \
  --live http://127.0.0.1:8080 --token-file <ruta fuera del repo> --canary "<texto único del prompt>"
```

Las filas de la [matriz](API_CONTRACT.md#12-matriz-de-pruebas) marcadas como de dispositivo o de runtime **no** están cubiertas por estos comandos. El ensayo de precarga de expertos para Qwen4, que exige dispositivo, está diseñado en [`docs/QWEN4_UPDATE_CONTRAST.md`](QWEN4_UPDATE_CONTRAST.md#8-propuesta-de-prueba-mínima-para-codex) y aún no se ha ejecutado.
