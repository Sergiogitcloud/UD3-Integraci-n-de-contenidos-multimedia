# E3 · Reproductor de vídeo con subtítulos

Proyecto Android (Java + XML/ViewBinding) con **Media3 / ExoPlayer 1.8.0**. Paquete `com.dam.ud3.e3`.

## Niveles completados

| Nivel | Estado | Qué hace |
|---|---|---|
| Nivel 1 (5 p) | ✅ | `PlayerView` que reproduce `res/raw/video_prueba.mp4` nada más abrir la app. |
| Nivel 2 (3 p) | ✅ | Lista circular: 1 vídeo local + 1 vídeo en red (+ 1 enlace roto para probar errores), botones Anterior/Siguiente, título `1/3 · Vídeo local` y **estado en español**: «Cargando…», «Listo», «Terminado» (y «Detenido» en IDLE). |
| Reto (2 p) | ✅ | **Subtítulos VTT** (`res/raw/subtitulos_es.vtt`, `SubtitleConfiguration`), **mensaje de error comprensible** según `errorCode` con botón **Reintentar** (`player.prepare()`), y **posición conservada al girar** (`onSaveInstanceState`). |

## Capturas

| Vídeo local con subtítulos | Error con Reintentar |
|---|---|
| ![E3](capturas/e3.png) | ![E3 error](capturas/e3_error.png) |

## Pregunta: secuencia de estados vista en Logcat

Filtro `tag:E3`. Salida real en el emulador (Pixel 9 Pro, API 37):

```
D E3: Cargando [0] Vídeo local desde 0 ms
D E3: Estado -> STATE_BUFFERING (Cargando…)
D E3: Pista de subtítulos es (application/x-media3-cues) seleccionada=true
D E3: Estado -> STATE_READY (Listo)
      ── giro la pantalla a los 14 s ──
D E3: Cargando [0] Vídeo local desde 14314 ms        <- se recupera la posición
D E3: Estado -> STATE_BUFFERING (Cargando…)
D E3: Estado -> STATE_READY (Listo)
D E3: Estado -> STATE_ENDED (Terminado)              <- fin del vídeo
      ── pulso Siguiente ──
D E3: Cargando [1] Vídeo en red desde 0 ms
D E3: Estado -> STATE_BUFFERING (Cargando…)          <- ~3 s descargando
D E3: Estado -> STATE_READY (Listo)
      ── pulso Siguiente ──
D E3: Cargando [2] Vídeo en red (enlace roto) desde 0 ms
D E3: Estado -> STATE_BUFFERING (Cargando…)
E E3: Error ERROR_CODE_IO_BAD_HTTP_STATUS: Source error
D E3: Estado -> STATE_IDLE (Detenido)
```

Resumen: **IDLE → BUFFERING → READY → ENDED**. Si hay un error se vuelve a **IDLE** (con `playerError` relleno) y hay que llamar otra vez a `prepare()` (botón Reintentar). Tras un `seek` o un giro se pasa de nuevo por BUFFERING antes de READY.

## Cómo está hecho (resumen)

- El `ExoPlayer` se crea en `onStart()` y se libera en `onStop()`; antes de liberarlo se guarda `currentPosition` y `playWhenReady`.
- Cada vídeo se carga con `setMediaItem(item, posicion)` + `prepare()`; así cada vídeo llega a «Terminado» por separado y Anterior/Siguiente son una lista circular propia.
- Subtítulos: `MediaItem.SubtitleConfiguration` con `MimeTypes.TEXT_VTT`, idioma `es` y `SELECTION_FLAG_DEFAULT`; además `setPreferredTextLanguage("es")`.
- **Ojo:** en `app/build.gradle.kts` hay `androidResources { noCompress += "vtt" }`. Sin eso AAPT comprime el `.vtt`, `openRawResourceFd()` falla («it is probably compressed») y el vídeo se queda en «Cargando…».
- Errores: `onPlayerError` traduce el `errorCode` (sin red, HTTP 404/403, formato no compatible…) a un texto entendible.
- Vídeo en red: `https://storage.googleapis.com/exoplayer-test-media-1/mp4/android-screens-10s.mp4` (permiso `INTERNET`).
- `video_prueba.mp4` generado con ffmpeg (patrón de prueba de 20 s con tono de 440 Hz).
