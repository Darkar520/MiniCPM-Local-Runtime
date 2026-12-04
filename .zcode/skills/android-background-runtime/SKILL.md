---
name: android-background-runtime
description: >-
  Especialización en ejecución persistente de inferencia IA en segundo plano en
  Android 12 y EMUI: ciclo de vida de Activities, Foreground Services, Bound Services,
  notificaciones persistentes, Wake Locks, Doze, restricciones de procesos en segundo
  plano, gestión agresiva de energía en Huawei EMUI, recuperación de sesiones y
  cancelación. Usar al diseñar o depurar el servicio de runtime en segundo plano.
compatibility: >-
  Portable entre Codex, Antigravity y GLM/ZCode. La validación definitiva de
  persistencia bajo pantalla apagada/EMUI exige dispositivo físico Huawei P50 Pro vía ADB.
metadata:
  project: minicpm-local-runtime
  version: "1.0.0"
  canonical_source: .agents/skills/android-background-runtime/SKILL.md
---

# Android Background Runtime (Android 12 / EMUI)

## Propósito técnico

Permitir que el motor `llama.cpp-omni` y el servidor local mantengan sesiones de inferencia activas y recuperables cuando la app pasa a segundo plano o se apaga la pantalla, operando estrictamente dentro de las reglas de **Android 12 (API 31/32)** y mitigando la gestión agresiva de energía de **Huawei EMUI** en dispositivos con 8 GB de RAM.

## Alcance y especialización

- Ciclo de vida Android: separación estricta entre `Activity`/UI (efímera ante rotaciones, cambios de app y recreación) y el propietario del motor nativo (`Service` / repositorio singleton controlado).
- **Foreground Services (FGS)**: `startForeground()`, tipos de servicio compatibles con Android 12–14+ (`dataSync` / `specialUse` según targetSdk 36 y políticas vigentes), restricciones de inicio desde background en Android 12+ (`ForegroundServiceStartNotAllowedException`).
- **Bound Services**: vinculación limpia entre UI y servicio de inferencia sin fugar `Context` ni recargar el modelo de ~6.8 GB al rotar o reabrir la app.
- **Notificaciones persistentes**: canal dedicado de baja intrusión con estado vivo (modelo cargado, inferencia activa, servidor local activo) y acción directa de **Cancelar / Detener servicio**.
- **Wake Locks**: uso estrictamente acotado de `PARTIAL_WAKE_LOCK` con timeout defensivo únicamente durante generación activa o servidor explícitamente habilitado; liberación garantizada en `finally`/`onDestroy`.
- **Doze y App Standby**: detección de estado de optimización de batería (`PowerManager.isIgnoringBatteryOptimizations`) y guía clara al usuario para exención manual cuando requiera sesiones prolongadas.
- **Particularidades de EMUI (Huawei P50 Pro)**: PowerGenie / App Launch automático (`Inicio de aplicaciones` -> gestión manual: inicio secundario y ejecución en segundo plano), LMK agresivo con apps de alto RSS (~6.8 GB mmap + runtime) y comportamiento tras pantalla bloqueada.
- **Recuperación de sesiones y cancelación**: persistencia ligera de metadatos de sesión/estado para reconstruir la vista al volver la `Activity`, detección de muerte silenciosa del proceso por LMK (`ApplicationExitInfo` en API 30+) y apagado ordenado del motor nativo.

## Procedimiento de trabajo

1. **Desacoplar el motor nativo de la `Activity`**:
   - La `Activity` jamás debe poseer directamente el puntero JNI del modelo ni destruirlo en `onStop()`/`onDestroy()`.
   - El ciclo de vida del motor reside en un `RuntimeService` (Foreground + Bound) con máquina de estados explícita (`IDLE -> LOADING -> READY -> GENERATING -> UNLOADING -> STOPPED`).
2. **Cumplir restricciones de Android 12+ y targetSdk 36**:
   - Declarar permisos mínimos necesarios (`FOREGROUND_SERVICE`, tipo FGS correspondiente y `POST_NOTIFICATIONS` en API 33+, degradando limpiamente en Android 12).
   - Iniciar el Foreground Service únicamente desde estados permitidos (interacción explícita en primer plano) y llamar a `startForeground()` dentro de la ventana temporal exigida por el SO.
