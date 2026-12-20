package com.tomasthrawat.blue

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.content.FileProvider
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Stores the latest uncaught crash and bounded playback history in app-private storage. */
object CrashDiagnostics {
    private const val TAG = "BlueDiagnostics"
    private const val DIRECTORY = "blue_diagnostics"
    private const val MAX_EVENT_BYTES = 98304
    private val lock = Any()
    @Volatile private var initialized = false
    private lateinit var appContext: Context

    private fun directory() = File(appContext.filesDir, DIRECTORY).apply { mkdirs() }
    private fun crashFile() = File(directory(), "latest-crash.txt")
    private fun eventFile() = File(directory(), "playback-events.log")

    fun initialize(context: Context) {
        if (initialized) return
        synchronized(lock) {
            if (initialized) return
            appContext = context.applicationContext
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                runCatching { recordCrash(thread, throwable) }
                previous?.uncaughtException(thread, throwable)
            }
            initialized = true
            recordEvent("Application started; Android " + Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + ")")
        }
    }

    fun recordEvent(message: String) {
        if (!initialized) return
        synchronized(lock) {
            runCatching {
                val file = eventFile()
                file.appendText(timestamp() + " " + sanitize(message) + System.lineSeparator(), Charsets.UTF_8)
                if (file.length() > MAX_EVENT_BYTES) {
                    file.writeText(file.readText(Charsets.UTF_8).takeLast(MAX_EVENT_BYTES / 2), Charsets.UTF_8)
                }
            }.onFailure { Log.w(TAG, "Could not persist diagnostic event", it) }
        }
    }

    fun recordPlayerError(error: Throwable) {
        recordEvent("ExoPlayer error: " + error.javaClass.name + ": " + (error.message ?: "no message"))
        recordEvent(error.stackTraceToString())
    }

    fun recordPlaybackFailure(error: Throwable) {
        recordEvent("Playback setup failure: " + error.javaClass.name + ": " + (error.message ?: "no message"))
        recordEvent(error.stackTraceToString())
    }

    private fun recordCrash(thread: Thread, throwable: Throwable) {
        synchronized(lock) {
            val writer = StringWriter()
            throwable.printStackTrace(PrintWriter(writer))
            val report = buildString {
                appendLine("Blue crash report")
                appendLine("Time: " + timestamp())
                appendLine("Android: " + Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + ")")
                appendLine("Device: " + Build.MANUFACTURER + " " + Build.MODEL)
                appendLine("Thread: " + thread.name)
                appendLine()
                appendLine(sanitize(writer.toString()))
            }
            crashFile().writeText(report, Charsets.UTF_8)
            eventFile().appendText(timestamp() + " FATAL: " + sanitize(throwable.javaClass.name + ": " + (throwable.message ?: "")) + System.lineSeparator(), Charsets.UTF_8)
        }
    }

    fun share(context: Context) {
        if (!initialized) initialize(context)
        val report = File(directory(), "blue-diagnostics.txt")
        val contents = buildString {
            appendLine("Blue diagnostic report")
            appendLine("Generated: " + timestamp())
            appendLine("App: " + appVersion(context))
            appendLine("Android: " + Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + ")")
            appendLine("Device: " + Build.MANUFACTURER + " " + Build.MODEL)
            appendLine()
            appendLine("=== Latest uncaught crash ===")
            appendLine(if (crashFile().exists()) crashFile().readText(Charsets.UTF_8) else "No uncaught crash has been captured yet.")
            appendLine()
            appendLine("=== Recent playback events ===")
            appendLine(if (eventFile().exists()) eventFile().readText(Charsets.UTF_8) else "No playback events recorded.")
        }
        report.writeText(contents, Charsets.UTF_8)
        val uri: Uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", report)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, "Share Blue diagnostic report").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun appVersion(context: Context): String = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        @Suppress("DEPRECATION")
        val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        (info.versionName ?: "unknown") + " (" + code + ")"
    }.getOrDefault("unknown")

    private fun timestamp() = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.US).format(Date())

    private fun sanitize(value: String) = value
        .replace(Regex("""https?://[^\s]+""", RegexOption.IGNORE_CASE), "[URL REDACTED]")
        .replace(Regex("""(?i)(authorization|cookie|set-cookie)\s*[:=]\s*[^\r\n]+"""), "$1: [REDACTED]")
}
