package com.projectdeathwish.remedy.data.lyrics

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.projectdeathwish.remedy.domain.model.LyricLine
import com.projectdeathwish.remedy.domain.model.LyricWord
import com.projectdeathwish.remedy.domain.model.Lyrics
import com.projectdeathwish.remedy.domain.model.Song
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.Charset

/**
 * Lee la letra que viene DENTRO del archivo de audio, sin librerías externas:
 * - MP3 / WAV con ID3v2: USLT (letra), SYLT (letra sincronizada, en ms) y TXXX "LYRICS".
 * - FLAC: comentarios Vorbis LYRICS / UNSYNCEDLYRICS / SYNCEDLYRICS.
 * - M4A / MP4: átomo ©lyr.
 * El texto puede ser LRC (con o sin palabra por palabra), TTML o letra plana: se interpreta igual que un archivo.
 */
class EmbeddedLyricsReader(private val context: Context) {

    fun read(song: Song): Lyrics? {
        return try {
            val pfd = context.contentResolver.openFileDescriptor(Uri.parse(song.uriString), "r") ?: return null
            ParcelFileDescriptor.AutoCloseInputStream(pfd).use { stream ->
                readFrom(Source(stream.channel))
            }
        } catch (e: Exception) {
            null
        }
    }

    // ------------------------------------------------------------------ acceso aleatorio

    private class Source(private val channel: FileChannel) {
        val size: Long = channel.size()

        fun read(position: Long, length: Int): ByteArray? {
            if (position < 0L || length < 0 || position + length > size) return null
            val buffer = ByteBuffer.allocate(length)
            var pos = position
            while (buffer.hasRemaining()) {
                val n = channel.read(buffer, pos)
                if (n <= 0) return null
                pos += n
            }
            return buffer.array()
        }
    }

    private fun readFrom(source: Source): Lyrics? {
        val head = source.read(0L, 12) ?: return null
        return when {
            head.startsWith("ID3") -> {
                val id3 = parseId3(source, 0L)
                if (id3 != null) {
                    id3
                } else {
                    // Algunos FLAC llevan una etiqueta ID3 delante
                    val after = 10L + synchsafe(head, 6)
                    if (source.read(after, 4)?.startsWith("fLaC") == true) readFlac(source, after) else null
                }
            }
            head.startsWith("fLaC") -> readFlac(source, 0L)
            head.startsWith("RIFF") && String(head, 8, 4, Charsets.ISO_8859_1) == "WAVE" -> readWav(source)
            String(head, 4, 4, Charsets.ISO_8859_1) == "ftyp" -> readMp4(source)
            else -> null
        }
    }

    private fun ByteArray.startsWith(text: String): Boolean {
        if (size < text.length) return false
        for (i in text.indices) if (this[i] != text[i].code.toByte()) return false
        return true
    }

    // ------------------------------------------------------------------ ID3v2 (MP3, WAV)

