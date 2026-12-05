package com.jaafer12.tarjoman

import android.content.Context
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/**
 * What the app sends so it can be improved, written to the developer's Firestore. Its rules only allow adding these
 * few record shapes: nobody can read them back through the app.
 *
 * Part of the terms of use, sent once the user accepted them ([Store.termsAccepted]): daily counts (Gemini failures by
 * kind, features used) with a random id made on this phone, so users can be counted without knowing who they are,
 * and crash reports (no key inside, see [CrashLog]). A sentence with its translation leaves only when the user taps 👎 and
 * chooses to send it. Never keys, recordings, whole chats, names or location.
 *
 * Everything waits in an outbox on the phone and goes when there is internet: in Iran Google is filtered without a VPN.
 */
object Telemetry {
    private var ctx: Context? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sending = Mutex()
    private val http by lazy { OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).build() }
    private const val MAX_OUTBOX = 50

    /** Built with the Firebase settings (google-services.json was present on the build PC). */
    val available: Boolean get() = BuildConfig.FB_KEY.isNotEmpty() && BuildConfig.FB_PROJECT.isNotEmpty()

    fun init(c: Context) {
        ctx = c.applicationContext
        if (agreed()) CrashLog.read(c)?.let { trace ->
            add("crashes", JSONObject()
                .put("app", str(BuildConfig.VERSION_NAME))
                .put("device", str("${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}".take(80)))
                .put("trace", str(trace.take(7000))))
            CrashLog.clear(c)
        }
        count("open") // every day the app is used makes one record, even if nothing else was counted
        flush()
    }

    private fun prefs() = ctx?.getSharedPreferences("telemetry", Context.MODE_PRIVATE)
    private fun agreed() = available && ctx?.let { Store(it).termsAccepted } == true

    /** A random id made once on this phone: tells one user from another, says nothing about who they are. */
    private fun install(): String {
        val p = prefs() ?: return ""
        p.getString("install", null)?.let { return it }
        return java.util.UUID.randomUUID().toString().also { p.edit().putString("install", it).apply() }
    }

    /** One more use of something today (sent the next day, as one record per day). */
    fun count(name: String) {
        if (!agreed()) return
        val p = prefs() ?: return
        synchronized(this) {
            roll()
            val counts = JSONObject(p.getString("counts", "{}") ?: "{}")
            if (counts.length() >= 60 && !counts.has(name)) return
            counts.put(name, counts.optInt(name) + 1)
            p.edit().putString("day", today()).putString("counts", counts.toString()).apply()
        }
    }

    /** What Gemini's failure was, in a word, for the daily counts. */
    fun geminiFailed(e: Throwable) = count("gemini_fail_" + when {
        e is GeminiVoice.KeyException -> "key"
        e is GeminiVoice.QuotaException -> "quota"
        e is GeminiVoice.LocationException -> "location"
        e is java.net.SocketTimeoutException -> "timeout"
        e.isNoConnection() -> "blocked"
        e.message?.matches(Regex("HTTP 5\\d\\d")) == true -> "busy"
        else -> "other"
    })

    /**
     * The user rated a translation. With [send] (asked each time), the sentence and its translation go to the
     * developer even without the general agreement: the user chose to send that one.
     */
    fun rate(m: ChatMessage, good: Boolean, send: Boolean, topic: String) {
        count(if (good) "rate_good" else "rate_bad")
        if (!send || !available) return
        add("feedback", JSONObject()
            .put("good", JSONObject().put("booleanValue", good))
            .put("from", str(m.from.code))
            .put("heard", str(m.heard.take(600)))
            .put("translation", str(m.translation.take(600)))
            .put("scene", str(topic.take(40)))
            .put("app", str(BuildConfig.VERSION_NAME)))
        flush()
    }

    /** The user just accepted the terms. */
    fun accepted() { count("open"); flush() }

    /** Yesterday's (or older) counts become one record in the outbox. */
    private fun roll() {
        val p = prefs() ?: return
        val day = p.getString("day", null) ?: return
        if (day == today()) return
        val counts = JSONObject(p.getString("counts", "{}") ?: "{}")
        p.edit().remove("counts").putString("day", today()).apply()
        if (counts.length() == 0) return
        val fields = JSONObject()
        counts.keys().forEach { fields.put(it, JSONObject().put("integerValue", counts.optInt(it).toString())) }
        add("stats", JSONObject()
            .put("day", str(day))
            .put("user", str(install()))
            .put("app", str(BuildConfig.VERSION_NAME))
            .put("android", JSONObject().put("integerValue", Build.VERSION.SDK_INT.toString()))
            .put("counts", JSONObject().put("mapValue", JSONObject().put("fields", fields))))
    }

    private fun add(collection: String, fields: JSONObject) = synchronized(this) {
        val p = prefs() ?: return@synchronized
        val box = JSONArray(p.getString("outbox", "[]") ?: "[]")
        if (box.length() >= MAX_OUTBOX) return@synchronized
        box.put(JSONObject().put("c", collection).put("f", fields))
        p.edit().putString("outbox", box.toString()).apply()
    }

    /** Sends what waits in the outbox; whatever cannot go now stays for next time. */
    fun flush() {
        if (!available || ctx == null) return
        scope.launch {
            sending.withLock {
                if (agreed()) synchronized(this@Telemetry) { roll() }
                while (true) {
                    val first = synchronized(this@Telemetry) {
                        JSONArray(prefs()?.getString("outbox", "[]") ?: "[]").optJSONObject(0)
                    } ?: break
                    val code = runCatching { post(first.getString("c"), first.getJSONObject("f")) }.getOrElse { return@withLock }
                    if (code in 500..599 || code == 429) return@withLock // try again later
                    synchronized(this@Telemetry) { // sent, or refused by the rules (never retried)
                        val box = JSONArray(prefs()?.getString("outbox", "[]") ?: "[]")
                        box.remove(0)
                        prefs()?.edit()?.putString("outbox", box.toString())?.apply()
                    }
                }
            }
        }
    }

    private fun post(collection: String, fields: JSONObject): Int {
        val url = "https://firestore.googleapis.com/v1/projects/${BuildConfig.FB_PROJECT}/databases/(default)/documents/$collection"
        val req = Request.Builder().url(url)
            .header("x-goog-api-key", BuildConfig.FB_KEY)
            .post(JSONObject().put("fields", fields).toString().toRequestBody("application/json".toMediaType()))
            .build()
        return http.newCall(req).execute().use { it.code }
    }

    private fun str(s: String) = JSONObject().put("stringValue", s)
    private fun today() = LocalDate.now().toString()
}
