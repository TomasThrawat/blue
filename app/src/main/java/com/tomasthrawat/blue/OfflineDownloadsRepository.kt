package com.tomasthrawat.blue

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.webkit.URLUtil

/** Offline cache for direct HTTPS audio files the user is authorized to download. */
object OfflineDownloadsRepository {
    data class Entry(
        val id: Long,
        val title: String,
        val status: String,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val localUri: Uri?,
        val reason: Long
    ) {
        val progress: Int get() = if (totalBytes > 0) ((downloadedBytes * 100) / totalBytes).toInt().coerceIn(0, 100) else 0
    }

    private const val PREFS = "offline_downloads"
    private const val IDS = "download_ids"

    fun enqueue(context: Context, rawUrls: List<String>): List<Long> {
        val manager = context.getSystemService(DownloadManager::class.java)
        val ids = mutableListOf<Long>()
        rawUrls.map(String::trim).filter(String::isNotEmpty).distinct().forEach { raw ->
            val uri = runCatching { Uri.parse(raw) }.getOrNull() ?: return@forEach
            if (uri.scheme != "https" || uri.host.isNullOrBlank()) return@forEach
            val name = URLUtil.guessFileName(raw, null, null).replace(Regex("[^A-Za-z0-9._ -]"), "_").take(120)
            if (name.isBlank()) return@forEach
            val request = DownloadManager.Request(uri)
                .setTitle(name)
                .setDescription("Blue offline library · authorized direct audio")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(false)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_MUSIC, "Blue/$name")
            runCatching { manager.enqueue(request) }.getOrNull()?.let(ids::add)
        }
        if (ids.isNotEmpty()) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val saved = prefs.getStringSet(IDS, emptySet()).orEmpty().toMutableSet()
            ids.forEach { saved.add(it.toString()) }
            prefs.edit().putStringSet(IDS, saved).apply()
        }
        return ids
    }

    fun list(context: Context): List<Entry> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ids = prefs.getStringSet(IDS, emptySet()).orEmpty().mapNotNull(String::toLongOrNull)
        if (ids.isEmpty()) return emptyList()
        val manager = context.getSystemService(DownloadManager::class.java)
        val query = DownloadManager.Query().setFilterById(*ids.toLongArray())
        return manager.query(query)?.use { cursor ->
            val result = mutableListOf<Entry>()
            while (cursor.moveToNext()) {
                fun long(column: String): Long = cursor.getColumnIndex(column).takeIf { it >= 0 }?.let(cursor::getLong) ?: 0L
                fun string(column: String): String = cursor.getColumnIndex(column).takeIf { it >= 0 }?.let(cursor::getString).orEmpty()
                val statusCode = long(DownloadManager.COLUMN_STATUS)
                val status = when (statusCode) {
                    DownloadManager.STATUS_PENDING -> "Queued"
                    DownloadManager.STATUS_RUNNING -> "Downloading"
                    DownloadManager.STATUS_PAUSED -> "Paused"
                    DownloadManager.STATUS_SUCCESSFUL -> "Downloaded"
                    DownloadManager.STATUS_FAILED -> "Failed"
                    else -> "Unknown"
                }
                result += Entry(
                    id = long(DownloadManager.COLUMN_ID),
                    title = string(DownloadManager.COLUMN_TITLE).ifBlank { "Audio file" },
                    status = status,
                    downloadedBytes = long(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR),
                    totalBytes = long(DownloadManager.COLUMN_TOTAL_SIZE_BYTES),
                    localUri = if (statusCode == DownloadManager.STATUS_SUCCESSFUL) manager.getUriForDownloadedFile(long(DownloadManager.COLUMN_ID)) else null,
                    reason = long(DownloadManager.COLUMN_REASON)
                )
            }
            result.sortedByDescending { it.id }
        } ?: emptyList()
    }

    fun cancel(context: Context, id: Long) {
        context.getSystemService(DownloadManager::class.java).remove(id)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val saved = prefs.getStringSet(IDS, emptySet()).orEmpty().toMutableSet()
        saved.remove(id.toString())
        prefs.edit().putStringSet(IDS, saved).apply()
    }
}
