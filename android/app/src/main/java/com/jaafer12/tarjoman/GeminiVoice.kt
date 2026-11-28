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
    /** Google refuses Gemini from Iran's internet ("User location is not supported"): only a VPN helps. */
    class LocationException : IOException("location")

    /**
     * Turns an error answer into what the app can explain. A wrong key comes back as 400 (API_KEY_INVALID),
     * so 400 alone does not mean a bad key: the TTS model also answers 400 for some texts.
     */
    fun failure(c: HttpURLConnection): IOException {
        val code = c.responseCode
        val body = runCatching { c.errorStream?.bufferedReader()?.use { it.readText() } }.getOrNull().orEmpty()
        return when {
            body.contains("location is not supported", true) -> LocationException()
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
            try {
                return call(model, prompt, voice, key)
            } catch (e: KeyException) {
                throw e
            } catch (e: LocationException) {
                throw e
            } catch (e: Exception) {
                if (e.isNoConnection()) throw e // the other model is on the same server: do not wait twice
                last = e
            }
        }
        throw last ?: IOException("gemini")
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
            c.connectTimeout = 10000
            c.readTimeout = 25000
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.setRequestProperty("x-goog-api-key", key)
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            if (c.responseCode !in 200..299) throw failure(c)
            GeminiLink.worked()
            val json = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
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
