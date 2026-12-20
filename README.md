# Remedy-beta (Project Deathwish · Remedy)

Reproductor de música local para Android construido en **Kotlin** y **Jetpack Compose**, enfocado en reproducción sin conexión, interfaz con shaders de cristal (**Liquid Glass** y **Frost**), letras sincronizadas palabra por palabra, ecualización DSP de 10 bandas y mezclas automáticas con dos decks (`MasterDjEngine`) apoyadas en modelos locales de **ONNX Runtime**.

- **Paquete:** `com.projectdeathwish.remedy`
- **Versión:** `1.0-beta` (`versionCode = 1`)
- **SDK:** `minSdk = 26` · `targetSdk = 36` · `compileSdk = 37` (minor 1)
- **Toolchain:** AGP `9.3.1` · Kotlin `2.4.20` · Java `21` · Compose BOM `2025.10.01`

---

## Características principales

- **Reproducción local sin conexión:** Lee la biblioteca del dispositivo desde `MediaStore` (con opción de filtrar por una carpeta específica), agrupa canciones, álbumes y artistas, ofrece búsqueda instantánea sin distinción de acentos ni mayúsculas (`LibrarySearchIndex`), favoritos, playlists propias e inspector de metadatos técnicos (`AudioMetadataReader`).
- **Motor de doble deck (`MasterDjEngine`):** Usa dos instancias de `ExoPlayer` (Media3 `1.8.0`) con `PlaybackService` (`MediaSessionService`) para encadenar pistas mediante **AutoMix IA** o **Crossfade** clásico (0 a 12 s).
- **AutoMix IA en el dispositivo (`audio/automix`):** Evalúa el hardware (`DeviceProbe` y `DeviceTierPolicy`) para elegir perfil (`HYBRID_FULL`, `CONVOLUTIONAL_FAST` o `LITE_NO_STEMS`), guarda análisis en SQLite (`remedy_analysis.db`) y descarga los modelos bajo demanda:
  - **Beat This!** (`beat_this_small0.onnx` + `beat_this_mel_filterbank.bin`) para detección de pulsos y downbeats.
  - **LinkSeg** (`linkseg_7c.onnx`) para segmentación de estructura (`INTRO`, `VERSE`, `CHORUS`, `BRIDGE`, `OUTRO`, `INST`, `SILENCE`).
  - **Demucs** (`htdemucs_fp16weights.onnx`) en equipos compatibles para separar `drums`, `bass`, `vocals` y `other` y evitar cruces de voz sobre voz.
- **Ecualizador y filtros DSP (`audio/dsp`):**
  - `AdvancedEqAudioProcessor`: ecualizador paramétrico de **10 bandas** (`31 Hz` a `16 kHz`, rango `±12 dB`), preamplificador, protección anticlip con limitador suave, presets integrados (General, Audífonos y Voz y limpieza) y presets personalizados.
  - `BassCutAudioProcessor`: filtros paso alto y paso bajo usados durante las transiciones DJ.
- **Letras sincronizadas (`data/lyrics` y `ui/player/LyricsPanel.kt`):** Lee letras incrustadas (`ID3` USLT/SYLT/TXXX, comentarios Vorbis en FLAC, átomo `©lyr` en MP4 y bloques `id3 ` en WAV), archivos junto a la pista, carpeta SAF o importación manual en formatos **`.lrc`**, **`.ttml`** y **`.xml`**. Soporta sincronización por línea y palabra por palabra, múltiples voces/dúos, coros y traducciones.
- **Interfaz y shaders (`ui/glass`, `ui/player`, `ui/components`):**
  - Modo **Frost** y **Liquid Glass** con shaders AGSL en Android 13+ (API 33+) e integración con **Salt UI** (`3.1.0`).
  - Hoja del reproductor arrastrable con transición continua de portada y títulos desde el `MiniPlayer`, fondo dinámico (`AuroraBackdrop`), barra de progreso con ajuste fino por niveles verticales (`PlayerSeekBar`) y panel de cola.
  - Tres modos de acento (`Grises`, `Color` y `Dinámico` extraído de la carátula con `Palette`).

