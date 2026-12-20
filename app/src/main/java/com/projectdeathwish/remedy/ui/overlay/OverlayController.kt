package com.projectdeathwish.remedy.ui.overlay

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.projectdeathwish.remedy.domain.model.Album
import com.projectdeathwish.remedy.domain.model.Song

/** Id especial de la lista de canciones favoritas dentro de [OverlayController.playlistId]. */
const val FavoritesId = "favorites"

/**
 * Qué hojas de cristal hay abiertas. Cualquier pantalla (listas, buscador, el propio reproductor) las abre asignando
 * aquí; [OverlayHost] las dibuja encima de todo. Se pueden apilar (p. ej. álbum -> menú de canción -> metadatos).
 */
@Stable
class OverlayController {
    /** Acciones de una canción (favorita, a continuación, playlist, metadatos...). */
    var songMenu by mutableStateOf<Song?>(null)

    /** Si el menú se abrió dentro de una playlist, su id (añade "Quitar de la playlist"). */
    var songMenuPlaylistId by mutableStateOf<String?>(null)

    /** Todos los metadatos del archivo de audio. */
    var metadataSong by mutableStateOf<Song?>(null)

    /** Elegir/crear playlist para estas canciones (lista vacía = solo crear una playlist nueva). */
    var playlistPicker by mutableStateOf<List<Song>?>(null)

    /** Ecualizador (se abre desde el reproductor y desde Ajustes). */
    var equalizerOpen by mutableStateOf(false)

    /** Detalle de un álbum (canciones y metadatos). */
    var album by mutableStateOf<Album?>(null)

    /** Detalle de una playlist del usuario, o de las favoritas ([FavoritesId]). */
    var playlistId by mutableStateOf<String?>(null)

    fun openSongMenu(song: Song, playlistId: String? = null) {
        songMenuPlaylistId = playlistId
        songMenu = song
    }

    val anyOpen: Boolean
        get() = songMenu != null || metadataSong != null || playlistPicker != null || album != null || playlistId != null || equalizerOpen
}

val LocalOverlays = staticCompositionLocalOf { OverlayController() }
