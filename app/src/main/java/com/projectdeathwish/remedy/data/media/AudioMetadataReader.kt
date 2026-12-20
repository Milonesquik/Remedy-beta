package com.projectdeathwish.remedy.data.media

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import com.projectdeathwish.remedy.domain.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** Un dato del archivo: [label] y su [value] ya formateado para mostrarse. */
data class MetaEntry(val label: String, val value: String)

/** Un bloque de datos (Etiquetas, Formato de audio, Archivo...). */
data class MetaSection(val title: String, val entries: List<MetaEntry>)

/**
 * Lee TODO lo que el sistema sabe de un archivo de audio: etiquetas (título, artista, género, año...), formato
 * (códec, frecuencia, canales, tasa de bits) y datos del archivo (tamaño, ruta, fechas). Va en Dispatchers.IO.
 */
class AudioMetadataReader(private val context: Context) {

    suspend fun read(song: Song): List<MetaSection> = withContext(Dispatchers.IO) {
        val uri = Uri.parse(song.uriString)
        val tags = mutableListOf<MetaEntry>()
        val format = mutableListOf<MetaEntry>()
        val file = mutableListOf<MetaEntry>()

        // Lo que ya sabe la biblioteca
        tags += MetaEntry("Título", song.title)
        tags += MetaEntry("Artista", song.artist)
        tags += MetaEntry("Álbum", song.album)
        if (song.trackNumber > 0) tags += MetaEntry("Pista", song.trackNumber.toString())

        var mime: String? = null
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            fun tag(label: String, key: Int, into: MutableList<MetaEntry> = tags) {
                val v = retriever.extractMetadata(key)?.trim()
                if (!v.isNullOrBlank()) into += MetaEntry(label, v)
            }
            tag("Artista del álbum", MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
            tag("Compositor", MediaMetadataRetriever.METADATA_KEY_COMPOSER)
            tag("Letrista", MediaMetadataRetriever.METADATA_KEY_WRITER)
            tag("Autor", MediaMetadataRetriever.METADATA_KEY_AUTHOR)
            tag("Género", MediaMetadataRetriever.METADATA_KEY_GENRE)
            tag("Año", MediaMetadataRetriever.METADATA_KEY_YEAR)
            tag("Fecha", MediaMetadataRetriever.METADATA_KEY_DATE)
            tag("Disco", MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER)
            tag("Pista (etiqueta)", MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)
            tag("Pistas del álbum", MediaMetadataRetriever.METADATA_KEY_NUM_TRACKS)
            tag("Compilación", MediaMetadataRetriever.METADATA_KEY_COMPILATION)

            mime = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()?.let {
                format += MetaEntry("Tasa de bits", "${it / 1000} kbps")
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)?.toIntOrNull()?.let {
                    format += MetaEntry("Frecuencia de muestreo", formatHz(it))
                }
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITS_PER_SAMPLE)?.toIntOrNull()?.let {
                    format += MetaEntry("Profundidad", "$it bits")
                }
            }
        } catch (_: Exception) {
            // Sin etiquetas legibles: se muestra lo que haya
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }

        // Formato del primer pista de audio
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val trackMime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (!trackMime.startsWith("audio/")) continue
                mime = trackMime
                if (f.containsKey(MediaFormat.KEY_SAMPLE_RATE) && format.none { it.label == "Frecuencia de muestreo" }) {
                    format += MetaEntry("Frecuencia de muestreo", formatHz(f.getInteger(MediaFormat.KEY_SAMPLE_RATE)))
                }
                if (f.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                    val ch = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    format += MetaEntry("Canales", channelName(ch))
                }
                if (f.containsKey(MediaFormat.KEY_BIT_RATE) && format.none { it.label == "Tasa de bits" }) {
                    format += MetaEntry("Tasa de bits", "${f.getInteger(MediaFormat.KEY_BIT_RATE) / 1000} kbps")
                }
                break
            }
        } catch (_: Exception) {
        } finally {
            try {
                extractor.release()
            } catch (_: Exception) {
            }
        }

        format.add(0, MetaEntry("Formato", codecName(mime, song.displayName)))
        mime?.let { format.add(1, MetaEntry("Tipo MIME", it)) }
        format += MetaEntry("Duración", formatLong(song.durationMs))

        // Archivo
        if (song.displayName.isNotBlank()) file += MetaEntry("Nombre", song.displayName)
        querySize(uri)?.let { file += MetaEntry("Tamaño", formatBytes(it)) }
        song.dataPath?.takeIf { it.isNotBlank() }?.let { file += MetaEntry("Ruta", it) }
        if (song.dateAddedSec > 0) file += MetaEntry("Añadido", formatDate(song.dateAddedSec))
        if (song.dateModifiedSec > 0) file += MetaEntry("Modificado", formatDate(song.dateModifiedSec))

        listOf(
            MetaSection("Etiquetas", tags),
            MetaSection("Formato de audio", format),
            MetaSection("Archivo", file),
        ).filter { it.entries.isNotEmpty() }
    }

    private fun querySize(uri: Uri): Long? = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getLong(0).takeIf { it > 0 } else null
        }
    } catch (_: Exception) {
        null
    }

    private fun formatHz(hz: Int): String =
        if (hz % 1000 == 0) "${hz / 1000} kHz" else String.format(Locale.US, "%.1f kHz", hz / 1000f)

    private fun channelName(count: Int): String = when (count) {
        1 -> "Mono"
        2 -> "Estéreo"
        else -> "$count canales"
    }

    private fun codecName(mime: String?, fileName: String): String {
        val byMime = when (mime?.lowercase()) {
            "audio/flac" -> "FLAC"
            "audio/mpeg" -> "MP3"
            "audio/mp4a-latm", "audio/mp4" -> "AAC / M4A"
            "audio/x-wav", "audio/wav", "audio/raw" -> "WAV"
            "audio/ogg", "audio/vorbis" -> "Ogg Vorbis"
            "audio/opus" -> "Opus"
            "audio/alac" -> "ALAC"
            "audio/x-ms-wma" -> "WMA"
            else -> null
        }
        return byMime ?: fileName.substringAfterLast('.', "").uppercase().ifBlank { mime ?: "Desconocido" }
    }

    private fun formatLong(ms: Long): String {
        val total = (ms / 1000).coerceAtLeast(0)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%d:%02d", m, s)
    }

    private fun formatBytes(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1024) String.format(Locale.US, "%.2f GB", mb / 1024) else String.format(Locale.US, "%.1f MB", mb)
    }

    private fun formatDate(epochSec: Long): String =
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(epochSec * 1000))
}
