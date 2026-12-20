package com.projectdeathwish.remedy.audio.automix

import kotlin.math.roundToInt

/** Etiquetas de sección que devuelve LinkSeg, en el orden de sus salidas. */
enum class SegmentLabel { SILENCE, VERSE, CHORUS, INTRO, OUTRO, INST, BRIDGE }

data class Segment(val startMs: Int, val endMs: Int, val label: SegmentLabel)

/**
 * Lo que Demucs "oyó" en un borde de la canción (su inicio o su final) tras separar voz, batería, bajo y resto.
 *
 * @property drums cuota de energía de la batería (0..1; las cuatro cuotas suman ≈ 1)
 * @property vocalActive fracción del tramo en que suena voz (0..1)
 * @property vocalFirstMs primer instante con voz (ms de la pista), null si no hay voz
 * @property vocalLastMs último instante con voz
 */
data class StemWindow(
    val drums: Float,
    val bass: Float,
    val vocals: Float,
    val other: Float,
    val vocalActive: Float,
    val vocalFirstMs: Int?,
    val vocalLastMs: Int?,
    val startMs: Int,
    val endMs: Int,
)

/**
 * Todo lo que el AutoMix sabe de una canción, producto de sus modelos (se calcula una vez y se guarda en caché):
 * Beat This! (pulsos), LinkSeg (estructura), Demucs (stems en los bordes, solo en equipos potentes) y la etiqueta de
 * género del archivo.
 */
data class TrackAnalysis(
    val durationMs: Long,
    /** Género según la etiqueta del archivo (ceros = sin etiqueta o no reconocida). */
    val families: List<Float>,
    val beatsMs: List<Int>,
    val downbeatsMs: List<Int>,
    val segments: List<Segment>,
    val energy: Float,
    val energyIn: Float,
    val energyOut: Float,
    val stemsIn: StemWindow?,
    val stemsOut: StemWindow?,
) {
    init {
        require(families.size == GenreFamily.COUNT) { "families debe tener ${GenreFamily.COUNT} valores" }
    }

    val bpm: Float by lazy { BeatMath.bpm(beatsMs) }
    val beatsPerBar: Int by lazy { BeatMath.beatsPerBar(beatsMs, downbeatsMs) }
    val genreKnown: Boolean get() = families.any { it > 0f }

    val dominant: GenreFamily?
        get() {
            var best = -1
            var bestValue = 0f
            for (i in families.indices) {
                if (families[i] > bestValue) {
                    bestValue = families[i]
                    best = i
                }
            }
            return if (best >= 0) GenreFamily.entries[best] else null
        }

    /** Texto corto para la interfaz: el género si hay etiqueta, si no el tempo, si no un guion. */
    val label: String
        get() = dominant?.label ?: if (bpm > 0f) "${bpm.roundToInt()} BPM" else "—"

    fun encode(): String = buildString {
        append("dur=").append(durationMs).append('\n')
        append("fam=").append(families.joinToString(",")).append('\n')
        append("beats=").append(beatsMs.joinToString(",")).append('\n')
        append("down=").append(downbeatsMs.joinToString(",")).append('\n')
        append("seg=").append(segments.joinToString(";") { "${it.startMs}:${it.endMs}:${it.label.ordinal}" }).append('\n')
        append("en=").append(listOf(energy, energyIn, energyOut).joinToString(",")).append('\n')
        append("sin=").append(stemsIn?.let(::encodeStem) ?: "-").append('\n')
        append("sout=").append(stemsOut?.let(::encodeStem) ?: "-")
    }

    companion object {
        /** Sube este número cuando cambie cómo se calcula el análisis: invalida la caché anterior. */
        const val VERSION = 2

        private fun encodeStem(s: StemWindow) = listOf(
            s.drums, s.bass, s.vocals, s.other, s.vocalActive,
            s.vocalFirstMs ?: -1, s.vocalLastMs ?: -1, s.startMs, s.endMs,
        ).joinToString(",")

        private fun decodeStem(text: String): StemWindow? {
            if (text == "-") return null
            val p = text.split(",")
            if (p.size != 9) throw IllegalArgumentException("stem")
            return StemWindow(
                p[0].toFloat(), p[1].toFloat(), p[2].toFloat(), p[3].toFloat(), p[4].toFloat(),
                p[5].toInt().takeIf { it >= 0 }, p[6].toInt().takeIf { it >= 0 }, p[7].toInt(), p[8].toInt(),
            )
        }

        private fun ints(text: String): List<Int> = if (text.isEmpty()) emptyList() else text.split(",").map { it.toInt() }

        fun decode(text: String): TrackAnalysis? = try {
            val map = text.split('\n').mapNotNull { line ->
                val i = line.indexOf('=')
                if (i <= 0) null else line.substring(0, i) to line.substring(i + 1)
            }.toMap()
            val families = map.getValue("fam").split(",").map { it.toFloat() }
            val energies = map.getValue("en").split(",").map { it.toFloat() }
            val segments = map.getValue("seg").let { s ->
                if (s.isEmpty()) {
                    emptyList()
                } else {
                    s.split(";").map {
                        val p = it.split(":")
                        Segment(p[0].toInt(), p[1].toInt(), SegmentLabel.entries[p[2].toInt()])
                    }
                }
            }
            if (families.size != GenreFamily.COUNT || energies.size != 3) {
                null
            } else {
                TrackAnalysis(
                    durationMs = map.getValue("dur").toLong(),
                    families = families,
                    beatsMs = ints(map.getValue("beats")),
                    downbeatsMs = ints(map.getValue("down")),
                    segments = segments,
                    energy = energies[0],
                    energyIn = energies[1],
                    energyOut = energies[2],
                    stemsIn = decodeStem(map.getValue("sin")),
                    stemsOut = decodeStem(map.getValue("sout")),
                )
            }
        } catch (_: Exception) {
            null
        }
    }
}
