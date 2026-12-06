# Línea Base de Rendimiento — MiniCPM Local Runtime

> **Primer piloto físico ejecutado el 2026-12-04**. Tres respuestas exactas en la app oficial instalada. El archivo privado de la app oficial conserva identidad pendiente. El GGUF de referencia ya se identificó por SHA-256 en las dos rutas de la app de laboratorio. [Piloto físico con el modelo instalado](../benchmarks/results/20261204_58a413a_p50_piloto.md).

---

## 1. Configuración de referencia objetivo

| Campo | Valor conocido / fijado | Estado |
| :--- | :--- | :--- |
| Dispositivo objetivo | Huawei P50 Pro JAD-LX9 | Identificado por ADB USB |
| SoC / CPU | `SM8350`, `lahaina`, `arm64-v8a` | Propiedades verificadas. `/proc/cpuinfo` informa `asimddp`, `fphp` y `asimdhp`. El recibo nativo del laboratorio verificó el backend `libggml-cpu-v82.so` durante inferencia. |
| GPU | Adreno 660 | Reportado por SurfaceFlinger. Backends del runtime pendientes de prueba. |
| RAM | `MemTotal=7 623 492 KiB` y `MemAvailable=3 242 780 KiB` durante la inspección; `MemAvailable=3 515 204 KiB` en una segunda lectura de solo lectura (`PLAN-002`, app oficial sin ejecutarse) | Fotografía del sistema. El presupuesto del proceso bajo carga permanece indeterminado. |
| Sistema operativo | Android 12 (API 31), `EmotionUI_14.2.0` | Propiedades verificadas por ADB |
| Modelo de referencia | `MiniCPM5-15B-A2.5B Q3_gud-LCO` (~6.8 GB) | SHA-256 `eaf2ebe86871055a18785b2dc2ab57879db6da36bf6d01bf0a5742aef5870e17` en Descargas y en la copia privada de `.lab` |
| Motor y APK de referencia | `tc-mb/llama.cpp-omni@eefebf4e399a3cc99119cb097d6f4c9e8f329365` en `95d8ca8` | Artefacto verificado en host. Hash en [auditoría](IMPLEMENTATION_AUDIT.md). |
| Ejecución en app oficial | Antecedente reportado por el usuario y piloto registrado por Codex | [Tres corridas físicas](../benchmarks/results/20261204_58a413a_p50_piloto.json). La prueba P0–P6 de `.lab` por SAF pasó con el archivo canónico. La identidad del archivo privado cargado en la app oficial sigue pendiente. |

---

## 2. Preflight físico e instalación

Se inspeccionó el APK instalado mediante `adb -d shell pm path`, `dumpsys package`, copia temporal del APK base, `Get-FileHash` y `apksigner verify --print-certs` (0 en los dos APK). La copia temporal se eliminó. Sin acceso a los archivos privados de la app.

| Artefacto | Identidad Android | SHA-256 del APK | SHA-256 del certificado |
| :--- | :--- | :--- | :--- |
| App instalada, identificada por el usuario como oficial | `com.tianchi.minicpmv` 2.6 (18) | `7a3ff4cf67dd1030d6d4305d6dea2e00828e08d829de662e5a4a221f28393ad8` | `2ba2b89417ac4a79634c06d9b8cc0baac1d1a8b49937dd53b5d35a9c35637c93` |
| APK debug de referencia local sobre `95d8ca8` | `com.tianchi.minicpmv` 2.6 (18) | `858f2087eb987287a21c4b37551a1315d123683736af8aac0e305e9b36e5d05c` | `00eebec29c515b5e130b435bc420290ff7141389659a87c06ff6ed6d9aab115e` |

El APK local de `95d8ca8` usa el identificador de la app oficial con otra firma y se conserva como artefacto histórico de host. Para la validación del checkout se instaló `com.tianchi.minicpmv.lab`, con certificado, FileProvider y almacenamiento privado propios. El GGUF de Descargas se abrió mediante SAF y se verificó por hash. El usuario autorizó una copia privada temporal para el contraste de rutas, cuyo hash también coincide. El espacio libre de `26 629 748 KiB` corresponde al muestreo de preflight. [Evidencia de instalación y archivos](../benchmarks/results/20261204_58a413a_p50_q3gud_lco_extreme_ab.md).

## 3. Tabla de métricas de línea base (10 indicadores obligatorios)

Protocolo de medición: [`benchmarks/protocols/benchmark_protocol.v1.md`](../benchmarks/protocols/benchmark_protocol.v1.md).

