package com.dam.ud3.e1;

// --- Imports ---
// AudioAttributes: describe para qué se usa el audio (juego, música, alarma…)
import android.media.AudioAttributes;
// MediaPlayer: reproduce archivos largos (la música de fondo) leyéndolos poco a poco
import android.media.MediaPlayer;
// SoundPool: carga sonidos cortos en memoria para reproducirlos al instante y a la vez
import android.media.SoundPool;
import android.os.Bundle;
import android.util.Log;
import android.widget.SeekBar;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;

// Clase generada automáticamente por ViewBinding a partir de activity_main.xml
import com.dam.ud3.e1.databinding.ActivityMainBinding;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * E1 · Botonera de sonidos con música de fondo.
 *
 * - Efectos cortos  -> un único SoundPool (se cargan en memoria y se pueden solapar).
 * - Música larga    -> MediaPlayer en bucle.
 * - Los dos recursos se crean en onStart() y se liberan en onStop().
 *
 * CÓMO FUNCIONA (orden en que se ejecuta):
 *   1. onCreate      -> infla el layout, recupera el estado del Bundle y conecta los botones.
 *   2. onStart       -> crea el SoundPool (carga los 3 efectos) y el MediaPlayer (música).
 *   3. El usuario pulsa botones -> reproducirEfecto() / alternarMusica() / cambia SeekBars.
 *   4. onSaveInstanceState -> (solo si se gira o el sistema mata la app) guarda el estado.
 *   5. onStop        -> libera SoundPool y MediaPlayer (no suena nada en segundo plano).
 *
 * ¿Por qué dos clases de audio distintas?
 *   SoundPool  = sonidos CORTOS, ya descomprimidos en memoria -> suenan sin retraso y
 *                varios a la vez (hasta MAX_STREAMS).
 *   MediaPlayer = archivos LARGOS, se leen poco a poco desde el archivo -> poca memoria,
 *                 pero solo una cosa a la vez por reproductor.
 */
public class MainActivity extends AppCompatActivity {

    // Constantes (static final: una sola copia que no cambia)
    private static final String TAG = "E1";           // etiqueta para filtrar en Logcat
    private static final int MAX_STREAMS = 6;         // sonidos simultáneos como máximo
    // Claves para guardar el estado en el Bundle
    private static final String K_VELOCIDAD = "velocidad";
    private static final String K_SILENCIO = "silencio";
    private static final String K_VOLUMEN = "volumen";
    private static final String K_SONANDO = "sonando";
    private static final String K_POSICION = "posicion";

    // Acceso a todas las vistas del layout (binding.btnCampana, binding.seekVolumen…).
    // Se inicializa en onCreate.
    private ActivityMainBinding binding;

    // Recursos de audio: solo existen entre onStart() y onStop().
    // Fuera de ese intervalo valen null.
    private SoundPool soundPool = null;
    private MediaPlayer mediaPlayer = null;

    // IDs devueltos por soundPool.load() y cuáles han terminado de cargar.
    // Con ese id se le dice luego a play() qué sonido reproducir.
    private int idCampana = 0;
    private int idTambor = 0;
    private int idLaser = 0;
    // Conjunto (Set) con los ids ya cargados: solo importa si un id está o no
    private final Set<Integer> cargados = new HashSet<>();

    // Estado de la pantalla (se guarda al girar)
    private float velocidad = 1.0f;         // 0,5x – 2,0x
    private boolean silencio = false;       // interruptor Silencio activado o no
    private int volumenMusica = 50;         // 0 – 100
    private boolean musicaSonando = false;  // el usuario quiere que la música suene
    private int posicionMusica = 0;         // ms, para continuar donde iba

    // onCreate: se ejecuta al crear la pantalla (también tras girarla)
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Crea las vistas del XML y las muestra en pantalla
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        // Si venimos de un giro de pantalla, el Bundle trae los valores guardados.
        // La primera vez es null y no se entra en el if.
        // El segundo parámetro de getX() es el valor por defecto.
        if (savedInstanceState != null) {
            velocidad = savedInstanceState.getFloat(K_VELOCIDAD, 1.0f);
            silencio = savedInstanceState.getBoolean(K_SILENCIO, false);
            volumenMusica = savedInstanceState.getInt(K_VOLUMEN, 50);
            musicaSonando = savedInstanceState.getBoolean(K_SONANDO, false);
            posicionMusica = savedInstanceState.getInt(K_POSICION, 0);
        }

