package com.jaafer12.tarjoman

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * What the user's Gemini key spent, day by day, for the "my usage" card.
 * Text and voice requests: from the token counts Gemini returns with every answer (usageMetadata).
 * Live interpreting: from the seconds of audio sent and heard, at Google's per-minute audio prices.
 * An estimate in US dollars: the real bill is in Google AI Studio.
 */
object Usage {
    data class Day(
        val date: String,
        val text: Int = 0, val textUsd: Double = 0.0,
        val voice: Int = 0, val voiceUsd: Double = 0.0,
        val liveSec: Double = 0.0, val liveUsd: Double = 0.0,
        /** Translations by Google / MyMemory: no key, nothing to pay. */
        val free: Int = 0,
        /** Characters spoken by the optional ElevenLabs voice: paid from the user's monthly ElevenLabs credits, not here. */
        val elChars: Int = 0,
    ) {
        val usd get() = textUsd + voiceUsd + liveUsd
        val isEmpty get() = text == 0 && voice == 0 && liveSec < 1 && free == 0

        fun toJson(): String = JSONObject().put("t", text).put("tu", textUsd).put("v", voice).put("vu", voiceUsd)
            .put("ls", liveSec).put("lu", liveUsd).put("f", free).put("e", elChars).toString()

        companion object {
            fun of(date: String, json: String?): Day = if (json == null) Day(date) else runCatching {
                val o = JSONObject(json)
                Day(date, o.optInt("t"), o.optDouble("tu", 0.0), o.optInt("v"), o.optDouble("vu", 0.0),
                    o.optDouble("ls", 0.0), o.optDouble("lu", 0.0), o.optInt("f"), o.optInt("e"))
            }.getOrDefault(Day(date))
        }
    }

    /** US dollars per million tokens, Google's paid (standard) prices, read on 2026-12-01. */
    class Rate(val inText: Double, val inAudio: Double, val outText: Double, val outAudio: Double)

    fun rate(model: String, date: String): Rate {
        // Google doubles the 3.8 and TTS prices on 2027-01-01
        val x = if (date >= "2027-01-01") 2.0 else 1.0
        return when {
            model.contains("tts") && model.contains("lite") -> Rate(0.5 * x, 0.5 * x, 0.0, 6.0 * x)
            model.contains("tts") -> Rate(0.5 * x, 0.5 * x, 0.0, 9.0 * x)
            model.contains("3.8-flash") -> Rate(0.75 * x, 1.5 * x, 3.75 * x, 3.75 * x)
            model.contains("3.5-flash-lite") -> Rate(0.3, 0.3, 2.5, 2.5) // read on 2026-12-23
            model.contains("flash-lite") -> Rate(0.25, 0.5, 1.5, 1.5)
            model.contains("pro") -> Rate(2.0, 2.0, 12.0, 12.0) // the once-a-day key check: one token
            else -> Rate(0.3, 1.0, 2.5, 2.5) // gemini-flash-latest, 3.5-flash (not listed: close to their siblings)
        }
    }

    /** Live API audio: $0.005 a minute heard, $0.018 a minute spoken. */
    fun liveCost(inSec: Double, outSec: Double) = inSec / 60 * 0.005 + outSec / 60 * 0.018

    /** The cost of one answer, from its usageMetadata. Thinking tokens are paid as output. */
    fun cost(model: String, date: String, meta: JSONObject?): Double {
        if (meta == null) return 0.0
        val r = rate(model, date)
        fun audio(details: String) = meta.optJSONArray(details)?.let { a ->
            (0 until a.length()).sumOf { val d = a.getJSONObject(it); if (d.optString("modality") == "AUDIO") d.optInt("tokenCount") else 0 }
        } ?: 0
        val inAll = meta.optInt("promptTokenCount"); val inAudio = audio("promptTokensDetails").coerceAtMost(inAll)
        val outAll = meta.optInt("candidatesTokenCount") + meta.optInt("thoughtsTokenCount")
        val outAudio = audio("candidatesTokensDetails").coerceAtMost(outAll)
        return ((inAll - inAudio) * r.inText + inAudio * r.inAudio + (outAll - outAudio) * r.outText + outAudio * r.outAudio) / 1_000_000
    }

    // ---------------- the record ----------------

    private const val KEEP_DAYS = 40
    private var prefs: SharedPreferences? = null // null in JVM tests: counted in memory only
    private val memory = HashMap<String, Day>()
    private val _days = MutableStateFlow<List<Day>>(emptyList())
    /** The last [KEEP_DAYS] days, oldest first, today last. */
    val days: StateFlow<List<Day>> = _days

    fun init(ctx: Context) {
        if (prefs != null) return
        prefs = ctx.getSharedPreferences("usage", Context.MODE_PRIVATE)
        publish()
    }

    fun today(): String = day(Date())
    private fun day(d: Date) = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(d)

    fun gemini(model: String, response: JSONObject) {
        val c = cost(model, today(), response.optJSONObject("usageMetadata"))
        update { if (model.contains("tts")) it.copy(voice = it.voice + 1, voiceUsd = it.voiceUsd + c) else it.copy(text = it.text + 1, textUsd = it.textUsd + c) }
    }

    /** Live Translate: $3.50 / $21 per million audio tokens, 25 tokens a second = about $0.005 and $0.032 a minute. */
    fun liveTranslateCost(inSec: Double, outSec: Double) = inSec / 60 * 0.00525 + outSec / 60 * 0.0315

    fun live(inSec: Double, outSec: Double, translate: Boolean = false) {
        if (inSec <= 0 && outSec <= 0) return
        val c = if (translate) liveTranslateCost(inSec, outSec) else liveCost(inSec, outSec)
        update { it.copy(liveSec = it.liveSec + inSec, liveUsd = it.liveUsd + c) }
    }

    /** One sentence spoken by ElevenLabs: a voice, at no Gemini cost. */
    fun eleven(chars: Int) = update { it.copy(voice = it.voice + 1, elChars = it.elChars + chars) }

    fun freeTranslation() = update { it.copy(free = it.free + 1) }

    @Synchronized private fun update(change: (Day) -> Day) {
        val d = today()
        val now = change(load(d))
        memory[d] = now
        prefs?.edit()?.putString(d, now.toJson())?.apply()
        publish()
    }

    private fun load(d: String): Day = memory[d] ?: Day.of(d, prefs?.getString(d, null))

    @Synchronized private fun publish() {
        val cal = Calendar.getInstance()
        val list = (0 until KEEP_DAYS).map { day(cal.time).also { cal.add(Calendar.DAY_OF_YEAR, -1) } }.reversed()
        prefs?.let { p -> // forget older days
            val keep = list.toSet()
            val old = p.all.keys.filter { it !in keep }
            if (old.isNotEmpty()) p.edit().apply { old.forEach { remove(it) } }.apply()
        }
        _days.value = list.map(::load)
    }

    /** A new day started while the app stayed open. */
    fun refresh() { if (_days.value.lastOrNull()?.date != today()) publish() }
}
