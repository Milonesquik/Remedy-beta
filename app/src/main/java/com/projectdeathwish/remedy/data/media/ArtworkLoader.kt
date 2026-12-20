package com.projectdeathwish.remedy.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import com.projectdeathwish.remedy.domain.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Carga carátulas reales con tres intentos: miniatura del sistema (Android 10+), imagen incrustada
 * en el archivo y, por último, el álbum clásico de MediaStore. Guarda en memoria las ya cargadas
 * y recuerda las que no existen para no repetir el trabajo en cada fila de la lista.
 */
class ArtworkLoader(private val context: Context) {

    private val cache = object : LruCache<String, Bitmap>(cacheBytes()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val misses: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Resultado inmediato si ya estaba en caché (evita parpadeos al volver a una lista). */
    fun peek(song: Song, sizePx: Int): Bitmap? = cache.get(keyFor(song, bucket(sizePx)))

    suspend fun load(song: Song, sizePx: Int): Bitmap? {
        val size = bucket(sizePx)
        val key = keyFor(song, size)
        cache.get(key)?.let { return it }
        if (key in misses) return null

        val bitmap = withContext(Dispatchers.IO) {
            thumbnail(song, size) ?: embedded(song, size) ?: legacyAlbumArt(song, size)
        }
        if (bitmap != null) cache.put(key, bitmap) else misses += key
        return bitmap
    }

    /**
     * Carga por adelantado (en segundo plano y con poco paralelismo) las carátulas de estas canciones al tamaño que
     * usará la interfaz, para que al abrir una pestaña ya estén en memoria. Una carátula compartida por varias canciones
     * (mismo álbum) se carga una sola vez.
     */
    suspend fun prefetch(songs: List<Song>, sizePx: Int) {
        val size = bucket(sizePx)
        val gate = Semaphore(PREFETCH_PARALLELISM)
        coroutineScope {
            for (song in songs.distinctBy { keyFor(it, size) }) {
                launch { gate.withPermit { load(song, sizePx) } }
            }
        }
    }

    private fun keyFor(song: Song, size: Int): String {
        // Pistas sin álbum comparten albumId: ahí cada canción puede tener su propia carátula
        val owner = if (song.album == UNKNOWN_ALBUM || song.albumId <= 0L) "s${song.id}" else "a${song.albumId}"
        return "$owner@$size"
    }

    private fun bucket(px: Int): Int = when {
        px <= 128 -> 128
        px <= 256 -> 256
        px <= 512 -> 512
        else -> 1024
    }

    private fun thumbnail(song: Song, size: Int): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return try {
            context.contentResolver.loadThumbnail(Uri.parse(song.uriString), Size(size, size), null)
        } catch (e: Exception) {
            null
        }
    }

    private fun embedded(song: Song, size: Int): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, Uri.parse(song.uriString))
            retriever.embeddedPicture?.let { decode(it, size) }
        } catch (e: Exception) {
            null
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun legacyAlbumArt(song: Song, size: Int): Bitmap? =
        try {
            context.contentResolver.openInputStream(Uri.parse(song.artworkUriString))?.use { input ->
                decode(input.readBytes(), size)
            }
        } catch (e: Exception) {
            null
        }

    /** Decodifica reduciendo el tamaño (potencias de 2) para no gastar memoria en carátulas enormes. */
    private fun decode(bytes: ByteArray, target: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= target && bounds.outHeight / (sample * 2) >= target) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    private companion object {
        const val PREFETCH_PARALLELISM = 3

        /** Un quinto de la memoria que el sistema da a la app, entre 32 y 96 MB: cabe la primera pantalla de cada pestaña. */
        fun cacheBytes(): Int = (Runtime.getRuntime().maxMemory() / 5).toInt().coerceIn(32 * 1024 * 1024, 96 * 1024 * 1024)

        const val UNKNOWN_ALBUM = "Álbum desconocido"
    }
}
