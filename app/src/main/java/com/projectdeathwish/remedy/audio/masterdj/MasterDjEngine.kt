package com.projectdeathwish.remedy.audio.masterdj

import android.content.Context
import android.content.Intent
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import com.projectdeathwish.remedy.audio.analysis.BpmAnalyzer
import com.projectdeathwish.remedy.audio.automix.AutoMixPipeline
import com.projectdeathwish.remedy.audio.automix.MixDecision
import com.projectdeathwish.remedy.audio.automix.TransitionVerdict
import com.projectdeathwish.remedy.audio.dsp.AdvancedEqAudioProcessor
import com.projectdeathwish.remedy.audio.dsp.BassCutAudioProcessor
import com.projectdeathwish.remedy.audio.dsp.EqBus
import com.projectdeathwish.remedy.audio.dsp.EqParams
import com.projectdeathwish.remedy.audio.service.PlaybackService
import com.projectdeathwish.remedy.domain.model.MixMode
import com.projectdeathwish.remedy.domain.model.RemedySettings
import com.projectdeathwish.remedy.domain.model.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * Motor AutoMix: dos "decks" (ExoPlayer) que se mezclan solos.
 *
 * - El deck activo suena; 20 s antes del final se analizan el outro de esta pista y (si hace falta) el intro de la siguiente.
 * - La IA del AutoMix ([AutoMixPipeline]) ya oyó ambas canciones y decide el TIPO de transición: mezcla DJ si son afines
 *   (rock → metal), fundido suave si lo son a medias, corte limpio si chocan (cumbia → balada triste).
 * - MixPlanner decide el punto de mezcla; el deck libre se prepara en silencio (a la velocidad del beatmatch).
 * - Al llegar el momento: curvas de potencia constante + filtro de graves en el saliente + corrección de fase.
 * - Todo corre en el hilo principal (los ExoPlayer lo exigen); el análisis pesado va en Dispatchers.Default.
 */
