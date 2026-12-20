package com.projectdeathwish.remedy.audio.automix

import com.projectdeathwish.remedy.audio.analysis.BeatInfo
import com.projectdeathwish.remedy.audio.analysis.IntroAnalysis
import com.projectdeathwish.remedy.audio.analysis.OutroAnalysis

/**
 * Lo que los modelos le dicen al planificador de la mezcla (que ya sabe beatmatch/fundidos):
 *  - rejillas de pulso de Beat This! (más fiables que el análisis de 15 s clásico),
 *  - dónde empezar a mezclar la saliente (outro de LinkSeg, o el punto donde ya no canta nadie según Demucs),
 *  - el primer tiempo fuerte de la entrante.
 * Todo en ms de cada pista. Lógica pura.
 */
data class MixHints(
    val outGrid: FittedGrid?,
    val inGrid: FittedGrid?,
    val outroStartMs: Double?,
    val firstStrongBeatMs: Double?,
) {
    /** Sustituye en el análisis clásico de la saliente lo que los modelos saben mejor. */
    fun applyTo(outro: OutroAnalysis): OutroAnalysis = OutroAnalysis(
        beat = outGrid?.toBeatInfo() ?: outro.beat,
        effectiveEndMs = outro.effectiveEndMs,
        outroStartMs = outroStartMs ?: outro.outroStartMs,
    )

    /** Análisis de la entrante hecho solo con los modelos; null si Beat This! no encontró un tempo estable. */
    fun toIntro(): IntroAnalysis? {
        val grid = inGrid ?: return null
        return IntroAnalysis(grid.toBeatInfo(), firstStrongBeatMs ?: grid.refBeatMs)
    }

    /** Hasta dónde hacia atrás se puede extrapolar la rejilla de Beat This! (ajustada a los últimos 15 s) para iniciar la mezcla. */
    fun earliestStartMs(durationMs: Long): Double? =
        if (outGrid != null) maxOf(0L, durationMs - GRID_REACH_MS).toDouble() else null

    private fun FittedGrid.toBeatInfo() = BeatInfo(bpm, periodMs, refBeatMs, CONFIDENCE)

    companion object {
        /** Los modelos no dan una "confianza" como el análisis clásico; el planificador no la usa para decidir. */
        private const val CONFIDENCE = 10f
        private const val GRID_WINDOW_MS = 15_000
        private const val GRID_REACH_MS = 45_000L
        private const val VOCAL_MARGIN_MS = 500
        private const val MIN_TAIL_MS = 4_000

        fun build(out: TrackAnalysis, inn: TrackAnalysis, effectiveEndMs: Double?): MixHints {
            val outGrid = BeatMath.fitGrid(
                out.beatsMs,
                (out.durationMs - GRID_WINDOW_MS).toInt().coerceAtLeast(0),
                out.durationMs.toInt(),
                refAtEnd = true,
            )
            val inGrid = BeatMath.fitGrid(inn.beatsMs, 0, GRID_WINDOW_MS, refAtEnd = false)
            val first = inn.downbeatsMs.firstOrNull() ?: inn.beatsMs.firstOrNull()
            return MixHints(
                outGrid = outGrid,
                inGrid = inGrid,
                outroStartMs = outroStart(out, outGrid, effectiveEndMs),
                firstStrongBeatMs = first?.toDouble(),
            )
        }

        /**
         * Candidato de inicio de la mezcla: el outro de LinkSeg y/o el momento en que termina la voz (Demucs), el más
         * tardío de los dos (nunca encima de la última frase cantada), llevado a un tiempo fuerte.
         */
        fun outroStart(out: TrackAnalysis, grid: FittedGrid?, effectiveEndMs: Double?): Double? {
            val end = effectiveEndMs ?: out.durationMs.toDouble()
            val outroSegment = out.segments
                .lastOrNull { it.label == SegmentLabel.OUTRO && it.startMs >= out.durationMs * 0.6 }
                ?.startMs?.toDouble()
            val vocalFree = out.stemsOut?.vocalLastMs?.let { it + VOCAL_MARGIN_MS.toDouble() }
                ?.takeIf { it + MIN_TAIL_MS <= end }
            var candidate = listOfNotNull(outroSegment, vocalFree).maxOrNull() ?: return null
            if (grid != null && out.downbeatsMs.isNotEmpty()) {
                // El planificador cae en el pulso anterior o igual al candidato: se deja un cuarto de pulso de holgura
                val snapped = out.downbeatsMs.firstOrNull { it >= candidate - grid.periodMs * 0.25 }
                    ?: return null
                candidate = snapped + grid.periodMs * 0.25
            }
            return if (candidate + MIN_TAIL_MS / 2 <= end) candidate else null
        }
    }
}
