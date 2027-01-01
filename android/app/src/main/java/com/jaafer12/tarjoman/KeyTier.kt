package com.jaafer12.tarjoman

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest

/**
 * Whether the user's key is on a paid (billed) Gemini project or the free tier, so each gets the best hearing model
 * it can actually use.
 *
 * Tested on 12 noisy Iraqi clips: on the paid key 3.8-flash answered all 12 in 4-9.5 s and heard 93% of the words;
 * on free keys it failed all 12 (busy). Free keys used 3.5-flash until Google started sending its requests to 3.6-flash:
 * on 2026-12-23 and 2026-12-27 it was busy on 8 of 8, after 7-26 s. On 4 noisy clips nothing else free beat the fast
 * model (3.1-flash-lite got 3 right; 3.5-transcribe 2, 3.5-flash-lite 2, helium 3 but slow), so free keys have none.
 *
 * How it tells them apart: a pro model has no free quota, so on a free key a one-token request answers 429 with
 * "free_tier ... limit: 0", and on a paid key it answers (1 input token, nothing generated). Checked once a day.
 */
object KeyTier {
    enum class Tier { PAID, FREE, UNKNOWN }

    const val PROBE_MODEL = "gemini-pro-latest"
    const val PAID_ACCURATE = "gemini-3.8-flash"
    private const val RECHECK_MS = 24 * 60 * 60_000L

    @Volatile var tier = Tier.UNKNOWN; private set
    @Volatile private var checkedFor: String? = null

    /** The accurate hearing model for this key; null (the fast model's words are used) unless the key is known to be paid. */
    fun accurateModel(tier: Tier = this.tier): String? = if (tier == Tier.PAID) PAID_ACCURATE else null

    /** The probe's answer: 2xx is paid, a free-tier quota refusal is free, anything else tells nothing. */
    fun classify(code: Int, body: String): Tier = when {
        code in 200..299 -> Tier.PAID
        code == 429 && body.contains("free_tier") -> Tier.FREE
        else -> Tier.UNKNOWN
    }

    fun fingerprint(key: String): String =
        MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).take(8).joinToString("") { "%02x".format(it) }

    /** Takes the saved answer for this key, and asks Gemini again when there is none or it is a day old. */
    suspend fun refresh(key: String?, store: Store) {
        if (key == null) { tier = Tier.UNKNOWN; checkedFor = null; return }
        val fp = fingerprint(key)
        val saved = store.keyTier?.split(':')
        val sameKey = saved?.size == 3 && saved[0] == fp
        tier = if (sameKey) runCatching { Tier.valueOf(saved!![1]) }.getOrDefault(Tier.UNKNOWN) else Tier.UNKNOWN
        val fresh = sameKey && System.currentTimeMillis() - (saved!![2].toLongOrNull() ?: 0) < RECHECK_MS
        checkedFor = fp
        if (fresh && tier != Tier.UNKNOWN) return
        val found = runCatching { probe(key) }.getOrDefault(Tier.UNKNOWN)
        if (checkedFor != fp) return // the key changed meanwhile
        if (found != Tier.UNKNOWN) { tier = found; store.keyTier = "$fp:${found.name}:${System.currentTimeMillis()}" }
    }

    private suspend fun probe(key: String): Tier = withContext(Dispatchers.IO) {
        val c = URI("https://${GeminiLink.host}/v1beta/models/$PROBE_MODEL:generateContent").toURL().openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"; c.connectTimeout = 8000; c.readTimeout = 20000; c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.setRequestProperty("x-goog-api-key", key)
            c.outputStream.use { it.write("""{"contents":[{"parts":[{"text":"hi"}]}],"generationConfig":{"maxOutputTokens":1}}""".toByteArray()) }
            val code = c.responseCode
            val body = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            classify(code, body)
        } finally {
            c.disconnect()
        }
    }
}
