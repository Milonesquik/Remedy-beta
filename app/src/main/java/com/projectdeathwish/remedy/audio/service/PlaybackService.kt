package com.projectdeathwish.remedy.audio.service

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.projectdeathwish.remedy.RemedyApp

/**
 * Servicio en primer plano con la notificación multimedia y los controles de pantalla de bloqueo.
 * El reproductor real vive en el motor MasterDJ; aquí solo se expone su deck activo a la sesión.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val engine = (application as RemedyApp).engine
        session = MediaSession.Builder(this, engine.sessionPlayer()).build()
        // En cada relevo de deck la sesión pasa a representar al nuevo reproductor
        engine.onActiveDeckChanged = { player -> session?.player = player }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: android.content.Intent?) {
        val playing = session?.player?.playWhenReady == true
        if (!playing) stopSelf()
    }

    override fun onDestroy() {
        (application as RemedyApp).engine.onActiveDeckChanged = null
        session?.release()
        session = null
        super.onDestroy()
    }
}
