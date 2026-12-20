package com.projectdeathwish.remedy.ui.overlay

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.projectdeathwish.remedy.data.media.MetaEntry
import com.projectdeathwish.remedy.data.media.MetaSection
import com.projectdeathwish.remedy.domain.model.Album
import com.projectdeathwish.remedy.domain.model.LibraryState
import com.projectdeathwish.remedy.domain.model.Song
import com.projectdeathwish.remedy.ui.LocalRemedyApp
import com.projectdeathwish.remedy.ui.components.ArtworkImage
import com.projectdeathwish.remedy.ui.components.GlassCapsuleButton
import com.projectdeathwish.remedy.ui.components.SongRow
import com.projectdeathwish.remedy.ui.haptics.rememberHaptics
import com.projectdeathwish.remedy.ui.screens.settings.SettingsViewModel
import com.projectdeathwish.remedy.ui.theme.Deathwish
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** Dibuja las hojas abiertas en [controller]. Va al final de la raíz para quedar sobre todo (incluido el reproductor). */
@Composable
fun OverlayHost(controller: OverlayController, settingsViewModel: SettingsViewModel) {
    controller.album?.let { album ->
        key(album.id) { AlbumSheet(album, controller, onDismiss = { controller.album = null }) }
    }
    controller.playlistId?.let { id ->
        key(id) { PlaylistSheet(id, controller, onDismiss = { controller.playlistId = null }) }
    }
    controller.songMenu?.let { song ->
        key(song.id) {
            SongActionsSheet(song, controller, onDismiss = {
                controller.songMenu = null
                controller.songMenuPlaylistId = null
            })
        }
    }
    controller.playlistPicker?.let { songs ->
        key(songs.map { it.id }) { PlaylistPickerSheet(songs, onDismiss = { controller.playlistPicker = null }) }
    }
    controller.metadataSong?.let { song ->
        key(song.id) { MetadataSheet(song, onDismiss = { controller.metadataSong = null }) }
    }
    if (controller.equalizerOpen) {
        EqualizerSheet(settingsViewModel, onDismiss = { controller.equalizerOpen = false })
    }
}

private fun toast(context: android.content.Context, message: String) =
    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()

// ============================================================================================ acciones de canción

@Composable
private fun SongActionsSheet(song: Song, controller: OverlayController, onDismiss: () -> Unit) {
    val app = LocalRemedyApp.current
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val favorites by app.userLibrary.favorites.collectAsStateWithLifecycle()
    val isFavorite = song.id in favorites
    val fromPlaylist = controller.songMenuPlaylistId

    GlassBottomSheet(onDismiss = onDismiss) { dismiss ->
        SongSheetHeader(song)
        Spacer(Modifier.height(6.dp))
        SheetActionRow(
            icon = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            label = if (isFavorite) "Quitar de favoritas" else "Añadir a favoritas",
            tint = if (isFavorite) Deathwish.colors.accent else Deathwish.colors.textPrimary,
            onClick = {
                haptics.confirm()
                app.userLibrary.toggleFavorite(song.id)
                dismiss()
            },
        )
        SheetActionRow(
            icon = Icons.AutoMirrored.Rounded.PlaylistPlay,
            label = "Reproducir a continuación",
            onClick = {
                haptics.confirm()
                app.engine.playNext(listOf(song))
                toast(context, "Sonará a continuación")
                dismiss()
            },
        )
        SheetActionRow(
            icon = Icons.AutoMirrored.Rounded.QueueMusic,
            label = "Añadir a la cola",
            onClick = {
                haptics.confirm()
                app.engine.addToQueue(listOf(song))
                toast(context, "Añadida al final de la cola")
                dismiss()
            },
        )
        SheetActionRow(
            icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
            label = "Añadir a una playlist",
            onClick = {
                controller.playlistPicker = listOf(song)
                dismiss()
            },
        )
        if (fromPlaylist != null) {
            SheetActionRow(
                icon = Icons.Rounded.RemoveCircleOutline,
                label = "Quitar de esta lista",
                onClick = {
                    haptics.confirm()
                    if (fromPlaylist == FavoritesId) {
                        app.userLibrary.toggleFavorite(song.id)
                    } else {
                        app.userLibrary.removeFromPlaylist(fromPlaylist, song.id)
                    }
                    dismiss()
                },
            )
        }
        SheetActionRow(
            icon = Icons.Rounded.Info,
            label = "Ver metadatos",
            onClick = {
                controller.metadataSong = song
                dismiss()
            },
        )
        Spacer(Modifier.height(14.dp))
    }
}

