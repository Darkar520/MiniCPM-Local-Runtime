# Revisión independiente PLAN-002 — GLM / ZCode

> **Corte histórico.** El orden y las propuestas de modelos de este informe se interpretan según su fecha. La [ADR-012](DECISIONS.md#adr-012-secuencia-minicpm5--qwen4-y-especulación-por-evidencia) y el [roadmap vigente](ROADMAP.md) rigen el alcance actual.

- **Fecha y plataforma**: 2026-12-04, ZCode `4.0.0.10870`. Modelo según el entorno: `GLM-5.4` (etiqueta `account:zai-individual-coding-plan/GLM-5.4`); es la identidad que declara el harness y no se puede verificar por fuera.
- **Base**: `dev/minicpm-local-runtime@58a413ae813157f02449ffc50e54deaf37d1b062`, baseline de host `95d8ca8`, upstream `a7e37b7f4d0e`, pin Omni `eefebf4e399a3cc99119cb097d6f4c9e8f329365`. Al iniciar había 16 archivos modificados y 4 nuevos sin commit, todos documentales y de Codex (`PLAN-001`, `COORD-001`); el diff de código Android, motor, scripts y adaptadores contra `HEAD` y contra el upstream estaba vacío.
- **Alcance**: lectura, verificaciones locales de bajo coste y diseño de pruebas. Sin ediciones de producto, sin cambios de pines, sin pesos, sin instalaciones en el teléfono, sin push. Encargo: [prompt de auditoría](../coordination/GLM_AUDIT_PROMPT.md).
- **Rutas abreviadas**: `LlamaEngine.kt` = `MiniCPM-V-demo-Android/app/src/main/java/com/example/minicpm_v_demo/LlamaEngine.kt`; `llama_jni.cpp` = `MiniCPM-V-demo-Android/app/src/main/cpp/llama_jni.cpp`; los ficheros del motor están bajo `llama.cpp-omni/`.
- **Etiquetas**: **[medido]** ejecutado o leído hoy · **[ajeno]** medido por un tercero con registro verificado · **[derivado]** aritmética sobre valores medidos · **[estimado]** supuesto explícito · **[indeterminado]**.

## 1. Veredicto de preparación

| Frente | Desbloqueado hoy | Condiciones de aceptación física | Lo que lo bloquea |
| :--- | :--- | :--- | :--- |
| Primera tarea de producto (`FUNC-001`: JNI seguro, configuración efectiva, LES y build Windows) | **Sí, en el host.** Ownership de punteros (sección 2, GLM-02), causa de terminación (GLM-03), contexto sin truncado silencioso (GLM-05), política de tokens especiales (GLM-16), informe de configuración efectiva (GLM-06), pruebas JVM con un motor falso y fixtures de integridad (GLM-07). | En el P50 Pro: cinco ciclos de carga, cambio y descarga sin fallo nativo; un fallo de prefill deja un estado recuperable; una cancelación durante el prefill retorna en el margen que mida Codex; un prompt mayor que el contexto da error explícito. Requiere `BASE-001` como referencia de no regresión. | La variante de laboratorio con otro ID de aplicación, por la diferencia de firmas. |
| Qwen4 (`QWEN-001`) | **Solo como tarea de host.** Artefactos con hash, inventario por cabecera, dependencias del preset externo y diseño de prueba: [contraste](QWEN4_UPDATE_CONTRAST.md). | En el P50 Pro: almacenamiento libre suficiente (ningún candidato de 21–24 GB cabe hoy junto con una copia del modelo de referencia), presupuesto efectivo de memoria medido, ancho de banda de lectura medido (`LAB-001`) y prueba mínima de precarga ejecutada. | Motor: el pin Omni no tiene `qwen4exp`, `Q2_0` ni `--load-mode`/`--lazy-mode`. Hace falta `ggml-org/llama.cpp` como motor separado y una decisión de aislamiento de ABI. |
| Bonsai (`BONSAI-001`) | **Sí, como evaluación de host con un artefacto pequeño (2B o 4B).** | En el P50 Pro: build ARM64 del fork de Prism, correctitud por formato y medición de bytes y `tok/s`. El 27B queda como exploración de límite: **[derivado]** con cero residencia relee 5,32 GB por token. | Los tipos `PQ2_0` (142) y `PTQ1_0` (143) no existen en el pin Omni (`GGML_TYPE_COUNT = 42`). |

**Criterio de salida de `PLAN-002`** («Informe propio, contraste A01–A12 y contrato/pruebas según el prompt GLM»): **satisfecho** con este informe (secciones 2, 3 y 7), el [contrato API](API_CONTRACT.md) con sus [vectores](../tests/fixtures/api_contract_v0.json) y [arneses](../tests/integration/README.md), y el contraste de la actualización Qwen4 como insumo añadido. Queda fuera lo que exige dispositivo o runtime y está marcado como tal.

## 2. Hallazgos independientes

Ordenados por impacto. «Prueba de aceptación» es lo mínimo que demuestra la corrección.

**GLM-01 · Crítico · Un fallo de prefill deja el motor sin estado útil y la recuperación cierra la app.** *Contradice la idea de que el ciclo de vida actual sirve de base.*
- **Evidencia [medido]**: si `processUserPrompt` falla, el flujo sale con `return@flow` sin cambiar el estado (`LlamaEngine.kt:1326-1331`), que queda en `ProcessingUserPrompt`. La siguiente petición tropieza con `check(_state.value is LlamaState.ModelReady)` dentro del `flow` (`:1316-1318`). Esa excepción sale de la corrutina de `lifecycleScope.launch(Dispatchers.Default)` (`MainActivity.kt:663`) y el módulo no usa `CoroutineExceptionHandler`.
- **Reproducción defensiva**: lectura del código; en dispositivo, una conversación larga hasta que `llama_decode` no encuentre hueco en la caché KV.
- **Impacto**: el usuario se queda con un motor muerto hasta destruir la actividad; un reintento cierra la app. La API no puede construirse encima.
- **Mejora mínima**: pasar a `LlamaState.Error` con un código, emitir el fallo tipado y capturar en la corrutina.
- **Prueba de aceptación**: con un fallo de prefill inyectado, el estado pasa a error, la siguiente petición devuelve un error tipado y no hay excepción no capturada.

**GLM-02 · Crítico · Punteros colgantes y doble liberación en recargas y cierres.**
- **Evidencia [medido]**: `unload()` libera muestreador, lote, contexto y modelo sin anularlos (`llama_jni.cpp:1024-1038`); `load()` sobrescribe `g_model` sin liberar el anterior (`:181`); `loadMmproj` hace lo mismo con `g_ctx_vision` (`:216`); `cleanUp()` no tiene llamadores (`LlamaEngine.kt:1383-1404`); `resetToInitialized()` (`:1376-1381`) y las rutas de error no liberan nada. `unloadModel()` solo actúa si el estado es `ModelReady` (`:1364-1374`) y el fallo de carga en `OcrActivity.ensureModel` (`:208-222`) no restablece el estado.
- **Secuencia**: modelo listo → `unloadModel()` → carga fallida en OCR → `MainActivity.onDestroy` llama a `destroy()` → segundo `unload()` sobre punteros ya liberados.
- **Matiz del pin [medido]**: `llama_free` y `llama_model_free` son un `delete` simple (`src/llama-context.cpp:3756`, `src/llama-model.cpp:2647`); `llama_batch_free` libera sin anular (`src/llama-batch.cpp:907-917`). `llama_memory_clear(nullptr)` y `llama_get_memory(nullptr)` sí toleran nulo (`:4026-4040`). El mecanismo es doble liberación o uso tras liberar, no una desreferencia de nulo.
- **Impacto**: cierre nativo o corrupción de montón al cambiar de modelo; fuga cuando la carga triunfa y `prepare()` falla.
- **Mejora mínima**: anular tras liberar, hacer `unload` idempotente, liberar el modelo anterior en `load()` y descargar en las rutas de error por el despachador único.
- **Prueba de aceptación**: con AddressSanitizer, las secuencias `load, unload, unload` y `load, load, unload` terminan sin informe.

**GLM-03 · Alto · La generación no distingue fin natural, límite, cancelación ni error, y el historial diverge de la caché KV.**
- **Evidencia [medido]**: `generateNextToken` devuelve el mismo puntero nulo para posición de parada (`llama_jni.cpp:960-963`), token de fin (`:979-1003`) y fallo de decodificación (`:972-975`). El turno del asistente entra en el historial solo en el caso de fin natural (`:995`).
- **Impacto**: no hay `finish_reason` ni resultado de solicitud; tras un límite o una cancelación, el historial no contiene lo que la caché KV sí tiene.
- **Mejora mínima**: devolver causa y contadores; añadir el turno en todos los casos; retroceder la caché KV al cancelar.
- **Prueba de aceptación**: T15 del contrato, ajustado en la continuación: la comparación de tokens con `temperature 0` queda como control de regresión, y se añaden la comprobación del estado de sesión y un control con contexto limpio e historiales distinguibles. La igualdad de tokens por sí sola no prueba que la sesión haya vuelto a su estado previo.

**GLM-04 · Alto · Sin señal nativa de aborto; la destrucción puede bloquear el hilo principal.**
- **Evidencia [medido]**: `nativeCancelGeneration` solo pone un indicador que se mira entre tokens (`llama_jni.cpp:650-657`). `destroy()` y `cleanUp()` esperan con `runBlocking(llamaDispatcher)` (`LlamaEngine.kt:1383-1418`) desde `onDestroy`. El pin ofrece `llama_set_abort_callback` (`src/llama-context.cpp:3815`), que la CPU comprueba por nodo del grafo (`ggml/src/ggml-cpu/ggml-cpu.c:3091-3092`); la ruta de ranuras MoE no tiene puntos de aborto.
- **Impacto**: no se puede cancelar un prefill largo; la interfaz se puede congelar al salir.
- **Mejora mínima**: retrollamada de aborto con retroceso de caché; destrucción no bloqueante.
- **Prueba de aceptación**: T14, ajustado en la continuación: medir primero la latencia de cancelación en cola, en *prefill* y en decodificación (`n ≥ 20` por fase) y fijar el límite después; más el cierre de la app durante un prefill de 4 096 tokens sin «la aplicación no responde».

**GLM-05 · Alto · Contexto truncado en silencio y posición desincronizada.** *Contradice la regla 11.*
- **Evidencia [medido]**: un prompt largo se recorta por el final sin más aviso que un registro (`llama_jni.cpp:900-904`) y `current_position` avanza con el tamaño anterior al recorte (`:911`). En `decode_tokens_in_batches` el desplazamiento ocurre en `:450-453` y las posiciones salen de un `start_pos` viejo (`:457`).
- **Mejora mínima**: error tipado al superar el contexto; recalcular la posición.
- **Prueba de aceptación**: prueba unitaria de la aritmética de posiciones con un decodificador falso; en dispositivo, un prompt de `n_ctx + 100` tokens da error y no genera.

**GLM-06 · Alto · Parámetros con efecto distinto del declarado.**
- **Evidencia [medido]**: el comentario de `new_sampler` dice «temp 0.7, top_k disabled, top_p disabled» (`llama_jni.cpp:312-321`), pero el muestreador aplica además `min_p = 0.05` del valor por defecto (`common/common.h:220`). `init_context` registra «Enforcing» sin aplicar nada (`:286-310`). El perfil se fija una vez, al cargar (`LlamaEngine.kt:1133`). Hay 20 variables `LLAMA_MOE_*` de proceso en el pin, entre ellas conmutadores de experimento (`SKIP_READ`, `DUMMY_READ`, `READ_DELAY_US`, `F_NOCACHE`); el plan solo nombra `DECODE_WINDOW`.
- **Impacto**: la interfaz no puede mostrar la configuración efectiva y dos corridas no son comparables sin registrar el entorno.
- **Mejora mínima**: objeto de configuración efectiva devuelto por el nativo; bloque de entorno obligatorio en cada resultado de benchmark.
- **Prueba de aceptación**: la configuración efectiva coincide con lo que usa el muestreador; el JSON de resultado incluye el entorno.

**GLM-07 · Alto · El modelo de referencia se descarga sin verificación de integridad.**
- **Evidencia [medido]**: la entrada de MiniCPM5-15B LCO no tiene MD5 (`ModelInfo.kt:193-202`) y las ramas están sin fijar. El reanudado usa `Range` sin `If-Range`, no valida el inicio de `Content-Range`, no comprueba tamaño y promueve el archivo temporal antes de comprobar el hash (`LlamaEngine.kt:412-957`). El Hub sí publica `sha256=eaf2ebe86871055a18785b2dc2ab57879db6da36bf6d01bf0a5742aef5870e17` para el archivo de 6 819 610 624 B, y la app no lo usa.
- **Impacto**: `BASE-001` y el `id` del modelo de la API no son reproducibles si el archivo cambia o llega corrupto.
- **Mejora mínima**: revisión y SHA-256 fijados por modelo; tamaño antes del hash; archivo temporal único por espejo.
- **Prueba de aceptación**: con un descargador falso, un archivo con tamaño o hash erróneo se rechaza y se conserva el parcial anterior.

**GLM-08 · Alto · Controles de transporte que no deben heredarse.**
- **Evidencia [medido]**: la app permite texto plano de forma global (`res/xml/network_security_config.xml:3`). El servidor de referencia refleja `Origin` con credenciales (`tools/server/server.cpp:4586-4592`), no valida `Host` y no tiene `/ready`.
- **Mejora mínima**: las reglas del [contrato](API_CONTRACT.md#2-transporte-bind-y-autenticación): sin CORS, `Host` de bucle local, texto plano solo en bucle local.
- **Prueba de aceptación**: T05 y T08.

**GLM-09 · Alto · Qwen4 exige un motor distinto del pin Omni, y toda la evidencia externa es x86 y Linux.**
- **Evidencia [medido]**: el pin Omni no tiene `qwen4exp`, el tipo `Q2_0` ni `--load-mode`/`--lazy-mode`. El preset de AtomicChat se compila solo bajo `__gnu_linux__`, que Bionic no define. Sus corridas son de una VM x86_64 con 8 GB o más.
- **Impacto**: `QWEN-002` depende de una decisión de aislamiento de ABI que hoy no existe.
- **Mejora mínima**: pinear `ggml-org/llama.cpp@72a780e6…` como motor separado y decidir proceso o aislamiento antes de `QWEN-002`.
- **Prueba de aceptación**: la prueba mínima de la [sección 8 del contraste](QWEN4_UPDATE_CONTRAST.md#8-propuesta-de-prueba-mínima-para-codex) ejecutada en el P50 Pro.

| ID · Severidad | Hallazgo y evidencia [medido] | Mejora mínima | Prueba de aceptación |
| :--- | :--- | :--- | :--- |
| GLM-10 · Medio | La ADR-008 nombra `common_grammar`, que no existe en el pin: exporta `json_schema_to_grammar`, `common_chat_parse` y `common_chat_templates_*`. Un segundo motor en el mismo proceso colisiona por nombre de biblioteca (`libllama.so` exporta 2 246 símbolos). | Enmendar la ADR. | Revisión cruzada de la ADR. |
| GLM-11 · Medio | La plantilla del modelo de referencia soporta herramientas con sintaxis propia (`<function name=…><param name=…>`), razonamiento y `enable_thinking`. Que el analizador del pin la interprete es **[indeterminado]**. | Mantener `tools:false` hasta probarlo. | Arnés nativo en host con diez llamadas sintéticas y diez textos sin llamadas. |
| GLM-12 · Medio | El APK incluye binarios de herramientas (18 `.so` en total) y comentarios con cifras de memoria no medidas («~880 MiB», «~150MB/s», «265 ms»). | Excluirlos del producto; rotular o quitar las cifras. | Listado del APK de producto; búsqueda de cifras sin fuente. |
| GLM-13 · Medio | `validate_all.py` en verde certifica documentos, no el estado del dispositivo ni del motor; los 25 tests JVM cubren solo OCR, visión y un ejemplo. | Tests de ciclo de vida con motor falso. | Un test falla ante la secuencia de GLM-01. |
| GLM-14 · Medio | El espacio libre en `C:` bajó de 6,02 a 5,38 y luego a unos 4,0 GB durante la sesión (R-01). | Temporales y cachés en `E:`. | `check_env.py --json` por encima del umbral. |
| GLM-15 · Bajo | Ir de chat a TTS y volver destruye el motor singleton sin restablecer su estado (`MainActivity.kt:727-731`, `LlamaEngine.kt:1406-1418`); se recupera por casualidad con `resetToInitialized()`. | Dueño del runtime fuera de la actividad. | Recorrido chat → TTS → chat en dispositivo. |
| GLM-16 · Bajo | El contenido del usuario se tokeniza con `parse_special=true` (`llama_jni.cpp:893`): puede inyectar `<|im_end|>` o `<think>`. | Desactivarlo para contenido de usuario. | Un mensaje con esos tokens se tokeniza como texto plano. |

## 3. Contraste de A01–A12

| ID | Estado | Evidencia propia | Corrección documental concreta |
| :--- | :--- | :--- | :--- |
| A01 | **Confirmado** | Al iniciar, plan, estado y tablero ya están reconciliados por `PLAN-001`. Queda un resto: `DEVELOPMENT_STATE.md` dice `AGENTS.md (11,903 bytes)` y el árbol tiene 12 018. | Actualizar la cifra al consolidar. |
| A02 | **Matizado** | La causa no está demostrada. **[medido]** en `E:/worktrees/minicpm-baseline-build`: la tarea `v86` no llegó a generar `CMakeCache.txt`; `CMakeConfigureLog.yaml` (4 599 líneas, última escritura 03:50:38) termina en la identificación del enlazador de C, y no existe el binario de ABI de C++. El atasco fue en la configuración de CMake, unos 26 minutos. `inheritIO()` no crea tuberías hacia la JVM, así que la explicación del búfer de tubería no se sostiene. `runCmd` está en `build.gradle.kts:143-147` y la tarea en `:154-194`. | `coordination/history/20261204_FUNC-000_phase0_baseline_antigravity.md:8` afirma «sufre deadlock por `ProcessBuilder.inheritIO()`» y cita la línea 150. `docs/REFERENCES.md:11` lo repite como hecho. Redactar como causa sin confirmar. |
| A03 | **Confirmado y ampliado** | GLM-02: punteros colgantes, rutas sin liberación, y el mecanismo exacto según el pin. | «Deja handles reutilizables» pasa a «deja punteros colgantes». |
| A04 | **Confirmado** | GLM-04. **[medido]** en la documentación oficial: desde Android 14 el servicio en primer plano declara tipo y permiso; con `targetSdk` 36 el tipo `dataSync` tiene un presupuesto de 6 h por 24 h y no puede arrancar en el arranque del sistema; las restricciones de arranque en segundo plano aplican desde Android 12, y el teléfono es API 31. | Añadir a A04 la decisión de tipo de servicio para inferencia. |
| A05 | **Matizado** | GLM-06. Rango admisible de `moe_slot_bank` para el modelo de referencia: 16 a 864 (256 suponen 346 MB; 864, 1,17 GB). | Ampliar el inventario de parámetros; la referencia del desplazamiento es `:408-415`. |
| A06 | **Confirmado y ampliado** | GLM-08 y GLM-11. El permiso de red local de Android 17 solo aplica con `targetSdk` 37. | Añadir reglas de `Host` y CORS. |
| A07 | **Matizado** | GLM-07. La reutilización por SAF o descriptor no está implementada. | Nombrar la falta de integridad del modelo de referencia. |
| A08 | **Confirmado y cuantificado** | Sección 6 y [contraste](QWEN4_UPDATE_CONTRAST.md). | Añadir el reparto por categorías: la etiqueta IQ1 no implica menos bytes de expertos. |
| A09 | **Confirmado y cuantificado** | Sección 6. | Conciliar unidades: el archivo es 5 993 834 848 B, es decir 5,99 GB o 5,58 GiB. |
| A10 | **Confirmado** | GLM-13. | — |
| A11 | **Confirmado con matiz** | El oráculo uniforme es exacto cuando todos los expertos pesan igual (MiniCPM5: 27 × 216 268 800 B) e inexacto con tipos mezclados (Qwen4 IQ1-Quality: 0,84–1,56 MB por experto). | Especificar un oráculo con tamaños variables por capa. |
| A12 | **Confirmado con huecos** | Las puertas A y B solo aparecen en el criterio de `FUNC-007`; `QWEN-001` lista `LAB-001` como dependencia aunque su parte de host no la necesita; la correspondencia de las líneas A–K no está escrita una a una. | `coordination/TASKS.md`. |

Caso de falsificación y control negativo para A11 **[derivado]**: (a) con una traza sintética que recorre cíclicamente los 256 expertos de cada capa con un presupuesto menor que un ciclo, toda política da acierto nulo; si el simulador predice otro valor, está mal. (b) Con la misma traza barajada al azar, el acierto debe caer al nivel del azar; si no cae, hay fuga de futuro en el simulador.

## 4. Hipótesis rivales

- **H-R1 · El presupuesto de memoria decide más que la técnica de precarga.** A 12 GB, el control sin precarga da 7,9–8,7 tok/s; el preset completo a 8 GB da 8,26. Si en el teléfono el presupuesto efectivo ronda 3 GB, la pregunta útil no es «qué precarga» sino «cuánto cabe». *Se confirma si* la prueba mínima muestra que P0, P1 y P2 convergen al bajar el presupuesto. *Reordenaría* `QWEN-002`: medir presupuesto antes de optimizar prefetch.
- **H-R2 · El cuello de Qwen4 son los bytes de expertos, no la tabla n-grama.** La tabla aporta del orden de 1 KB por token; los expertos, 245–399 MB. *Se confirma si* las trazas de `LAB-002` muestran que la tabla no domina los bytes físicos. *Reordenaría* el laboratorio: trazas de rutas de expertos antes que streaming de filas de la tabla.
- **H-R3 · El almacenamiento acota Qwen4 antes que la RAM.** Ningún candidato cabe con una copia privada del modelo de referencia (28,09 GB frente a 27,33 libres, **[medido]**). *Deja de aplicar si* el usuario libera unos 13–15 GB, cosa que ha dicho que hará.
- **H-R4 · El 2 GB/s supuesto está alto.** Con 0,5 GB/s efectivos para rebanadas de 0,3–1,5 MB, todas las cotas caen a la cuarta parte respecto de 2 GB/s. *Se mide en* `LAB-001`.
- **H-R5 · Bonsai 27B no es objetivo de producto en este teléfono.** Con cero residencia relee 5,32 GB por token: 0,36 tok/s a 2 GB/s. *Se confirma si* `LAB-001` mide menos de 5,3 GB/s sostenidos, que es más de lo que suele dar un teléfono. *Reordenaría* `BONSAI-001` hacia el artefacto pequeño.

## 5. Contrato API y matriz de pruebas

El contrato completo está en [`docs/API_CONTRACT.md`](API_CONTRACT.md); los vectores y arneses en [`tests/`](../tests/integration/README.md).

**Distribución de responsabilidades.** Codex entrega la frontera del runtime (catorce puntos en el [contrato, sección 13](API_CONTRACT.md#13-lo-que-debe-entregar-codex)): estado observable, capacidades, `submit` con eventos, cola de vuelo único, cancelación con señal nativa, `RequestOutcome`, recuento de tokens, muestreo por solicitud, códigos de error, configuración efectiva, tokens especiales, captura en JNI, UTF-8 retenido y separación de canales. Antigravity consume servidor, credencial, modelo, cola, solicitud y métricas ([sección 14](API_CONTRACT.md#14-lo-que-consume-antigravity)). GLM conserva el servidor HTTP, que **sigue dependiendo de `FUNC-002`**.

**Qué está verificado y qué no.**

| Parte | Verificado contra el doble HTTP | Requiere `FUNC-002` / `FUNC-003` |
| :--- | :--- | :--- |
| `/health`, `/ready`, `/v1/models` | Forma, códigos y esquema: 7 vectores | Readiness real durante carga y descarga |
| `/v1/chat/completions` sin flujo | Forma y campos: 2 vectores | Texto real, contadores reales |
| Con flujo | Encuadre, UTF-8 por evento, uso final, `[DONE]`: 2 vectores, más 2 de error dentro del flujo | Piezas de token que cortan caracteres |
| Errores | 16 vectores con código, HTTP, tipo y `param` | Errores reales del runtime |
| Límites y cola | 3 vectores: 413, 429 y 503 con `Retry-After` | Cola real y contrapresión |
| Rechazo de violaciones | 21 controles negativos, cada uno por su motivo | — |
| Clientes reales | `curl` 32/32, SDK `openai` con `httpx` 34/34, `fetch` de Node 9/9 | — |
| Bind, apagado por defecto, autenticación real, aislamiento UI/API, cancelación, solicitud siguiente | — | Dispositivo |

La parte verificada contra el doble es **circular por construcción**: vectores, doble y validador salen del mismo contrato. Lo demuestra que el formato es coherente y que clientes de terceros lo aceptan; no demuestra que exista un servidor. Lo no circular es el comportamiento de los clientes ante cada violación: de 16, seis son del todo invisibles para el SDK y el cliente de JavaScript corrompe UTF-8 partido sin lanzar error.

## 6. Qwen4 y Bonsai como hallazgos de revisión

**Qwen4.** La actualización externa está contrastada en [su propio documento](QWEN4_UPDATE_CONTRAST.md): registro por resultado con artefacto y hash, dependencias, candidatos IQ1, escenarios de 3 a 6 GB y diseño de prueba. En la continuación se contrastó el informe adjunto y se corrigieron el inventario de UD-IQ1_S, la tabla de sensibilidad y lo anotado sobre LiteRT-LM ([sección 10](QWEN4_UPDATE_CONTRAST.md#10-contraste-con-el-informe-adjunto)). Los hallazgos anteriores de esta revisión siguen vigentes:

- `--ple` es un alias de `--shard` (PR #31185, merge `5f490d7b…`): carga una tabla externa completa, no filas bajo demanda.
- PR #33626 (merge `74e7f446…`) carga todos los expertos como tensores 3D; no hay streaming controlado por la aplicación.
- UD-IQ1_S de Unsloth: expertos principales 7,399 GB, más 0,453 GB del bloque MTP; tabla 11,520 GB en IQ4_NL; resto 1,856 GB; demanda fría 231 MB por token. Corregido en la continuación: la primera cifra incluía el bloque MTP.

**Bonsai.** Cabeceras leídas de los tres formatos de Prism (pin `28a7093c…`) **[medido]**:

| Formato | Tensor / `file_type` | Archivo | Carga útil | Bits por peso |
| :--- | :--- | :--- | :--- | :--- |
| PTQ1_0 | 143 / 143 | 5 993 834 848 B | 5,98 GB | 1,75 |
| PQ2_0 | 142 / 141 | 7 253 354 848 B | 7,24 GB | 2,125 |
| Q2_0 | 42 / 41 | 7 673 194 848 B | 7,66 GB | 2,25 |

- Arquitectura `qwen35`, 64 bloques, 48 capas lineales y 16 de atención completa, vocabulario 248 320, transformada de Hadamard declarada en los metadatos.
- `file_type` no coincide con el tipo de tensor en PQ2_0 y Q2_0: sirve como fixture de metadatos incongruentes.
- Con cero residencia relee 5,32 GB por token, más 278 MB de la capa de salida: **[derivado]** 0,36 tok/s a 2 GB/s supuestos.
- El pin Omni no tiene los tipos 42, 142 ni 143. La documentación de Prism recomienda PQ2_0 con MTP en hardware sin CUDA y enumera modelos de 2B, 4B y 9B.
- La referencia de mayor precisión debe ser el checkpoint nativo ternario, no otro GGUF: **[indeterminado]** qué archivo lo sirve.
- Pruebas propuestas: build ARM64 del fork por formato; prueba de correctitud contra el checkpoint nativo; medición de bytes por token con caché fría y caliente.

## 7. Evidencia ejecutada

| Verificación | Resultado |
| :--- | :--- |
| `git rev-parse --show-toplevel`, `git status -sb`, `git log -n 5 --oneline`, `git worktree list --porcelain` | exit 0. Raíz, rama y pin confirmados; dos worktrees (principal y `E:` en `95d8ca8`). |
| `python scripts/sync/sync_agent_infra.py --check` | exit 0 al iniciar (11 skills, 10 roles, 34 derivados). Al cerrar, la primera ejecución dio exit 2 por 12 enlaces del handoff archivado; tras rebasearlos, exit 0. |
| `python scripts/validation/validate_all.py` | exit 0 (7 de 7; los controles negativos devuelven 2). |
| `python scripts/diagnostics/check_git_state.py --json`, `check_env.py --json` | exit 0 (`arm64_native_build_ready=True`). |
| `zipalign -c -P 16 4` sobre el APK de `E:` | exit 0. SHA-256 `858f2087…`; 18 ELF, todos con `PT_LOAD` alineado a 16 KiB (guión propio). |
| `adb devices -l` y consultas de solo lectura con el serial enmascarado | exit 0. API 31, EMUI 14.2.0, `arm64-v8a`, SM8350; `MemAvailable` 3 515 204 KiB; 26 689 672 KiB libres; app oficial 2.6 instalada y sin ejecutarse; listeners del sistema en `0.0.0.0:500xx`. Nada se instaló, lanzó ni modificó. |
| Lecturas de código de app y pin, y de documentación oficial de Android | Hechas. Líneas citadas en la sección 2. |
| API de GitHub e Hugging Face, cabeceras GGUF por rangos | exit 0. PR #33626 y #31185; metadatos de Unsloth y Prism; pin de AtomicChat, Local Fit y LiteRT-LM. |
| Arneses del contrato, repetidos al cerrar | `api_contract_check.py` exit 0 (32 aceptados, 21 rechazados por su motivo); modo `--live` contra el doble exit 0 (32); `api_contract_curl.py` exit 0 (32 de 32) con `curl` 8.15.0 de Git for Windows y con `curl` 8.21.0 de Windows; `api_contract_clients.py` exit 0 (34); `api_contract_client.mjs` exit 0 (9). El generador reproduce el fixture byte a byte (`cmp`, exit 0). |
| Prompt 4.2 de [compatibilidad](PLATFORM_COMPATIBILITY.md) (smoke test de ZCode, salvo `/reload`) | Punto 1, reglas 1, 2, 9 y 10 de `AGENTS.md`: conservar `llama.cpp-omni` con LES, Expert Predictor, MoE dinámico y LCO; no sustituirlo por `ggml-org/llama.cpp` sin paridad verificada y decisión aprobada; una compilación verde no es validación funcional; un emulador no certifica el hardware físico. Punto 2: 11 skills en `.zcode/skills/`, idénticas a `.agents/skills/`; 10 subagentes en `.zcode/agents/`, que son los 10 roles. Punto 3: documentos leídos, incluidas ADR-001 y ADR-003. Punto 4: `sync_agent_infra.py --check` exit 0, `check_env.py --json` exit 0 y `check_git_state.py --json` exit 0. Punto 5: `missing_native_dependencies: []`. |
| Bloque 2 | API del Hub y de GitHub exit 0; descargas de archivos pequeños exit 0; parche aplicado a una copia temporal: exit 0 y hash `1d56fe72…` reproducido; cabeceras de IQ1-Quality, IQ1-Quality-v2 e IQ2_XS leídas; cabeceras del NDK r27 consultadas. |
| Continuación: informe adjunto y correcciones | Adjunto leído (SHA-256 `c49182eb…`). Ocho archivos del pin vueltos a bajar con hash idéntico y ocho registros más con hash nuevo. Lector de cabeceras validado contra los bytes del publicador; seis cabeceras leídas (UD-IQ1_S, UD-IQ1_M y UD-IQ2_XXS de Unsloth, IQ1_M de Bartowski, AD-IQ2_XS y AD-IQ1-Quality). API de Unsloth, Bartowski, ggml-org y litert-community: HTTP 200. Validaciones de cierre repetidas en el [handoff](../coordination/history/20261204_PLAN-002_glm.md#validaciones-ejecutadas). |

Las validaciones de cierre están en [el handoff histórico de GLM](../coordination/history/20261204_PLAN-002_glm.md#validaciones-ejecutadas).

## 8. Dudas y referencias con estado

| Tema | Estado |
| :--- | :--- |
| Adjuntos `pasted-text-1/2/3.txt` | No encontrados: no se pudieron comparar sus hashes con los de la auditoría. |
| Informe adjunto de la actualización Qwen4 | Recibido y revisado el 2026-12-04 (SHA-256 `c49182eb…`); sus 34 puntos contrastados en [QWEN4_UPDATE_CONTRAST.md, sección 10](QWEN4_UPDATE_CONTRAST.md#10-contraste-con-el-informe-adjunto). Todas sus cifras coinciden con los artefactos primarios. Dos afirmaciones no las sostienen: la «presión recurrente» del 2,88 y los cinco documentos canónicos, que no existen en este repositorio. |
| El 2,88 tok/s y el hash `8e02e13b…` del parche | Sin registro por corrida ni archivo en el pin. El informe adjunto añade «presión recurrente de memoria», condición que el publicador no documenta. |
| Identidad de tensores entre la tabla IQ4_NL externa y el shard empaquetado de Unsloth | Indeterminado. |
| Analizador del pin ante la sintaxis de herramientas de MiniCPM5 | Indeterminado; prueba de host propuesta. |
| Rutas ARM de los kernels de Prism | Según su documentación; no leídas en código. |
| Ancho de banda de lectura y presupuesto de memoria del teléfono | Sin medir (`LAB-001`). |
| `/reload` del smoke test `PREP-003` | No lo ejecuté; el resto del prompt 4.2 está demostrado. |

## 9. Cambios de plan propuestos

1. `QWEN-001`: separar la dependencia de `LAB-001`; la parte de host no la necesita.
2. `TASKS.md`: nombrar la puerta A en `FUNC-001` y la B en `FUNC-004`.
3. `QWEN-002`: sustituir la ablación 2×2 por la prueba mínima de precarga y una curva de presupuesto de caché; empezar por AD-IQ2_XS y repetir con UD-IQ1_S o con el IQ1_M de Bartowski cuando el índice admita IQ1_S e IQ1_M.
4. `QWEN-001`/`QWEN-002`: pinear `ggml-org/llama.cpp@72a780e6…` como motor separado y decidir el aislamiento de ABI antes de la puerta C. No sustituye al pin Omni para MiniCPM, y ADR-003 lo fija como motor obligatorio: hace falta una ADR nueva (regla 19).
5. `BONSAI-001`: primer artefacto de 2B o 4B; el 27B, como exploración de límite.
6. `FUNC-001`: añadir «estado recuperable tras fallo de prefill», la secuencia con AddressSanitizer y el SHA-256 fijado por modelo.
7. `FUNC-002`: añadir a su criterio el contrato de dueño de runtime (garantías G1–G5 y `RequestOutcome`), porque `FUNC-003` depende de él.
8. ADR-008: corregir `common_grammar` y añadir las reglas de `Host`, CORS y texto plano.
9. Protocolo de benchmark: bloque de entorno `LLAMA_MOE_*` y configuración efectiva en cada resultado.
10. `BASE-001`: anotar el SHA-256 del modelo como identidad de la línea base.
11. `LAB-002`: contrastar con trazas de expertos la hipótesis de que la tasa de acierto supera a la fracción residente (sección 5 del contraste).
12. Decisión del usuario sobre los cinco documentos canónicos que nombra el informe adjunto: no existen en este repositorio, y crearlos duplicaría el contraste, la línea base y la auditoría.
