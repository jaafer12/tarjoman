package com.jaafer12.tarjoman

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/130 Mobile Safari/537.36"

fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

suspend fun httpGet(url: String, headers: Map<String, String> = emptyMap(), timeoutMs: Int = 8000): ByteArray =
    withContext(Dispatchers.IO) {
        val c = URI(url).toURL().openConnection() as HttpURLConnection
        try {
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.setRequestProperty("User-Agent", USER_AGENT)
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (c.responseCode !in 200..299) throw IOException("HTTP ${c.responseCode}")
            c.inputStream.use { it.readBytes() }
        } finally {
            c.disconnect()
        }
    }

/**
 * The network in use now. It changes when a VPN is turned on or off, or between Wi-Fi and mobile data,
 * so something that failed on one network can be tried again on the new one.
 */
fun Context.networkKey(): String? = runCatching { getSystemService(ConnectivityManager::class.java)?.activeNetwork?.toString() }.getOrNull()

/** No answer at all (blocked, stalled, no route): another model on the same server will not answer either. */
fun Throwable.isNoConnection(): Boolean =
    this is java.net.SocketTimeoutException || this is java.net.UnknownHostException || this is java.net.ConnectException ||
        this is java.net.NoRouteToHostException || this is javax.net.ssl.SSLException

fun Context.isOnline(): Boolean {
    val cm = getSystemService(ConnectivityManager::class.java) ?: return true
    val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}

suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { c ->
    addOnSuccessListener { c.resume(it) }
    addOnFailureListener { c.resumeWithException(it) }
    addOnCanceledListener { c.cancel() } // otherwise a cancelled task would leave the caller waiting forever
}
