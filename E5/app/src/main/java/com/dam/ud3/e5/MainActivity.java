package com.dam.ud3.e5;

// ContentValues: "fila" de datos para insertar en MediaStore (como un INSERT)
import android.content.ContentValues;
// --- Gráficos ---
import android.graphics.Bitmap;                 // imagen en memoria (matriz de píxeles)
import android.graphics.BitmapFactory;          // decodifica archivos (jpg, png…) a Bitmap
import android.graphics.Canvas;                 // "lienzo" para dibujar sobre un Bitmap
import android.graphics.ColorMatrix;            // matriz 4x5 que transforma colores
import android.graphics.ColorMatrixColorFilter; // filtro que aplica una ColorMatrix al dibujar
import android.graphics.Matrix;                 // matriz de geometría (rotar, escalar…)
import android.graphics.Paint;                  // "pincel": cómo se dibuja (con qué filtro)
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.SystemClock;
// MediaStore: base de datos del sistema con las fotos/vídeos/audios compartidos
import android.provider.MediaStore;
import android.util.Log;
import android.widget.SeekBar;
import android.widget.Toast;

// Selector de fotos del sistema (Photo Picker)
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;

import com.dam.ud3.e5.databinding.ActivityMainBinding;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
// Hilos: hacer trabajo pesado fuera del hilo principal
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * E5 · Editor de fotos con filtros y exportación.
 *
 * - Nivel 1: Photo Picker del sistema, carga reducida (lado mayor < 1080 px, inSampleSize en
 *            Logcat) e interruptor de escala de grises.
 * - Nivel 2: SeekBar de brillo y contraste, botón rotar 90°.
 * - Reto: comparar KB y ms de JPEG / PNG / WebP según la calidad y guardar en
 *         Pictures/UD3 con MediaStore.
 *
 * CÓMO FUNCIONA:
 *   1. Elegir foto -> Photo Picker del sistema devuelve una URI (sin pedir permisos).
 *   2. cargarFoto(uri) -> lee el tamaño, calcula inSampleSize y decodifica reducida
 *                         -> se guarda en "base" (foto sin filtros).
 *   3. Cada cambio de gris / brillo / contraste -> aplicarFiltros(): crea "editada"
 *      dibujando "base" con un Paint que lleva una ColorMatrix.
 *   4. Rotar -> se rota "base" 90° con una Matrix y se vuelven a aplicar los filtros.
 *   5. Comparar -> comprime "editada" en JPEG/PNG/WebP en un hilo de fondo y mide KB y ms.
 *   6. Guardar  -> inserta una fila en MediaStore (Pictures/UD3) y escribe la imagen.
 *
 * Idea clave: los filtros SIEMPRE se calculan desde "base". Si se aplicaran sobre la
 * imagen ya filtrada, cada movimiento de la SeekBar acumularía el efecto.
 */
public class MainActivity extends AppCompatActivity {

    private static final String TAG = "E5";
    private static final int LADO_MAX = 1080;   // el lado mayor debe quedar por debajo
    // Claves del Bundle
    private static final String K_URI = "uri";
    private static final String K_GIROS = "giros";

    private ActivityMainBinding binding;

    private Uri uriFoto = null;          // foto elegida (se guarda al girar)
    // Dos bitmaps: los filtros SIEMPRE se aplican sobre "base", así no se acumulan
    private Bitmap base = null;          // foto reducida y rotada, SIN filtros
    private Bitmap editada = null;       // resultado con filtros (lo que se ve y se exporta)
    private int giros = 0;               // nº de giros de 90° (0..3)

    // Un hilo de fondo para la compresión (se apaga en onDestroy)
    private final ExecutorService hiloFondo = Executors.newSingleThreadExecutor();