    private fun parseId3(source: Source, offset: Long): Lyrics? {
        val header = source.read(offset, 10) ?: return null
        if (!header.startsWith("ID3")) return null
        val major = header[3].toInt() and 0xFF
        if (major !in 2..4) return null
        val flags = header[5].toInt() and 0xFF
        val size = synchsafe(header, 6)
        if (size <= 0 || size > MAX_TAG_BYTES) return null
        var tag = source.read(offset + 10, size) ?: return null
        if (flags and 0x80 != 0 && major < 4) tag = unsynchronize(tag)

        var p = 0
        if (flags and 0x40 != 0 && tag.size >= 4) {
            p = when (major) {
                3 -> 4 + int32(tag, 0)
                4 -> synchsafe(tag, 0)
                else -> 0
            }
        }
        val idLength = if (major == 2) 3 else 4
        val headerLength = if (major == 2) 6 else 10

        val candidates = ArrayList<Lyrics>()
        while (p + headerLength <= tag.size) {
            if (tag[p].toInt() == 0) break
            val id = String(tag, p, idLength, Charsets.ISO_8859_1)
            val frameSize = when (major) {
                2 -> int24(tag, p + 3)
                3 -> int32(tag, p + 4)
                else -> synchsafe(tag, p + 4)
            }
            val frameFlags = if (major == 2) 0 else ((tag[p + 8].toInt() and 0xFF) shl 8) or (tag[p + 9].toInt() and 0xFF)
            val start = p + headerLength
            val end = start + frameSize
            if (frameSize < 0 || end > tag.size) break
            p = end

            val wanted = id == "USLT" || id == "USL" || id == "SYLT" || id == "SLT" || id == "TXXX" || id == "TXX"
            if (!wanted) continue

            var body = tag.copyOfRange(start, end)
            when (major) {
                3 -> {
                    if (frameFlags and 0x00C0 != 0) continue // comprimido o cifrado
                    if (frameFlags and 0x0020 != 0 && body.isNotEmpty()) body = body.copyOfRange(1, body.size)
                }
                4 -> {
                    if (frameFlags and 0x000C != 0) continue // comprimido o cifrado
                    if (frameFlags and 0x0002 != 0) body = unsynchronize(body)
                    if (frameFlags and 0x0040 != 0 && body.isNotEmpty()) body = body.copyOfRange(1, body.size)
                    if (frameFlags and 0x0001 != 0 && body.size >= 4) body = body.copyOfRange(4, body.size)
                }
            }

            when (id) {
                "USLT", "USL" -> decodeUslt(body)?.let { text -> LyricsFormats.parse(text)?.let { candidates += it } }
                "SYLT", "SLT" -> decodeSylt(body)?.let { candidates += it }
                else -> decodeTxxx(body)?.let { text -> LyricsFormats.parse(text)?.let { candidates += it } }
            }
        }
        return best(candidates)
    }

    private fun decodeUslt(body: ByteArray): String? {
        if (body.size < 5) return null
        val encoding = body[0].toInt() and 0xFF
        val term = findTerminator(body, 4, encoding) ?: return null
        val text = decode(body, term.first + term.second, body.size, encoding).trim('\u0000', ' ', '\n', '\r')
        return text.ifEmpty { null }
    }

    /** TXXX: [codificación][descripción][0][valor]. Solo vale si la descripción habla de "lyrics". */
    private fun decodeTxxx(body: ByteArray): String? {
        if (body.size < 3) return null
        val encoding = body[0].toInt() and 0xFF
        val term = findTerminator(body, 1, encoding) ?: return null
        val description = decode(body, 1, term.first, encoding).uppercase()
        if (!description.contains("LYRIC")) return null
        val text = decode(body, term.first + term.second, body.size, encoding).trim('\u0000', ' ', '\n', '\r')
        return text.ifEmpty { null }
    }

