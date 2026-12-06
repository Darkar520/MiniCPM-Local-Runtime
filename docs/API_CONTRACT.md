# Contrato API local v0

> **Estado**: propuesta de `PLAN-002` (GLM/ZCode, 2026-12-04). **No existe todavía un servidor que la implemente.** Desarrolla la [ADR-008](DECISIONS.md) para cuatro endpoints y exige revisión cruzada de Codex antes de `FUNC-003`. Modo LAN, endpoints avanzados y semántica de herramientas quedan fuera, sujetos a las puertas del [plan](ROADMAP.md).
>
> **Etiquetas de evidencia** usadas en todo el documento:
> **[host]** ejecutado hoy en el host con vectores y clientes reales contra un doble de prueba · **[medido]** leído en el código del checkout, del pin del motor o en documentación oficial · **[diseño]** regla propuesta que ningún componente cumple todavía.
>
> **Rutas abreviadas**: `LlamaEngine.kt` es `MiniCPM-V-demo-Android/app/src/main/java/com/example/minicpm_v_demo/LlamaEngine.kt`; `llama_jni.cpp` es `MiniCPM-V-demo-Android/app/src/main/cpp/llama_jni.cpp`; los ficheros del motor están bajo el submódulo `llama.cpp-omni/`.

## 1. Principios

1. **Apagado por defecto.** El servidor no escucha hasta que el usuario lo activa de forma explícita (regla 15 de `AGENTS.md`). Tras reiniciar el proceso vuelve a estar apagado.
2. **Solo bucle local.** Escucha en `127.0.0.1`. Nada se expone en la red local sin una decisión separada.
3. **Nada sin efecto.** Un parámetro que el runtime no aplica se rechaza con un error explícito; nunca se acepta y se ignora en silencio (regla 5).
4. **Sin degradación silenciosa.** Un prompt que no cabe devuelve un error; nunca se trunca ni se desplaza el contexto por debajo del cliente (regla 11).
5. **El estado de error viaja.** Toda terminación distinta de un final natural tiene un código estable y un mensaje público sin internos.

## 2. Transporte, bind y autenticación

| Aspecto | Regla | Evidencia |
| :--- | :--- | :--- |
| Protocolo | HTTP/1.1 sobre TCP, sin TLS. Sin HTTP/2 ni `Upgrade`. | [diseño] |
| Bind | `127.0.0.1:<puerto>` (por defecto `8080`). Nunca `0.0.0.0` ni `::`. | [diseño] |
| Acceso desde el PC | `adb forward tcp:<puerto_local> tcp:8080`; el servidor ve la conexión como local. | [diseño] |
| Cabecera `Host` | La autoridad debe ser `127.0.0.1`, `localhost` o `[::1]`, con puerto opcional cualquiera. El resto responde `403 host_not_allowed`. Bloquea el *DNS rebinding* y no depende del puerto de reenvío. | [host] vector `T08-bad-host` |
| CORS | El servidor **no emite nunca** cabeceras `Access-Control-*`. Un navegador no puede leer respuestas de otro origen. El servidor de referencia refleja `Origin` con credenciales (`llama.cpp-omni/tools/server/server.cpp:4586-4592`): antipatrón que no se copia. | [medido] |
| Autenticación | `Authorization: Bearer <token>` en todo excepto `GET /health`. Sin cabecera, esquema distinto o token incorrecto → `401 invalid_api_key` con `WWW-Authenticate: Bearer`. El token nunca va en la URL ni en parámetros. | [host] vectores `T08-*` |
| Token | ≥ 256 bits aleatorios, generado al activar por primera vez, guardado con `AndroidKeystore`, visible y copiable por el usuario, rotable a petición. Comparación en tiempo constante. Rotar invalida el token anterior para peticiones nuevas; las ya aceptadas terminan. | [diseño] |
| Texto plano | La configuración de red de la app gobierna sus **conexiones salientes**, no al servidor que escucha. Hoy permite texto plano de forma global (`MiniCPM-V-demo-Android/app/src/main/res/xml/network_security_config.xml:3`) y debe acotarse a bucle local al activar `FUNC-003`. | [medido] |
| Modo LAN | Fuera de v0. Requiere puerta del plan y ADR propia. Referencia para entonces: desde Android 17, con `targetSdk` 37, aceptar una conexión TCP de la red local exige el permiso *Local Network*; el bucle local no figura en la definición de red local de esa documentación. | [medido] en la documentación oficial; aplicable solo si se sube `targetSdk` |

## 3. Estados

Tres máquinas de estados, con dueño distinto:

| Máquina | Valores | Dueño |
| :--- | :--- | :--- |
| Runtime | `unloaded` · `loading{modelo, progreso}` · `ready{modelo, capacidades}` · `error{código, recuperable}` | Codex |
| Servidor | `off` (por defecto) · `starting` · `on{puerto}` · `stopping` · `error{código}` | GLM (`FUNC-003`) |
| Solicitud | `rejected` (validación, sin efectos) · `accepted → queued → running → completed \| failed \| cancelled` | GLM + Codex |

