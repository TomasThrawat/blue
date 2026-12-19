package com.tomasthrawat.blue

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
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
import java.io.OutputStream
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicLong

internal data class DownloadProgress(
    val track: MusicTrack,
    val trackNumber: Int,
    val totalTracks: Int,
    val completedTracks: Int,
    val failedTracks: Int,
    val downloadedBytes: Long,
    val totalBytes: Long?,
    val remainingMillis: Long?,
    val status: String,
    val savedUri: String? = null,
)

internal object TrackDownloader {
    private const val PREFS = "blue_downloads"
    private const val FOLDER_URI_KEY = "folder_uri"
    private const val RANGE_CHUNK_BYTES = 1_048_576L
    private const val PARALLEL_RANGE_DOWNLOADS = 4
    private const val DOWNLOAD_BUFFER_BYTES = 64 * 1024
    private val CONTENT_RANGE = Regex("""bytes (\d+)-(\d+)/(\d+)""", RegexOption.IGNORE_CASE)
    private val httpClient by lazy { OkHttpClient() }

    fun savedFolderUri(context: Context): Uri? {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(FOLDER_URI_KEY, null) ?: return null
        return runCatching { Uri.parse(raw) }.getOrNull()
    }

    fun hasCustomFolder(context: Context): Boolean = savedFolderUri(context) != null

    fun downloadFolderLabel(context: Context): String {
        val uri = savedFolderUri(context) ?: return "App storage / downloads"
        return DocumentFile.fromTreeUri(context, uri)?.name?.takeIf { it.isNotBlank() }
            ?: "Custom folder"
    }

