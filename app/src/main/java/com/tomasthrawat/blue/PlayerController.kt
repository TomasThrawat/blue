package com.tomasthrawat.blue

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer

/**
 * Single shared ExoPlayer instance used to stream resolved YouTube Music audio URLs
 * (and, in future, local downloaded files). Kept as a plain singleton rather than a
 * ViewModel so it survives the single-Activity Compose screens in this app.
 */
object PlayerController {
    private var player: ExoPlayer? = null
    private var currentUrl: String? = null

    private fun ensurePlayer(context: Context): ExoPlayer =
        player ?: ExoPlayer.Builder(context.applicationContext).build().also { player = it }

    fun playUrl(context: Context, url: String) {
        val exo = ensurePlayer(context)
        if (currentUrl == url) {
            exo.playWhenReady = true
            return
        }
        currentUrl = url
        exo.setMediaItem(MediaItem.fromUri(url))
        exo.prepare()
        exo.playWhenReady = true
    }

    fun setPlaying(playing: Boolean) {
        player?.playWhenReady = playing
    }

    fun isPlaying(): Boolean = player?.playWhenReady == true

    fun positionMs(): Long = player?.currentPosition?.coerceAtLeast(0L) ?: 0L

    fun durationMs(): Long = player?.duration?.takeIf { it > 0 } ?: 0L

    fun seekTo(ms: Long) {
        player?.seekTo(ms.coerceAtLeast(0L))
    }

    fun stop() {
        player?.stop()
        currentUrl = null
    }

    fun release() {
        player?.release()
        player = null
        currentUrl = null
    }
}
