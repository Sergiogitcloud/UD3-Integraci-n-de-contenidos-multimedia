package com.dam.ud3.e2;

// --- Imports ---
// Animadores para el giro del disco
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Bundle;
// Handler + Looper: programar código en el hilo principal (para el temporizador)
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
// Velocidad constante en la animación (sin acelerar ni frenar)
import android.view.animation.LinearInterpolator;
import android.widget.SeekBar;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.RawRes;
import androidx.appcompat.app.AppCompatActivity;

import com.dam.ud3.e2.databinding.ActivityMainBinding;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * E2 · Lista de reproducción que no se rompe con errores.
 *
 * - Nivel 1: SeekBar de progreso que avanza y permite saltar, con «m:ss / m:ss».
 * - Nivel 2: lista circular con Anterior/Siguiente, «2/4 · Título» y paso automático.
 * - Reto: pista_rota.mp3 se avisa y se salta (onError devuelve true), el disco solo gira
 *         mientras suena y la pista/posición se conservan al girar la pantalla.
 *
 * CÓMO FUNCIONA:
 *   1. onCreate  -> recupera índice/posición/play del Bundle, prepara la animación del disco
 *                   y conecta botones y SeekBar.
 *   2. onStart   -> cargarPista() crea un MediaPlayer y llama a prepareAsync();
 *                   arranca el bucle del Handler que mueve la barra cada 250 ms.
 *   3. onPrepared -> ya se conoce la duración: se ajusta la barra, se salta a la posición
 *                    guardada y, si debeSonar, start().
 *   4. onCompletion -> pasa a la siguiente pista.   onError -> avisa y salta (devuelve true).
 *   5. onStop    -> para el Handler, guarda la posición y libera el MediaPlayer.
 *
 * Estados del MediaPlayer (lo que más preguntan):
 *   Idle -> setDataSource -> Initialized -> prepareAsync -> Preparing -> Prepared
 *   -> start -> Started <-> pause -> Paused ... -> release -> End.
 *   Llamar a start()/seekTo()/getDuration() antes de Prepared lanza IllegalStateException;
 *   por eso existe la variable "preparado".
 */
public class MainActivity extends AppCompatActivity {

    private static final String TAG = "E2";
    private static final String K_INDICE = "indice";
    private static final String K_POSICION = "posicion";
    private static final String K_SONANDO = "sonando";

    // Clase solo para guardar datos (título + recurso de res/raw).
    // Los campos son final: no cambian después de crear el objeto.
    // @RawRes avisa si se pasa un número que no es un recurso raw.
    private static final class Pista {
        final String titulo;
        @RawRes final int recurso;

        Pista(String titulo, @RawRes int recurso) {
            this.titulo = titulo;
            this.recurso = recurso;
        }
    }

    // La lista de reproducción (Arrays.asList crea una lista de tamaño fijo)
    private final List<Pista> lista = Arrays.asList(
            new Pista("Amanecer en Do", R.raw.pista_1),
            new Pista("Pista dañada", R.raw.pista_rota),   // archivo corrupto a propósito
            new Pista("Tarde en Mi", R.raw.pista_2),
            new Pista("Noche en Sol", R.raw.pista_3)
    );

    private ActivityMainBinding binding;
    private ObjectAnimator giroDisco;   // animación de giro del disco

    private MediaPlayer player = null;
    // Solo se puede llamar a start/seekTo/getDuration cuando el player está preparado;
    // antes lanzaría IllegalStateException. Esta variable lo controla.
    private boolean preparado = false;

    // Estado que se conserva al girar
    private int indice = 0;                 // pista actual (empieza en 0)
    private int posicionPendiente = 0;      // ms a los que saltar cuando esté preparado
    private boolean debeSonar = false;      // el usuario quiere que suene

    private boolean usuarioArrastrando = false;   // true mientras el dedo mueve la barra
    private int erroresSeguidos = 0;        // evita un bucle infinito si TODAS fallan

    // Handler del hilo principal (el único que puede tocar la interfaz)
    private final Handler handler = new Handler(Looper.getMainLooper());

