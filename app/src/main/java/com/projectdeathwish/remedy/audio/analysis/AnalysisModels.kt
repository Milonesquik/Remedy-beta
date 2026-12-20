package com.projectdeathwish.remedy.audio.analysis

/**
 * Rejilla de pulsos detectada en una ventana de audio.
 * `refBeatMs` es el tiempo ABSOLUTO (dentro de la pista) de un pulso de la rejilla.
 */
data class BeatInfo(
    val bpm: Double,
    val periodMs: Double,
    val refBeatMs: Double,
    val confidence: Float,
)

/** Primeros 15 s de la pista: tempo y primer golpe fuerte (`firstStrongBeatMs`, absoluto). */
data class IntroAnalysis(
    val beat: BeatInfo?,
    val firstStrongBeatMs: Double?,
)

/** Últimos 15 s: tempo, fin efectivo del sonido y, si existe, inicio del outro. */
data class OutroAnalysis(
    val beat: BeatInfo?,
    val effectiveEndMs: Double,
    val outroStartMs: Double?,
)
