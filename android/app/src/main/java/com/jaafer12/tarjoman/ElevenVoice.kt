package com.jaafer12.tarjoman

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI

/**
 * The optional ElevenLabs Persian voice, with the user's own ElevenLabs key.
 * Tested on 2026-12-01 (Starter plan): a sentence's voice in ~1.3 s (Gemini ~3 s), and 10 of 10 test sentences were
 * heard back word for word. It is a paid plan, so Google's free-tier cut-offs do not silence it; when it fails the
 * app falls back to the Gemini voice, then the phone's own.
 */
object ElevenVoice {
    /** A message the user can act on, in Iraqi Arabic. */
    class Failure(message: String, val badKey: Boolean = false) : IOException(message)

    const val MODEL = "eleven_v4_turbo" // the fast model; eleven_v4 was no clearer on the test sentences and ~0.4 s slower
    private const val FEMALE = "EXAVITQu4vr4xnSDxMaL" // Sarah
    private const val MALE = "CwhRBWXzGAHq8TQ4Fs17" // Roger
    const val RATE = 24000

    fun voice(male: Boolean) = if (male) MALE else FEMALE

    fun body(text: String, lang: Lang): String =
        JSONObject().put("text", text).put("model_id", MODEL).put("language_code", lang.code).toString()

    /** What a refused request means for the user. */
    fun errorFor(code: Int, body: String): Failure = when {
        // ElevenLabs answers an empty credit with 401 too: check for it before calling the key wrong
        code == 402 || body.contains("quota_exceeded") || body.contains("credits") ->
            Failure("خلص رصيد ElevenLabs لهذا الشهر. الصوت يرجع لـ Gemini")
        code == 401 || body.contains("invalid_api_key") -> Failure("مفتاح ElevenLabs غلط أو انحذف", badKey = true)
        code == 429 -> Failure("ElevenLabs مشغول هسه، جرّب بعد شوية")
        else -> Failure("صوت ElevenLabs ما اشتغل (HTTP $code)")
    }

    /** The voice of [text] as a WAV file's bytes, so it is saved and played like the Gemini voice. */
    suspend fun synthesize(text: String, lang: Lang, key: String, male: Boolean): ByteArray = withContext(Dispatchers.IO) {
        val c = URI("https://api.elevenlabs.io/v1/text-to-speech/${voice(male)}?output_format=pcm_$RATE").toURL()
            .openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 6000 // without a VPN in Iran it does not connect: fall back to Gemini quickly
            c.readTimeout = 15000
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.setRequestProperty("xi-api-key", key)
            c.outputStream.use { it.write(body(text, lang).toByteArray()) }
            if (c.responseCode !in 200..299) {
                throw errorFor(c.responseCode, c.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty())
            }
            val pcm = c.inputStream.use { it.readBytes() }
            if (pcm.size < 2000) throw Failure("صوت ElevenLabs طلع فارغ")
            Usage.eleven(text.length)
            Recorder.wav(pcm, RATE)
        } finally {
            c.disconnect()
        }
    }
}