    // Runnable = trozo de código que se puede ejecutar más tarde.
    // Se reprograma a sí mismo cada 250 ms: es un bucle que no bloquea la app.
    private final Runnable actualizarProgreso = new Runnable() {
        @Override
        public void run() {
            MediaPlayer mp = player;
            // No movemos la barra si no hay player, si no está listo
            // o si el usuario la está arrastrando (para no "pelearnos" con su dedo)
            if (mp != null && preparado && !usuarioArrastrando) {
                binding.seekProgreso.setProgress(mp.getCurrentPosition());
                mostrarTiempo(mp.getCurrentPosition(), mp.getDuration());
            }
            handler.postDelayed(this, 250);   // volver a ejecutarse dentro de 250 ms
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        // Recuperar el estado si venimos de un giro de pantalla
        if (savedInstanceState != null) {
            indice = savedInstanceState.getInt(K_INDICE, 0);
            posicionPendiente = savedInstanceState.getInt(K_POSICION, 0);
            debeSonar = savedInstanceState.getBoolean(K_SONANDO, false);
        }

        // Disco: gira 360° cada 4 s, en bucle; empieza pausado
        // ObjectAnimator cambia la propiedad "rotation" de la ImageView con el tiempo.
        giroDisco = ObjectAnimator.ofFloat(binding.imgDisco, "rotation", 0f, 360f);
        giroDisco.setDuration(4000);
        giroDisco.setRepeatCount(ValueAnimator.INFINITE);
        giroDisco.setInterpolator(new LinearInterpolator());

        binding.btnPlay.setOnClickListener(v -> alternarPlay());
        // Si es el usuario quien cambia de pista, la cuenta de errores empieza de nuevo
        binding.btnSiguiente.setOnClickListener(v -> { erroresSeguidos = 0; cambiarPista(+1); });
        binding.btnAnterior.setOnClickListener(v -> { erroresSeguidos = 0; cambiarPista(-1); });

        // Nivel 1: arrastrar la barra para saltar a otra parte de la canción
        binding.seekProgreso.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                // fromUser = lo mueve el dedo (no el código): solo actualizamos el texto
                if (fromUser) mostrarTiempo(progress, sb.getMax());
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) { usuarioArrastrando = true; }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                usuarioArrastrando = false;
                // El salto real se hace AL SOLTAR, no en cada movimiento
                if (preparado && player != null) player.seekTo(sb.getProgress());   // saltar
            }
        });
    }

    @Override
    protected void onStart() {
        super.onStart();
        cargarPista();                        // crea el MediaPlayer
        handler.post(actualizarProgreso);     // arranca el bucle de la barra
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Para el bucle de la barra y cualquier tarea pendiente del handler
        handler.removeCallbacksAndMessages(null);
        liberarPlayer(true);                  // true = guardar la posición
        actualizarDisco();                    // sin player -> el disco se para
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (preparado && player != null) posicionPendiente = player.getCurrentPosition();
        outState.putInt(K_INDICE, indice);
        outState.putInt(K_POSICION, posicionPendiente);
        outState.putBoolean(K_SONANDO, debeSonar);
    }

    // ------------------------------------------------------------------
    // MediaPlayer
    // ------------------------------------------------------------------

    // Crea un MediaPlayer nuevo para la pista "indice" y lo prepara en segundo plano
    private void cargarPista() {
        liberarPlayer(false);
        actualizarDisco();                    // sin player -> el disco se para
        Pista pista = lista.get(indice);
        // indice + 1 porque el índice empieza en 0 -> "2/4 · Título"
        binding.txtTitulo.setText((indice + 1) + "/" + lista.size() + " · " + pista.titulo);
        binding.txtEstado.setText("Cargando…");
        binding.seekProgreso.setProgress(0);
        mostrarTiempo(0, 0);

        MediaPlayer mp = new MediaPlayer();
        player = mp;
        // Decimos al sistema que es música (para el volumen y el foco de audio)
        mp.setAudioAttributes(
                new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
        );

        // Se ejecuta cuando el archivo está listo. Solo ahora se conoce la duración
        // y se puede saltar o arrancar. El parámetro "p" es el MediaPlayer.
        mp.setOnPreparedListener(p -> {
            preparado = true;
            erroresSeguidos = 0;
            binding.seekProgreso.setMax(p.getDuration());   // la barra va de 0 a duración (ms)
            if (posicionPendiente > 0) p.seekTo(posicionPendiente);   // volver tras girar
            posicionPendiente = 0;
            if (debeSonar) p.start();
            binding.txtEstado.setText(debeSonar ? "Reproduciendo" : "En pausa");
            mostrarTiempo(p.getCurrentPosition(), p.getDuration());
            actualizarBotonYDisco();
        });

        // Paso automático a la siguiente al terminar
        mp.setOnCompletionListener(p -> {
            Log.d(TAG, "Fin de «" + lista.get(indice).titulo + "» -> siguiente");
            cambiarPista(+1);
        });

        // Reto: la pista dañada NO cierra la app
        mp.setOnErrorListener((p, what, extra) -> {
            Log.e(TAG, "onError en «" + lista.get(indice).titulo + "» what=" + what + " extra=" + extra);
            manejarError();
            return true;   // true = error gestionado; NO se llama a onCompletion
                           // (con false, Android llamaría a onCompletion y se saltarían 2 pistas)
        });

        // try-with-resources: el AssetFileDescriptor se cierra solo al terminar
        try (AssetFileDescriptor afd = getResources().openRawResourceFd(pista.recurso)) {
            mp.setDataSource(afd);
            mp.prepareAsync();                // asíncrono: no bloquea la interfaz
        } catch (Exception e) {
            // Algunos archivos corruptos fallan ya en setDataSource
            Log.e(TAG, "setDataSource falló en «" + pista.titulo + "»", e);
            manejarError();
        }
    }

    /**
     * Avisa del error y salta a la siguiente pista.
     * Se llama desde onError (el archivo falla al reproducir) o desde el catch
     * (el archivo falla ya al abrirlo). Así la app NUNCA se cierra por una pista rota.
     */
    private void manejarError() {
        String titulo = lista.get(indice).titulo;
        preparado = false;
        erroresSeguidos++;
        binding.txtEstado.setText("Error: «" + titulo + "» no se puede reproducir");
        actualizarBotonYDisco();

        // Si han fallado tantas seguidas como pistas hay, están todas rotas: paramos
        if (erroresSeguidos >= lista.size()) {
            Toast.makeText(this, "Ninguna pista se puede reproducir", Toast.LENGTH_LONG).show();
            debeSonar = false;
            actualizarBotonYDisco();
            return;
        }
        Toast.makeText(this, "«" + titulo + "» está dañada. Se salta a la siguiente.", Toast.LENGTH_LONG).show();
        // Se hace con post() para no liberar el MediaPlayer dentro de su propio callback
        handler.post(() -> cambiarPista(+1));
    }

    // Libera el player actual. Con guardarPosicion = true recuerda por dónde iba.
    private void liberarPlayer(boolean guardarPosicion) {
        if (player != null) {
            if (guardarPosicion && preparado) posicionPendiente = player.getCurrentPosition();
            player.release();
        }
        player = null;
        preparado = false;
    }

    // ------------------------------------------------------------------
    // Controles
    // ------------------------------------------------------------------

    // Botón ▶/⏸: si el player está listo hace pause()/start(); si no, solo guarda la intención
    private void alternarPlay() {
        MediaPlayer mp = player;
        if (mp == null || !preparado) {
            // Si la pista falló o aún carga, solo recordamos la intención
            // (onPrepared la aplicará cuando esté lista)
            debeSonar = !debeSonar;
            actualizarBotonYDisco();
            return;
        }
        if (mp.isPlaying()) {
            mp.pause();
            debeSonar = false;
            binding.txtEstado.setText("En pausa");
        } else {
            mp.start();
            debeSonar = true;
            binding.txtEstado.setText("Reproduciendo");
        }
        actualizarBotonYDisco();
    }

    /**
     * Lista circular: después de la última vuelve a la primera y al revés.
     * debeSonar no cambia: si sonaba, la nueva pista empieza a sonar sola.
     *
     * Ejemplo con 4 pistas: (3 + 1 + 4) % 4 = 0  y  (0 - 1 + 4) % 4 = 3.
     * Se suma lista.size() para no obtener un número negativo.
     */
    private void cambiarPista(int paso) {
        indice = (indice + paso + lista.size()) % lista.size();
        posicionPendiente = 0;
        cargarPista();
    }

    private void actualizarBotonYDisco() {
        binding.btnPlay.setText(debeSonar ? "⏸" : "▶");
        actualizarDisco();
    }

    /** El disco gira SOLO si el MediaPlayer está realmente sonando. */
    private void actualizarDisco() {
        // Si no hay player, "sonando" vale false
        boolean sonando = player != null && preparado && player.isPlaying();
        // Se ejecuta la primera rama cuya condición sea true.
        // pause()/resume() mantienen el ángulo: el disco no salta a 0°.
        if (sonando && !giroDisco.isStarted()) {
            giroDisco.start();
        } else if (sonando && giroDisco.isPaused()) {
            giroDisco.resume();
        } else if (!sonando && giroDisco.isRunning()) {
            giroDisco.pause();
        }
    }

    private void mostrarTiempo(int actualMs, int totalMs) {
        binding.txtTiempo.setText(formatear(actualMs) + " / " + formatear(totalMs));
    }

    /** 12345 ms -> "0:12" */
    static String formatear(int ms) {
        // Math.max(ms, 0) evita negativos; /1000 pasa a segundos
        int seg = Math.max(ms, 0) / 1000;
        // minutos = seg / 60, segundos = seg % 60; %02d rellena con cero (1:05)
        return String.format(Locale.US, "%d:%02d", seg / 60, seg % 60);
    }
}
