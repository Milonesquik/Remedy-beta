package com.projectdeathwish.remedy.ui.screens.search

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.projectdeathwish.remedy.data.repository.LibrarySearchIndex
import com.projectdeathwish.remedy.domain.model.LibraryState
import com.projectdeathwish.remedy.ui.LocalPermissionActions
import com.projectdeathwish.remedy.ui.LocalRemedyApp
import com.projectdeathwish.remedy.ui.overlay.LocalOverlays
import com.projectdeathwish.remedy.ui.components.AlbumRow
import com.projectdeathwish.remedy.ui.components.ArtistRow
import com.projectdeathwish.remedy.ui.components.GlassChip
import com.projectdeathwish.remedy.ui.components.GlassTextField
import com.projectdeathwish.remedy.ui.components.LargeTitleScaffold
import com.projectdeathwish.remedy.ui.components.SectionTitle
import com.projectdeathwish.remedy.ui.components.SongRow
import com.projectdeathwish.remedy.ui.components.StatusCard
import com.projectdeathwish.remedy.ui.theme.Deathwish

private val Filters = listOf("Todo", "Canciones", "Álbumes", "Artistas")

@Composable
fun SearchScreen(
    // La foto de perfil solo aparece en Explorar; se conservan por compatibilidad con quien llama
    @Suppress("UNUSED_PARAMETER") avatarPath: String? = null,
    @Suppress("UNUSED_PARAMETER") onProfileClick: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val app = LocalRemedyApp.current
    val engine = app.engine
    val overlays = LocalOverlays.current
    val permissions = LocalPermissionActions.current
    val library by app.musicRepository.state.collectAsStateWithLifecycle()
    val playerState by engine.state.collectAsStateWithLifecycle()

    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    val focusManager = LocalFocusManager.current
    val c = Deathwish.colors

    // Índice normalizado (sin acentos) que se reconstruye solo si cambia la biblioteca
    val ready = library as? LibraryState.Ready
    val index = remember(ready) { ready?.let { LibrarySearchIndex(it) } }
    val results = remember(index, query) { index?.search(query) }

    LargeTitleScaffold(
        title = "Buscar",
        modifier = modifier,
    ) {
        item(key = "field") {
            GlassTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = "Canciones, álbumes y artistas",
                leadingIcon = Icons.Rounded.Search,
                onClear = { query = "" },
                imeAction = ImeAction.Search,
                onImeAction = { focusManager.clearFocus() },
                modifier = Modifier.padding(horizontal = 20.dp),
            )
        }
        item(key = "filters") {
            Row(
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Filters.forEachIndexed { i, label ->
                    GlassChip(text = label, selected = filter == i, onClick = { filter = i })
                }
            }
        }

        if (library is LibraryState.NeedsPermission) {
            item(key = "permission") {
                StatusCard(
                    title = "Necesito acceso a tu música",
                    message = "Para buscar en tu biblioteca local hace falta el permiso de audio.",
                    actionText = "Permitir acceso",
                    onAction = permissions.request,
                )
            }
        } else if (results == null || query.isBlank() || results.isEmpty) {
            item(key = "empty-state") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 40.dp, vertical = 56.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = c.textSecondary.copy(alpha = 0.6f),
                        modifier = Modifier.size(44.dp),
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = if (query.isBlank()) "Busca en tu música local" else "Sin resultados",
                        style = MaterialTheme.typography.titleMedium,
                        color = c.textPrimary,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (query.isBlank()) {
                            "Funciona sin conexión y sin importar acentos ni mayúsculas."
                        } else {
                            "Prueba con otra palabra del título, artista o álbum."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textSecondary,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        } else {
            val showSongs = filter == 0 || filter == 1
            val showAlbums = filter == 0 || filter == 2
            val showArtists = filter == 0 || filter == 3

            if (showSongs && results.songs.isNotEmpty()) {
                item(key = "songs-title") { SectionTitle("Canciones") }
                items(results.songs.size, key = { "s${results.songs[it].id}" }) { i ->
                    val song = results.songs[i]
                    SongRow(
                        song = song,
                        isCurrent = playerState.current?.id == song.id,
                            isPlaying = playerState.isPlaying,
                        onClick = { engine.playQueue(results.songs, i) },
                        onMore = { overlays.openSongMenu(song) },
                    )
                }
            }
            if (showAlbums && results.albums.isNotEmpty()) {
                item(key = "albums-title") { SectionTitle("Álbumes") }
                items(results.albums, key = { "a${it.id}" }) { album ->
                    AlbumRow(album = album, onClick = { overlays.album = album })
                }
            }
            if (showArtists && results.artists.isNotEmpty()) {
                item(key = "artists-title") { SectionTitle("Artistas") }
                items(results.artists, key = { "r${it.name}" }) { artist ->
                    ArtistRow(artist = artist, onClick = { engine.playQueue(artist.songs, 0) })
                }
            }
        }
    }
}
