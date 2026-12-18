# E5 · Editor de fotos con filtros y exportación

Proyecto Android (Java + XML/ViewBinding). Paquete `com.dam.ud3.e5`. **minSdk 29** (para usar `MediaStore` con `RELATIVE_PATH` sin pedir permisos).

## Niveles completados

| Nivel | Estado | Qué hace |
|---|---|---|
| Nivel 1 (5 p) | ✅ | **Selector de fotos del sistema** (`PickVisualMedia`, sin permisos). **Carga reducida**: primero `inJustDecodeBounds` para leer el tamaño, después `inSampleSize` (potencia de 2) para que el lado mayor quede **< 1080 px**; se escribe en Logcat. Interruptor de **escala de grises** (`ColorMatrix.setSaturation(0)`). |
| Nivel 2 (3 p) | ✅ | `SeekBar` de **brillo** (−100…+100) y **contraste** (0,00…2,00) con una `ColorMatrix`, y botón **Rotar 90°** (`Matrix.postRotate(90f)`). |
| Reto (2 p) | ✅ | **Comparativa KB y ms** de JPEG, PNG y WebP con la calidad elegida (0–100) y **guardado en la galería `Pictures/UD3`** con `MediaStore` (`RELATIVE_PATH` + `IS_PENDING`). |

Logcat al elegir una foto de 4000×3000:

```
D E5: Original 4000x3000 -> inSampleSize=4 -> decodificada 1000x750
```

Fórmula del filtro (para cada canal R, G, B): `nuevo = c · (valor − 128) + 128 + b`, donde `c` es el contraste y `b` el brillo.

## Captura

![E5](capturas/e5.png)

## Pregunta: tabla de tamaños y formato recomendado

Medido en el emulador (Pixel 9 Pro, API 37) con la foto ya editada de **750×1000 px** (gris, brillo +30, contraste 1,30, rotada):

| Calidad | JPEG | PNG | WebP (lossy) |
|---:|---|---|---|
| 100 | 189,0 KB · 14 ms | 259,8 KB · 78 ms | 77,0 KB · 130 ms |
| 80 | 41,5 KB · 4 ms | 259,8 KB · 74 ms | 21,3 KB · 47 ms |
| 50 | 24,3 KB · 5 ms | 259,8 KB · 73 ms | 13,9 KB · 43 ms |
| 10 | 10,0 KB · 6 ms | 259,8 KB · 76 ms | 7,2 KB · 40 ms |

Conclusiones:

- **PNG no cambia con la calidad**: es un formato **sin pérdida** y `compress()` ignora ese parámetro. Es el más grande y bastante lento.
- **JPEG** es con diferencia el **más rápido** de codificar y baja mucho de tamaño al bajar la calidad.
- **WebP** con pérdida da los **archivos más pequeños** (la mitad que JPEG a igual calidad) pero tarda más en comprimir.

**¿Qué formato usaría?**

- **Galería de fotos → JPEG (calidad 80–85)** o WebP. JPEG es compatible con todo, es rápido y a calidad 80 casi no se nota la pérdida. Si importa mucho el espacio (p. ej. subir a un servidor), WebP con pérdida ocupa aún menos.
- **Icono con transparencia → PNG** (o WebP sin pérdida). JPEG **no tiene canal alfa**, y un icono necesita bordes nítidos sin artefactos de compresión, así que hace falta un formato sin pérdida y con transparencia.

## Guardado en la galería

```
D E5: Guardada content://media/external_primary/images/media/38 como Pictures/UD3/ud3_20261216_095853.jpg
```

Se inserta en `MediaStore.Images` con `IS_PENDING = 1`, se escribe el `Bitmap` en el `OutputStream` y se pone `IS_PENDING = 0` para que aparezca en la galería. En Android 10+ no hace falta ningún permiso para añadir imágenes propias.
