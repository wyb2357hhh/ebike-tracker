package com.ebike.tracker.diag

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Minimal append-only event log kept in the app's private storage.
 * It is exported together with the recorded rides so that recording problems
 * (GPS gaps, screen-off, service restarts, permission errors) can be diagnosed
 * after the fact without adb.
 */
object DiagLog {
    private const val MAX_BYTES = 1_500_000L
    private val lock = Any()
    private val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.CHINA)

    private var logFile: File? = null

    fun init(context: Context) {
        if (logFile != null) return
        logFile = File(context.filesDir, "diagnostics/events.log")
    }

    fun log(tag: String, message: String) {
        val file = logFile ?: return
        synchronized(lock) {
            runCatching {
                file.parentFile?.mkdirs()
                rotateIfNeeded(file)
                file.appendText("${stamp.format(Date())} [$tag] $message\n", Charsets.UTF_8)
            }
        }
    }

    fun readAll(): String {
        val file = logFile ?: return ""
        synchronized(lock) {
            return runCatching {
                if (file.exists()) file.readText(Charsets.UTF_8) else ""
            }.getOrDefault("")
        }
    }

    private fun rotateIfNeeded(file: File) {
        if (file.length() < MAX_BYTES) return
        val backup = File(file.path + ".1")
        if (backup.exists()) backup.delete()
        file.renameTo(backup)
    }
}