| # | Métrica | Unidad | Baseline oficial (`MiniCPM-V-Apps`) | Estado | Etiqueta |
| :--- | :--- | :--- | :--- | :--- | :--- |
| 1 | Velocidad de generación (decode) | `tok/s` | `PENDIENTE_HARDWARE_FISICO` | No medido | `[PENDIENTE]` |
| 2 | Tiempo hasta el primer token (TTFT) | `ms` | `PENDIENTE_HARDWARE_FISICO` | No medido | `[PENDIENTE]` |
| 3 | Velocidad de procesamiento del prompt (prefill) | `tok/s` | `PENDIENTE_HARDWARE_FISICO` | No medido | `[PENDIENTE]` |
| 4 | RAM máxima (`VmHWM` / pico Total PSS) | `MB` | `PENDIENTE_HARDWARE_FISICO` | No medido | `[PENDIENTE]` |
| 5 | RAM sostenida (mediana `VmRSS` / PSS) | `MB` | `PENDIENTE_HARDWARE_FISICO` | No medido | `[PENDIENTE]` |
| 6 | Temperatura (inicial / pico / final batería y CPU) | `°C` | `PENDIENTE_HARDWARE_FISICO` | No medido | `[PENDIENTE]` |
| 7 | Tiempo de carga del modelo (cold / warm) | `ms` | `PENDIENTE_HARDWARE_FISICO` | No medido | `[PENDIENTE]` |
| 8 | Estabilidad de sesiones largas (N turnos / 10 min) | `tasa éxito / LMK` | `PENDIENTE_HARDWARE_FISICO` | No medido | `[PENDIENTE]` |
| 9 | Calidad de respuesta y razonamiento (batería fija `seed`) | `puntuación / diff` | `PENDIENTE_HARDWARE_FISICO` | No medido | `[PENDIENTE]` |
| 10 | Comportamiento en segundo plano (pantalla apagada EMUI) | `PASS / FAIL + ExitInfo` | `PENDIENTE_HARDWARE_FISICO` | No medido | `[PENDIENTE]` |

### 3.1 Piloto físico con el modelo instalado

El gestor mostró `MiniCPM5-15B-A2.5B`, `Q3_K · 2.5B 激活`, `Model ready`. El APK declara el filename de catálogo `Q3_gud-LCO` y su hash coincide con el APK oficial del preflight. El archivo cargado quedó sin acceso y la ficha del publicador identifica solo el artefacto de referencia. Esto deja pendientes las diez filas de la referencia canónica. En el piloto se midieron tres intervalos de primer texto visible (13.67–14.57, 12.52–13.28 y 11.50–12.41 s), respuesta completa y fin de UI, PSS máximo muestreado de hasta 3 027 815 KiB y batería de 29.9 a 31.7 °C. La salida del único oráculo fue exacta en las tres corridas. [Método, alcance y telemetría](../benchmarks/results/20261204_58a413a_p50_piloto.md).


### 3.2 Evidencia canónica en el APK de laboratorio

P0–P6 pasó en el APK `.lab` de Antigravity por SAF y en el APK remediado por ruta privada, después de confirmar el hash de los pesos. La respuesta de control volvió a ser exacta tras fallo y recarga en la misma Activity y PID. [Evidencia de recuperación](../benchmarks/results/20261204_58a413a_p50_q3gud_lco_extreme_ab.md).

Referencia instrumentada FASTEST `SAF → privado → privado → SAF`. Seis corridas medidas por ruta con tres hilos, afinidad `BIG_PRIME`, contexto 2048 y microbatch 256. El APK experimental `f845addda56736d5df45e2099b73bd99f3df5742220fe5933b1b190f7955de57` corresponde al árbol local sobre `58a413ae813157f02449ffc50e54deaf37d1b062` y al motor `eefebf4e399a3cc99119cb097d6f4c9e8f329365` con el puerto CPU experimental de slots. FASTEST se ejecutó con banco 0. [Configuraciones y recibos](../benchmarks/results/20261204_58a413a_p50_q3gud_lco_extreme_ab.json).

| Observación | SAF | Ruta privada |
| :--- | ---: | ---: |
| Prefill mediano (`tok/s`) | 8,227 | 9,152 |
| TTFT interno mediano (`ms`) | 14 934,5 | 13 484,0 |
| Decode mediano (`tok/s`) | 4,481 | 4,240 |
| Duración mediana (`ms`) | 22 125 | 20 893 |
| Pico observado de `VmHWM` (`KiB`) | 4 964 704 | 4 907 540 |
| Mediana de `VmRSS` muestreado tras la generación (`KiB`) | 4 724 538 | 4 585 130 |
| Temperatura de batería inicial / final por bloque (`°C`) | 34,7–34,9 / 38,0–38,9 | 34,6–34,8 / 38,0–38,4 |
| Mayor temperatura de CPU muestreada al inicio o fin de un turno (`°C`) | 91,3 | 90,6 |
| Tiempo de carga nativa observado en dos bloques (`ms`) | 261,3 y 265,5 | 263,9 y 261,8 |
| Estado térmico final en los dos bloques | 3 y 3 | 2 y 2 |

