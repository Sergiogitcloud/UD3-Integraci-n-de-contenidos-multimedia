package com.dam.ud3.e3;

import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
// --- Media3 (ExoPlayer) ---
// C: constantes (tipos de pista, flags de selección…)
import androidx.media3.common.C;
import androidx.media3.common.Format;
// MediaItem: "lo que se va a reproducir" (URI del vídeo + subtítulos)
import androidx.media3.common.MediaItem;
// MimeTypes: tipos de archivo (TEXT_VTT para subtítulos WebVTT)
import androidx.media3.common.MimeTypes;
// PlaybackException: error de reproducción con un errorCode
import androidx.media3.common.PlaybackException;
// Player: interfaz común con los estados (STATE_IDLE…) y el Listener
import androidx.media3.common.Player;
import androidx.media3.common.Tracks;
import androidx.media3.exoplayer.ExoPlayer;

import com.dam.ud3.e3.databinding.ActivityMainBinding;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * E3 · Reproductor de vídeo con subtítulos (Media3 / ExoPlayer).
 *
 * - Nivel 1: PlayerView que reproduce video_prueba.mp4 (res/raw) al abrir la app.
 * - Nivel 2: lista con vídeo local y en red, Anterior/Siguiente y estado en español.
 * - Reto: subtítulos VTT, mensaje de error comprensible con «Reintentar»
 *         y posición conservada al girar.
 *
 * CÓMO FUNCIONA:
 *   1. onCreate -> crea la lista de vídeos (URIs) y recupera índice/posición/play del Bundle.
 *   2. onStart  -> iniciarPlayer(): crea el ExoPlayer, lo conecta al PlayerView del XML
 *                  y carga el vídeo actual (setMediaItem + prepare).
 *   3. El Player.Listener ("oyente") recibe los cambios de estado y los errores
 *      y los muestra en pantalla en español.
 *   4. onStop   -> guarda posición y play/pausa y libera el ExoPlayer.
 *
 * Diferencias con MediaPlayer (E2):
 *   - ExoPlayer (librería Media3) admite más formatos, streaming y subtítulos.
 *   - prepare() es SIEMPRE asíncrono; los cambios llegan por el Listener.
 *   - Estados: IDLE -> BUFFERING -> READY -> ENDED (tras un error vuelve a IDLE).
 *   - El PlayerView ya trae los controles (play, barra, subtítulos): no hay que hacerlos.
 */
public class MainActivity extends AppCompatActivity {

    private static final String TAG = "E3";
    // Claves del Bundle
    private static final String K_INDICE = "indice";
    private static final String K_POSICION = "posicion";
    private static final String K_PLAY = "play";

    // Vídeo de prueba público de Google
    private static final String URL_RED =
            "https://storage.googleapis.com/exoplayer-test-media-1/mp4/android-screens-10s.mp4";
    // Enlace que no existe, para provocar un error 404
    private static final String URL_ROTA =
            "https://storage.googleapis.com/exoplayer-test-media-1/mp4/este_video_no_existe.mp4";

    // Un vídeo de la lista. subtitulos es opcional (puede ser null).
    private static final class Video {
        final String titulo;
        final Uri uri;
        @Nullable final Uri subtitulos;

        Video(String titulo, Uri uri, @Nullable Uri subtitulos) {
            this.titulo = titulo;
            this.uri = uri;
            this.subtitulos = subtitulos;
        }

        // Segundo constructor: sin subtítulos (equivale a pasar null)
        Video(String titulo, Uri uri) {
            this(titulo, uri, null);
        }
    }

    private ActivityMainBinding binding;
    private ExoPlayer player = null;          // solo existe entre onStart y onStop

    // Se rellena en onCreate porque necesita getPackageName() (antes no existe)
    private List<Video> videos;

    // Estado que sobrevive al giro
    private int indice = 0;                     // vídeo actual
    private long posicion = 0L;                 // ms (en ExoPlayer las posiciones son long)
    private boolean reproducirAlPreparar = true; // equivale a "estaba en Play"

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        // ExoPlayer trabaja con URIs. Un archivo de res/raw se escribe así:
        // android.resource://<paquete>/<id del recurso>
        String paquete = getPackageName();
        videos = Arrays.asList(
                new Video(
                        "Vídeo local",
                        Uri.parse("android.resource://" + paquete + "/" + R.raw.video_prueba),
                        Uri.parse("android.resource://" + paquete + "/" + R.raw.subtitulos_es)
                ),
                // Los vídeos en red necesitan el permiso INTERNET en el manifiesto
                new Video("Vídeo en red", Uri.parse(URL_RED)),
                new Video("Vídeo en red (enlace roto)", Uri.parse(URL_ROTA))   // para probar errores
        );