3. **Acotar Wake Locks y energía**:
   - Adquirir `PARTIAL_WAKE_LOCK` solo mientras exista trabajo activo real (inferencia en curso o servidor explícitamente activo con política de inactividad/idle timeout).
   - Liberar el Wake Lock inmediatamente al terminar/cancelar la generación o vencer el idle timeout.
4. **Diseñar diagnóstico y soporte transparente para EMUI**:
   - Registrar en inicio el motivo de la última terminación mediante `ActivityManager.getHistoricalProcessExitReasons` (disponible desde API 30, soportado en Android 12) para distinguir `REASON_LOW_MEMORY` (LMK), `REASON_ANR`, `REASON_CRASH_NATIVE` o cierre de usuario.
   - Exponer al usuario únicamente guías verificables de ajustes de batería/EMUI sin hacks no documentados ni permisos abusivos.
5. **Validar en dispositivo físico Huawei P50 Pro**:
   - Probar explícitamente: (a) pasar app a segundo plano durante generación larga, (b) apagar pantalla durante 2–5 min con generación/servidor activo, (c) rotar/reabrir la app y verificar reconexión sin recarga del modelo, (d) cancelar desde la notificación y verificar parada limpia del motor y liberación del Wake Lock.
6. **Alternativa sin dispositivo conectado**:
   - Validar el contrato de máquina de estados y transiciones de `Service` mediante tests unitarios JVM y marcar explícitamente la persistencia bajo Doze/EMUI como `PENDIENTE_HARDWARE_FISICO`.

## Restricciones

- **Regla 6**: el servicio en segundo plano no debe duplicar buffers de historial ni mantener instancias extra del motor o UI retenidas en memoria.
- **Regla 10**: nunca declarar validado el comportamiento en segundo plano bajo EMUI usando solo emulador.
- **Regla 15**: el Foreground Service no debe activar automáticamente un servidor de red sin acción explícita del usuario.
- No abusar de Wake Locks permanentes sin límite ni eludir políticas del sistema operativo mediante trucos frágiles (audio silencioso, actividades invisibles, etc.).

## Estrategias de diagnóstico

- **El proceso muere al pasar a segundo plano o apagar pantalla**:
  - Consultar `adb shell dumpsys activity exit-info <pkg>` y `adb shell dumpsys activity services <pkg>`.
  - Confirmar si el servicio promovió correctamente a Foreground (`isForeground=true`), si EMUI PowerGenie lo detuvo o si LMK lo terminó por presión de RAM (`am_kill` en `logcat -b events`).
- **Excepción `ForegroundServiceStartNotAllowedException`**:
  - Revisar trazas para localizar intentos de `startForegroundService()` desde receptores/workers en background; mover el arranque a contexto foreground explícito.
- **Drenaje de batería en reposo**:
  - Verificar fugas de Wake Lock con `adb shell dumpsys power | findstr -i "Wake Locks"`.

## Criterios de aceptación

- Inferencia larga continúa estable tras enviar la app a segundo plano y apagar la pantalla en Huawei P50 Pro sin pérdida de tokens ni recarga del modelo al volver.
- Cancelación desde UI o notificación detiene la decodificación nativa, libera Wake Lock y devuelve el servicio a estado consistente.
- `ApplicationExitInfo` y logs estructurados permiten diagnosticar claramente LMK vs crash vs parada normal.

## Referencias oficiales y del proyecto

- [Android Background Work & Foreground Services](https://developer.android.com/develop/background-work/services/fgs)
- [Android 12 Foreground Service Restrictions](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start)
- [Android Power & Doze Optimization](https://developer.android.com/training/monitoring-device-state/doze-standby)
- [android/platform-samples](https://github.com/android/platform-samples)
- `docs/ARCHITECTURE.md`, `docs/RISKS.md`, `docs/TESTING.md`
