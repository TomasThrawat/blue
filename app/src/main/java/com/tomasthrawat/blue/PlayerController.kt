package com.tomasthrawat.blue

import android.content.Context
import android.content.Intent
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory

object PlayerController {
    private var player: ExoPlayer? = null

    internal fun sharedPlayer(context: Context): ExoPlayer = ensurePlayer(context)

    private fun ensurePlaybackService(context: Context) {
        try {
            context.applicationContext.startService(Intent(context.applicationContext, BlueMusicService::class.java))
        } catch (_: Exception) {}
    }

    private fun ensurePlayer(context: Context): ExoPlayer {
        player?.let { return it }
        val httpFactory = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
        val dataSourceFactory = DefaultDataSource.Factory(context.applicationContext, httpFactory)
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)
        return ExoPlayer.Builder(context.applicationContext)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()
            .also { player = it }
    }

    fun playStream(
        context: Context,
        url: String,
        headers: Map<String, String>,
        title: String,
        artist: String,
        artworkUrl: String?,
    ) {
        require(url.startsWith("https://")) { "The audio stream URL must use HTTPS." }
        ensurePlaybackService(context)
        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(headers)
        val dataSourceFactory = DefaultDataSource.Factory(context.applicationContext, httpFactory)
        val mediaItem = MediaItem.Builder()
            .setUri(url)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(artist)
                    .setArtworkUri(artworkUrl?.let(android.net.Uri::parse))
                    .build(),
            )
            .build()
        val mediaSource = DefaultMediaSourceFactory(dataSourceFactory).createMediaSource(mediaItem)
        val exo = ensurePlayer(context)
        exo.setMediaSource(mediaSource)
        exo.prepare()
        exo.playWhenReady = true
    }

    fun playLocal(context: Context, uri: android.net.Uri, title: String, artist: String, artworkUrl: String?) {
        ensurePlaybackService(context)
        val exo = ensurePlayer(context)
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

    fun isPlaying(): Boolean = player?.isPlaying == true

    fun positionMs(): Long = player?.currentPosition?.coerceAtLeast(0L) ?: 0L

    fun durationMs(): Long = player?.duration
        ?.takeIf { it > 0L && it != C.TIME_UNSET } ?: 0L

    fun seekTo(ms: Long) {
        player?.seekTo(ms.coerceAtLeast(0L))
    }

    fun stop() {
        player?.stop()
    }

    fun release() {
        player?.release()
        player = null
    }
}
