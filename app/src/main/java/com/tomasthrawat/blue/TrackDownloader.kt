package com.tomasthrawat.blue

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicLong

internal object TrackDownloader {
    private const val PREFS = "blue_downloads"
    private const val FOLDER_URI_KEY = "folder_uri"
    private const val RANGE_CHUNK_BYTES = 1_048_576L
    private const val PARALLEL_RANGE_DOWNLOADS = 4
    private const val DOWNLOAD_BUFFER_BYTES = 64 * 1024
    private val CONTENT_RANGE = Regex("bytes (\\d+)-(\\d+)/(\\d+)", RegexOption.IGNORE_CASE)

    private val httpClient by lazy { OkHttpClient() }

    fun savedFolderUri(context: Context): Uri? {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(FOLDER_URI_KEY, null) ?: return null
        return runCatching { Uri.parse(raw) }.getOrNull()
    }

    fun saveFolderUri(context: Context, uri: Uri) {
        try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        } catch (_: Exception) {}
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

    private fun requestBuilder(stream: ResolvedMusicStream, range: String? = null): Request.Builder =
        Request.Builder().url(stream.url).apply {
            stream.headers.forEach { (key, value) -> addHeader(key, value) }
            header("Accept-Encoding", "identity")
            if (range != null) header("Range", range)
        }

    private fun probeRange(stream: ResolvedMusicStream): Long? =
        httpClient.newCall(requestBuilder(stream, "bytes=0-0").build()).execute().use { response ->
            if (response.code != 206) return@use null
            val match = CONTENT_RANGE.matchEntire(response.header("Content-Range").orEmpty()) ?: return@use null
            val start = match.groupValues[1].toLongOrNull() ?: return@use null
            val end = match.groupValues[2].toLongOrNull() ?: return@use null
            val total = match.groupValues[3].toLongOrNull() ?: return@use null
            if (start != 0L || end != 0L || total <= RANGE_CHUNK_BYTES) return@use null
            val responseLength = response.body.contentLength()
            if (responseLength >= 0L && responseLength != 1L) return@use null
            total
        }

