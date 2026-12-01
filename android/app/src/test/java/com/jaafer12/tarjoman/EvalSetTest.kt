package com.jaafer12.tarjoman

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Runs every time (no network): the sentence file stays readable and the checks mean what they say. */
class EvalSetTest {
    @Test fun setLoadsAndCoversBothDirections() {
        val cases = EvalSet.load()
        assertTrue("at least 50 sentences", cases.size >= 50)
        assertTrue(cases.any { it.from == Lang.AR } && cases.any { it.from == Lang.FA })
        assertEquals("no sentence twice", cases.size, cases.map { it.from to it.text }.toSet().size)
    }

    @Test fun anyWordOfAGroupIsEnough() {
        val c = EvalSet.Case(1, Lang.AR, "شكد كروة التكسي للحرم؟", listOf(listOf("کرایه", "چقدر"), listOf("حرم")), emptyList())
        assertTrue(c.problems("کرایه تاکسی تا حرم چنده؟").isEmpty())
        assertEquals(listOf("missing: حرم"), c.problems("کرایه چنده؟"))
    }

    @Test fun spellingAndHalfSpacesDoNotMatter() {
        val c = EvalSet.Case(1, Lang.AR, "x", listOf(listOf("نمی‌خوام")), emptyList())
        assertTrue(c.problems("چيزي نميخوام").isEmpty()) // Arabic ي, no half-space
    }

    @Test fun forbiddenWordFails() {
        val c = EvalSet.Case(1, Lang.AR, "شكرا هواية", listOf(listOf("ممنون")), listOf("سرگرمی"))
        assertEquals(listOf("wrong: سرگرمی"), c.problems("ممنون سرگرمی"))
    }
}
