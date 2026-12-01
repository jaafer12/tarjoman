package com.jaafer12.tarjoman

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FreeKeyTest {
    // The 403 a free key really got from gemini-3.8-flash-tts (shortened), while flash-lite-tts answered.
    private val notFree = """{"error":{"code":403,"message":"The Gemini API free tier is not available for this project. """ +
        """To use the Gemini API, please set up billing to upgrade to the paid tier","status":"PERMISSION_DENIED"}}"""

    @Test fun freeTierRefusalIsNotABadKey() {
        val e = GeminiVoice.errorFor(403, notFree)
        assertTrue(e is GeminiVoice.NotFreeException)
    }

    @Test fun wrongKeyIsStillABadKey() {
        assertTrue(GeminiVoice.errorFor(400, """{"error":{"message":"API key not valid","status":"INVALID_ARGUMENT"}}""") is GeminiVoice.KeyException)
        assertTrue(GeminiVoice.errorFor(403, """{"error":{"message":"Permission denied"}}""") is GeminiVoice.KeyException)
    }

    @Test fun perMinuteLimitIsQuota() {
        val e = GeminiVoice.errorFor(429, """{"error":{"status":"RESOURCE_EXHAUSTED"}}""")
        assertTrue(e is GeminiVoice.QuotaException && !e.credit)
    }

    @Test fun sameWordsIgnoresMarksAndPunctuation() {
        assertTrue(sameWords("شكد سعر هذا؟", "شكد سعر هذا"))
        assertTrue(sameWords("أريد تكسي للحرم.", "اريد تكسي للحرم"))
        assertTrue(sameWords("مَرحبا", "مرحبا"))
        assertTrue(sameWords("چطوری؟", "چطوري"))
    }

    @Test fun differentWordsAreNotTheSame() {
        assertFalse(sameWords("شكد سعر هذا", "شكد سعر هذاك"))
        assertFalse(sameWords("", ""))
        assertFalse(sameWords(null, "سلام"))
    }
}
