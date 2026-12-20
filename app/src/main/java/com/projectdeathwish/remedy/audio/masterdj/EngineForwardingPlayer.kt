package com.projectdeathwish.remedy.audio.masterdj

import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player

/**
 * Envuelve el ExoPlayer de un deck para que la notificación y los controles del sistema
 * (play/pausa, siguiente, anterior, seek) pasen por el motor MasterDJ, que es quien conoce la cola.
 */
class EngineForwardingPlayer(
    player: Player,
    private val controls: PlaybackControls,
) : ForwardingPlayer(player) {

    override fun getAvailableCommands(): Player.Commands =
        super.getAvailableCommands().buildUpon()
            .addAll(
                Player.COMMAND_SEEK_TO_NEXT,
                Player.COMMAND_SEEK_TO_PREVIOUS,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            )
            .build()

    override fun isCommandAvailable(command: Int): Boolean = availableCommands.contains(command)

    override fun play() = controls.resume()

    override fun pause() = controls.pause()

    override fun setPlayWhenReady(playWhenReady: Boolean) {
        if (playWhenReady) controls.resume() else controls.pause()
    }

    override fun seekToNext() = controls.next()

    override fun seekToNextMediaItem() = controls.next()

    override fun seekToPrevious() = controls.previous()

    override fun seekToPreviousMediaItem() = controls.previous()

    override fun hasNextMediaItem(): Boolean = controls.hasNext()

    override fun hasPreviousMediaItem(): Boolean = true

    override fun seekTo(positionMs: Long) = controls.seekTo(positionMs)

    override fun seekTo(mediaItemIndex: Int, positionMs: Long) = controls.seekTo(positionMs)
}