    /** SYLT: letra sincronizada con tiempos en milisegundos (formato 2). Cada entrada es una línea o una sílaba. */
    private fun decodeSylt(body: ByteArray): Lyrics? {
        if (body.size < 8) return null
        val encoding = body[0].toInt() and 0xFF
        val timestampFormat = body[4].toInt() and 0xFF
        if (timestampFormat != 2) return null // tiempos en fotogramas MPEG: no se pueden pasar a ms sin más datos
        val descriptor = findTerminator(body, 6, encoding) ?: return null
        var pos = descriptor.first + descriptor.second

        class Entry(val time: Long, val text: String)

        val entries = ArrayList<Entry>()
        while (pos < body.size) {
            val term = findTerminator(body, pos, encoding) ?: break
            val text = decode(body, pos, term.first, encoding)
            pos = term.first + term.second
            if (pos + 4 > body.size) break
            val time = int32(body, pos).toLong() and 0xFFFFFFFFL
            pos += 4
            entries += Entry(time, text)
        }
        if (entries.isEmpty()) return null

        val lines = ArrayList<LyricLine>()
        val anyBreak = entries.any { it.text.contains('\n') || it.text.contains('\r') }
        if (!anyBreak) {
            for (e in entries) {
                val text = e.text.trim()
                if (text.isNotEmpty()) lines += LyricLine(e.time, text)
            }
        } else {
            var words = ArrayList<LyricWord>()
            fun flush() {
                if (words.isEmpty()) return
                val first = words.first().startMs
                val text = words.joinToString("") { it.text }.trim()
                if (text.isNotEmpty()) {
                    val timed = if (words.size > 1) {
                        words.toMutableList().also {
                            it[0] = it[0].copy(text = it[0].text.trimStart())
                            it[it.lastIndex] = it.last().copy(text = it.last().text.trimEnd())
                        }
                    } else {
                        emptyList()
                    }
                    lines += LyricLine(first, text, words = timed)
                }
                words = ArrayList()
            }
            for (e in entries) {
                val clean = e.text.replace("\r", "")
                if (clean.startsWith("\n")) flush()
                val text = clean.trim('\n')
                if (text.isNotEmpty()) words += LyricWord(e.time, -1L, text)
                if (clean.endsWith("\n")) flush()
            }
            flush()
        }
        if (lines.isEmpty()) return null
        return Lyrics(LyricTiming.finalize(lines.sortedBy { it.timeMs }), synced = true)
    }

    // ------------------------------------------------------------------ FLAC

    private fun readFlac(source: Source, start: Long): Lyrics? {
        var pos = start + 4
        repeat(64) {
            val header = source.read(pos, 4) ?: return null
            val isLast = header[0].toInt() and 0x80 != 0
            val type = header[0].toInt() and 0x7F
            val length = int24(header, 1)
            if (type == 4 && length in 8..MAX_TAG_BYTES) {
                val block = source.read(pos + 4, length) ?: return null
                return parseVorbisComments(block)
            }
            if (isLast) return null
            pos += 4L + length
        }
        return null
    }

    private fun parseVorbisComments(block: ByteArray): Lyrics? {
        if (block.size < 8) return null
        var pos = 4 + le32(block, 0)
        if (pos < 0 || pos + 4 > block.size) return null
        val count = le32(block, pos)
        pos += 4
        val candidates = ArrayList<Lyrics>()
        var i = 0
        while (i < count && pos + 4 <= block.size) {
            val length = le32(block, pos)
            pos += 4
            if (length < 0 || pos + length > block.size) break
            val entry = String(block, pos, length, Charsets.UTF_8)
            pos += length
            i++
            val eq = entry.indexOf('=')
            if (eq <= 0) continue
            if (entry.substring(0, eq).uppercase().contains("LYRICS")) {
                LyricsFormats.parse(entry.substring(eq + 1))?.let { candidates += it }
            }
        }
        return best(candidates)
    }

    // ------------------------------------------------------------------ MP4 / M4A

    private fun readMp4(source: Source): Lyrics? =
        findMp4Lyrics(source, 0L, source.size, 0)?.let { LyricsFormats.parse(it) }

    private fun findMp4Lyrics(source: Source, start: Long, end: Long, depth: Int): String? {
        if (depth > 6) return null
        var pos = start
        while (pos + 8 <= end) {
            val head = source.read(pos, 8) ?: return null
            var size = int32(head, 0).toLong() and 0xFFFFFFFFL
            val type = String(head, 4, 4, Charsets.ISO_8859_1)
            var headerLength = 8
            if (size == 1L) {
                val extended = source.read(pos + 8, 8) ?: return null
                size = (int32(extended, 0).toLong() shl 32) or (int32(extended, 4).toLong() and 0xFFFFFFFFL)
                headerLength = 16
            } else if (size == 0L) {
                size = end - pos
            }
            if (size < headerLength || pos + size > end) return null
            val bodyStart = pos + headerLength
            val bodyEnd = pos + size
            when (type) {
                "moov", "udta", "ilst" -> findMp4Lyrics(source, bodyStart, bodyEnd, depth + 1)?.let { return it }
                "meta" -> findMp4Lyrics(source, bodyStart + 4, bodyEnd, depth + 1)?.let { return it } // "meta" lleva versión y flags
                "©lyr" -> {
                    val dataHead = source.read(bodyStart, 8)
                    if (dataHead != null && String(dataHead, 4, 4, Charsets.ISO_8859_1) == "data") {
                        val dataSize = int32(dataHead, 0)
                        if (dataSize in 17..MAX_TAG_BYTES) {
                            val text = source.read(bodyStart + 16, dataSize - 16)
                            if (text != null) return String(text, Charsets.UTF_8).trim('\u0000', ' ', '\n', '\r').ifEmpty { null }
                        }
                    }
                }
            }
            pos += size
        }
        return null
    }

