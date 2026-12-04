---
name: local-api-engineering
description: >-
  Especialización en servidores HTTP embebidos en Android, compatibilidad con OpenAI
  API (Chat Completions y Responses API cuando sea viable), Server-Sent Events (SSE),
  streaming, tool calling, JSON Schema, autenticación local, gestión de claves,
  concurrencia, colas, cancelación e interoperabilidad con clientes externos (TokForge,
  SDKs OpenAI, curl, Python, JS). Usar al diseñar, implementar o validar la API local.
compatibility: >-
  Portable entre Codex, Antigravity y GLM/ZCode. Validación reproducible mediante
  curl, Python (urllib/httpx/openai) y Node.js/JavaScript.
metadata:
  project: minicpm-local-runtime
  version: "1.0.0"
  canonical_source: .agents/skills/local-api-engineering/SKILL.md
---

# Local API Engineering (OpenAI-Compatible Embedded Server)

## Propósito técnico

Construir y validar un servidor HTTP local embebido en Android ligero, seguro por defecto e interoperable con clientes externos (SDKs OpenAI, TokForge, scripts Python/JS y runtimes locales), conectado directamente al motor `llama.cpp-omni` con control estricto de concurrencia, colas y cancelación.

## Alcance y especialización

- Servidores HTTP embebidos en Android de baja sobrecarga en RAM y sin dependencias pesadas innecesarias (evaluar Ktor CIO / Netty ligero / NanoHTTPD según soporte real de SSE, cancelación de sockets y footprint de memoria; documentar elección en `docs/DECISIONS.md`).
- Compatibilidad con **OpenAI API**:
  - `GET /v1/models` (inventario real de modelos disponibles/cargados).
  - `POST /v1/chat/completions` (modo síncrono y `stream: true` mediante **SSE**).
  - `POST /v1/responses` únicamente cuando el mapeo semántico esté realmente implementado y probado (nunca como stub ficticio).
  - Endpoint de salud explícito (`GET /health` o `/v1/health`) reflejando estado real del motor (idle, loading, busy, error).
- **Server-Sent Events (SSE)**: encabezados `Content-Type: text/event-stream`, `Cache-Control: no-cache`, flush inmediato por chunk, formato `data: {...}\n\n` y terminación `data: [DONE]\n\n`.
- **Tool Calling y JSON Schema**: validación de esquemas de herramientas, traducción explícita al formato soportado por la plantilla del modelo/gramática y retorno de `tool_calls` verificables (o error HTTP `400`/`501` transparente si el modelo cargado no lo soporta).
- **Seguridad y autenticación**: servidor **apagado por defecto**, enlazado estrictamente a `127.0.0.1` salvo habilitación explícita de red LAN con advertencia visible y autenticación obligatoria `Authorization: Bearer <token>` generada localmente en almacén seguro Android.
- **Concurrencia, colas y cancelación**: modelo de ejecución serializado por defecto (1 inferencia activa por GPU/RAM en 8 GB), cola acotada con timeouts y `429 Too Many Requests` / `503 Service Unavailable` claros, más propagación inmediata de desconexión del cliente HTTP hacia la cancelación nativa C++.

## Procedimiento de trabajo

1. **Definir contratos explícitos antes de codificar**:
   - Especificar esquemas de solicitud, respuesta, errores estilo OpenAI (`{"error": {"message", "type", "code"}}`) y tabla de parámetros soportados vs rechazados/ignorados explícitamente.
2. **Garantizar seguridad por defecto**:
   - Enlace por defecto `127.0.0.1:<puerto_configurable>`.
   - Prohibido autoarrancar escuchando en `0.0.0.0` al instalar o abrir la app (Regla 15 de `AGENTS.md`).
   - Almacenar claves/tokens únicamente en almacenamiento privado seguro del dispositivo (nunca en logs, ni en Git, ni en respuestas de diagnóstico).
3. **Conectar ciclo de vida HTTP con el motor nativo**:
   - Propagar desconexión de socket / abort del cliente a una señal atómica de cancelación en el loop de tokens de `llama.cpp-omni`.
   - Limitar tamaño máximo de payload HTTP y profundidad de cola para impedir OOM por ráfagas de peticiones.
4. **Validar interoperabilidad con clientes reales** (comandos reproducibles):
   - **curl (no streaming y SSE)**:
     - `curl -sS http://127.0.0.1:<PORT>/v1/models -H "Authorization: Bearer $API_KEY"`
     - `curl -N -sS http://127.0.0.1:<PORT>/v1/chat/completions -H "Content-Type: application/json" -H "Authorization: Bearer $API_KEY" -d '{"model":"<id>","messages":[{"role":"user","content":"Responde OK"}],"stream":true,"max_tokens":16}'`
   - **Python** (estándar `urllib`/`http.client` y cliente oficial `openai` apuntando `base_url="http://127.0.0.1:<PORT>/v1"`).
   - **JavaScript / Node.js** (`fetch` con lector `ReadableStream` de SSE y SDK `openai`).
   - **ADB port-forward para pruebas desde PC**: `adb forward tcp:8080 tcp:<PORT>` sin exponer la red Wi-Fi.
5. **Validar casos límite**:
   - Cancelación a mitad de streaming (verificar que el motor detiene generación y libera el slot de cola en < 1 s).
   - Peticiones concurrentes (verificar orden FIFO, límites de cola y ausencia de corrupción de KV cache).
   - Autenticación inválida (`401`), modelo inexistente (`404`), JSON malformado (`400`) y parámetros no soportados.

## Restricciones

- **Regla 4 y 5**: no devolver respuestas simuladas ni aceptar silenciosamente parámetros de OpenAI API que no tengan efecto real en el motor sin documentarlo explícitamente.
- **Regla 15**: prohibido exponer el servidor automáticamente en red local o internet.
- **Regla 16**: prohibido loggear `Authorization` headers, tokens o prompts sensibles en claro en logs persistentes.

## Estrategias de diagnóstico

- **SSE llega en bloque al final en lugar de token a token**:
  - Verificar desactivación de buffering HTTP/gzip en respuestas `text/event-stream` y llamadas explícitas a `flush()` por chunk.
- **El motor sigue generando tras cancelar el cliente**:
  - Comprobar que el handler HTTP detecta cierre de stream (`IOException`/cancelación de coroutine) y dispara el flag nativo de parada del turno actual.
- **Incompatibilidad con SDKs OpenAI o TokForge**:
  - Capturar tráfico local (con clave redactada) y validar campos obligatorios de chunks SSE (`id`, `object: "chat.completion.chunk"`, `created`, `model`, `choices[0].delta`, `finish_reason`).

## Criterios de aceptación

- Pruebas automatizadas de contrato HTTP/SSE/auth/concurrencia/cancelación ejecutadas y verdes.
- Validación end-to-end contra servidor real en dispositivo vía `adb forward` con `curl`, Python y JavaScript/Node.js.
- Confirmación de enlace `127.0.0.1` por defecto, rechazo `401` sin credencial cuando auth esté activa y liberación limpia de recursos tras cancelación.

## Referencias oficiales y del proyecto

- [OpenAI API Reference — Chat Completions & Responses](https://platform.openai.com/docs/api-reference)
- [WHATWG Server-Sent Events Standard](https://html.spec.whatwg.org/multipage/server-sent-events.html)
- [ggml-org/llama.cpp server reference](https://github.com/ggml-org/llama.cpp/tree/master/tools/server) (solo referencia de contrato HTTP/SSE)
- `docs/ARCHITECTURE.md`, `docs/TESTING.md`, `docs/RISKS.md`
