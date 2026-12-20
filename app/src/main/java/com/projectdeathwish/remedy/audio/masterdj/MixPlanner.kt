package com.projectdeathwish.remedy.audio.masterdj

import com.projectdeathwish.remedy.audio.analysis.BpmAnalyzer
import com.projectdeathwish.remedy.audio.analysis.IntroAnalysis
import com.projectdeathwish.remedy.audio.analysis.OutroAnalysis
import com.projectdeathwish.remedy.audio.automix.TransitionAdvisor
import com.projectdeathwish.remedy.audio.automix.TransitionStyle
import com.projectdeathwish.remedy.audio.automix.TransitionVerdict
import com.projectdeathwish.remedy.domain.model.MixMode
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Rejilla de pulsos en tiempo de pista: `refMs` es un pulso, `periodMs` el periodo (ya efectivo). */
data class GridRef(val refMs: Double, val periodMs: Double)

data class MixPlan(
    val kind: Kind,
    /** Posición de la pista saliente donde empieza la mezcla. */
    val mixStartMs: Long,
    val mixDurationMs: Long,
    /** Posición donde arranca la pista entrante. */
    val incomingStartMs: Long,
    val incomingSpeed: Float,
    val outGrid: GridRef?,
    val inGrid: GridRef?,
) {
    /**
     * BEATMATCH: mezcla de DJ al ritmo (con intercambio de graves).
     * CROSSFADE: fundido cruzado de potencia constante.
     * DIP: corte limpio para estilos que chocan; la saliente se apaga y la entrante llega casi sin solape.
     */
    enum class Kind { BEATMATCH, CROSSFADE, DIP }

    val mixEndMs: Long get() = mixStartMs + mixDurationMs
}

/** Lógica pura (sin Android) que decide cómo y cuándo mezclar dos pistas. */
object MixPlanner {

    const val FALLBACK_CROSSFADE_MS = 8_000L

    /** Canciones afines pero sin tempo compatible: fundido más corto que el de respaldo (no hay ritmo que cuadrar). */
    private const val BLEND_NO_TEMPO_MS = 6_000L

    /** Fundido suave: de 4 s (afinidad justa) a 7 s (casi mezcla DJ). */
    private const val SMOOTH_MIN_MS = 4_000L
    private const val SMOOTH_MAX_MS = 7_000L

    /** Corte limpio entre estilos que chocan. */
    private const val DIP_MS = 2_000L

    private const val MIN_MIX_MS = 6_000.0
    private const val MAX_MIX_MS = 14_000.0
    private const val MAX_SPEED_DELTA = 0.08
    private const val MIN_AVAILABLE_MS = 2_000.0
    private const val MAX_PREROLL_BEATS = 8
    private const val MIN_CLASSIC_MS = 120L
    private const val MAX_CLASSIC_MS = 12_000L
    private val OCTAVES = doubleArrayOf(0.5, 1.0, 2.0)

    /** ¿Este veredicto necesita conocer el tempo de la canción entrante? (solo la mezcla DJ al ritmo) */
    fun needsIntro(verdict: TransitionVerdict?): Boolean =
        verdict == null || verdict.style == TransitionStyle.DJ_BLEND

    /**
     * @param verdict lo que decidió la IA del AutoMix para este par de canciones. Null = no hay IA (sin modelo):
     *   comportamiento clásico (mezcla al ritmo si el tempo cuadra, si no fundido de 8 s).
     * @param earliestStartMs cuánto se puede adelantar el inicio de la mezcla. Por defecto, la ventana de 15 s del análisis
     *   clásico; con la rejilla de Beat This! (que cubre toda la canción) se puede llegar hasta el outro real.
     */
    fun plan(
        durationMs: Long,
        outro: OutroAnalysis?,
        intro: IntroAnalysis?,
        mode: MixMode,
        crossfadeSeconds: Int,
        verdict: TransitionVerdict? = null,
        earliestStartMs: Double? = null,
    ): MixPlan {
        val effectiveEnd = outro?.effectiveEndMs
        if (mode == MixMode.CROSSFADE) {
            return crossfade(durationMs, effectiveEnd, crossfadeSeconds * 1000L)
        }
        return when (verdict?.style) {
            null -> beatmatch(durationMs, outro, intro, earliestStartMs)
                ?: crossfade(durationMs, effectiveEnd, FALLBACK_CROSSFADE_MS)

            TransitionStyle.DJ_BLEND -> beatmatch(durationMs, outro, intro, earliestStartMs)
                ?: crossfade(durationMs, effectiveEnd, BLEND_NO_TEMPO_MS)

            TransitionStyle.SMOOTH_FADE -> crossfade(durationMs, effectiveEnd, smoothFadeMs(verdict.score))

            TransitionStyle.DIP -> dip(durationMs, effectiveEnd)
        }
    }

    /** Duración del fundido suave según lo bien que encajan (más afinidad, más largo). */
    fun smoothFadeMs(score: Float): Long {
        val span = TransitionAdvisor.DJ_THRESHOLD - TransitionAdvisor.FADE_THRESHOLD
        val k = ((score - TransitionAdvisor.FADE_THRESHOLD) / span).coerceIn(0f, 1f)
        return (SMOOTH_MIN_MS + k * (SMOOTH_MAX_MS - SMOOTH_MIN_MS)).toLong()
    }