    // Nivel 1: selector de fotos del sistema (no necesita permisos)
    // La app solo recibe la URI de la foto que el usuario elige; null si cancela.
    private final ActivityResultLauncher<PickVisualMediaRequest> selectorFotos =
            registerForActivityResult(new ActivityResultContracts.PickVisualMedia(), uri -> {
                if (uri != null) {
                    uriFoto = uri;
                    giros = 0;                // foto nueva: sin rotaciones
                    cargarFoto(uri);
                } else {
                    Toast.makeText(this, "No se eligió ninguna foto", Toast.LENGTH_SHORT).show();
                }
            });

    @Override
    @SuppressWarnings("deprecation")
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        // Abrir el selector mostrando solo imágenes
        binding.btnElegir.setOnClickListener(v ->
                selectorFotos.launch(new PickVisualMediaRequest.Builder()
                        .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                        .build())
        );
        // Cualquier cambio en los controles vuelve a aplicar todos los filtros
        binding.switchGris.setOnCheckedChangeListener((boton, activado) -> aplicarFiltros());
        binding.seekBrillo.setOnSeekBarChangeListener(oyenteFiltros);
        binding.seekContraste.setOnSeekBarChangeListener(oyenteFiltros);
        binding.btnRotar.setOnClickListener(v -> rotar());

