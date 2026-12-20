package com.projectdeathwish.remedy.audio.masterdj

import com.projectdeathwish.remedy.domain.model.Song

/** Estado de reproducción para la UI. La posición va aparte (flujo propio) para no recomponer todo en cada tick. */
data class PlayerState(
    val queue: List<Song> = emptyList(),
    val index: Int = -1,
    val isPlaying: Boolean = false,
    val isMixing: Boolean = false,
    /** Mientras se mezcla con el AutoMix IA: qué decidió ("Rock → Metal · mezcla DJ"). Null si no hay IA o no se mezcla. */
    val mixLabel: String? = null,
    /** Modo aleatorio: lo que falta por sonar está mezclado (se puede volver al orden original). */
    val shuffle: Boolean = false,
) {
    val current: Song? get() = queue.getOrNull(index)
    val hasNext: Boolean get() = index in 0 until queue.lastIndex
}

/** Lo que el motor ofrece a la notificación / sesión multimedia. */
interface PlaybackControls {
    fun resume()
    fun pause()
    fun next()
    fun previous()
    fun seekTo(positionMs: Long)
    fun hasNext(): Boolean
}
