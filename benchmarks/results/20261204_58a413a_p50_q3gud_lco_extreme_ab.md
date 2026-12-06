# Validación física del MiniCPM5 Q3_gud-LCO canónico

Huawei P50 Pro JAD-LX9, Snapdragon 888, Android 12. Base de trabajo `58a413a`, motor `eefebf4e399a`. El expediente conserva el prefijo de la sesión del 4 de diciembre. La primera recuperación canónica de este informe se ejecutó el 5 de diciembre de 2026 (hora de Costa Rica). [Datos en JSON](20261204_58a413a_p50_q3gud_lco_extreme_ab.json) · [Auditoría y prerregistro](../../docs/AUDITORIA_CODEX_FUNC001_LAB001_20261204.md).

## Identidad e integridad

Las rutas compartida y privada de laboratorio arrojan 6 819 610 624 bytes y SHA-256 `eaf2ebe86871055a18785b2dc2ab57879db6da36bf6d01bf0a5742aef5870e17`. El usuario autorizó una copia temporal a `com.tianchi.minicpmv.lab`. El original permanece en Descargas. La cabecera GGUF v3 contiene 418 tensores, arquitectura `minicpm5_moe`, layout LES `expert_major_packed`, 160 expertos enrutados por capa de los que selecciona 16 y un experto compartido. Los 15B totales y 2,5B activos son los valores nominales del modelo.

El hash inicial del APK oficial `com.tianchi.minicpmv` fue `7a3ff4cf67dd1030d6d4305d6dea2e00828e08d829de662e5a4a221f28393ad8`. La selección y el acceso a archivos se realizaron en `.lab`. El piloto oficial anterior mantiene pendiente la identidad del archivo privado cargado. [Línea base](../../docs/PERFORMANCE_BASELINE.md).

## Recuperación física

| APK y ruta | Resultado | Alcance |
|---|---|---|
| APK de Antigravity ya instalado `4cd0e083…`, canónico SAF | `OK (1 test)`, 54,453 s, PID 10191 | El test verificó SHA-256 de los bytes por SAF, generó el control exacto, recibió `PREFILL_FAILED` tras la inyección, rechazó otra generación, descargó dos veces hasta cero handles y recargó el mismo archivo. También verificó limpieza tras fallo de preparación, respuesta exacta al recuperar y continuidad de Activity/PID. |
| APK remediado `4eaf7b4b…`, canónico privado | `OK (1 test)`, 159,701 s, PID 21420 | El test repitió los mismos criterios sobre la copia privada. La duración incluye la espera mientras se verificaba el SHA-256 en segundo plano antes de traer `.lab` al frente por ADB. |

El prompt pide resolver 37 × 19 y añadir ocho palabras en un orden exacto. El oráculo comparado fue `703 alpha beta gamma delta epsilon zeta eta theta`. La aceptación en la variante remediada y la evidencia visual de las señales de UI se registran por separado.

En el APK remediado, la captura de `/proc/21420/task/*/status` documentó los TID 23225, 23163, 23164 y 23165 en CPU 4, 5, 6 y 7 respectivamente. Durante la liberación se observó el TID 23165 volver temporalmente a `0-7` y luego a CPU 7 tras la recarga.

El test posterior `verifyReversibleCpuAffinityOnHuawei` completó esa transición en el APK experimental con PID 26695. Los TID 26761, 26784, 26785 y 26786 mostraron máscaras `4/5/6/7`, luego `4/5/6/0-7` y finalmente `0-7/0-7/0-7/0-7`. La reversibilidad quedó verificada; la comparación térmica sostenida tiene su propio criterio de aceptación.

Comando de prueba del APK anterior, después de elegir el GGUF canónico con el selector de documentos de `.lab`.

```powershell
& 'E:\AndroidToolchain\sdk\platform-tools\adb.exe' -d shell am instrument -w -r -e class 'com.example.minicpm_v_demo.RuntimeRecoveryLabTest#recoverFromRealPrefillAndPartialPreparationInSameActivity' 'com.tianchi.minicpmv.lab.test/androidx.test.runner.AndroidJUnitRunner'
```

## Rendimiento y alcance

El comparativo de almacenamiento usa el mismo APK, mismo GGUF, mismo backend y FASTEST en ambas rutas. El contraste subsiguiente mantiene `/data` y varía LES. Los resultados de Antigravity con AD-IQ3_XXS constituyen un piloto histórico y no intervienen en estas estimaciones.

El APK anterior de Antigravity también completó una condición canónica SAF con 4 hilos, afinidad DEFAULT y contexto 2048. Para P1, tres corridas calientes de 128 tokens dieron medianas de **10,420 tok/s de prefill**, **6,255 tok/s de decode**, **11 761 ms a primer fragmento JNI** y **32 061 ms de duración**. Pico `VmHWM` observado de 5 022 340 KiB y CPU máxima de 98,3 °C durante una de las tres corridas. Q1 resultó exacto. La app permaneció inicialmente en segundo plano y el host la llevó al frente durante Q1; su latencia Q1 de 117 266 ms conserva esa incidencia. Los datos P1 son descriptivos de ese APK y quedan fuera del contraste emparejado.

El usuario informó haber visto **5,5 tok/s** tras cargar el modelo que identificó como correcto y enviar un par de mensajes. El APK, los ajustes, el prompt, la temperatura y la definición de la tasa de esa sesión quedaron sin registrar. El dato se conserva como observación de uso y queda fuera de las medianas instrumentadas.

