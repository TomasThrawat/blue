package com.tomasthrawat.blue

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

internal object LocalMusicStore {
    private const val PREFS = "blue_local_music"
    private const val LIKES = "likes"
    private const val DOWNLOADS = "downloads"

    fun load(context: Context, key: String): List<MusicTrack> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(key, "[]") ?: "[]"
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val id = item.optString("id")
                    val title = item.optString("title")
                    if (id.isBlank() || title.isBlank()) continue
                    add(MusicTrack(
                        videoId = id,
                        title = title,
                        artist = item.optString("artist", "Unknown artist"),
                        duration = item.optString("duration"),
                        thumbnailUrl = item.optString("thumbnail").takeIf(String::isNotBlank),
                        localUri = item.optString("localUri").takeIf(String::isNotBlank),
                    ))
                }
            }
        }.getOrDefault(emptyList())
    }

    fun save(context: Context, key: String, tracks: List<MusicTrack>) {
        val array = JSONArray()
        tracks.distinctBy { it.videoId }.forEach { track ->
            array.put(JSONObject().apply {
                put("id", track.videoId)
                put("title", track.title)
                put("artist", track.artist)
                put("duration", track.duration)
                put("thumbnail", track.thumbnailUrl ?: "")
                put("localUri", track.localUri ?: "")
            })
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(key, array.toString()).apply()
    }

    fun toggleLike(context: Context, track: MusicTrack): List<MusicTrack> {
        val current = load(context, LIKES)
        val updated = if (current.any { it.videoId == track.videoId }) {
            current.filterNot { it.videoId == track.videoId }
        } else current + track.copy(localUri = null)
        save(context, LIKES, updated)
        return updated
    }

    fun addLocalAudio(context: Context, tracks: List<MusicTrack>): List<MusicTrack> {
        val incomingIds = tracks.mapTo(hashSetOf()) { it.videoId }
        val updated = load(context, DOWNLOADS).filterNot { it.videoId in incomingIds } + tracks
        save(context, DOWNLOADS, updated)
        return load(context, DOWNLOADS)
    }

    fun remove(context: Context, key: String, track: MusicTrack): List<MusicTrack> {
        val updated = load(context, key).filterNot { it.videoId == track.videoId }
        save(context, key, updated)
        return updated
    }

    const val LIKES_KEY = LIKES
    const val DOWNLOADS_KEY = DOWNLOADS
}
