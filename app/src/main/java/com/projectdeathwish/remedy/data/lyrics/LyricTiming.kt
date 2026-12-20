package com.projectdeathwish.remedy.data.lyrics

import com.projectdeathwish.remedy.domain.model.AGENT_BOTH
import com.projectdeathwish.remedy.domain.model.LyricLine
import com.projectdeathwish.remedy.domain.model.LyricWord

/** Utilidades comunes a los parsers (LRC, TTML, etiquetas embebidas). */
internal object LyricTiming {

    /** `[mm:ss.xx]` -> milisegundos. [fraction] son los decimales tal cual aparecen ("5" = 500 ms, "05" = 50 ms). */
    fun toMs(minutes: String, seconds: String, fraction: String): Long {
        val frac = fraction.padEnd(3, '0').take(3).toLongOrNull() ?: 0L
        return (minutes.toLongOrNull() ?: 0L) * 60_000L + (seconds.toLongOrNull() ?: 0L) * 1000L + frac
    }

    /**
     * Rellena los fines que faltan: el de cada palabra es el inicio de la siguiente, y el de cada línea es el fin de
     * su última palabra o el inicio de la línea siguiente. Deja las palabras con inicio <= fin.
     */
    fun finalize(source: List<LyricLine>): List<LyricLine> {
        if (source.isEmpty()) return source
        val lines = mergeTranslations(source).map { withWordSpaces(it) }
        val result = ArrayList<LyricLine>(lines.size)
        for ((index, line) in lines.withIndex()) {
            var nextStart: Long? = null
            var j = index + 1
            while (j < lines.size) {
                if (lines[j].timeMs > line.timeMs) {
                    nextStart = lines[j].timeMs
                    break
                }
                j++
            }
            val fallbackEnd = nextStart ?: (line.timeMs + DEFAULT_LINE_MS)
            var lineEnd = if (line.endMs >= 0L) line.endMs else fallbackEnd
            val words = if (line.words.isEmpty()) {
                line.words
            } else {
                val fixed = ArrayList<LyricWord>(line.words.size)
                for ((i, word) in line.words.withIndex()) {
                    val following = line.words.getOrNull(i + 1)?.startMs
                    var end = if (word.endMs >= word.startMs) word.endMs else (following ?: lineEnd)
                    if (end < word.startMs) end = word.startMs
                    fixed += word.copy(endMs = end)
                }
                if (line.endMs < 0L) lineEnd = fixed.last().endMs
                fixed
            }
            result += line.copy(endMs = lineEnd, words = words)
        }
        return result
    }

    /**
     * .lrc bilingües: la traducción va en una segunda línea con la MISMA marca de tiempo. Se une a la línea anterior
     * como traducción (solo líneas sin palabras ni coros y con texto distinto).
     */
    private fun mergeTranslations(lines: List<LyricLine>): List<LyricLine> {
        val out = ArrayList<LyricLine>(lines.size)
        for (line in lines) {
            val prev = out.lastOrNull()
            if (prev != null && prev.timeMs == line.timeMs && prev.translation == null &&
                prev.words.isEmpty() && line.words.isEmpty() && !prev.background && !line.background &&
                prev.text.isNotBlank() && line.text.isNotBlank() && prev.text != line.text
            ) {
                out[out.lastIndex] = prev.copy(translation = line.text)
            } else {
                out += line
            }
        }
        return out
    }

    /**
     * Algunos archivos (SYLT, LRC palabra por palabra, TTML) guardan cada palabra sin espacios entre ellas y esperan que
     * el reproductor los ponga. Si una línea con varias palabras no tiene NINGÚN espacio entre sus palabras, se añade uno
     * detrás de cada una (menos de la última). Los idiomas que no usan espacios (chino, japonés, coreano, tailandés) se dejan igual.
     */
    private fun withWordSpaces(line: LyricLine): LyricLine {
        val words = line.words
        if (words.size < 2) return line
        if (words.any { w -> w.text.any { it.isWhitespace() } }) return line
        if (words.any { w -> w.text.any { isSpacelessScript(it) } }) return line
        val spaced = words.mapIndexed { i, w -> if (i < words.lastIndex) w.copy(text = w.text + " ") else w }
        return line.copy(words = spaced, text = spaced.joinToString("") { it.text })
    }

    private fun isSpacelessScript(c: Char): Boolean = when (Character.UnicodeScript.of(c.code)) {
        Character.UnicodeScript.HAN,
        Character.UnicodeScript.HIRAGANA,
        Character.UnicodeScript.KATAKANA,
        Character.UnicodeScript.HANGUL,
        Character.UnicodeScript.THAI -> true
        else -> false
    }

    /** "v1" -> 1, "v2" -> 2, "M" -> 1, "F" -> 2, "D" (dúo) -> [AGENT_BOTH]. */
    fun agentFromPrefix(voiceNumber: String?, letter: String?): Int = when {
        voiceNumber != null -> {
            val n = voiceNumber.toIntOrNull() ?: 1
            if (n >= 1000) AGENT_BOTH else n.coerceAtLeast(1)
        }
        letter != null -> when (letter.uppercase()) {
            "M" -> 1
            "F" -> 2
            else -> AGENT_BOTH
        }
        else -> 0
    }

    const val DEFAULT_LINE_MS = 4000L
}
