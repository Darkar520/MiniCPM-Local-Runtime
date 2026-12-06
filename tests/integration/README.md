# Pruebas de Integración (`tests/integration/`)

Arneses del contrato API local descrito en [`docs/API_CONTRACT.md`](../../docs/API_CONTRACT.md). Son reproducibles, independientes del proveedor de IA y **solo inspectan bytes en el cable**: un resultado verde dice que un servidor, una captura o los vectores coinciden con el contrato; no dice nada sobre el modelo, el runtime ni el dispositivo.

| Archivo | Papel | Requiere |
| :--- | :--- | :--- |
| [`api_contract_check.py`](api_contract_check.py) | Comprobador. Modos: `--fixtures` (valida los vectores y sus controles negativos), captura (`--case` con `--response-file` de `curl -D -o`) y `--live` contra un servidor. | stdlib |
| [`api_contract_mock.py`](api_contract_mock.py) | **Doble de prueba**: repite los vectores por HTTP real en `127.0.0.1`. No hay modelo, runtime ni cola detrás. | stdlib |
| [`api_contract_curl.py`](api_contract_curl.py) | Reproduce los 32 vectores positivos con el `curl` que resuelve `PATH` e imprime su versión. | `curl` |
| [`api_contract_clients.py`](api_contract_clients.py) | SDK `openai` de Python e `httpx` contra el doble; caracteriza los controles negativos. | `openai`, `httpx` |
| [`api_contract_client.mjs`](api_contract_client.mjs) | `fetch` y `TextDecoder` de Node contra el doble; caracteriza los controles negativos. | Node ≥ 18 |
| [`api_contract_vectors.py`](api_contract_vectors.py) | Genera [`tests/fixtures/api_contract_v0.json`](../fixtures/api_contract_v0.json). | stdlib |

```bash
python tests/integration/api_contract_check.py --fixtures tests/fixtures/api_contract_v0.json
python tests/integration/api_contract_curl.py
python tests/integration/api_contract_clients.py
node tests/integration/api_contract_client.mjs
```

Códigos de salida del comprobador: `0` conforme, `1` discrepancia, `2` error de uso o transporte, `3` nada seleccionado. Los demás arneses usan `0`/`1` y `3` cuando falta su dependencia.

Contra un servidor real (`FUNC-003`), con el token fuera del repositorio y un texto centinela que no debe aparecer en ninguna respuesta:

```bash
python tests/integration/api_contract_check.py --fixtures tests/fixtures/api_contract_v0.json \
  --live http://127.0.0.1:8080 --token-file <ruta fuera del repo> --canary "<texto único del prompt>"
```

Alcance real (2026-12-04, `PLAN-002`): los cuatro comandos pasan **contra el doble de prueba**. Esa parte es circular por construcción respecto al texto del contrato; lo que no es circular es el comportamiento de los clientes reales (SDK `openai` 2.24.0 con `httpx` 0.28.1, `fetch` de Node v24.6.0, `curl` 8.21.0 de Windows y 8.15.0 de Git for Windows) ante el formato y ante cada violación. El arnés de `curl` imprime en su primera línea la versión del binario que resuelve `PATH`. Las filas de la [matriz](../../docs/API_CONTRACT.md#12-matriz-de-pruebas) marcadas como de dispositivo o de runtime siguen pendientes de `FUNC-002`/`FUNC-003`. La validación documental de Fase 0 reside en `scripts/validation/validate_all.py`.

## Espera de OpenMP en Huawei P50 Pro

El [ejecutable C](lab_omp_wait_probe.c) mide tiempo de CPU de los trabajadores en barrera con la misma `libomp.so` del APK de laboratorio. El [arnés ADB](lab_omp_wait_probe.py) verifica la identidad de la biblioteca, ejecuta el control fuera de la app en cinco procesos y guarda un JSON. Ejecutar una vez libre el dispositivo de mediciones de inferencia. El resultado cubre el comportamiento de la biblioteca en Android. Para atribuirle un efecto sobre P1, hace falta el recibo nativo y la medición en `.lab`.

```powershell
$stage = 'E:\worktrees\minicpm-func001-validation\phase2-canonical'
$sdk = 'E:\AndroidToolchain\sdk'
$clang = Join-Path $sdk 'ndk/27.0.12077973/toolchains/llvm/prebuilt/windows-x86_64/bin/aarch64-linux-android24-clang.cmd'
$apk = Join-Path $stage 'experimental-cpu-alloc-only.apk'
$lib = Join-Path $stage 'host-check-libomp-v82.so'
$probe = Join-Path $stage 'lab-omp-wait-probe'
python -c "import pathlib, sys, zipfile; pathlib.Path(sys.argv[2]).write_bytes(zipfile.ZipFile(sys.argv[1]).read('lib/arm64-v8a/libomp.so'))" $apk $lib
& $clang -std=c17 -O2 -Wall -Wextra -Werror -Xclang -fopenmp tests/integration/lab_omp_wait_probe.c $lib -o $probe
python tests/integration/lab_omp_wait_probe.py --adb (Join-Path $sdk 'platform-tools/adb.exe') --apk $apk --probe $probe --evidence (Join-Path $stage 'omp-wait-probe-evidence.json')
```

El arnés devuelve `0` si pasan los controles, `1` si discrepan los observables o la limpieza no pudo verificarse y `2` si se interrumpió la medición. [Prerregistro](../../benchmarks/results/20261204_58a413a_p50_q3gud_lco_extreme_ab.md).
