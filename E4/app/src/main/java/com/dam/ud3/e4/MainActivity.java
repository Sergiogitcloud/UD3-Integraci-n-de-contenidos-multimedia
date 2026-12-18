package com.dam.ud3.e4;

// Manifest.permission.RECORD_AUDIO
import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.MediaPlayer;
// MediaRecorder: graba audio del micrófono a un archivo
import android.media.MediaRecorder;
import android.net.Uri;
// Build.VERSION: para saber la versión de Android del móvil
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
// SystemClock.elapsedRealtime(): reloj que no cambia aunque se cambie la hora del móvil
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.widget.Toast;

// API moderna para pedir permisos y recibir la respuesta
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.dam.ud3.e4.databinding.ActivityMainBinding;
import com.google.android.material.snackbar.Snackbar;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * E4 · Grabadora de notas de voz.
 *
 * - Nivel 1: RECORD_AUDIO en el manifiesto y pedido al pulsar «Grabar»;
 *            si ya se denegó antes se explica para qué sirve; si se deniega, la app sigue.
 * - Nivel 2: graba en nota_AAAAMMDD_HHMMSS.m4a (MPEG_4 + AAC), muestra nombre y KB
 *            y permite escuchar la última nota.
 * - Reto: cronómetro, medidor de nivel cada 100 ms, descarta grabaciones < 1 s
 *         y para la grabación si la app pasa a segundo plano.
 *
 * CÓMO FUNCIONA:
 *   1. onCreate -> conecta botones y busca en la carpeta la última nota .m4a que ya existiera.
 *   2. Pulsar Grabar -> comprobarPermisoYGrabar():
 *        concedido        -> empezarGrabacion()
 *        denegado antes   -> diálogo explicando por qué (rationale) y se vuelve a pedir
 *        primera vez      -> se pide con pedirPermiso.launch()
 *   3. empezarGrabacion() -> configura MediaRecorder (fuente, formato, codificador, archivo),
 *                            prepare() + start() y arranca el "tick" cada 100 ms.
 *   4. Pulsar Parar (o onStop) -> detenerGrabacion(): stop() + release(); si dura < 1 s se borra.
 *   5. Escuchar -> MediaPlayer sobre el archivo guardado.
 *
 * ¿Por qué pedir el permiso en tiempo de ejecución?
 *   RECORD_AUDIO es un permiso "peligroso": desde Android 6 no basta con el manifiesto,
 *   el usuario tiene que aceptarlo mientras usa la app (y puede negarlo).
 */
public class MainActivity extends AppCompatActivity {

    private static final String TAG = "E4";
    private static final long INTERVALO_MS = 100L;          // cada cuánto se actualiza el medidor
    private static final long DURACION_MINIMA_MS = 1000L;   // grabaciones más cortas se borran

    private ActivityMainBinding binding;

    private MediaRecorder recorder = null;    // != null mientras se graba
    private MediaPlayer reproductor = null;   // para escuchar la última nota
    private File archivoActual = null;        // archivo que se está grabando
    private File ultimaNota = null;           // última nota guardada
    private long inicioGrabacion = 0L;        // momento en que empezó a grabar (ms)

    private final Handler handler = new Handler(Looper.getMainLooper());

    /** Cada 100 ms: cronómetro + nivel de entrada. */
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            // Si ya no se graba, sale y deja de programarse
            MediaRecorder rec = recorder;
            if (rec == null) return;
            long transcurrido = SystemClock.elapsedRealtime() - inicioGrabacion;
            binding.txtCronometro.setText(formatearCrono(transcurrido));

            // getMaxAmplitude(): pico desde la última llamada, 0..32767
            int amp = rec.getMaxAmplitude();
            int nivel = amplitudAPorcentaje(amp);
            binding.barraNivel.setProgress(nivel);
            binding.txtNivel.setText("Nivel: " + nivel + " %");