Con el APK remediado se ejecutaron las mismas tres comprobaciones de calidad en ambas rutas. Los tres hashes completos de salida coincidieron. Las dos celdas mantuvieron FASTEST, contexto 2048, 4 hilos, DEFAULT, `extra_bufts=off` y el backend verificado `libggml-cpu-v82.so`. El hilo `llama-engine` se observó con máscara `0-7`. Ambos intentos llegaron a estado térmico 3 justo antes de P1 y el arnés detuvo el bloque. Los valores de carga y Q1 son observaciones individuales.

| Ruta | CPU/batería inicial HAL | Carga | Primer fragmento JNI Q1 | Calidad | P1 |
|---|---:|---:|---:|---:|---|
| SAF/FUSE | 47,1 / 38,0 °C | 270,9 ms | 11 863 ms | 3/3 exactas | Parada térmica |
| Privada `/data` | 50,1 / 37,7 °C | 282,1 ms | 11 535 ms | 3/3 exactas | Parada térmica |

En el APK experimental se completó la secuencia FASTEST SAF → privado → privado → SAF con 3T [4–6], contexto 2048, microbatch 256, KV F16 y flash habilitado. Cada bloque incluyó un calentamiento y tres corridas medidas de 32 tokens. La CPU máxima inicial estuvo entre 40,4 y 45,1 °C, con batería de 34,6 a 34,9 °C. Los hashes de prefijo coincidieron.

| Ruta FASTEST | n | Prefill mediano | Decode mediano | TTFT interno mediano | Duración mediana |
|---|---:|---:|---:|---:|---:|
| SAF/FUSE | 6 | 8,227 tok/s | 4,481 tok/s | 14 934,5 ms | 22 125 ms |
| Privada `/data` | 6 | 9,152 tok/s | 4,240 tok/s | 13 484,0 ms | 20 893 ms |

La ruta privada redujo 9,7 % la mediana de TTFT. Ambos bloques SAF terminaron sus corridas y el sensor reportó estado térmico 3 al cierre. Los dos bloques privados cerraron en 2. La comparación separa las rutas con banco cero. El contraste de LES dentro de `/data` se registra por separado.

El contraste combinado agregó el brazo /data con banco 256, Expert Predictor activo, lookahead 2 y cuatro trabajadores de E/S sobre el mismo APK y la configuración 3T de los controles por ruta. Su inicio fue 42,1 °C de CPU y 34,8 °C de batería, dentro del intervalo de los cuatro bloques FASTEST. La tercera corrida se detuvo por temperatura. En las dos corridas terminadas, el prefijo coincidió con FASTEST.

| Perfil | n | Decode mediano | TTFT interno mediano | Pico de RSS (VmHWM) |
|---|---:|---:|---:|---:|
| FASTEST por SAF | 6 | 4,481 tok/s | 14 934,5 ms | 4 964 704 KiB |
| LES 256 por /data | 2 | 2,129 tok/s | 14 348,5 ms | 1 337 048 KiB |