// ============================================================================================ elegir / crear playlist

@Composable
private fun PlaylistPickerSheet(songs: List<Song>, onDismiss: () -> Unit) {
    val app = LocalRemedyApp.current
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val playlists by app.userLibrary.playlists.collectAsStateWithLifecycle()
    var creating by remember { mutableStateOf(songs.isEmpty() || playlists.isEmpty()) }

    GlassBottomSheet(onDismiss = onDismiss) { dismiss ->
        Text(
            text = if (songs.isEmpty()) "Nueva playlist" else "Añadir a una playlist",
            style = MaterialTheme.typography.titleLarge,
            color = Deathwish.colors.textPrimary,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp),
        )
        if (creating) {
            NameField(
                initial = "",
                placeholder = "Nombre de la playlist",
                actionText = "Crear",
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp),
                onDone = { name ->
                    haptics.confirm()
                    val id = app.userLibrary.createPlaylist(name)
                    if (songs.isNotEmpty()) app.userLibrary.addToPlaylist(id, songs.map { it.id })
                    toast(context, if (songs.isEmpty()) "Playlist creada" else "Añadida a la playlist")
                    dismiss()
                },
            )
        } else {
            SheetActionRow(
                icon = Icons.Rounded.Add,
                label = "Nueva playlist",
                onClick = { creating = true },
            )
        }
        if (songs.isNotEmpty()) {
            LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
                items(playlists, key = { it.id }) { playlist ->
                    SheetActionRow(
                        icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        label = playlist.name,
                        trailing = "${playlist.songIds.size}",
                        onClick = {
                            haptics.confirm()
                            app.userLibrary.addToPlaylist(playlist.id, songs.map { it.id })
                            toast(context, "Añadida a ${playlist.name}")
                            dismiss()
                        },
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))
    }
}

/** Campo de texto de una línea con botón de confirmar (crear / renombrar). */
@Composable
private fun NameField(
    initial: String,
    placeholder: String,
    actionText: String,
    onDone: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Deathwish.colors
    val focus = LocalFocusManager.current
    var text by remember { mutableStateOf(initial) }
    val submit = {
        if (text.isNotBlank()) {
            focus.clearFocus()
            onDone(text)
        }
    }
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
                .padding(horizontal = 16.dp, vertical = 13.dp),
        ) {
            if (text.isEmpty()) {
                Text(text = placeholder, style = MaterialTheme.typography.bodyLarge, color = c.textSecondary)
            }
            BasicTextField(
                value = text,
                onValueChange = { text = it.take(60) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.textPrimary),
                cursorBrush = SolidColor(c.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        GlassCapsuleButton(text = actionText, onClick = { submit() }, filled = true)
    }
}

// ============================================================================================ metadatos

@Composable
private fun MetadataSheet(song: Song, onDismiss: () -> Unit) {
    val app = LocalRemedyApp.current
    var sections by remember { mutableStateOf<List<MetaSection>?>(null) }
    LaunchedEffect(song.id) { sections = app.metadataReader.read(song) }

    GlassBottomSheet(onDismiss = onDismiss, maxHeightFraction = 0.9f) { _ ->
        SongSheetHeader(song)
        val data = sections
        if (data == null) {
            Text(
                text = "Leyendo el archivo…",
                style = MaterialTheme.typography.bodyMedium,
                color = Deathwish.colors.textSecondary,
                modifier = Modifier.padding(24.dp),
            )
        } else {
            LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
                data.forEach { section ->
                    item(key = "h-${section.title}") { MetaHeader(section.title) }
                    items(section.entries.size, key = { "${section.title}-$it" }) { i -> MetaRow(section.entries[i]) }
                }
                item(key = "end") { Spacer(Modifier.height(18.dp)) }
            }
        }
    }
}