    fun saveFolderUri(context: Context, uri: Uri) {
        try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        } catch (_: Exception) { }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(FOLDER_URI_KEY, uri.toString()).apply()
    }

    fun clearFolderUri(context: Context) {
        savedFolderUri(context)?.let { uri ->
            try {
                context.contentResolver.releasePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            } catch (_: Exception) { }
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(FOLDER_URI_KEY).apply()
    }

    fun hasUsableFolder(context: Context): Boolean {
        val uri = savedFolderUri(context)
        if (uri == null) {
            val directory = internalDownloadDirectory(context)
            return (directory.isDirectory || directory.mkdirs()) && directory.canWrite()
        }
        val document = DocumentFile.fromTreeUri(context, uri) ?: return false
        return document.exists() && document.canWrite()
    }

    private fun internalDownloadDirectory(context: Context): File = File(context.filesDir, "downloads")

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

    private class ProgressReporter(
        private val totalBytes: Long?,
        private val onProgress: (downloaded: Long, total: Long?, remainingMillis: Long?) -> Unit,
    ) {
        private val startedAt = SystemClock.elapsedRealtime()
        private val lastDispatchAt = AtomicLong(0L)

        fun report(downloadedBytes: Long, force: Boolean = false) {
            val now = SystemClock.elapsedRealtime()
            val previous = lastDispatchAt.get()
            if (!force && now - previous < 450L) return
            if (!lastDispatchAt.compareAndSet(previous, now)) return
            val elapsed = now - startedAt
            val remainingMillis = totalBytes?.let { total ->
                val remaining = (total - downloadedBytes).coerceAtLeast(0L)
                if (elapsed < 700L || downloadedBytes <= 0L) null
                else {
                    val bytesPerSecond = downloadedBytes.toDouble() * 1_000.0 / elapsed.toDouble()
                    if (bytesPerSecond <= 0.0) null
                    else (remaining.toDouble() * 1_000.0 / bytesPerSecond).toLong().coerceAtLeast(0L)
                }
            }
            onProgress(downloadedBytes, totalBytes, remainingMillis)
        }
    }

    private suspend fun downloadRangeChunk(
        stream: ResolvedMusicStream,
        tempFile: File,
        start: Long,
        end: Long,
        totalBytes: Long,
        onBytesReceived: (Long) -> Unit,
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
                        onBytesReceived(count.toLong())
                    }
                    if (received != expectedBytes) throw IOException("Audio range was incomplete.")
                    received
                }
            }
        }
    }

    private suspend fun downloadWithRanges(
        stream: ResolvedMusicStream,
        tempFile: File,
        onProgress: (Long, Long?, Long?) -> Unit,
    ): Boolean {
        val totalBytes = probeRange(stream) ?: return false
        val nextStart = AtomicLong(0L)
        val downloadedBytes = AtomicLong(0L)
        val reporter = ProgressReporter(totalBytes, onProgress)
        RandomAccessFile(tempFile, "rw").use { it.setLength(totalBytes) }

        coroutineScope {
            List(PARALLEL_RANGE_DOWNLOADS) {
                async(Dispatchers.IO) {
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val start = nextStart.getAndAdd(RANGE_CHUNK_BYTES)
                        if (start >= totalBytes) break
                        val end = minOf(start + RANGE_CHUNK_BYTES - 1L, totalBytes - 1L)
                        downloadRangeChunk(stream, tempFile, start, end, totalBytes) { count ->
                            reporter.report(downloadedBytes.addAndGet(count))
                        }
                    }
                }
            }.awaitAll()
        }
        if (downloadedBytes.get() != totalBytes || tempFile.length() != totalBytes) {
            throw IOException("The parallel audio download was incomplete.")
        }
        reporter.report(totalBytes, force = true)
        return true
    }

    private suspend fun downloadSingleStream(
        stream: ResolvedMusicStream,
        tempFile: File,
        onProgress: (Long, Long?, Long?) -> Unit,
    ) {
        httpClient.newCall(requestBuilder(stream).build()).execute().use { response ->
            if (!response.isSuccessful || response.code != 200) {
                throw IOException("Download failed: HTTP ${response.code}")
            }
            val body = response.body
            val expectedLength = body.contentLength().takeIf { it > 0L }
            val reporter = ProgressReporter(expectedLength, onProgress)
            body.byteStream().use { input ->
                tempFile.outputStream().buffered(DOWNLOAD_BUFFER_BYTES).use { output ->
                    val buffer = ByteArray(DOWNLOAD_BUFFER_BYTES)
                    var received = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        received += count
                        reporter.report(received)
                    }
                    output.flush()
                    if (received == 0L || (expectedLength != null && received != expectedLength)) {
                        throw IOException("The audio download was incomplete.")
                    }
                    reporter.report(received, force = true)
                }
            }
        }
    }

    private fun copyWithProgress(
        source: File,
        output: OutputStream,
        onProgress: (Long, Long?, Long?) -> Unit,
    ): Long {
        val totalBytes = source.length().takeIf { it > 0L }
        val reporter = ProgressReporter(totalBytes, onProgress)
        output.buffered(DOWNLOAD_BUFFER_BYTES).use { bufferedOutput ->
            source.inputStream().buffered(DOWNLOAD_BUFFER_BYTES).use { input ->
                val buffer = ByteArray(DOWNLOAD_BUFFER_BYTES)
                var copied = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    bufferedOutput.write(buffer, 0, count)
                    copied += count
                    reporter.report(copied)
                }
                bufferedOutput.flush()
                reporter.report(copied, force = true)
                return copied
            }
        }
    }

    private fun publishToInternalFolder(
        context: Context,
        tempFile: File,
        fileName: String,
        onCopyProgress: (Long, Long?, Long?) -> Unit,
    ): String {
        val directory = internalDownloadDirectory(context)
        if ((!directory.isDirectory && !directory.mkdirs()) || !directory.canWrite()) {
            throw IOException("Blue could not create its internal download folder.")
        }
        val staged = File.createTempFile("blue-download-", ".part", directory)
        val destination = File(directory, fileName)
        val backup = File(directory, ".$fileName.backup")
        try {
            val copied = staged.outputStream().use { output -> copyWithProgress(tempFile, output, onCopyProgress) }
            if (copied != tempFile.length() || staged.length() != tempFile.length()) {
                throw IOException("The saved audio file was incomplete.")
            }
            if (backup.exists() && !backup.delete()) throw IOException("Could not clear the previous download backup.")
            val hadPrevious = destination.exists()
            if (hadPrevious && !destination.renameTo(backup)) {
                throw IOException("Could not safely replace the existing audio file.")
            }
            if (!staged.renameTo(destination)) {
                if (hadPrevious) backup.renameTo(destination)
                throw IOException("Could not finish saving the audio file.")
            }
            backup.delete()
            return Uri.fromFile(destination).toString()
        } finally {
            staged.delete()
        }
    }

    private fun publishToDocumentFolder(
        context: Context,
        folder: DocumentFile,
        tempFile: File,
        fileName: String,
        mimeType: String,
        onCopyProgress: (Long, Long?, Long?) -> Unit,
    ): String {
        val stagedName = ".$fileName.part"
        val backupName = ".$fileName.backup"
        val staged = folder.createFile(mimeType, stagedName)
            ?: throw IOException("Could not create a temporary file in the chosen folder.")
        var published = false
        try {
            val copiedBytes = context.contentResolver.openOutputStream(staged.uri, "wt")?.use { output ->
                copyWithProgress(tempFile, output, onCopyProgress)
            } ?: throw IOException("Could not open the destination file.")
            if (copiedBytes != tempFile.length()) throw IOException("The saved audio file was incomplete.")

            folder.findFile(backupName)?.let { oldBackup ->
                if (!oldBackup.delete()) throw IOException("Could not clear the previous download backup.")
            }
            val existing = folder.findFile(fileName)
            val hadPrevious = existing != null
            if (existing != null && !existing.renameTo(backupName)) {
                throw IOException("Could not safely replace the existing audio file.")
            }
            if (!staged.renameTo(fileName)) {
                if (hadPrevious) folder.findFile(backupName)?.renameTo(fileName)
                throw IOException("Could not finish saving the audio file.")
            }
            val savedDocument = folder.findFile(fileName)
                ?: throw IOException("Could not find the saved audio file.")
            val savedUri = savedDocument.uri.toString()
            published = true
            folder.findFile(backupName)?.delete()
            return savedUri
        } finally {
            if (!published && staged.exists()) staged.delete()
        }
    }

    private suspend fun downloadTrackInternal(
        context: Context,
        repository: MusicRepository,
        track: MusicTrack,
        trackNumber: Int,
        totalTracks: Int,
        completedBefore: Int,
        failedBefore: Int,
        onProgress: (DownloadProgress) -> Unit,
    ): Result<String> {
        var lastBytes = 0L
        var lastTotal: Long? = null
        var lastRemaining: Long? = null
        fun emit(status: String, downloaded: Long = lastBytes, total: Long? = lastTotal, remaining: Long? = lastRemaining, completed: Int = completedBefore, failed: Int = failedBefore, savedUri: String? = null) {
            lastBytes = downloaded
            lastTotal = total
            lastRemaining = remaining
            onProgress(
                DownloadProgress(
                    track = track,
                    trackNumber = trackNumber,
                    totalTracks = totalTracks,
                    completedTracks = completed,
                    failedTracks = failed,
                    downloadedBytes = downloaded,
                    totalBytes = total,
                    remainingMillis = remaining,
                    status = status,
                    savedUri = savedUri,
                ),
            )
        }

        emit("Preparing")
        val tempFile = try {
            File.createTempFile("blue-audio-", ".part", context.cacheDir)
        } catch (error: Exception) {
            emit("Failed", failed = failedBefore + 1)
            return Result.failure(error)
        }
        try {
            val customFolderUri = savedFolderUri(context)
            val customFolder = customFolderUri?.let { DocumentFile.fromTreeUri(context, it) }
            if (customFolderUri != null && (customFolder == null || !customFolder.exists() || !customFolder.canWrite())) {
                throw IOException("The selected download folder is no longer available. Choose another folder or use the default location.")
            }

            val transferProgress: (Long, Long?, Long?) -> Unit = { downloaded, total, remaining ->
                emit("Downloading", downloaded, total, remaining)
            }
            var resolvedMimeType: String? = null
            var transferComplete = false
            var lastTransferError: Exception? = null
            for (attempt in 0 until MAX_STREAM_ATTEMPTS) {
                try {
                    // Each retry starts with a clean temporary file and a newly extracted stream URL/session.
                    tempFile.outputStream().use { }
                    val stream = repository.resolveDownloadAudio(track.videoId, preferSabr = attempt > 0)
                    resolvedMimeType = stream.mimeType
                    if (stream.sabrBootstrap != null) {
                        repository.downloadSabrAudio(stream, tempFile, transferProgress)
                    } else {
                        val ranged = try {
                            downloadWithRanges(stream, tempFile, transferProgress)
                        } catch (error: CancellationException) {
                            throw error
                        } catch (_: Exception) {
                            emit("Retrying with a single stream", 0L, null, null)
                            false
                        }
                        if (!ranged) downloadSingleStream(stream, tempFile, transferProgress)
                    }
                    if (tempFile.length() <= 0L) throw IOException("The downloaded audio file is empty.")
                    transferComplete = true
                    break
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    lastTransferError = error
                    if (attempt + 1 >= MAX_STREAM_ATTEMPTS) throw error
                    val reason = error.message?.takeIf(String::isNotBlank)?.take(90) ?: "stream request failed"
                    emit("Refreshing audio stream (${attempt + 2}/$MAX_STREAM_ATTEMPTS): $reason", 0L, null, null)
                }
            }
            if (!transferComplete) throw lastTransferError ?: IOException("Audio download failed.")
            val (extension, outputMimeType) = when {
                resolvedMimeType.orEmpty().contains("webm", ignoreCase = true) -> ".webm" to "audio/webm"
                resolvedMimeType.orEmpty().contains("mpeg", ignoreCase = true) -> ".mp3" to "audio/mpeg"
                else -> ".m4a" to "audio/mp4"
            }
            val fileName = "${sanitize(track.artist)} - ${sanitize(track.title)}$extension"

            emit("Saving to download location", 0L, tempFile.length(), null)
            val copyProgress: (Long, Long?, Long?) -> Unit = { copied, total, remaining ->
                emit("Saving to download location", copied, total, remaining)
            }
            val savedUri = if (customFolder != null) {
                publishToDocumentFolder(context, customFolder, tempFile, fileName, outputMimeType, copyProgress)
            } else {
                publishToInternalFolder(context, tempFile, fileName, copyProgress)
            }
            emit(
                status = "Completed",
                downloaded = tempFile.length(),
                total = tempFile.length(),
                remaining = 0L,
                completed = completedBefore + 1,
                failed = failedBefore,
                savedUri = savedUri,
            )
            return Result.success(savedUri)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            emit(error.message ?: "Download failed", failed = failedBefore + 1)
            return Result.failure(error)
        } finally {
            tempFile.delete()
        }
    }

    internal suspend fun downloadTrack(
        context: Context,
        repository: MusicRepository,
        track: MusicTrack,
        onProgress: (DownloadProgress) -> Unit = {},
    ): Result<String> = withContext(Dispatchers.IO) {
        downloadTrackInternal(
            context = context,
            repository = repository,
            track = track,
            trackNumber = 1,
            totalTracks = 1,
            completedBefore = 0,
            failedBefore = 0,
            onProgress = onProgress,
        )
    }

    internal suspend fun downloadAll(
        context: Context,
        repository: MusicRepository,
        tracks: List<MusicTrack>,
        onProgress: (DownloadProgress) -> Unit,
    ): Pair<Int, Int> = withContext(Dispatchers.IO) {
        var success = 0
        var failed = 0
        tracks.forEachIndexed { index, track ->
            val result = downloadTrackInternal(
                context = context,
                repository = repository,
                track = track,
                trackNumber = index + 1,
                totalTracks = tracks.size,
                completedBefore = success,
                failedBefore = failed,
                onProgress = onProgress,
            )
            if (result.isSuccess) success++ else failed++
        }
        success to failed
    }

    private const val MAX_STREAM_ATTEMPTS = 3
}
