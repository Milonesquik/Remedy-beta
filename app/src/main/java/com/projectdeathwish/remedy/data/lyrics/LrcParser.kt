package com.projectdeathwish.remedy.data.lyrics

import com.projectdeathwish.remedy.domain.model.LyricLine
import com.projectdeathwish.remedy.domain.model.LyricWord
import com.projectdeathwish.remedy.domain.model.Lyrics

/**
 * Parser de .lrc:
 * - `[mm:ss.xx]texto`, varias marcas al inicio de la misma línea y `[offset:±ms]`.
 * - LRC mejorado (palabra por palabra): `[00:10.00]<00:10.00>Hola <00:10.50>mundo <00:11.00>`.
 * - Variante con corchetes en cada palabra: `[00:10.00]Hola [00:10.50]mundo [00:11.00]` y coros entre paréntesis
 *   `([00:18.24]For [00:18.45]just [00:19.01])`, aunque la primera marca no esté al principio de la línea.
 * - Voces: un prefijo `v1:` / `v2:` (o `M:` / `F:` / `D:` para dúo) al inicio del texto indica quién canta.
 * - Una línea entera entre paréntesis se trata como coro (voz de fondo).
 * - Varias líneas en una misma marca: las líneas SIN marca de tiempo que van justo debajo de una línea con marca (sin
 *   línea en blanco de por medio) se unen a ella como renglones siguientes. Así una estrofa de 2 o 3 renglones con una
 *   sola marca se lee entera, en vez de perderse todo salvo el primer renglón.
 * Si no hay tiempos, devuelve la letra sin sincronizar.
 */
object LrcParser {
    private val timeTag = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    private val wordTag = Regex("""<(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?>""")
    private val metaTag = Regex("""^\[([A-Za-z#]+):(.*)]$""")
    private val voicePrefix = Regex("""^(?:[vV](\d{1,4})|([MFDmfd]))\s*:\s*""")

    fun parse(text: String): Lyrics? {
        var offsetMs = 0L
        val timed = ArrayList<LyricLine>()
        val plain = ArrayList<LyricLine>()
        // Posiciones (en `timed`) de la última línea con marca: a ellas se unen los renglones sin marca que sigan
        var lastTimed: IntRange = IntRange.EMPTY

        for (raw in text.lineSequence()) {
            val line = raw.trim().removePrefix("﻿")
            if (line.isEmpty()) {
                lastTimed = IntRange.EMPTY
                continue
            }

            // Marcas de tiempo del principio: [01:02.00][01:30.00]texto
            val starts = ArrayList<Long>()
            var rest = line
            while (rest.startsWith("[")) {
                val match = timeTag.find(rest)?.takeIf { it.range.first == 0 } ?: break
                starts += LyricTiming.toMs(match.groupValues[1], match.groupValues[2], match.groupValues[3])
                rest = rest.substring(match.range.last + 1)
            }

            // La primera marca puede no estar al principio: "([00:18.24]For [00:18.45]just ...)"
            if (starts.isEmpty() && !metaTag.matches(line)) {
                val first = timeTag.find(line)
                if (first != null) {
                    starts += LyricTiming.toMs(first.groupValues[1], first.groupValues[2], first.groupValues[3])
                    rest = line.substring(0, first.range.first) + line.substring(first.range.last + 1)
                }
            }
            // Las demás marcas [mm:ss.xx] dentro del texto son tiempos de palabra: se tratan como <mm:ss.xx>
            if (starts.isNotEmpty()) {
                rest = timeTag.replace(rest) { m ->
                    val frac = m.groupValues[3]
                    "<${m.groupValues[1]}:${m.groupValues[2]}${if (frac.isNotEmpty()) ".$frac" else ""}>"
                }
            }

            if (starts.isEmpty()) {
                val meta = metaTag.find(line)
                if (meta != null) {
                    if (meta.groupValues[1].equals("offset", ignoreCase = true)) {
                        offsetMs = meta.groupValues[2].trim().removePrefix("+").toLongOrNull() ?: 0L
                    }
                    lastTimed = IntRange.EMPTY
                } else {
                    val parsed = buildLine(line, startMs = 0L, offsetMs = 0L, allowWords = false)
                    if (parsed.text.isNotEmpty()) {
                        if (lastTimed.isEmpty()) {
                            plain += parsed
                        } else {
                            // Renglón siguiente de la línea con marca (las que traen tiempo por palabra no se tocan)
                            for (i in lastTimed) {
                                val target = timed[i]
                                if (target.words.isEmpty()) timed[i] = target.copy(text = target.text + "\n" + parsed.text)
                            }
                        }
                    }
                }
                continue
            }

            // El offset puede aparecer después de algunas líneas en archivos mal formados: se aplica al final
            val firstIndex = timed.size
            for (start in starts) {
                timed += buildLine(rest, start, 0L, allowWords = starts.size == 1)
            }
            lastTimed = firstIndex until timed.size
        }

        if (timed.isNotEmpty()) {
            val shifted = if (offsetMs != 0L) timed.map { it.shifted(-offsetMs) } else timed
            return Lyrics(LyricTiming.finalize(shifted.sortedBy { it.timeMs }), synced = true)
        }
        if (plain.isNotEmpty()) return Lyrics(plain, synced = false)
        return null
    }