@Composable
private fun MetaHeader(title: String) {
    Text(
        text = title.uppercase(Locale.getDefault()),
        style = MaterialTheme.typography.labelMedium,
        color = Deathwish.colors.textSecondary,
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 18.dp, bottom = 6.dp),
    )
}

@Composable
private fun MetaRow(entry: MetaEntry) {
    val c = Deathwish.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = entry.label,
            style = MaterialTheme.typography.bodyMedium,
            color = c.textSecondary,
            modifier = Modifier.weight(0.38f),
        )
        Text(
            text = entry.value,
            style = MaterialTheme.typography.bodyMedium,
            color = c.textPrimary,
            modifier = Modifier.weight(0.62f),
        )
    }
}

// ============================================================================================ álbum

@Composable
private fun AlbumSheet(album: Album, controller: OverlayController, onDismiss: () -> Unit) {
    val app = LocalRemedyApp.current
    val engine = app.engine
    val haptics = rememberHaptics()
    val playerState by engine.state.collectAsStateWithLifecycle()
    var extra by remember { mutableStateOf<List<MetaEntry>>(emptyList()) }

    // Datos del álbum que solo están en las etiquetas del primer archivo
    LaunchedEffect(album.id) {
        val tags = app.metadataReader.read(album.coverSong).firstOrNull { it.title == "Etiquetas" }?.entries.orEmpty()
        extra = tags.filter { it.label in AlbumTagLabels }
    }
    val info = remember(album, extra) { albumInfo(album) + extra }

    GlassBottomSheet(onDismiss = onDismiss, maxHeightFraction = 0.92f) { dismiss ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ArtworkImage(
                song = album.coverSong,
                modifier = Modifier.size(112.dp),
                shape = RoundedCornerShape(18.dp),
                loadSize = 160.dp,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = album.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = Deathwish.colors.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = album.artist,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Deathwish.colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassCapsuleButton(
                        text = "Reproducir",
                        icon = Icons.Rounded.PlayArrow,
                        filled = true,
                        onClick = {
                            haptics.confirm()
                            engine.playQueue(album.songs, 0)
                            dismiss()
                        },
                    )
                    GlassCapsuleButton(
                        text = "",
                        icon = Icons.Rounded.Shuffle,
                        onClick = {
                            haptics.confirm()
                            engine.playShuffled(album.songs)
                            dismiss()
                        },
                    )
                }
            }
        }
        LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
            item(key = "info-h") { MetaHeader("Información del álbum") }
            items(info.size, key = { "info-$it" }) { i -> MetaRow(info[i]) }
            item(key = "songs-h") { MetaHeader("Canciones") }
            itemsIndexed(album.songs, key = { _, s -> s.id }) { index, song ->
                SongRow(
                    song = song,
                    isCurrent = playerState.current?.id == song.id,
                    isPlaying = playerState.isPlaying,
                    onClick = {
                        engine.playQueue(album.songs, index)
                        dismiss()
                    },
                    onMore = { controller.openSongMenu(song) },
                )
            }
            item(key = "end") { Spacer(Modifier.height(18.dp)) }
        }
    }
}

private val AlbumTagLabels = setOf("Artista del álbum", "Género", "Año", "Fecha", "Compositor", "Pistas del álbum")

private fun albumInfo(album: Album): List<MetaEntry> {
    val total = album.songs.sumOf { it.durationMs }
    val formats = album.songs
        .map { it.displayName.substringAfterLast('.', "").uppercase().ifBlank { "?" } }
        .groupingBy { it }.eachCount()
        .entries.sortedByDescending { it.value }
        .joinToString(", ") { if (distinctFormats(album) > 1) "${it.key} ×${it.value}" else it.key }
    val entries = mutableListOf(
        MetaEntry("Álbum", album.title),
        MetaEntry("Artista", album.artist),
        MetaEntry("Canciones", album.songs.size.toString()),
        MetaEntry("Duración total", formatTotal(total)),
    )
    if (formats.isNotBlank()) entries += MetaEntry("Formatos", formats)
    album.latestAddedSec.takeIf { it > 0 }?.let {
        entries += MetaEntry("Añadido", DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(it * 1000)))
    }
    return entries
}

private fun distinctFormats(album: Album): Int =
    album.songs.map { it.displayName.substringAfterLast('.', "").uppercase() }.distinct().size