`GET /ready` es la única vista combinada: servidor activo y runtime `ready` → `200 ready`; runtime `loading` → `503 loading`; runtime `unloaded` o `error` → `503 no_model`. El código interno de un fallo del runtime no viaja por la API; queda para la UI y el registro.

## 4. Endpoints

Solo existen estos cuatro. Cualquier otra ruta responde `404 not_found`; un método incorrecto, `405 method_not_allowed` con cabecera `Allow`.

### 4.1 `GET /health`

- **Autorización**: ninguna. **Estado**: cualquiera, incluso durante una carga o una generación larga; debe responder sin esperar al motor.
- **Respuesta**: `200`, `application/json; charset=utf-8`, cuerpo exactamente `{"status":"ok"}`.
- **Significado**: el proceso vive y el servidor escucha. **No** indica que haya modelo ni que esté listo. No expone versión, cola ni modelo: es la única ruta sin credencial.

### 4.2 `GET /ready`

- **Autorización**: Bearer. **Respuesta `200`** cuando aceptaría una solicitud de chat:

```json
{"status":"ready","api_version":"v0",
 "model":{"id":"minicpm5-15b-a2.5b-q3_gud-lco","loaded":true},
 "queue":{"running":0,"depth":0,"capacity":4}}
```

- **Respuesta `503`** en caso contrario, con `Retry-After: 2`, el mismo documento y un objeto `error` con `code:"not_ready"`; `status` vale `loading` (con `model.loaded:false`) o `no_model` (con `model:null`).
- `queue`: `running` ∈ {0, 1} (una solicitud a la vez), `depth` = solicitudes en cola, `capacity` = máximo de `depth`.

### 4.3 `GET /v1/models`

- **Autorización**: Bearer. **Respuesta**: `200` con la forma de OpenAI (`object`, `data[]`, `id`, `object:"model"`, `created`, `owned_by`) y una extensión `capabilities` por modelo. En v0 hay un motor y un modelo cargado: la lista tiene **0 o 1** elementos y está vacía cuando no hay modelo.
- `capabilities` declara lo que el runtime sirve de verdad, para que un cliente no tenga que adivinarlo por errores:

| Campo | Tipo | Significado |
| :--- | :--- | :--- |
| `chat`, `stream` | bool | `/v1/chat/completions` disponible, con y sin flujo |
| `tools`, `json_schema` | bool | Llamadas a herramientas y salida estructurada. `false` en v0 |
| `vision`, `multimodal` | bool | Entrada con imágenes o audio. `false` en v0 |
| `reasoning` | `"separate" \| "inline" \| "none"` | El razonamiento llega en `reasoning_content`, mezclado en `content`, o no se emite |
| `max_context_tokens`, `max_output_tokens` | int | Límites efectivos del runtime cargado |
| `chat_template` | string | Nombre de la plantilla aplicada |
| `id` | string | Identificador estable del modelo cargado, independiente de la ruta del archivo |

### 4.4 `POST /v1/chat/completions`

