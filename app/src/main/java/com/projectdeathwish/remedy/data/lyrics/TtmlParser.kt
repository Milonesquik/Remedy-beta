package com.projectdeathwish.remedy.data.lyrics

import android.util.Xml
import com.projectdeathwish.remedy.domain.model.AGENT_BOTH
import com.projectdeathwish.remedy.domain.model.LyricLine
import com.projectdeathwish.remedy.domain.model.LyricWord
import com.projectdeathwish.remedy.domain.model.Lyrics
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream

/**
 * Parser de TTML (el formato de letras de Apple Music).
 * - Cada `<p begin end>` es una línea; los `<span begin end>` de su interior son palabras o sílabas (palabra por palabra).
 * - `ttm:agent="v1"` (en el `<p>` o en el `<div>`) indica la voz; las voces se numeran por orden de aparición
 *   (`v1000` se toma como "a dúo").
 * - Un `<span ttm:role="x-bg">` son coros / voces de fondo: salen como una línea aparte, más pequeña.
 * Tiempos: `hh:mm:ss.mmm`, `mm:ss.mmm`, `12.5s`, `1500ms`.
 */
object TtmlParser {

    private class SpanState(val begin: Long, val end: Long, val background: Boolean) {
        val text = StringBuilder()
    }

    fun parse(input: InputStream): Lyrics? {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(input, null)

        val lines = ArrayList<LyricLine>()
        val agents = LinkedHashMap<String, Int>()
        var divAgent: String? = null
        var unsyncedFallback = false

        // Traducciones de Apple: <translation><text for="L5">…</text></translation>, enlazadas con <p itunes:key="L5">
        val translations = HashMap<String, String>()
        val keys = ArrayList<String?>()
        var pKey: String? = null
        var tFor: String? = null
        val tText = StringBuilder()

        var inParagraph = false
        var pBegin = -1L
        var pEnd = -1L
        var pAgent: String? = null
        val pText = StringBuilder()
        val mainWords = ArrayList<LyricWord>()
        val bgWords = ArrayList<LyricWord>()
        val spans = ArrayList<SpanState>()

        fun appendSpace() {
            val list = if (spans.any { it.background }) bgWords else mainWords
            if (list.isNotEmpty() && !list.last().text.endsWith(" ")) {
                list[list.lastIndex] = list.last().copy(text = list.last().text + " ")
            }
        }

        fun finishParagraph() {
            val agent = agentIndex(pAgent, agents)

            // Algunos archivos dan los tiempos de los spans relativos al <p>; Apple los da absolutos.
            val firstWordStart = (mainWords.firstOrNull() ?: bgWords.firstOrNull())?.startMs
            val shift = if (pBegin > 0L && firstWordStart != null && firstWordStart < pBegin) pBegin else 0L
            fun fix(words: List<LyricWord>): List<LyricWord> {
                val shifted = words.map {
                    it.copy(
                        startMs = it.startMs + shift,
                        endMs = if (it.endMs >= 0L) it.endMs + shift else -1L,
                        text = collapse(it.text),
                    )
                }.toMutableList()
                if (shifted.isNotEmpty()) {
                    shifted[0] = shifted[0].copy(text = shifted[0].text.trimStart())
                    shifted[shifted.lastIndex] = shifted.last().copy(text = shifted.last().text.trimEnd())
                }
                return shifted
            }

            val main = fix(mainWords)
            val bg = fix(bgWords)

            if (main.isNotEmpty()) {
                keys += pKey
                lines += LyricLine(
                    timeMs = if (pBegin >= 0L) pBegin else main.first().startMs,
                    text = main.joinToString("") { it.text },
                    endMs = pEnd,
                    words = main,
                    agent = agent,
                )
            } else {
                val plainText = collapse(pText.toString()).trim()
                if (plainText.isNotEmpty()) {
                    if (pBegin < 0L) unsyncedFallback = true
                    keys += pKey
                    lines += LyricLine(
                        timeMs = pBegin.coerceAtLeast(0L),
                        text = plainText,
                        endMs = pEnd,
                        agent = agent,
                    )
                }
            }
            if (bg.isNotEmpty()) {
                keys += null
                lines += LyricLine(
                    timeMs = bg.first().startMs,
                    text = bg.joinToString("") { it.text },
                    words = bg,
                    agent = agent,
                    background = true,
                )
            }
        }

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (localName(parser.name)) {
                    "div" -> divAgent = attribute(parser, "agent") ?: divAgent

                    "p" -> {
                        inParagraph = true
                        pText.setLength(0)
                        mainWords.clear()
                        bgWords.clear()
                        spans.clear()
                        pBegin = parseTime(parser.getAttributeValue(null, "begin"))
                        pEnd = parseTime(parser.getAttributeValue(null, "end"))
                        pAgent = attribute(parser, "agent") ?: divAgent
                        pKey = attribute(parser, "key")
                    }

                    "text" -> if (!inParagraph) {
                        tFor = attribute(parser, "for")
                        tText.setLength(0)
                    }

                    "span" -> if (inParagraph) {
                        val role = attribute(parser, "role")
                        spans += SpanState(
                            begin = parseTime(parser.getAttributeValue(null, "begin")),
                            end = parseTime(parser.getAttributeValue(null, "end")),
                            background = role.equals("x-bg", ignoreCase = true) || (spans.lastOrNull()?.background == true),
                        )
                    }

                    "br" -> if (inParagraph) {
                        val target = spans.lastOrNull()?.text ?: pText
                        target.append(' ')
                    }
                }

                XmlPullParser.TEXT -> if (!inParagraph) {
                    if (tFor != null) tText.append(parser.text)
                } else {
                    val text = parser.text
                    val current = spans.lastOrNull()
                    if (text.isBlank()) {
                        // Espacio entre dos palabras: se pega al final de la anterior
                        if (current == null || current.begin < 0L) appendSpace()
                    } else {
                        (current?.text ?: pText).append(text)
                    }
                }

                XmlPullParser.IGNORABLE_WHITESPACE -> if (inParagraph) {
                    val current = spans.lastOrNull()
                    if (current == null || current.begin < 0L) appendSpace()
                }

                XmlPullParser.END_TAG -> when (localName(parser.name)) {
                    "div" -> divAgent = null

                    "text" -> if (!inParagraph && tFor != null) {
                        val translated = collapse(tText.toString()).trim()
                        // Si hay varios idiomas de traducción, se queda el primero
                        if (translated.isNotEmpty()) translations.putIfAbsent(tFor!!, translated)
                        tFor = null
                    }

                    "span" -> if (inParagraph && spans.isNotEmpty()) {
                        val span = spans.removeAt(spans.lastIndex)
                        val text = collapse(span.text.toString())
                        if (text.isNotBlank()) {
                            if (span.begin >= 0L) {
                                val word = LyricWord(span.begin, span.end, text)
                                if (span.background) bgWords += word else mainWords += word
                            } else {
                                // Span sin tiempo: es texto de la línea
                                (spans.lastOrNull()?.text ?: pText).append(text)
                            }
                        }
                    }

                    "p" -> if (inParagraph) {
                        inParagraph = false
                        finishParagraph()
                    }
                }
            }
            event = parser.next()
        }

        if (lines.isEmpty()) return null
        val translated = if (translations.isEmpty()) {
            lines
        } else {
            lines.mapIndexed { i, line ->
                val t = keys.getOrNull(i)?.let { translations[it] }
                if (t.isNullOrBlank()) line else line.copy(translation = t)
            }
        }
        return if (unsyncedFallback) {
            Lyrics(translated, synced = false)
        } else {
            Lyrics(LyricTiming.finalize(translated.sortedBy { it.timeMs }), synced = true)
        }
    }

    private val Whitespace = Regex("\\s+")

    private fun collapse(text: String): String = text.replace(Whitespace, " ")

    private fun localName(name: String?): String = name?.substringAfter(':')?.lowercase() ?: ""

    /** Lee un atributo con o sin prefijo de espacio de nombres (`ttm:agent` o `agent`). */
    private fun attribute(parser: XmlPullParser, local: String): String? {
        for (i in 0 until parser.attributeCount) {
            val name = parser.getAttributeName(i)
            if (name.substringAfter(':').equals(local, ignoreCase = true)) return parser.getAttributeValue(i)
        }
        return null
    }

    private fun agentIndex(name: String?, known: MutableMap<String, Int>): Int {
        val key = name?.trim().orEmpty()
        if (key.isEmpty()) return 0
        val number = Regex("^[vV](\\d+)$").find(key)?.groupValues?.get(1)?.toIntOrNull()
        if (number != null && number >= 1000) return AGENT_BOTH
        return known.getOrPut(key) { known.size + 1 }
    }

    /** Devuelve milisegundos o -1 si no hay/valida. */
    private fun parseTime(value: String?): Long {
        val t = value?.trim().orEmpty()
        if (t.isEmpty()) return -1L
        return try {
            when {
                t.endsWith("ms") -> t.dropLast(2).toDouble().toLong()
                t.endsWith("s") -> (t.dropLast(1).toDouble() * 1000.0).toLong()
                t.contains(':') -> {
                    val parts = t.split(':')
                    var seconds = 0.0
                    for (part in parts) seconds = seconds * 60.0 + part.toDouble()
                    (seconds * 1000.0).toLong()
                }

                else -> (t.toDouble() * 1000.0).toLong()
            }
        } catch (e: NumberFormatException) {
            -1L
        }
    }
}
