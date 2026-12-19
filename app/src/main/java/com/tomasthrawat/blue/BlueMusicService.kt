package com.tomasthrawat.blue

import android.os.Bundle
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

@OptIn(UnstableApi::class)
class BlueMusicService : MediaSessionService() {
    private var mediaSession: MediaSession? = null

    private val previousCommand = SessionCommand(ACTION_PREVIOUS, Bundle.EMPTY)
    private val nextCommand = SessionCommand(ACTION_NEXT, Bundle.EMPTY)

    private val sessionCallback = object : MediaSession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            // Start with the controller-specific Media3 defaults. The deprecated
            // one-argument builder can leave player commands unavailable, which
            // breaks transport control interoperability.
            val commands = MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                .build()
                .availableSessionCommands
                .buildUpon()
                .add(previousCommand)
                .add(nextCommand)
                .build()

            return MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                .setAvailableSessionCommands(commands)
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                ACTION_PREVIOUS -> PlayerController.skipPreviousFromNotification()
                ACTION_NEXT -> PlayerController.skipNextFromNotification()
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }
    }

    override fun onCreate() {
        super.onCreate()
        mediaSession = MediaSession.Builder(this, PlayerController.sharedPlayer(this))
            .setCallback(sessionCallback)
            .setCustomLayout(
                listOf(
                    CommandButton.Builder(CommandButton.ICON_PREVIOUS)
                        .setSessionCommand(previousCommand)
                        .build(),
                    CommandButton.Builder(CommandButton.ICON_NEXT)
                        .setSessionCommand(nextCommand)
                        .build(),
                ),
            )
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onDestroy() {
        mediaSession?.release()
        mediaSession = null
        PlayerController.release()
        super.onDestroy()
    }

    private companion object {
        const val ACTION_PREVIOUS = "com.tomasthrawat.blue.action.PREVIOUS_TRACK"
        const val ACTION_NEXT = "com.tomasthrawat.blue.action.NEXT_TRACK"
    }
}
