package com.codie.ratherbee.data

import android.content.Context
import android.os.Build
import com.codie.ratherbee.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Local-only ring-buffer diagnostic & crash log stored in private app storage.
 * Never transmitted automatically; shared only when the user taps "Share diagnostic log".
 */
object AppLog {
    private const val FILE_NAME = "ratherbee-diagnostics.log"
    private const val MAX_BYTES = 64 * 1024

    @Volatile
    private var logFile: File? = null

    @Volatile
    private var installed = false

    fun install(context: Context) {
        val appCtx = context.applicationContext
        logFile = File(appCtx.filesDir, FILE_NAME)
        if (installed) return
        installed = true

        val prevHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                log("CRASH", "Uncaught on thread=${thread.name}: ${throwable.message}\n$sw")
            }
            prevHandler?.uncaughtException(thread, throwable)
        }
        log("APP", "Session started v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
    }

    @Synchronized
    fun log(tag: String, message: String) {
        val file = logFile ?: return
        runCatching {
            val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
            file.appendText("[$ts] [$tag] $message\n")
            if (file.length() > MAX_BYTES) {
                val text = file.readText()
                val trimmed = text.takeLast(MAX_BYTES / 2)
                val firstNewline = trimmed.indexOf('\n')
                file.writeText(if (firstNewline >= 0) trimmed.substring(firstNewline + 1) else trimmed)
            }
        }
    }

    @Synchronized
    fun buildReport(context: Context, statusSummary: String = ""): String {
        val header = buildString {
            appendLine("=== Ratherbee Diagnostic Report ===")
            appendLine("App: v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) [${BuildConfig.FLAVOR}]")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, SDK ${Build.VERSION.SDK_INT})")
            if (statusSummary.isNotBlank()) {
                appendLine("Setup: $statusSummary")
            }
            appendLine("===================================")
        }
        val body = runCatching {
            logFile?.takeIf { it.exists() }?.readText().orEmpty()
        }.getOrDefault("")
        return header + "\n" + body.ifBlank { "(no log entries yet)" }
    }

    @Synchronized
    fun clear() {
        runCatching { logFile?.writeText("") }
    }
}