    // ------------------------------------------------------------------ WAV

    private fun readWav(source: Source): Lyrics? {
        var pos = 12L
        repeat(200) {
            val head = source.read(pos, 8) ?: return null
            val id = String(head, 0, 4, Charsets.ISO_8859_1)
            val length = le32(head, 4).toLong() and 0xFFFFFFFFL
            if (id.equals("id3 ", ignoreCase = true)) return parseId3(source, pos + 8)
            pos += 8L + length + (length and 1L)
        }
        return null
    }

    // ------------------------------------------------------------------ utilidades

    /** Prefiere una letra sincronizada; si no hay, la primera que se entienda. */
    private fun best(candidates: List<Lyrics>): Lyrics? =
        candidates.firstOrNull { it.hasWordTiming } ?: candidates.firstOrNull { it.synced } ?: candidates.firstOrNull()

    private fun charsetFor(encoding: Int): Charset = when (encoding) {
        1 -> Charsets.UTF_16
        2 -> Charsets.UTF_16BE
        3 -> Charsets.UTF_8
        else -> Charsets.ISO_8859_1
    }

    private fun decode(data: ByteArray, from: Int, to: Int, encoding: Int): String =
        if (to <= from) "" else String(data, from, to - from, charsetFor(encoding))

    /** (índice, longitud) del terminador de texto según la codificación; null si no hay. */
    private fun findTerminator(data: ByteArray, from: Int, encoding: Int): Pair<Int, Int>? {
        if (encoding == 1 || encoding == 2) {
            var i = from
            while (i + 1 < data.size) {
                if (data[i].toInt() == 0 && data[i + 1].toInt() == 0) return i to 2
                i += 2
            }
        } else {
            for (i in from until data.size) if (data[i].toInt() == 0) return i to 1
        }
        return null
    }

    /** Deshace la "desincronización" de ID3: 0xFF 0x00 vuelve a ser 0xFF. */
    private fun unsynchronize(data: ByteArray): ByteArray {
        val out = java.io.ByteArrayOutputStream(data.size)
        var i = 0
        while (i < data.size) {
            val b = data[i]
            out.write(b.toInt())
            if (b.toInt() and 0xFF == 0xFF && i + 1 < data.size && data[i + 1].toInt() == 0) i++
            i++
        }
        return out.toByteArray()
    }

    private fun synchsafe(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0x7F) shl 21) or ((b[o + 1].toInt() and 0x7F) shl 14) or
            ((b[o + 2].toInt() and 0x7F) shl 7) or (b[o + 3].toInt() and 0x7F)

    private fun int32(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0xFF) shl 24) or ((b[o + 1].toInt() and 0xFF) shl 16) or
            ((b[o + 2].toInt() and 0xFF) shl 8) or (b[o + 3].toInt() and 0xFF)

    private fun int24(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0xFF) shl 16) or ((b[o + 1].toInt() and 0xFF) shl 8) or (b[o + 2].toInt() and 0xFF)

    private fun le32(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or
            ((b[o + 2].toInt() and 0xFF) shl 16) or ((b[o + 3].toInt() and 0xFF) shl 24)

    private companion object {
        const val MAX_TAG_BYTES = 24 * 1024 * 1024
    }
}
