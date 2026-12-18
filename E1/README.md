# E1 · Botonera de sonidos con música de fondo

Proyecto Android (Java + XML/ViewBinding). Paquete `com.dam.ud3.e1`.

## Niveles completados

| Nivel | Estado | Qué hace |
|---|---|---|
| Nivel 1 (5 p) | ✅ | Tres botones de 96 dp (Campana, Tambor, Láser). Los tres efectos se cargan en **un único `SoundPool`** y se pueden solapar: cada `play()` abre un stream nuevo. |
| Nivel 2 (3 p) | ✅ | Botón **Play/Pausa** de música (`MediaPlayer`, `isLooping = true`) y `SeekBar` de volumen 0–100 que muestra el porcentaje. |
| Reto (2 p) | ✅ | `SeekBar` de velocidad de efectos **0,5x – 2,0x** (parámetro `rate` de `play()`), interruptor **Silencio** (silencia efectos y música) y `SoundPool`/`MediaPlayer` **creados en `onStart()` y liberados en `onStop()`**. La música recuerda la posición y si estaba sonando. |

## Captura

![Captura E1](capturas/e1.png)

## Pregunta: ¿qué hace `setMaxStreams()`?

`SoundPool.Builder().setMaxStreams(n)` fija **cuántos sonidos pueden estar sonando a la vez** con ese `SoundPool`. En la app uso `setMaxStreams(6)`:

- Cada vez que llamo a `play()` se crea un *stream* nuevo, por eso al pulsar los botones rápido los sonidos se **solapan** (no se cortan entre sí).
- Si ya hay 6 sonando y pido un 7.º, `SoundPool` **detiene el stream de menor prioridad** (y, a igual prioridad, el más antiguo) para hacer sitio al nuevo. Si el nuevo tiene menos prioridad que todos los que suenan, no se reproduce.
- Si pusiera `setMaxStreams(1)` cada efecto cortaría al anterior: no habría solapamiento.
- No conviene un número muy alto: cada stream consume memoria y mezcla de audio.

## Cómo está hecho (resumen)

- `onStart()` → `crearSoundPool()` (Builder + `AudioAttributes` `USAGE_GAME`, `load()` de los 3 `.ogg` de `res/raw`, `OnLoadCompleteListener` para saber cuándo se puede reproducir) y `crearMediaPlayer()` (`MediaPlayer.create`, bucle, volumen, `seekTo` a la posición guardada).
- `onStop()` → guardo la posición de la música, `release()` de los dos y los pongo a `null`.
- Volumen: `mediaPlayer.setVolume(v, v)` con `v = progreso / 100f` (0 si Silencio).
- Velocidad: `progreso 0..15 → 0,5 + progreso·0,1`, que es justo el rango que admite `SoundPool.play()` (0,5–2,0).
- Al girar la pantalla se conserva velocidad, silencio, volumen y estado de la música (`onSaveInstanceState`).

Los audios (`efecto_*.ogg`, `musica_fondo.mp3`) se han generado con ffmpeg (tonos sintéticos, sin derechos de autor).
