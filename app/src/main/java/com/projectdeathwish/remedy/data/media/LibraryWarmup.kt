package com.projectdeathwish.remedy.data.media

import com.projectdeathwish.remedy.domain.model.LibraryState
import kotlin.math.roundToInt

/**
 * Precarga en memoria las carátulas de lo primero que se ve en cada pestaña (Explorar y Biblioteca) en cuanto la
 * biblioteca está lista, con los mismos tamaños que usa la interfaz. Así, al cambiar de pestaña las filas ya
 * tienen su portada y no hay trabajo de carga en medio de la transición.
 */
class LibraryWarmup(
    private val loader: ArtworkLoader,
    private val density: Float,
) {
    /** Se cancela sola si llega una biblioteca nueva (collectLatest) y solo trabaja en segundo plano. */
    suspend fun warm(library: LibraryState.Ready) {
        // Explorar (pestaña de inicio): álbumes, artistas y canciones recientes
        loader.prefetch(library.albums.take(8).map { it.coverSong }, px(ALBUM_TILE_DP))
        loader.prefetch(library.artists.take(10).mapNotNull { it.songs.firstOrNull() }, px(ARTIST_BUBBLE_DP))
        loader.prefetch(library.songs.take(12), px(ROW_DP))
        // Biblioteca: el primer tramo de cada sección
        loader.prefetch(library.songsAz.take(60), px(ROW_DP))
        loader.prefetch(library.albums.take(40).map { it.coverSong }, px(ROW_DP))
        loader.prefetch(library.artists.take(40).mapNotNull { it.songs.firstOrNull() }, px(ROW_DP))
    }

    private fun px(dp: Float): Int = (dp * density).roundToInt()

    private companion object {
        // Mismos valores que MusicComponents: AlbumTile 148 dp, ArtistBubble 96 dp, filas con loadSize por defecto de 64 dp
        const val ALBUM_TILE_DP = 148f
        const val ARTIST_BUBBLE_DP = 96f
        const val ROW_DP = 64f
    }
}
