package com.jaafer12.tarjoman

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class KeyTierTest {
    // The 429 a free key really got from the probe model (shortened).
    private val freeRefusal = """{"error":{"code":429,"message":"You exceeded your current quota ... Quota exceeded for metric: """ +
        """generativelanguage.googleapis.com/generate_content_free_tier_requests, limit: 0, model: gemini-pro-latest"}}"""

    @Test fun answerMeansPaid() = assertEquals(KeyTier.Tier.PAID, KeyTier.classify(200, "{}"))

    @Test fun freeTierRefusalMeansFree() = assertEquals(KeyTier.Tier.FREE, KeyTier.classify(429, freeRefusal))

    // A paid key over its own limit is still paid: no conclusion from a plain 429.
    @Test fun otherQuotaErrorTellsNothing() =
        assertEquals(KeyTier.Tier.UNKNOWN, KeyTier.classify(429, """{"error":{"code":429,"message":"Resource exhausted"}}"""))

    @Test fun wrongKeyOrBusyTellsNothing() {
        assertEquals(KeyTier.Tier.UNKNOWN, KeyTier.classify(400, "API key not valid"))
        assertEquals(KeyTier.Tier.UNKNOWN, KeyTier.classify(503, "high demand"))
    }

    @Test fun onlyPaidKeysHaveAnAccurateModel() {
        assertEquals(KeyTier.PAID_ACCURATE, KeyTier.accurateModel(KeyTier.Tier.PAID))
        assertEquals(null, KeyTier.accurateModel(KeyTier.Tier.FREE))
        assertEquals(null, KeyTier.accurateModel(KeyTier.Tier.UNKNOWN))
    }

    @Test fun backupOnlyWhenAnotherModelCouldAnswer() {
        assertEquals(true, GeminiSmart.worthBackup(java.io.IOException("HTTP 503")))
        assertEquals(true, GeminiSmart.worthBackup(GeminiVoice.QuotaException()))
        assertEquals(false, GeminiSmart.worthBackup(GeminiVoice.KeyException()))
        assertEquals(false, GeminiSmart.worthBackup(GeminiVoice.LocationException()))
        assertEquals(false, GeminiSmart.worthBackup(null))
    }

    @Test fun fingerprintIsShortAndNotTheKey() {
        val fp = KeyTier.fingerprint("AQ.example-key-for-test")
        assertEquals(16, fp.length)
        assertNotEquals(KeyTier.fingerprint("AQ.other-key"), fp)
    }
}