Los hashes de los prefijos de 32 tokens fueron idénticos en las doce corridas. El pico de PSS, una comparación de carga fría frente a caliente y la ejecución con pantalla apagada quedan sin medir en esta serie. La estabilidad sostenida sigue pendiente después del corte de alcance. [Informe de método y alcance](../benchmarks/results/20261204_58a413a_p50_q3gud_lco_extreme_ab.md).

El barrido LES del mismo APK cubrió las primeras 100 condiciones del orden fijado. La comparación de arranque emparejado de mmap y O_DIRECT completó tres turnos por brazo. El decode mediano quedó en 3,368 y 3,352 tok/s, con 1 255 212 y 1 581 984 KiB de pico RSS, respectivamente. El barrido y el contraste se conservaron como evidencia de laboratorio. [Método y resultados de E/S](../benchmarks/results/20261204_58a413a_p50_q3gud_lco_extreme_ab.md#repetición-de-es-en-orden-inverso).

En el contraste KV de contexto 2048, Q8_0 redujo la asignación de caché de 56,00 a 29,75 MiB, cambió el prefijo P1 y obtuvo 4,766 tok/s frente a 4,971 con F16. La medición incluye seis turnos por brazo. Se conserva F16 de inicio. El contraste emparejado de 4096 quedó incompleto tras el cierre solicitado. [Mediciones y alcance](../benchmarks/results/20261204_58a413a_p50_q3gud_lco_extreme_ab.md#cierre-de-las-repeticiones-adicionales).

### 3.3. Regímenes de inferencia y evidencia de hardware

| Régimen | Resultado y alcance |
| :--- | :--- |
| P1 de 128 tokens en `.lab` de Antigravity | **[medido]** `conditions[0]` (saf_canonical_antigravity), APK `4cd0e083…`, GGUF canónico por SAF, v82, 4T/4B, `n_ctx=2048`, FASTEST, `slot_bank=0` y `no_extra_bufts=true`. Mediana de tres turnos **6,255 tok/s**, máximo **6,380 tok/s**, `VmHWM=5 022 340 KiB`, máximo CPU muestreado 98,3 °C. El recibo nativo registra `affinity=DEFAULT`, máscara `0-7`. `BIG_PRIME` fue el valor promovido en otra configuración histórica. Ese recibo P1 tampoco informa el blocktime efectivo, aunque el ajuste correspondía al valor inicial. Q1 tuvo un cambio de primer plano, de ahí su exclusión del contraste. |
| Uso interactivo | **[reportado, sin instrumentación]** El usuario observó **6,0–6,9 tok/s** en generación larga de HTML. La sesión, el prompt exacto, los hashes, la métrica de interfaz y la térmica quedan sin recibos. El reporte previo de **5,5 tok/s** figura aparte en el JSON. El dato no completa filas canónicas de la app oficial ni certifica rendimiento sostenido. |
| Controles G000 privados y barrido corto | **[medido]** G000 FASTEST dio **4,330 y 4,853 tok/s** de mediana en rangos térmicos distintos. G001–G100 usaron 3T, salida de 32 tokens, blocktime 0 ms, banco compartido y ventana persistente apagada en los brazos LES. **[derivado]** En bancos ≥256 la mediana de las medianas de decode fue 3,275 tok/s, rango 2,809–3,524. Comparar estas condiciones como regímenes distintos del P1 largo; longitud, ruta, configuración y temperatura no se aislaron entre ambos. |
| OpenMP | **[medido]** En microbatch 1024, 0 ms dio 3,6975 tok/s (dos turnos) y 1 ms dio 5,387 (tres turnos). **[derivado]** 31,4 % menos con 0 respecto a 1 ms en ese contraste, con estado 3 al cierre de ambos. **[medido]** `UB2048-passive` registró 4,954 tok/s y cerró en estado 2, con blocktime efectivo de 200 ms. Esa celda aporta evidencia de la configuración observada. El efecto de `PASSIVE` verificado en inferencia sigue pendiente. |
| Memoria e I/O | **[medido]** 8 GB nominales, `MemTotal=7 623 492 KiB` y muestras de `MemAvailable` entre 3 242 780 y 3 515 204 KiB (aprox. 3,09–3,35 GiB). En un contraste privado inicial, FASTEST y LES 256 registraron `VmHWM` de 4 785 940 y 1 264 120 KiB. Miden picos históricos del proceso, incluyen memoria de archivo y no son tarifas fijas del presupuesto. El probe de `/data` en UFS (3.1 reportada) dio **1 273,55 MiB/s** con lecturas aleatorias de 1 MiB. Es régimen del probe, no una cota física demostrada ni evidencia de saturación por el motor. |

**[derivado]** Agrupar `les_grid_trials` del corte por `condition.moe_slot_bank` da 64 condiciones con banco ≥256 y 36 con banco 64/128. De las 64, 63 completaron tres turnos. De las 36, una completó tres. Las 36 de banco bajo usaron microbatch efectivo 4/8, cambiaron el prefijo P1 y cerraron en estado térmico 3. Las 64 de banco ≥256 conservaron el prefijo. La coincidencia de microbatch, banco y final térmico limita la atribución causal.

**[derivado]** Entre las 64 celdas de banco ≥256, las medianas de las medianas de decode fueron 3,047 tok/s con I/O 2 (`n=15`) y 3,332 tok/s con I/O 4 (`n=13`). Diferencia relativa de **+9,4 %** (redondeada). I/O 4 queda como candidato. Para atribuir ganancia o saturación hacen falta brazos emparejados y bytes físicos, latencias y cola de UFS. Predictor/lookahead de 1 a 8 no acreditaron ganancia reproducible en el barrido CPU con `shared=on`. Afirmar un efecto causal de 0 % requiere un contraste controlado. El pin crea y une auxiliares por capa. La contención de cómputo/E/S se conserva como hipótesis de prueba. [Código del pin](../llama.cpp-omni/src/llama-moe-slot.cpp#L443) · [Arnés y resumen](../benchmarks/results/20261204_58a413a_p50_q3gud_lco_extreme_ab.md).

Se conserva G001–G100 como el universo físico de este barrido. De las pruebas adicionales quedaron siete completas y el octavo intento cancelado. Las calibraciones siguientes se rigen por la [adenda de Fase 1](ROADMAP.md#adenda-de-cierre-de-fase-1) y la admisión futura de contexto por el [modelo de costes](UNIVERSAL_EDGE_RUNTIME_SPEC.md#41-admisión-física-de-contexto-y-límite-de-generación). [Recibos canónicos](../benchmarks/results/20261204_58a413a_p50_q3gud_lco_extreme_ab.json) · [Caracterización UFS](../benchmarks/results/20261204_58a413a_p50_lab001_perf_ab.md).

---

## 4. Reglas de actualización de línea base

1. Solo actualizar esta tabla con corridas reales ejecutadas bajo `benchmarks/protocols/benchmark_protocol.v1.md` y archivadas como JSON/Markdown en `benchmarks/results/`.
2. Vincular cada fila al **commit SHA exacto** del repositorio y al **SHA del submódulo `llama.cpp-omni`**.
3. Nunca reemplazar una línea base histórica sin preservar la comparación antes/después en `benchmarks/results/`.

## 5. Antecedentes externos (no son medidas del Huawei P50 Pro)

Añadido en `PLAN-002` (GLM/ZCode, 2026-12-04). Valores publicados por terceros, con su registro por corrida verificado. **No sustituyen ninguna fila de la tabla anterior** y no se pueden extrapolar al teléfono: son de Linux x86_64 en una VM, con un disco que entregó 0,28–0,29 GB/s durante el prefill. Registro completo, con hash, equipo, límite, configuración, orden, bytes físicos y alcance: [contraste de la actualización Qwen4](QWEN4_UPDATE_CONTRAST.md).

| Qué | Valor | Condiciones |
| :--- | :--- | :--- |
| Decode de Qwen4-35B-A3B AD-IQ2_XS sin precarga, 8 GB | 2,83 `tok/s` | Mediana de 3 lanzamientos; cgroup de 8 GB sin swap; contexto 2048; respuesta de 48 tokens tras una búsqueda de 520 |
| Lo mismo en la corrida original de factibilidad | 2,88 `tok/s` (6,02 y 6,13 a 12 y 16 GB) | Solo en prosa del publicador; contexto 1 024; sin registro por corrida |
| Precarga por operación, 8 GB | 5,61 `tok/s` | Mediana de 2 lanzamientos; mismo binario y pesos; tokens idénticos |
| Precarga agrupada por capa, 8 GB | 8,26 `tok/s` | Mediana de 2 lanzamientos; mismos bytes leídos que el control (3,27 y 3,29 GB) |
| Sin precarga y con precarga agrupada, 12 GB | 8,33 y 10,89 `tok/s` | 2 lanzamientos por modo |
| Paginación normal, 16 GB | 12,01 `tok/s` | 2 lanzamientos |
