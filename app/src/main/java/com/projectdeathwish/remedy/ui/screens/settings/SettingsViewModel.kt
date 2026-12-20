package com.projectdeathwish.remedy.ui.screens.settings

import android.app.Application
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.projectdeathwish.remedy.RemedyApp
import com.projectdeathwish.remedy.audio.automix.AutoMixStatus
import com.projectdeathwish.remedy.data.prefs.SettingsRepository
import com.projectdeathwish.remedy.domain.model.AccentMode
import com.projectdeathwish.remedy.domain.model.CustomEqPreset
import com.projectdeathwish.remedy.domain.model.EQ_CUSTOM_ID
import com.projectdeathwish.remedy.domain.model.EQ_FLAT_GAINS
import com.projectdeathwish.remedy.domain.model.EqPresets
import com.projectdeathwish.remedy.domain.model.MixMode
import com.projectdeathwish.remedy.domain.model.RemedySettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class SettingsViewModel(
    private val app: Application,
    private val repository: SettingsRepository,
) : ViewModel() {

    // Valores "en vivo" para sliders: la UI responde al instante y a DataStore se escribe con debounce.
    private val depthLive = MutableStateFlow<Float?>(null)
    private val eqLive = MutableStateFlow<EqLive?>(null)
    private val frostLive = MutableStateFlow<Float?>(null)
    private var frostJob: Job? = null
    private var depthJob: Job? = null
    private var eqJob: Job? = null

    /** Estado de los modelos de IA del AutoMix (se muestra en la sección Mezcla). */
    val automixStatus: StateFlow<AutoMixStatus> = (app as RemedyApp).automix.status
    val automixTest: StateFlow<String?> = (app as RemedyApp).automix.testResult

    fun downloadAutomix(withStems: Boolean) = (app as RemedyApp).automix.download(withStems)
    fun cancelAutomixDownload() = (app as RemedyApp).automix.cancelDownload()
    fun deleteAutomixStems() = (app as RemedyApp).automix.deleteStems()
    fun testAutomix() = (app as RemedyApp).automix.selfTest()

    init {
        (app as RemedyApp).automix.warmUp()
    }

    val settings: StateFlow<RemedySettings> = combine(
        repository.settings,
        depthLive,
        eqLive,
        frostLive,
    ) { stored, depth, eq, frost ->
        stored.copy(
            glassDepth = depth ?: stored.glassDepth,
            glassFrost = frost ?: stored.glassFrost,
            eqPresetId = eq?.presetId ?: stored.eqPresetId,
            eqGains = eq?.gains ?: stored.eqGains,
            eqPreampDb = eq?.preampDb ?: stored.eqPreampDb,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, RemedySettings())

    fun setUserName(name: String) {
        viewModelScope.launch { repository.setUserName(name.take(32)) }
    }

    fun onAvatarPicked(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            val path = withContext(Dispatchers.IO) { copyAvatar(uri) }
            if (path != null) repository.setAvatarPath(path)
        }
    }

    fun setAccentMode(mode: AccentMode) {
        viewModelScope.launch { repository.setAccentMode(mode) }
    }

    fun setAccentColor(argb: Int) {
        viewModelScope.launch {
            repository.setAccentColor(argb)
            repository.setAccentMode(AccentMode.SOLID)
        }
    }

    fun setGlassDepth(value: Float) {
        depthLive.value = value
        depthJob?.cancel()
        depthJob = viewModelScope.launch {
            delay(250)
            repository.setGlassDepth(value)
        }
    }

    fun setGlassFrost(value: Float) {
        frostLive.value = value
        frostJob?.cancel()
        frostJob = viewModelScope.launch {
            delay(250)
            repository.setGlassFrost(value)
        }
    }

    fun setLyricsFolder(uri: Uri?) {
        viewModelScope.launch { repository.setLyricsFolder(uri?.toString()) }
    }

    fun setMusicFolder(uri: Uri?) {
        viewModelScope.launch { repository.setMusicFolder(uri?.toString()) }
    }

    fun setMixMode(mode: MixMode) {
        viewModelScope.launch { repository.setMixMode(mode) }
    }

    fun setCrossfadeSeconds(seconds: Int) {
        viewModelScope.launch { repository.setCrossfadeSeconds(seconds) }
    }

    fun setEqEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setEqEnabled(enabled) }
    }

    fun setEqAntiClip(enabled: Boolean) {
        viewModelScope.launch { repository.setEqAntiClip(enabled) }
    }

    /** Lo que se está ajustando ahora mismo (la interfaz responde al instante; a disco se escribe con retardo). */
    private class EqLive(val presetId: String, val gains: List<Float>, val preampDb: Float)

    private fun currentEq(): EqLive =
        eqLive.value ?: settings.value.let { EqLive(it.eqPresetId, it.eqGains, it.eqPreampDb) }

    private fun pushEq(next: EqLive, debounce: Boolean) {
        eqLive.value = next
        eqJob?.cancel()
        eqJob = viewModelScope.launch {
            if (debounce) delay(250)
            repository.setEq(next.presetId, next.gains, next.preampDb)
        }
    }

    /** Elegir un preset (de fábrica o guardado por el usuario) aplica sus ganancias y su preamplificador. */
    fun selectEqPreset(id: String) {
        val builtIn = EqPresets.find(id)
        if (builtIn != null) {
            pushEq(EqLive(builtIn.id, builtIn.gains, builtIn.preampDb), debounce = false)
            return
        }
        val custom = settings.value.eqCustomPresets.firstOrNull { it.id == id } ?: return
        pushEq(EqLive(custom.id, custom.gains, custom.preampDb), debounce = false)
    }

    /** Mover una banda a mano convierte el preset en "Personalizado". */
    fun setEqGain(band: Int, gainDb: Float) {
        val current = currentEq()
        if (band !in current.gains.indices) return
        val gains = current.gains.toMutableList().also { it[band] = gainDb }
        pushEq(EqLive(EQ_CUSTOM_ID, gains, current.preampDb), debounce = true)
    }

    fun setEqPreamp(db: Float) {
        val current = currentEq()
        pushEq(EqLive(EQ_CUSTOM_ID, current.gains, db), debounce = true)
    }

    fun resetEq() {
        pushEq(EqLive(EqPresets.FLAT_ID, EQ_FLAT_GAINS, 0f), debounce = false)
    }

    /** Guarda la curva actual como un preset propio y lo deja seleccionado. */
    fun saveEqPreset(name: String) {
        val clean = name.trim().take(24)
        if (clean.isEmpty()) return
        val current = currentEq()
        val preset = CustomEqPreset(
            id = "c_${System.currentTimeMillis()}",
            name = clean,
            gains = current.gains,
            preampDb = current.preampDb,
        )
        val updated = settings.value.eqCustomPresets + preset
        viewModelScope.launch { repository.setEqCustomPresets(updated) }
        pushEq(EqLive(preset.id, preset.gains, preset.preampDb), debounce = false)
    }

    fun deleteEqPreset(id: String) {
        val updated = settings.value.eqCustomPresets.filterNot { it.id == id }
        viewModelScope.launch { repository.setEqCustomPresets(updated) }
        val current = currentEq()
        if (current.presetId == id) pushEq(EqLive(EQ_CUSTOM_ID, current.gains, current.preampDb), debounce = false)
    }

    /** Copia la foto elegida al almacenamiento privado (los URI del selector no son permanentes). */
    private fun copyAvatar(source: Uri): String? {
        return try {
            val dir = File(app.filesDir, "avatar").apply { mkdirs() }
            val target = File(dir, "avatar_${System.currentTimeMillis()}.jpg")
            val input = app.contentResolver.openInputStream(source) ?: return null
            input.use { stream -> target.outputStream().use { out -> stream.copyTo(out) } }
            dir.listFiles()?.filter { it != target }?.forEach { it.delete() }
            target.absolutePath
        } catch (e: Exception) {
            null
        }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as RemedyApp
                SettingsViewModel(app, app.settingsRepository)
            }
        }
    }
}
