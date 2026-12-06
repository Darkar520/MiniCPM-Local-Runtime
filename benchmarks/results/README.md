# Resultados de Benchmarks (`benchmarks/results/`)

Almacena exclusivamente resultados **medidos y reproducibles** generados siguiendo [`benchmarks/protocols/benchmark_protocol.v1.md`](../protocols/benchmark_protocol.v1.md).

- Convención de nombres: `<YYYYMMDD>_<commit7>_<etiqueta>.json` (y resumen opcional `.md`).
- Los archivos crudos voluminosos (`*.raw.json`, `*.log`) están ignorados en `.gitignore` para no inflar el repositorio ni contaminar el contexto agéntico.
- Ningún resultado de emulador o PC debe registrarse como métrica de **Huawei P50 Pro**.
- Primer [piloto físico del APK oficial](20261204_58a413a_p50_piloto.md), con el archivo de referencia de `BASE-001` pendiente de verificar.
- [Referencia visual física del APK oficial](20261204_58a413a_p50_ui_reference.md) ([datos](20261204_58a413a_p50_ui_reference.json), [hoja de contactos](20261204_58a413a_p50_ui_reference.jpg)): complemento del piloto para modelo listo, generación, cancelación en *prefill* y *decode*, recuperación de entrada e ida y vuelta `Chat ↔ ModelManager`; `BASE-001` sigue pendiente.
- [Caracterización física `LAB-001` y ablación A/B `C0–C3` en Huawei P50 Pro](20261204_58a413a_p50_lab001_perf_ab.md) ([datos](20261204_58a413a_p50_lab001_perf_ab.json)): topología CPU/térmica/UFS sin root, despacho `libggml-cpu-v82.so` (`DOTPROD+FP16`), afinidad `BIG_PRIME` (`cpu4–7`), guarda RAM 45 % para `CPU_REPACK` y control negativo pre-JNI sobre `MiniCPM5-15B-A2.5B-AD-IQ3_XXS.gguf` (no sustituye `Q3_gud-LCO` ni cierra `BASE-001`).
