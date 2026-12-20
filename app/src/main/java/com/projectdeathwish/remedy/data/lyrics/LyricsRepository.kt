package com.projectdeathwish.remedy.data.lyrics

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.projectdeathwish.remedy.domain.model.Lyrics
import com.projectdeathwish.remedy.domain.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Busca la letra de una canción (100 % offline), en este orden:
 * 1. La que el usuario importó para esa canción (se guarda dentro de la app).
 * 2. Un .lrc/.ttml junto al archivo de audio (solo donde Android deja leerlo).
 * 3. La carpeta de letras que el usuario eligió en Ajustes (busca por nombre, hasta 4 niveles).
 * 4. La letra embebida en el audio (ID3 USLT/SYLT, FLAC, M4A). Si el archivo trae letra sin sincronizar y
 *    el audio la trae sincronizada, gana la sincronizada.
 */
class LyricsRepository(private val context: Context) {

    private val dir = File(context.filesDir, "lyrics")

    private val embedded = EmbeddedLyricsReader(context)

    private var indexedFolder: String? = null
    private var index: Map<String, Uri> = emptyMap()

    /** Resultado ya buscado de una canción (la letra puede ser null: "no hay letra" también es un resultado). */
    class Found(val lyrics: Lyrics?)

    private data class CacheKey(val songId: Long, val folderUri: String?)

    // Las últimas letras buscadas: abrir la letra de la canción que suena es instantáneo (sin "Buscando letra…")
    private val cache = object : LinkedHashMap<CacheKey, Lyrics?>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<CacheKey, Lyrics?>?) = size > 12
    }

    /** La letra si ya se buscó antes (sin tocar el disco), o null si todavía no. */
    fun peek(song: Song, folderUri: String?): Found? = synchronized(cache) {
        val key = CacheKey(song.id, folderUri)
        if (cache.containsKey(key)) Found(cache[key]) else null
    }

    private fun forget(song: Song) = synchronized(cache) { cache.keys.removeAll { it.songId == song.id } }

    suspend fun load(song: Song, folderUri: String?): Lyrics? {
        peek(song, folderUri)?.let { return it.lyrics }
        val lyrics = search(song, folderUri)
        synchronized(cache) { cache[CacheKey(song.id, folderUri)] = lyrics }
        return lyrics
    }

    private suspend fun search(song: Song, folderUri: String?): Lyrics? = withContext(Dispatchers.IO) {
        // 1) Archivos: el importado, el que está junto al audio y el de la carpeta de letras
        // La que el usuario importó a mano manda sobre todo lo demás
        importedFile(song)?.let { file -> LyricsFormats.parse(file.readBytes()) }?.let { return@withContext it }

        var fromFile: Lyrics? = sidecarFile(song)?.let { file -> LyricsFormats.parse(file.readBytes()) }
        if (fromFile == null && folderUri != null) {
            val found = indexFor(folderUri)
            for (key in keysFor(song)) {
                val uri = found[key] ?: continue
                val bytes = readUri(uri) ?: continue
                fromFile = LyricsFormats.parse(bytes)
                if (fromFile != null) break
            }
        }
        // Un archivo con palabra por palabra gana a todo lo demás
        fromFile?.takeIf { it.hasWordTiming }?.let { return@withContext it }

        // 2) Letra embebida en el propio audio (ID3, FLAC, M4A). Se queda con la mejor de las dos.
        val inAudio = embedded.read(song)
        val candidates = listOfNotNull(fromFile, inAudio)
        candidates.firstOrNull { it.hasWordTiming }
            ?: candidates.firstOrNull { it.synced }
            ?: candidates.firstOrNull()
    }

    /** Copia el archivo elegido a la app y devuelve la letra interpretada (null si no se entiende). */
    suspend fun import(song: Song, uri: Uri): Lyrics? = withContext(Dispatchers.IO) {
        val bytes = readUri(uri) ?: return@withContext null
        val lyrics = LyricsFormats.parse(bytes) ?: return@withContext null
        forget(song)
        dir.mkdirs()
        File(dir, "${song.id}.lrc").delete()
        File(dir, "${song.id}.ttml").delete()
        val extension = if (LyricsFormats.looksLikeXml(bytes)) "ttml" else "lrc"
        File(dir, "${song.id}.$extension").writeBytes(bytes)
        lyrics
    }

    suspend fun removeImported(song: Song) = withContext(Dispatchers.IO) {
        forget(song)
        File(dir, "${song.id}.lrc").delete()
        File(dir, "${song.id}.ttml").delete()
        Unit
    }

    // ------------------------------------------------------------------ búsqueda

    private fun importedFile(song: Song): File? =
        listOf("lrc", "ttml").map { File(dir, "${song.id}.$it") }.firstOrNull { it.exists() }

    private fun sidecarFile(song: Song): File? {
        val path = song.dataPath ?: return null
        val base = path.substringBeforeLast('.', missingDelimiterValue = path)
        return try {
            LYRIC_EXTENSIONS.map { File("$base.$it") }.firstOrNull { it.exists() && it.canRead() }
        } catch (e: SecurityException) {
            null
        }
    }

    private fun keysFor(song: Song): List<String> {
        val fileBase = song.displayName.substringBeforeLast('.', song.displayName)
        return listOf(fileBase, "${song.artist} - ${song.title}", song.title)
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    /** Recorre la carpeta elegida una vez y la recuerda; vuelve a recorrerla si cambia la carpeta. */
    private fun indexFor(folderUri: String): Map<String, Uri> {
        if (indexedFolder == folderUri) return index
        val tree = Uri.parse(folderUri)
        val result = HashMap<String, Uri>()

        fun walk(documentId: String, depth: Int) {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, documentId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
            )
            context.contentResolver.query(children, projection, null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getString(0) ?: continue
                    val name = cursor.getString(1) ?: continue
                    val mime = cursor.getString(2)
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        if (depth < MAX_DEPTH) walk(id, depth + 1)
                    } else {
                        val extension = name.substringAfterLast('.', "").lowercase()
                        if (extension in LYRIC_EXTENSIONS) {
                            val key = name.substringBeforeLast('.').trim().lowercase()
                            result.putIfAbsent(key, DocumentsContract.buildDocumentUriUsingTree(tree, id))
                        }
                    }
                }
            }
        }

        try {
            walk(DocumentsContract.getTreeDocumentId(tree), 0)
        } catch (e: Exception) {
            // Carpeta inaccesible: se queda lo que se haya podido leer
        }
        indexedFolder = folderUri
        index = result
        return result
    }

    // ------------------------------------------------------------------ lectura

    private fun readUri(uri: Uri): ByteArray? =
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val bytes = input.readBytes()
                if (bytes.size > MAX_BYTES) null else bytes
            }
        } catch (e: Exception) {
            null
        }

    private companion object {
        val LYRIC_EXTENSIONS = listOf("lrc", "ttml", "xml")
        const val MAX_DEPTH = 4
        const val MAX_BYTES = 2 * 1024 * 1024
    }
}
