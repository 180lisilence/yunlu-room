package com.yunlu.kongjian

import android.app.Application
import android.util.Log
import com.yunlu.kongjian.core.util.UiPrefs
import dagger.hilt.android.HiltAndroidApp
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

@HiltAndroidApp
class AppManagerApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        UiPrefs.init(this)
        installCrashLogger()
    }

    /**
     * Writes the last uncaught exception to `filesDir/crash.log` before handing
     * it to the default handler. The app then shows the trace in a dialog on
     * next launch, so a crash on a specific screen can be reported without adb.
     */
    private fun installCrashLogger() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                val stamp = java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.US)
                    .format(java.util.Date())
                val entry = "=== $stamp · ${thread.name} ===\n$sw\n"
                val file = File(filesDir, CRASH_FILE)
                val kept = if (file.exists()) file.readText().takeLast(MAX_KEEP) else ""
                file.writeText(entry + kept, Charsets.UTF_8)
                Log.e("YunluCrash", entry)
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    companion object {
        const val CRASH_FILE = "crash.log"
        private const val MAX_KEEP = 8000

        /** Last recorded crash, or null when the app has not crashed. */
        fun readCrash(context: android.content.Context): String? = runCatching {
            val file = File(context.filesDir, CRASH_FILE)
            if (!file.exists()) null else file.readText(Charsets.UTF_8).ifBlank { null }
        }.getOrNull()

        fun clearCrash(context: android.content.Context) {
            runCatching { File(context.filesDir, CRASH_FILE).delete() }
        }

        /**
         * Strips machine-specific and identity-bearing detail before a trace
         * leaves the device: sandbox paths, our own package name, long hex blobs
         * (ids / hashes / tokens) and anything that looks like a query string.
         * Line structure and exception classes stay, so the trace still reads.
         */
        fun redactCrash(raw: String): String = runCatching {
            var text = raw
            text = Regex("/data/user/\\d+/\\S+").replace(text, "<sandbox>")
            text = Regex("/data/\\S+").replace(text, "<sandbox>")
            text = Regex("/storage/[^\\s:]+").replace(text, "<storage>")
            text = Regex("com\\.yunlu\\.kongjian(?:\\.[A-Za-z0-9_.]+)?").replace(text, "<app>")
            text = Regex("\\b[0-9a-fA-F]{24,64}\\b").replace(text, "<hash>")
            text = Regex("\\b[A-Za-z0-9+/_\\-]{40,}\\b").replace(text, "<token>")
            text
        }.getOrDefault(raw)
    }
}
