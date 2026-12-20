package com.projectdeathwish.remedy.data.repository

import com.projectdeathwish.remedy.domain.model.Album
import com.projectdeathwish.remedy.domain.model.Artist
import com.projectdeathwish.remedy.domain.model.LibraryState
import com.projectdeathwish.remedy.domain.model.Song
import java.text.Normalizer
import java.util.Locale

data class SearchResults(
    val songs: List<Song>,
    val albums: List<Album>,
    val artists: List<Artist>,
) {
    val isEmpty: Boolean get() = songs.isEmpty() && albums.isEmpty() && artists.isEmpty()
}

/**
 * Índice en memoria para búsqueda instantánea y offline (sin acentos ni mayúsculas).
 * Se construye una vez por cambio de biblioteca; cada tecla solo filtra texto ya normalizado.
 */
class LibrarySearchIndex(private val library: LibraryState.Ready) {

    private val songText = library.songs.map { normalize("${it.title} ${it.artist} ${it.album}") }
    private val albumText = library.albums.map { normalize("${it.title} ${it.artist}") }
    private val artistText = library.artists.map { normalize(it.name) }

    fun search(query: String, maxSongs: Int = 60): SearchResults {
        val tokens = normalize(query).split(' ').filter { it.isNotBlank() }
        if (tokens.isEmpty()) return SearchResults(emptyList(), emptyList(), emptyList())

        fun matches(text: String) = tokens.all { text.contains(it) }

        val songs = ArrayList<Song>()
        for (i in library.songs.indices) {
            if (matches(songText[i])) {
                songs += library.songs[i]
                if (songs.size >= maxSongs) break
            }
        }
        val albums = library.albums.filterIndexed { i, _ -> matches(albumText[i]) }.take(30)
        val artists = library.artists.filterIndexed { i, _ -> matches(artistText[i]) }.take(30)
        return SearchResults(songs, albums, artists)
    }

    private companion object {
        val Diacritics = Regex("\\p{M}+")

        fun normalize(text: String): String =
            Normalizer.normalize(text, Normalizer.Form.NFD)
                .replace(Diacritics, "")
                .lowercase(Locale.ROOT)
    }
}