@OptIn(UnstableApi::class)
class MasterDjEngine(
    private val context: Context,
    private val analyzer: BpmAnalyzer,
    private val advisor: AutoMixPipeline,
) : PlaybackControls {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    private val _position = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _position.asStateFlow()

    /** El servicio multimedia se suscribe aquí para cambiar el reproductor de la sesión en cada relevo. */
    var onActiveDeckChanged: ((Player) -> Unit)? = null

    private var settings = RemedySettings()

    /** Ajustes del ecualizador compartidos por los dos decks (cada deck tiene su propio procesador de audio). */
    private val eqBus = EqBus()

    // ------------------------------------------------------------------ decks

    private inner class Deck {
        val sessionId: Int = audioManager.generateAudioSessionId()
        val bassCut = BassCutAudioProcessor()
        val eq = AdvancedEqAudioProcessor(eqBus)
        var gain = 1f

        val player: ExoPlayer = buildPlayer(eq, bassCut, sessionId)
        val forwarding = EngineForwardingPlayer(player, this@MasterDjEngine)

        init {
            player.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_ENDED && this@Deck === active && !mixing) onActiveEnded()
                    publish()
                }

                override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = publish()

                override fun onIsPlayingChanged(isPlaying: Boolean) = publish()

                override fun onPlayerError(error: PlaybackException) {
                    if (this@Deck === active && !mixing) {
                        if (_state.value.hasNext) jumpTo(index + 1, play = true) else pauseInternal()
                    } else if (this@Deck === standby) {
                        // El deck de relevo falló: sin mezcla; se pasará a la siguiente al terminar
                        plan = null
                        planDead = true
                    }
                }
            })
        }
    }

    private val deckA = Deck()
    private val deckB = Deck()
    private var active = deckA
    private var standby = deckB

    private fun buildPlayer(eq: AdvancedEqAudioProcessor, bassCut: BassCutAudioProcessor, sessionId: Int): ExoPlayer {
        val renderers = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .setAudioProcessors(arrayOf<AudioProcessor>(eq, bassCut))
                .build()
        }
        val attrs = androidx.media3.common.AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        return ExoPlayer.Builder(context, renderers)
            .setAudioAttributes(attrs, /* handleAudioFocus = */ false) // el foco lo gestiona el motor (dos decks)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
            .also { it.audioSessionId = sessionId }
    }

    // ------------------------------------------------------------------ cola y planificación

    private var queue: List<Song> = emptyList()
    private var shuffleOn = false
    /** Lo que faltaba por sonar, en su orden original, cuando se activó el modo aleatorio. */
    private var unshuffledTail: List<Song> = emptyList()
    private var index: Int = -1
    private val currentSong: Song? get() = queue.getOrNull(index)

    private var mixing = false
    private var plan: MixPlan? = null
    private var planDead = false
    private var planJob: Job? = null
    private var planEffectiveEnd: Double? = null
    /** Lo que decidió la IA para la mezcla en curso o preparada (null = sin IA / mezcla de respaldo). */
    private var mixVerdict: TransitionVerdict? = null
    private var mixJob: Job? = null
    private var rampJob: Job? = null
    private var tickerJob: Job? = null
    private var tickDelayMs = TICK_IDLE_MS

    // ------------------------------------------------------------------ foco de audio

    private var hasFocus = false
    private var resumeOnFocus = false
    private var duck = 1f

    private val focusRequest: AudioFocusRequest by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            .setOnAudioFocusChangeListener({ change -> onFocusChange(change) }, Handler(Looper.getMainLooper()))
            .build()
    }

    private fun onFocusChange(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                hasFocus = false
                resumeOnFocus = false
                pauseInternal()
            }

            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> if (_state.value.isPlaying) {
                resumeOnFocus = true
                pauseInternal()
            }

            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> setDuck(0.3f)

            AudioManager.AUDIOFOCUS_GAIN -> {
                hasFocus = true
                setDuck(1f)
                if (resumeOnFocus) {
                    resumeOnFocus = false
                    resumeInternal()
                }
            }
        }
    }

    private fun requestFocus() {
        if (hasFocus) return
        hasFocus = audioManager.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandonFocus() {
        if (!hasFocus) return
        audioManager.abandonAudioFocusRequest(focusRequest)
        hasFocus = false
    }

    private fun setDuck(value: Float) {
        duck = value
        applyVolume(active)
        if (mixing) applyVolume(standby)
    }

    private fun applyVolume(deck: Deck) {
        deck.player.volume = (deck.gain * duck).coerceIn(0f, 1f)
    }

    // ------------------------------------------------------------------ API pública

    /** Sesión multimedia: el reproductor que representa al deck activo. */
    fun sessionPlayer(): Player = active.forwarding

    fun playQueue(songs: List<Song>, startIndex: Int) {
        if (songs.isEmpty()) return
        abortMix()
        resetPlanning()
        val start = startIndex.coerceIn(0, songs.lastIndex)
        if (shuffleOn) {
            // Modo aleatorio: suena la elegida y el resto va mezclado
            val rest = songs.filterIndexed { i, _ -> i != start }
            unshuffledTail = rest
            queue = listOf(songs[start]) + rest.shuffled()
            index = 0
        } else {
            unshuffledTail = emptyList()
            queue = songs
            index = start
        }
        loadActive(queue[index], startMs = 0L, play = true)
        ensureService()
    }

    // ------------------------------------------------------------------ modo aleatorio

    /** Reproduce [songs] en orden aleatorio (empieza en una al azar) y deja el modo aleatorio activado. */
    fun playShuffled(songs: List<Song>) {
        if (songs.isEmpty()) return
        shuffleOn = true
        playQueue(songs, songs.indices.random())
    }

    fun toggleShuffle() = setShuffle(!shuffleOn)

    /**
     * Activa o desactiva el modo aleatorio. Al activarlo se mezcla solo lo que falta por sonar (lo que ya sonó y la
     * pista que entra en la mezcla se quedan); al desactivarlo, lo que falta vuelve a su orden original.
     */
    fun setShuffle(enabled: Boolean) {
        if (enabled == shuffleOn) return
        shuffleOn = enabled
        if (queue.isNotEmpty()) {
            val earliest = (if (mixing) index + 2 else index + 1).coerceAtMost(queue.size)
            val head = queue.take(earliest)
            val tail = queue.drop(earliest)
            queue = if (enabled) {
                unshuffledTail = tail
                head + tail.shuffled()
            } else {
                val remaining = tail.toMutableList()
                val ordered = ArrayList<Song>(tail.size)
                for (song in unshuffledTail) {
                    val at = remaining.indexOfFirst { it.id == song.id }
                    if (at >= 0) ordered += remaining.removeAt(at)
                }
                unshuffledTail = emptyList()
                head + ordered + remaining
            }
            queueChangedAt(earliest)
        } else {
            publish()
        }
    }

    // ------------------------------------------------------------------ cola editable

    /** "Reproducir a continuación": las canciones suenan justo después de la actual (o después de la que ya está entrando en la mezcla). */
    fun playNext(songs: List<Song>) = insertSongs(songs, toEnd = false)

    /** "Añadir a la cola": al final de la cola. */
    fun addToQueue(songs: List<Song>) = insertSongs(songs, toEnd = true)

    /** Quita una canción que todavía no ha sonado. */
    fun removeFromQueue(position: Int) {
        if (position <= index || position !in queue.indices) return
        if (mixing && position == index + 1) return
        queue = queue.toMutableList().also { it.removeAt(position) }
        queueChangedAt(position)
    }

    /** Salta a una canción de la cola. */
    fun playQueueItem(position: Int) {
        if (position in queue.indices) jumpTo(position, play = true)
    }

    private fun insertSongs(songs: List<Song>, toEnd: Boolean) {
        if (songs.isEmpty()) return
        if (queue.isEmpty()) {
            playQueue(songs, 0)
            return
        }
        val earliest = if (mixing) index + 2 else index + 1
        val at = if (toEnd) queue.size else earliest.coerceAtMost(queue.size)
        queue = queue.toMutableList().also { it.addAll(at, songs) }
        queueChangedAt(at)
    }

    /** Si cambió la siguiente pista, el plan de mezcla y el deck de relevo ya no valen: se vuelven a preparar. */
    private fun queueChangedAt(position: Int) {
        if (!mixing && position == index + 1) {
            resetPlanning()
            standby.player.stop()
            standby.player.clearMediaItems()
        }
        publish()
        schedulePrefetch()
    }

    fun toggle() {
        if (_state.value.isPlaying) pause() else resume()
    }

    override fun resume() {
        if (queue.isEmpty()) return
        requestFocus()
        resumeInternal()
        ensureService()
    }

    override fun pause() {
        pauseInternal()
        abandonFocus()
    }

    override fun next() {
        if (queue.isEmpty()) return
        if (index < queue.lastIndex) jumpTo(index + 1, play = true) else seekTo(0L)
    }

    override fun previous() {
        if (queue.isEmpty()) return
        if (active.player.currentPosition > RESTART_THRESHOLD_MS || index <= 0) {
            seekTo(0L)
        } else {
            jumpTo(index - 1, play = true)
        }
    }

    override fun seekTo(positionMs: Long) {
        if (queue.isEmpty()) return
        abortMix()
        active.player.seekTo(positionMs.coerceAtLeast(0L))
        _position.value = positionMs
    }

    override fun hasNext(): Boolean = index in 0 until queue.lastIndex

    private var eqPublished = false
    private var automixStarted = false

    fun updateSettings(newSettings: RemedySettings) {
        val eqChanged = newSettings.eqEnabled != settings.eqEnabled ||
            newSettings.eqGains != settings.eqGains ||
            newSettings.eqPreampDb != settings.eqPreampDb ||
            newSettings.eqAntiClip != settings.eqAntiClip
        val modeChanged = newSettings.mixMode != settings.mixMode
        settings = newSettings
        if (newSettings.mixMode == MixMode.AUTOMIX_AI) {
            // La primera vez se carga el modelo; al activar el modo en caliente, se adelanta el análisis de la cola
            if (!automixStarted) {
                automixStarted = true
                advisor.warmUp()
            }
            if (modeChanged) schedulePrefetch()
        }
        // Los procesadores de audio de los dos decks leen esto en cada bloque y se acercan solos (sin chasquidos)
        if (eqChanged || !eqPublished) {
            eqPublished = true
            eqBus.params = EqParams.from(newSettings)
        }
    }

    fun release() {
        scope.coroutineContext[Job]?.cancel()
        for (deck in listOf(deckA, deckB)) {
            deck.player.release()
        }
        abandonFocus()
    }

    // ------------------------------------------------------------------ transporte interno

    private fun resumeInternal() {
        val p = active.player
        if (p.playbackState == Player.STATE_ENDED) p.seekTo(0L)
        p.playWhenReady = true
        if (mixing) standby.player.playWhenReady = true
        ensureTicker()
        publish()
    }

    private fun pauseInternal() {
        active.player.playWhenReady = false
        standby.player.playWhenReady = false
        publish()
    }

    private fun jumpTo(newIndex: Int, play: Boolean) {
        if (newIndex !in queue.indices) return
        abortMix()
        resetPlanning()
        index = newIndex
        loadActive(queue[newIndex], startMs = 0L, play = play)
    }

    private fun loadActive(song: Song, startMs: Long, play: Boolean) {
        if (play) requestFocus()
        rampJob?.cancel()
        // El deck de relevo no debe sonar mientras se carga una pista nueva
        standby.player.stop()
        standby.player.clearMediaItems()

        val deck = active
        deck.bassCut.clear()
        deck.gain = 1f
        applyVolume(deck)
        deck.player.setPlaybackParameters(PlaybackParameters.DEFAULT)
        deck.player.setMediaItem(mediaItem(song), startMs)
        deck.player.prepare()
        deck.player.playWhenReady = play
        _position.value = startMs
        ensureTicker()
        publish()
        schedulePrefetch()
    }

    /** Terminó la pista activa sin mezcla (última de la cola, o la mezcla no pudo hacerse). */
    private fun onActiveEnded() {
        if (index < queue.lastIndex) {
            jumpTo(index + 1, play = true)
        } else {
            pauseInternal()
        }
    }

    // ------------------------------------------------------------------ ticker y planificación

    private fun ensureTicker() {
        if (tickerJob?.isActive == true) return
        tickerJob = scope.launch {
            while (isActive) {
                tickDelayMs = TICK_IDLE_MS
                tick()
                delay(tickDelayMs)
            }
        }
    }

    private fun tick() {
        val song = currentSong ?: return
        val pos = active.player.currentPosition
        _position.value = pos
        if (mixing) {
            tickDelayMs = TICK_MIXING_MS
            return
        }
        maintainPlan(song, pos)
    }

    private fun maintainPlan(song: Song, pos: Long) {
        val next = queue.getOrNull(index + 1) ?: return
        val remaining = song.durationMs - pos
        if (plan == null && planJob == null && !planDead && remaining <= PLAN_LEAD_MS) {
            startPlanning(song, next)
        }

        val p = plan ?: return
        if (!active.player.playWhenReady) return

        val triggerAt = p.mixStartMs - START_LEAD_MS
        val msToStart = triggerAt - pos
        if (msToStart > 0) {
            tickDelayMs = msToStart.coerceIn(MIN_TICK_MS, TICK_IDLE_MS)
            return
        }

        val lateBy = -msToStart
        when {
            lateBy > LATE_FALLBACK_MS -> {
                // Se pasó el punto de mezcla (el usuario saltó en la pista): mezcla suave desde ahora
                val fallback = lateFallback(song, pos)
                if (fallback == null) {
                    plan = null
                    planDead = true
                } else {
                    plan = fallback
                    mixVerdict = null // ya no es la mezcla que decidió la IA
                    prepareStandby(fallback, next)
                }
            }

            standby.player.playbackState == Player.STATE_READY -> beginMix(p)
            else -> tickDelayMs = WAIT_STANDBY_TICK_MS
        }
    }

    private fun lateFallback(song: Song, pos: Long): MixPlan? {
        val end = min(planEffectiveEnd ?: song.durationMs.toDouble(), song.durationMs.toDouble())
        val start = pos + 250L
        val duration = min(MixPlanner.FALLBACK_CROSSFADE_MS.toDouble(), end - start)
        if (duration < 600.0) return null
        return MixPlan(
            kind = MixPlan.Kind.CROSSFADE,
            mixStartMs = start,
            mixDurationMs = duration.roundToLong(),
            incomingStartMs = 0L,
            incomingSpeed = 1f,
            outGrid = null,
            inGrid = null,
        )
    }

    private fun startPlanning(current: Song, next: Song) {
        planJob = scope.launch {
            val s = settings
            var verdict: TransitionVerdict? = null
            val result: MixPlan = try {
                val outro = analyzer.outro(current)
                planEffectiveEnd = outro.effectiveEndMs
                // Los modelos (ya con las dos canciones oídas, casi siempre desde la caché) deciden el tipo de transición
                // y aportan la rejilla de pulsos y el punto de inicio de la mezcla
                var decision: MixDecision? = null
                if (s.mixMode == MixMode.AUTOMIX_AI) decision = advisor.advise(current, next, outro.effectiveEndMs)
                verdict = decision?.verdict
                val hints = decision?.hints
                // El tempo de la entrante solo hace falta para mezclar al ritmo; Beat This! lo da, y si no, el análisis clásico
                val intro = if (s.mixMode == MixMode.AUTOMIX_AI && MixPlanner.needsIntro(verdict)) {
                    hints?.toIntro() ?: analyzer.intro(next)
                } else {
                    null
                }
                val planOutro = hints?.applyTo(outro) ?: outro
                MixPlanner.plan(
                    current.durationMs, planOutro, intro, s.mixMode, s.crossfadeSeconds, verdict,
                    earliestStartMs = hints?.earliestStartMs(current.durationMs),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                verdict = null
                MixPlanner.crossfade(current.durationMs, null, MixPlanner.FALLBACK_CROSSFADE_MS)
            }

            // La cola o la pista pudo cambiar mientras se analizaba
            if (currentSong?.id != current.id || queue.getOrNull(index + 1)?.id != next.id) {
                planJob = null
                return@launch
            }
            plan = result
            mixVerdict = verdict
            prepareStandby(result, next)
            planJob = null
        }
    }

    private fun prepareStandby(p: MixPlan, next: Song) {
        val deck = standby
        deck.bassCut.clear()
        deck.gain = 0f
        applyVolume(deck)
        deck.player.playWhenReady = false
        deck.player.setPlaybackParameters(PlaybackParameters(p.incomingSpeed, 1f))
        deck.player.setMediaItem(mediaItem(next), p.incomingStartMs)
        deck.player.prepare()
    }

    private fun resetPlanning() {
        planJob?.cancel()
        planJob = null
        plan = null
        planDead = false
        planEffectiveEnd = null
        mixVerdict = null
    }

    /** Adelanta el análisis de IA de la que suena y las dos siguientes, para que al llegar al final ya esté hecho. */
    private fun schedulePrefetch() {
        if (settings.mixMode != MixMode.AUTOMIX_AI || queue.isEmpty() || index < 0) return
        advisor.prefetch(queue.subList(index, min(queue.size, index + PREFETCH_SONGS)).toList())
    }

    // ------------------------------------------------------------------ mezcla

    private fun beginMix(p: MixPlan) {
        mixing = true
        val out = active
        val inn = standby
        inn.gain = 0f
        applyVolume(inn)
        inn.player.playWhenReady = true
        publish()
        mixJob = scope.launch { runMix(p, out, inn) }
    }

    private suspend fun runMix(p: MixPlan, out: Deck, inn: Deck) {
        var phaseChecks = 0
        var handedOff = false

        while (true) {
            val outPos = out.player.currentPosition
            val outEnded = out.player.playbackState == Player.STATE_ENDED
            val t = if (outEnded) {
                1f
            } else {
                ((outPos - p.mixStartMs).toFloat() / p.mixDurationMs).coerceIn(0f, 1f)
            }

            if (p.kind == MixPlan.Kind.BEATMATCH) {
                // Mezcla de DJ: entra sin graves, intercambio de graves a la mitad y el saliente se "lava" con filtros
                out.gain = MixCurves.djOutGain(t)
                inn.gain = MixCurves.djInGain(t)
                out.bassCut.cutoffHz = MixCurves.djOutHighPassHz(t)
                out.bassCut.lowPassHz = MixCurves.djOutLowPassHz(t)
                inn.bassCut.cutoffHz = MixCurves.djInHighPassHz(t)
            } else if (p.kind == MixPlan.Kind.DIP) {
                // Estilos que chocan: la saliente se apaga y la entrante llega casi sin solape
                out.gain = MixCurves.dipOutGain(t)
                inn.gain = MixCurves.dipInGain(t)
            } else {
                out.gain = MixCurves.outGain(t)
                inn.gain = MixCurves.inGain(t)
            }
            applyVolume(out)
            applyVolume(inn)

            // Corrección de fase a ~450 ms y ~1.1 s (el entrante aún suena muy bajo)
            val sinceStart = outPos - p.mixStartMs
            val due = (phaseChecks == 0 && sinceStart >= PHASE_CHECK_1_MS) || (phaseChecks == 1 && sinceStart >= PHASE_CHECK_2_MS)
            if (due && p.kind == MixPlan.Kind.BEATMATCH && inn.player.playbackState == Player.STATE_READY) {
                phaseChecks++
                val inPos = inn.player.currentPosition
                val err = MixPlanner.phaseErrorMs(p, outPos.toDouble(), inPos.toDouble())
                if (err != null && abs(err) > PHASE_TOLERANCE_MS) {
                    inn.player.seekTo((inPos - err * p.incomingSpeed).roundToLong().coerceAtLeast(0L))
                }
            }

            if (!handedOff && t >= 0.5f) {
                handedOff = true
                handoff(out, inn)
            }
            if (t >= 1f) break
            delay(MIX_STEP_MS)
        }

        if (!handedOff) handoff(out, inn)
        finishMix(p, out, inn)
    }

    /** El deck entrante pasa a ser "la pista actual" (cola, notificación y UI). */
    private fun handoff(out: Deck, inn: Deck) {
        active = inn
        standby = out
        index += 1
        publish()
        onActiveDeckChanged?.invoke(inn.forwarding)
        schedulePrefetch()
    }

    private fun finishMix(p: MixPlan, out: Deck, inn: Deck) {
        out.player.pause()
        out.player.stop()
        out.player.clearMediaItems()
        out.bassCut.clear()
        out.gain = 0f
        applyVolume(out)

        inn.gain = 1f
        applyVolume(inn)

        mixing = false
        mixJob = null
        resetPlanning()
        if (p.incomingSpeed != 1f) rampSpeedToNormal(inn, p.incomingSpeed)
        publish()
    }

    /** Devuelve el entrante a velocidad 1.0 de forma gradual (~2 s) tras el beatmatch. */
    private fun rampSpeedToNormal(deck: Deck, from: Float) {
        rampJob?.cancel()
        rampJob = scope.launch {
            val steps = 20
            for (i in 1..steps) {
                delay(100)
                val speed = from + (1f - from) * (i / steps.toFloat())
                deck.player.setPlaybackParameters(PlaybackParameters(speed, 1f))
            }
            deck.player.setPlaybackParameters(PlaybackParameters.DEFAULT)
        }
    }

    /**
     * Cancela una mezcla en curso (seek, siguiente, anterior, nueva cola).
     * Si ya se había pasado la mitad se queda el entrante; si no, el saliente.
     */
    private fun abortMix() {
        rampJob?.cancel()
        if (!mixing) return
        mixJob?.cancel()
        mixJob = null
        standby.player.pause()
        standby.player.stop()
        standby.player.clearMediaItems()
        standby.bassCut.clear()
        standby.gain = 0f
        applyVolume(standby)

        active.gain = 1f
        active.bassCut.clear()
        applyVolume(active)
        active.player.setPlaybackParameters(PlaybackParameters.DEFAULT)
        mixing = false
        resetPlanning()
        publish()
    }

    // ------------------------------------------------------------------ utilidades

    private fun mediaItem(song: Song): MediaItem =
        MediaItem.Builder()
            .setMediaId(song.id.toString())
            .setUri(song.uriString)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(song.title)
                    .setArtist(song.artist)
                    .setAlbumTitle(song.album)
                    .setArtworkUri(Uri.parse(song.artworkUriString))
                    .build(),
            )
            .build()

    private fun publish() {
        val p = active.player
        val playing = p.playWhenReady &&
            (p.playbackState == Player.STATE_READY || p.playbackState == Player.STATE_BUFFERING)
        _state.value = PlayerState(
            queue = queue,
            index = index,
            isPlaying = playing,
            isMixing = mixing,
            mixLabel = if (mixing) mixVerdict?.uiLabel else null,
            shuffle = shuffleOn,
        )
    }

    private fun ensureService() {
        try {
            context.startService(Intent(context, PlaybackService::class.java))
        } catch (_: Exception) {
            // Sin servicio la música suena igual mientras la app esté viva
        }
    }

    private companion object {
        const val PLAN_LEAD_MS = 20_000L
        const val START_LEAD_MS = 40L
        const val LATE_FALLBACK_MS = 1_500L
        const val WAIT_STANDBY_TICK_MS = 20L
        const val PHASE_CHECK_1_MS = 450L
        const val PHASE_CHECK_2_MS = 1_100L
        const val PHASE_TOLERANCE_MS = 12.0
        const val MIX_STEP_MS = 16L
        const val TICK_IDLE_MS = 250L
        const val TICK_MIXING_MS = 250L
        const val MIN_TICK_MS = 5L
        const val RESTART_THRESHOLD_MS = 3_000L

        /** Cuántas canciones (la actual y las siguientes) se analizan por adelantado. */
        const val PREFETCH_SONGS = 3
    }
}
