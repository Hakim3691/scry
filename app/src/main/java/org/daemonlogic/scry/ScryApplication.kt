package org.daemonlogic.scry

import android.app.Application
import android.net.Uri
import android.util.Log
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Application entry point. Installs an uncaught-exception handler that writes
 * the full stack trace to app-private storage so it can be retrieved during
 * active development without needing storage permissions.
 */
class ScryApplication : Application() {
    override fun onCreate() {
        appContext = this
        super.onCreate()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val name = "scry_crash_$stamp.txt"
                val content =
                    buildString {
                        appendLine("Thread: ${thread.name}")
                        appendLine("Time: ${Date()}")
                        val sw = StringWriter()
                        PrintWriter(sw).use { pw -> throwable.printStackTrace(pw) }
                        append(sw.toString())
                    }
                val uri = writeToCrashFile(name, content)
                Log.e(TAG, "Uncaught exception written to $uri")
            } catch (e: Throwable) {
                Log.e(TAG, "Failed to write crash file", e)
            } finally {
                previous?.uncaughtException(thread, throwable)
            }
        }
    }

    private fun writeToCrashFile(
        name: String,
        content: String,
    ): Uri? {
        val file = File(filesDir, name)
        file.writeText(content)
        return Uri.fromFile(file)
    }

    companion object {
        @Volatile
        var appContext: android.content.Context? = null
            private set

        private const val TAG = "ScryApplication"
    }
}
