package com.adabala.naada

import android.content.Context
import java.io.File

/**
 * Keeps the last crash on the phone so it can be shown and copied —
 * Android's "app has a bug" dialog doesn't say what went wrong.
 */
object CrashLog {
    private fun file(c: Context) = File(c.filesDir, "last_crash.txt")

    fun install(app: Context) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                val trace = android.util.Log.getStackTraceString(e)
                val ver = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull()
                file(app).writeText("${System.currentTimeMillis()}\nNaada $ver · thread ${t.name}\n$trace")
            }
            previous?.uncaughtException(t, e)
        }
    }

    /** (time, text) of the last crash, if any. */
    fun read(c: Context): Pair<Long, String>? = runCatching {
        val f = file(c)
        if (!f.exists()) return null
        val all = f.readText()
        val first = all.substringBefore('\n')
        first.toLong() to all.substringAfter('\n')
    }.getOrNull()

    fun clear(c: Context) { runCatching { file(c).delete() } }
}
