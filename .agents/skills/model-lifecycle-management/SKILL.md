---
name: model-lifecycle-management
description: >-
  Especialización en ciclo de vida de modelos locales GGUF y LCO en Android:
  importación sin duplicación, descargas reanudables, verificación SHA-256,
  inspección de cabecera/arquitectura/cuantización, estimación de memoria,
  Scoped Storage, Storage Access Framework (SAF), acceso nativo por descriptor
  de archivo (FD), gestión multimodelo, carga/descarga y enrutamiento por capacidades.
  Usar al diseñar o modificar gestión de archivos, descargas o registro de modelos.
compatibility: >-
  Portable entre Codex, Antigravity y GLM/ZCode. Prioriza cero duplicaciones de
  archivos GGUF/LCO de varios GB en dispositivos con almacenamiento interno limitado.
metadata:
  project: minicpm-local-runtime
  version: "1.0.0"
  canonical_source: .agents/skills/model-lifecycle-management/SKILL.md
---

# Model Lifecycle Management (GGUF / LCO / Scoped Storage)

## Propósito técnico

Gestionar el descubrimiento, importación, descarga reanudable, verificación de integridad, perfilado de memoria, carga/descarga segura y enrutamiento de modelos GGUF/LCO (incluyendo archivos de ~6.8 GB como `MiniCPM5-15B-A2.5B Q3_gud-LCO`) sin duplicar almacenamiento interno ni exceder los 8 GB de RAM del dispositivo objetivo.

## Alcance y especialización

- **Importación GGUF y LCO sin copia redundante**: priorizar acceso directo a rutas de almacenamiento externo propio de la app (`getExternalFilesDir`), sideloading vía `adb push` o acceso nativo por descriptor de archivo (`ParcelFileDescriptor.detachFd()` / `/proc/self/fd/<fd>`) bajo **Storage Access Framework (SAF)** cuando el motor permita apertura por FD/`mmap`; solo copiar si es técnicamente inevitable y tras comprobar espacio libre + consentimiento explícito del usuario.
- **Descargas reanudables**: soporte HTTP `Range` + verificación `ETag`/`Content-Length`, escritura a archivo temporal `.part`, reanudación segura tras cortes de red o pausa y limpieza determinista de parciales huérfanos.
- **Verificación de integridad**: cálculo incremental (streaming por chunks de 1–4 MB para no inflar heap JVM) de **SHA-256** (o MD5 si el manifiesto upstream publica MD5) antes de marcar un modelo como listo.
- **Inspección de metadatos GGUF/LCO**: lectura ligera de cabecera GGUF (magic `GGUF`, versión, `general.architecture`, parámetros de contexto, conteo de expertos MoE, indicadores LES/LCO, tipo de cuantización y tamaño) sin cargar tensores a RAM.
- **Estimación de memoria**: fórmula transparente separando `[ESTIMADO]` (pesos residentes / ventana LES + KV cache para `n_ctx` + proyectores multimodales + overhead runtime) frente a `[MEDIDO]` tras carga real.
- **Scoped Storage y SAF (Android 12+)**: persistencia de permisos URI (`takePersistableUriPermission`), manejo de revocación de permisos y compatibilidad con `androidResources.noCompress` para archivos locales si aplica.
- **Gestión multimodelo y enrutamiento por capacidades**: registro estructurado de modelos (texto, MoE/LES, visión/VPM, audio/APM, OCR, TTS), política estricta de **un solo modelo pesado cargado simultáneamente** en 8 GB RAM, descarga completa (`unload`) antes de cargar otro, y enrutamiento según capacidades verificadas (ej. rechazar imagen en modelo solo-texto como `MiniCPM5-15B-A2.5B`).

## Procedimiento de trabajo

1. **Auditar almacenamiento y layout upstream existente**:
   - Revisar cómo `OpenBMB/MiniCPM-V-Apps` (`Model Manager`) almacena y nombra sus modelos GGUF/LCO en almacenamiento externo de la app para garantizar compatibilidad con modelos ya descargados en el Huawei P50 Pro.
