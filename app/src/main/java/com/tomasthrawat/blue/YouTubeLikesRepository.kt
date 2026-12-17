package com.tomasthrawat.blue

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject
import java.io.IOException

data class YouTubeLikedVideo(
    val videoId: String,
    val title: String,
    val channelTitle: String,
    val thumbnailUrl: String
)

object YouTubeLikesRepository {
    private const val ENDPOINT = "https://youtube.googleapis.com/youtube/v3/videos"
    private const val PAGE_SIZE = 50
    private const val MAX_PAGES = 20
    private val client = OkHttpClient()

    fun searchVideos(accessToken: String, query: String): List<YouTubeLikedVideo> {
        if (query.isBlank()) return emptyList()
        val url = "https://youtube.googleapis.com/youtube/v3/search".toHttpUrl().newBuilder()
            .addQueryParameter("part", "snippet")
            .addQueryParameter("q", query)
            .addQueryParameter("type", "video")
            .addQueryParameter("maxResults", "25")
            .addQueryParameter("safeSearch", "moderate")
            .build()
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        val payload = client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("YouTube search API error ${response.code}: ${body.take(220)}")
            }
            JSONObject(body)
        }
        val items = payload.optJSONArray("items") ?: return emptyList()
        return buildList {
            for (index in 0 until items.length()) {
                val item = items.optJSONObject(index) ?: continue
                val id = item.optJSONObject("id")?.optString("videoId").orEmpty()
                val snippet = item.optJSONObject("snippet") ?: continue
                if (id.isBlank()) continue
                val thumbnails = snippet.optJSONObject("thumbnails")
                val thumbnail = thumbnails?.optJSONObject("medium")?.optString("url")
                    ?.takeIf { !it.isNullOrBlank() }
                    ?: thumbnails?.optJSONObject("default")?.optString("url").orEmpty()
                add(
                    YouTubeLikedVideo(
                        videoId = id,
                        title = snippet.optString("title", "Untitled"),
                        channelTitle = snippet.optString("channelTitle", "Unknown channel"),
                        thumbnailUrl = thumbnail
                    )
                )
            }
        }
    }

    fun fetchLikedVideos(accessToken: String): List<YouTubeLikedVideo> {
        val result = mutableListOf<YouTubeLikedVideo>()
        var pageToken: String? = null
        var pages = 0

        do {
            val urlBuilder = ENDPOINT.toHttpUrl().newBuilder()
                .addQueryParameter("part", "snippet")
                .addQueryParameter("myRating", "like")
                .addQueryParameter("maxResults", PAGE_SIZE.toString())
            pageToken?.let { urlBuilder.addQueryParameter("pageToken", it) }

            val request = Request.Builder()
                .url(urlBuilder.build())
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()

            val payload = client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IOException("YouTube API error ${response.code}: ${body.take(220)}")
                }
                JSONObject(body)
            }

            val items = payload.optJSONArray("items")
            if (items != null) {
                for (index in 0 until items.length()) {
                    val item = items.optJSONObject(index) ?: continue
                    val snippet = item.optJSONObject("snippet") ?: continue
                    val id = item.optString("id")
                    if (id.isBlank()) continue
                    val thumbnails = snippet.optJSONObject("thumbnails")
                    val thumbnail = thumbnails?.optJSONObject("medium")?.optString("url")
                        ?.takeIf { !it.isNullOrBlank() }
                        ?: thumbnails?.optJSONObject("default")?.optString("url").orEmpty()
                    result += YouTubeLikedVideo(
                        videoId = id,
                        title = snippet.optString("title", "Untitled"),
                        channelTitle = snippet.optString("channelTitle", "Unknown channel"),
                        thumbnailUrl = thumbnail
                    )
                }
            }
            pageToken = payload.optString("nextPageToken").takeIf { it.isNotBlank() }
            pages++
        } while (pageToken != null && pages < MAX_PAGES)

        return result
    }
}