private fun formatTotal(ms: Long): String {
    val minutes = ms / 60_000
    return if (minutes >= 60) "${minutes / 60} h ${minutes % 60} min" else "$minutes min"
}

// ============================================================================================ playlist / favoritas

@Composable
private fun PlaylistSheet(id: String, controller: OverlayController, onDismiss: () -> Unit) {
    val app = LocalRemedyApp.current
    val engine = app.engine
    val haptics = rememberHaptics()
    val library by app.musicRepository.state.collectAsStateWithLifecycle()
    val playlists by app.userLibrary.playlists.collectAsStateWithLifecycle()
    val favorites by app.userLibrary.favorites.collectAsStateWithLifecycle()
    val playerState by engine.state.collectAsStateWithLifecycle()

    val isFavorites = id == FavoritesId
    val playlist = playlists.firstOrNull { it.id == id }
    val byId = remember(library) { (library as? LibraryState.Ready)?.songs?.associateBy { it.id }.orEmpty() }
    val songs = remember(id, playlist, favorites, byId) {
        if (isFavorites) {
            byId.values.filter { it.id in favorites }.sortedBy { it.title.lowercase() }
        } else {
            playlist?.songIds?.mapNotNull { byId[it] }.orEmpty()
        }
    }
    var renaming by remember { mutableStateOf(false) }

    GlassBottomSheet(onDismiss = onDismiss, maxHeightFraction = 0.92f) { dismiss ->
        if (!isFavorites && playlist == null) {
            // La playlist se borró mientras estaba abierta
            LaunchedEffect(Unit) { dismiss() }
            return@GlassBottomSheet
        }
        Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp)) {
            if (renaming && playlist != null) {
                NameField(
                    initial = playlist.name,
                    placeholder = "Nombre",
                    actionText = "Listo",
                    onDone = {
                        app.userLibrary.renamePlaylist(playlist.id, it)
                        renaming = false
                    },
                )
            } else {
                Text(
                    text = if (isFavorites) "Favoritas" else playlist?.name.orEmpty(),
                    style = MaterialTheme.typography.headlineSmall,
                    color = Deathwish.colors.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = "${songs.size} canciones · ${formatTotal(songs.sumOf { it.durationMs })}",
                style = MaterialTheme.typography.bodyMedium,
                color = Deathwish.colors.textSecondary,
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassCapsuleButton(
                    text = "Reproducir",
                    icon = Icons.Rounded.PlayArrow,
                    filled = true,
                    onClick = {
                        if (songs.isNotEmpty()) {
                            haptics.confirm()
                            engine.playQueue(songs, 0)
                            dismiss()
                        }
                    },
                )
                GlassCapsuleButton(
                    text = "",
                    icon = Icons.Rounded.Shuffle,
                    onClick = {
                        if (songs.isNotEmpty()) {
                            haptics.confirm()
                            engine.playShuffled(songs)
                            dismiss()
                        }
                    },
                )
                if (!isFavorites && playlist != null) {
                    GlassCapsuleButton(text = "Renombrar", onClick = { renaming = !renaming })
                    GlassCapsuleButton(
                        text = "",
                        icon = Icons.Rounded.Delete,
                        onClick = {
                            haptics.confirm()
                            app.userLibrary.deletePlaylist(playlist.id)
                            dismiss()
                        },
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        if (songs.isEmpty()) {
            Text(
                text = if (isFavorites) "Toca el corazón en una canción para guardarla aquí." else "Aún no hay canciones. Usa «Añadir a una playlist» en cualquier canción.",
                style = MaterialTheme.typography.bodyMedium,
                color = Deathwish.colors.textSecondary,
                modifier = Modifier.padding(24.dp),
            )
        } else {
            LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
                itemsIndexed(songs, key = { _, s -> s.id }) { index, song ->
                    SongRow(
                        song = song,
                        isCurrent = playerState.current?.id == song.id,
                        isPlaying = playerState.isPlaying,
                        onClick = {
                            engine.playQueue(songs, index)
                            dismiss()
                        },
                        onMore = { controller.openSongMenu(song, playlistId = id) },
                    )
                }
                item(key = "end") { Spacer(Modifier.height(18.dp)) }
            }
        }
    }
}
