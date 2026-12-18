package com.tomasthrawat.blue

import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

class BlueMusicService : MediaSessionService() {
    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        mediaSession = MediaSession.Builder(this, PlayerController.sharedPlayer(this)).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onDestroy() {
        mediaSession?.release()
        mediaSession = null
        PlayerController.release()
        super.onDestroy()
    }
}
