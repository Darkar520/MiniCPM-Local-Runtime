# Contexto del Proyecto — MiniCPM Local Runtime

## 1. Visión y propósito

**MiniCPM Local Runtime** (nombre provisional) busca evolucionar la aplicación oficial Android [`OpenBMB/MiniCPM-V-Apps`](https://github.com/OpenBMB/MiniCPM-V-Apps) —respaldada por el motor nativo [`tc-mb/llama.cpp-omni`](https://github.com/tc-mb/llama.cpp-omni)— hacia una plataforma local de inferencia IA en Android modular, configurable, interoperable y optimizada para hardware móvil con memoria limitada.

La fase actual corresponde exclusivamente a la **Fase 0 (Preparatoria)**: construir una infraestructura agéntica unificada, persistente, interoperable y reproducible para trabajar indistintamente desde **OpenAI Codex**, **Google Antigravity** y **GLM / Z.ai (ZCode)** bajo un modelo *Single Source of Truth* (SSOT). **El desarrollo funcional comenzará únicamente al recibir el prompt maestro del proyecto.**

## 2. Hardware de validación principal

| Atributo | Especificación | Implicación técnica crítica |
| :--- | :--- | :--- |
| Dispositivo | Huawei P50 Pro | Plataforma física autoritativa de validación |
| SoC / CPU | Qualcomm Snapdragon 888 (Kryo 680: 1×X1 + 3×A78 + 4×A55) | **ARMv8.2-a** (`dotprod`, `fp16`); **sin** `i8mm` ni `bf16` (no usar binario `v86` como baseline) |
| GPU | Qualcomm Adreno 660 | Soporte Vulkan/OpenCL sujeto a validación empírica en EMUI |
| Memoria RAM | **8 GB físicos** (RAM utilizable real menor bajo SO) | Presupuesto estricto; evitar copias en memoria, `mlock` y cargas multimodelo simultáneas |
| Sistema operativo | Android 12 / EMUI | Restricciones de Foreground Service (API 31/32), Scoped Storage/SAF y gestión agresiva de energía/LMK de EMUI |
| Arquitectura ABI | `arm64-v8a` | Compilación nativa exclusiva ARM64 con soporte de páginas flexibles de 16 KB |
| Almacenamiento | Interno limitado | Prohibido duplicar archivos GGUF/LCO de varios GB sin justificación explícita |

## 3. Modelo principal y motor protegido

- **Modelo de referencia**: `MiniCPM5-15B-A2.5B Q3_gud-LCO` (~6.8 GB).
- **Hecho base confirmado por el usuario**: este modelo ya ha sido ejecutado correctamente en el Huawei P50 Pro mediante la aplicación oficial.
- **Motor protegido**: `tc-mb/llama.cpp-omni` (submódulo Git de `OpenBMB/MiniCPM-V-Apps`). Preservar **LES** (Lookahead Expert Scheduling), **Expert Predictor**, carga dinámica **MoE** y formato **LCO** es una restricción dura e innegociable.

## 4. Capacidades funcionales previstas (fuera de alcance en Fase 0)

Las siguientes capacidades pertenecen a fases posteriores tras recibir el prompt maestro y **no se implementan todavía**:

- Configuración avanzada de inferencia conectada de extremo a extremo al motor nativo.
- Ejecución persistente en segundo plano (`Foreground Service` + `Bound Service`).
- Servidor API local universal (compatible con OpenAI API, SSE, autenticación y control de concurrencia).
- Compatibilidad con clientes externos, integración con **TokForge** y runtimes propios.
- Capacidades agénticas locales y optimización adaptativa.
- Gestión avanzada de ciclo de vida de modelos sin duplicación de almacenamiento.
- Arquitectura multimodal modular.

## 5. Principio Single Source of Truth (SSOT)

Todo el conocimiento operativo del proyecto vive versionado en Git dentro de este repositorio (`AGENTS.md`, `.agents/`, `docs/`, `coordination/`, `scripts/`, `benchmarks/`, `tests/`). El proyecto debe poder continuar sin pérdidas aunque cualquiera de las tres plataformas de IA deje de estar disponible.
