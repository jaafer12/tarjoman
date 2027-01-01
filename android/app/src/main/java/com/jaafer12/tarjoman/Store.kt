package com.jaafer12.tarjoman

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** A place the traveller saved to show a taxi driver: what he calls it, and the address in Persian. */
data class Place(val name: String, val fa: String, val note: String = "", val id: Long = System.currentTimeMillis())

data class HistoryItem(val src: String, val out: String, val from: Lang, val ts: Long, val fav: Boolean = false)

/** Settings, history and a translation cache, kept in SharedPreferences. */
class Store(ctx: Context) {
    private val p = ctx.getSharedPreferences("tarjoman", Context.MODE_PRIVATE)
    private val memo = ctx.getSharedPreferences("memo", Context.MODE_PRIVATE)

    private fun bool(key: String, def: Boolean) = p.getBoolean(key, def)
    private fun put(key: String, v: Boolean) = p.edit().putBoolean(key, v).apply()

    var autoSpeak: Boolean get() = bool("autoSpeak", true); set(v) = put("autoSpeak", v)
    var loud: Boolean get() = bool("loud", true); set(v) = put("loud", v)
    var slow: Boolean get() = bool("slow", false); set(v) = put("slow", v)
    var live: Boolean get() = bool("live", true); set(v) = put("live", v)
    /** Meaning-aware translation with Gemini (when a key is set). */
    var smart: Boolean get() = bool("smart", true); set(v) = put("smart", v)
    /** Gemini hears the recording itself: much better with Iraqi dialect than phone speech recognition. */
    var smartHearing: Boolean get() = bool("smartHearing", true); set(v) = put("smartHearing", v)
    var maleVoice: Boolean get() = bool("maleVoice", false); set(v) = put("maleVoice", v)
    /** Voice-to-voice live interpreting (Gemini Live): the translation is heard ~1 s after you stop. */
    var liveVoice: Boolean get() = bool("liveVoice", true); set(v) = put("liveVoice", v)
    /** After each live translation, the accurate model re-hears it and speaks a correction if it was wrong. */
    var liveCheck: Boolean get() = bool("liveCheck", true); set(v) = put("liveCheck", v)
    /** Hands-free conversation beeps and vibrates when it starts listening and when it stops. */
    var cues: Boolean get() = bool("cues", true); set(v) = put("cues", v)
    /** After the other person speaks, suggest three short replies to tap. */
    var quickReplies: Boolean get() = bool("quickReplies", true); set(v) = put("quickReplies", v)
    /** Under each Persian translation, how to say it in Arabic letters (one small Gemini request each). */
    var showSaying: Boolean get() = bool("showSaying", true); set(v) = put("showSaying", v)
    /** Names the interpreter should keep as names (the user's name, hotel, companions, places). */
    var names: List<String>
        get() = (p.getString("names", "") ?: "").split('\n', '،', ',').map { it.trim() }.filter { it.isNotEmpty() }
        set(v) = p.edit().putString("names", v.joinToString("\n")).apply()
    /** The traveller's own words, one per line: "right" or "wrong = right" (see [Iraqi.parse]). */
    var myWords: String get() = p.getString("myWords", "") ?: ""; set(v) = p.edit().putString("myWords", v).apply()
    /** The user's own Gemini API key. Kept only in this app's private storage (backup is off). */
    /** "fingerprint:PAID|FREE:checkedAt" for the saved key (see [KeyTier]); never the key itself. */
    var keyTier: String? get() = p.getString("keyTier", null); set(v) = p.edit().putString("keyTier", v).apply()

    var geminiKey: String?
        get() = p.getString("geminiKey", null)?.let(::cleanKey)?.takeIf { it.isNotBlank() }
        set(v) = p.edit().putString("geminiKey", v?.let(::cleanKey)).apply()

    /**
     * Keys pasted on a phone often carry invisible characters (direction marks, spaces, line breaks).
     * The live connection refuses them with an error that closed the app, so keep only key characters.
     */
    private fun cleanKey(k: String) = k.filter { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' || it == '.' || it == '_' || it == '-' }
    /** The optional ElevenLabs key for the Persian voice (see [ElevenVoice]). Kept like the Gemini key: this phone only. */
    var elevenKey: String?
        get() = p.getString("elevenKey", null)?.let(::cleanKey)?.takeIf { it.isNotBlank() }
        set(v) = p.edit().putString("elevenKey", v?.let(::cleanKey)).apply()

    var from: Lang get() = Lang.of(p.getString("from", "ar")); set(v) = p.edit().putString("from", v.code).apply()
    /**
     * Accepted the terms of use, which include the anonymous counts and crash reports (see [Telemetry]). Asked once,
     * again for those who had answered the old optional question.
     */
    var termsAccepted: Boolean
        get() = p.getBoolean("terms1", false)
        set(v) = p.edit().putBoolean("terms1", v).apply()
    /** How many toman one Iraqi dinar buys, as the traveller exchanged it; null until set. Shows prices in dinar too. */
    var tomanPerDinar: Double?
        get() = p.getString("tomanPerDinar", null)?.toDoubleOrNull()?.takeIf { it > 0 }
        set(v) = p.edit().putString("tomanPerDinar", v?.toString()).apply()

    var places: List<Place>
        get() = runCatching {
            val a = JSONArray(p.getString("places", "[]"))
            (0 until a.length()).map { a.getJSONObject(it) }.map { Place(it.optString("n"), it.optString("f"), it.optString("o"), it.optLong("id")) }
        }.getOrDefault(emptyList())
        set(v) = p.edit().putString("places", JSONArray().apply { v.forEach { put(JSONObject().put("n", it.name).put("f", it.fa).put("o", it.note).put("id", it.id)) } }.toString()).apply()

    /** The page of the first-opening welcome the user reached (see [WelcomeCenter]). */
    var welcomePage: Int get() = p.getInt("welcomePage", 0); set(v) = p.edit().putInt("welcomePage", v).apply()
    /** The version whose "what's new" was closed; null until a new install has finished the welcome. */
    var lastSeenVersion: String? get() = p.getString("lastSeenVersion", null); set(v) = p.edit().putString("lastSeenVersion", v).apply()

    fun memo(from: Lang, text: String): String? = memo.getString(from.code + ":" + text, null)
    fun putMemo(from: Lang, text: String, out: String) {
        val e = memo.edit()
        if (memo.all.size > 800) e.clear()
        e.putString(from.code + ":" + text, out).apply()
    }

    fun loadHistory(): List<HistoryItem> = runCatching {
        val arr = JSONArray(p.getString("history", "[]"))
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            HistoryItem(o.getString("s"), o.getString("o"), Lang.of(o.getString("f")), o.getLong("t"), o.optBoolean("v"))
        }
    }.getOrDefault(emptyList())

    fun saveHistory(items: List<HistoryItem>) {
        val arr = JSONArray()
        items.take(300).forEach { arr.put(JSONObject().put("s", it.src).put("o", it.out).put("f", it.from.code).put("t", it.ts).put("v", it.fav)) }
        p.edit().putString("history", arr.toString()).apply()
    }
}