        // --- Nivel 1: tres efectos ---
        // Los tres botones llaman al mismo método, cada uno con su id (lambdas: v -> ...)
        binding.btnCampana.setOnClickListener(v -> reproducirEfecto(idCampana));
        binding.btnTambor.setOnClickListener(v -> reproducirEfecto(idTambor));
        binding.btnLaser.setOnClickListener(v -> reproducirEfecto(idLaser));

        // --- Nivel 2: música en bucle + volumen ---
        // Un solo botón hace de Play y de Pausa
        binding.btnMusica.setOnClickListener(v -> alternarMusica());
        // new ...() { } crea una clase anónima; solo sobrescribimos onProgressChanged
        binding.seekVolumen.setOnSeekBarChangeListener(new SimpleSeekBarListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                volumenMusica = progress;   // 0..100 (android:max="100" en el XML)
                aplicarVolumenMusica();
            }
        });

        // --- Reto: velocidad y silencio ---
        // Un SeekBar solo da enteros; con max="15" lo convertimos a decimal:
        // progress 0..15  ->  0,5 + progress * 0,1  ->  0,5x .. 2,0x
        binding.seekVelocidad.setOnSeekBarChangeListener(new SimpleSeekBarListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                velocidad = 0.5f + progress * 0.1f;
                actualizarTextos();
            }
        });
        // El primer parámetro (la vista) no lo necesitamos
        binding.switchSilencio.setOnCheckedChangeListener((boton, activado) -> {
            silencio = activado;
            aplicarVolumenMusica();   // el silencio también afecta a la música
        });

        // Dejar los controles como estaban (importante tras girar la pantalla)
        binding.seekVolumen.setProgress(volumenMusica);
        // Fórmula inversa de la velocidad; el +0.5f redondea para que el (int) no corte 4,999 a 4
        binding.seekVelocidad.setProgress((int) ((velocidad - 0.5f) / 0.1f + 0.5f));
        binding.switchSilencio.setChecked(silencio);
        actualizarTextos();
    }

    // ------------------------------------------------------------------
    // Ciclo de vida: crear en onStart, liberar en onStop
    // ------------------------------------------------------------------

    // onStart: la Activity se hace visible (al abrir, al volver de Inicio, tras girar)
    @Override
    protected void onStart() {
        super.onStart();
        Log.d(TAG, "onStart -> creo SoundPool y MediaPlayer");
        crearSoundPool();
        crearMediaPlayer();
    }

    // onStop: la Activity deja de verse. Liberamos el audio para no gastar
    // memoria ni seguir sonando en segundo plano.
    @Override
    protected void onStop() {
        super.onStop();
        Log.d(TAG, "onStop -> libero SoundPool y MediaPlayer");
        if (mediaPlayer != null) {
            // Guardamos la posición ANTES de liberar: después ya no se puede consultar
            posicionMusica = mediaPlayer.getCurrentPosition();
            mediaPlayer.release();
        }
        mediaPlayer = null;

        if (soundPool != null) soundPool.release();
        soundPool = null;
        // Los ids no sirven para un SoundPool nuevo: vaciamos la lista de cargados
        cargados.clear();
        // Nota: musicaSonando NO se pone a false, así al volver la música continúa
    }

    // Se llama antes de destruir la Activity (p. ej. al girar).
    // Guardamos el estado en el Bundle para recuperarlo en onCreate.
    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (mediaPlayer != null) posicionMusica = mediaPlayer.getCurrentPosition();
        outState.putFloat(K_VELOCIDAD, velocidad);
        outState.putBoolean(K_SILENCIO, silencio);
        outState.putInt(K_VOLUMEN, volumenMusica);
        outState.putBoolean(K_SONANDO, musicaSonando);
        outState.putInt(K_POSICION, posicionMusica);
    }

    // ------------------------------------------------------------------
    // SoundPool
    // ------------------------------------------------------------------

    /**
     * Crea el SoundPool y empieza a cargar los tres efectos.
     * La carga NO es inmediata: cada efecto avisa en onLoadComplete cuando está listo,
     * y solo entonces su id entra en "cargados" y se puede reproducir.
     */
    private void crearSoundPool() {
        // Indicamos al sistema que son sonidos de juego/interfaz (patrón Builder)
        AudioAttributes atributos = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();

        // setMaxStreams(6): como máximo 6 efectos sonando a la vez.
        // Si se pide un 7.º, SoundPool corta el de menor prioridad (o el más antiguo).
        SoundPool pool = new SoundPool.Builder()
                .setMaxStreams(MAX_STREAMS)
                .setAudioAttributes(atributos)
                .build();

        // load() es asíncrono: hay que esperar a onLoadComplete antes de play()
        // status == 0 significa que se cargó bien
        pool.setOnLoadCompleteListener((sp, sampleId, status) -> {
            if (status == 0) cargados.add(sampleId);
            Log.d(TAG, "Efecto " + sampleId + " cargado (status=" + status + ")");
        });
        // load(contexto, recurso de res/raw, prioridad) -> devuelve el id del sonido
        idCampana = pool.load(this, R.raw.efecto_campana, 1);
        idTambor = pool.load(this, R.raw.efecto_tambor, 1);
        idLaser = pool.load(this, R.raw.efecto_laser, 1);
        soundPool = pool;
    }

    /**
     * Reproduce un efecto. Recibe el id que devolvió load() y usa la velocidad elegida
     * en la SeekBar (el "rate" de SoundPool también cambia el tono: más rápido = más agudo).
     */
    private void reproducirEfecto(int id) {
        // Salidas tempranas: en silencio, sin pool o sin cargar no se hace nada
        if (silencio) return;
        SoundPool pool = soundPool;
        if (pool == null) return;
        if (!cargados.contains(id)) {
            Log.w(TAG, "El efecto " + id + " aún no está cargado");
            return;
        }
        // play(id, volIzq, volDer, prioridad, repeticiones, velocidad)
        // repeticiones 0 = suena una vez (-1 sería en bucle infinito).
        // Cada llamada abre un "stream" nuevo, por eso los sonidos se solapan.
        int streamId = pool.play(id, 1f, 1f, 1, 0, velocidad);
        Log.d(TAG, "play efecto=" + id + " stream=" + streamId + " velocidad=" + velocidad);
    }

    // ------------------------------------------------------------------
    // MediaPlayer (música de fondo)
    // ------------------------------------------------------------------

    /**
     * Crea el MediaPlayer de la música de fondo y lo deja como estaba antes
     * (misma posición, mismo volumen y sonando o no según musicaSonando).
     */
    private void crearMediaPlayer() {
        // create() crea el reproductor y ya lo deja preparado; devuelve null si falla
        MediaPlayer mp = MediaPlayer.create(this, R.raw.musica_fondo);
        if (mp == null) return;
        mp.setLooping(true);               // bucle infinito
        mp.seekTo(posicionMusica);         // continuar donde se quedó
        mediaPlayer = mp;
        aplicarVolumenMusica();
        if (musicaSonando) mp.start();     // si sonaba antes de girar / salir, continúa
        actualizarTextos();
    }

    // Play si está parada, Pausa si está sonando
    private void alternarMusica() {
        MediaPlayer mp = mediaPlayer;
        if (mp == null) return;
        if (mp.isPlaying()) {
            mp.pause();
            musicaSonando = false;
        } else {
            mp.start();
            musicaSonando = true;
        }
        actualizarTextos();
    }

    // Aplica al MediaPlayer el volumen de la SeekBar (o 0 si el interruptor Silencio está activo)
    private void aplicarVolumenMusica() {
        // setVolume recibe 0.0 – 1.0 por canal (izquierdo, derecho).
        // La "f" de 100f hace la división con decimales (50/100 con enteros daría 0).
        float v = silencio ? 0f : volumenMusica / 100f;
        if (mediaPlayer != null) mediaPlayer.setVolume(v, v);
        actualizarTextos();
    }

    // Todo lo que se escribe en pantalla, en un único sitio
    private void actualizarTextos() {
        // Operador ternario: condición ? valorSiTrue : valorSiFalse
        binding.btnMusica.setText(musicaSonando ? "⏸  Pausa música" : "▶  Play música");
        binding.txtVolumen.setText(silencio
                ? "Volumen música: " + volumenMusica + " % (silenciado)"
                : "Volumen música: " + volumenMusica + " %");
        // %.1f = un decimal; con Locale español sale con coma: "1,5x"
        binding.txtVelocidad.setText(
                String.format(Locale.forLanguageTag("es-ES"), "Velocidad de efectos: %.1fx", velocidad));
    }

    /**
     * Listener con métodos vacíos para no repetir código.
     * OnSeekBarChangeListener obliga a implementar 3 métodos; heredando de esta
     * clase solo sobrescribimos el que nos interesa.
     */
    private static class SimpleSeekBarListener implements SeekBar.OnSeekBarChangeListener {
        @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {}
        @Override public void onStartTrackingTouch(SeekBar seekBar) {}
        @Override public void onStopTrackingTouch(SeekBar seekBar) {}
    }
}
