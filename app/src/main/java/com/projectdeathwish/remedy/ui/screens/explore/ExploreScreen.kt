package com.projectdeathwish.remedy.ui.screens.explore

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.projectdeathwish.remedy.domain.model.LibraryState
import com.projectdeathwish.remedy.ui.LocalPermissionActions
import com.projectdeathwish.remedy.ui.LocalRemedyApp
import com.projectdeathwish.remedy.ui.overlay.LocalOverlays
import com.projectdeathwish.remedy.ui.components.AlbumTile
import com.projectdeathwish.remedy.ui.components.ArtistBubble
import com.projectdeathwish.remedy.ui.components.GlassCapsuleButton
import com.projectdeathwish.remedy.ui.components.LargeTitleScaffold
import com.projectdeathwish.remedy.ui.components.ProfileAvatarButton
import com.projectdeathwish.remedy.ui.components.SectionTitle
import com.projectdeathwish.remedy.ui.components.SongRow
import com.projectdeathwish.remedy.ui.components.StatusCard

@Composable
fun ExploreScreen(
    avatarPath: String?,
    onProfileClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val app = LocalRemedyApp.current
    val engine = app.engine
    val overlays = LocalOverlays.current
    val permissions = LocalPermissionActions.current
    val library by app.musicRepository.state.collectAsStateWithLifecycle()
    val playerState by engine.state.collectAsStateWithLifecycle()

    LargeTitleScaffold(
        title = "Explorar",
        modifier = modifier,
        trailing = { ProfileAvatarButton(avatarPath = avatarPath, onClick = onProfileClick) },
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
                if (state.songs.isEmpty()) {
                    item(key = "empty") {
                        StatusCard(
                            title = "Aún no hay música",
                            message = "Copia canciones (FLAC, MP3, WAV o M4A) a tu dispositivo y vuelve aquí.",
                        )
                    }
                } else {
                    item(key = "play-actions") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            GlassCapsuleButton(
                                text = "Reproducir",
                                icon = Icons.Rounded.PlayArrow,
                                filled = true,
                                onClick = { engine.playQueue(state.songs, 0) },
                            )
                            GlassCapsuleButton(
                                text = "Aleatorio",
                                icon = Icons.Rounded.Shuffle,
                                onClick = { engine.playShuffled(state.songs) },
                            )
                        }
                    }

                    item(key = "recent-title") { SectionTitle("Álbumes recientes") }
                    item(key = "recent-row") {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            items(state.albums.take(16), key = { it.id }) { album ->
                                AlbumTile(album = album, onClick = { overlays.album = album })
                            }
                        }
                    }

                    item(key = "songs-title") { SectionTitle("Añadido recientemente") }
                    val recent = state.songs.take(12)
                    items(recent.size, key = { recent[it].id }) { index ->
                        val song = recent[index]
                        SongRow(
                            song = song,
                            isCurrent = playerState.current?.id == song.id,
                            isPlaying = playerState.isPlaying,
                            onClick = { engine.playQueue(state.songs, index) },
                            onMore = { overlays.openSongMenu(song) },
                        )
                    }

                    item(key = "artists-title") { SectionTitle("Artistas") }
                    item(key = "artists-row") {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            items(state.artists.take(20), key = { it.name }) { artist ->
                                ArtistBubble(artist = artist, onClick = { engine.playQueue(artist.songs, 0) })
                            }
                        }
                    }
                }
            }
        }
    }
}