El perfil combinado observó un pico de RSS 73,1 % menor y un decode 52,5 % más bajo. La comparación es descriptiva, con un solo bloque LES y parada antes de la tercera corrida. Durante ese bloque, /proc/16837/task/*/status mostró cuatro TID llamados llama-engine, con máscaras 4/5/6/4. El código del pin crea el trabajador de lookahead y los lectores de E/S después de aplicar afinidad al hilo llamante. La identidad funcional del cuarto TID sigue pendiente. Hace falta nombrar y medir los trabajadores de E/S y de lookahead para distinguir la afinidad efectiva del equipo OpenMP y del resto del runtime.

La lectura del pin confirma que `O_DIRECT` en la carga residente desactiva mmap si abre correctamente. El runtime de expertos LES abre su propio descriptor bufferizado. Un contraste de `O_DIRECT` identifica la ruta del cargador residente con slot bank fijado. Habilitarlo en FASTEST sustituiría el mapeo de los carriers por buffers residentes, fuera del presupuesto del P50 Pro. El prewarm requiere slots, ventana de decode y una tabla de enrutamiento específica del mismo artefacto.

### Límite del banco LES en el backend CPU pineado

Los bancos **64, 128, 256, 384 y 512** por ruta privada fallaron al cargar el mismo tensor `blk.1.ffn_down_exps.weight`. El motor devolvió `backend has no alloc-only buft`. El pin implementa esa extensión en Metal y el cargador registra esos búferes en el bucle de dispositivos de offload. El backend CPU necesita un búfer de asignación distinto del buffer mapeado, con memoria escribible para los expertos. En ese pin, cambiar predictor, prefetch o hilos de E/S no alcanza la fase de inferencia con un banco positivo. El puerto CPU se prueba por separado en un worktree del motor autorizado.

El candidato aislado `codex/les-cpu-alloc-only` añade un tipo de búfer CPU que separa la asignación de los slots del mapeo de pesos, y registra ese tipo en el cargador. El APK experimental `f845addd…` (41 425 220 B) conserva la firma de `.lab` y pasó la verificación de 16 KiB de sus 19 ELF. El diff del motor tiene SHA-256 `8173a335a219157e765d58b31b0fec750b2cc11218e5ff4aefaae1bc5ab26fe`. El pin del checkout principal sigue en `eefebf4e399a`. [Parche reproducible del puerto CPU](20261204_58a413a_p50_les_cpu_alloc_only.patch).

La verificación Linux en WSL confirmó que el tipo CPU es distinto del mapeado y conserva memoria alineada escribible. En Android, el banco 128 cargó `CPU_AllocOnly` de 165,00 MiB y `CPU_Mapped` de 930,01 MiB. El motor aplicó el límite conservador de microbatch `floor(128/16)=8`, lo que hizo fallar la aserción inicial del arnés antes de la generación. El banco 256 ejecutó P1 de 32 tokens con `n_ubatch=256`, empaquetado en 27/27 capas y los cuatro trabajadores de E/S verificados. Su prefijo F16 coincidió con el de FASTEST. En los primeros pasos de decode el runtime registró 432 fallos, cero aciertos y 557 MiB solicitados por `preadv` por paso, con la ventana persistente apagada. Esos bytes son lógicos y pueden incluir datos en caché del sistema.

La primera comparación privada FASTEST → LES mantuvo el APK experimental, backend v82, 3T DEFAULT, contexto 2048, microbatch 256, KV F16, blocktime 0 y el mismo límite de 32 tokens. La CPU máxima inicial del HAL fue 42,8 °C en ambos bloques, con batería de 33,0 y 34,1 °C. El calentamiento quedó fuera de las medianas.

| Caso privado | n | Prefill mediano | Decode mediano | TTFT interno mediano | `VmHWM` máximo | `RssAnon` mediano |
|---|---:|---:|---:|---:|---:|---:|
| FASTEST, banco 0 | 3 | 9,480 tok/s | 4,450 tok/s | 13 066 ms | 4 785 940 KiB | 92 852 KiB |
| LES, banco 256 | 3 | 11,139 tok/s | 3,444 tok/s | 10 829 ms | 1 264 120 KiB | 310 416 KiB |

El conjunto de hashes de texto P1 coincidió entre condiciones. La caída observada de `VmHWM` fue de 73,6 % y el decode bajó 22,6 %. `RssAnon` aumentó al usar memoria asignada para slots. El orden de la primera corrida fue FASTEST → LES. Falta repetir con orden inverso antes de atribuir magnitudes estables.

La revisión cruzada del candidato detectó que una excepción de lectura puede propagarse desde el callback de expertos dentro de OpenMP y escapar del protocolo de recuperación JNI. Antes de integrar, la ruta debe invalidar los slots afectados y propagar un fallo del grafo anterior al siguiente `matmul`, con una fixture propia para inyectar el error. La ventana lógica y el aparcado de buffers Metal son mecanismos distintos. El CPU usa sus propios buffers anfitrión.

### Prewarm y lookahead observados en CPU

Una corrida de calibración distinta de P1 registró rutas de los expertos del mismo GGUF canónico. La tabla final tuvo 28 filas, 27 capas con observaciones y hasta 16 expertos por capa. El SHA-256 de la tabla instalada fue `eeebf91df764e2259f434e8ee482a087b369b5bd5bab5264dbdbc452f5babff2`. Los IDs, el hash de la traza y la procedencia del modelo están en el JSON. Se mantuvieron fijos el banco 512, la ventana 16, el predictor entrenado, lookahead profundidad 2 y cuatro hilos de E/S. El motor registró peticiones de prefetch con ambas configuraciones.

| P1 privado | n | Prefill mediano | Decode mediano | TTFT interno mediano | Aciertos en el primer paso de decode observado |
|---|---:|---:|---:|---:|---:|
| Prewarm activo | 3 | 10,491 tok/s | 3,527 tok/s | 11 619 ms | 86/432 |
| Prewarm apagado | 3 | 10,625 tok/s | 3,534 tok/s | 11 521 ms | 0/432 |

El control térmico de esta pareja registró 44,4 y 45,5 °C de CPU, con batería de 35,0 y 34,9 °C. El motor informó 432 expertos leídos y publicados antes de prefill, 556,9 MiB lógicos y reenganche posterior sin I/O de esos slots. El primer paso de decode bajó de 432 a 346 fallos. El mantenimiento de la caché fue observable y el tiempo total mediano quedó en 20 290 frente a 20 292 ms. El prefijo generado coincidió. Las cifras de I/O son lecturas lógicas del runtime.

### O_DIRECT del cargador residente

En el APK experimental con 256 slots, 3T DEFAULT y el mismo prefijo de 32 tokens, cada modo completó tres corridas tras el calentamiento. El recibo del loader verificó `mmap=false, direct_io=true` y un búfer residente `CPU` de 929,92 MiB. En el otro brazo verificó `mmap=true, direct_io=false` y `CPU_Mapped` de 930,01 MiB. Ambos mantuvieron un banco CPU de 330,00 MiB y el mismo hash de texto en los prefijos medidos.

| Cargador residente | Prefill mediano | Decode mediano | TTFT interno mediano | `VmHWM` máximo | `RssAnon` mediano |
|---|---:|---:|---:|---:|---:|
| O_DIRECT | 11,131 tok/s | 3,405 tok/s | 10 815 ms | 1 573 552 KiB | 1 120 020 KiB |
| mmap | 11,210 tok/s | 3,400 tok/s | 10 825 ms | 1 258 280 KiB | 309 236 KiB |

Los resultados son descriptivos. El registro al inicio de los dos bloques dio 37,1 y 42,8 °C de CPU, una diferencia de 5,7 °C frente a la tolerancia emparejada de 5 °C. O_DIRECT se aplicó al cargador residente. El FD que lee los expertos por `preadv` conservó su modalidad bufferizada. Los tiempos observados de generación fueron similares y el modo directo tuvo mayor memoria anónima.

### Sondas FASTEST de afinidad, KV y OpenMP

La primera sonda corta Q8_0 con Flash Attention y contexto 2048 generó 32 tokens con banco 0. JNI registró **29,75 MiB de KV** con K y V en Q8_0, `n_ubatch=256` y `kmp_get_blocktime=0`. Los tres TID de cómputo se observaron con máscaras individuales **4, 5 y 6**. La prueba cambió varias palancas a la vez y consta como comprobación de aplicación física. Las comparaciones específicas de KV se ejecutan con los demás parámetros fijos.

| Contexto | KV F16/F16 con flash | KV Q8_0/Q8_0 con flash | Diferencia de asignación KV |
|---:|---:|---:|---:|
| 2048 | 56,00 MiB | 29,75 MiB | −26,25 MiB |
| 4096 | 112,00 MiB | 59,50 MiB | −52,50 MiB |

Las siguientes cifras de P1 corresponden al calentamiento único de cada celda. Las temperaturas iniciales CPU/HAL difirieron 7,4 °C en 2048 y 22,0 °C en 4096. Cada par describe las condiciones observadas.

| Contexto | KV | Prefill | Decode | RssAnon después del calentamiento |
|---:|---|---:|---:|---:|
| 2048 | F16 | 7,724 tok/s | 3,708 tok/s | 214 396 KiB |
| 2048 | Q8_0 | 7,789 tok/s | 3,889 tok/s | 188 076 KiB |
| 4096 | F16 | 7,961 tok/s | 3,792 tok/s | 270 620 KiB |
| 4096 | Q8_0 | 8,015 tok/s | 3,944 tok/s | 217 356 KiB |

La caché usó 46,875 % menos memoria en ambos contextos. Las tres salidas de calidad Q8_0 fueron exactas en ambos contextos y coincidieron con los hashes de referencia. El prefijo de 32 tokens de P1 difirió frente a F16, así que la sonda acredita el ahorro de KV y el resultado de la batería corta. No basta para promover la cuantización de KV ni estimar velocidad sostenida.

Para la repetición de calidad se emparejan F16 y Q8_0 con flash, afinidad `DEFAULT`, tres hilos y `n_ubatch=256` en cada contexto. Se alterna el orden de los brazos por contexto y se mide el conjunto de respuestas exactas, separado de las corridas de rendimiento. La batería corta histórica de Q8_0 usó `BIG_PRIME`. La repetición cotejará hashes de calidad para ambos brazos con la misma afinidad y guardará también cualquier fallo o parada térmica.

### Microbatch y espera OpenMP

Se han registrado 12 de 12 celdas de la matriz de microbatch y espera OpenMP.

Con FASTEST por /data, 3T [4–6], F16 y flash habilitado, el caso con microbatch 256 comparó dos valores de blocktime. El motor confirmó el valor efectivo y el prefijo de 32 tokens coincidió. Las temperaturas HAL iniciales fueron 41,8 y 41,4 °C de CPU, con batería de 34,6 y 34,8 °C.

| Microbatch | Espera solicitada | Blocktime efectivo | n | Prefill mediano | Decode mediano | TTFT interno mediano | CPU máxima muestreada | Estado térmico al cierre |
|---:|---|---:|---:|---:|---:|---:|---:|---:|
| 256 | Blocktime 0 | 0 ms | 3 | 8,457 tok/s | 3,922 tok/s | 14 603 ms | 94,6 °C | 3 |
| 256 | Blocktime 1 | 1 ms | 3 | 9,347 tok/s | 5,104 tok/s | 13 108 ms | 93,6 °C | 3 |
| 256 | PASSIVE solicitado | 200 ms | 3 | 8,022 tok/s | 4,980 tok/s | 15 282 ms | 95,3 °C | 3 |
| 512 | Blocktime 0 | 0 ms | 3 | 8,501 tok/s | 3,996 tok/s | 14 572 ms | 94,6 °C | 3 |
| 512 | Blocktime 1 | 1 ms | 3 | 8,446 tok/s | 4,601 tok/s | 14 661 ms | 95,0 °C | 3 |
| 512 | PASSIVE solicitado | 200 ms | 3 | 7,942 tok/s | 4,589 tok/s | 15 593 ms | 95,3 °C | 3 |
| 1024 | Blocktime 0 | 0 ms | 2 | 8,058 tok/s | 3,697 tok/s | 15 290 ms | 90,3 °C | 3 |
| 1024 | Blocktime 1 | 1 ms | 3 | 8,462 tok/s | 5,387 tok/s | 14 120 ms | 95,3 °C | 3 |
| 1024 | PASSIVE solicitado | 200 ms | 3 | 8,596 tok/s | 4,717 tok/s | 14 356 ms | 95,3 °C | 3 |
| 2048 | Blocktime 0 | 0 ms | 3 | 8,632 tok/s | 4,148 tok/s | 14 348 ms | 89,9 °C | 3 |
| 2048 | Blocktime 1 | 1 ms | 3 | 8,358 tok/s | 4,576 tok/s | 14 662 ms | 95,6 °C | 3 |
| 2048 | PASSIVE solicitado | 200 ms | 3 | 9,143 tok/s | 4,954 tok/s | 13 204 ms | 95,0 °C | 2 |

Se completaron 35 turnos medidos de 36 previstos. El brazo de 1024 con blocktime 0 se detuvo antes de su tercera corrida. En los cuatro tamaños, la mediana observada con 1 ms superó a la de 0 ms. La mayor mediana de los bloques fue 5,387 tok/s en 1024 con 1 ms. En 256 con 1 ms, un turno dio 5,487 tok/s. En todos los bloques de 0 o 1 ms apareció estado severo. El orden por tamaño fue 0 → 1 → PASSIVE. La repetición contrabalanceada y la mejora térmica sostenida quedan pendientes. El prompt de 117 tokens cabe completo en los cuatro tamaños de microbatch previstos, por lo que esta matriz no mide diferencias por dividir prompts largos en varios microbatches.

El brazo PASSIVE registró el ajuste de entorno como solicitado y mostró blocktime efectivo de 200 ms. Falta un observable independiente de la política efectiva. Solo el bloque PASSIVE de 2048 cerró en estado 2. Las cifras no aíslan el efecto de PASSIVE.

La auditoría del ELF confirmó que ambos APK contienen el mismo libomp.so, compilado para Android con Clang 18.0.1, y exportan kmp_get_blocktime, kmp_get_library y omp_display_env. En la revisión exacta del toolchain, PASSIVE comparte el modo throughput con KMP_LIBRARY, marca una bandera interna y usa blocktime 0 cuando no se proporciona un valor. El modo de biblioteca, por sí solo, no prueba esa bandera. Para verificar el efecto queda un control ACTIVE/PASSIVE en procesos nuevos con las variables rivales ausentes, lectura del modo y blocktime, y observación del tiempo de CPU de los trabajadores en espera. [Fuente exacta del toolchain Android](https://android.googlesource.com/toolchain/llvm-project/+/d8003a456d14a3deb8054cdaa529ffbf02d9b262/openmp/runtime/src/kmp_settings.cpp?format=TEXT).

**Control complementario prerregistrado**. Compilar un ejecutable ARM64 que enlace el mismo `libomp.so` de `.lab`. En el Huawei, iniciar procesos nuevos en orden `ACTIVE → PASSIVE → PASSIVE → ACTIVE → ACTIVE con KMP_BLOCKTIME=0`, con entorno limpio y cuatro hilos. Durante ocho esperas de 30 ms del hilo maestro, registrar para los otros tres hilos el tiempo de CPU y el tiempo transcurrido en la barrera. Descartar el calentamiento y guardar el PID, el modo de biblioteca, el blocktime efectivo, `omp_display_env` y los tiempos crudos. Exigir que PASSIVE muestre blocktime 0 y menos tiempo de CPU por unidad de espera que ACTIVE en ambos pares. El control con `KMP_BLOCKTIME=0` comprueba si un cambio de blocktime por sí solo suprime la espera activa. Este microensayo verifica el comportamiento del DSO en el dispositivo. La activación efectiva dentro del proceso de inferencia y su efecto sobre P1 requieren recibos y corridas adicionales en `.lab`. Ejecutar el control fuera del barrido térmico.

El ejecutable `2141102a…` compiló para AArch64. La biblioteca que cargará tiene SHA-256 `268e38fc…`. La medición del control en el Huawei queda en cola tras las ablaciones. [Comandos y arnés](../../tests/integration/README.md#espera-de-openmp-en-huawei-p50-pro).

**Recibo dentro de `.lab`**. Añadir al recibo ya existente el modo leído mediante `kmp_get_library()` y aceptar `active` o `passive` únicamente en la instrumentación. El entorno de cada brazo excluye las dos variables rivales y queda aislado en un proceso nuevo. El ensayo fijará `FASTEST`, `n_ubatch=1024`, tres hilos, afinidad y GGUF. Se alternará `ACTIVE → PASSIVE → PASSIVE → ACTIVE`, con el contraste explícito `blocktime=0` como diagnóstico adicional. El criterio de activación combina la política solicitada, el modo y el blocktime nativos con el control independiente del tiempo de espera. Si el recibo discrepa, conservar el intento como tal y evitar atribuirle los tiempos a la política solicitada. La sola identificación del modo de biblioteca es insuficiente para observar la bandera interna.

### Afinidad térmica sostenida

Con FASTEST, ruta privada y 32 tokens por turno, se intentaron diez turnos continuos tras un calentamiento en orden 3T → 4T → 4T → 3T. La condición 3T usó CPU 4–6, y 4T añadió X1 en CPU 7. La temperatura de CPU de la tabla es la máxima muestreada en los extremos de cada turno. El HAL mide por separado la batería al inicio y al cierre.

| Bloque | CPU inicial HAL | Batería inicial → final | CPU máxima muestreada | Turnos medidos | Decode turno 1 → último | Parada |
|---|---:|---:|---:|---:|---:|---|
| 3T, ida | 39,8 °C | 34,8 → 39,0 °C | 95,0 °C | 3/10 | 3,810 → 4,001 tok/s | Antes del turno 4 |
| 4T, ida | 52,5 °C | 35,1 → 39,0 °C | 87,6 °C | 2/10 | 3,024 → 3,032 tok/s | Antes del turno 3 |
| 4T, vuelta | 45,5 °C | 34,9 → 39,0 °C | 86,3 °C | 3/10 | 3,010 → 3,356 tok/s | Antes del turno 4 |
| 3T, vuelta | 41,1 °C | 35,0 → 38,5 °C | 89,6 °C | 3/10 | 4,660 → 3,848 tok/s | Antes del turno 4 |

Android llegó a estado térmico severo (3) en los cuatro bloques y el arnés interrumpió la siguiente generación. El hash P1 permaneció igual en los turnos terminados. Cada bloque empezó con estado térmico 1 y los dos de la vuelta difirieron 4,4 °C de CPU inicial. El turno 10 queda sin medir en ambas configuraciones. Los datos describen ráfagas anteriores a la parada y no justifican elegir un óptimo sostenido.

### Barrido LES con corte de 100 celdas

El manifiesto del JSON enumera los cinco tamaños de banco, ambos valores de predictor, las cinco profundidades y los cuatro tamaños del equipo de E/S en el orden fijado con semilla 58. El control G000 FASTEST completó tres corridas tras calentamiento. Registró 9,563 tok/s de prefill, 4,330 tok/s de decode y TTFT interno de 12 570 ms como medianas. Empezó en 43,1 °C de CPU y 34,7 °C de batería y alcanzó estado térmico 3 al cierre. Eso permite un contraste de ráfaga, con el alcance térmico registrado. Las celdas LES se agregan al JSON al terminar cada intento.

El primer corte registra ocho celdas LES. Cinco completaron las tres corridas; las dos primeras de 128 slots y la primera de 64 se detuvieron antes de la tercera. Los ocho bloques alcanzaron estado térmico 3. En las dos celdas de 128 slots, con microbatch efectivo 8, los prefijos coincidieron entre sí y difirieron de G000. La celda de 64 slots usó microbatch efectivo 4 y generó otro prefijo. Para atribuir las diferencias se requieren controles con el mismo microbatch efectivo, cotejo de IDs de tokens o logits y la batería determinista Q1 con los mismos pesos.

Al corte de 12 celdas, las siete con bancos de 256 slots o más completaron tres turnos por celda, conservaron el hash de G000 y obtuvieron medianas de decode de 3,020–3,431 tok/s. Sus picos de RSS fueron de 1 258 156 a 1 343 924 KiB, frente a 4 858 292 KiB del control. Las cinco celdas con bancos de 64 o 128 tenían hash distinto y se detuvieron térmicamente tras dos corridas medidas. Los doce bloques cerraron en estado 3. Son resultados parciales de esta matriz.

La celda G013, banco 256, predictor apagado, lookahead 1 y ocho hilos de E/S, fue la primera con tres corridas, hash de G000 y cierre térmico inferior a 3. Midió 11,318 tok/s de prefill, 3,393 tok/s de decode, TTFT de 10 753 ms y pico de RSS de 1 264 796 KiB. Es una candidata de ahorro de memoria y latencia inicial. La caída de decode y la prueba sostenida pendiente impiden promover el perfil.

Corte de 48 celdas, con el mismo proceso de barrido y sin reinicio del protocolo. El resultado de prefijo se refiere al texto en las corridas terminadas.

| Banco | Celdas intentadas | Tres corridas | Prefijo FASTEST | Cierre térmico severo | Contadores por PID |
|---:|---:|---:|---:|---:|---:|
| 64 | 13 | 0 | 0 | 13 | 13 |
| 128 | 9 | 0 | 0 | 9 | 9 |
| 256 | 9 | 9 | 9 | 8 | 9 |
| 384 | 10 | 10 | 10 | 10 | 10 |
| 512 | 7 | 6 | 7 | 7 | 7 |

Las 23 celdas incompletas se detuvieron por el guard térmico antes de la tercera corrida medida. G031 y G039 arrancaron con una diferencia de 5,7 °C frente a G000 en el segundo muestreo HAL. Se conservan para descripción y quedan fuera de una atribución emparejada. La mayor mediana de decode con prefijo coincidente fue 3,503 tok/s en G015, que cerró con estado 3. Este corte conserva por separado el único cierre inferior a 3, G013.

La auditoría posterior cotejó los SHA-256 de las 48 trazas crudas y filtró cada una por el PID del ensayo. Confirmó v82, banco, microbatch efectivo y equipo de E/S en las 48 celdas. El cargador registró predictor entrenado en 22 celdas y el router de la capa en las otras 26. Las 35 condiciones con profundidad positiva mostraron esa profundidad y lecturas de prefetch. Las 13 condiciones con profundidad cero tuvieron cero lecturas de prefetch. Así se verifica por separado el predictor elegido y la activación de lookahead.

Tras la reconexión, FASTEST se repitió en el mismo APK, GGUF y configuración como G000-FASTEST-private-R2. Los sensores HAL marcaron 35,7 °C de CPU y 28,4 °C de batería al arranque. El control original empezó en 43,1 y 34,7 °C. El nuevo bloque registró tres corridas con el mismo hash de texto, 10,110 tok/s de prefill, 4,853 tok/s de decode y TTFT mediano de 12 401 ms. Android registró estado 0 al inicio y al cierre. Las cifras describen los dos rangos observados. El arnés registra el control elegido por celda y aplica la tolerancia original de 5 °C de CPU y 2 °C de batería con una sola lectura antes del lanzamiento.

G049 completó las tres corridas y registró estado 2 al cierre con el mismo prefijo que FASTEST. Arrancó a 41,4 °C de CPU y 32,7 °C de batería, por lo que quedó emparejada con G000 original. El arnés dejó ese identificador en su recibo. Dio 2,983 tok/s de decode, TTFT de 11 249 ms y pico RSS de 1 261 032 KiB. Las 48 celdas previas permanecen bajo su protocolo original.

En el corte de 61 celdas, 35 tienen tres corridas terminadas. Dos cumplen además igualdad de prefijo, inicio dentro de la tolerancia de su FASTEST y cierre inferior a estado 3. En G013, el pico RSS fue 74,0 % menor, el decode 21,6 % menor y la mediana de RSS anónima 244,8 % mayor que G000. Estos indicadores miden propiedades distintas de los mapeos y las asignaciones. El resumen de frontera compara cada resultado con el FASTEST de su rango térmico. Los bloques cortos no acreditan rendimiento sostenido ni consumo de energía.

**Repetición independiente de finalistas**. Una vez completas las 100 condiciones autorizadas, fijar hasta dos finalistas de la frontera exploratoria. Elegir el mayor decode relativo y el menor pico RSS relativo frente al FASTEST térmico correspondiente. Si coinciden, repetir esa configuración una vez como finalista. Si no queda una celda elegible, registrar el conjunto vacío. Guardar la selección y las condiciones efectivas antes de repetir. Correr Q1 y la batería fija con FASTEST y cada finalista. Después, contrastar cada finalista con FASTEST en orden ABBA, con el mismo P1, 32 tokens de salida y diez turnos previstos por bloque. Mantener hashes, ventanas térmicas, equipo, perfil de KV y guardas, e informar la caída del primer al último turno medido y las paradas. Usar la repetición para decidir si la clasificación de las ráfagas se mantiene. El criterio de promoción sigue siendo el prerregistrado en la auditoría original.

## Reproducción de las celdas instrumentadas

Cada entrada del JSON conserva los argumentos de instrumentación en `condition`, estados térmicos disponibles antes y después, prefijo SHA-256, muestras por turno y resultado JUnit. El APK experimental de la app tiene SHA-256 `f845addda56736d5df45e2099b73bd99f3df5742220fe5933b1b190f7955de57`. El APK de pruebas tiene SHA-256 `757d4ca7ec546bdfa4631d4cf01ada1a573cdd2a30f35e11af1a36e52ba1c38b`. En esta máquina están disponibles los arneses y recibos crudos bajo `E:\\worktrees\\minicpm-func001-validation\\phase2-canonical`.

En el Huawei conectado por USB y con los dos APK verificados, repetir una celda de ejemplo del contraste combinado. Dejar enfriar con el teléfono despierto hasta estado térmico ≤ 1 y comprobar que las temperaturas iniciales quedan en el mismo intervalo que el bloque de comparación.

```powershell
$adb = 'E:\AndroidToolchain\sdk\platform-tools\adb.exe'
$test = 'com.example.minicpm_v_demo.LabPerfAbTest#runPerfCondition'
& $adb -d shell am instrument -w -r -e class $test -e cond COMBO-replica `
  -e model_source private -e n_ctx 2048 -e n_threads 3 -e n_threads_batch 3 `
  -e affinity big_prime -e n_ubatch 256 -e blocktime_ms 0 -e kv_flash_profile 1 `
  -e no_extra_bufts true -e max_tokens 32 -e run_q1 false -e runs 3 `
  -e moe_slot_bank 256 -e moe_predictor true -e prefetch_depth 2 -e io_threads 4 `
  -e les_counters true 'com.tianchi.minicpmv.lab.test/androidx.test.runner.AndroidJUnitRunner'
```

El arnés de host realiza el primer plano al recibir `[LOADED]`, captura `adb logcat` de los tags del motor para las celdas LES y lee el recibo de `cache/lab_perf_bench.log` con `run-as com.tianchi.minicpmv.lab`. Reinicia el proceso de laboratorio entre celdas para separar variables de entorno y excluye el calentamiento de las medianas. El diseño original ordena las 200 combinaciones con semilla 58. El barrido físico se acota a G001–G100, registra un recibo por celda y conserva las paradas como intentos independientes. [Prueba instrumentada](../../MiniCPM-V-demo-Android/app/src/androidTest/java/com/example/minicpm_v_demo/LabPerfAbTest.kt).

## Validaciones de host y APK

`:app:testDebugUnitTest` pasó 40/40, el arnés WSL ASan/UBSan pasó y JNI ARM64 enlazó en versión de laboratorio y estándar con `LAB_SYMBOL_LEAKS=0`. El nuevo APK `4eaf7b4b…` mide **41 820 102 bytes**. Regenerar la salida de empaquetado eliminó los **16 575 071 bytes de huecos entre entradas** del APK anterior, que medía 58 389 935 bytes. Pasaron `apksigner verify` y la validación de 16 KiB del ZIP y sus 19 ELF. Este build físico incluye v82; v86 se excluyó de esta compilación dirigida al Snapdragon 888. La verificación SSOT, enlaces y validación integral dio salida 0.

Estado provisional. El brazo combinado cuenta con dos corridas completas y requiere repetición. La matriz de microbatch y OpenMP tiene doce celdas registradas. El barrido LES tiene 200 condiciones programadas. La conexión USB volvió después de 48 celdas y el proceso retomó el punto G049 con dos controles FASTEST para rangos térmicos distintos. Al corte de 66 celdas, 39 completaron sus tres corridas y dos cumplieron además igualdad de prefijo, inicio térmico emparejado y cierre inferior a 3. Para después del barrido quedan programadas las repeticiones emparejadas de E/S y KV, el contraste combinado SAF/LES y cuatro bloques de afinidad de diez turnos con ocho tokens de salida por turno. Estos últimos miden una carga más corta y conservan los intentos previos de 32 tokens. El plan posterior incluye cuatro controles de calidad emparejados F16 y Q8_0 y la última lectura SHA-256 del APK oficial. Las optimizaciones exploradas conservan carácter experimental.

El proceso anterior dejó G083 como último recibo a las 10:05 del 5 de diciembre. Se verificaron los 83 registros y los APK instalados al recuperar el seguimiento. G084 se inició a las 12:00 en estado térmico 0 con la referencia fría FASTEST-R2. La causa de la salida anterior quedó sin determinar. [Sesión y pruebas encadenadas](../../coordination/HANDOFF.md).

El 5 de diciembre el usuario limitó el barrido físico a las primeras 100 condiciones del orden prerregistrado. Las condiciones G101–G200 quedan fuera del corte. Esto permite comparar combinaciones dentro de la muestra y deja sin medir parte de las interacciones de la matriz factorial. La última condición autorizada es G100, con banco 256, predictor apagado, lookahead 2 y ocho hilos de E/S.

El corte cerró a las 14:13 con 100 recibos verificados, 64 celdas de tres turnos y seis que satisficieron además los filtros de prefijo e intervalo térmico. Los finalistas fijados para la repetición independiente son G091, mejor decode relativo frente a su control, y G084, menor pico RSS relativo. Ambos tuvieron menor decode que sus respectivos FASTEST. G091 dio 3,524 tok/s y 1 260 276 KiB de pico RSS. G084 dio 3,408 tok/s y 1 269 644 KiB. Son observaciones de ráfaga en cohortes térmicas distintas. La promoción requiere la comparación sostenida emparejada.

En el corte de 90 condiciones se observaron dos grupos de prefijos. Las 34 celdas de 64 o 128 slots cambiaron el prefijo frente a su control y usaron microbatch efectivo 4 u 8. Las 56 de 256, 384 o 512 slots conservaron el prefijo y usaron microbatch efectivo 256. La diferencia de microbatch coincide con la de tamaño de banco. Atribuir el cambio de salida requiere fijar el microbatch efectivo y comparar los IDs de tokens o los logits. En el grupo con la referencia principal, 85 de 89 celdas cerraron con estado térmico 3. En el grupo frío se había medido una celda. Estos tamaños de muestra limitan las comparaciones entre rangos térmicos.

## Repetición de E/S en orden inverso

El par `mmap → O_DIRECT` usó el modelo privado y LES con banco 256, predictor apagado, cuatro hilos de E/S, contexto 2048 y microbatch efectivo 256. Partió en estado térmico 1, con 40,4 y 43,8 °C en el mayor sensor de CPU y 35,3 y 36,0 °C en batería. Cada brazo generó tres respuestas medidas de 32 tokens con los mismos hashes de texto. Ambos cerraron en estado térmico 3.

| Cargador residente | Carga (ms) | Prefill mediano (tok/s) | TTFT mediano (ms) | Decode mediano (tok/s) | Pico RSS (KiB) | RSS anónimo mediano de turnos (KiB) |
| :--- | ---: | ---: | ---: | ---: | ---: | ---: |
| mmap | 250,4 | 10,966 | 11 025 | 3,368 | 1 255 212 | 311 260 |
| O_DIRECT | 1 268,3 | 11,086 | 10 892 | 3,352 | 1 581 984 | 1 120 408 |

La ganancia de prefill del par fue del 1,1 %. La diferencia de decode fue del −0,5 %. El pico RSS subió un 26,0 % y el RSS anónimo mediano se multiplicó por 3,6. Los recibos nativos confirman el cambio en el cargador residente. La lectura de slots LES siguió bufferizada. Estos resultados respaldan conservar mmap como valor inicial. El par mide rendimiento y memoria de la aplicación en esa ventana. El consumo energético y el comportamiento sostenido quedan sin estimar. [Recibos IOREV](20261204_58a413a_p50_q3gud_lco_extreme_ab.json).

## Cierre de las repeticiones adicionales

El usuario redujo el plan de 34 condiciones adicionales a cinco. Al recibir el cambio, siete ya tenían recibo completo. Se canceló la octava, `KVREP-4096-2-F16`, y se conservó su registro de interrupción. Las otras 26 condiciones quedaron sin iniciar. Esta decisión no altera el corte del barrido LES G001–G100. El SHA-256 final del APK oficial coincidió con el inicial, `7a3ff4cf67dd1030d6d4305d6dea2e00828e08d829de662e5a4a221f28393ad8`.

El contraste de caché a contexto 2048 completó F16 → Q8_0 → Q8_0 → F16 con tres turnos medidos por lanzamiento, afinidad DEFAULT y flash attention activada en ambos brazos. Las medianas se calculan sobre los seis turnos de cada formato, excluido el calentamiento. Los cuatro lanzamientos empezaron en estado térmico 1. Tres cerraron en estado 3 y uno en estado 2.

| Caché KV a contexto 2048 | KV asignada (MiB) | Prefill mediano (tok/s) | TTFT mediano (ms) | Decode mediano (tok/s) | SHA-256 del prefijo P1 |
| :--- | ---: | ---: | ---: | ---: | :--- |
| F16 | 56,00 | 10,022 | 12 241,5 | 4,971 | `bba7a0dd…` |
| Q8_0 | 29,75 | 9,949 | 12 637,0 | 4,766 | `e2bcca16…` |

Q8_0 redujo un 46,9 % la asignación de KV. El RSS anónimo muestreado por turno presenta valores solapados entre brazos. Q8_0 dio un 4,1 % menos de decode y cambió el prefijo P1 de forma reproducible. El cambio de texto por sí solo no determina la calidad semántica. A contexto 4096 se completó el primer Q8_0, con 59,50 MiB de KV y 4,615 tok/s de decode en tres turnos. La cancelación dejó incompleto el contraste emparejado de ese contexto.

Quedaron sin ejecutar en este corte los controles emparejados Q1, la repetición combinada SAF/LES, la afinidad de diez turnos cortos, las repeticiones independientes de G091 y G084 y la sonda OpenMP del Huawei. Los resultados respaldan conservar F16 y mmap como valores iniciales. El selector de perfiles sigue implementado en laboratorio con ajustes editables. La aceptación visual y la selección de valores recomendados quedan pendientes. Se conservó la copia privada autorizada del GGUF para el siguiente recorrido de aceptación.