    private suspend fun downloadRangeChunk(
        stream: ResolvedMusicStream,
        tempFile: File,
        start: Long,
        end: Long,
        totalBytes: Long,
    ): Long {
        val response = httpClient.newCall(
            requestBuilder(stream, "bytes=$start-$end").build(),
        ).execute()
        return response.use {
            if (response.code != 206) throw IOException("Audio range request failed: HTTP ${response.code}")
            val expectedBytes = end - start + 1L
            val match = CONTENT_RANGE.matchEntire(response.header("Content-Range").orEmpty())
                ?: throw IOException("Audio server returned an invalid Content-Range.")
            val returnedStart = match.groupValues[1].toLongOrNull()
            val returnedEnd = match.groupValues[2].toLongOrNull()
            val returnedTotal = match.groupValues[3].toLongOrNull()
            if (returnedStart != start || returnedEnd != end || returnedTotal != totalBytes) {
                throw IOException("Audio server returned a mismatched byte range.")
            }
            val body = response.body
            val declaredLength = body.contentLength()
            if (declaredLength >= 0L && declaredLength != expectedBytes) {
                throw IOException("Audio range length did not match the requested range.")
            }
            RandomAccessFile(tempFile, "rw").use { output ->
                output.seek(start)
                body.byteStream().use { input ->
                    val buffer = ByteArray(DOWNLOAD_BUFFER_BYTES)
                    var received = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (received + count > expectedBytes) {
                            throw IOException("Audio range exceeded the requested size.")
                        }
                        output.write(buffer, 0, count)
                        received += count
                    }
                    if (received != expectedBytes) throw IOException("Audio range was incomplete.")
                    received
                }
            }
        }
    }

    private suspend fun downloadWithRanges(stream: ResolvedMusicStream, tempFile: File): Boolean {
        val totalBytes = probeRange(stream) ?: return false
        val nextStart = AtomicLong(0L)
        val downloadedBytes = AtomicLong(0L)
        RandomAccessFile(tempFile, "rw").use { it.setLength(totalBytes) }

        coroutineScope {
            List(PARALLEL_RANGE_DOWNLOADS) {
                async(Dispatchers.IO) {
                    while (true) {
                        val start = nextStart.getAndAdd(RANGE_CHUNK_BYTES)
                        if (start >= totalBytes) break
                        val end = minOf(start + RANGE_CHUNK_BYTES - 1L, totalBytes - 1L)
                        downloadedBytes.addAndGet(downloadRangeChunk(stream, tempFile, start, end, totalBytes))
                    }
                }
            }.awaitAll()
        }
        if (downloadedBytes.get() != totalBytes || tempFile.length() != totalBytes) {
            throw IOException("The parallel audio download was incomplete.")
        }
        return true
    }

    private fun downloadSingleStream(stream: ResolvedMusicStream, tempFile: File) {
        httpClient.newCall(requestBuilder(stream).build()).execute().use { response ->
            if (!response.isSuccessful || response.code != 200) {
                throw IOException("Download failed: HTTP ${response.code}")
            }
            val body = response.body
            val expectedLength = body.contentLength()
            body.byteStream().use { input ->
                tempFile.outputStream().buffered(DOWNLOAD_BUFFER_BYTES).use { output ->
                    input.copyTo(output, DOWNLOAD_BUFFER_BYTES)
                }
            }
            if (tempFile.length() == 0L || (expectedLength > 0L && tempFile.length() != expectedLength)) {
                throw IOException("The audio download was incomplete.")
            }
        }
    }

    internal suspend fun downloadTrack(
        context: Context,
        repository: MusicRepository,
        track: MusicTrack,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val folderUri = savedFolderUri(context) ?: throw IOException("Choose a download folder first.")
            val folder = DocumentFile.fromTreeUri(context, folderUri)
                ?: throw IOException("The chosen folder is no longer available.")
            if (!folder.canWrite()) throw IOException("The chosen folder is no longer available.")

            val stream = repository.resolveAudio(track.videoId)
            val fileName = "${sanitize(track.artist)} - ${sanitize(track.title)}.m4a"
            val tempFile = File.createTempFile("blue-audio-", ".part", context.cacheDir)
            var target: DocumentFile? = null
            try {
                val ranged = try {
                    downloadWithRanges(stream, tempFile)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    false
                }
                if (!ranged) downloadSingleStream(stream, tempFile)

                folder.findFile(fileName)?.let { existing ->
                    if (!existing.delete()) throw IOException("Could not replace the existing audio file.")
                }
                target = folder.createFile("audio/mp4", fileName)
                    ?: throw IOException("Could not create the file in the chosen folder.")
                val copiedBytes = context.contentResolver.openOutputStream(target.uri, "wt")?.use { output ->
                    tempFile.inputStream().buffered(DOWNLOAD_BUFFER_BYTES).use { input ->
                        input.copyTo(output, DOWNLOAD_BUFFER_BYTES)
                    }
                } ?: throw IOException("Could not open the destination file.")
                if (copiedBytes != tempFile.length()) throw IOException("The saved audio file was incomplete.")
                Result.success(Unit)
            } catch (error: CancellationException) {
                target?.delete()
                throw error
            } catch (error: Exception) {
                target?.delete()
                throw error
            } finally {
                tempFile.delete()
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    internal suspend fun downloadAll(
        context: Context,
        repository: MusicRepository,
        tracks: List<MusicTrack>,
        onProgress: (done: Int, total: Int, downloaded: Int, failed: Int, track: MusicTrack) -> Unit,
    ): Pair<Int, Int> = withContext(Dispatchers.IO) {
        var success = 0
        var failed = 0
        tracks.forEachIndexed { index, track ->
            downloadTrack(context, repository, track).onSuccess { success++ }.onFailure { failed++ }
            onProgress(index + 1, tracks.size, success, failed, track)
        }
        success to failed
    }
}
