# AutoMix IA (v2): Beat This! + LinkSeg + Demucs

Sustituye a la versión con YAMNet. Todo el código es **Kotlin** (más los scripts de Gradle `.kts`): sin Python ni C++.
La inferencia corre en el teléfono con **ONNX Runtime** (`com.microsoft.onnxruntime:onnxruntime-android`).

## Qué hace cada modelo

| Modelo | Función | Tamaño | Dónde corre |
|---|---|---|---|
| **Beat This!** (CPJKU, MIT, variante `small0`) | Pulsos y tiempos fuertes de toda la canción → rejilla para mezclar al ritmo | 10 MB | todos los equipos |
| **LinkSeg 7 clases** (pesos CC-BY 4.0) | Estructura: intro, estrofa, estribillo, puente, outro… → dónde empieza el final | 1,6 MB | todos los equipos |
| **HT-Demucs** (MIT, pesos fp16) | Separa voz / batería / bajo / resto en los 15,6 s del inicio y del final → ¿cantan encima? ¿qué textura tiene cada lado? | 166 MB | solo equipos "potentes" |
| **Etiquetas del archivo** (ID3/Vorbis) | Género → familias (rock, metal, latina, clásica…) | — | todos |

LinkSeg reemplaza a All-In-One porque All-In-One no tiene una exportación ONNX documentada para móvil
(solo PyTorch); LinkSeg sí (ONNX de 1,6 MB, entrada `mel`, salidas `bound`/`label`) y se alimenta con los pulsos de Beat This!.

El **género** sale de las etiquetas porque no hay un clasificador de género local y de licencia abierta utilizable:
el mejor (MAEST/Discogs-EffNet) es CC-BY-NC-SA y no documenta su preprocesado. Sin etiqueta, la compatibilidad
se decide solo por sonido (tempo, energía, textura de stems) y con más prudencia. `TrackAnalysis.families` es el
punto donde enchufar un modelo de género el día que exista uno.

## Cómo trabajan juntos (`AutoMixPipeline`)

```
canción → decodifica mono 22,05 kHz (una vez)
        → Beat This!  → pulsos + tiempos fuertes (BPM, compás)
        → LinkSeg     → secciones (necesita los pulsos)
        → etiquetas   → género
        → [potente] Demucs en el inicio y el final → reparto de energía por stem, cuándo canta la voz
        → TrackAnalysis (caché SQLite, por canción)

par (saliente, entrante):
  TransitionAdvisor  → DJ_BLEND / SMOOTH_FADE / DIP  (género + tempo + energía + textura + choque de voces)
  MixHints           → rejilla de Beat This!, inicio de la mezcla (outro de LinkSeg / fin de la voz según Demucs,
                       llevado a un tiempo fuerte) y primer tiempo fuerte de la entrante
  MixPlanner         → plan final (beatmatch con intercambio de graves, fundido o corte limpio)
```

Los stems se usan para **analizar y planear**, no para reproducir stems por separado (eso sería un paso posterior).

## Equipos potentes y limitados (`DeviceTierPolicy`)

* **POWERFUL**: ≥ ~8 GB de RAM (umbral 7 GB, porque un "8 GB" reporta ~7,5), ≥ 8 núcleos, Android 12+, y que
  la primera medición real de Demucs no pase de 1,2× el tiempo real. Usa los tres modelos.
* **LIMITED**: el resto. Ajustes muestra el aviso *"Experimental…"* y no se ofrece Demucs; funciona con
  Beat This! + LinkSeg + etiquetas.
* La GPU/NPU **no se detecta directamente** (Android no ofrece una API fiable); lo que decide es RAM, núcleos,
  versión y la velocidad medida. Si Demucs falla o va lento, el equipo baja solo a LIMITED.

## Descarga de modelos

No van en el APK. En **Ajustes → Mezcla → AutoMix IA** hay un botón de descarga (necesita `INTERNET`, solo para esto):
Hugging Face → `filesDir/automix/`, con reanudación y comprobación de tamaño. Sin modelos, la app mezcla como antes (solo por BPM).

* Beat This! `small0.onnx` y filtros mel: `ashudesai/songbird-models`, `musetric/beat-this-onnx`
* LinkSeg: `elicwhite/linkseg-7c-onnx`
* Demucs: `adowu/htdemucs-onnx` (`htdemucs_fp16weights.onnx`)

## Qué NO está verificado (léelo antes de fiarte)

* El código de Android (ONNX Runtime, MediaCodec, descargas, UI) **no se compiló** ni se probó en un teléfono; solo la lógica pura tiene pruebas JVM.
* Los modelos no se pudieron descargar ni ejecutar al desarrollar esto. El preprocesado de Beat This! y Demucs sigue lo publicado; el de **LinkSeg
  (ventana de 64 fotogramas centrada en cada pulso, sin normalización extra) es una inferencia** porque el autor no lo documenta.
  Si el resultado no es verosímil (< 3 secciones) la estructura se descarta y se mezcla sin ella. Por eso se marca experimental.
* Demucs necesita ~1 GB de RAM por segmento y su velocidad en teléfonos no está medida.
* "Probar modelos" en Ajustes lanza un metrónomo de 120 BPM por Beat This! como autoprueba orientativa. Logcat, etiqueta `AutoMix`.

## Pruebas

`app/src/test/.../automix/AutoMixModelsTest.kt` (30) y `MixPlannerAutoMixTest.kt` (10): FFT/STFT/mel, troceado y cosido de Beat This!,
posprocesado, rejilla, Demucs con un modelo falso (los stems suman la mezcla), análisis de stems, decodificador de LinkSeg, política de
dispositivo, asesor de transición (rock→metal DJ; cumbia→metal / balada DIP; con y sin etiquetas), pistas para el planificador y persistencia.
