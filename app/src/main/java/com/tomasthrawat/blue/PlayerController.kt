package com.tomasthrawat.blue

import android.content.Context
import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory

object PlayerController {
    private var player: ExoPlayer? = null
    @Volatile private var previousQueueAction: (() -> Unit)? = null
    @Volatile private var nextQueueAction: (() -> Unit)? = null

    fun setQueueNavigation(previous: () -> Unit, next: () -> Unit) {
        previousQueueAction = previous
        nextQueueAction = next
    }

    fun clearQueueNavigation() {
        previousQueueAction = null
        nextQueueAction = null
    }

    internal fun skipPreviousFromNotification() { previousQueueAction?.invoke() }
    internal fun skipNextFromNotification() { nextQueueAction?.invoke() }

    internal fun sharedPlayer(context: Context): ExoPlayer = ensurePlayer(context)

    /** Start the session service from the foreground app; Media3 owns notification-controller binding. */
    private fun ensurePlaybackService(context: Context) {
        val appContext = context.applicationContext
        appContext.startService(Intent(appContext, BlueMusicService::class.java))
    }

    private fun ensurePlayer(context: Context): ExoPlayer {
        player?.let { return it }
        val httpFactory = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
        val dataSourceFactory = DefaultDataSource.Factory(context.applicationContext, httpFactory)
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)
        return ExoPlayer.Builder(context.applicationContext)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()
            .also { exo ->
                exo.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                        .build(),
                    true,
                )
                exo.setHandleAudioBecomingNoisy(true)
                exo.addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        CrashDiagnostics.recordEvent("ExoPlayer state changed: ${playbackStateName(playbackState)}")
                    }
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        CrashDiagnostics.recordEvent("ExoPlayer isPlaying=$isPlaying")
                    }
                    override fun onPlayerError(error: PlaybackException) {
                        CrashDiagnostics.recordPlayerError(error)
                    }
                })
                CrashDiagnostics.recordEvent("ExoPlayer instance created")
                player = exo
            }
    }

    suspend fun playStream(
        context: Context,
        url: String,
        headers: Map<String, String>,
        title: String,
        artist: String,
        artworkUrl: String?,
    ) {
        require(url.startsWith("https://")) { "The audio stream URL must use HTTPS." }
        CrashDiagnostics.recordEvent("Starting remote playback: title=$title")
        val exo = ensurePlayer(context)
        ensurePlaybackService(context)
        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(headers)
        val dataSourceFactory = DefaultDataSource.Factory(context.applicationContext, httpFactory)
        val mediaItem = MediaItem.Builder()
            .setUri(url)
            .apply { streamMimeType(url)?.let(::setMimeType) }
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(artist)
                    .setArtworkUri(artworkUrl?.let(android.net.Uri::parse))
                    .build(),
            )
            .build()
        val mediaSource = DefaultMediaSourceFactory(dataSourceFactory).createMediaSource(mediaItem)
        exo.setMediaSource(mediaSource)
        exo.prepare()
        exo.playWhenReady = true
    }

    suspend fun playLocal(context: Context, uri: android.net.Uri, title: String, artist: String, artworkUrl: String?) {
        CrashDiagnostics.recordEvent("Starting local playback: title=$title")
        val exo = ensurePlayer(context)
        ensurePlaybackService(context)
        val item = MediaItem.Builder()
            .setUri(uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(artist)
                    .setArtworkUri(artworkUrl?.let(android.net.Uri::parse))
                    .build(),
            )
            .build()
        exo.setMediaItem(item)
        exo.prepare()
        exo.playWhenReady = true
    }

    fun setPlaying(playing: Boolean) {
        player?.playWhenReady = playing
    }

    /** True when playback is requested, including while ExoPlayer is buffering between segments. */
    fun isPlaying(): Boolean = player?.let { it.playWhenReady && it.playbackState != Player.STATE_ENDED } == true

    fun isSeekable(): Boolean = player?.isCurrentMediaItemSeekable == true

    fun positionMs(): Long = player?.currentPosition?.coerceAtLeast(0L) ?: 0L

    fun durationMs(): Long = player?.duration
        ?.takeIf { it > 0L && it != C.TIME_UNSET } ?: 0L

    fun seekTo(ms: Long) {
        val exo = player ?: return
        val duration = exo.duration.takeIf { it > 0L && it != C.TIME_UNSET }
        val requested = ms.coerceAtLeast(0L)
        val target = duration?.let { requested.coerceAtMost(it) } ?: requested
        exo.seekTo(target)
    }

    private fun playbackStateName(state: Int): String = when (state) {
        Player.STATE_IDLE -> "IDLE"
        Player.STATE_BUFFERING -> "BUFFERING"
        Player.STATE_READY -> "READY"
        Player.STATE_ENDED -> "ENDED"
        else -> "UNKNOWN($state)"
    }

    private fun streamMimeType(url: String): String? {
        val uri = android.net.Uri.parse(url)
        val declared = uri.getQueryParameter("mime")?.substringBefore(';')?.lowercase()
        return when {
            declared?.contains("mpegurl") == true -> MimeTypes.APPLICATION_M3U8
            declared?.startsWith("audio/") == true -> declared
            uri.lastPathSegment?.endsWith(".m3u8", ignoreCase = true) == true -> MimeTypes.APPLICATION_M3U8
            else -> null
        }
    }

    fun stop() {
        player?.stop()
    }

    fun release() {
        player?.release()
        player = null
    }
}
