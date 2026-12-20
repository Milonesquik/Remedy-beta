package com.projectdeathwish.remedy.domain.model

/** Una palabra (o sílaba) con su tiempo, para resaltar palabra por palabra. [text] conserva el espacio final. */
data class LyricWord(val startMs: Long, val endMs: Long, val text: String)

/**
 * Una línea de letra.
 * - [timeMs]: inicio (0 en letras sin sincronizar). [endMs]: fin, -1 si se desconoce.
 * - [words]: vacío si solo hay tiempo por línea. Si hay palabras, [text] es la unión exacta de sus textos.
 * - [agent]: voz que canta. 0 = sin indicar, 1 = voz 1, 2 = voz 2, [AGENT_BOTH] = a dúo.
 * - [background]: coros / voces de fondo (se muestran más pequeños y tenues).
 */
data class LyricLine(
    val timeMs: Long,
    val text: String,
    val endMs: Long = -1L,
    val words: List<LyricWord> = emptyList(),
    val agent: Int = 0,
    val background: Boolean = false,
    /** Traducción de la línea (si el archivo la trae: TTML de Apple o .lrc con la traducción en la misma marca de tiempo). */
    val translation: String? = null,
)

const val AGENT_BOTH = 99

data class Lyrics(
    val lines: List<LyricLine>,
    /** true si las líneas traen tiempos (.lrc / .ttml) y se pueden resaltar al ritmo de la canción. */
    val synced: Boolean,
) {
    val hasWordTiming: Boolean get() = lines.any { it.words.isNotEmpty() }
    val hasTranslation: Boolean get() = lines.any { !it.translation.isNullOrBlank() }
    val hasMultipleVoices: Boolean get() = lines.map { it.agent }.filter { it != 0 }.distinct().size > 1

    /** Índice de la última línea que ya empezó en [positionMs] (-1 antes de la primera). Búsqueda binaria. */
    fun indexAt(positionMs: Long): Int {
        if (!synced || lines.isEmpty()) return -1
        var lo = 0
        var hi = lines.lastIndex
        var result = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].timeMs <= positionMs) {
                result = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return result
    }

    /**
     * Primera línea que sigue sonando en [positionMs] además de [current] (dúos que se solapan).
     * Mira como mucho 3 líneas atrás; si ninguna se solapa devuelve [current].
     */
    fun firstActiveIndex(positionMs: Long, current: Int): Int {
        if (current < 0) return -1
        var first = current
        var i = current - 1
        while (i >= 0 && i >= current - 3) {
            if (lines[i].endMs > positionMs) first = i
            i--
        }
        return first
    }
}
