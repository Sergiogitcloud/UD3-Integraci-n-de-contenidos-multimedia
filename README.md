# UD3 · Integración de contenidos multimedia — Trabajos de aula E1–E5

Módulo 0489 PMDM · DAM 2.º · RA3. Cada carpeta es un proyecto Android Studio independiente (Java, AGP 9.0.1, compileSdk/targetSdk 36) con su propio `README.md`, captura y respuestas.

| Ejercicio | Qué es | Nivel 1 | Nivel 2 | Reto |
|---|---|:-:|:-:|:-:|
| [E1](E1/README.md) | Botonera de sonidos (SoundPool + MediaPlayer) | ✅ | ✅ | ✅ |
| [E2](E2/README.md) | Lista de reproducción que no se rompe con errores | ✅ | ✅ | ✅ |
| [E3](E3/README.md) | Reproductor de vídeo con subtítulos (Media3) | ✅ | ✅ | ✅ |
| [E4](E4/README.md) | Grabadora de notas de voz (MediaRecorder) | ✅ | ✅ | ✅ |
| [E5](E5/README.md) | Editor de fotos con filtros y exportación | ✅ | ✅ | ✅ |

## Cómo abrir y ejecutar

1. Android Studio → **Open** → carpeta `UD3/E1` (o la que toque).
2. Esperar al *Gradle sync* y ejecutar en el emulador (▶).
3. Desde terminal: `gradlew.bat assembleDebug` dentro de cada carpeta.

Notas:
- `gradle.properties` incluye `android.overridePathCheck=true` porque la carpeta de trabajo tiene una tilde ("Práctica") y AGP no compila en Windows con rutas no ASCII si no se activa.
- `local.properties` apunta al SDK de este equipo; no se sube a Git (está en `.gitignore`) y Android Studio lo regenera.
- Los recursos multimedia (efectos, pistas, vídeo, subtítulos) son propios, generados con ffmpeg, porque los proyectos demo P1–P5 no estaban disponibles en local.