    /** Corte limpio: los últimos ~2 s de la canción (hasta donde hay sonido). */
    fun dip(durationMs: Long, effectiveEndMs: Double?): MixPlan {
        val end = min(durationMs.toDouble(), effectiveEndMs ?: durationMs.toDouble()).toLong()
        val length = min(DIP_MS, max(MIN_CLASSIC_MS, end))
        val start = max(0L, end - length)
        return MixPlan(
            kind = MixPlan.Kind.DIP,
            mixStartMs = start,
            mixDurationMs = max(MIN_CLASSIC_MS, end - start),
            incomingStartMs = 0L,
            incomingSpeed = 1f,
            outGrid = null,
            inGrid = null,
        )
    }

    fun crossfade(durationMs: Long, effectiveEndMs: Double?, requestedMs: Long): MixPlan {
        val wanted = requestedMs.coerceIn(MIN_CLASSIC_MS, MAX_CLASSIC_MS)
        val end = min(durationMs.toDouble(), effectiveEndMs ?: durationMs.toDouble()).toLong()
        val start = max(0L, end - wanted)
        return MixPlan(
            kind = MixPlan.Kind.CROSSFADE,
            mixStartMs = start,
            mixDurationMs = max(MIN_CLASSIC_MS, end - start),
            incomingStartMs = 0L,
            incomingSpeed = 1f,
            outGrid = null,
            inGrid = null,
        )
    }

    private fun beatmatch(durationMs: Long, outro: OutroAnalysis?, intro: IntroAnalysis?, earliestStartMs: Double? = null): MixPlan? {
        if (outro == null || intro == null) return null
        val outBeat = outro.beat ?: return null
        val inBeat = intro.beat ?: return null
        val effectiveEnd = min(outro.effectiveEndMs, durationMs.toDouble())

        // Octava del tempo entrante (0.5x / 1x / 2x) con el menor ajuste de velocidad
        var bestOctave = 0.0
        var bestSpeed = 1.0
        var bestDeviation = Double.MAX_VALUE
        for (octave in OCTAVES) {
            val speed = outBeat.bpm / (inBeat.bpm * octave)
            if (abs(speed - 1.0) > MAX_SPEED_DELTA) continue
            val deviation = abs(ln(speed))
            if (deviation < bestDeviation) {
                bestDeviation = deviation
                bestOctave = octave
                bestSpeed = speed
            }
        }
        if (bestOctave == 0.0) return null

        val periodOut = outBeat.periodMs
        val rawMix = (16.0 * periodOut).coerceIn(MIN_MIX_MS, MAX_MIX_MS)
        // Número PAR de pulsos: el punto medio (intercambio de graves) cae justo en un pulso
        var mixMs = max(1, ((rawMix / periodOut) / 2.0).roundToInt()) * 2 * periodOut

        val windowStart = max(0L, durationMs - BpmAnalyzer.WINDOW_MS).toDouble()
        val minStart = earliestStartMs ?: (windowStart + 1000.0)
        val candidate = outro.outroStartMs ?: (effectiveEnd - mixMs)

        // Alinear al pulso saliente inmediatamente anterior (o igual) al candidato
        val k = floor((candidate - outBeat.refBeatMs) / periodOut)
        var start = outBeat.refBeatMs + k * periodOut
        while (start < minStart) start += periodOut

        val available = effectiveEnd - start
        if (available < MIN_AVAILABLE_MS) return null
        if (available < mixMs) {
            val beats = (floor(available / periodOut).toInt() / 2) * 2
            if (beats < 2) return null
            mixMs = beats * periodOut
        }
        if (mixMs < MIN_AVAILABLE_MS) return null

        // Entrante: arranca en un pulso de su rejilla, con hasta 8 pulsos de pre-roll antes del primer golpe fuerte
        val effectivePeriodIn = inBeat.periodMs / bestOctave
        val firstBeat = intro.firstStrongBeatMs ?: inBeat.refBeatMs
        val preroll = min(floor(firstBeat / effectivePeriodIn).toInt(), MAX_PREROLL_BEATS)
        val incomingStart = max(0.0, firstBeat - preroll * effectivePeriodIn)

        return MixPlan(
            kind = MixPlan.Kind.BEATMATCH,
            mixStartMs = start.roundToLong(),
            mixDurationMs = mixMs.roundToLong(),
            incomingStartMs = incomingStart.roundToLong(),
            incomingSpeed = bestSpeed.toFloat(),
            outGrid = GridRef(outBeat.refBeatMs, periodOut),
            inGrid = GridRef(firstBeat, effectivePeriodIn),
        )
    }

    /**
     * Error de fase en ms de reloj (positivo = el entrante va adelantado respecto al pulso saliente).
     * Se compara la posición dentro del pulso de cada pista.
     */
    fun phaseErrorMs(plan: MixPlan, outPosMs: Double, inPosMs: Double): Double? {
        val out = plan.outGrid ?: return null
        val inn = plan.inGrid ?: return null
        val phaseOut = frac((outPosMs - out.refMs) / out.periodMs)
        val phaseIn = frac((inPosMs - inn.refMs) / inn.periodMs)
        var d = phaseIn - phaseOut
        if (d > 0.5) d -= 1.0
        if (d < -0.5) d += 1.0
        return d * out.periodMs
    }

    private fun frac(v: Double): Double = v - floor(v)
}
