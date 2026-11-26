package com.jaafer12.tarjoman

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI

data class ChangeEntry(val version: String, val date: String, val notes: List<String>)

/** Checks GitHub Releases for a newer APK, downloads it and opens the installer. */
object Updater {
    const val REPO = "jaafer12/tarjoman"

    data class Release(val version: String, val notes: List<String>, val apkUrl: String, val sizeBytes: Long)

    suspend fun latest(): Release? {
        val json = JSONObject(String(httpGet("https://api.github.com/repos/$REPO/releases/latest", mapOf("Accept" to "application/vnd.github+json"))))
        val assets = json.optJSONArray("assets") ?: JSONArray()
        val apk = (0 until assets.length()).map { assets.getJSONObject(it) }.firstOrNull { it.getString("name").endsWith(".apk") } ?: return null
        val notes = json.optString("body").lines().map { it.trim().removePrefix("-").removePrefix("*").trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
        return Release(json.getString("tag_name").removePrefix("v"), notes, apk.getString("browser_download_url"), apk.optLong("size"))
    }

    fun isNewer(remote: String, local: String): Boolean {
        val a = remote.split(".").map { it.toIntOrNull() ?: 0 }
        val b = local.split(".").map { it.toIntOrNull() ?: 0 }
        for (i in 0 until 3) {
            val d = a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return false
    }

    suspend fun download(ctx: Context, r: Release, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "updates").apply { deleteRecursively(); mkdirs() }
        val out = File(dir, "tarjoman-${r.version}.apk")
        var url = r.apkUrl
        // follow GitHub's redirect to its download host
        repeat(5) {
            val c = URI(url).toURL().openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 15000; c.readTimeout = 30000
            c.setRequestProperty("User-Agent", USER_AGENT)
            when (c.responseCode) {
                in 300..399 -> { url = c.getHeaderField("Location"); c.disconnect() }
                in 200..299 -> {
                    val total = c.contentLengthLong.takeIf { it > 0 } ?: r.sizeBytes
                    c.inputStream.use { input ->
                        out.outputStream().use { o ->
                            val buf = ByteArray(64 * 1024); var done = 0L
                            while (true) {
                                val n = input.read(buf); if (n < 0) break
                                o.write(buf, 0, n); done += n
                                if (total > 0) onProgress(done.toFloat() / total)
                            }
                        }
                    }
                    c.disconnect()
                    return@withContext out
                }
                else -> throw IOException("HTTP ${c.responseCode}")
            }
        }
        throw IOException("too many redirects")
    }

    /** Returns false when the user must first allow installs from this app. */
    fun install(ctx: Context, apk: File): Boolean {
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            ctx.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return false
        }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", apk)
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        return true
    }

    /** The changelog bundled in the app (assets/changelog.json), newest first. */
    fun changelog(ctx: Context): List<ChangeEntry> = runCatching {
        val arr = JSONArray(ctx.assets.open("changelog.json").bufferedReader().use { it.readText() })
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val n = o.getJSONArray("notes")
            ChangeEntry(o.getString("version"), o.getString("date"), (0 until n.length()).map { n.getString(it) })
        }
    }.getOrDefault(emptyList())
}