        // Recuperar el estado tras girar la pantalla
        if (savedInstanceState != null) {
            indice = savedInstanceState.getInt(K_INDICE, 0);
            posicion = savedInstanceState.getLong(K_POSICION, 0L);
            reproducirAlPreparar = savedInstanceState.getBoolean(K_PLAY, true);
        }

        binding.btnSiguiente.setOnClickListener(v -> cambiarVideo(+1));
        binding.btnAnterior.setOnClickListener(v -> cambiarVideo(-1));
        binding.btnReintentar.setOnClickListener(v -> reintentar());
    }

    // Crear el player en onStart y liberarlo en onStop (patrón recomendado desde API 24)
    @Override
    protected void onStart() {
        super.onStart();
        iniciarPlayer();
    }

    @Override
    protected void onStop() {
        super.onStop();
        liberarPlayer();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        guardarEstado();                      // leer posición y play/pausa del player
        outState.putInt(K_INDICE, indice);
        outState.putLong(K_POSICION, posicion);
        outState.putBoolean(K_PLAY, reproducirAlPreparar);
    }

    // ------------------------------------------------------------------

    // Crea el ExoPlayer, le pide subtítulos en español y lo une a la vista PlayerView
    private void iniciarPlayer() {
        ExoPlayer exo = new ExoPlayer.Builder(this).build();
        // Preferimos subtítulos en español: así la pista VTT se activa sola
        // (buildUpon copia los parámetros actuales para modificar solo uno)
        exo.setTrackSelectionParameters(exo.getTrackSelectionParameters().buildUpon()
                .setPreferredTextLanguage("es")
                .build());
        exo.addListener(oyente);              // para recibir estados y errores
        binding.playerView.setPlayer(exo);    // conecta el player con la vista del XML
        player = exo;
        cargarVideo(posicion);
    }

    // Libera el ExoPlayer (decodificadores, red, memoria). Después ya no se puede usar.
    private void liberarPlayer() {
        guardarEstado();                      // antes de liberar, guardar por dónde iba
        if (player != null) {
            player.removeListener(oyente);
            player.release();                 // libera decodificadores y memoria
        }
        player = null;
        binding.playerView.setPlayer(null);
    }

    // Copia del player a las variables la posición y si estaba en Play (para el giro y onStop)
    private void guardarEstado() {
        if (player != null) {
            posicion = player.getCurrentPosition();
            // playWhenReady = "reproducir en cuanto esté listo" (Play/Pausa)
            reproducirAlPreparar = player.getPlayWhenReady();
        }
    }

    // Construye el MediaItem del vídeo y, si tiene, le añade los subtítulos
    private MediaItem crearMediaItem(Video video) {
        MediaItem.Builder builder = new MediaItem.Builder().setUri(video.uri);
        // Solo si subtitulos no es null
        if (video.subtitulos != null) {
            MediaItem.SubtitleConfiguration sub =
                    new MediaItem.SubtitleConfiguration.Builder(video.subtitulos)
                            .setMimeType(MimeTypes.TEXT_VTT)              // formato WebVTT
                            .setLanguage("es")                            // idioma de la pista
                            .setLabel("Español")                          // nombre visible en el menú
                            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)  // activada por defecto
                            .build();
            builder.setSubtitleConfigurations(Collections.singletonList(sub));
        }
        return builder.build();
    }

    // Carga el vídeo "indice" empezando en desdeMs
    private void cargarVideo(long desdeMs) {
        ExoPlayer exo = player;
        if (exo == null) return;
        Video video = videos.get(indice);
        binding.txtTitulo.setText((indice + 1) + "/" + videos.size() + " · " + video.titulo);
        ocultarError();
        Log.d(TAG, "Cargando [" + indice + "] " + video.titulo + " desde " + desdeMs + " ms");
        exo.setMediaItem(crearMediaItem(video), desdeMs);   // empieza en esa posición
        exo.setPlayWhenReady(reproducirAlPreparar);
        exo.prepare();                        // empieza a cargar (siempre asíncrono en ExoPlayer)
    }

    /** Lista circular de vídeos. */
    private void cambiarVideo(int paso) {
        // Misma fórmula que en E2: (i + paso + n) % n
        indice = (indice + paso + videos.size()) % videos.size();
        posicion = 0L;
        reproducirAlPreparar = true;
        cargarVideo(0L);
    }

    // Tras un error ExoPlayer vuelve a IDLE y no hace nada más:
    // hay que llamar otra vez a prepare() para reintentar.
    private void reintentar() {
        Log.d(TAG, "Reintentar");
        ocultarError();
        if (player != null) {
            player.setPlayWhenReady(true);
            player.prepare();   // vuelve a intentar el mismo MediaItem desde donde iba
        }
    }

    // ------------------------------------------------------------------
    // Listener: estados y errores
    // ------------------------------------------------------------------

    // Player.Listener tiene muchos métodos con implementación vacía por defecto (default):
    // solo sobrescribimos los que nos interesan.
    private final Player.Listener oyente = new Player.Listener() {

        // Se llama cada vez que cambia el estado: IDLE -> BUFFERING -> READY -> ENDED
        @Override
        public void onPlaybackStateChanged(int state) {
            String texto;
            switch (state) {
                case Player.STATE_IDLE: texto = "Detenido"; break;        // sin preparar o tras un error
                case Player.STATE_BUFFERING: texto = "Cargando…"; break;  // descargando/leyendo datos
                case Player.STATE_READY: texto = "Listo"; break;          // puede reproducir
                case Player.STATE_ENDED: texto = "Terminado"; break;      // llegó al final
                default: texto = "?";
            }
            Log.d(TAG, "Estado -> " + nombreEstado(state) + " (" + texto + ")");
            binding.txtEstado.setText("Estado: " + texto);
        }

        // Se llama cuando se conocen las pistas del vídeo (audio, vídeo, texto).
        // Lo usamos para comprobar en Logcat que los subtítulos se han cargado.
        @Override
        public void onTracksChanged(@NonNull Tracks tracks) {
            for (Tracks.Group grupo : tracks.getGroups()) {
                if (grupo.getType() == C.TRACK_TYPE_TEXT) {
                    Format f = grupo.getTrackFormat(0);
                    Log.d(TAG, "Pista de subtítulos " + f.language + " (" + f.sampleMimeType
                            + ") seleccionada=" + grupo.isSelected());
                }
            }
        }

        // Error de reproducción (sin red, 404, formato no compatible…)
        @Override
        public void onPlayerError(@NonNull PlaybackException error) {
            Log.e(TAG, "Error " + error.getErrorCodeName() + ": " + error.getMessage());
            binding.txtEstado.setText("Estado: Error");
            mostrarError(mensajeComprensible(error));
        }
    };

    // Traduce el código técnico del error a un mensaje que entienda el usuario.
    // Varios "case" seguidos comparten la misma respuesta.
    private String mensajeComprensible(PlaybackException e) {
        switch (e.errorCode) {
            case PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED:
            case PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT:
                return "No hay conexión a Internet. Comprueba el Wi-Fi o los datos y pulsa Reintentar.";
            // El enlace roto devuelve HTTP 404 -> ERROR_CODE_IO_BAD_HTTP_STATUS
            case PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS:
            case PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND:
                return "El vídeo no se encuentra en el servidor (enlace roto). Prueba otro vídeo.";
            case PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED:
            case PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED:
            case PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED:
                return "El formato del vídeo no es compatible con este dispositivo.";
            default:
                return "No se ha podido reproducir el vídeo (" + e.getErrorCodeName() + ").";
        }
    }

    // panelError está oculto (visibility="gone") en el XML; aquí lo mostramos
    private void mostrarError(String msg) {
        binding.txtError.setText(msg);
        binding.panelError.setVisibility(View.VISIBLE);
    }

    // GONE = oculto y sin ocupar espacio (INVISIBLE ocultaría pero dejaría el hueco)
    private void ocultarError() {
        binding.panelError.setVisibility(View.GONE);
    }

    // Nombre del estado para el Logcat
    private static String nombreEstado(int state) {
        switch (state) {
            case Player.STATE_IDLE: return "STATE_IDLE";
            case Player.STATE_BUFFERING: return "STATE_BUFFERING";
            case Player.STATE_READY: return "STATE_READY";
            case Player.STATE_ENDED: return "STATE_ENDED";
            default: return "?";
        }
    }
}
