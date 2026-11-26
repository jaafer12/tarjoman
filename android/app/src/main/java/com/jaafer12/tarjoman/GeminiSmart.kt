package com.jaafer12.tarjoman

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI

/** One earlier exchange, given to Gemini so it translates with the conversation in mind. */
data class Turn(val from: Lang, val text: String, val translation: String)

/**
 * A live interpreter on Gemini: translates the meaning (not word by word), understands Iraqi dialect,
 * and can hear a recording and translate it in one request. Uses the user's own key.
 * Tested: Iraqi sentences translate in ~0.7 s; a 4 s recording is heard and translated in ~2 s.
 */
object GeminiSmart {
    private val MODELS = listOf("gemini-flash-lite-latest", "gemini-flash-latest")

    private const val IRAQI_HINTS =
        "Iraqi words: شكد=how much, شلون=how, اكو/ماكو=there is/isn't, هسه=now, باچر=tomorrow, اريد=I want, " +
            "وين=where, شنو=what, ليش=why, زين=good, عيوني/حجي/خالة=friendly address, انطيني=give me, جنط=suitcase, " +
            "چا=so, كلش=very, مو=not, دا=(present marker), شكو ماكو=what's up."

    private fun rules(from: Lang): String = when (from) {
        Lang.AR ->
            "You are a live interpreter for an Iraqi traveller in Iran. The speaker uses Iraqi Arabic dialect. $IRAQI_HINTS\n" +
                "Translate the MEANING, not word by word, into natural, polite, everyday spoken Persian exactly as people in Tehran say it, " +
                "in Persian script with ی and ک. Keep names, numbers and prices. Keep it short like real speech."
        // Tested: forcing heavy dialect made the fast model invent words ("بخج", "للسدرة");
        // "clear Arabic, Iraqi words only where natural" stays accurate and still sounds Iraqi.
        Lang.FA ->
            "You are a live interpreter. An Iranian speaks Persian to an Iraqi traveller.\n" +
                "Translate the MEANING accurately into clear, simple Arabic that an Iraqi understands easily. " +
                "You may use common Iraqi words (شكد، هسه، اكو، ماكو، زين، باچر) only where they fit naturally; never invent words. " +
                "Keep names of places, shops and banks as they are (بانک ملی = بنك ملي). Keep numbers and prices exact, with the currency (تومان or ريال)."
    }

    private fun contextText(context: List<Turn>): String =
        if (context.isEmpty()) "" else "\nThe conversation so far (for context only, do not translate it again):\n" +
            context.takeLast(6).joinToString("\n") { "- ${if (it.from == Lang.AR) "Iraqi" else "Iranian"}: ${it.text} → ${it.translation}" }

    suspend fun translate(text: String, from: Lang, key: String, context: List<Turn> = emptyList()): String {
        val body = JSONObject()
            .put("systemInstruction", parts(JSONObject().put("text", rules(from) + contextText(context) + "\nReply with ONE translation only: no alternatives, no brackets, no quotes, no notes, no transliteration.")))
            .put("contents", JSONArray().put(parts(JSONObject().put("text", text)).put("role", "user")))
            .put("generationConfig", JSONObject().put("temperature", 0.3).put("maxOutputTokens", 400))
        val out = call(body, key).trim().trim('"', '«', '»')
        if (out.isBlank()) throw IOException("empty")
        return out
    }

    /*
     * Hearing models, from a benchmark of Iraqi sentences with a quiet voice and street noise
     * (share of words heard right): flash-lite-latest 28% in 2 s (it guesses sentences),
     * 3.1-flash-lite 70% in 2 s, flash-latest 91% in 8-15 s. The app runs the fast one for an
     * instant draft and the accurate one in parallel, and only speaks the accurate result.
     */
    const val HEAR_FAST = "gemini-3.1-flash-lite"
    const val HEAR_ACCURATE = "gemini-flash-latest"

    /**
     * Writes down exactly what was said: verbatim, Iraqi spelling kept, nothing corrected or completed.
     * No conversation context here on purpose: context made the model "hear" earlier sentences.
     */
    suspend fun transcribe(wav: ByteArray, from: Lang, key: String, model: String): String {
        val prompt = when (from) {
            Lang.AR ->
                "Transcribe this audio VERBATIM. The speaker is Iraqi and speaks Iraqi Arabic dialect, not Modern Standard Arabic.\n" +
                    "Write exactly the words spoken, in Arabic script, with Iraqi spelling (شكد not كم، هسه not الآن، اكو not يوجد، جنط not حقيبة، گ and چ where spoken). " +
                    "Do not correct, paraphrase, translate or complete the sentence. If a word is unclear, write it as it sounds.\n$IRAQI_HINTS"
            Lang.FA ->
                "Transcribe this audio VERBATIM. The speaker is Iranian and speaks everyday Persian (Tehran).\n" +
                    "Write exactly the words spoken, in Persian script with ی and ک, keeping spoken forms (میخوام، چنده، میشه). " +
                    "Do not correct, paraphrase, translate or complete the sentence. If a word is unclear, write it as it sounds."
        } + "\nIf the audio is silent or only noise, return an empty string."
        val schema = JSONObject().put("type", "OBJECT")
            .put("properties", JSONObject().put("heard", JSONObject().put("type", "STRING")))
            .put("required", JSONArray().put("heard"))
        val body = JSONObject()
            .put(
                "contents",
                JSONArray().put(
                    JSONObject().put("role", "user").put(
                        "parts",
                        JSONArray()
                            .put(JSONObject().put("inlineData", JSONObject().put("mimeType", "audio/wav").put("data", Base64.encodeToString(wav, Base64.NO_WRAP))))
                            .put(JSONObject().put("text", prompt)),
                    ),
                ),
            )
            .put("generationConfig", JSONObject().put("temperature", 0).put("responseMimeType", "application/json").put("responseSchema", schema))
        return JSONObject(post(model, body, key, timeoutMs = 30000)).optString("heard").trim()
    }

    private fun parts(p: JSONObject) = JSONObject().put("parts", JSONArray().put(p))

    private suspend fun call(body: JSONObject, key: String, timeoutMs: Int = 15000): String {
        var last: Exception? = null
        for (m in MODELS) {
            try {
                return post(m, body, key, timeoutMs)
            } catch (e: GeminiVoice.KeyException) {
                throw e
            } catch (e: Exception) {
                last = e
            }
        }
        throw last ?: IOException("gemini")
    }

    private suspend fun post(model: String, body: JSONObject, key: String, timeoutMs: Int): String = withContext(Dispatchers.IO) {
        val c = URI("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent").toURL().openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 8000
            c.readTimeout = timeoutMs
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.setRequestProperty("x-goog-api-key", key)
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            when (c.responseCode) {
                401, 403 -> throw GeminiVoice.KeyException()
                429 -> throw GeminiVoice.QuotaException()
                !in 200..299 -> throw IOException("HTTP ${c.responseCode}")
            }
            val json = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val parts = json.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
            buildString { for (i in 0 until parts.length()) append(parts.getJSONObject(i).optString("text")) }
        } finally {
            c.disconnect()
        }
    }
}
