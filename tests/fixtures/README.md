# Fixtures de Prueba (`tests/fixtures/`)

Fixtures pequeños y deterministas.

> **Regla estricta** (`.gitignore` y reglas 3 y 7 de `AGENTS.md`): **nunca** colocar aquí archivos GGUF/LCO reales ni pesos binarios pesados.

| Archivo | Contenido | Qué prueba |
| :--- | :--- | :--- |
| [`api_contract_v0.json`](api_contract_v0.json) | 53 vectores del contrato API v0: 32 positivos y 21 controles negativos (`N*`), más la tabla de códigos de error y los límites. Generado por [`api_contract_vectors.py`](../integration/api_contract_vectors.py). | El formato de los bytes en el cable descrito en [el contrato](../../docs/API_CONTRACT.md). **No** prueban ningún servidor, modelo ni dispositivo. |

Cada vector es solo datos: la petición esperada (`request`), la respuesta grabada (`response`) y el resultado esperado (`expect`). Un control negativo lleva `expect.reject` con el motivo exacto por el que el comprobador debe rechazarlo. La cadena `contract-test-placeholder` que aparece como credencial es un marcador de posición público del doble de prueba, no un secreto.

Para regenerar: `python tests/integration/api_contract_vectors.py tests/fixtures/api_contract_v0.json` (stdlib, determinista, finales de línea LF). Para comprobar que el fixture no fue editado a mano, generar en una ruta temporal y comparar con `cmp`: debe ser idéntico byte a byte.
