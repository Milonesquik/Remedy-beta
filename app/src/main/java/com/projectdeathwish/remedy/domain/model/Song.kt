package com.projectdeathwish.remedy.domain.model

data class Song(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val durationMs: Long,
    val trackNumber: Int,
    val uriString: String,
    val dateAddedSec: Long,
    val dateModifiedSec: Long,
    /** Nombre del archivo (para encontrar su .lrc/.ttml). */
    val displayName: String = "",
    /** Ruta en disco si el sistema la entrega (solo sirve para buscar letras junto al audio). */
    val dataPath: String? = null,
) {
    /** Carátula del álbum en MediaStore (el Paso 4 añade carga más fina para pantalla completa). */
    val artworkUriString: String
        get() = "content://media/external/audio/albumart/$albumId"
}

data class Album(
    val id: Long,
    val title: String,
    val artist: String,
    val songs: List<Song>,
) {
    val latestAddedSec: Long get() = songs.maxOfOrNull { it.dateAddedSec } ?: 0L
    val coverSong: Song get() = songs.first()
}

data class Artist(
    val name: String,
    val songs: List<Song>,
) {
    val albumCount: Int get() = songs.map { it.albumId }.distinct().size
}

sealed interface LibraryState {
    data object Loading : LibraryState
    data object NeedsPermission : LibraryState
    data class Failed(val message: String) : LibraryState
    data class Ready(
        val songs: List<Song>,
        val albums: List<Album>,
        val artists: List<Artist>,
        /** Canciones en orden alfabético, ya calculadas: la pestaña Biblioteca no ordena nada al abrirse. */
        val songsAz: List<Song> = emptyList(),
    ) : LibraryState
}
