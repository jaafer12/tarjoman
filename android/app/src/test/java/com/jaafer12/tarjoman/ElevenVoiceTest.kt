package com.jaafer12.tarjoman

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ElevenVoiceTest {
    @Test fun requestSaysPersianAndTheFastModel() {
        val o = JSONObject(ElevenVoice.body("سلام", Lang.FA))
        assertEquals("سلام", o.getString("text"))
        assertEquals("fa", o.getString("language_code"))
        assertEquals("eleven_v4_turbo", o.getString("model_id"))
    }

    @Test fun wrongKeyIsTold() {
        val e = ElevenVoice.errorFor(401, """{"detail":{"status":"invalid_api_key"}}""")
        assertTrue(e.badKey)
        assertEquals("مفتاح ElevenLabs غلط أو انحذف", geminiErrorText(e))
    }

    @Test fun emptyCreditFallsBackToGemini() {
        val e = ElevenVoice.errorFor(401, """{"detail":{"status":"quota_exceeded"}}""")
        assertFalse(e.badKey)
        assertTrue(geminiErrorText(e).contains("رصيد"))
        assertTrue(geminiErrorText(ElevenVoice.errorFor(402, "")).contains("رصيد"))
    }

    @Test fun maleAndFemaleVoicesDiffer() = assertTrue(ElevenVoice.voice(true) != ElevenVoice.voice(false))

    @Test fun elevenCharsAreKept() {
        val d = Usage.Day("2026-12-01", voice = 2, elChars = 85)
        assertEquals(d, Usage.Day.of(d.date, d.toJson()))
        assertEquals(0.0, d.usd, 0.0) // paid from the ElevenLabs plan, not counted as Gemini dollars
    }
}
