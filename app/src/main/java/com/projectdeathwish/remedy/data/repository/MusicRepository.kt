package com.projectdeathwish.remedy.data.repository

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.DocumentsContract
import android.os.Build
import androidx.core.content.ContextCompat
import com.projectdeathwish.remedy.data.media.MediaStoreSource
import com.projectdeathwish.remedy.domain.model.Album
import com.projectdeathwish.remedy.domain.model.Artist
import com.projectdeathwish.remedy.domain.model.LibraryState
import com.projectdeathwish.remedy.domain.model.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MusicRepository(
    private val context: Context,
    private val source: MediaStoreSource,
    private val scope: CoroutineScope,
) {
    /** Ruta de disco (con '/' final) a la que se limita la biblioteca; null = todo el dispositivo. */
    private var folderPrefix: String? = null

    private val _state = MutableStateFlow<LibraryState>(LibraryState.Loading)
    val state: StateFlow<LibraryState> = _state.asStateFlow()

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, audioPermission()) == PackageManager.PERMISSION_GRANTED

    /**
     * Limita la biblioteca a una carpeta elegida con el selector de carpetas (null = todo). Solo se usa el nombre de la
     * carpeta para filtrar lo que ya indexó MediaStore; no hace falta permiso extra sobre ella.
     */
    fun setFolder(treeUri: String?) {
        val prefix = treeUri?.let { prefixFor(it) }
        if (prefix == folderPrefix) return
        folderPrefix = prefix
        refresh()
    }

    private fun prefixFor(treeUri: String): String? = try {
        val docId = DocumentsContract.getTreeDocumentId(Uri.parse(treeUri))
        val volume = docId.substringBefore(':')
        val relative = docId.substringAfter(':', "").trim('/')
        val root = if (volume.equals("primary", ignoreCase = true)) "/storage/emulated/0" else "/storage/$volume"
        if (relative.isEmpty()) "$root/" else "$root/$relative/"
    } catch (e: Exception) {
        null
    }

    /** Vuelve a leer MediaStore. Si la lista no cambió, el StateFlow no emite (la UI no parpadea). */
    fun refresh() {
        scope.launch {
            if (!hasPermission()) {
                _state.value = LibraryState.NeedsPermission
                return@launch
            }
            try {
                val all = source.loadSongs()
                val prefix = folderPrefix
                val songs = if (prefix == null) {
                    all
                } else {
                    all.filter { it.dataPath?.startsWith(prefix, ignoreCase = true) == true }
                }
                _state.value = buildReady(songs)
            } catch (e: Exception) {
                _state.value = LibraryState.Failed(e.message ?: "No se pudo leer la biblioteca")
            }
        }
    }

    private suspend fun buildReady(songs: List<Song>): LibraryState.Ready = withContext(Dispatchers.Default) {
        val albums = songs
            .groupBy { it.albumId }
            .map { (albumId, items) ->
                val ordered = items.sortedWith(compareBy<Song> { it.trackNumber }.thenBy { it.title.lowercase() })
                Album(
                    id = albumId,
                    title = ordered.first().album,
                    artist = ordered.first().artist,
                    songs = ordered,
                )
            }
            .map { it to it.latestAddedSec } // la fecha se calcula una vez por álbum, no en cada comparación
            .sortedByDescending { it.second }
            .map { it.first }

        val artists = songs
            .groupBy { it.artist.lowercase() }
            .map { (_, items) ->
                Artist(
                    name = items.first().artist,
                    songs = items.sortedWith(compareBy<Song> { it.album.lowercase() }.thenBy { it.trackNumber }),
                )
            }
            .sortedBy { it.name.lowercase() }

        val songsAz = songs.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })

        LibraryState.Ready(songs = songs, albums = albums, artists = artists, songsAz = songsAz)
    }

    companion object {
        fun audioPermission(): String =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Manifest.permission.READ_MEDIA_AUDIO
            } else {
                Manifest.permission.READ_EXTERNAL_STORAGE
            }
    }
}