---

## Estructura del proyecto

```text
app/src/main/java/com/projectdeathwish/remedy/
├── MainActivity.kt               # Entrada Compose edge-to-edge y tema DeathwishTheme
├── RemedyApp.kt                  # Instancias globales (repositorios, DSP, AutoMix y motor)
├── audio/
│   ├── analysis/                 # BeatTracker, BpmAnalyzer y caché SQLite (AnalysisStore)
│   ├── automix/                  # AutoMixPipeline, BeatThis, Structure, Demucs, OrtModel y ModelStore
│   ├── dsp/                      # AdvancedEqAudioProcessor, BassCutAudioProcessor y EqDsp
│   ├── masterdj/                 # MasterDjEngine, MixPlanner, MixCurves y EngineForwardingPlayer
│   └── service/                  # PlaybackService (MediaSessionService en primer plano)
├── data/
│   ├── lyrics/                   # LrcParser, TtmlParser, EmbeddedLyricsReader y LyricsRepository
│   ├── media/                    # MediaStoreSource, ArtworkLoader, DynamicAccent y AudioMetadataReader
│   ├── prefs/                    # SettingsRepository (DataStore Preferences)
│   ├── repository/               # MusicRepository y LibrarySearchIndex
│   └── user/                     # UserLibraryRepository (favoritos y playlists)
├── domain/model/                 # Song, Album, Artist, Lyrics, Playlist, EqModels y SettingsModels
└── ui/
    ├── RemedyRoot.kt             # Navegación (Navigation 3), pager principal y hoja del reproductor
    ├── components/               # GlassBottomBar, MiniPlayer, LargeTitleScaffold, SlidingSelector y Sliders
    ├── glass/                    # LiquidGlass (AGSL), Backdrop, GlassMode y SaltGlass
    ├── haptics/                  # Haptics
    ├── motion/                   # Motion (curvas, resortes y control de frames)
    ├── navigation/               # Destinations (Explorar, Biblioteca, Buscar y Ajustes)
    ├── overlay/                  # OverlayHost, EqualizerSheet y hojas de acciones/metadatos
    ├── player/                   # FullPlayer, LyricsPanel, QueuePanel, PlayerSeekBar y SheetGlass
    ├── screens/                  # explore/, library/, search/ y settings/
    └── theme/                    # Color, Theme, SettingsTheme y Type
```

---

## Dependencias principales

Definidas en `gradle/libs.versions.toml`:

- **UI y navegación:** Jetpack Compose (`ui`, `graphics`, `foundation`, `animation`, `material3`, `material-icons-extended`), `salt-ui` y `salt-ui-navigation` (`3.1.0`), `navigation3-runtime` y `navigation3-ui` (`1.2.0-rc01`).
- **Audio e IA:** `media3-exoplayer`, `media3-session`, `media3-common` (`1.8.0`) y `onnxruntime-android` (`1.27.0`).
- **Datos e imagen:** `datastore-preferences` (`1.1.7`), `coil-compose` (`3.3.0`), `palette-ktx` (`1.0.0`) y `kotlinx-coroutines-android` (`1.10.2`).

---

## Compilación y permisos

1. Abre el proyecto en Android Studio con **JDK 21** y compila con Gradle:
   ```bash
   ./gradlew assembleDebug
   ```
   Para versión release (con `isMinifyEnabled = true` y `isShrinkResources = true`, artefacto base `remedy_beta-1.0`):
   ```bash
   ./gradlew assembleRelease
   ```
2. **Permisos declarados en `AndroidManifest.xml`:**
   - `READ_MEDIA_AUDIO` (Android 13+) / `READ_EXTERNAL_STORAGE` (hasta Android 12) para leer audio local.
   - `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `WAKE_LOCK` y `POST_NOTIFICATIONS` para reproducción en segundo plano.
   - `INTERNET` únicamente para la descarga opcional y única de los modelos de AutoMix IA desde Hugging Face (`ModelStore.kt`).
