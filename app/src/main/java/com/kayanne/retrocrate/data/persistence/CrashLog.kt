package com.kayanne.retrocrate.data.persistence

import android.content.Context
import java.io.File

/**
 * Keeps the last crash on the device, so it can be shown in Settings › About and passed along.
 * Nothing leaves the device.
 */
object CrashLog {

    private const val FILE = "last_crash.txt"
    private const val MAX_CHARS = 6_000

    fun install(context: Context) {
        val file = File(context.applicationContext.filesDir, FILE)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val version = runCatching {
                    context.packageManager.getPackageInfo(context.packageName, 0).versionName
                }.getOrNull()
                file.writeText(
                    ("RetroCrate $version · ${java.util.Date()} · thread ${thread.name}\n" + error.stackTraceToString())
                        .take(MAX_CHARS),
                )
            }
            previous?.uncaughtException(thread, error)
        }
    }

    fun read(context: Context): String? =
        File(context.applicationContext.filesDir, FILE).takeIf { it.exists() }?.readText()?.takeIf { it.isNotBlank() }

    fun clear(context: Context) {
        File(context.applicationContext.filesDir, FILE).delete()
    }
}
