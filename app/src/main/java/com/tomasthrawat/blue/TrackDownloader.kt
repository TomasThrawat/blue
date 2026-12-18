package com.tomasthrawat.blue

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

internal object TrackDownloader {
    private const val PREFS = "blue_downloads"
    private const val FOLDER_URI_KEY = "folder_uri"

    private val httpClient by lazy { OkHttpClient() }

    fun savedFolderUri(context: Context): Uri? {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(FOLDER_URI_KEY, null) ?: return null
        return runCatching { Uri.parse(raw) }.getOrNull()
    }

    fun saveFolderUri(context: Context, uri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(FOLDER_URI_KEY, uri.toString()).apply()
    }

    fun hasUsableFolder(context: Context): Boolean {
        val uri = savedFolderUri(context) ?: return false
        val doc = DocumentFile.fromTreeUri(context, uri) ?: return false
        return doc.exists() && doc.canWrite()
    }

    private fun sanitize(name: String): String {
        val cleaned = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()
        return cleaned.ifBlank { "track" }.take(120)
    }

    internal suspend fun downloadTrack(
        context: Context,
        repository: MusicRepository,
        track: MusicTrack,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val folderUri = savedFolderUri(context) ?: throw IOException("Choose a download folder first.")
            val folder = DocumentFile.fromTreeUri(context, folderUri)
                ?: throw IOException("The chosen folder is no longer available.")
            if (!folder.canWrite()) throw IOException("The chosen folder is no longer available.")
            val fileName = "${sanitize(track.artist)} - ${sanitize(track.title)}.m4a"
            folder.findFile(fileName)?.delete()
            val target = folder.createFile("audio/mp4", fileName)
                ?: throw IOException("Could not create the file in the chosen folder.")
            val stream = repository.resolveAudio(track.videoId)
            val requestBuilder = Request.Builder().url(stream.url)
            stream.headers.forEach { (key, value) -> requestBuilder.addHeader(key, value) }
            val response = httpClient.newCall(requestBuilder.build()).execute()
            if (!response.isSuccessful) {
                response.close()
                runCatching { target.delete() }
                throw IOException("Download failed: HTTP ${response.code}")
            }
            val body = response.body ?: run {
                response.close()
                throw IOException("Empty response body.")
            }
            runCatching {
                context.contentResolver.openOutputStream(target.uri)?.use { output ->
                    body.byteStream().use { input -> input.copyTo(output) }
                } ?: throw IOException("Could not open the destination file.")
            }.onFailure {
                runCatching { target.delete() }
                response.close()
                throw it
            }
            response.close()
            Unit
        }
    }

    internal suspend fun downloadAll(
        context: Context,
        repository: MusicRepository,
        tracks: List<MusicTrack>,
        onProgress: (done: Int, total: Int, track: MusicTrack) -> Unit,
    ): Pair<Int, Int> = withContext(Dispatchers.IO) {
        var success = 0
        var failed = 0
        tracks.forEachIndexed { index, track ->
            onProgress(index, tracks.size, track)
            downloadTrack(context, repository, track).onSuccess { success++ }.onFailure { failed++ }
        }
        onProgress(tracks.size, tracks.size, tracks.last())
        success to failed
    }
}
