# E2 · Lista de reproducción que no se rompe con errores

Proyecto Android (Java + XML/ViewBinding). Paquete `com.dam.ud3.e2`.

## Niveles completados

| Nivel | Estado | Qué hace |
|---|---|---|
| Nivel 1 (5 p) | ✅ | `SeekBar` de progreso que avanza cada 250 ms (`Handler`) y permite **saltar** arrastrando (`seekTo` en `onStopTrackingTouch`). Tiempo en formato `0:12 / 0:20`. |
| Nivel 2 (3 p) | ✅ | Lista **circular** (tras la última vuelve a la primera) con ⏮ Anterior / ⏭ Siguiente, texto `2/4 · Título` y **paso automático** a la siguiente en `OnCompletionListener`. |
| Reto (2 p) | ✅ | `pista_rota.mp3` (archivo corrupto) se **avisa con un Toast y se salta** sin cerrar la app; el **disco gira solo mientras suena** (`ObjectAnimator` que se pausa/reanuda); al **girar la pantalla** se mantiene pista, posición y si estaba sonando. |

Lista: `1 Amanecer en Do` · `2 Pista dañada (pista_rota.mp3)` · `3 Tarde en Mi` · `4 Noche en Sol`.
(Las tres pistas buenas son las del Nivel 2; la rota se añade para el Reto.)

## Captura

![Captura E2](capturas/e2.png)

## Pregunta: ¿qué pasa si `onError` devuelve `false`?

El valor que devuelve `OnErrorListener.onError()` le dice al `MediaPlayer` si **yo he gestionado el error**:

- **`true`** → "error gestionado". El `MediaPlayer` no hace nada más. Es lo que devuelvo: muestro el aviso, marco el error y paso a la siguiente pista yo mismo.
- **`false`** (o no tener listener) → "error no gestionado". El `MediaPlayer` llama a continuación al **`OnCompletionListener`**, como si la pista hubiera terminado.
  - En esta app eso provocaría un **doble salto**: `manejarError()` pasaría a la siguiente y `onCompletion` pasaría otra vez → se saltaría una pista buena.
  - En una app sin `OnCompletionListener` el error pasaría desapercibido: el reproductor queda en estado *Error* y cualquier llamada (`start()`, `getDuration()`…) lanza `IllegalStateException` o no hace nada hasta hacer `reset()`/`release()`.

## Cómo está hecho (resumen)

- `MediaPlayer()` + `setDataSource(openRawResourceFd(...))` + **`prepareAsync()`**: el fallo de la pista rota llega por `onError` y no bloquea la interfaz. Si el archivo falla ya en `setDataSource` se captura la excepción y se trata igual.
- `manejarError()` usa `handler.post { cambiarPista(+1) }` para no liberar el `MediaPlayer` dentro de su propio callback, y lleva un contador para no entrar en bucle si **todas** las pistas fallasen.
- El `MediaPlayer` se crea en `onStart()` y se libera en `onStop()`; `onSaveInstanceState` guarda `indice`, `posicion` y `debeSonar`.

Audios generados con ffmpeg; `pista_rota.mp3` son bytes aleatorios con una cabecera ID3 falsa.