        binding.seekCalidad.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                binding.txtCalidad.setText("Calidad: " + calidad());
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });
        binding.btnComparar.setOnClickListener(v -> compararFormatos());
        binding.btnGuardar.setOnClickListener(v -> guardarEnGaleria());

        // Al girar la pantalla volvemos a cargar la misma foto con los mismos giros
        // (el Bitmap es demasiado grande para guardarlo en el Bundle; la URI no)
        if (savedInstanceState != null) {
            giros = savedInstanceState.getInt(K_GIROS, 0);
            Uri uri = savedInstanceState.getParcelable(K_URI);
            if (uri != null) {
                uriFoto = uri;
                cargarFoto(uri);
            }
        }
        actualizarTextos();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putParcelable(K_URI, uriFoto);   // Uri es Parcelable: se puede guardar
        outState.putInt(K_GIROS, giros);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        hiloFondo.shutdownNow();                  // no dejar hilos vivos al cerrar la Activity
    }

    // ------------------------------------------------------------------
    // Nivel 1: carga reducida
    // ------------------------------------------------------------------

    // Una foto de 4000x3000 ocuparía 4000*3000*4 bytes = 48 MB en memoria.
    // Por eso se carga reducida en dos pasadas.
    private void cargarFoto(Uri uri) {
        try {
            // 1.ª pasada: solo leer el tamaño, sin reservar memoria para los píxeles
            BitmapFactory.Options opciones = new BitmapFactory.Options();
            opciones.inJustDecodeBounds = true;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                BitmapFactory.decodeStream(in, null, opciones);
            }
            int anchoOrig = opciones.outWidth;
            int altoOrig = opciones.outHeight;

            // 2.ª pasada: decodificar reduciendo con inSampleSize (potencia de 2)
            // inSampleSize = 4 -> toma 1 de cada 4 píxeles en cada eje (4000x3000 -> 1000x750)
            int muestra = calcularInSampleSize(anchoOrig, altoOrig, LADO_MAX);
            opciones.inJustDecodeBounds = false;
            opciones.inSampleSize = muestra;
            // Hay que abrir el stream otra vez: la 1.ª lectura ya lo consumió
            Bitmap bmp;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                bmp = BitmapFactory.decodeStream(in, null, opciones);
            }
            if (bmp == null) throw new IllegalStateException("No se pudo decodificar");

            Log.d(TAG, "Original " + anchoOrig + "x" + altoOrig + " -> inSampleSize=" + muestra
                    + " -> decodificada " + bmp.getWidth() + "x" + bmp.getHeight());

            // inSampleSize solo divide por potencias de 2; si aún pasa de 1079 px, ajuste fino
            int mayor = Math.max(bmp.getWidth(), bmp.getHeight());
            if (mayor >= LADO_MAX) {
                float escala = (float) (LADO_MAX - 1) / mayor;
                // true = suavizar al reducir (mejor calidad)
                bmp = Bitmap.createScaledBitmap(
                        bmp, (int) (bmp.getWidth() * escala), (int) (bmp.getHeight() * escala), true);
                Log.d(TAG, "Ajuste fino a " + bmp.getWidth() + "x" + bmp.getHeight());
            }

            // Volver a aplicar las rotaciones que hubiera (p. ej. tras girar la pantalla)
            for (int i = 0; i < giros; i++) bmp = rotarBitmap(bmp);
            base = bmp;
            binding.txtInfo.setText("Original " + anchoOrig + "×" + altoOrig + " · inSampleSize=" + muestra
                    + " · cargada " + bmp.getWidth() + "×" + bmp.getHeight());
            aplicarFiltros();
        } catch (Exception e) {
            Log.e(TAG, "Error cargando la foto", e);
            Toast.makeText(this, "No se pudo abrir la foto", Toast.LENGTH_LONG).show();
        }
    }

    /** Mayor potencia de 2 tal que el lado mayor quede por debajo de ladoMax. */
    // Ejemplo con 4000 px: 4000/1 >= 1080, 4000/2 >= 1080, 4000/4 = 1000 < 1080 -> devuelve 4
    private static int calcularInSampleSize(int ancho, int alto, int ladoMax) {
        int muestra = 1;
        int mayor = Math.max(ancho, alto);
        while (mayor / muestra >= ladoMax) muestra *= 2;
        return muestra;
    }

    // ------------------------------------------------------------------
    // Niveles 1 y 2: filtros con ColorMatrix + rotación
    // ------------------------------------------------------------------

    // Mismo listener para brillo y contraste: al mover cualquiera, se recalcula todo
    private final SeekBar.OnSeekBarChangeListener oyenteFiltros = new SeekBar.OnSeekBarChangeListener() {
        @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) { aplicarFiltros(); }
        @Override public void onStartTrackingTouch(SeekBar sb) {}
        @Override public void onStopTrackingTouch(SeekBar sb) {}
    };

    // Los SeekBar van de 0 a 200 con 100 en el centro (sin cambio)
    private float brillo() { return binding.seekBrillo.getProgress() - 100f; }        // -100..+100
    private float contraste() { return binding.seekContraste.getProgress() / 100f; }  // 0.00..2.00
    private int calidad() { return Math.max(binding.seekCalidad.getProgress(), 1); }  // 1..100

    // Calcula la imagen "editada" a partir de "base" con los valores actuales de los controles
    private void aplicarFiltros() {
        actualizarTextos();
        Bitmap origen = base;
        if (origen == null) return;           // sin foto, solo se actualizan los textos

        // ColorMatrix: 4 filas (R, G, B, A) x 5 columnas.
        // Cada fila calcula un canal: R' = a*R + b*G + c*B + d*A + e
        ColorMatrix matriz = new ColorMatrix();   // empieza como identidad (no cambia nada)
        // Escala de grises: saturación 0 (mezcla los canales -> R = G = B)
        if (binding.switchGris.isChecked()) matriz.setSaturation(0f);

        // Contraste c y brillo b:  nuevo = c * (valor - 128) + 128 + b
        // Desarrollado: nuevo = c * valor + [(1 - c) * 128 + b]  ->  "c" en la diagonal
        // y "t" en la 5.ª columna (lo que se suma)
        float c = contraste();
        float t = (1 - c) * 128f + brillo();
        ColorMatrix contrasteBrillo = new ColorMatrix(new float[]{
                c, 0f, 0f, 0f, t,    // R
                0f, c, 0f, 0f, t,    // G
                0f, 0f, c, 0f, t,    // B
                0f, 0f, 0f, 1f, 0f   // A (transparencia, no se toca)
        });
        // Combina: primero el gris, después contraste y brillo
        matriz.postConcat(contrasteBrillo);

        // Bitmap vacío del mismo tamaño + Canvas que pinta en él + Paint con el filtro.
        // Al dibujar la base con ese Paint, cada píxel pasa por la matriz.
        Bitmap resultado = Bitmap.createBitmap(origen.getWidth(), origen.getHeight(), Bitmap.Config.ARGB_8888);
        Paint paint = new Paint();
        paint.setColorFilter(new ColorMatrixColorFilter(matriz));
        new Canvas(resultado).drawBitmap(origen, 0f, 0f, paint);

        editada = resultado;
        binding.imgFoto.setImageBitmap(resultado);
    }

    private void rotar() {
        Bitmap b = base;
        if (b == null) return;
        base = rotarBitmap(b);                // se rota la base (sin filtros)…
        giros = (giros + 1) % 4;              // 4 giros = 360° -> vuelve a 0
        aplicarFiltros();                     // …y se vuelven a aplicar los filtros
    }

    // Matrix (geometría), no confundir con ColorMatrix (colores)
    private static Bitmap rotarBitmap(Bitmap b) {
        Matrix m = new Matrix();
        m.postRotate(90f);
        // createBitmap(origen, x, y, ancho, alto, matriz, filtrar) -> bitmap nuevo rotado
        return Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
    }

    private void actualizarTextos() {
        binding.txtBrillo.setText("Brillo: " + (int) brillo());
        binding.txtContraste.setText(String.format(Locale.US, "Contraste: %.2f", contraste()));
        binding.txtCalidad.setText("Calidad: " + calidad());
    }

    // ------------------------------------------------------------------
    // Reto: comparar formatos y guardar con MediaStore
    // ------------------------------------------------------------------

    // Enum con atributos: agrupa todo lo de cada formato en un solo sitio
    private enum Formato {
        JPEG("JPEG", "jpg", "image/jpeg"),
        PNG("PNG", "png", "image/png"),
        WEBP("WebP", "webp", "image/webp");

        final String nombre;
        final String ext;
        final String mime;

        Formato(String nombre, String ext, String mime) {
            this.nombre = nombre;
            this.ext = ext;
            this.mime = mime;
        }

        // Formato de compresión de Android que corresponde a cada valor
        @SuppressWarnings("deprecation")
        Bitmap.CompressFormat compressFormat() {
            switch (this) {
                case JPEG: return Bitmap.CompressFormat.JPEG;
                case PNG: return Bitmap.CompressFormat.PNG;
                default:
                    // Desde Android 11 (R) "WEBP" está obsoleto: hay que elegir LOSSY o LOSSLESS
                    return Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                            ? Bitmap.CompressFormat.WEBP_LOSSY
                            : Bitmap.CompressFormat.WEBP;
            }
        }
    }

    // Una fila de la tabla comparativa: formato, tamaño (KB) y tiempo (ms)
    private static final class Fila {
        final Formato formato;
        final double kb;
        final double ms;

        Fila(Formato formato, double kb, double ms) {
            this.formato = formato;
            this.kb = kb;
            this.ms = ms;
        }
    }

    /**
     * Comprime la foto editada en los 3 formatos y muestra una tabla con tamaño y tiempo.
     * Regla de Android: el trabajo pesado va en un hilo de fondo, pero la interfaz
     * SOLO se puede tocar desde el hilo principal (por eso runOnUiThread al final).
     */
    private void compararFormatos() {
        // Si no hay foto, avisa y sale
        final Bitmap bmp = editada;
        if (bmp == null) {
            avisarSinFoto();
            return;
        }
        final int q = calidad();
        binding.txtTabla.setText("Comprimiendo…");
        // La compresión (sobre todo PNG) tarda: la hacemos fuera del hilo principal
        hiloFondo.execute(() -> {
            // Este bloque se ejecuta en un hilo de fondo: aquí NO se puede tocar la interfaz
            List<Fila> filas = new ArrayList<>();
            for (Formato f : Formato.values()) {
                // Comprimimos en memoria (sin crear archivo) solo para medir
                ByteArrayOutputStream salida = new ByteArrayOutputStream();
                long t0 = SystemClock.elapsedRealtimeNanos();
                bmp.compress(f.compressFormat(), q, salida);
                double ms = (SystemClock.elapsedRealtimeNanos() - t0) / 1_000_000.0;   // ns -> ms
                filas.add(new Fila(f, salida.size() / 1024.0, ms));                     // bytes -> KB
            }

            // Construir la tabla de texto (fuente monospace en el XML para que se alinee)
            StringBuilder sb = new StringBuilder();
            sb.append("Imagen ").append(bmp.getWidth()).append("×").append(bmp.getHeight())
                    .append(" · calidad ").append(q).append("\n");
            sb.append(String.format(Locale.US, "%-6s %10s %9s\n", "Formato", "Tamaño", "Tiempo"));
            for (Fila fila : filas) {
                sb.append(String.format(Locale.US, "%-6s %7.1f KB %6.0f ms\n", fila.formato.nombre, fila.kb, fila.ms));
                Log.d(TAG, String.format(Locale.US, "Comparativa q=%d %s: %.1f KB en %.0f ms",
                        q, fila.formato.nombre, fila.kb, fila.ms));
            }
            sb.append("(PNG es sin pérdida: ignora la calidad)");
            String tabla = sb.toString();

            // Volver al hilo principal para escribir en pantalla
            runOnUiThread(() -> {
                if (!isDestroyed()) binding.txtTabla.setText(tabla);
            });
        });
    }

    // Formato marcado en el RadioGroup (JPEG por defecto)
    private Formato formatoElegido() {
        int id = binding.grupoFormato.getCheckedRadioButtonId();
        if (id == binding.rbPng.getId()) return Formato.PNG;
        if (id == binding.rbWebp.getId()) return Formato.WEBP;
        return Formato.JPEG;
    }

    // Guarda la foto editada en la galería, carpeta Pictures/UD3.
    // Desde Android 10 (minSdk 29) no hace falta ningún permiso para esto.
    private void guardarEnGaleria() {
        Bitmap bmp = editada;
        if (bmp == null) {
            avisarSinFoto();
            return;
        }
        Formato f = formatoElegido();
        int q = calidad();
        String nombre = "ud3_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + "." + f.ext;

        // 1) Datos de la nueva fila de MediaStore
        ContentValues valores = new ContentValues();
        valores.put(MediaStore.Images.Media.DISPLAY_NAME, nombre);
        valores.put(MediaStore.Images.Media.MIME_TYPE, f.mime);
        valores.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/UD3");
        valores.put(MediaStore.Images.Media.IS_PENDING, 1);   // oculto hasta que termine de escribirse

        // 2) Insertar en la colección de imágenes -> devuelve la URI del nuevo archivo
        Uri coleccion = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        Uri uri = getContentResolver().insert(coleccion, valores);
        if (uri == null) {
            Toast.makeText(this, "No se pudo crear el archivo", Toast.LENGTH_LONG).show();
            return;
        }
        try {
            // 3) Escribir la imagen comprimida directamente en el archivo
            try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                if (out != null) bmp.compress(f.compressFormat(), q, out);
            }
            // 4) Quitar IS_PENDING para que aparezca en la galería
            valores.clear();
            valores.put(MediaStore.Images.Media.IS_PENDING, 0);       // ya visible en la galería
            getContentResolver().update(uri, valores, null, null);
            Log.d(TAG, "Guardada " + uri + " como Pictures/UD3/" + nombre);
            Toast.makeText(this, "Guardada en Pictures/UD3/" + nombre, Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            // Si falla, borramos la entrada a medio crear
            Log.e(TAG, "Error guardando", e);
            getContentResolver().delete(uri, null, null);
            Toast.makeText(this, "Error al guardar: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void avisarSinFoto() {
        Toast.makeText(this, "Primero elige una foto", Toast.LENGTH_SHORT).show();
    }
}
