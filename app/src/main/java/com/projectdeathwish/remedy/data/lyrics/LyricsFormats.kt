package com.projectdeathwish.remedy.data.lyrics

import com.projectdeathwish.remedy.domain.model.Lyrics
import java.io.ByteArrayInputStream

/** Detecta si un texto es TTML (XML) o LRC/plano y lo interpreta. */
object LyricsFormats {

    fun looksLikeXml(bytes: ByteArray): Boolean {
        val head = String(bytes, 0, minOf(bytes.size, 256), Charsets.UTF_8)
        return head.trimStart('﻿', ' ', '\n', '\r', '\t').startsWith("<")
    }

    fun parse(bytes: ByteArray): Lyrics? =
        try {
            if (looksLikeXml(bytes)) {
                TtmlParser.parse(ByteArrayInputStream(bytes))
            } else {
                LrcParser.parse(String(bytes, Charsets.UTF_8))
            }
        } catch (e: Exception) {
            null
        }

    fun parse(text: String): Lyrics? = parse(text.toByteArray(Charsets.UTF_8))
}
