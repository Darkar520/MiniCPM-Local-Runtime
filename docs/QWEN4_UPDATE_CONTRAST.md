# Actualización Qwen4: contraste de fuentes y diseño experimental

> **Estado**: insumo de `QWEN-001` elaborado en `PLAN-002` (GLM/ZCode, 2026-12-04). Verifica fuentes y entrega un diseño de prueba; no cambia pines, no descarga modelos completos (solo prefijos de cabecera de 16 MiB) y no toca el teléfono. Codex conserva el motor, LES, la adaptación ARM64 y la validación física.
>
> **Punto de partida**: pin de Hugging Face `AtomicChat/Qwen4-35B-A3B-GGUF@10a32931bc6fe77cd89b8f1bb2cb930dc9c1dd23` y commit `ggml-org/llama.cpp@72a780e6a6b5e64aee96379f67765760003d7948`. Todo sale de los artefactos primarios.
>
> **Informe adjunto, revisado el 2026-12-04 en la continuación de `PLAN-002`**: «UNIVERSAL EDGE AI RUNTIME — ACTUALIZACIÓN TÉCNICA PRIORITARIA», fechado el 4 de diciembre de 2026. Archivo leído: `%USERPROFILE%\.codex\attachments\10f5f1d2-cdab-4879-a94d-6dba5dfb50bc\Texto pegado.txt`; 181 líneas, 7 126 bytes, UTF-8 con finales de línea CRLF; SHA-256 `c49182eb68c3e60a191361a13a599ab5b6c781b864746a61f3ddcc06e04fe9dc`. En la primera pasada no estaba disponible y este documento se escribió solo con artefactos primarios. El [contraste con el informe](#10-contraste-con-el-informe-adjunto) está en la sección 10; sus correcciones (inventario de UD-IQ1_S, tabla de sensibilidad, LiteRT-LM) ya están aplicadas en el resto de secciones.
>
> **Etiquetas**: **[medido]** leído hoy de un artefacto primario o ejecutado en el host · **[ajeno]** medido por el publicador en su equipo, con su registro por corrida verificado · **[derivado]** aritmética sobre valores medidos · **[estimado]** supuesto explícito sin medir · **[indeterminado]**.

## 1. Fuentes primarias y su verificación

| Fuente | Revisión | Verificación de hoy |
| :--- | :--- | :--- |
| `AtomicChat/Qwen4-35B-A3B-GGUF` (Hugging Face) | `10a32931bc6fe77cd89b8f1bb2cb930dc9c1dd23`, `lastModified` 2026-12-04T17:16:17Z, 88 archivos, 875,43 GB en total, licencia Apache-2.0 | **[medido]** `GET /api/models/{repo}/revision/{sha}?blobs=true` |
| `ggml-org/llama.cpp` | `72a780e6a6b5e64aee96379f67765760003d7948`, «hexagon: CONV_2D/3D Cin chunking and cost-based tile solver (#32989)», 2026-12-04T05:54:31Z, padre `59b716523f1ba7…` | **[medido]** API de commits |
| `OdeenChang/qwen4-local-fit` («Local Fit») | `8d8cae35f67bef2e82404004b5596ae954e8f525`, creado 2026-12-04T05:08:09Z, Apache-2.0 según su README (la API no detecta licencia); simulador en `https://odeenchang.github.io/qwen4-local-fit/` | **[medido]** API, árbol de 19 archivos y README; la página del simulador responde 200 |
| `google-ai-edge/LiteRT-LM` | `main`, último commit `f58beace2845a64861965ea9013883062da46204` (2026-12-04T17:57:47Z), Apache-2.0, blob del README `c40a6214cc37e7b4…` | **[medido]** API y README |
| `litert-community/Qwen4-35B-A3B` (Hugging Face) | `600114805236be1480cfbf34706fd14d8bc2294f`, `lastModified` 2026-12-04T03:07:58Z, 4 archivos, 29,40 GB, Apache-2.0, etiqueta `qwen4_moe` | **[medido]** API y tarjeta del modelo; la entrada de blog citada por el informe se leyó como resumen (el Markdown sin procesar devuelve 401) |
| `unsloth/Qwen4-35B-A3B-GGUF` | `85a51187d937d87d799be9a10fa30732ee31432c`, `lastModified` 2026-12-04T05:25:36Z, 61 archivos | **[medido]** en la primera parte de `PLAN-002`; misma revisión que cita el registro de calidad del pin; reconfirmada |
| `bartowski/Qwen4-35B-A3B-GGUF` | `beca70cfdea28322e3ed11e224848936fb0ccfc6`, `lastModified` 2026-12-04T16:32:28Z, 78 archivos, Apache-2.0 | **[medido]** API y cabecera de `Qwen4-35B-A3B-IQ1_M.gguf` |
| `ggml-org/Qwen4-35B-A3B-GGUF` | `06c1bf24df22f0045948928730f4ac8169a81f30`, `lastModified` 2026-12-04T13:45:47Z, 20 archivos, Apache-2.0 | **[medido]** API |

Archivos del preset descargados del pin (solo lectura) y su SHA-256 **[medido]**:

| Archivo | SHA-256 | Coincide con lo declarado |
| :--- | :--- | :--- |
| `presets/linux-8gb/expert-read-ahead.patch` | `988066aeae2abd3a658281327ab00c84299e53fd03d42c6f99105102431c5810` | Sí: `patch_sha256` de `results.json` |
| `presets/linux-8gb/cross-prefetch/aq-cross.h` | `ecc0e30bdc309a8e3cef510541a8ee23186008a512fee90d75b9debb52314148` | Sí: `cross_header_sha256` de `results-12gb.json` y de `build.sh` |
| `presets/linux-8gb/cross-prefetch/cross.patch` | `bd01daeb6b5d516e6d6638b13fff22bd932d2ca49e3e677d6e19218e697dc2c7` | Aplicado sobre `ggml/src/ggml-cpu/ggml-cpu.c` de `72a780e6` reproduce `1d56fe72785755880ad68b1e5ec356a289e8bf939589f432bf13c238b9c4be22`, el hash que exige `build.sh` |
| `presets/linux-8gb/results.json` | `ec803ccd63e94a0c47d82fc3f5d110e8958e16f177fa68868539aa24da6abdde` | — |
| `presets/linux-8gb/cross-prefetch/results.json` | `c62d928683f74eb4dcf1eaa42c3f1c5c5443b6cffdddaa69c1c9e07c34bef2d9` | — |
| `presets/linux-8gb/cross-prefetch/results-12gb.json` | `60555567d4fbf977902a3068a82bccfbeca7456b5300d0233c4f4c523f0f5248` | — |
| `docs/low-memory.md` | `ba3e03bfb104c6945fb3da0d15f3dffe827438962e4130661c0a5f016a95ff6a` | — |
| `README.md` | `f49d8d6e87f681ee8e9d1eec2c888f616184d6a6d886e515e858b99f4e52087b` | — |

Registros y procedimientos leídos en la continuación, con su SHA-256 **[medido]**. Los ocho archivos de arriba se volvieron a bajar y siguieron idénticos:

| Archivo | SHA-256 |
| :--- | :--- |
| `presets/linux-8gb/results-expert-residency-12gb.json` | `e93656fc6ee3bd40e03a462677c5927d7a86b226470d777547ba2c5906e66f43` |
| `presets/linux-8gb/results-expert-residency-16gb.json` | `ea9f5adf01554f96b0448445accd9e9d4d63fb19a45972448ed0453b96f43ca2` |
| `presets/linux-8gb/results-full-nonple-16gb.json` | `518677c871c2bf283390a9a303b514909f15c0d76b63b99935a342fc4dc90afb` |
| `presets/linux-8gb/results-quiet-unpinned-vs-nonple-16gb.json` | `88086b5f293907598e65b9b0b16f81b1b866a37d13d634a0e3f74a578e36bfbc` |
| `presets/linux-8gb/results-full-expert-pin-12gb.json` | `cd0386927216c9c2eab6e3cd7cafd404972fd299d9ae9eb4373aa787d70314e6` |
| `presets/linux-8gb/results-iq2-xxs-text.json` | `a537bf5e538d7e63acd28bf8a21bd11914042014c7601b07f5dc8af74a2244c1` |
| `presets/linux-8gb/README.md` | `6974d9b1a21b50bd5277030a55726aa035a3274141672294c8f8742b861f34e2` |
| `presets/linux-8gb/cross-prefetch/README.md` | `353fd6bd4289c5b26592ad8781a16ba0baf707c09a11219ac39d3eeacc332a05` |

**Hueco de trazabilidad.** Los registros de 12 GB declaran `patch_sha256` y `cross_patch_sha256` = `8e02e13b6f229157376d43adc91ec42359f1064e624bc44bf3f9392486ee9317`. Ningún archivo del pin tiene ese hash. El binario del servidor (`04c67139…`) y `libggml-cpu.so` (`8bcb0073…`) tampoco están publicados. Las corridas de 12 GB no se pueden ligar a un archivo del pin por ese campo.

## 2. Registro por resultado

### 2.1 Identidad y condiciones

| ID | Registro | Artefacto (SHA-256) | Equipo y almacenamiento | Límite de memoria y unidad | Configuración | Orden | Alcance |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| Q0 | `docs/low-memory.md:107`, en prosa | Modelo no indicado en esa frase; la página trata AD-IQ2_XS | No indicado | 8, 12 y 16 GB; unidad no indicada | Contexto de 1 024 tokens | No indicado | **[indeterminado]**: sin registro por corrida en el pin |
| Q1, Q2 | `presets/linux-8gb/results.json` | `Qwen4-35B-A3B-AD-IQ2_XS.gguf`, 24 229 947 680 B, `25aeccd8ed49780348d9f926efc6c87090d09f29e73f61d256cbf6a2be580f52` | VM Linux x86_64, AMD EPYC 7J13, 16 hilos, solo CPU; «local SSD» según `docs/low-memory.md` y «virtualized Linux block device» según el README del preset | cgroup v2 `MemoryMax=8000000000`, `MemorySwapMax=0`; GB decimales | llama.cpp `72a780e6` + parche por operación; `--load-mode mmap --lazy-mode on --no-warmup --jinja -t 16 -tb 16 -b 32 -ub 32 -c 2048 -np 1`; `temperature` sin declarar, tokens idénticos entre modos | control, precarga, precarga, control, control, precarga | **[ajeno]** 3 lanzamientos por modo, archivo frío en cada uno |
| Q3, Q4 | `cross-prefetch/results.json` | El mismo archivo y hash | El mismo equipo; «virtualized Linux block device» solo se dice del conjunto de 8 GB | `8000000000` B, swap 0 | El mismo binario en ambos modos; `temperature 0`; protocolo: 520 tokens de entrada y 10 de salida, luego 44 de entrada y 48 de salida; caché del modelo fría en cada lanzamiento | A, B, B, A | **[ajeno]** 2 lanzamientos por modo |
| Q5, Q6 | `cross-prefetch/results-12gb.json` | El mismo archivo y hash | El mismo equipo | solicitado 12 000 000 000 B, aplicado 11 999 997 952 B, swap 0 | El mismo binario; en el control las dos precargas están apagadas | control, agrupada, agrupada, control | **[ajeno]** 2 lanzamientos por modo |
| Q7 | `results-quiet-unpinned-vs-nonple-16gb.json` y `results-full-nonple-16gb.json` | El mismo archivo y hash | Lambda Cloud Linux x86_64, 16 hilos, solo CPU | 16 000 000 000 B, swap 0 | Precarga agrupada activa en las dos modalidades: paginación normal (2 corridas, tras terminar una evaluación GPU concurrente) y bloqueo con `mlock` de los 12,71 GB fuera de la tabla (1 corrida) | bloqueada, libre, libre | **[ajeno]** |
| Q8 | `results-full-expert-pin-12gb.json` | AD-IQ2_XS y `AD-IQ2_XXS.gguf`, `1c444512a11dd82bcc5d1f896b2c6a3ca1dce2eba80c7c3b4f4cb35dedc68c2a` | Lambda Cloud, Linux x86_64, 16 hilos | 11 999 997 952 B, swap 0 | Las dos precargas activas; el bloqueo usa `mmap` más `mlock` sobre los 10 240 expertos principales | una corrida fría por brazo | **[ajeno]** |
| Q9 | `results-iq2-xxs-text.json` | `AD-IQ2_XXS-Text.gguf`, `3bd30f96fe8485933eea7cab84501e148f6e7e982d062a3358c716c309d52480` | El mismo equipo | 11 999 997 952 B | Contexto 1 024; PLE diferida; una corrida | — | **[ajeno]** |
| Q10 | `qwen4-local-fit/bench/results/rtx5060_qwen4_bench.json` | Unsloth UD-IQ2_XXS con tabla IQ4_NL | Portátil: RTX 5060 de 8 GB, i7-14650HX, 14 GiB de RAM, NVMe Samsung PM9C1a | Sin límite; RAM usada 11,5–12,3 GB | llama.cpp `b12973`, CUDA 12.8, `-ngl 99 -ot exps=CPU`; contexto 32 K | — | **[ajeno]** escritorio con GPU; no es streaming desde disco |

### 2.2 Resultados

Decode de la respuesta de 44 tokens de entrada y 48 de salida, en `tok/s`, sobre la misma carga. Entre paréntesis, los lanzamientos.

| ID | Modo | Decode | TTFT y duración de esa respuesta | Búsqueda de 520 tokens | Bytes físicos | Pico de memoria |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| Q0 | Sin precarga, contexto 1 024 | 2,88 a 8 GB; 6,02 a 12 GB; 6,13 a 16 GB | No registrado | No registrado | No registrado | No registrado |
| Q1 | Precarga apagada, 8 GB | **2,83** (2,77; 2,92; 2,83) | TTFT 9,54 s; 26,49 s | 51,02 s; decode 2,03 | No registrado | 8 000 000 000 B en cinco; 8 000 000 4096 B en uno; 0 OOM |
| Q2 | Por operación, 8 GB | 5,60 (4,49; 5,60; 5,73) | TTFT 10,10 s; 19,37 s | 44,36 s | No registrado | 8 000 000 000 B; 0 OOM |
| Q3 | Por operación, 8 GB | **5,61** (5,78; 5,43) | TTFT 9,76 s; duración no registrada | TTFT 44,48 s; prefill 11,72 | 3,27 GB por la respuesta; 12,55 GB por la búsqueda | 8 000 000 000 B; 0 OOM |
| Q4 | Agrupada por capa, 8 GB | **8,26** (8,26; 8,25) | TTFT 9,10 s; duración no registrada | TTFT 43,07 s; prefill 12,08 | 3,29 GB; 12,25 GB | 8 000 000 000 B; 0 OOM |
| Q5 | Precarga apagada, 12 GB | 8,33 (7,92; 8,73) | TTFT 2,92 y 2,10 s; 8,85 y 7,49 s | 28,00 y 26,65 s | 0,43 GB; 7,78 y 7,79 GB | 12,00 GB; 4 eventos de máximo en una corrida; 0 OOM |
| Q6 | Agrupada, 12 GB | 10,89 (11,08; 10,71) | TTFT 3,55 y 2,23 s; 7,79 y 6,62 s | 26,88 y 27,37 s | 0,38 GB; 7,75 y 7,74 GB | 11,90 y 11,92 GB; 0 OOM |
| Q7 | Paginación, 16 GB | 12,01 (12,66; 11,37) | TTFT 3,055 s; 6,979 s | 28,18 s | No registrado por petición | 11,92 GB |
| Q7 | Todo bloqueado, 16 GB | 9,19 (una corrida) | TTFT 1,927 s; 7,044 s | 13,205 s | No registrado | 13,51 GB |
| Q8 | IQ2_XS libre, 12 GB | 11,13 (una) | TTFT 2,086 s; 6,312 s | 27,11 s | No registrado | 11,94 GB |
| Q8 | IQ2_XXS libre, 12 GB | 12,13 (una) | TTFT 2,782 s; 6,658 s | 27,96 s | No registrado | 11,04 GB |
| Q8 | IQ2_XXS con 8,89 GB de expertos bloqueados | 8,45 (una) | TTFT 1,306 s; 6,868 s | 12,99 s; prefill 42,7 | No registrado | 11,65 GB |
| Q8 | IQ2_XS con 9,98 GB de expertos bloqueados | 0,267 (una) | TTFT 19,18 s; 195,27 s | 58,63 s | No registrado | 12,00 GB: toca el techo |
| Q9 | IQ2_XXS-Text, 12 GB, contexto 1 024 | 11,43 (una) | No registrado | No registrado | No registrado | 10,64 GB |
| Q10 | UD-IQ2_XXS, RTX 5060 | 37,23; 43,84; 36,02 con GPU | — | — | 11 a 492 MB por corrida | RSS 11,5–12,3 GB |
| Q10 | División ingenua `-ngl 10` | 13,01 | — | — | 333 MB | RSS 12,28 GB |

En Q3 y Q4 los identificadores de tokens y las respuestas coinciden en los cuatro lanzamientos. La precarga agrupada emitió 2 243 avisos y 52 128 rangos (17,50 GB aconsejados) por lanzamiento, sin errores.

### 2.3 Lo que la comparación 5,61 → 8,26 dice y lo que no

- **Es real y está bien acotada** **[ajeno]**: mismo binario, mismos pesos con hash verificado, `temperature 0`, tokens idénticos, orden A-B-B-A, 1,47× de mejora con dos lanzamientos por modo (5,78 y 5,43 frente a 8,26 y 8,25).
- **No reduce bytes**: los dos modos leen del disco 3,27 y 3,29 GB para la misma respuesta. La mejora viene de pedir antes las tres matrices de cada experto, no de leer menos.
- **Es un techo de memoria, no un teléfono**: VM x86_64, 16 hilos, disco virtualizado, solo CPU, sobre AD-IQ2_XS. Ninguna corrida del pin usa ARM, Android ni un archivo IQ1.
- **El publicador lo dice por escrito** **[medido]**: «Physical Android and Apple Silicon devices have separate memory systems and have not been tested with this patch» (`presets/linux-8gb/README.md`) y «Speed on a physical 8 or 12 GB laptop or phone remains unmeasured» (`docs/low-memory.md`).
- **Más de 12 GB no cambia el conjunto de trabajo** **[ajeno]**: con un techo de 16 GB el proceso solo llegó a 11,90 GB y mantuvo 9,17 GB de expertos residentes (91,9 %), casi igual que a 12 GB. El 8 % restante no se toca en esta carga.
- **El presupuesto pesa tanto como la precarga**: a 12 GB, el control sin precarga ya da 7,9–8,7 tok/s, por encima de los 8,26 del preset a 8 GB.
- **Fijar expertos no es gratis** **[ajeno]**: bloquear los 8,89 GB de IQ2_XXS dentro de 12 GB mejora la búsqueda (12,99 s frente a 27,96 s) y empeora el decode (8,45 frente a 12,13 tok/s). Bloquear los 9,98 GB de IQ2_XS en el mismo límite hunde el decode a 0,267 tok/s.
- **El almacenamiento del publicador es lento** **[derivado]**: durante la búsqueda de 520 tokens lee 12,55 GB en 44,5 s a 8 GB y 7,78 GB en 26,7 s a 12 GB, es decir 0,28 y 0,29 GB/s efectivos. A 8 GB el mismo trabajo cuesta un 61 % más de lecturas físicas porque las páginas se expulsan y se releen.
- **Acierto por bytes implícito** **[derivado]**: la demanda fría es 312 MB por token (8 expertos de 256 en 40 capas, 0,975 MB por experto). Con 68 MB leídos por token a 8 GB el acierto es de al menos 78 %; con 8–9 MB a 12 GB, de al menos 97 %.

### 2.4 Los antecedentes 2,83 y 2,88

- **2,83 tok/s** **[ajeno, registro verificado]**: mediana de tres lanzamientos (2,77; 2,92; 2,83) con la precarga apagada en el mismo binario, AD-IQ2_XS, 8 GB de cgroup sin swap, contexto 2048, EPYC 7J13 con 16 hilos, respuesta de 48 tokens después de una búsqueda de 520, archivo frío en cada lanzamiento.
- **2,88 tok/s** **[indeterminado]**: aparece solo en una frase de `docs/low-memory.md:107` («corrida original de factibilidad, contexto de 1 024 tokens: 2,88, 6,02 y 6,13 tok/s en los tres límites»). El enlace de esa frase lleva a `results.json`, que en el pin ya contiene otra cosa. Se conserva como antecedente documentado, sin condiciones completas. El informe adjunto lo describe como «otra prueba de 8 GB con 2,88 tokens/s y presión recurrente de memoria»: esa condición no aparece en el texto del publicador.

## 3. Auditoría de dependencias

| Dependencia | Dónde está | Situación en Android |
| :--- | :--- | :--- |
| Guardia `#if defined(__gnu_linux__)` | Los dos parches; el pin Omni usa la misma guardia en `ggml-cpu.c:37,549,612` | **[medido]** Bionic no define `__gnu_linux__` (cabeceras del NDK r27 instalado). Hoy el código se compila fuera en Android. |
| `madvise(…, MADV_WILLNEED)` sobre los pesos | Parche por operación, en `ggml_compute_forward_mul_mat_id` | **[medido]** Bionic declara `madvise`. Exige pesos mapeados desde archivo (`--load-mode mmap`): un descriptor SAF debe ser seekable y estar respaldado por un archivo real. |
| `posix_fadvise(…, POSIX_FADV_WILLNEED)` | `aq-cross.h`, sobre un descriptor abierto por ruta | **[medido]** Bionic declara `posix_fadvise` y `posix_fadvise64` (`fcntl.h:199-201`). |
| `/proc/self/maps` con inodo y desplazamiento | `aqx_mapped()` verifica que el tensor sea un mapeo del archivo registrado | **[indeterminado]** legible para el proceso propio en Linux; no comprobado en el teléfono. Alternativa: registrar desplazamiento e inodo al cargar, sin leer `maps`. |
| Identidad por `st_dev`, `st_ino`, tamaño y `st_mtime_ns` | Encabezado `AQX1` del índice y `prepare.py --check` | **[medido]** los campos existen en Bionic. Un contenido SAF puede no ofrecer inodo ni hora estables: hace falta una política de invalidación. |
| `systemd-run --user --scope -p MemoryMax=… -p MemorySwapMax=0` | Solo en la documentación, para acotar la memoria del ensayo | No existe en Android. El presupuesto lo impone el sistema (`lmkd`, `ActivityManager`). Un ensayo en teléfono no puede fijar 3, 4, 5 o 6 GB desde la app. |
| `mincore` para comprobar caché fría | Arnés del publicador | Declarado en Bionic; **[indeterminado]** en el teléfono sin root para vaciar la caché. |
| `uname -s == Linux`, Bash, `sha256sum`, `git archive` | `build.sh` y `run.sh` | El build de Android debe usar el NDK y CMake del proyecto. |
| ISA del build | `-DGGML_NATIVE=ON` sobre un EPYC 7J13 (Zen 3) | **[medido]** el parche no depende de la ISA: avisa antes de computar. En `72a780e6`, `arch/arm/quants.c` define los productos escalares de IQ2_XXS, IQ2_XS, IQ2_S, IQ3_XXS, IQ3_S, IQ1_S, IQ1_M, IQ4_XS, TQ1_0 y TQ2_0 bajo `__ARM_NEON`, con `vdotq_s32`. La tabla de `mul_mat_id` incluye todos los tipos de expertos. **No falta ninguna operación ARM64 en la ruta de expertos.** El P50 Pro tiene `dotprod` y `fp16`, no `i8mm` ni `bf16`. |
| Tipo `Q2_0` de la tabla n-grama | Solo en los archivos IQ1 de AtomicChat | `dequantize_row_q2_0` existe en `ggml-quants.c`. La ruta de acceso por filas de la tabla en ARM: **[indeterminado]**. |
| Nombre y forma de los tensores de expertos | `blk.<capa>.ffn_{gate,up,down}_exps.weight`, forma `[filas, columnas, 256]`, rebanadas por experto contiguas | Es el diseño de tensor 3D de llama.cpp. **No** es el diseño empaquetado `moe_exps_packed` de MiniCPM5 con `les.moe.layout`. |
| Geometría fija en el código | `AQX_LAYERS 41`, `AQX_PROJECTIONS 3`, `AQX_SELECTED 8`, `n2 == 256` | Vale para Qwen4-35B-A3B y para ningún otro modelo sin cambios. |
| Tipos aceptados por el índice | `BLOCK_BYTES = {Q2_K, Q4_K, IQ2_XXS, IQ2_XS, IQ3_XXS, IQ2_S}` y tres perfiles por tamaño y hash | Los IQ1 usan además IQ1_S, IQ1_M, IQ3_S e IQ4_XS: **el índice del pin no los soporta** **[medido]**. |
| Archivo monolítico con la tabla dentro | El índice se calcula sobre un archivo único | No vale para los shards de Unsloth ni para la variante `split-ple` sin recalcular. |
| Opciones del servidor | `--load-mode mmap`, `--lazy-mode on` | **[medido]** el pin Omni no tiene `--load-mode` ni `--lazy-mode` (sí `--fit`, `common/arg.cpp:2514`), ni la arquitectura `qwen4exp`, ni el tipo `Q2_0` (`GGML_TYPE_COUNT = 42`). |

**Consecuencia**: Qwen4 exige `ggml-org/llama.cpp@72a780e6` como motor separado del pin Omni. No sustituye al pin Omni para MiniCPM: ADR-003 lo sigue fijando como motor obligatorio, así que alojar un segundo motor necesita una ADR nueva (regla 19) y una decisión de aislamiento de ABI ([contrato API, decisión abierta 1](API_CONTRACT.md#17-decisiones-abiertas)).

## 4. Candidatos IQ1 verificados

Metadatos del Hub y cabeceras leídas por rangos HTTP (16 MiB por archivo) **[medido]**. Unidades decimales. «Expertos principales» y «resto» cuentan solo el bloque principal, igual que los registros del publicador; el bloque de predicción multitoken (MTP) va aparte. El tráfico frío por token es **[derivado]**: 8 de 256 expertos en 40 capas.

| Artefacto | Bytes y SHA-256 | Tabla n-grama | Expertos principales | Tráfico frío | Resto del modelo | MTP (enrutados + resto) | Índice del preset | Calidad publicada |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| Unsloth UD-IQ1_S (2 shards, `85a51187…`) | 21 272 334 624; `83f6df72…` y `419b9385…` | 11,520 GB, IQ4_NL | **7,399 GB**; IQ1_S ×48, IQ2_XXS ×48, IQ1_M ×16, IQ2_XS ×8 | 231 MB | 1,856 GB | 0,453 GB (Q4_K) + 0,034 GB | No: faltan IQ1_S e IQ1_M | top-1 76,48 % |
| Bartowski IQ1_M (1 archivo, `beca70cf…`) | 21 796 426 016; `a16b8c95…` | 11,520 GB, Q4_0 | **7,587 GB**; IQ1_M ×102, IQ2_S ×15, IQ3_XXS ×3 | 237 MB | 2,191 GB | 0,453 GB (Q4_0) + 0,034 GB | No: falta IQ1_M | No registrada |
| Unsloth UD-IQ1_M (2 shards) | 22 346 076 448; `0e9808d3…` y `419b9385…` | 11,520 GB, IQ4_NL | **8,472 GB**; IQ2_XXS ×72, IQ2_XS ×24, IQ1_M ×16, IQ2_S ×8 | 265 MB | 1,856 GB | 0,453 GB (Q4_K) + 0,034 GB | No: falta IQ1_M | No registrada |
| Unsloth UD-IQ2_XXS (2 shards) | 23 396 782 368; `514843cf…` y `419b9385…` | 11,520 GB, IQ4_NL | **9,311 GB**; IQ2_XXS ×48, IQ2_XS ×40, IQ2_S ×24, IQ3_XXS ×8 | 291 MB | 2,067 GB | 0,453 GB (Q4_K) + 0,034 GB | Tipos admitidos; archivo partido | No registrada |
| AtomicChat AD-IQ2_XXS | 23 139 428 640; `1c444512…`; cabecera no leída | 11,520 GB | 8,89 GB según el publicador | 278 MB | — | — | Sí, según el publicador | top-1 77,02 % |
| AtomicChat AD-IQ1-Quality | 21 271 187 744; `b4280dd15c96e190e1c18cf1ae44ddb9d8c94c2542f2d603516a4f91b4ec27f4` | **5,760 GB, Q2_0** (36 B por fila) | **12,759 GB**; IQ1_S ×13, IQ2_S ×25, IQ3_S ×49, IQ3_XXS ×11, IQ4_XS ×21, Q4_K ×1 | 399 MB | 2,254 GB | 0,453 GB (Q4_K) + 0,034 GB | No: faltan IQ1_S, IQ3_S, IQ4_XS | top-1 80,04 %; KL 0,3165 |
| AtomicChat AD-IQ1-Quality-v2 | 21 271 187 744; `005b4831f4eb3cfac988137978aaa7ada67124b1e6198cac2036996d8615e076` | 5,760 GB, Q2_0 | 12,759 GB; mezcla distinta (leída en la primera pasada) | 399 MB | 2,254 GB | 0,49 GB | No | top-1 80,49 %; KL 0,3009; panel de respuestas exactas 1/2 frente a 2/2 de la versión anterior |
| AtomicChat AD-IQ2_XS (control) | 24 229 947 680; `25aeccd8ed49780348d9f926efc6c87090d09f29e73f61d256cbf6a2be580f52` | 11,520 GB, Q4_0 | 9,982 GB; IQ2_S ×50, IQ2_XS ×60, IQ3_XXS ×10 | 312 MB | 2,229 GB | 0,453 GB (Q4_K) + 0,034 GB | Sí | top-1 79,83 % |
| ggml-org Q2_K (3 shards, `06c1bf24…`) | 27 864 673 920; cabecera no leída | — | — | — | — | En un archivo aparte | — | Conversión oficial; sin IQ1 ni IQ2 |

Geometría común, leída de los metadatos: `qwen4exp`, 41 bloques (40 y 1 de predicción multitoken), 256 expertos con 8 enrutados, 2 cabezas KV de 256, 11 capas de atención completa y 30 recurrentes, 912 tensores.

- **«IQ1» no significa menos E/S.** AD-IQ1-Quality tiene un **28 % más** de bytes de expertos que AD-IQ2_XS (12,76 frente a 9,98 GB; 0,84–1,56 MB por experto frente a 0,94–1,07). Lo que redujo es la tabla n-grama. Los candidatos con menos tráfico por token son **UD-IQ1_S de Unsloth (231 MB)** y el **IQ1_M de Bartowski (237 MB)**; después vienen UD-IQ1_M (265 MB), AD-IQ2_XXS (278 MB según el publicador), UD-IQ2_XXS (291 MB) y AD-IQ2_XS (312 MB).
- **Convención corregida en la continuación.** En la primera pasada UD-IQ1_S figuraba con 7,852 GB de expertos y 1,89 GB de resto. Esas cifras incluyen el bloque MTP (0,453 GB de expertos y 0,034 GB de resto), que es como los cuenta Local Fit; con MTP apagado no se usan. La tabla cuenta ahora solo el bloque principal en todos los archivos.
- **Lector de cabeceras validado.** Reproduce al byte los recuentos del publicador para AD-IQ2_XS: 9 982 443 520 B de expertos principales, 11 520 258 048 B de tabla y 2 229 447 168 B de resto (`results-expert-residency-12gb.json`). Las dos filas de Local Fit que cita el informe adjunto coinciden con las cabeceras: UD-IQ1_S (9,74 GB sin tabla, 1,89 GB de no expertos, 7,85 GB de expertos) y UD-IQ2_XXS (11,87; 2,10; 9,76).
- **La tabla se comparte entre variantes.** En el repositorio de Unsloth el segundo shard (`419b9385…`, 11 520 258 240 B) es el mismo archivo para quince variantes, de UD-IQ1_S a UD-Q4_K_XL. Cambiar de cuantización solo exige volver a bajar el primer shard (entre 9,75 y 21,76 GB). En el teléfono eso sigue sin caber junto con el modelo de referencia.
- **Qué cálculo de memoria ya no requiere cabeceras**: el reparto por categoría, el tamaño por experto, la mezcla de tipos por capa y la compatibilidad con el índice, para UD-IQ1_S, UD-IQ1_M, UD-IQ2_XXS, el IQ1_M de Bartowski, AD-IQ1-Quality, AD-IQ1-Quality-v2 y AD-IQ2_XS.
- **Qué cálculo todavía requiere leer cabeceras**: AD-IQ2_XXS y AD-IQ2_XXS-Text (el publicador da 8,89 y 9,08 GB de expertos), AD-IQ2-Quality y AD-IQ2-Quality-v2 (el publicador da 17,63 GB fuera de la tabla para la v2) y el Q2_K de ggml-org.
- **Qué no sale de ninguna cabecera**: buffers de cómputo, estado recurrente y caché KV asignados de verdad, estructuras de la tabla n-grama en ejecución, la memoria anónima en ARM (0,64 GB medida en x86) y la popularidad real de los expertos, que decide el acierto. La fidelidad frente a BF16 solo existe como cifra publicada por cada distribuidor, con conjuntos de prueba que no coinciden, así que no es comparable entre repositorios.

## 5. Escenarios de sensibilidad: 3, 4, 5 y 6 GB

Son escenarios, no mediciones. El punto más bajo medido por el publicador es 8 GB, y en otra máquina.

**Modelo** **[derivado]**. Presupuesto `B` para el proceso y su caché de archivo, en GB decimales. Reserva `R` = 0,644 GB de memoria anónima (644 300 800 B en `memory.stat` del cgroup, tras la generación en la corrida de 12 GB) más la **totalidad** de los pesos no expertos del bloque principal. La caché para expertos es `C = B − R`, la fracción residente `f = C / expertos principales` y la cota de decode `tok/s = ancho de banda / ((1 − h) × demanda fría)`. En las tablas `h = f`.

**Por qué se mantiene esa reserva** **[ajeno]**. Es conservadora frente a las dos medidas del publicador sobre AD-IQ2_XS:

- A 12 GB, tras la búsqueda y la generación, el cgroup tenía 0,644 GB anónimos y 0,079 GB de kernel; 1,961 de los 2,229 GB de pesos no expertos estaban residentes, y 9,190 GB de expertos (92,1 %). El modelo deja `C` = 9,126 GB: 64 MB por debajo de lo medido.
- A 8 GB, la búsqueda dejó en memoria 7,29 GB del archivo fuera de la tabla (`docs/low-memory.md`). Descontando el resto residente, la cabecera y el bloque MTP, quedan unos 5,32 GB de expertos (53 %). El modelo deja `C` = 5,126 GB: 197 MB por debajo.
- La primera versión de esta tabla restaba los pesos no expertos y no los 0,644 GB, contra lo que su propia fórmula declaraba. Por eso salía 1,11 GB de caché para UD-IQ1_S a 3 GB en lugar de 0,50 GB.

Ejemplo de cálculo, UD-IQ1_S a 3 GB: `C` = 3 − 0,644 − 1,856 = 0,50 GB, el 7 % de 7,399 GB. Con 1,89 GB de pesos no expertos, que es la cifra de Local Fit e incluye el bloque MTP, serían 0,47 GB.

| Presupuesto | UD-IQ1_S: caché, `f`, cota a 1 GB/s con `h = f` | AD-IQ2_XS: caché, `f`, cota | AD-IQ1-Quality: caché, `f`, cota |
| :--- | :--- | :--- | :--- |
| 3 GB | 0,50 GB, 7 %, 4,6 | 0,13 GB, 1 %, 3,2 | 0,10 GB, 1 %, 2,5 |
| 4 GB | 1,50 GB, 20 %, 5,4 | 1,13 GB, 11 %, 3,6 | 1,10 GB, 9 %, 2,7 |
| 5 GB | 2,50 GB, 34 %, 6,5 | 2,13 GB, 21 %, 4,1 | 2,10 GB, 16 %, 3,0 |
| 6 GB | 3,50 GB, 47 %, 8,2 | 3,13 GB, 31 %, 4,7 | 3,10 GB, 24 %, 3,3 |
| 8 GB | 5,50 GB, 74 %, 16,9 | 5,13 GB, 51 %, 6,6 | 5,10 GB, 40 %, 4,2 |

Los candidatos añadidos en la continuación, con el mismo modelo:

| Presupuesto | UD-IQ1_M: caché, `f`, cota | UD-IQ2_XXS (Unsloth): caché, `f`, cota | IQ1_M de Bartowski: caché, `f`, cota |
| :--- | :--- | :--- | :--- |
| 3 GB | 0,50 GB, 6 %, 4,0 | 0,29 GB, 3 %, 3,5 | 0,16 GB, 2 %, 4,3 |
| 4 GB | 1,50 GB, 18 %, 4,6 | 1,29 GB, 14 %, 4,0 | 1,16 GB, 15 %, 5,0 |
| 5 GB | 2,50 GB, 30 %, 5,4 | 2,29 GB, 25 %, 4,6 | 2,16 GB, 29 %, 5,9 |
| 6 GB | 3,50 GB, 41 %, 6,4 | 3,29 GB, 35 %, 5,3 | 3,16 GB, 42 %, 7,2 |
| 8 GB | 5,50 GB, 65 %, 10,8 | 5,29 GB, 57 %, 8,0 | 5,16 GB, 68 %, 13,2 |

Lectura:

- **Con 3 GB casi no hay reutilización posible**: quedan para expertos entre 0,10 y 0,50 GB de 7,40 a 12,76. Cada token relee casi todo. Con cero acierto a 1 GB/s las cotas son 4,3 (UD-IQ1_S), 4,2 (IQ1_M de Bartowski), 3,2 (AD-IQ2_XS) y 2,5 (AD-IQ1-Quality) tok/s.
- **El presupuesto pesa más que la cuantización**: pasar de 3 a 6 GB multiplica por 1,8 la cota de UD-IQ1_S (de 4,6 a 8,2) y por 1,5 la de AD-IQ2_XS. AD-IQ1-Quality queda por debajo de AD-IQ2_XS en todos los presupuestos.
- **El ancho de banda real del teléfono no está medido** **[indeterminado]**. Con 2 GB/s las cotas se duplican; con 0,5 GB/s se reducen a la mitad. El disco del publicador entregó 0,28–0,29 GB/s durante el prefill.
- **El presupuesto efectivo de Android está por medir** **[indeterminado]**. Hoy, con la app oficial cerrada, el teléfono tiene 3 515 204 KiB de `MemAvailable`. El presupuesto del proceso bajo carga será menor.

**Hipótesis para contrastar con trazas (`LAB-002`).** Las tablas suponen que la tasa de acierto `h` equivale a la fracción residente `f`. Las dos medidas del publicador apuntan a que `h` es mayor:

| Punto | `f` según el modelo | `f` implícito en lo medido | `h` mínimo, por los bytes leídos en la respuesta de 48 tokens |
| :--- | :--- | :--- | :--- |
| 8 GB | 51 % | 53 % | 78 % (3,29 GB leídos de 14,97 GB de demanda) |
| 12 GB | 91 % | 92 % | 97 % (0,43 GB leídos) |

- **H1, sesgo de popularidad**: una fracción `f` de bytes residentes sirve a más de `f` accesos, porque pocos expertos concentran el tráfico. Si se cumple, las cotas de las tablas son pesimistas entre 3 y 6 GB.
- **H2, efecto de la carga (rival)**: el exceso viene de que la respuesta de 44 tokens sigue a una búsqueda de 520 sobre el mismo texto y reutiliza los expertos que la búsqueda acaba de cargar. Con textos no relacionados, `h` tendería a `f`.
- **Prueba**: registrar los expertos enrutados por capa y token en una corrida con el protocolo del publicador y en otra con textos no relacionados; reproducir cada secuencia con una caché LRU de `f × 10 240` expertos, para `f` de 0,05 a 0,90; comparar `h(f)` con los dos puntos de la tabla y con los bytes leídos. H1 queda confirmada si `h(f) − f` supera 0,15 con `f` ≤ 0,6 en las dos cargas; H2, si solo ocurre en la del publicador.

## 6. Local Fit y LiteRT-LM

**Local Fit** (`OdeenChang/qwen4-local-fit@8d8cae35…`, Apache-2.0) **[medido]**: calculadora estática y scripts de benchmark que reparten Qwen4-35B-A3B en tres niveles (VRAM, RAM y tabla n-grama en NVMe) a partir de cabeceras, y generan el mando `-ot` de llama.cpp. Su verificación es un portátil con RTX 5060 de 8 GB y 14 GiB de RAM: 37–44 tok/s con los expertos **dentro de la RAM** y la atención en GPU, leyendo del disco solo 11–492 MB. No menciona Android, ARM ni teléfonos.

- **Como evidencia de distribución**: un tercero publica hoy ajuste por niveles y conteos de bytes para estas mismas distribuciones, con la tabla n-grama tratada como nivel en disco.
- **Como comprobación**: sus desgloses de UD-IQ1_S y de UD-IQ2_XXS coinciden con las cabeceras leídas aquí (sección 4).
- **Lo que no es**: su 43,8 tok/s no es streaming de expertos desde almacenamiento y no se traslada a un teléfono con 3,5 GB disponibles.
- **El principio que resume el informe adjunto**: mantener residentes los componentes de atención, separar expertos compartidos y enrutados, ejecutar los expertos con backends elegidos, mantener la tabla bajo demanda y reducir transferencias y sincronizaciones. Coincide con el mando `-ngl 99 -ot exps=CPU` de su registro, pero no se contrastó punto por punto con su README.
- **Opciones de llama.cpp que ejercita**: `-ngl`, `-ot` y la lectura perezosa de la tabla con `--load-mode mmap`. Las dos últimas no existen en el pin Omni (sección 3).
- **Memoria unificada de Android**: sin evaluar **[indeterminado]**. En el teléfono la GPU usa la memoria del sistema, así que enviar expertos a la GPU no libera memoria; falta medir lo que consumen los búferes de GPU y lo que rinde el Adreno 660 leyendo pesos de 2 bits (`LAB-001`).

**LiteRT-LM** (`google-ai-edge/LiteRT-LM@f58beace…`, Apache-2.0) y su conversión de Qwen4 (`litert-community/Qwen4-35B-A3B@60011480…`) **[medido]**. La conversión existe, como afirma el informe adjunto: un único archivo `qwen4-35b-a3b.litertlm` de 29,40 GB, etiquetado `qwen4_moe`, con contexto de 256K por defecto y un servidor compatible con OpenAI. Su tarjeta fija estos requisitos: Mac con Apple Silicon y 36 GB de memoria, 24 GB de VRAM en Windows o Linux con GPU, y 32 GB de RAM en solo CPU. El motor anuncia Android entre sus plataformas y un SDK de Kotlin estable, con backends de CPU, GPU y NPU y un parámetro `use_hw_ple_for_npu`; pero ni la tarjeta ni el resumen de la entrada de blog dan un requisito ni una medida para este modelo en Android, y ninguno de los dos menciona expertos, lectura de pesos desde almacenamiento o `mmap`. En la primera pasada solo se anotó el README del motor; esta es la corrección.

- **Como alternativa**: sigue registrada como motor a evaluar en `QWEN-001`, no como sustituto probado ni como dependencia obligatoria.
- **Lo que la descarta hoy para el P50 Pro**: sus requisitos publicados triplican la memoria del teléfono y el archivo no cabe junto con el modelo de referencia. El informe adjunto ya advertía de que su disponibilidad en escritorio no valida el teléfono.
- **[indeterminado]**: si LiteRT-LM puede mantener expertos o tabla fuera de RAM. La entrada de blog (`litert-community/qwen4-in-litertlm`, 4 de diciembre de 2026) se leyó solo como resumen; su Markdown sin procesar devuelve 401.

## 7. Revisión de los scripts externos (leídos, no ejecutados)

| Script | Qué hace | Riesgos observados |
| :--- | :--- | :--- |
| `build.sh` | Descarga `ggml-org/llama.cpp` en `72a780e6…` por SHA, aplica `cross.patch`, copia la cabecera, comprueba dos SHA-256 y compila `llama-server` con `GGML_NATIVE=ON` y sin CUDA. | Acceso a red y compilación. `rm -rf` solo sobre su directorio temporal. Sin `sudo`. Exige Linux. |
| `prepare.py` | Verifica el SHA-256 del modelo entero, lee la cabecera, escribe el índice TSV en un archivo temporal y lo renombro con `os.replace`. | Lee 21–24 GB del disco, lo que calienta la caché de páginas. Perfiles y tipos fijos: rechaza los IQ1. |
| `run.sh` | Exporta las variables de entorno de precarga y ejecuta el servidor en `127.0.0.1` con mmap y tabla diferida. | Abre un puerto local sin autenticación, propio de `llama-server`. Exige Linux. |
| Parches y `aq-cross.h` | Avisos de lectura antes del cómputo en `mul_mat_id`. | Sin efecto en el resultado: solo aconsejan al kernel. Variables de proceso, no de solicitud. |
| Local Fit `bench/*.py`, `tools/qwen4_auto_tuner.py` | Descarga del modelo, análisis de cabeceras y benchmark en escritorio. | No revisados línea a línea: no se ejecutaron ni se necesitan para este documento. |

En esta sesión solo se ejecutaron scripts propios. El parche se aplicó con la utilidad `patch` del sistema sobre una copia temporal de un archivo para comprobar un hash.

## 8. Propuesta de prueba mínima para Codex

**Objetivo.** Decidir, con el mismo artefacto y la misma carga, si la precarga de expertos mejora el decode en un presupuesto de memoria dado, y a costa de qué bytes y qué memoria. Es el diseño más pequeño que puede falsificar la hipótesis «la precarga sirve en este presupuesto».

**Brazos.** Mismo binario (llama.cpp `72a780e6` con los dos parches), mismo archivo y hash, misma carga que el publicador para poder comparar: búsqueda de 520 tokens de entrada y 10 de salida, luego respuesta de 44 de entrada y 48 de salida, `temperature 0`, contexto 2048, `-b 32 -ub 32`, MTP apagado.

| Brazo | Nombre | Estado |
| :--- | :--- | :--- |
| P0 | Precarga apagada | `AQ_EXPERT_READAHEAD=0` o ausente; sin índice |
| P1 | Por operación | `AQ_EXPERT_READAHEAD=1`; sin índice. Solo `madvise` por matriz |
| P2 | Agrupada | `AQ_EXPERT_READAHEAD=1` con índice válido. `posix_fadvise` de las tres matrices y `madvise` |

**Orden.** Tres lanzamientos fríos por brazo, en cuadro latino: P0-P1-P2, P2-P0-P1, P1-P2-P0. Un lanzamiento frío es un proceso nuevo con cero páginas residentes del modelo, comprobado antes de cargar con `mincore` o con el método que el dispositivo permita, documentado.

**Medidas por lanzamiento** (campos del [protocolo común](../benchmarks/protocols/benchmark_protocol.v1.md)):

| Medida | Cómo | Criterio |
| :--- | :--- | :--- |
| Comprobación de tokens | SHA-256 de los identificadores generados y texto de las dos respuestas | Idéntico en los nueve lanzamientos; la búsqueda devuelve el marcador correcto. Si difiere, el brazo no es válido. |
| Pico de memoria | cgroup `memory.peak` y `memory.events` en Linux; `VmHWM`, `RssFile` y PSS de `dumpsys meminfo` en Android | Por debajo del presupuesto; cero eventos `oom`. |
| Bytes físicos por token | `read_bytes` de `/proc/<pid>/io` antes y después de cada petición, dividido por tokens de salida | Reportado por petición y por token. Si `/proc/<pid>/io` no es legible en el teléfono, `null` con motivo. |
| TTFT | Latencia del servidor hasta el primer token, separada de la espera en cola | Para la respuesta y para la búsqueda. |
| Decode sostenido | `tok/s` de la respuesta de 48 tokens y de una generación de 256 tokens con el mismo prompt | Se informan ambos; el segundo se añade como segunda petición en caliente. |
| Prefill | `tok/s` de la búsqueda de 520 tokens | Marca el coste de leer expertos durante el prefill. |
| Estadísticas de precarga | `AQX stats` del registro del servidor | Llamadas, rangos y bytes aconsejados; cero errores. |
| Trazas de expertos | Identificadores enrutados por capa y token, si el motor permite registrarlos | Alimentan la prueba de H1 y H2 de la sección 5; si no se pueden registrar, `null` con motivo. |

**Presupuestos.** En el host Linux, con `systemd-run`: 8 GB para reproducir al publicador, después 6, 5, 4 y 3 GB. En el P50 Pro, sin tope artificial: medir `MemAvailable` antes y el pico del proceso después, y declarar el presupuesto efectivo observado. Los escenarios de 3 a 6 GB son del host hasta que exista esa medida.

**Artefacto.** Empezar por AD-IQ2_XS (`25aeccd8…`), el único con índice soportado y antecedente medido. Después, el de menos bytes por token entre los candidatos IQ1: UD-IQ1_S (231 MB) o el IQ1_M de Bartowski (237 MB), cuando el índice acepte IQ1_S e IQ1_M. El de Bartowski es un solo archivo y no depende de la lectura de shards partidos.

**Adaptaciones que exige Android** (a cargo de Codex): sustituir la guardia `__gnu_linux__`; registrar inodo y desplazamiento al cargar en lugar de leer `/proc/self/maps`; enlazar el índice al descriptor real, no a una ruta; compilar con `GGML_CPU_ARM_ARCH=armv8.2-a+dotprod+fp16`; fijar 4 hilos, como hace la app; y declarar cómo se vacía la caché sin root.

**Lectura del resultado.**

- P2 > P1 > P0 con separación mayor que la dispersión entre lanzamientos y tokens idénticos: la precarga sirve en ese presupuesto. Cuantificar el porcentaje y los bytes.
- P1 ≈ P2 o sin mejora: la hipótesis queda refutada para ese presupuesto y ese almacenamiento. Conservar el resultado negativo.
- Pico en el techo o eventos `oom` en P1 o P2 y no en P0: la precarga cuesta memoria. Registrar y bajar el presupuesto del brazo.
- Decode sostenido muy por debajo del de 48 tokens: hay un efecto de calentamiento o térmico que el ensayo corto no ve.

**Controles.** Un lanzamiento con un índice de otro archivo debe caer a P1 y registrar `AQX refused invalid file registration`. Una corrida con el modelo precalentado debe marcarse como caliente y excluirse de la comparación fría.

## 9. Indeterminados

1. Las condiciones completas del 2,88 tok/s: contexto de 1 024 y sin registro por corrida; el informe adjunto añade «presión recurrente de memoria», que el publicador no documenta.
2. El hash `8e02e13b…` de los registros de 12 GB.
3. La identidad de tensores entre la tabla IQ4_NL suelta (`da740466…`) y el segundo shard de Unsloth (`419b9385…`): mismo tamaño, distinto hash de archivo.
4. Lectura de `/proc/self/maps` y `/proc/<pid>/io` desde una app Android.
5. La ruta ARM de acceso por filas al tipo `Q2_0`.
6. Ancho de banda de lectura del teléfono para rebanadas de 0,3–1,5 MB, y presupuesto efectivo de memoria bajo carga.
7. Popularidad real de los expertos: decide entre H1 y H2 (sección 5).
8. Si LiteRT-LM puede ejecutar este MoE dentro de 8 GB, o con expertos o tabla fuera de RAM; el texto completo de su entrada de blog.
9. Licencia de `qwen4-local-fit`: el README dice Apache-2.0 y la API no detecta archivo de licencia.
10. Cabeceras de AD-IQ2_XXS, AD-IQ2_XXS-Text, AD-IQ2-Quality y AD-IQ2-Quality-v2, y del Q2_K de ggml-org.
11. Fidelidad frente a BF16 comparable entre distribuidores.
12. Si el índice del preset puede calcularse sobre el primer shard de un archivo partido de Unsloth.
13. La combinación con LES y el Expert Predictor del pin Omni (acción 4 del informe adjunto).
14. Los cinco documentos canónicos que el informe adjunto nombra y este repositorio no tiene (sección 10).

## 10. Contraste con el informe adjunto

**Identificación** **[medido]**. «UNIVERSAL EDGE AI RUNTIME — ACTUALIZACIÓN TÉCNICA PRIORITARIA», fechado el 4 de diciembre de 2026. Archivo `%USERPROFILE%\.codex\attachments\10f5f1d2-cdab-4879-a94d-6dba5dfb50bc\Texto pegado.txt`: 181 líneas, 7 126 bytes, SHA-256 `c49182eb68c3e60a191361a13a599ab5b6c781b864746a61f3ddcc06e04fe9dc`. Leído el 2026-12-04 por GLM/ZCode. Tiene ocho secciones: evidencia experimental, inventario de memoria, cuantizaciones candidatas, distribución de operaciones, LiteRT-LM, acciones prioritarias, sincronización y conclusión.

**Lectura de la tabla.** «Coincide»: el informe dice lo mismo que los artefactos primarios. «Corregido aquí»: el informe estaba bien y este documento no. «Discrepancia»: los artefactos no sostienen lo que dice el informe. «Sin evidencia»: afirmación que hoy no se pudo comprobar. «Pendiente»: acción que el informe pide y nadie ha hecho.

| Sección | Afirmación del informe | Fuente y revisión | Estado | Aplicabilidad y siguiente acción |
| :--- | :--- | :--- | :--- | :--- |
| 1 | AD-IQ2_XS ocupa 24,23 GB; Linux, EPYC 7J13, 16 hilos, SSD local y swap desactivado | Pin `10a32931…`: `results.json`, `docs/low-memory.md` | Coincide **[ajeno]**: 24 229 947 680 B. «Local SSD» y «virtualized Linux block device» son las dos descripciones del pin | VM x86_64; no se traslada al teléfono |
| 1 | 8 GB → 8,26; 12 GB → 10,89; 16 GB → 12,01 tok/s | `low-memory.md:5`; Q4, Q6, Q7 | Coincide. Las tres filas llevan la precarga agrupada activa y paginación normal | Contexto 2048; respuestas de 48 tokens |
| 1 | Sin precarga 2,83 tok/s; agrupada 8,26 | Q1 y Q4 | Coincide, con un hueco: omite el paso intermedio de 5,61 tok/s con precarga por operación (Q3). El 2,83 y el 8,26 salen de dos registros distintos | La mejora va por pasos: 2,83 → 5,61 → 8,26 |
| 1 | «Otra prueba de 8 GB con 2.88 tokens/s y presión recurrente de memoria» | `low-memory.md:107` | Discrepancia parcial: el 2,88 existe, con contexto de 1 024. La presión recurrente no aparece en el texto del publicador | Antecedente **[indeterminado]** |
| 1 | cgroups sobre un servidor con más memoria física; generaciones cortas | `low-memory.md:67`; README del preset | Coincide. El publicador añade que Android no se ha probado con este parche | Regla 10 |
| 1 | Investigar `cross-prefetch/` y determinar qué se porta a ARM64 | `build.sh`, `prepare.py`, `run.sh`, parches | Cubierto en la sección 3 | Codex: adaptaciones de la sección 8 |
| 2 | AD-IQ2_XS: tabla 11,52; expertos 9,98; otros 2,23; MTP 0,49 GB | Cabecera leída hoy; `results-expert-residency-12gb.json` | Coincide al byte: 11 520 258 048; 9 982 443 520; 2 229 447 168; 486 792 192 | — |
| 2 | Local Fit: UD-IQ1_S 9,74 / 1,89 / 7,85; UD-IQ2_XXS 11,87 / 2,10 / 9,76 | Cabeceras de los primeros shards | Coincide, con el bloque MTP contado dentro de expertos y de no expertos. **Corregido aquí**: la primera pasada anotó 7,852 GB de expertos principales para UD-IQ1_S; son 7,399 GB (sección 4) | — |
| 2 | Sustituir las estimaciones arbitrarias del simulador por inventarios reales | — | Pendiente: no hay simulador en este repositorio | `LAB-001` y `LAB-002` parten de las cabeceras de la sección 4 |
| 3 | AD-IQ1-Quality-v2, 21,27 GB, «pendiente de reconfirmación» | API del pin | Reconfirmado: 21 271 187 744 B, `005b4831…` | Candidata; índice no compatible |
| 3 | UD-IQ1_S 21,3; AD-IQ2_XXS 23,14; AD-IQ2_XS 24,23 GB | API | Coincide | — |
| 3 | Bartowski IQ1_M 21,8 GB; Unsloth UD-IQ1_M 22,3 GB | API `beca70cf…` y `85a51187…` | Coincide: 21 796 426 016 y 22 346 076 448 B. **Corregido aquí**: faltaban en la primera pasada; sus cabeceras dan 7,587 y 8,472 GB de expertos principales | Candidatas; índice no compatible por IQ1_M |
| 3 | Repositorio `ggml-org` como fuente de cuantizaciones | API `06c1bf24…` | Sin candidato útil: su archivo menor es Q2_K, de 27,86 GB, y no tiene IQ1 ni IQ2 | Solo como conversión oficial de referencia |
| 3 | «Las variantes IQ1 como candidatas de menor consumo» | Sección 4 | Discrepancia matizada: ocupan menos archivo, pero AD-IQ1-Quality tiene un 28 % más de bytes de expertos que AD-IQ2_XS. Solo UD-IQ1_S y el IQ1_M de Bartowski reducen el tráfico por token | Elegir por tráfico por token, no por tamaño |
| 3 | Comparar memoria residente, tamaño de expertos, tráfico, kernels ARM64, fidelidad y paginación | Secciones 3 y 4 | Parcial: tamaño y tráfico **[derivado]**; los kernels ARM64 existen en el código y su rendimiento no está medido; la fidelidad es solo la publicada; la memoria residente está medida en x86 y solo para AD-IQ2_XS | `LAB-001`, `QWEN-002` |
| 4 | Local Fit: de 13,01 a 43,84 tok/s; no extrapolar a Adreno 660 | `rtx5060_qwen4_bench.json` | Coincide | Escritorio con GPU |
| 4 | Cinco principios de distribución; verificar lazy loading, mmap y tensor overrides | Sección 6 | Cubierto: `-ot` y `-ngl` existen en el pin Omni; `--load-mode` y `--lazy-mode` no | Codex |
| 4 | Evaluar la adaptación a memoria unificada de Android | — | Pendiente **[indeterminado]** | `LAB-001` |
| 5 | LiteRT-LM dispone de una conversión de Qwen4 | `litert-community/Qwen4-35B-A3B@60011480…` | Coincide: 29,40 GB. **Corregido aquí**: la primera pasada solo anotó el README del motor. Los requisitos publicados son de 24 a 36 GB | Descartada hoy para el P50 Pro |
| 5 | No incorporarla como dependencia obligatoria | — | Coincide con lo registrado | — |
| 5 | Entrada de blog `qwen4-in-litertlm` | — | Sin evidencia completa: leída solo como resumen | **[indeterminado]** |
| 6.1 | Fijar las revisiones exactas | Sección 1 | Cubierto para los siete repositorios | — |
| 6.2 | Recuperar parches y procedimientos | Sección 1 | Cubierto, con hash | — |
| 6.3 | Identificar el mecanismo de precarga agrupada | Sección 3 | Cubierto | — |
| 6.4 | Evaluar la combinación con LES | Sección 3 | Pendiente: el preset actúa sobre `mul_mat_id` de `qwen4exp` en el motor upstream, y el pin Omni no tiene `qwen4exp` | Codex, con una ADR nueva |
| 6.5 | Requisitos de memoria a 3, 4, 5 y 6 GB | Sección 5 | Cubierto. **Corregido aquí** por revisión del usuario: la primera tabla no aplicaba su propia reserva | Escenarios hasta medir el teléfono |
| 6.6 | Inventario exacto de tensores y residentes | Sección 4 | Parcial: siete archivos por cabecera; residentes solo en x86 y para AD-IQ2_XS | `QWEN-001`, `LAB-001` |
| 6.7 | Adaptar a Android ARM64 sin root | Sección 8 | Diseñado, no implementado | Codex |
| 6.8–6.9 | Prueba mínima; correctitud, RAM, bytes por token y rendimiento sostenido | Sección 8 | Diseñada, no ejecutada | Codex: host y P50 Pro |
| 7 | Integrar en `QWEN4_MEMORY_BUDGET.md`, `EXPERT_STREAMING.md`, `ENGRAM_OFFLOADING.md`, `PERFORMANCE_EXPERIMENTS.md` y el registro de investigación | `git ls-files` | Discrepancia: esos cinco documentos no existen en este repositorio. Su contenido está en este contraste, en la [línea base](PERFORMANCE_BASELINE.md#5-antecedentes-externos-no-son-medidas-del-huawei-p50-pro) y en la [auditoría](IMPLEMENTATION_AUDIT.md) | Decisión del usuario: crearlos o mantener este mapeo; crearlos duplicaría |
| 7 | `CAPABILITY_MATRIX.md`, `TASKS.md`, `HANDOFF.md` | — | Cubierto en la continuación | — |
| 7 | Adaptar las skills si hay procedimientos realmente nuevos | `.agents/skills/` | Pendiente: las skills son fuente única y sus adaptadores se generan. El procedimiento (lanzamiento frío, presupuestos con cgroup, bytes por token) solo es nuevo de verdad cuando corra en el teléfono | Decidir al cerrar `QWEN-002` |
| 7 | Registrar cada descubrimiento con fuente, revisión, evidencia, aplicabilidad y acción | Esta tabla | Cubierto | — |
| 8 | Evidencia externa de generación con un presupuesto muy inferior a los pesos; menos de 8 GB efectivos; no declarar éxito en Android | — | Coincide | Reglas 8 a 10 |

**Resumen.** Todas las cifras del informe coinciden con los artefactos primarios. Cuatro puntos obligaron a corregir este documento: el inventario de UD-IQ1_S, los candidatos de Bartowski y de UD-IQ1_M, LiteRT-LM y la tabla de sensibilidad. Dos afirmaciones del informe no las sostienen los artefactos: la «presión recurrente» del 2,88 y los cinco documentos canónicos, que no existen aquí. Otras dos quedan matizadas: «IQ1 como menor consumo» y el repositorio `ggml-org`. Lo que el informe pide y sigue pendiente: la combinación con LES, la memoria unificada, el inventario de lo residente, la adaptación a Android y la ejecución de la prueba mínima.
