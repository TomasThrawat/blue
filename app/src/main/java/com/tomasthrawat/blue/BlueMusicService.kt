package com.tomasthrawat.blue

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.os.Process
import android.util.Log
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionCommands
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
            // Match Metrolist's trust boundary: the app and Media3's own notification
            // controller receive the normal transport command set. Other controllers
            // can read and control the current item, but cannot replace the queue.
            val trusted = controller.isTrusted ||
                controller.uid == Process.myUid() ||
                session.isMediaNotificationController(controller)

            val sessionCommands = if (trusted) {
                MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                    .add(previousCommand)
                    .add(nextCommand)
                    .build()
            } else {
                SessionCommands.Builder()
                    .add(previousCommand)
                    .add(nextCommand)
                    .build()
            }

            val playerCommands = if (trusted) {
                MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS
            } else {
                Player.Commands.Builder()
                    .add(Player.COMMAND_PLAY_PAUSE)
                    .add(Player.COMMAND_PREPARE)
                    .add(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
                    .add(Player.COMMAND_GET_CURRENT_MEDIA_ITEM)
                    .add(Player.COMMAND_GET_TIMELINE)
                    .add(Player.COMMAND_GET_METADATA)
                    .build()
            }

            Log.d(TAG, "Controller connected: package=${controller.packageName}, trusted=$trusted, notification=${session.isMediaNotificationController(controller)}")
            return MediaSession.ConnectionResult.accept(sessionCommands, playerCommands)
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
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val session = MediaSession.Builder(this, PlayerController.sharedPlayer(this))
            .setSessionActivity(openAppIntent)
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
        mediaSession = session
        // Register now. Media3 creates its own flagged MediaController here and
        // uses it to publish/update the system media notification.
        addSession(session)
        Log.d(TAG, "MediaSession registered with MediaSessionService")
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        val session = mediaSession
        Log.d(TAG, "onGetSession: package=${controllerInfo.packageName}, available=${session != null}")
        return session
    }

    override fun onDestroy() {
        mediaSession?.release()
        mediaSession = null
        PlayerController.release()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "BlueMusicService"
        const val ACTION_PREVIOUS = "com.tomasthrawat.blue.action.PREVIOUS_TRACK"
        const val ACTION_NEXT = "com.tomasthrawat.blue.action.NEXT_TRACK"
    }
}