2. **Implementar estrategia zero-copy primero**:
   - Comprobar si la ruta nativa de `llama.cpp-omni` abre por path POSIX o soporta FD (`fdopen`/dup/mmap sobre descriptor).
   - Antes de cualquier descarga o movimiento, verificar `StatFs.availableBytes` con margen de seguridad explícito (nunca llenar el almacenamiento interno hasta el límite).
3. **Asegurar integridad e inmutabilidad**:
   - Nunca abrir archivos GGUF/LCO en modo escritura (`O_RDWR`); usar estrictamente solo lectura (`O_RDONLY` / `PROT_READ`).
   - Verificar hash por streaming en hilo de I/O con cancelación soportada y progreso real.
4. **Controlar carga y descarga determinista**:
   - Al cambiar de modelo, ejecutar primero `cancelActiveInference() -> unloadModel() -> verificar liberación nativa` antes de iniciar `loadModel(next)`.
   - Bloquear cargas concurrentes de múltiples modelos grandes mediante mutex/actor de ciclo de vida.
5. **Clasificar capacidades reales en el registro**:
   - Cada modelo registrado expone capacidades verificadas desde metadatos/manifiesto (`text`, `thinking`, `vision`, `audio`, `tts`, `moe_les`, `tool_calling`) para que UI y API local enruten o rechacen solicitudes sin fallos opacos.

## Restricciones

- **Regla 3**: jamás modificar, parchear o reescribir archivos originales de pesos GGUF/LCO.
- **Regla 6 y 7**: prohibido duplicar archivos GGUF de varios GB por defecto (ej. copiar un archivo de 6.8 GB de `Downloads` a `filesDir` sin justificación y sin confirmación) y prohibido mantener dos modelos pesados residentes en RAM simultáneamente en dispositivos de 8 GB.
- **Regla 8**: toda estimación de RAM previa a la carga debe etiquetarse como estimación y contrastarse contra `VmRSS`/`PSS` medido.

## Estrategias de diagnóstico

- **Fallo al abrir modelo importado por SAF (`EACCES` / `EBADF`)**:
  - Verificar vigencia de `persistedUriPermissions`, modo de apertura `"r"`, vida útil del `ParcelFileDescriptor` (no cerrar el PFD en Kotlin mientras C++ mantiene el `mmap` si no se duplicó el FD) y soporte `mmap` del proveedor SAF subyacente.
- **Corrupción tras descarga interrumpida**:
  - Comparar longitud real vs `Content-Length` y recomputar SHA-256 por streaming; si el servidor no honra `206 Partial Content`, reiniciar descarga limpia en `.part` en vez de concatenar.
- **Fuga de memoria al alternar modelos**:
  - Medir `dumpsys meminfo <pkg>` antes de cargar, con modelo cargado y tras `unload`; verificar que `RssAnon` y `RssFile` regresan cerca de la línea base.

## Criterios de aceptación

- Importación o registro de modelo de varios GB sin crear copias duplicadas innecesarias.
- Descarga reanudable probada ante interrupción simulada + verificación SHA-256 exacta.
- Lectura de metadatos GGUF/LCO verificada en test unitario con fixture sintético pequeño (sin versionar modelos grandes en Git).
- Ciclo `load -> infer -> unload -> load` probado sin fugas significativas ni OOM.

## Referencias oficiales y del proyecto

- [Android Scoped Storage & SAF](https://developer.android.com/training/data-storage/shared/documents-files)
- [GGUF Specification (`ggml-org/ggml`)](https://github.com/ggml-org/ggml/blob/master/docs/gguf.md)
- `OpenBMB/MiniCPM-V-Apps` (`DOWNLOAD.md` y `Model Manager`)
- `docs/CAPABILITY_MATRIX.md`, `docs/RISKS.md`, `docs/ARCHITECTURE.md`