            handler.postDelayed(this, INTERVALO_MS);   // volver a ejecutarse en 100 ms
        }
    };

    // ------------------------------------------------------------------
    // Nivel 1: permiso en tiempo de ejecución
    // ------------------------------------------------------------------

    // Se registra al crear la Activity y se lanza más tarde con pedirPermiso.launch(...).
    // La lambda recibe la respuesta del usuario: concedido = true / false.
    private final ActivityResultLauncher<String> pedirPermiso =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), concedido -> {
                if (concedido) {
                    empezarGrabacion();
                } else if (!shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
                    // Denegado con «No volver a preguntar» (o 2.ª denegación): solo desde Ajustes
                    binding.txtEstado.setText("Permiso de micrófono denegado permanentemente.");
                    // Snackbar = aviso en la parte inferior con un botón de acción
                    Snackbar.make(binding.getRoot(), "Activa el micrófono en Ajustes para grabar", Snackbar.LENGTH_LONG)
                            .setAction("Ajustes", v -> abrirAjustesApp())
                            .show();
                } else {
                    // Denegado esta vez, pero se podrá volver a preguntar. La app NO se cierra.
                    binding.txtEstado.setText("Sin permiso de micrófono no se puede grabar.");
                    Toast.makeText(this, "Permiso denegado: no se graba", Toast.LENGTH_SHORT).show();
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        // El mismo botón graba o para según si hay grabación en curso
        binding.btnGrabar.setOnClickListener(v -> {
            if (recorder != null) detenerGrabacion();
            else comprobarPermisoYGrabar();
        });
        binding.btnEscuchar.setOnClickListener(v -> escucharUltima());

        // Al abrir, mostramos la última nota que ya existiera
        // (los .m4a de la carpeta, quedándonos con el modificado más recientemente)
        File[] notas = carpetaNotas().listFiles(f -> f.getName().endsWith(".m4a"));
        if (notas != null) {
            for (File f : notas) {
                if (ultimaNota == null || f.lastModified() > ultimaNota.lastModified()) ultimaNota = f;
            }
        }
        mostrarUltima();
    }

    // Decide qué hacer con el permiso del micrófono antes de grabar (3 casos)
    private void comprobarPermisoYGrabar() {
        String permiso = Manifest.permission.RECORD_AUDIO;
        if (ContextCompat.checkSelfPermission(this, permiso) == PackageManager.PERMISSION_GRANTED) {
            // 1) Ya concedido -> grabar directamente
            empezarGrabacion();
        } else if (shouldShowRequestPermissionRationale(permiso)) {
            // 2) Se denegó antes: explicamos para qué lo queremos y volvemos a pedirlo
            new AlertDialog.Builder(this)
                    .setTitle("Necesito el micrófono")
                    .setMessage(
                            "Esta app graba notas de voz, así que necesita acceder al micrófono. "
                                    + "Solo graba mientras pulsas «Grabar» y los audios se quedan en el móvil."
                    )
                    .setPositiveButton("Continuar", (dialogo, boton) -> pedirPermiso.launch(permiso))
                    .setNegativeButton("Ahora no", null)   // null = solo cerrar el diálogo
                    .show();
        } else {
            // 3) Primera vez -> pedirlo
            pedirPermiso.launch(permiso);
        }
    }

    // Abre la pantalla de Ajustes de ESTA app (para activar el permiso a mano)
    private void abrirAjustesApp() {
        startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", getPackageName(), null)));
    }

    // ------------------------------------------------------------------
    // Nivel 2: grabar / parar / escuchar
    // ------------------------------------------------------------------

    /** /sdcard/Android/data/com.dam.ud3.e4/files/Music  (no necesita permisos extra) */
    // Si el almacenamiento externo no está disponible se usa la memoria interna (getFilesDir)
    private File carpetaNotas() {
        File dir = getExternalFilesDir(Environment.DIRECTORY_MUSIC);
        return dir != null ? dir : getFilesDir();
    }

    /**
     * Configura el MediaRecorder y empieza a grabar en un archivo nuevo.
     * @SuppressWarnings("deprecation") quita el aviso del constructor antiguo MediaRecorder(),
     * que solo se usa en móviles con Android anterior al 12.
     */
    @SuppressWarnings("deprecation")
    private void empezarGrabacion() {
        pararReproduccion();                  // no grabar mientras suena otra nota
        // Nombre único con la fecha y la hora: nota_20261216_095527.m4a
        String marca = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        File archivo = new File(carpetaNotas(), "nota_" + marca + ".m4a");

        // Desde Android 12 (S) el constructor recibe el Context; el antiguo está obsoleto
        MediaRecorder rec = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                ? new MediaRecorder(this)
                : new MediaRecorder();

        try {
            // ¡El orden importa! fuente -> formato -> codificador -> archivo -> prepare -> start
            // (si se cambia, lanza IllegalStateException)
            rec.setAudioSource(MediaRecorder.AudioSource.MIC);        // de dónde: micrófono
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);   // contenedor .m4a
            rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);      // compresión AAC
            rec.setAudioSamplingRate(44100);                          // 44,1 kHz (calidad CD)
            rec.setAudioEncodingBitRate(128_000);                     // 128 kbps
            rec.setOutputFile(archivo.getAbsolutePath());
            rec.prepare();
            rec.start();
        } catch (Exception e) {
            // Si algo falla: liberar, borrar el archivo vacío y seguir sin cerrar la app
            Log.e(TAG, "No se pudo iniciar la grabación", e);
            rec.release();
            archivo.delete();
            binding.txtEstado.setText("No se pudo iniciar la grabación: " + e.getMessage());
            return;
        }

        recorder = rec;
        archivoActual = archivo;
        inicioGrabacion = SystemClock.elapsedRealtime();   // para el cronómetro y la duración
        Log.d(TAG, "Grabando en " + archivo.getAbsolutePath());

        binding.btnGrabar.setText("⏹  Parar");
        binding.btnEscuchar.setEnabled(false);             // no escuchar mientras se graba
        binding.txtEstado.setText("Grabando " + archivo.getName() + "…");
        handler.post(tick);                                // arranca cronómetro y medidor
    }

    // Para la grabación, libera el micrófono y decide si la nota se guarda o se descarta
    private void detenerGrabacion() {
        MediaRecorder rec = recorder;
        if (rec == null) return;
        File archivo = archivoActual;
        long duracion = SystemClock.elapsedRealtime() - inicioGrabacion;
        handler.removeCallbacks(tick);        // parar cronómetro y medidor

        boolean valida = true;
        try {
            rec.stop();
        } catch (RuntimeException e) {
            // stop() lanza excepción si no llegó a grabar datos (p. ej. se paró al instante)
            Log.w(TAG, "stop() falló: grabación vacía", e);
            valida = false;
        } finally {
            // finally se ejecuta SIEMPRE: el micrófono queda libre pase lo que pase
            rec.release();
            recorder = null;
            archivoActual = null;
        }

        // Reto: menos de 1 s -> se descarta
        if (!valida || duracion < DURACION_MINIMA_MS || archivo == null) {
            if (archivo != null) archivo.delete();
            binding.txtEstado.setText("Grabación demasiado corta (< 1 s): descartada.");
            Toast.makeText(this, "Grabación de menos de 1 s descartada", Toast.LENGTH_SHORT).show();
        } else {
            ultimaNota = archivo;
            binding.txtEstado.setText("Guardada en: " + archivo.getAbsolutePath());
            Log.d(TAG, "Guardada " + archivo.getAbsolutePath() + " (" + archivo.length()
                    + " bytes, " + duracion + " ms)");
        }

        // Dejar la interfaz como al principio
        binding.btnGrabar.setText("🎙  Grabar");
        binding.txtCronometro.setText(formatearCrono(0));
        binding.barraNivel.setProgress(0);
        binding.txtNivel.setText("Nivel: 0 %");
        mostrarUltima();
    }

    // Muestra nombre y tamaño de la última nota y activa o no el botón Escuchar
    private void mostrarUltima() {
        File nota = ultimaNota;
        if (nota == null || !nota.exists()) {
            binding.txtUltima.setText("Aún no hay notas");
            binding.btnEscuchar.setEnabled(false);
            return;
        }
        double kb = nota.length() / 1024.0;   // length() da bytes; /1024.0 -> KB con decimales
        binding.txtUltima.setText(String.format(Locale.US, "Última: %s · %.1f KB", nota.getName(), kb));
        binding.btnEscuchar.setEnabled(recorder == null);   // desactivado mientras se graba
    }

    // Reproduce la última nota guardada con un MediaPlayer nuevo
    private void escucharUltima() {
        File nota = ultimaNota;
        if (nota == null) return;
        pararReproduccion();                  // por si ya estaba sonando
        try {
            MediaPlayer mp = new MediaPlayer();
            reproductor = mp;
            mp.setDataSource(nota.getAbsolutePath());
            mp.setOnCompletionListener(p -> {
                binding.txtEstado.setText("Reproducción terminada");
                pararReproduccion();
            });
            mp.prepare();                     // síncrono: archivo local pequeño, tarda muy poco
            mp.start();
            binding.txtEstado.setText("Reproduciendo " + nota.getName());
        } catch (Exception e) {
            Log.e(TAG, "No se pudo reproducir", e);
            binding.txtEstado.setText("No se pudo reproducir la nota");
            pararReproduccion();
        }
    }

    private void pararReproduccion() {
        if (reproductor != null) reproductor.release();
        reproductor = null;
    }

    // ------------------------------------------------------------------
    // Reto: parar al pasar a segundo plano
    // ------------------------------------------------------------------

    // onStop: la app deja de verse (Inicio, otra app…). No dejamos el micro abierto.
    @Override
    protected void onStop() {
        super.onStop();
        if (recorder != null) {
            Log.d(TAG, "onStop: la app pasa a segundo plano -> paro la grabación");
            detenerGrabacion();               // se guarda lo grabado hasta ahora
        }
        pararReproduccion();
    }

    // ------------------------------------------------------------------

    // 83450 ms -> "01:23.4"
    private static String formatearCrono(long ms) {
        long decimas = (ms / 100) % 10;       // décimas de segundo (0..9)
        long seg = (ms / 1000) % 60;          // segundos (0..59)
        long min = ms / 60_000;               // minutos
        return String.format(Locale.US, "%02d:%02d.%d", min, seg, decimas);
    }

    /** Pasa la amplitud (0..32767) a 0..100 en escala de decibelios (-60 dB .. 0 dB). */
    // El oído percibe el volumen de forma logarítmica: con escala lineal la voz
    // normal apenas movería la barra.
    private static int amplitudAPorcentaje(int amp) {
        if (amp <= 0) return 0;               // log10(0) sería -infinito
        double db = 20 * Math.log10(amp / 32767.0);   // -90..0
        // -60 dB -> 0 %, -30 dB -> 50 %, 0 dB -> 100 %; se recorta lo que se salga de 0..100
        int porcentaje = (int) (((db + 60) / 60) * 100);
        return Math.max(0, Math.min(100, porcentaje));
    }
}
