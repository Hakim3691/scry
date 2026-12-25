package org.daemonlogic.scry

import android.app.Application
import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Application entry point. Installs an uncaught-exception handler that writes
 * the full stack trace to the device's public Downloads folder so it can be
 * retrieved easily during active development.
 */
class ScryApplication : Application() {
    override fun onCreate() {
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
                val uri = writeToDownloads(name, content)
                Log.e(TAG, "Uncaught exception written to $uri")
            } catch (e: Throwable) {
                Log.e(TAG, "Failed to write crash file", e)
            } finally {
                previous?.uncaughtException(thread, throwable)
            }
        }
    }

    private fun writeToDownloads(
        name: String,
        content: String,
    ): Uri? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values =
                ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, name)
                    put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            uri?.let { contentResolver.openOutputStream(it)?.use { os -> os.write(content.toByteArray()) } }
            uri
        } else {
            val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            dir.mkdirs()
            File(dir, name).writeText(content)
            Uri.fromFile(File(dir, name))
        }

    companion object {
        private const val TAG = "ScryApplication"
    }
}
