# E4 · Grabadora de notas de voz

Proyecto Android (Java + XML/ViewBinding). Paquete `com.dam.ud3.e4`.

## Niveles completados

| Nivel | Estado | Qué hace |
|---|---|---|
| Nivel 1 (5 p) | ✅ | `RECORD_AUDIO` en el manifiesto. El permiso se pide **al pulsar Grabar** (`ActivityResultContracts.RequestPermission`). Si ya se denegó antes (`shouldShowRequestPermissionRationale`) se muestra un diálogo explicando para qué se usa. Si se deniega, la app **no se cierra**: muestra un aviso, y si se denegó para siempre ofrece abrir Ajustes. |
| Nivel 2 (3 p) | ✅ | Graba en `nota_AAAAMMDD_HHMMSS.m4a` con `MediaRecorder` (`OutputFormat.MPEG_4` + `AudioEncoder.AAC`, 44,1 kHz, 128 kbps). Muestra **nombre y tamaño en KB** y botón **Escuchar última nota** (`MediaPlayer`). |
| Reto (2 p) | ✅ | **Cronómetro** `mm:ss.d`, **medidor de nivel cada 100 ms** (`getMaxAmplitude()` pasado a dB → 0–100 %), grabaciones de **menos de 1 s descartadas** (se borra el archivo) y **parada automática en `onStop()`** al pasar a segundo plano. |

## Capturas

| Explicación tras denegar | Nota guardada |
|---|---|
| ![Explicación](capturas/e4_explicacion.png) | ![E4](capturas/e4.png) |

## Pregunta: ruta del archivo vista en el Device Explorer

Los audios se guardan en `getExternalFilesDir(Environment.DIRECTORY_MUSIC)` (almacenamiento propio de la app, no necesita permisos de almacenamiento):

```
/sdcard/Android/data/com.dam.ud3.e4/files/Music/nota_20261216_095527.m4a
```

(`/sdcard` es un enlace a `/storage/emulated/0`, que es la ruta que sale en Logcat:
`/storage/emulated/0/Android/data/com.dam.ud3.e4/files/Music/nota_20261216_095527.m4a`).

En Android Studio: **View → Tool Windows → Device Explorer → sdcard → Android → data → com.dam.ud3.e4 → files → Music**. Listado real del emulador:

```
-rw-rw---- 1 u0_a239 ext_data_rw 1027625 2026-12-16 09:56 nota_20261216_095527.m4a
-rw-rw---- 1 u0_a239 ext_data_rw   46699 2026-12-16 09:57 nota_20261216_095656.m4a
```

La segunda nota se cortó sola al pulsar Inicio (log: `onStop: la app pasa a segundo plano -> paro la grabación`). Una grabación de 0,06 s se descartó (`stop() falló: grabación vacía` → archivo borrado). Estos archivos se borran al desinstalar la app.

## Cómo está hecho (resumen)

- Orden obligatorio de `MediaRecorder`: `setAudioSource` → `setOutputFormat` → `setAudioEncoder` → `setOutputFile` → `prepare()` → `start()`.
- `stop()` lanza `RuntimeException` si casi no se ha grabado nada: se captura y se trata como grabación vacía.
- Un `Handler` con `postDelayed(…, 100)` actualiza cronómetro y nivel mientras hay grabación.
- Nota: el micrófono virtual del emulador da silencio si no se activa *Virtual microphone uses host audio input* en Extended controls → Microphone; en ese caso el medidor marca 0 %.
