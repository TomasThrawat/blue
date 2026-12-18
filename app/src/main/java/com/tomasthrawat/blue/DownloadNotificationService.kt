package com.tomasthrawat.blue

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import java.util.concurrent.atomic.AtomicLong

internal object DownloadNotificationController {
    internal const val CHANNEL_ID = "blue_music_downloads"
    internal const val NOTIFICATION_ID = 3107
    internal const val ACTION_START = "com.tomasthrawat.blue.action.START_DOWNLOAD_NOTIFICATION"

    private val lastUpdateAt = AtomicLong(0L)

    fun start(context: Context, totalTracks: Int) {
        ensureChannel(context)
        val intent = Intent(context, DownloadNotificationService::class.java)
            .setAction(ACTION_START)
            .putExtra(EXTRA_TOTAL_TRACKS, totalTracks.coerceAtLeast(1))
        try {
            ContextCompat.startForegroundService(context, intent)
        } catch (_: RuntimeException) {
            // The download itself can still run; Android may hide notifications when permission is denied.
        }
    }

    fun update(context: Context, progress: DownloadProgress, force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        val previous = lastUpdateAt.get()
        if (!force && now - previous < 450L) return
        if (!lastUpdateAt.compareAndSet(previous, now)) return
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, buildNotification(context, progress))
        } catch (_: SecurityException) { }
    }

    fun finish(context: Context) {
        try {
            context.stopService(Intent(context, DownloadNotificationService::class.java))
        } catch (_: RuntimeException) { }
        lastUpdateAt.set(0L)
    }

    internal fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "Music downloads", NotificationManager.IMPORTANCE_LOW).apply {
                        description = "Progress for songs saved for offline listening"
                        setShowBadge(false)
                    },
                )
            }
        }
    }

    internal fun initialNotification(context: Context, totalTracks: Int): Notification {
        val title = if (totalTracks > 1) "Preparing $totalTracks songs" else "Preparing song download"
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText("Getting the audio ready…")
            .setContentIntent(openAppPendingIntent(context))
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(0, 0, true)
            .build()
    }

    private fun buildNotification(context: Context, progress: DownloadProgress): Notification {
        val total = progress.totalBytes?.takeIf { it > 0L }
        val percent = total?.let {
            ((progress.downloadedBytes.coerceIn(0L, it) * 100L) / it).toInt().coerceIn(0, 100)
        }
        val processedTracks = progress.completedTracks + progress.failedTracks
        val terminal = progress.status == "Completed" || processedTracks >= progress.trackNumber
        val currentTrackPending = if (terminal) 0 else 1
        val remainingTracks = (progress.totalTracks - processedTracks - currentTrackPending).coerceAtLeast(0)
        val queueText = if (progress.totalTracks > 1) {
            "${progress.trackNumber}/${progress.totalTracks} · $remainingTracks songs left"
        } else {
            "Single song"
        }
        val aggregateMaximum = (progress.totalTracks * 100).coerceAtLeast(100)
        val activeTrackProgress = if (terminal) 0 else (percent ?: 0)
        val aggregateProgress = (processedTracks * 100 + activeTrackProgress)
            .coerceIn(0, aggregateMaximum)
        val detailText = when {
            progress.status == "Completed" -> "Saved successfully"
            progress.status.startsWith("Failed") -> "Download failed"
            progress.status == "Preparing" -> "Preparing audio…"
            progress.status == "Retrying with a single stream" -> "Retrying download…"
            progress.status == "Saving to download location" -> "Saving file · ${percent?.let { "$it%" } ?: "Saving"}"
            percent != null -> buildString {
                append("$percent%")
                append(" · ${formatBytes((total!! - progress.downloadedBytes).coerceAtLeast(0L))} left")
                progress.remainingMillis?.let { append(" · ${formatEta(it)} left") }
            }
            else -> "Downloading audio…"
        }
        val title = if (progress.totalTracks > 1) "Downloading songs" else "Downloading song"
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText("${progress.track.title.ifBlank { "Unknown song" }} · $detailText")
            .setSubText(queueText)
            .setContentIntent(openAppPendingIntent(context))
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(!terminal)
            .setAutoCancel(terminal)
            .setOnlyAlertOnce(true)
            .setProgress(aggregateMaximum, aggregateProgress, percent == null && !terminal)
            .build()
    }

    private fun openAppPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun formatBytes(bytes: Long): String = when {
        bytes >= 1024L * 1024L * 1024L -> String.format("%.1f GB", bytes / (1024.0 * 1024.0 * 1024.0))
        bytes >= 1024L * 1024L -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> String.format("%.0f KB", bytes / 1024.0)
        else -> "$bytes B"
    }

    private fun formatEta(milliseconds: Long): String {
        val seconds = (milliseconds / 1_000L).coerceAtLeast(1L)
        return if (seconds < 60L) "${seconds}s" else "${seconds / 60L}m ${seconds % 60L}s"
    }

    private const val EXTRA_TOTAL_TRACKS = "total_tracks"
}

class DownloadNotificationService : Service() {
    override fun onCreate() {
        super.onCreate()
        DownloadNotificationController.ensureChannel(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val totalTracks = intent?.getIntExtra("total_tracks", 1)?.coerceAtLeast(1) ?: 1
        val notification = DownloadNotificationController.initialNotification(this, totalTracks)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(
                    this,
                    DownloadNotificationController.NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                )
            } else {
                startForeground(DownloadNotificationController.NOTIFICATION_ID, notification)
            }
        } catch (_: RuntimeException) {
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}
