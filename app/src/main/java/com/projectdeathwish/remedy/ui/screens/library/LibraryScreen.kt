package com.projectdeathwish.remedy.ui.screens.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import com.projectdeathwish.remedy.ui.components.elasticClickable
import com.projectdeathwish.remedy.ui.overlay.FavoritesId
import com.projectdeathwish.remedy.ui.overlay.LocalOverlays
import com.projectdeathwish.remedy.ui.theme.Deathwish
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.projectdeathwish.remedy.domain.model.LibraryState
import com.projectdeathwish.remedy.ui.LocalPermissionActions
import com.projectdeathwish.remedy.ui.LocalRemedyApp
import com.projectdeathwish.remedy.ui.components.AlbumRow
import com.projectdeathwish.remedy.ui.components.ArtistRow
import com.projectdeathwish.remedy.ui.components.GlassSegmentedControl
import com.projectdeathwish.remedy.ui.components.LargeTitleScaffold
import com.projectdeathwish.remedy.ui.components.SongRow
import com.projectdeathwish.remedy.ui.components.StatusCard

private val Sections = listOf("Canciones", "Álbumes", "Artistas", "Playlists")

@Composable
fun LibraryScreen(
    // La foto de perfil solo aparece en Explorar; se conservan por compatibilidad con quien llama
    @Suppress("UNUSED_PARAMETER") avatarPath: String? = null,
    @Suppress("UNUSED_PARAMETER") onProfileClick: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val app = LocalRemedyApp.current
    val engine = app.engine
    val permissions = LocalPermissionActions.current
    val library by app.musicRepository.state.collectAsStateWithLifecycle()
    val playerState by engine.state.collectAsStateWithLifecycle()
    val overlays = LocalOverlays.current
    val favorites by app.userLibrary.favorites.collectAsStateWithLifecycle()
    val playlists by app.userLibrary.playlists.collectAsStateWithLifecycle()
    var section by rememberSaveable { mutableIntStateOf(0) }

    // El orden alfabético ya viene calculado por el repositorio: abrir la pestaña no ordena nada
    val songsAz = (library as? LibraryState.Ready)?.songsAz.orEmpty()

    LargeTitleScaffold(
        title = "Biblioteca",
        modifier = modifier,
    ) {
        when (val state = library) {
            LibraryState.Loading -> item(key = "loading") {
                StatusCard(title = "Leyendo tu música…", message = "Un momento, estamos buscando tus canciones.")
            }

            LibraryState.NeedsPermission -> item(key = "permission") {
                StatusCard(
                    title = "Necesito acceso a tu música",
                    message = "Remedy es 100 % offline: solo lee los archivos de audio de tu dispositivo.",
                    actionText = "Permitir acceso",
                    onAction = permissions.request,
                )
            }

            is LibraryState.Failed -> item(key = "failed") {
                StatusCard(title = "No se pudo leer la biblioteca", message = state.message)
            }

            is LibraryState.Ready -> {
                item(key = "selector") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                    ) {
                        GlassSegmentedControl(
                            options = Sections,
                            selectedIndex = section,
                            onSelect = { section = it },
                        )
                    }
                }
                item(key = "selector-gap") { Spacer(Modifier.padding(top = 4.dp)) }

                when (section) {
                    0 -> items(songsAz.size, key = { songsAz[it].id }) { index ->
                        val song = songsAz[index]
                        SongRow(
                            song = song,
                            isCurrent = playerState.current?.id == song.id,
                            isPlaying = playerState.isPlaying,
                            onClick = { engine.playQueue(songsAz, index) },
                            onMore = { overlays.openSongMenu(song) },
                        )
                    }

                    1 -> items(state.albums, key = { it.id }) { album ->
                        AlbumRow(album = album, onClick = { overlays.album = album })
                    }

                    2 -> items(state.artists, key = { it.name }) { artist ->
                        ArtistRow(artist = artist, onClick = { engine.playQueue(artist.songs, 0) })
                    }

                    else -> {
                        val knownIds = state.songs.mapTo(HashSet()) { it.id }
                        item(key = "pl-favorites") {
                            PlaylistRow(
                                icon = Icons.Rounded.Favorite,
                                title = "Favoritas",
                                subtitle = "${favorites.count { it in knownIds }} canciones",
                                highlight = true,
                                onClick = { overlays.playlistId = FavoritesId },
                            )
                        }
                        items(playlists, key = { "pl-${it.id}" }) { playlist ->
                            PlaylistRow(
                                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                                title = playlist.name,
                                subtitle = "${playlist.songIds.count { it in knownIds }} canciones",
                                onClick = { overlays.playlistId = playlist.id },
                            )
                        }
                        item(key = "pl-new") {
                            PlaylistRow(
                                icon = Icons.Rounded.Add,
                                title = "Nueva playlist",
                                subtitle = "Crea una lista con tus canciones",
                                onClick = { overlays.playlistPicker = emptyList() },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Fila de la sección Playlists: icono en cuadro, nombre y número de canciones. */
@Composable
private fun PlaylistRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlight: Boolean = false,
) {
    val c = Deathwish.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .elasticClickable(onClick = onClick, pressedScale = 0.98f)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(MaterialTheme.shapes.small)
                .background(if (highlight) c.accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (highlight) c.accent else c.textPrimary,
                modifier = Modifier.size(26.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = c.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
