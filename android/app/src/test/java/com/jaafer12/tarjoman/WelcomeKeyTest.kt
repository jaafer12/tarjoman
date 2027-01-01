package com.jaafer12.tarjoman

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What the welcome takes from the clipboard as a Gemini key. The keys here are made up. */
class WelcomeKeyTest {
    private val old = "AIza" + "x".repeat(35)
    private val new = "AQ." + "Ab1_-".repeat(10)

    @Test fun takesBothKindsOfKey() {
        assertEquals(old, WelcomeCenter.keyIn(old))
        assertEquals(new, WelcomeCenter.keyIn(new))
    }

    @Test fun ignoresWhatSurroundsTheKey() {
        assertEquals(old, WelcomeCenter.keyIn("\u200F $old\n"))
        assertEquals(new, WelcomeCenter.keyIn("المفتاح: $new"))
        assertEquals(old, WelcomeCenter.keyIn(old.take(10) + "\u200B" + old.drop(10)))
    }

    @Test fun refusesAnythingElse() {
        listOf(null, "", "  ", "بيش هذا؟", "https://aistudio.google.com/apikey-and-a-long-path", "AIza123", "a sentence that is long enough but has spaces").forEach { assertNull(it, WelcomeCenter.keyIn(it)) }
    }
}
