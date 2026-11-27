package com.jaafer12.tarjoman

import android.content.Context
import android.os.Build
import java.io.File

/**
 * If the app ever closes because of an error, the details are saved and offered on the next start,
 * so a crash that happens only on some phones can be sent and fixed. Keys are removed from the report.
 */
object CrashLog {
    private fun file(ctx: Context) = File(ctx.filesDir, "crash.txt")

    fun install(ctx: Context) {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        if (prev is Handler) return
        Thread.setDefaultUncaughtExceptionHandler(Handler(ctx.applicationContext, prev))
    }

    private class Handler(val ctx: Context, val prev: Thread.UncaughtExceptionHandler?) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(t: Thread, e: Throwable) {
            runCatching { file(ctx).writeText(report(ctx, t, e)) }
            prev?.uncaughtException(t, e)
        }
    }

    private fun report(ctx: Context, t: Thread, e: Throwable): String {
        val text = "ترجمان ${BuildConfig.VERSION_NAME}\n" +
            "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})\n" +
            "thread: ${t.name}\n\n" + e.stackTraceToString().take(6000)
        return redact(ctx, text)
    }

    /** Never let the user's key travel inside a report. */
    private fun redact(ctx: Context, s: String): String {
        var out = s
        runCatching { Store(ctx).geminiKey }.getOrNull()?.takeIf { it.length > 8 }?.let { out = out.replace(it, "[KEY]") }
        return out.replace(Regex("(AIza|AQ\\.)[A-Za-z0-9._\\-\\u200B-\\u200F\\u202A-\\u202E]{10,}"), "[KEY]")
    }

    fun read(ctx: Context): String? = runCatching { file(ctx).takeIf { it.isFile }?.readText() }.getOrNull()

    fun clear(ctx: Context) { runCatching { file(ctx).delete() } }
}
