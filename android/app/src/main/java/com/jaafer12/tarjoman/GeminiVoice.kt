package com.jaafer12.tarjoman

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI

/**
 * Natural AI voice from the Gemini API, with the user's own key (stored only on the phone).
 * Returns a playable WAV file's bytes.
 */
object GeminiVoice {
    private val MODELS = listOf("gemini-3.8-flash-lite-tts", "gemini-3.8-flash-tts") // fast first, then the fuller model

    /** [credit]: the prepaid balance is used up (it does not come back by waiting, unlike the free per-minute limit). */
    class QuotaException(val credit: Boolean = false) : IOException("quota")
    class KeyException : IOException("bad key")
    /** The key works, but this model has no free tier on its project ("free tier is not available"): another model may. */
    class NotFreeException : IOException("not on the free tier")
    /** Google refuses Gemini from Iran's internet ("User location is not supported"): only a VPN helps. */
    class LocationException : IOException("location")

    /**
     * Turns an error answer into what the app can explain. A wrong key comes back as 400 (API_KEY_INVALID),
     * so 400 alone does not mean a bad key: the TTS model also answers 400 for some texts.
     */
    fun failure(c: HttpURLConnection): IOException {
        val code = c.responseCode
        val body = runCatching { c.errorStream?.bufferedReader()?.use { it.readText() } }.getOrNull().orEmpty()
        return errorFor(code, body)
    }

    fun errorFor(code: Int, body: String): IOException {
        return when {
            body.contains("location is not supported", true) -> LocationException()
            // 403 too, but only for this model: tested, a free key got it from flash-tts while flash-lite-tts answered
            body.contains("free tier is not available", true) -> NotFreeException()
            code == 401 || code == 403 || body.contains("API_KEY_INVALID") || body.contains("API key not valid", true) || body.contains("API key expired", true) -> KeyException()
            code == 402 || body.contains("prepayment credits", true) -> QuotaException(credit = true)
            code == 429 || body.contains("RESOURCE_EXHAUSTED") -> QuotaException()
            else -> IOException("HTTP $code")
        }
    }

    suspend fun synthesize(text: String, lang: Lang, key: String, male: Boolean, slow: Boolean): ByteArray {
        // Only the text itself: tested, Gemini reads any added instruction aloud too
        // ("سلام" alone = 1 s; with "Say … in Persian:" in front = 5.6 s of speech).
        // The script tells it the language; slow speech is done by the player instead.
        val prompt = text
        val voice = if (male) "Charon" else "Kore"
        var last: Exception? = null
        for (model in MODELS) {
            val rested = restingUntil[model]
            if (rested != null && rested.key == key && System.currentTimeMillis() < rested.until) {
                // refused a moment ago: asking again only waits for the same refusal. The clearer reason wins.
                if (last !is NotFreeException) last = rested.why
                continue
            }
            try {
                return call(model, prompt, voice, key)
            } catch (e: KeyException) {
                throw e
            } catch (e: LocationException) {
                throw e
            } catch (e: Exception) {
                if (e.isNoConnection()) throw e // the other model is on the same server: do not wait twice
                when {
                    e is QuotaException && !e.credit -> rest(model, key, QUOTA_REST_MS, e)
                    e is NotFreeException -> rest(model, key, NOT_FREE_REST_MS, e)
                }
                if (last !is NotFreeException) last = e
            }
        }
        throw last ?: IOException("gemini")
    }

    /** Free keys get only a few voice requests a minute; a model that refused is skipped for a while (per key). */
    private class Rest(val key: String, val until: Long, val why: IOException)
    private val restingUntil = java.util.concurrent.ConcurrentHashMap<String, Rest>()
    private const val QUOTA_REST_MS = 60_000L
    // Seen on a free key: Google switched off the free tier for its whole project minutes after it worked.
    // That does not come back soon; a new key (another Google account) does.
    private const val NOT_FREE_REST_MS = 60 * 60_000L

    private fun rest(model: String, key: String, ms: Long, why: IOException) {
        restingUntil[model] = Rest(key, System.currentTimeMillis() + ms, why)
    }

    private suspend fun call(model: String, prompt: String, voice: String, key: String): ByteArray = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            .put(
                "generationConfig",
                JSONObject()
                    .put("responseModalities", JSONArray().put("AUDIO"))
                    .put("speechConfig", JSONObject().put("voiceConfig", JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", voice)))),
            )
        val c = URI("https://${GeminiLink.host}/v1beta/models/$model:generateContent").toURL().openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            // Tested on free keys: a sentence's voice comes in ~3 s. Waiting 25 s more only kept the user hanging
            // with no sound; after 15 s the app gives up and says why.
            c.connectTimeout = 8000
            c.readTimeout = 15000
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.setRequestProperty("x-goog-api-key", key)
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            if (c.responseCode !in 200..299) throw failure(c)
            GeminiLink.worked()
            val json = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            Usage.gemini(model, json)
            val data = json.getJSONArray("candidates").getJSONObject(0).getJSONObject("content")
                .getJSONArray("parts").getJSONObject(0).getJSONObject("inlineData")
            val bytes = Base64.decode(data.getString("data"), Base64.DEFAULT)
            val mime = data.optString("mimeType")
            if (bytes.size > 4 && String(bytes, 0, 4) == "RIFF") bytes
            else wav(bytes, Regex("rate=(\\d+)").find(mime)?.groupValues?.get(1)?.toInt() ?: 24000)
        } catch (e: Exception) {
            GeminiLink.failed(e)
            throw e
        } finally {
            c.disconnect()
        }
    }

    /** Wraps raw 16-bit mono PCM in a WAV header. */
    private fun wav(pcm: ByteArray, rate: Int): ByteArray {
        val out = ByteArrayOutputStream(pcm.size + 44)
        fun i32(v: Int) = out.write(byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte()))
        fun i16(v: Int) = out.write(byteArrayOf(v.toByte(), (v shr 8).toByte()))
        out.write("RIFF".toByteArray()); i32(36 + pcm.size); out.write("WAVE".toByteArray())
        out.write("fmt ".toByteArray()); i32(16); i16(1); i16(1); i32(rate); i32(rate * 2); i16(2); i16(16)
        out.write("data".toByteArray()); i32(pcm.size); out.write(pcm)
        return out.toByteArray()
    }
}