    private fun LyricLine.shifted(deltaMs: Long): LyricLine = copy(
        timeMs = (timeMs + deltaMs).coerceAtLeast(0L),
        endMs = if (endMs >= 0L) (endMs + deltaMs).coerceAtLeast(0L) else endMs,
        words = words.map { it.copy(startMs = (it.startMs + deltaMs).coerceAtLeast(0L), endMs = if (it.endMs >= 0L) (it.endMs + deltaMs).coerceAtLeast(0L) else it.endMs) },
    )

    private fun buildLine(content: String, startMs: Long, offsetMs: Long, allowWords: Boolean): LyricLine {
        var body = content.trim()
        var agent = 0
        voicePrefix.find(body)?.let { m ->
            agent = LyricTiming.agentFromPrefix(m.groups[1]?.value, m.groups[2]?.value)
            body = body.substring(m.range.last + 1)
        }

        // Una sola "palabra" (p. ej. una marca de fin al final de la línea) no es tiempo por palabra: línea por línea
        val words = if (allowWords && wordTag.containsMatchIn(body)) {
            parseWords(body, startMs, offsetMs).takeIf { it.size >= 2 } ?: emptyList()
        } else {
            emptyList()
        }
        val text = if (words.isNotEmpty()) {
            words.joinToString("") { it.text }
        } else {
            wordTag.replace(body, "").replace(Regex("\\s+"), " ").trim()
        }
        val background = text.length > 2 && text.startsWith("(") && text.endsWith(")")
        return LyricLine(
            timeMs = (startMs - offsetMs).coerceAtLeast(0L),
            text = text,
            words = words,
            agent = agent,
            background = background,
        )
    }

    /** Parte `<t>palabra <t>palabra <t>` en palabras con inicio y fin (el fin es el tiempo de la etiqueta siguiente). */
    private fun parseWords(body: String, lineStart: Long, offsetMs: Long): List<LyricWord> {
        val tags = wordTag.findAll(body).toList()
        if (tags.isEmpty()) return emptyList()

        class Entry(val time: Long, val text: String)

        val entries = ArrayList<Entry>()
        val lead = body.substring(0, tags.first().range.first)
        if (lead.isNotBlank()) entries += Entry(lineStart, lead)
        for ((k, tag) in tags.withIndex()) {
            val time = LyricTiming.toMs(tag.groupValues[1], tag.groupValues[2], tag.groupValues[3]) - offsetMs
            val end = tags.getOrNull(k + 1)?.range?.first ?: body.length
            entries += Entry(time.coerceAtLeast(0L), body.substring(tag.range.last + 1, end))
        }

        val words = ArrayList<LyricWord>()
        for ((i, entry) in entries.withIndex()) {
            if (entry.text.isBlank()) continue
            val end = entries.getOrNull(i + 1)?.time ?: -1L
            words += LyricWord(entry.time, if (end >= entry.time) end else -1L, entry.text)
        }
        if (words.isEmpty()) return words
        words[0] = words[0].copy(text = words[0].text.trimStart())
        words[words.lastIndex] = words.last().copy(text = words.last().text.trimEnd())
        return words
    }
}