- **Autorización**: Bearer. **Cuerpo**: `application/json` (admite el parámetro `charset`; otro tipo de medio responde `415 unsupported_media_type`).
- **Sin flujo** (`stream:false` o ausente): `200` con un objeto `chat.completion` completo.
- **Con flujo** (`stream:true`): `200` con `text/event-stream; charset=utf-8` y `Cache-Control: no-cache`.
- Parámetros: [sección 8](#8-parámetros-aceptados). Errores: [sección 5](#5-errores). Ciclo: [sección 7](#7-ciclo-de-vida-desconexión-y-cancelación).

**Respuesta sin flujo**

```json
{"id":"chatcmpl-…","object":"chat.completion","created":1733333333,"model":"…","system_fingerprint":"omni_eefebf4e399a_arm64",
 "choices":[{"index":0,"logprobs":null,"finish_reason":"stop",
             "message":{"role":"assistant","content":"…","reasoning_content":"… o null","refusal":null}}],
 "usage":{"prompt_tokens":12,"completion_tokens":9,"total_tokens":21,
          "prompt_tokens_details":{"cached_tokens":4},
          "completion_tokens_details":{"reasoning_tokens":2}}}
```

- `finish_reason`: `stop` cuando el modelo emite su token de fin; `length` cuando se alcanza `max_tokens`. No hay otros valores en v0.
- `message.reasoning_content`: texto del razonamiento, o `null` si no hubo. La clave está siempre presente.
- `usage`: los cinco contadores son enteros, `total = prompt + completion`, `cached_tokens ≤ prompt_tokens`, `reasoning_tokens ≤ completion_tokens`.

**Respuesta con flujo** — reglas del cable, todas comprobadas por el validador:

1. La línea de estado y las cabeceras se envían cuando la solicitud **empieza a ejecutarse**. Todo lo que falla antes (validación, cola) tiene todavía un estado HTTP real.
2. Mientras no haya token que enviar (prefill largo) se emite un comentario `: keep-alive` seguido de línea en blanco, como máximo cada `keepalive_ms`. Además de mantener vivos los intermediarios, es el primer momento en que el servidor detecta un cliente desconectado.
3. Solo se emiten comentarios y líneas `data:`. Nunca `event:`, `id:` ni `retry:`.
4. Primer evento: `delta.role = "assistant"` (y `reasoning_content:""` si va a haber razonamiento). Cada siguiente `delta` lleva solo los campos que cambian: `content` o `reasoning_content`.
5. `id`, `created`, `model` y `system_fingerprint` son constantes en todo el flujo.
6. Penúltimo evento de contenido: `delta:{}` con `finish_reason` ∈ {`stop`, `length`}. Después solo puede ir el evento de uso.
7. Evento de uso, solo si se pidió `stream_options.include_usage`: `choices:[]` y el objeto `usage`.
8. Último evento, exactamente una vez: `data: [DONE]` seguido de línea en blanco. Nada después.
9. **Cada evento es UTF-8 completo.** Una pieza de token puede cortar un carácter multibyte: el servidor retiene los bytes incompletos hasta completarlos (mecanismo que ya existe en `generateNextToken`, `llama_jni.cpp:919-947`). Nunca se emite `U+FFFD`.
10. Un fallo **durante** la ejecución llega como evento `data: {"error":{…}}` inmediatamente antes de `[DONE]`, con `code` ∈ {`engine_error`, `model_unloaded`}. Después de enviado el estado `200` ya no hay otro canal.

## 5. Errores

Envolvente única, sin flujo y dentro del flujo:

```json
{"error":{"message":"Textos para el usuario, sin internos.","type":"invalid_request_error","param":"temperature","code":"invalid_value"}}
```

| Código | HTTP | `type` | Cuándo |
| :--- | :--- | :--- | :--- |
| `invalid_api_key` | 401 | `authentication_error` | Credencial ausente, esquema incorrecto o token inválido |
| `host_not_allowed` | 403 | `permission_error` | Cabecera `Host` fuera del bucle local |
| `invalid_json` | 400 | `invalid_request_error` | Cuerpo que no es JSON válido |
| `unknown_parameter` | 400 | `invalid_request_error` | Clave de primer nivel no reconocida |
| `unsupported_parameter` | 400 | `invalid_request_error` | Parámetro conocido que el runtime cargado no aplica |
| `invalid_value` | 400 | `invalid_request_error` | Tipo, rango o rol incorrecto |
| `context_length_exceeded` | 400 | `invalid_request_error` | `prompt_tokens + max_tokens > max_context_tokens` |
| `model_not_found` | 404 | `not_found_error` | `model` distinto del modelo cargado |
| `not_found` | 404 | `not_found_error` | Ruta inexistente |
| `method_not_allowed` | 405 | `invalid_request_error` | Método no soportado en la ruta |
| `unsupported_media_type` | 415 | `invalid_request_error` | `Content-Type` distinto de `application/json` |
| `payload_too_large` | 413 | `invalid_request_error` | Cuerpo por encima de `max_request_bytes` |
| `queue_full` | 429 | `rate_limit_error` | Cola llena al llegar la solicitud; lleva `Retry-After` |
| `queue_timeout` | 503 | `unavailable_error` | Esperó en cola más de `queue_timeout_s` sin empezar; lleva `Retry-After` |
| `not_ready` | 503 | `unavailable_error` | Solo dentro del documento de `/ready` |
| `model_unloaded` | 503 | `unavailable_error` | El usuario descargó o cambió el modelo con la solicitud en vuelo |
| `engine_error` | 500 | `server_error` | Fallo del motor durante la ejecución |

Reglas:

- El par código ↔ HTTP ↔ `type` es fijo: la tabla anterior es la única combinación válida.
- `param` es `null` o la ruta del campo culpable (`temperature`, `messages[2].content`, `messages[].role`).
- `message` es una frase corta destinada al usuario. Nunca contiene nombres de clase, rutas, nombres de archivo, trazas, direcciones IP ni el contenido del prompt. El detalle técnico va al registro interno con el `request_id`.
- Claves de primer nivel permitidas junto a `error`: solo `prompt_tokens`, `max_tokens` y `context_length` (en `context_length_exceeded`, para que el cliente se autocorrija) y `request_id`.
- Un mismo fallo tiene el mismo código con y sin flujo. Lo que cambia es el canal: antes de ejecutar, estado HTTP; durante, evento de error.

## 6. Límites y contrapresión

Valores por defecto; configurables en la UI con efecto real (regla 5).

| Límite | Por defecto | Al superarse |
| :--- | :--- | :--- |
| `max_request_bytes` | 1 MiB | `413`, sin leer en memoria el cuerpo por encima del límite |
| `max_messages` | 256 | `400 invalid_value`, `param:"messages"` |
| `max_output_tokens` | 1024 | `400 invalid_value`, `param:"max_tokens"` |
| `queue_capacity` | 4 en espera, 1 en ejecución | `429 queue_full` con `Retry-After: 1` |
| `queue_timeout_s` | 120 s | `503 queue_timeout` con `Retry-After: 2` |
| `keepalive_ms` | 1000 | — |
| `stream_buffer_bytes` | 256 KiB sin leer por cliente | Se aborta la solicitud y se cierra la conexión |
| `idle_connection_timeout_s` | 30 | Se cierra la conexión ociosa |

## 7. Ciclo de vida, desconexión y cancelación

### 7.1 Admisión (en este orden: lo barato y lo que protege al proceso, primero)

1. `Host` (403) → 2. autenticación (401) → 3. ruta y método (404/405) → 4. lectura del cuerpo con límite (413) → 5. JSON (400) → 6. esquema y parámetros (400) → 7. modelo y capacidades (404/400) → 8. comprobación de contexto con el recuento real de tokens de la plantilla aplicada (400) → 9. cola (429 si está llena) → 10. espera (503 al agotarse el tiempo) → **ejecución**.

Hasta el paso 10 no se ha escrito nada en la conexión y la solicitud no ha tocado el motor. Una solicitud rechazada no deja rastro: ni tokens generados, ni estado en la caché KV, ni entrada de historial.

### 7.2 Cola y ejecución

- Un solo motor y un solo contexto: **una solicitud ejecuta a la vez**. El chat de la UI y los clientes de la API entran en la **misma cola** del dueño del runtime; ninguno interrumpe al otro y la UI ve «ocupado» cuando la cola tiene trabajo.
- En `running` hay dos fases con latencias distintas: *prefill* (proporcional al prompt) y *decodificación* (token a token). Solo en la segunda se emiten trozos de texto.

### 7.3 Quién cancela qué

| Evento | Quién actúa | Qué hace |
| :--- | :--- | :--- |
| El cliente cierra el flujo o la conexión | Capa HTTP | Llama **una sola vez** a `Runtime.cancel(request_id)`. No libera nada del motor por su cuenta. |
| El usuario pulsa cancelar en la UI | Runtime (Codex) | Cancela la solicitud de la UI por la misma vía. No afecta a solicitudes de la API. |
| El usuario descarga o cambia el modelo | Runtime | En cola → `503 model_unloaded`. Ejecutando con flujo → evento `model_unloaded` y `[DONE]`. Ejecutando sin flujo → `503 model_unloaded`. |
| El usuario detiene el servidor | Servidor | Deja de aceptar; las solicitudes en curso terminan o se cancelan con `model_unloaded`. |
| El cliente no lee y llena `stream_buffer_bytes` | Capa HTTP | Cancela la solicitud y cierra. No hay a quién avisar. |

- La cancelación es **cooperativa**. En decodificación se aplica entre token y token. En *prefill* hace falta una señal nativa de aborto (`llama_set_abort_callback`, `llama.cpp-omni/src/llama-context.cpp:3815`), que la CPU comprueba por nodo del grafo (`llama.cpp-omni/ggml/src/ggml-cpu/ggml-cpu.c:3091-3092`). La ruta de ranuras MoE no tiene puntos de aborto [medido], así que la latencia máxima es un nodo completo y debe medirse en dispositivo. Hoy la app no tiene ninguna señal nativa: `nativeCancelGeneration` solo pone un indicador que se mira entre tokens (`llama_jni.cpp:650-657`).
- **Detección de desconexión** [diseño, exige `FUNC-003`]: mientras la solicitud está en cola no se escribe nada, de modo que el cierre del cliente solo se detecta vigilando el fin de archivo del socket. Es un requisito, no un detalle: sin él, una solicitud abandonada en cola llega a ejecutarse y se cancela en el primer escritura fallida, gastando un *prefill* entero.

### 7.4 Garantías antes de iniciar la solicitud siguiente

El dueño del runtime (Codex) no entrega la salida de `cancel()` ni libera el turno hasta cumplir, para la solicitud anterior:

- **G1** Ningún hilo sigue dentro del cómputo nativo.
- **G2** La sesión (caché KV, historial y posición) vuelve al estado previo a la solicitud, salvo que terminara con `stop`, en cuyo caso el intercambio se confirma.
- **G3** La señal de aborto queda restablecida y reutilizable.
- **G4** Se entregó `RequestOutcome{causa, prompt_tokens, completion_tokens, reasoning_tokens, posición_final}`.
- **G5** El motor está en un estado conocido. Si el fallo nativo no es recuperable, pasa a `error`, el modelo se libera y `/ready` responde `503`.

Hoy no se cumple ninguna: un fallo de *prefill* deja el motor en `ProcessingUserPrompt` sin cambiar de estado (`LlamaEngine.kt:1326-1331`), `generateNextToken` devuelve el mismo puntero nulo para fin natural, límite de longitud, cancelación y error de decodificación (`llama_jni.cpp:950-1020`), y el mensaje del asistente solo entra en el historial en el caso de fin natural (`llama_jni.cpp:995`).

### 7.5 Fallos del proceso

Un fallo nativo dentro del puente JNI termina el proceso entero (las entradas de `llama_jni.cpp` no capturan excepciones de C++). Entonces el servidor desaparece con él y, tras reiniciar, está apagado (principio 1). La API no promete supervivencia ante fallos nativos: promete no volver sola.

## 8. Parámetros aceptados

| Parámetro | Reglas |
| :--- | :--- |
| `model` | Obligatorio. Debe ser el `id` del modelo cargado; si no, `404 model_not_found`. |
| `messages` | 1 a `max_messages` objetos `{role, content}` con `content` de tipo string. Roles `system`, `user`, `assistant`. Como máximo un `system`, al principio. La última debe ser `user`. |
| `max_tokens` | Entero ≥ 1 y ≤ `max_output_tokens`. Se admite `max_completion_tokens` como alias; si llegan ambos deben coincidir. Por defecto, `max_output_tokens`. |
| `temperature` | Número en [0, 2]. Por defecto 0,7. `0` equivale a selección greedy. |
| `top_p` | Número en (0, 1]. Por defecto 1,0. |
| `stream` | Booleano, por defecto `false`. |
| `stream_options.include_usage` | Booleano. Solo con `stream:true`. |
| `chat_template_kwargs.enable_thinking` | Booleano. Activa o desactiva el razonamiento de esta solicitud. |
| `user` | Se tolera y **no tiene efecto ni se registra**: es texto libre del cliente. |

- **Rechazados** con `400 unsupported_parameter` hasta que el runtime los implemente de verdad (entonces pasan a la tabla anterior): `tools`, `tool_choice`, `response_format`, `functions`, `function_call`, `logprobs`, `top_logprobs`, `stop`, `seed`, `n` distinto de 1, `presence_penalty`, `frequency_penalty`, `logit_bias`, `audio`, `modalities`, `prediction`, `reasoning_effort`, `parallel_tool_calls`, `service_tier`, `store`, `metadata`.
- `reasoning_content` dentro del historial y `content` en forma de matriz de partes (multimodal): `400 unsupported_parameter`.
- **Contexto**: la plantilla de chat se aplica y se tokeniza con la misma vía que usará el motor; si `prompt_tokens + max_tokens` supera `max_context_tokens` efectivo → `400 context_length_exceeded` con los tres valores. Nada se trunca. La app, en cambio, recorta hoy el prompt por el final sin avisar (`llama_jni.cpp:900-904`).
- **Tokens especiales**: el contenido de los mensajes se tokeniza sin activar tokens especiales, para que un cliente no pueda inyectar `<|im_end|>` o `<think>`. La app lo hace hoy con `parse_special=true` (`llama_jni.cpp:893`).
- **Plantilla**: la del propio modelo (Jinja embebido en el GGUF), aplicada por el motor. El prompt del sistema de la API es el que envíe el cliente; no se hereda el de la UI.
- **Valores efectivos**: `temperature`, `top_p` y `max_tokens` son por solicitud. El resto de la configuración (hilos, contexto, ranuras MoE, predictor, knobs `LLAMA_MOE_*`) es de carga y se resume en `system_fingerprint`. La app fija hoy el muestreo una vez, al cargar (`LlamaEngine.kt:1133`), y aplica además un `min_p` de 0,05 que no declara en su interfaz (valor por defecto de `common_params_sampling`, `llama.cpp-omni/common/common.h:220`).

## 9. Aislamiento entre UI y API

- **Sesiones distintas.** El chat de la UI y la API no comparten historial ni caché KV. Una solicitud de API no altera lo que la UI recuerda, y a la inversa.
- **Sesión de API sin estado** para el cliente: cada solicitud trae su historial completo. El runtime conserva internamente el último intercambio de la API como prefijo reutilizable. Solo se reutiliza cuando la nueva solicitud empieza por **los mismos tokens** que la anterior; por construcción, eso solo ocurre si el cliente ha enviado él mismo ese contenido. No hay fuga entre clientes.
- **Un usuario, un token.** v0 no separa clientes: cualquier poseedor del token comparte la cola y el prefijo. Separar sesiones por cliente exige una decisión de diseño y memoria que queda fuera.

## 10. Registro y métricas

- **Se registra** por solicitud: método, ruta, estado HTTP o código de error, duración, `request_id` aleatorio, profundidad de cola en la admisión y contadores de tokens.
- **Nunca se registra**: texto del prompt o de la respuesta, cabecera `Authorization`, token, valor de `user`, contenido de mensajes de error internos junto a datos del usuario.
- **Visible en la UI** (agregados, sin contenido ni credenciales): solicitudes por resultado, en vuelo, profundidad de cola, tiempo hasta el primer token, tokens/s, cancelaciones por causa y último código de error.
- No hay endpoint de métricas en v0.

## 11. Lo que se comprueba hoy y lo que exige el runtime

| Parte del contrato | Hoy | Necesita |
| :--- | :--- | :--- |
| Formato de errores, estados, `/health`, `/ready`, `/v1/models`, respuestas con y sin flujo | **[host]** 32 vectores aceptados por el validador, `curl`, SDK `openai` y `fetch` de Node | — |
| Violaciones detectadas | **[host]** 21 controles negativos rechazados, cada uno por su motivo | — |
| Códigos de error coherentes y mensajes sin internos | **[host]** con vectores | Device: errores reales del runtime |
| Bind por defecto en bucle local, apagado por defecto | — | Device (`FUNC-003`) |
| *Readiness* observada durante carga, descarga y error | — | Runtime (`FUNC-002`) + device |
| Autenticación con el token real, rotación | **[host]** forma | Keystore + device |
| UTF-8 por evento y finalización de flujo con texto real del modelo | **[host]** forma | Motor real: piezas que cortan caracteres |
| Límites, cola y contrapresión | **[host]** forma | Runtime: cola y `RequestOutcome` |
| Aislamiento UI/API, cancelación en cola y en ejecución, solicitud siguiente | — | Runtime (`FUNC-002`) + device |

La parte **[host]** es circular por construcción respecto a este texto: vectores, doble y validador salen del mismo contrato. Lo que no es circular es el comportamiento de clientes reales de terceros ante ese formato ([sección 15](#15-arneses-vectores-y-comportamiento-observado-en-clientes)).

## 12. Matriz de pruebas

Nivel: **H** verificado hoy en host contra el doble · **D** exige el P50 Pro · **F** exige el runtime de `FUNC-002`/`FUNC-003`.

| ID | Entrada | Condición inicial | Estímulo | Resultado | Código u observación esperada | Nivel |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| T01 | Cliente Python (SDK `openai`), sin flujo | Modelo listo | `chat.completions.create` con `max_tokens` | Objeto con `content`, `reasoning_content`, `usage` completos | `finish_reason` `stop`; `usage` con ambos detalles; `model` igual al pedido | H · F·D con texto real |
| T02 | Cliente Python, con flujo y `include_usage` | Modelo listo | `stream=True` con texto español, CJK y emoji | Trozos incrementales y uso final | Primer texto antes del 80 % de la duración; uso en el último trozo con `choices:[]` | H · F·D |
| T03 | Cliente JS (`fetch` + `TextDecoder`) | Modelo listo | `stream=True` | Trozos con UTF-8 incremental | Texto idéntico al caso sin flujo; `[DONE]` una vez; cola vacía | H · F·D |
| T04 | `curl -N` | Modelo listo | Petición con flujo, captura `-D -o` | Bytes exactos | Valida en modo captura estricto: 13 marcos, `[DONE]` al final | H · F·D |
| T05 | — | Servidor activo | Inspección de sockets desde `adb shell`; conexión desde otro equipo de la LAN | El runtime solo escucha en bucle local | Su socket solo en `127.0.0.1:8080`; conexión LAN al puerto rechazada. Comprobar puerto **y proceso** del runtime: el teléfono ya tiene listeners del sistema en `0.0.0.0:500xx` ajenos a la app | D |
| T06 | — | Instalación limpia, app recién iniciada | `curl` vía `adb forward` a `/health` | Nada escucha | Conexión rechazada; sin notificación de servicio | D |
| T07 | `GET /health`, `GET /ready` | Cargando → listo → descargado | Poll cada 500 ms | `/health` siempre `200`; `/ready` cambia `503 loading` → `200 ready` → `503 no_model` | `Retry-After` en los `503`; la UI muestra la misma secuencia | H · F·D |
| T08 | Sin credencial, token erróneo, esquema `Basic`, `Host` ajeno | Servidor activo | `/ready` y `/v1/chat/completions` | Rechazo uniforme | `401 invalid_api_key` o `403 host_not_allowed`; sin cabeceras CORS | H · D con token real y rotación |
| T09 | Texto con caracteres multibyte | Modelo listo | Generación larga con flujo | Cada evento es UTF-8 completo | Cero `U+FFFD`; un solo trozo de cierre; `[DONE]` al final; los 16 controles `N01–N16` rechazados | H · F·D |
| T10 | Parámetros desconocidos, no soportados, inválidos; ruta, método y tipo de medio incorrectos | Servidor activo | Una petición por caso | Error coherente | Código, HTTP y `type` según la tabla; `param` correcto; mensaje sin internos | H · F |
| T11 | Cuerpo de 1 MiB + 1; 6 clientes simultáneos | Cola de 4 | Enviar de golpe | Límites visibles | `413`; 1 en ejecución, 4 en cola, el sexto `429 queue_full` con `Retry-After: 1` | H · F·D |
| T12 | Conversación A en la UI; solicitud B por API | Modelo listo | B; luego un turno de UI | Sin contaminación cruzada | La respuesta de B no depende de A; el historial de la UI no cambia con B | F·D |
| T13 | 1 solicitud larga en ejecución + 1 en cola | Cola con trabajo | El cliente de la cola cierra antes de empezar | La solicitud nunca se ejecuta | Cero tokens generados; `cancelled_while_queued` +1; conexión cerrada | F·D |
| T14 | Solicitud con flujo, cancelada en cada fase: en cola (detrás de otra en ejecución), en *prefill* (prompt largo) y en decodificación (tras el primer trozo) | Modelo listo; `n ≥ 20` cancelaciones por fase | El cliente cierra y se cronometra hasta `Finished(aborted)` y hasta que la solicitud siguiente puede empezar | Medida de la latencia de cancelación por fase | Mediana, p95 y máximo por fase, y tokens o nodos computados tras cerrar. **Sin límite fijado**: se propone a partir de estas medidas y entra como criterio nuevo. En todas las fases, `cancel()` una sola vez y `RequestOutcome` con causa abortada | F·D |
| T15 | (a) Prompt fijo P, `temperature 0`. (b) Historial H1 con una palabra centinela, historial H2 con otra y una solicitud sin historial | Sesión nueva | (a) Registrar la respuesta A; repetir P y cancelar tras el primer trozo; repetir P. (b) Cancelar una solicitud con H1 y pedir, sin historial, cuál era la palabra; repetir con H2 | (a) Control de regresión determinista. (b) Sin fuga de contexto tras cancelar | (a) La tercera respuesta es idéntica, token a token, a A. (b) El estado de sesión que expone el runtime vuelve a la posición previa, cero en sesión nueva (G2), y la respuesta no contiene ninguna de las dos palabras centinela | F·D |
| T16 | Prompt con texto centinela | Servidor y UI activos | Ejecutar T14; revisar UI y `adb logcat` | Métricas sin contenido | Contadores visibles; cero apariciones del centinela o del token | F·D |
| T17 | Cliente sin flujo que cierra antes de la respuesta | Modelo listo | Cerrar a los 100 ms | Cancelación sin fuga | La solicitud se cancela; la siguiente funciona; `running` vuelve a 0 | F·D |
| T18 | 1 en ejecución + 1 en cola | `queue_timeout_s` reducido | Mantener la primera ocupada más del tiempo de espera | La segunda no arranca | `503 queue_timeout` con `Retry-After: 2`, también con `stream:true` | H · F·D |
| T19 | Prompt real con `prompt_tokens + max_tokens > max_context_tokens` | Modelo listo | Enviar | Rechazo sin invocar el modelo | `400 context_length_exceeded` con los tres valores reales; cero tokens generados | H · F·D |
| T20 | Solicitudes en cola y en ejecución | Modelo cargado | El usuario cambia el modelo | Fallo explícito en cada fase | En cola `503 model_unloaded`; con flujo, evento `model_unloaded` + `[DONE]`; sin flujo, `503` | H · F·D |
| T21 | Servidor activo | — | `am kill` o fallo nativo del motor; reiniciar la app | Sin resurrección | El puerto cierra; tras reiniciar el servidor sigue apagado; la app oficial intacta | D |

## 13. Lo que debe entregar Codex

La capa HTTP no puede implementar el contrato sin esta frontera del dueño del runtime:

1. **Estado observable** del runtime (`unloaded`, `loading`, `ready` con `Capabilities`, `error`) y del control del servidor.
2. **`Capabilities`** por modelo cargado, derivadas de metadatos y configuración real.
3. **`submit(RuntimeRequest)`** con: `id`, lista de mensajes ya validados, muestreo por solicitud, sesión (`ui` o `api`), asa de cancelación y flujo de eventos (`PrefillStarted`, `TokenDelta(texto, canal = contenido | razonamiento)`, `Finished(RequestOutcome)`).
4. **Cola de vuelo único** compartida por UI y API, con capacidad y tiempo de espera.
5. **Cancelación** idempotente y cooperativa, con señal nativa para *prefill* y retroceso de la sesión después.
6. **`RequestOutcome`**: causa (`completed`, `length`, `aborted`, `error` con código), contadores de tokens y posición final.
7. **Recuento de tokens del prompt** por la misma vía que aplicará la plantilla, para la comprobación de contexto.
8. **Muestreo por solicitud** en lugar del perfil fijo de carga.
9. **Códigos de error estructurados** para fallos nativos, en lugar de puntero nulo o excepción.
10. **Informe de configuración efectiva** (contexto, lote, hilos, muestreo completo, ranuras MoE, predictor y valores `LLAMA_MOE_*`) para `system_fingerprint` y la UI.
11. **Política de tokens especiales**: contenido de API tokenizado sin activarlos.
12. **Excepciones capturadas en el puente JNI** y convertidas en códigos.
13. **Retención de bytes UTF-8 incompletos** expuesta en el flujo de eventos.
14. **Separación de los canales de razonamiento y contenido** en los eventos.

## 14. Lo que consume Antigravity

Estados y acciones que la UI puede enlazar a efectos reales:

| Superficie | Estados | Acciones con efecto real |
| :--- | :--- | :--- |
| Servidor | Apagado (por defecto) · Arrancando · Activo (dirección `http://127.0.0.1:<puerto>`) · Error (código) | Activar, desactivar, copiar dirección |
| Credencial | Generada · Mostrada · Rotada | Mostrar, copiar, rotar (con aviso de que invalida la anterior) |
| Modelo (API) | Sin modelo · Cargando (progreso) · Listo · No disponible | Igual que la carga de la UI; es el mismo estado que ve `/ready` |
| Cola | Libre · En ejecución · `n` en espera de `capacity` · Llena | Cancelar una solicitud propia de la UI |
| Solicitud | En cola (posición) · En prefill · Generando · Terminada (`stop`/`length`) · Fallida (código) · Cancelada | Cancelar |
| Métricas | Solicitudes, en vuelo, profundidad, tiempo al primer token, tokens/s, cancelaciones por causa, último código | — |

Cada estado anterior se corresponde uno a uno con un valor del contrato; si un estado no llega del runtime, la UI no debe mostrarlo.

## 15. Arneses, vectores y comportamiento observado en clientes

Archivos y comandos: [`tests/integration/`](../tests/integration/README.md). Vectores: [`tests/fixtures/api_contract_v0.json`](../tests/fixtures/api_contract_v0.json) (53 casos: 32 positivos y 21 controles negativos).

Lo que un cliente real hace cuando el servidor viola el contrato **[host]**, medido hoy contra el doble (SDK `openai` 2.24.0 con `httpx` 0.28.1; `fetch` de Node v24.6.0):

| Violación | SDK `openai` (Python) | `fetch` (Node) |
| :--- | :--- | :--- |
| UTF-8 partido entre eventos (N01) | Lanza `UnicodeDecodeError`, una excepción ajena al SDK | **Silenciosa**: el contenido llega con caracteres de sustitución |
| `[DONE]` ausente o duplicado (N02, N03) | Silenciosa | Solo visible si el consumidor cuenta `[DONE]` |
| Texto después de `[DONE]` (N04) | Silenciosa: el SDK corta en el primer `[DONE]` | Silenciosa: un consumidor que no corta ahí concatena el texto sobrante |
| Trozo de cierre ausente (N05) | `finish_reason` queda `None` | `finish_reason` queda `null` |
| Trozo de cierre con texto (N06) · carácter de sustitución (N10) | Contenido alterado en silencio | Contenido alterado en silencio |
| `finish_reason` inválido (N07) · total de uso inconsistente (N15) | El valor incorrecto llega al consumidor | El valor incorrecto llega al consumidor |
| Rol ausente (N08) · `id` que cambia (N09) · `event:` ajeno (N16) · tipo de medio incorrecto (N14) | Silenciosa | Silenciosa |
| Evento que no es JSON (N11) | Lanza `JSONDecodeError` | Lanza `SyntaxError` |
| Evento de uso con `choices` no vacío (N13) | El uso desaparece en silencio | El uso desaparece en silencio |
| Marco final sin línea en blanco (N12) | Se descarta en silencio | Se descarta en silencio |

Conclusión: el cliente de referencia tolera en silencio la mayoría de las violaciones. Por eso la corrección del servidor no se puede inferir de «funciona con el SDK»: hace falta un validador estricto y controles negativos.

## 16. Motivos de rechazo del validador

El validador (`api_contract_check.py`) falla con uno de estos motivos, en el primer punto que no cumple: `invalid_utf8_in_event`, `replacement_character`, `unterminated_frame`, `event_field_not_message`, `unexpected_sse_field`, `frame_without_data`, `event_not_json`, `missing_done`, `multiple_done`, `data_after_done`, `data_after_error`, `chunk_object_invalid`, `inconsistent_chunk_envelope`, `model_mismatch`, `missing_role_chunk`, `delta_key_unknown`, `usage_chunk_has_choices`, `usage_chunk_without_usage`, `missing_finish_chunk`, `multiple_finish_chunks`, `data_after_finish`, `finish_chunk_has_delta`, `invalid_finish_reason`, `usage_missing`, `usage_not_requested`, `usage_total_mismatch`, `usage_details_missing`, `wrong_content_type`, `wrong_charset`, `error_code_missing`, `error_code_unknown`, `error_code_status_mismatch`, `error_unexpected_keys`, `error_message_leaks_internals`, `ready_state_invalid`, `ready_queue_inconsistent`, `models_body_invalid`, `capabilities_invalid`, `completion_keys_invalid`, `canary_leaked`, `transport_error`.

## 17. Decisiones abiertas

Para Codex y para la revisión de la ADR-008, antes de `FUNC-003`:

1. **Segundo motor en el mismo proceso.** ADR-008 asume una instancia compartida en proceso. El APK actual exporta `libllama.so` con 2 246 símbolos dinámicos [medido]: alojar un segundo motor con su propio `libllama` en el mismo proceso colisiona por nombre de biblioteca y de símbolo. El contrato de este documento vale para un motor; el multimotor exige una decisión de aislamiento (proceso separado o espacios de nombres) antes de `FUNC-004`.
2. **Política de prioridad de la cola** entre UI y API: hoy se propone FIFO compartido.
3. **Versionado**: `/v1` del camino y `api_version:"v0"` en `/ready`. Un cambio incompatible abre `/v2`; no hay negociación.
4. **`/v1/models`** lista solo el modelo cargado. Listar los instalados exige un contrato de gestión de modelos que no existe.
5. **Ajuste de ADR-008**: nombra `common_grammar` como pieza a reutilizar y ese símbolo no existe en el pin (exporta `json_schema_to_grammar`, `common_chat_parse` y `common_chat_templates_*`). Conviene corregirlo cuando se diseñe el soporte de herramientas.
