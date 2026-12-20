package com.projectdeathwish.remedy.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.projectdeathwish.remedy.domain.model.AccentMode
import com.projectdeathwish.remedy.domain.model.CustomEqPreset
import com.projectdeathwish.remedy.domain.model.EQ_BAND_COUNT
import com.projectdeathwish.remedy.domain.model.EQ_FLAT_GAINS
import com.projectdeathwish.remedy.domain.model.MixMode
import com.projectdeathwish.remedy.domain.model.RemedySettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "remedy_settings")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val UserName = stringPreferencesKey("user_name")
        val AvatarPath = stringPreferencesKey("avatar_path")
        val AccentMode = stringPreferencesKey("accent_mode")
        val AccentColor = intPreferencesKey("accent_color")
        val GlassDepth = floatPreferencesKey("glass_depth")
        val GlassFrost = floatPreferencesKey("glass_frost")
        val MixMode = stringPreferencesKey("mix_mode")
        val CrossfadeSeconds = intPreferencesKey("crossfade_seconds")
        val EqEnabled = booleanPreferencesKey("eq_enabled")
        // Ecualizador de 10 bandas (las claves del de 5 bandas, "eq_preset"/"eq_gains", ya no se leen)
        val EqPresetId = stringPreferencesKey("eq10_preset")
        val EqGains = stringPreferencesKey("eq10_gains")
        val EqPreamp = floatPreferencesKey("eq10_preamp")
        val EqAntiClip = booleanPreferencesKey("eq10_anticlip")
        val EqCustom = stringPreferencesKey("eq10_custom_presets")
        val LyricsFolder = stringPreferencesKey("lyrics_folder")
        val MusicFolder = stringPreferencesKey("music_folder")
    }

    val settings: Flow<RemedySettings> = context.settingsDataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { prefs ->
            val defaults = RemedySettings()
            RemedySettings(
                loaded = true,
                userName = prefs[Keys.UserName] ?: defaults.userName,
                avatarPath = prefs[Keys.AvatarPath],
                accentMode = prefs[Keys.AccentMode].toEnumOr(defaults.accentMode),
                accentColorArgb = prefs[Keys.AccentColor] ?: defaults.accentColorArgb,
                glassDepth = prefs[Keys.GlassDepth] ?: defaults.glassDepth,
                glassFrost = prefs[Keys.GlassFrost] ?: defaults.glassFrost,
                mixMode = prefs[Keys.MixMode].toEnumOr(defaults.mixMode),
                crossfadeSeconds = prefs[Keys.CrossfadeSeconds] ?: defaults.crossfadeSeconds,
                eqEnabled = prefs[Keys.EqEnabled] ?: defaults.eqEnabled,
                eqPresetId = prefs[Keys.EqPresetId] ?: defaults.eqPresetId,
                eqGains = readGains(prefs),
                eqPreampDb = prefs[Keys.EqPreamp] ?: defaults.eqPreampDb,
                eqAntiClip = prefs[Keys.EqAntiClip] ?: defaults.eqAntiClip,
                eqCustomPresets = readCustomPresets(prefs[Keys.EqCustom]),
                lyricsFolderUri = prefs[Keys.LyricsFolder],
                musicFolderUri = prefs[Keys.MusicFolder],
            )
        }

    suspend fun setUserName(name: String) = edit { it[Keys.UserName] = name }

    suspend fun setAvatarPath(path: String?) = edit { prefs ->
        if (path == null) {
            prefs.remove(Keys.AvatarPath)
        } else {
            prefs[Keys.AvatarPath] = path
        }
    }

    suspend fun setAccentMode(mode: AccentMode) = edit { it[Keys.AccentMode] = mode.name }

    suspend fun setAccentColor(argb: Int) = edit { it[Keys.AccentColor] = argb }

    suspend fun setGlassDepth(value: Float) = edit { it[Keys.GlassDepth] = value.coerceIn(0f, 1f) }

    suspend fun setGlassFrost(value: Float) = edit { it[Keys.GlassFrost] = value.coerceIn(0f, 1f) }

    suspend fun setMixMode(mode: MixMode) = edit { it[Keys.MixMode] = mode.name }

    suspend fun setCrossfadeSeconds(seconds: Int) = edit { it[Keys.CrossfadeSeconds] = seconds.coerceIn(0, 12) }

    suspend fun setEqEnabled(enabled: Boolean) = edit { it[Keys.EqEnabled] = enabled }

    /** Guarda de una vez el preset elegido, las ganancias de las 10 bandas y el preamplificador. */
    suspend fun setEq(presetId: String, gains: List<Float>, preampDb: Float) = edit {
        it[Keys.EqPresetId] = presetId
        it[Keys.EqGains] = gains.joinToString(",")
        it[Keys.EqPreamp] = preampDb
    }

    suspend fun setEqAntiClip(enabled: Boolean) = edit { it[Keys.EqAntiClip] = enabled }

    suspend fun setEqCustomPresets(presets: List<CustomEqPreset>) = edit { it[Keys.EqCustom] = writeCustomPresets(presets) }

    suspend fun setLyricsFolder(uri: String?) = edit { prefs ->
        if (uri == null) {
            prefs.remove(Keys.LyricsFolder)
        } else {
            prefs[Keys.LyricsFolder] = uri
        }
    }

    suspend fun setMusicFolder(uri: String?) = edit { prefs ->
        if (uri == null) {
            prefs.remove(Keys.MusicFolder)
        } else {
            prefs[Keys.MusicFolder] = uri
        }
    }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.settingsDataStore.edit { block(it) }
    }

    private fun readGains(prefs: Preferences): List<Float> =
        prefs[Keys.EqGains]
            ?.split(",")
            ?.mapNotNull { it.toFloatOrNull() }
            ?.takeIf { it.size == EQ_BAND_COUNT }
            ?: EQ_FLAT_GAINS

    private fun readCustomPresets(raw: String?): List<CustomEqPreset> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val obj = array.getJSONObject(index)
                val gainsJson = obj.getJSONArray("gains")
                val gains = (0 until gainsJson.length()).map { gainsJson.getDouble(it).toFloat() }
                if (gains.size != EQ_BAND_COUNT) return@mapNotNull null
                CustomEqPreset(
                    id = obj.getString("id"),
                    name = obj.getString("name"),
                    gains = gains,
                    preampDb = obj.optDouble("preamp", 0.0).toFloat(),
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun writeCustomPresets(presets: List<CustomEqPreset>): String {
        val array = JSONArray()
        for (preset in presets) {
            array.put(
                JSONObject()
                    .put("id", preset.id)
                    .put("name", preset.name)
                    .put("preamp", preset.preampDb.toDouble())
                    .put("gains", JSONArray(preset.gains.map { it.toDouble() })),
            )
        }
        return array.toString()
    }
}

private inline fun <reified T : Enum<T>> String?.toEnumOr(default: T): T =
    this?.let { name -> enumValues<T>().firstOrNull { it.name == name } } ?: default
