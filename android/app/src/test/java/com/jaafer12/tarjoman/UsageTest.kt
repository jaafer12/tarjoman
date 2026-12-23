package com.jaafer12.tarjoman

import com.jaafer12.tarjoman.ui.dinars
import com.jaafer12.tarjoman.ui.money
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class UsageTest {
    private val day = "2026-12-01"

    @Test fun textTranslationCostsFractionsOfACent() {
        // a typical translation: ~300 tokens in, ~40 out on 3.1 flash-lite ($0.25 / $1.50 per million)
        val meta = JSONObject("""{"promptTokenCount":300,"candidatesTokenCount":40}""")
        assertEquals(300 * 0.25e-6 + 40 * 1.5e-6, Usage.cost("gemini-3.1-flash-lite", day, meta), 1e-12)
    }

    @Test fun audioInAndThinkingArePricedApart() {
        val meta = JSONObject(
            """{"promptTokenCount":1000,"promptTokensDetails":[{"modality":"TEXT","tokenCount":200},{"modality":"AUDIO","tokenCount":800}],
               "candidatesTokenCount":50,"thoughtsTokenCount":100}""",
        )
        val want = 200 * 0.75e-6 + 800 * 1.5e-6 + 150 * 3.75e-6
        assertEquals(want, Usage.cost("gemini-3.8-flash", day, meta), 1e-12)
    }

    @Test fun voiceOutputIsAudio() {
        // 4 s of Persian speech = 100 audio tokens at $6 per million on the lite TTS
        val meta = JSONObject(
            """{"promptTokenCount":40,"candidatesTokenCount":100,"candidatesTokensDetails":[{"modality":"AUDIO","tokenCount":100}]}""",
        )
        assertEquals(40 * 0.5e-6 + 100 * 6e-6, Usage.cost("gemini-3.8-flash-lite-tts", day, meta), 1e-12)
    }

    @Test fun pricesDoubleIn2027() {
        val meta = JSONObject("""{"promptTokenCount":1000,"candidatesTokenCount":1000}""")
        val now = Usage.cost("gemini-3.8-flash", day, meta)
        assertEquals(now * 2, Usage.cost("gemini-3.8-flash", "2027-01-01", meta), 1e-12)
    }

    @Test fun backupTextModelHasItsOwnPrice() {
        val meta = JSONObject("""{"promptTokenCount":300,"candidatesTokenCount":40}""")
        assertEquals(300 * 0.3e-6 + 40 * 2.5e-6, Usage.cost("gemini-3.5-flash-lite", day, meta), 1e-12)
    }

    @Test fun noMetadataCostsNothing() = assertEquals(0.0, Usage.cost("gemini-3.1-flash-lite", day, null), 0.0)

    @Test fun liveByTheMinute() = assertEquals(0.005 + 0.018, Usage.liveCost(60.0, 60.0), 1e-12)

    @Test fun recordsAddUpForToday() {
        val before = Usage.days.value.lastOrNull()?.takeIf { it.date == Usage.today() } ?: Usage.Day(Usage.today())
        Usage.gemini("gemini-3.1-flash-lite", JSONObject("""{"usageMetadata":{"promptTokenCount":1000000,"candidatesTokenCount":0}}"""))
        Usage.freeTranslation()
        val after = Usage.days.value.last()
        assertEquals(before.text + 1, after.text)
        assertEquals(before.free + 1, after.free)
        assertEquals(before.textUsd + 0.25, after.textUsd, 1e-9)
    }

    @Test fun dayRoundTripsThroughStorage() {
        val d = Usage.Day(day, 3, 0.01, 2, 0.002, 90.0, 0.03, 5)
        assertEquals(d, Usage.Day.of(day, d.toJson()))
        assertEquals(Usage.Day(day), Usage.Day.of(day, "not json"))
    }

    @Test fun moneyReadsLikeATraveller() {
        assertEquals("0 سنت", money(0.0))
        assertEquals("0.04 سنت", money(0.0004))
        assertEquals("12.0 سنت", money(0.12))
        assertEquals("1.50$", money(1.5))
        assertEquals("ولا فلس", dinars(0.0))
        assertEquals("≈ 174 دينار", dinars(0.12))
    }
}
