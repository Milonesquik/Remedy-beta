package com.projectdeathwish.remedy.audio.automix

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow

/** Cómo debe sonar el paso de una canción a la siguiente. */
enum class TransitionStyle {
    /** Canciones afines: mezcla larga de DJ (al ritmo si el tempo lo permite). */
    DJ_BLEND,

    /** Afinidad media o dudosa: fundido suave de unos segundos. */
    SMOOTH_FADE,

    /** Estilos o energías que chocan: no se solapan; la primera se apaga y entra la siguiente (~2 s). */
    DIP,
}

data class TransitionVerdict(
    val style: TransitionStyle,
    /** 0..1: qué tanto encajan las dos canciones. */
    val score: Float,
    val fromLabel: String,
    val toLabel: String,
    /** Motivo en una frase corta (para depurar y para la interfaz). */
    val reason: String,
) {
    /** Texto para el reproductor mientras dura la mezcla. */
    val uiLabel: String
        get() {
            val how = when (style) {
                TransitionStyle.DJ_BLEND -> "mezcla DJ"
                TransitionStyle.SMOOTH_FADE -> "fundido suave"
                TransitionStyle.DIP -> "corte limpio"
            }
            return "$fromLabel → $toLabel · $how"
        }
}

/**
 * El "cerebro" de la mezcla. Junta lo que dijo cada modelo:
 *  - género (etiquetas del archivo): rock ↔ metal encajan, cumbia ↔ balada no;
 *  - Beat This!: ¿los tempos son compatibles (incluida la mitad/el doble)?;
 *  - Demucs: ¿se parecen en textura (batería/bajo/voz/resto) y chocarían dos voces?;
 *  - energía del final de una vs. el arranque de la otra (veto si el salto es enorme).
 * Sin etiqueta de género en alguna de las dos, decide solo por sonido y es más prudente. Lógica pura.
 */
object TransitionAdvisor {

    const val DJ_THRESHOLD = 0.66f
    const val FADE_THRESHOLD = 0.38f

    /** Salto de energía (final de una vs. arranque de la otra) a partir del cual se veta el solape. */
    private const val ENERGY_VETO = 0.45f

    /** Sin género, el mejor puntaje posible se recorta un poco: sin esa pista no se arriesga tanto. */
    private const val NO_GENRE_FACTOR = 0.95f

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** 1 = tempos iguales (o a la mitad/el doble); 0 = incompatibles. Null si falta algún tempo. */
    fun tempoSimilarity(bpmA: Float, bpmB: Float): Float? {
        if (bpmA <= 0f || bpmB <= 0f) return null
        val dev = doubleArrayOf(0.5, 1.0, 2.0).minOf { abs(ln(bpmA / (bpmB * it))) }.toFloat()
        return 1f - smoothstep(0.03f, 0.18f, dev)
    }

    /** Dos voces a la vez: la saliente aún canta al final y la entrante ya canta al principio. */
    fun vocalClash(out: StemWindow?, inn: StemWindow?): Boolean {
        if (out == null || inn == null) return false
        val outSings = out.vocalActive > 0.35f && out.vocalLastMs != null && out.endMs - out.vocalLastMs <= 4_000
        val innSings = inn.vocalActive > 0.35f && inn.vocalFirstMs != null && inn.vocalFirstMs - inn.startMs <= 4_000
        return outSings && innSings
    }

    fun advise(out: TrackAnalysis, inn: TrackAnalysis): TransitionVerdict {
        val energyGap = abs(out.energyOut - inn.energyIn)
        val energySim = 1f - smoothstep(0.10f, 0.50f, energyGap)
        val tempoSim = tempoSimilarity(out.bpm, inn.bpm)
        val textureSim = if (out.stemsOut != null && inn.stemsIn != null) {
            1f - smoothstep(0.10f, 0.60f, StemAnalysis.distance(out.stemsOut, inn.stemsIn))
        } else {
            null
        }
        val clash = vocalClash(out.stemsOut, inn.stemsIn)

        // Parecido de sonido: tempo y textura a partes iguales (o solo el que se tenga)
        val soundParts = listOfNotNull(tempoSim, textureSim)
        val soundSim = if (soundParts.isEmpty()) null else soundParts.average().toFloat()

        val genreKnown = out.genreKnown && inn.genreKnown
        val genreSim = if (genreKnown) GenreAffinity.expected(out.families, inn.families) else null

        var score = if (genreSim != null) {
            genreSim.pow(0.8f) * (0.40f + 0.35f * energySim + 0.25f * (soundSim ?: 0.6f))
        } else {
            // Sin etiquetas: solo el sonido. Si ni siquiera hay tempo ni stems, solo la energía y con tope bajo.
            val base = if (soundSim != null) 0.4f * energySim + 0.6f * soundSim else 0.75f * energySim
            base * NO_GENRE_FACTOR
        }
        if (clash) score *= 0.85f
        if (energyGap > ENERGY_VETO) score = min(score, FADE_THRESHOLD - 0.01f)
        // Sin género y con tempos incompatibles no se arriesga una mezcla DJ
        if (genreSim == null && tempoSim != null && tempoSim < 0.3f) score = min(score, DJ_THRESHOLD - 0.01f)

        val style = when {
            score >= DJ_THRESHOLD -> TransitionStyle.DJ_BLEND
            score >= FADE_THRESHOLD -> TransitionStyle.SMOOTH_FADE
            else -> TransitionStyle.DIP
        }

        val reason = when {
            style != TransitionStyle.DJ_BLEND && energyGap > ENERGY_VETO -> "energía muy distinta"
            style != TransitionStyle.DJ_BLEND && genreSim != null && genreSim < 0.45f -> "géneros distintos"
            style != TransitionStyle.DJ_BLEND && clash -> "dos voces a la vez"
            style != TransitionStyle.DJ_BLEND && tempoSim != null && tempoSim < 0.3f -> "tempos incompatibles"
            style == TransitionStyle.DJ_BLEND && genreSim != null && genreSim > 0.85f -> "mismo género"
            style == TransitionStyle.DJ_BLEND && genreSim != null -> "géneros afines"
            style == TransitionStyle.DJ_BLEND -> "suenan parecido"
            genreSim == null -> "sin género en las etiquetas, por sonido"
            else -> "afinidad media"
        }
        return TransitionVerdict(style, score, out.label, inn.label, reason)
    }

    /** Veredicto prudente cuando no se pudo analizar a tiempo (p. ej. el análisis tardó demasiado). */
    fun cautious(reason: String): TransitionVerdict =
        TransitionVerdict(TransitionStyle.SMOOTH_FADE, 0.5f, "—", "—", reason)
}
