package com.projectdeathwish.remedy.audio.automix

import android.content.Context
import android.net.Uri
import android.util.Log
import com.projectdeathwish.remedy.audio.analysis.AnalysisStore
import com.projectdeathwish.remedy.domain.model.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Collections
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/**
 * Orquesta los tres modelos, cada uno con su función:
 *  1. Beat This!  → dónde están los pulsos y los tiempos fuertes (rejilla para mezclar al ritmo).
 *  2. LinkSeg     → la estructura (intro, estrofa, estribillo, outro…): dónde empieza el final.
 *  3. Demucs      → separa voz/batería/bajo/resto en los bordes: saber si cantan encima y qué textura tiene cada lado
 *                   (solo en equipos potentes).
 * Más el género de las etiquetas del archivo. Todo se guarda en caché por canción.
 */
class AutoMixPipeline(context: Context, private val store: AnalysisStore) {

    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val models = ModelStore(app)
    private val reader = PcmReader(app)
    private val prefs = app.getSharedPreferences("automix", Context.MODE_PRIVATE)
    private val specs = DeviceProbe.read(app)

    /** Un análisis a la vez: Demucs usa ~1 GB y todo compite por CPU con la reproducción. */
    private val mutex = Mutex()
    private val inFlight = HashMap<Long, Deferred<TrackAnalysis?>>()
    private val failed: MutableSet<Long> = Collections.synchronizedSet(HashSet())
    private val stemsTried: MutableSet<Long> = Collections.synchronizedSet(HashSet())
    private val recent = object : LinkedHashMap<Long, TrackAnalysis>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, TrackAnalysis>) = size > RECENT_MAX
    }

    private var tracker: BeatThisTracker? = null
    private var beatModel: OrtModel? = null
    private var structure: StructureAnalyzer? = null
    private var structureModel: OrtModel? = null

    private var downloadJob: Job? = null
    private val downloadProgress = HashMap<ModelId, Float>()
    private val downloading = HashSet<ModelId>()
    private val failedModels = HashSet<ModelId>()
    private var lastError: String? = null

    private val _status = MutableStateFlow(computeStatus())
    val status: StateFlow<AutoMixStatus> = _status.asStateFlow()

    private val _testResult = MutableStateFlow<String?>(null)
    val testResult: StateFlow<String?> = _testResult.asStateFlow()

    // ------------------------------------------------------------------ estado y descargas

    private fun tierDecision(): TierDecision {
        val rtf = prefs.getFloat(KEY_RTF, -1f).takeIf { it > 0f }?.toDouble()
        return DeviceTierPolicy.classify(specs, rtf)
    }

    private fun computeStatus(): AutoMixStatus {
        val t = tierDecision()
        val list = ModelId.entries.map { id ->
            val state = when {
                id in downloading -> ModelState.DOWNLOADING
                id in failedModels -> ModelState.ERROR
                models.isInstalled(id) -> ModelState.READY
                else -> ModelState.MISSING
            }
            ModelStatus(id, state, downloadProgress[id] ?: 0f)
        }
        return AutoMixStatus(
            tier = t.tier,
            tierReason = if (t.tier == DeviceTier.LIMITED) t.reason else "",
            models = list,
            error = lastError,
        )
    }

    @Synchronized
    private fun refresh() {
        _status.value = computeStatus()
    }

    /** Se llama al activar el AutoMix IA: solo refresca el estado y adelanta la carga de los modelos pequeños. */
    fun warmUp() {
        refresh()
        if (_status.value.baseReady) scope.launch { mutex.withLock { runCatching { ensureBaseModels() } } }
    }

    /** Baja los modelos básicos (~12 MB) y, si [withStems] y el equipo es potente, también Demucs (166 MB). */
    fun download(withStems: Boolean) {
        if (downloadJob?.isActive == true) return
        val wanted = buildList {
            addAll(ModelId.BASE)
            if (withStems && tierDecision().tier == DeviceTier.POWERFUL) add(ModelId.DEMUCS)
        }.filter { !models.isInstalled(it) }
        if (wanted.isEmpty()) return
        lastError = null
        failedModels.clear()
        downloadJob = scope.launch {
            for (id in wanted) {
                synchronized(this@AutoMixPipeline) {
                    downloading += id
                    downloadProgress[id] = 0f
                }
                refresh()
                try {
                    models.download(id) { done, total ->
                        if (total > 0) {
                            synchronized(this@AutoMixPipeline) { downloadProgress[id] = done.toFloat() / total }
                            refresh()
                        }
                    }
                } catch (e: CancellationException) {
                    models.delete(id) // se cancela: no se deja un .part que parezca bueno
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "descarga de ${id.fileName} falló", e)
                    synchronized(this@AutoMixPipeline) { failedModels += id }
                    lastError = "No se pudo descargar ${id.title}: ${e.message ?: e.javaClass.simpleName}"
                } finally {
                    synchronized(this@AutoMixPipeline) {
                        downloading -= id
                        downloadProgress.remove(id)
                    }
                    refresh()
                }
            }
            warmUp()
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
    }

    /** Quita Demucs del teléfono (libera 166 MB). */
    fun deleteStems() {
        models.delete(ModelId.DEMUCS)
        refresh()
    }

    // ------------------------------------------------------------------ sesiones de ONNX Runtime

    private fun ensureBaseModels() {
        if (tracker == null) {
            val ok = loadOrDiscard(ModelId.BEAT_THIS) { file ->
                val m = OrtModel(file)
                try {
                    val mel = BeatFrontend.parseFilterbank(models.file(ModelId.BEAT_MEL).readBytes())
                    tracker = BeatThisTracker(m, mel)
                    beatModel = m
                } catch (e: Exception) {
                    m.close()
                    throw e
                }
            }
            if (!ok) throw IllegalStateException("Beat This! no se pudo cargar")
        }
        if (structure == null) {
            // LinkSeg es opcional: si no carga, se mezcla igual con Beat This!
            loadOrDiscard(ModelId.LINKSEG) { file ->
                val m = OrtModel(file)
                structureModel = m
                structure = StructureAnalyzer(m)
            }
        }
    }

    private fun loadOrDiscard(id: ModelId, load: (java.io.File) -> Unit): Boolean = try {
        load(models.file(id))
        true
    } catch (e: Exception) {
        Log.w(TAG, "no se pudo abrir ${id.fileName}, se borra para volver a descargarlo", e)
        models.delete(id)
        if (id == ModelId.BEAT_THIS) models.delete(ModelId.BEAT_MEL)
        lastError = "${id.title} estaba dañado; vuelve a descargarlo."
        refresh()
        false
    }

    fun release() {
        scope.coroutineContext[Job]?.cancel()
        beatModel?.close()
        structureModel?.close()
    }

    // ------------------------------------------------------------------ análisis por canción

    private fun usable() = _status.value.baseReady

    /** Adelanta el análisis de estas canciones (una por una) para que al llegar el final ya esté hecho. */
    fun prefetch(songs: List<Song>) {
        if (!usable()) return
        for (song in songs) {
            if (song.id in failed) continue
            deferredFor(song)
        }
    }

    private fun deferredFor(song: Song): Deferred<TrackAnalysis?> = synchronized(inFlight) {
        inFlight[song.id]?.let { return it }
        val d = scope.async(start = CoroutineStart.LAZY) {
            try {
                analyze(song)
            } finally {
                synchronized(inFlight) { inFlight.remove(song.id) }
            }
        }
        inFlight[song.id] = d
        d.start()
        d
    }

    /** El análisis completo de una canción (de la caché si ya está). Null si no se pudo. */
    suspend fun analysisOf(song: Song): TrackAnalysis? {
        synchronized(recent) { recent[song.id] }?.let { return it }
        return deferredFor(song).await()
    }

    private suspend fun analyze(song: Song): TrackAnalysis? = mutex.withLock {
        synchronized(recent) { recent[song.id] }?.let { return@withLock it }
        val cached = store.trackAnalysis(song)
        val result = if (cached != null) {
            upgradeStems(song, cached)
        } else {
            if (!usable() || song.id in failed) return@withLock null
            try {
                compute(song)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (e is OutOfMemoryError) Log.e(TAG, "sin memoria analizando ${song.id}") else Log.w(TAG, "análisis falló (${song.id})", e)
                null
            }
        }
        if (result == null) failed += song.id else synchronized(recent) { recent[song.id] = result }
        result
    }

    private suspend fun compute(song: Song): TrackAnalysis? {
        ensureBaseModels()
        val job = currentCoroutineContext()[Job]
        val alive = { job?.isActive != false }
        if (song.durationMs < MIN_ANALYSIS_MS || song.durationMs > MAX_ANALYSIS_MS) return null
        val uri = Uri.parse(song.uriString)
        val t0 = System.nanoTime()

        val pcm = reader.read(uri, 0, Long.MAX_VALUE, BeatFrontend.SAMPLE_RATE, false, FULL_DECODE_BUDGET_MS, alive) ?: return null
        val mono = pcm.left
        val rate = pcm.sampleRate

        // Energía del tema entero y de sus dos bordes (la de los bordes decide si dos canciones "caben" una junto a otra)
        val edge = EDGE_ENERGY_MS * rate / 1000
        val energy = SignalStats.energyOf(mono, 0, mono.size, rate) ?: 0f
        val energyIn = SignalStats.energyOf(mono, 0, minOf(edge, mono.size), rate) ?: energy
        val energyOut = SignalStats.energyOf(mono, maxOf(0, mono.size - edge), minOf(edge, mono.size), rate) ?: energy

        // 1) Beat This!
        val beats = tracker!!.track(mono, mono.size, pcm.startMs)
        val beatsMs = if (beats.beatsMs.size >= 8) beats.beatsMs else emptyList()
        val downs = if (beatsMs.isEmpty()) emptyList() else beats.downbeatsMs

        // 2) LinkSeg (necesita los pulsos)
        val segments = try {
            if (beatsMs.size >= 16) structure?.analyze(mono, mono.size, beatsMs, song.durationMs) ?: emptyList() else emptyList()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "LinkSeg falló, se sigue sin estructura", e)
            emptyList()
        }

        // 3) género por etiqueta
        val families = GenreTags.parse(reader.genreTag(uri))

        var analysis = TrackAnalysis(
            durationMs = song.durationMs,
            families = families,
            beatsMs = beatsMs,
            downbeatsMs = downs,
            segments = segments,
            energy = energy,
            energyIn = energyIn,
            energyOut = energyOut,
            stemsIn = null,
            stemsOut = null,
        )

        // 4) Demucs en los bordes (solo equipos potentes)
        analysis = upgradeStems(song, analysis, save = false)
        store.saveTrackAnalysis(song, analysis)
        Log.d(
            TAG,
            "analizada ${song.id}: ${analysis.label}, bpm=${analysis.bpm.toInt()}, " +
                "secciones=${segments.size}, stems=${analysis.stemsOut != null}, " +
                "tardó ${((System.nanoTime() - t0) / 1_000_000L)} ms",
        )
        return analysis
    }

    private fun stemsWanted(): Boolean = tierDecision().tier == DeviceTier.POWERFUL && models.isInstalled(ModelId.DEMUCS)

    /** Añade los stems a un análisis que no los tenga (p. ej. se descargó Demucs después). */
    private suspend fun upgradeStems(song: Song, base: TrackAnalysis, save: Boolean = true): TrackAnalysis {
        if (base.stemsOut != null || !stemsWanted() || song.id in stemsTried) return base
        stemsTried += song.id
        val job = currentCoroutineContext()[Job]
        val alive = { job?.isActive != false }
        val uri = Uri.parse(song.uriString)
        var model: OrtModel? = null
        try {
            model = OrtModel(models.file(ModelId.DEMUCS), lowMemory = true)
            val engine = DemucsOrt(model).engine
            val windowMs = STEM_WINDOW_MS
            val inWin = describeEdge(engine, uri, 0L, windowMs, alive)
            if (!slowDevice(engine)) {
                val outStart = maxOf(0L, song.durationMs - windowMs)
                val outWin = describeEdge(engine, uri, outStart, windowMs, alive)
                slowDevice(engine)
                if (inWin != null && outWin != null) {
                    val upgraded = base.copy(stemsIn = inWin, stemsOut = outWin)
                    if (save) store.saveTrackAnalysis(song, upgraded)
                    return upgraded
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // Sin memoria o fallo del modelo: este equipo no aguanta Demucs; se degrada a LIMITED
            Log.w(TAG, "Demucs falló: se pasa a modo limitado", e)
            prefs.edit().putFloat(KEY_RTF, 99f).apply()
            lastError = "Demucs no funcionó en este equipo; se usa el modo limitado."
            refresh()
        } finally {
            model?.close()
        }
        return base
    }

    /** Si Demucs va más lento que el tiempo real [DeviceTierPolicy.MAX_RTF], el equipo pasa a LIMITED. */
    private fun slowDevice(engine: DemucsEngine): Boolean {
        val rtf = engine.lastRtf ?: return false
        prefs.edit().putFloat(KEY_RTF, rtf.toFloat()).apply()
        refresh()
        return rtf > DeviceTierPolicy.MAX_RTF
    }

    private fun describeEdge(engine: DemucsEngine, uri: Uri, startMs: Long, lengthMs: Long, alive: () -> Boolean): StemWindow? {
        val pcm = reader.read(uri, startMs, lengthMs, DemucsEngine.SAMPLE_RATE, true, EDGE_DECODE_BUDGET_MS, alive) ?: return null
        val right = pcm.right ?: return null
        val stems = engine.separate(pcm.left, right, overlap = 0f, alive = alive) ?: return null
        val mix = FloatArray(pcm.left.size) { 0.5f * (pcm.left[it] + right[it]) }
        return StemAnalysis.describe(stems, mix, DemucsEngine.SAMPLE_RATE, pcm.startMs.toInt())
    }

    // ------------------------------------------------------------------ decisión

    /**
     * Decide cómo pasar de [current] a [next]. Null si el AutoMix IA no está listo (sin modelos) o no pudo analizar:
     * entonces el motor mezcla de la forma clásica.
     */
    suspend fun advise(current: Song, next: Song, effectiveEndMs: Double?): MixDecision? {
        if (!usable()) return null
        val pair = withTimeoutOrNull(ADVISE_TIMEOUT_MS) {
            val a = analysisOf(current)
            val b = analysisOf(next)
            if (a != null && b != null) a to b else null
        }
        if (pair == null) {
            // ¿Se acabó el tiempo o no se pudo analizar? Si alguna falló, mezcla clásica; si solo tardó, fundido prudente.
            val failedOne = current.id in failed || next.id in failed
            return if (failedOne) null else MixDecision(TransitionAdvisor.cautious("análisis en curso"), null)
        }
        val (out, inn) = pair
        val verdict = TransitionAdvisor.advise(out, inn)
        val hints = MixHints.build(out, inn, effectiveEndMs)
        Log.d(TAG, "${verdict.uiLabel} (${"%.2f".format(verdict.score)}, ${verdict.reason})")
        return MixDecision(verdict, hints)
    }

    // ------------------------------------------------------------------ autoprueba

    /**
     * Comprobación rápida de que Beat This! funciona en este teléfono: un metrónomo sintético a 120 BPM de 30 s.
     * Es orientativa (el modelo se entrenó con música, no con clics): el resultado sale en Ajustes y en Logcat.
     */
    fun selfTest() {
        scope.launch {
            _testResult.value = "Probando…"
            val text = mutex.withLock {
                try {
                    if (!usable()) {
                        "Primero descarga los modelos."
                    } else {
                        ensureBaseModels()
                        val rate = BeatFrontend.SAMPLE_RATE
                        val clicks = FloatArray(rate * 30)
                        val beat = rate / 2
                        var i = 0
                        var n = 0
                        while (i + 2000 < clicks.size) {
                            val freq = if (n % 4 == 0) 220.0 else 330.0
                            for (k in 0 until 2000) clicks[i + k] += (0.8 * exp(-k / 300.0) * sin(2 * PI * freq * k / rate)).toFloat()
                            i += beat
                            n++
                        }
                        val result = tracker!!.track(clicks, clicks.size)
                        val bpm = BeatMath.bpm(result.beatsMs)
                        val ok = bpm > 0f && listOf(60f, 120f, 240f).any { abs(bpm - it) / it < 0.03f }
                        "Beat This!: %.0f BPM (esperado 120) · %d pulsos · %s".format(bpm, result.beatsMs.size, if (ok) "bien" else "revisar")
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    "Falló: ${e.message ?: e.javaClass.simpleName}"
                }
            }
            Log.d(TAG, text)
            _testResult.value = text
        }
    }

    private companion object {
        const val TAG = "AutoMix"
        const val KEY_RTF = "demucs_rtf"
        const val RECENT_MAX = 8
        const val MIN_ANALYSIS_MS = 20_000L
        const val MAX_ANALYSIS_MS = 12 * 60_000L
        const val FULL_DECODE_BUDGET_MS = 60_000L
        const val EDGE_DECODE_BUDGET_MS = 20_000L
        const val EDGE_ENERGY_MS = 12_000
        const val STEM_WINDOW_MS = 15_600L // dos segmentos de Demucs
        const val ADVISE_TIMEOUT_MS = 25_000L
    }
}
