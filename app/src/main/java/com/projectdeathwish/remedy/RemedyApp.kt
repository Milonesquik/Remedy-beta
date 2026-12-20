package com.projectdeathwish.remedy

import android.app.Application
import com.projectdeathwish.remedy.audio.analysis.AnalysisStore
import com.projectdeathwish.remedy.audio.analysis.BpmAnalyzer
import com.projectdeathwish.remedy.audio.analysis.SqliteAnalysisStore
import com.projectdeathwish.remedy.audio.automix.AutoMixPipeline
import com.projectdeathwish.remedy.audio.masterdj.MasterDjEngine
import com.projectdeathwish.remedy.data.media.ArtworkLoader
import com.projectdeathwish.remedy.data.media.DynamicAccent
import com.projectdeathwish.remedy.data.media.MediaStoreSource
import com.projectdeathwish.remedy.data.lyrics.LyricsRepository
import com.projectdeathwish.remedy.data.prefs.SettingsRepository
import com.projectdeathwish.remedy.data.user.UserLibraryRepository
import com.projectdeathwish.remedy.data.media.AudioMetadataReader
import com.projectdeathwish.remedy.data.repository.MusicRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import com.projectdeathwish.remedy.data.media.LibraryWarmup
import com.projectdeathwish.remedy.domain.model.LibraryState

/**
 * Application + contenedor de dependencias manual (sin Hilt, para mantener el proyecto ligero).
 * Todo es perezoso: nada se crea hasta que la UI o el servicio lo piden.
 */
class RemedyApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        // Cuando la biblioteca está lista, sus primeras carátulas se cargan en segundo plano (ver LibraryWarmup)
        appScope.launch {
            val warmup = LibraryWarmup(artworkLoader, resources.displayMetrics.density)
            musicRepository.state.collectLatest { state ->
                if (state is LibraryState.Ready) warmup.warm(state)
            }
        }
    }

    val settingsRepository: SettingsRepository by lazy { SettingsRepository(this) }

    val musicRepository: MusicRepository by lazy {
        MusicRepository(this, MediaStoreSource(this), appScope)
    }

    private val analysisStore: AnalysisStore by lazy { SqliteAnalysisStore(this) }

    private val bpmAnalyzer: BpmAnalyzer by lazy { BpmAnalyzer(this, analysisStore) }

    /** Favoritas y playlists del usuario. */
    val userLibrary: UserLibraryRepository by lazy { UserLibraryRepository(this, appScope) }

    /** Lector de todos los metadatos de un archivo de audio. */
    val metadataReader: AudioMetadataReader by lazy { AudioMetadataReader(this) }

    val lyricsRepository: LyricsRepository by lazy { LyricsRepository(this) }

    val artworkLoader: ArtworkLoader by lazy { ArtworkLoader(this) }

    /** IA del AutoMix: Beat This! (pulsos) + LinkSeg (estructura) + Demucs (stems, solo equipos potentes) + género de las etiquetas. */
    val automix: AutoMixPipeline by lazy { AutoMixPipeline(this, analysisStore) }

    /** Motor AutoMix (antes MasterDJ): se crea en el hilo principal (los ExoPlayer lo exigen). */
    val engine: MasterDjEngine by lazy { MasterDjEngine(this, bpmAnalyzer, automix) }

    /** Acento tomado de la carátula en reproducción (modo Dinámico). Crea el motor, así que va en el hilo principal. */
    val dynamicAccent: DynamicAccent by lazy {
        DynamicAccent(artworkLoader, appScope).also { it.bind(engine) }
    }
}
