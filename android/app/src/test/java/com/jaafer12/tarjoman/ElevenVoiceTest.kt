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

    @Test fun pastedKeyIdIsTold() {
        val body = """{"detail":{"status":"api_key_id_used_as_api_key","message":"invalid_api_key: you used the key ID"}}"""
        val e = ElevenVoice.errorFor(400, body)
        assertTrue(e.badKey)
        assertEquals(ElevenVoice.KEY_ID_HINT, geminiErrorText(e))
        assertTrue(ElevenVoice.KEY_ID_HINT.contains("sk_"))
    }

    @Test fun keyFieldSpotsAnId() {
        assertTrue(ElevenVoice.looksLikeKey(" sk_0123456789abcdef "))
        assertFalse(ElevenVoice.looksLikeKey("a".repeat(64)))
    }

    @Test fun voiceLabelSaysWhyElevenLabsWasSkipped() {
        assertEquals("صوت ElevenLabs", VoiceUsed("x", VoiceSource.ELEVEN).label)
        assertEquals("صوت الهاتف", VoiceUsed("x", VoiceSource.PHONE).label)
        val quota = ElevenVoice.shortWhy(ElevenVoice.errorFor(402, ""))
        assertEquals("صوت Gemini — خلص رصيد ElevenLabs", VoiceUsed("x", VoiceSource.GEMINI, quota).label)
        assertEquals("ElevenLabs ما وصل", ElevenVoice.shortWhy(java.net.SocketTimeoutException()))
        assertEquals("مفتاح ElevenLabs غلط", ElevenVoice.shortWhy(ElevenVoice.errorFor(401, "")))
        assertEquals("ماكو إنترنت", ElevenVoice.shortWhy(null))
    }

    @Test fun maleAndFemaleVoicesDiffer() = assertTrue(ElevenVoice.voice(true) != ElevenVoice.voice(false))

    @Test fun elevenCharsAreKept() {
        val d = Usage.Day("2026-12-01", voice = 2, elChars = 85)
        assertEquals(d, Usage.Day.of(d.date, d.toJson()))
        assertEquals(0.0, d.usd, 0.0) // paid from the ElevenLabs plan, not counted as Gemini dollars
    }
}
