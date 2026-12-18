package com.tomasthrawat.blue

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

private data class ResolvedAudio(val url: String, val mimeType: String, val extension: String)

/**
 * Resolves a direct audio stream for a YouTube Music video and saves it under Music/Blue,
 * the same "liked songs -> download all" flow Metrolist offers, built on this app's existing
 * direct-to-innertube approach (no extra extractor dependency).
 */
object DownloadRepository {
    private const val PLAYER_URL = "https://music.youtube.com/youtubei/v1/player?prettyPrint=false"
    private const val CLIENT_VERSION = "7.21.50"
    private val client = OkHttpClient.Builder()
        .callTimeout(60, TimeUnit.SECONDS)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    @Throws(IOException::class)
    fun downloadSong(context: Context, videoId: String, title: String, artist: String): String {
        val audio = resolveAudio(videoId)
        val fileName = buildFileName(title, artist, audio.extension)
        val request = Request.Builder().url(audio.url).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Download failed: HTTP ${response.code}")
            val body = response.body ?: throw IOException("Empty download response.")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Audio.Media.MIME_TYPE, audio.mimeType)
                    put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/Blue")
                    put(MediaStore.Audio.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IOException("Could not create a media store entry for $fileName.")
                resolver.openOutputStream(uri)?.use { out -> body.byteStream().copyTo(out) }
                    ?: throw IOException("Could not open storage for writing.")
                values.clear()
                values.put(MediaStore.Audio.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } else {
                @Suppress("DEPRECATION")
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "Blue")
                if (!dir.exists()) dir.mkdirs()
                FileOutputStream(File(dir, fileName)).use { out -> body.byteStream().copyTo(out) }
            }
            return fileName
        }
    }

    @Throws(IOException::class)
    fun resolveStreamUrl(videoId: String): String = resolveAudio(videoId).url

    @Throws(IOException::class)
    private fun resolveAudio(videoId: String): ResolvedAudio {
        val clientContext = JSONObject().put(
            "client",
            JSONObject()
                .put("clientName", "ANDROID_MUSIC")
                .put("clientVersion", CLIENT_VERSION)
                .put("androidSdkVersion", 30)
                .put("hl", "en")
                .put("gl", "US")
        )
        val body = JSONObject()
            .put("context", clientContext)
            .put("videoId", videoId)
            .toString()
            .toRequestBody("application/json; charset=utf-8".toMediaType())
        val request = Request.Builder().url(PLAYER_URL)
            .header("Content-Type", "application/json")
            .header("X-YouTube-Client-Name", "21")
            .header("X-YouTube-Client-Version", CLIENT_VERSION)
            .header("User-Agent", "com.google.android.apps.youtube.music/$CLIENT_VERSION (Linux; U; Android 11) gzip")
            .post(body)
            .build()

        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException("Player request failed: HTTP ${response.code}")
            val root = JSONObject(text)
            val playability = root.optJSONObject("playabilityStatus")?.optString("status")
            if (!playability.isNullOrBlank() && playability != "OK") {
                throw IOException("This song isn't available for download (status: $playability).")
            }
            val formats = root.optJSONObject("streamingData")?.optJSONArray("adaptiveFormats")
                ?: throw IOException("No audio stream was returned for this song.")
            var best: JSONObject? = null
            var bestBitrate = -1
            for (i in 0 until formats.length()) {
                val format = formats.optJSONObject(i) ?: continue
                val mime = format.optString("mimeType")
                if (!mime.startsWith("audio/")) continue
                // Formats carrying a signatureCipher/cipher need YouTube's player JS to decode
                // the URL; this lightweight client only downloads formats already unlocked.
                if (format.has("signatureCipher") || format.has("cipher")) continue
                val url = format.optString("url").takeIf { it.isNotBlank() } ?: continue
                val bitrate = format.optInt("bitrate", 0)
                if (bitrate > bestBitrate) {
                    bestBitrate = bitrate
                    best = format
                }
            }
            val chosen = best ?: throw IOException("This song needs a signed stream that isn't supported yet.")
            val mimeType = chosen.optString("mimeType").substringBefore(";")
            val extension = when {
                mimeType.contains("mp4") -> "m4a"
                mimeType.contains("webm") -> "webm"
                else -> "m4a"
            }
            return ResolvedAudio(chosen.optString("url"), mimeType, extension)
        }
    }

    private fun buildFileName(title: String, artist: String, extension: String): String {
        val safeArtist = sanitize(artist)
        val safeTitle = sanitize(title)
        return "$safeArtist - $safeTitle.$extension".take(180)
    }

    private fun sanitize(value: String): String =
        value.replace(Regex("[\\/:*?\"<>|]"), " ").trim().ifBlank { "Unknown" }
}
