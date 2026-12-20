package com.projectdeathwish.remedy.data.user

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.projectdeathwish.remedy.domain.model.Playlist
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.UUID

private val Context.userDataStore: DataStore<Preferences> by preferencesDataStore(name = "remedy_user_library")

/**
 * Lo que el usuario guarda dentro de la app: canciones favoritas y playlists. Todo local (DataStore), en JSON simple.
 * Los flujos son StateFlow: la UI los lee sin esperas y los cambios se guardan en segundo plano.
 */
class UserLibraryRepository(
    private val context: Context,
    private val scope: CoroutineScope,
) {
    private object Keys {
        val Favorites = stringPreferencesKey("favorites")
        val Playlists = stringPreferencesKey("playlists")
    }

    private val _favorites = MutableStateFlow<Set<Long>>(emptySet())
    val favorites: StateFlow<Set<Long>> = _favorites.asStateFlow()

    private val _playlists = MutableStateFlow<List<Playlist>>(emptyList())
    val playlists: StateFlow<List<Playlist>> = _playlists.asStateFlow()

    init {
        scope.launch {
            val prefs = context.userDataStore.data
                .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
                .first()
            // Si el usuario ya tocó algo antes de que termine la lectura, no se pisa
            if (_favorites.value.isEmpty()) _favorites.value = decodeFavorites(prefs[Keys.Favorites])
            if (_playlists.value.isEmpty()) _playlists.value = decodePlaylists(prefs[Keys.Playlists])
        }
    }

    // ------------------------------------------------------------------ favoritas

    fun isFavorite(songId: Long): Boolean = songId in _favorites.value

    fun toggleFavorite(songId: Long) {
        val next = _favorites.value.toMutableSet()
        if (!next.add(songId)) next.remove(songId)
        _favorites.value = next
        saveFavorites()
    }

    // ------------------------------------------------------------------ playlists

    /** Crea una playlist (con [firstSongId] dentro si se da) y devuelve su id. */
    fun createPlaylist(name: String, firstSongId: Long? = null): String {
        val playlist = Playlist(
            id = UUID.randomUUID().toString(),
            name = name.trim().ifBlank { "Playlist nueva" },
            songIds = listOfNotNull(firstSongId),
            createdAt = System.currentTimeMillis(),
        )
        _playlists.value = _playlists.value + playlist
        savePlaylists()
        return playlist.id
    }

    fun renamePlaylist(id: String, name: String) = update(id) { it.copy(name = name.trim().ifBlank { it.name }) }

    fun deletePlaylist(id: String) {
        _playlists.value = _playlists.value.filterNot { it.id == id }
        savePlaylists()
    }

    /** Añade canciones al final; las que ya estaban no se repiten. */
    fun addToPlaylist(id: String, songIds: List<Long>) = update(id) { p ->
        p.copy(songIds = p.songIds + songIds.filterNot { it in p.songIds }.distinct())
    }

    fun removeFromPlaylist(id: String, songId: Long) = update(id) { p -> p.copy(songIds = p.songIds - songId) }

    private fun update(id: String, change: (Playlist) -> Playlist) {
        _playlists.value = _playlists.value.map { if (it.id == id) change(it) else it }
        savePlaylists()
    }

    // ------------------------------------------------------------------ persistencia

    private fun saveFavorites() {
        val encoded = _favorites.value.joinToString(",")
        scope.launch { context.userDataStore.edit { it[Keys.Favorites] = encoded } }
    }

    private fun savePlaylists() {
        val encoded = encodePlaylists(_playlists.value)
        scope.launch { context.userDataStore.edit { it[Keys.Playlists] = encoded } }
    }

    private fun decodeFavorites(raw: String?): Set<Long> =
        raw.orEmpty().split(',').mapNotNull { it.trim().toLongOrNull() }.toSet()

    private fun encodePlaylists(list: List<Playlist>): String {
        val array = JSONArray()
        for (p in list) {
            array.put(
                JSONObject()
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("created", p.createdAt)
                    .put("songs", JSONArray(p.songIds)),
            )
        }
        return array.toString()
    }

    private fun decodePlaylists(raw: String?): List<Playlist> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                val songs = o.optJSONArray("songs")
                Playlist(
                    id = o.getString("id"),
                    name = o.optString("name", "Playlist"),
                    songIds = songs?.let { a -> (0 until a.length()).map { a.getLong(it) } }.orEmpty(),
                    createdAt = o.optLong("created", 0L),
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }
}
