package com.tomasthrawat.blue

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class YouTubeMusicSearchResult(
    val id: String,
    val title: String,
    val subtitle: String,
    val kind: String,
    val videoId: String? = null,
    val browseId: String? = null,
    val duration: String? = null,
    val thumbnailUrl: String? = null
)

object YouTubeMusicSearchRepository {
    private const val CLIENT_VERSION = "1.20260707.12.00"
    private const val SEARCH_URL = "https://music.youtube.com/youtubei/v1/search?prettyPrint=false"
    private const val MAX_ATTEMPTS = 3
    private val client = OkHttpClient.Builder()
        .callTimeout(25, TimeUnit.SECONDS)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private class NonRetryableSearchException(message: String) : IOException(message)

    @Throws(IOException::class)
    fun search(query: String): List<YouTubeMusicSearchResult> {
        val normalizedQuery = query.trim().take(200)
        if (normalizedQuery.isBlank()) return emptyList()
        val context = JSONObject().put("client", JSONObject()
            .put("clientName", "WEB_REMIX")
            .put("clientVersion", CLIENT_VERSION)
            .put("hl", "en")
            .put("gl", "US"))
        val body = JSONObject().put("context", context).put("query", normalizedQuery)
            .toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        val request = Request.Builder().url(SEARCH_URL)
            .header("Content-Type", "application/json")
            .header("X-YouTube-Client-Name", "67")
            .header("X-YouTube-Client-Version", CLIENT_VERSION)
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .post(body).build()

        var lastError: IOException? = null
        for (attempt in 1..MAX_ATTEMPTS) {
            try {
                client.newCall(request).execute().use { response ->
                    val payload = response.body?.string().orEmpty()
                    if (response.isSuccessful) {
                        if (payload.isBlank()) throw IOException("YouTube Music search returned an empty response.")
                        return try {
                            parseSearchResponse(payload)
                        } catch (error: org.json.JSONException) {
                            throw IOException("YouTube Music search response format was not recognized.", error)
                        }
                    }
                    val failure = IOException("YouTube Music search returned HTTP ${response.code}.")
                    val retryable = response.code == 429 || response.code in 500..599
                    if (!retryable || attempt == MAX_ATTEMPTS) throw NonRetryableSearchException(failure.message ?: "Search failed.")
                    lastError = failure
                    val retryAfterMs = response.header("Retry-After")?.toLongOrNull()
                        ?.coerceIn(1, 4)?.times(1_000L)
                        ?: (attempt * 600L)
                    Thread.sleep(retryAfterMs)
                }
            } catch (error: NonRetryableSearchException) {
                throw error
            } catch (error: InterruptedException) {
                Thread.currentThread().interrupt()
                throw IOException("YouTube Music search was interrupted.", error)
            } catch (error: IOException) {
                if (attempt == MAX_ATTEMPTS) throw error
                lastError = error
                try {
                    Thread.sleep(attempt * 500L)
                } catch (interrupted: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw IOException("YouTube Music search was interrupted.", interrupted)
                }
            }
        }
        throw lastError ?: IOException("YouTube Music search failed.")
    }

    internal fun parseSearchResponse(payload: String): List<YouTubeMusicSearchResult> {
        val root = JSONObject(payload)
        val found = ArrayList<YouTubeMusicSearchResult>()
        collectItems(root, found)
        return found.distinctBy { it.id }.take(50)
    }

    private fun collectItems(value: Any?, output: MutableList<YouTubeMusicSearchResult>) {
        when (value) {
            is JSONObject -> {
                val keys = value.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val child = value.opt(key)
                    if (key == "musicResponsiveListItemRenderer" || key == "musicTwoRowItemRenderer") {
                        if (child is JSONObject) parseItem(child)?.let(output::add)
                    } else {
                        collectItems(child, output)
                    }
                }
            }
            is JSONArray -> for (i in 0 until value.length()) collectItems(value.opt(i), output)
        }
    }

    private fun parseItem(item: JSONObject): YouTubeMusicSearchResult? {
        val columns = item.optJSONArray("flexColumns")
        val title = columns?.optJSONObject(0)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")?.let(::runsText)
            ?: item.optJSONObject("title")?.let(::runsText)
            ?: return null
        if (title.isBlank()) return null
        val subtitle = columns?.optJSONObject(1)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")?.let(::runsText).orEmpty()
        val endpoint = findObject(item, "watchEndpoint")
        val videoId = endpoint?.optString("videoId")?.takeIf { it.isNotBlank() }
            ?: findObject(item, "playlistItemData")?.optString("videoId")?.takeIf { it.isNotBlank() }
        val browse = findObject(item, "browseEndpoint")
        val browseId = browse?.optString("browseId")?.takeIf { it.isNotBlank() }
        val pageType = browse?.optJSONObject("browseEndpointContextSupportedConfigs")
            ?.optJSONObject("browseEndpointContextMusicConfig")?.optString("pageType").orEmpty()
        val label = subtitle.substringAfterLast("·", "").trim()
        val kind = when {
            videoId != null -> "Song"
            pageType.contains("ARTIST") || browseId?.startsWith("UC") == true -> "Artist"
            pageType.contains("ALBUM") || browseId?.startsWith("MPRE") == true -> "Album"
            pageType.contains("PLAYLIST") || browseId?.startsWith("VL") == true -> "Playlist"
            label.contains("artist", true) -> "Artist"
            label.contains("album", true) || label.contains("single", true) -> "Album"
            label.contains("playlist", true) -> "Playlist"
            else -> "Song"
        }
        val duration = item.optJSONArray("fixedColumns")?.optJSONObject(0)
            ?.optJSONObject("musicResponsiveListItemFixedColumnRenderer")?.optJSONObject("text")?.let(::runsText)
        val thumbNode = findObject(item, "thumbnail")
        val thumbnails = thumbNode?.optJSONArray("thumbnails")
        val thumbnail = thumbnails?.optJSONObject(thumbnails.length() - 1)?.optString("url")
            ?.takeIf { it.startsWith("https://") }
        val id = videoId ?: browseId ?: "$kind:${title.lowercase()}"
        return YouTubeMusicSearchResult(id, title, subtitle.ifBlank { kind }, kind, videoId, browseId, duration, thumbnail)
    }

    private fun runsText(value: JSONObject): String {
        val runs = value.optJSONArray("runs") ?: return value.optString("simpleText")
        return buildString {
            for (i in 0 until runs.length()) append(runs.optJSONObject(i)?.optString("text").orEmpty())
        }
    }

    private fun findObject(value: Any?, wanted: String): JSONObject? {
        when (value) {
            is JSONObject -> {
                if (value.has(wanted) && value.optJSONObject(wanted) != null) return value.optJSONObject(wanted)
                val keys = value.keys()
                while (keys.hasNext()) findObject(value.opt(keys.next()), wanted)?.let { return it }
            }
            is JSONArray -> for (i in 0 until value.length()) findObject(value.opt(i), wanted)?.let { return it }
        }
        return null
    }
}
