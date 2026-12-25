package org.daemonlogic.scry

import android.app.Application
import android.util.Log
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Application entry point. Installs an uncaught-exception handler that writes
 * the full stack trace to a file in the app's private storage so it can be
 * retrieved (e.g. via `adb` / `run-as`) after a crash.
 */
class ScryApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val file = File(filesDir, "crash_$stamp.txt")
                val sw = StringWriter()
                PrintWriter(sw).use { pw ->
                    pw.println("Thread: ${thread.name}")
                    pw.println("Time: ${Date()}")
                    throwable.printStackTrace(pw)
                }
                file.writeText(sw.toString())
                Log.e(TAG, "Uncaught exception written to ${file.absolutePath}")
            } catch (e: Throwable) {
                Log.e(TAG, "Failed to write crash file", e)
            } finally {
                previous?.uncaughtException(thread, throwable)
            }
        }
    }

    companion object {
        private const val TAG = "ScryApplication"
    }
}
