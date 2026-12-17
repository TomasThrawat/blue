package com.tomasthrawat.blue

import android.content.Context
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

data class YouTubeMusicLikedSong(
    val videoId: String,
    val title: String,
    val artist: String,
    val duration: String?
)

/** Reads the signed-in user's "Liked music" playlist (LM) from the YouTube Music web API. */
object YouTubeMusicLikesRepository {
    private const val BROWSE = "https://music.youtube.com/youtubei/v1/browse?prettyPrint=false"
    private const val CLIENT_VERSION = "1.20241127.01.00"
    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0"
    private const val MAX_PAGES = 200
    private val client = OkHttpClient()
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    fun fetchLikedSongs(context: Context): List<YouTubeMusicLikedSong> {
        val cookie = YouTubeMusicSession.cookie(context)
            ?: throw IOException("Not logged in to YouTube Music.")
        val songs = LinkedHashMap<String, YouTubeMusicLikedSong>()
        var payload = post(context, cookie, browseId = "VLLM", token = null)
        var pages = 0
        while (true) {
            val before = songs.size
            collectSongs(payload, songs)
            if (pages > 0 && songs.size == before) break
            val token = findContinuation(payload) ?: break
            if (++pages >= MAX_PAGES) break
            payload = post(context, cookie, browseId = null, token = token)
        }
        if (songs.isEmpty()) throw IOException("No liked songs found, or the session is not signed in.")
        return songs.values.toList()
    }

    private fun post(context: Context, cookie: String, browseId: String?, token: String?): JSONObject {
        val auth = YouTubeMusicSession.authorizationHeader(cookie)
            ?: throw IOException("Login cookies are incomplete. Connect again.")
        val body = JSONObject().put(
            "context",
            JSONObject().put(
                "client",
                JSONObject()
                    .put("clientName", "WEB_REMIX")
                    .put("clientVersion", CLIENT_VERSION)
                    .put("hl", "en")
                    .put("gl", "US")
            )
        )
        if (browseId != null) body.put("browseId", browseId)
        if (token != null) body.put("continuation", token)

        val request = Request.Builder()
            .url(BROWSE)
            .post(body.toString().toRequestBody(jsonType))
            .header("User-Agent", USER_AGENT)
            .header("Accept", "*/*")
            .header("Origin", YouTubeMusicSession.ORIGIN)
            .header("X-Origin", YouTubeMusicSession.ORIGIN)
            .header("X-Goog-AuthUser", "0")
            .header("Cookie", cookie)
            .header("Authorization", auth)
            .build()

        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (response.code == 401 || response.code == 403) {
                YouTubeMusicSession.clear(context)
                throw IOException("YouTube Music session expired. Tap Connect again.")
            }
            if (!response.isSuccessful) {
                throw IOException("YouTube Music error ${response.code}: ${text.take(160)}")
            }
            return JSONObject(text)
        }
    }

    private fun collectSongs(node: Any?, out: MutableMap<String, YouTubeMusicLikedSong>) {
        when (node) {
            is JSONObject -> {
                val keys = node.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val value = node.opt(key)
                    if (key == "musicResponsiveListItemRenderer" && value is JSONObject) {
                        parseItem(value)?.let { out.putIfAbsent(it.videoId, it) }
                    } else {
                        collectSongs(value, out)
                    }
                }
            }
            is JSONArray -> for (i in 0 until node.length()) collectSongs(node.opt(i), out)
        }
    }

    private fun parseItem(item: JSONObject): YouTubeMusicLikedSong? {
        val videoId = (item.optJSONObject("playlistItemData")?.opt("videoId") as? String)
            ?.takeIf { it.isNotBlank() }
            ?: findString(item, "videoId")
            ?: return null
        val flex = item.optJSONArray("flexColumns")
        val title = runs(flex, 0)?.optJSONObject(0)?.optString("text").orEmpty().ifBlank { "Untitled" }
        val artistRuns = runs(flex, 1)
        val artistNames = mutableListOf<String>()
        if (artistRuns != null) {
            for (i in 0 until artistRuns.length()) {
                val run = artistRuns.optJSONObject(i) ?: continue
                if (run.has("navigationEndpoint")) {
                    run.optString("text").takeIf { it.isNotBlank() }?.let { artistNames += it }
                }
            }
        }
        val artist = artistNames.distinct().joinToString(", ").ifBlank {
            artistRuns?.optJSONObject(0)?.optString("text").orEmpty().ifBlank { "Unknown artist" }
        }
        val duration = item.optJSONArray("fixedColumns")?.optJSONObject(0)
            ?.optJSONObject("musicResponsiveListItemFixedColumnRenderer")
            ?.optJSONObject("text")?.optJSONArray("runs")?.optJSONObject(0)
            ?.optString("text")?.takeIf { it.isNotBlank() }
        return YouTubeMusicLikedSong(videoId, title, artist, duration)
    }

    private fun runs(flex: JSONArray?, index: Int): JSONArray? =
        flex?.optJSONObject(index)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")
            ?.optJSONArray("runs")

    private fun findString(node: Any?, key: String): String? = when (node) {
        is JSONObject -> (node.opt(key) as? String)?.takeIf { it.isNotBlank() }
            ?: node.keys().asSequence().firstNotNullOfOrNull { findString(node.opt(it), key) }
        is JSONArray -> (0 until node.length()).firstNotNullOfOrNull { findString(node.opt(it), key) }
        else -> null
    }

    private fun findContinuation(node: Any?): String? = when (node) {
        is JSONObject ->
            node.optJSONObject("continuationCommand")?.optString("token")?.takeIf { it.isNotBlank() }
                ?: node.optJSONObject("nextContinuationData")?.optString("continuation")?.takeIf { it.isNotBlank() }
                ?: node.keys().asSequence().firstNotNullOfOrNull { findContinuation(node.opt(it)) }
        is JSONArray -> (0 until node.length()).firstNotNullOfOrNull { findContinuation(node.opt(it)) }
        else -> null
    }
}
