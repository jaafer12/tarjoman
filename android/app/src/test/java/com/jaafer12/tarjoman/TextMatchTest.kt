package com.jaafer12.tarjoman

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TextMatchTest {
    private fun hit(text: String, q: String) = TextMatch.find(text, TextMatch.query(q))?.let { text.substring(it.first, it.last + 1) }

    @Test fun plainWord() = assertEquals("فندق", hit("وين الفندق القريب؟", "فندق"))

    @Test fun lettersFoldedBothWays() {
        assertEquals("هتلی", hit("این هتلی که گفتید", "هتلي")) // ی typed as ي
        assertEquals("كربلا", hit("نروح كربلاء باچر", "کربلا")) // ک typed, hamza at the end left out
        assertEquals("إيران", hit("أول مرة بإيران", "ايران"))
        assertEquals("الغرفة", hit("شكد الغرفة؟", "الغرفه"))
    }

    @Test fun marksAndHalfSpaceIgnored() {
        assertEquals("مَدْرَسَة", hit("هاي مَدْرَسَة", "مدرسة"))
        assertEquals("می‌خوام", hit("من می‌خوام برم", "میخوام"))
    }

    @Test fun spacesLoose() = assertEquals("صد  هزار", hit("میشه صد  هزار تومن", "صد هزار"))

    @Test fun missingAndEmpty() {
        assertNull(hit("شكد الكروة؟", "فندق"))
        assertNull(hit("شكد الكروة؟", "  "))
    }

    @Test fun snippetCutsLongText() {
        val t = "اليوم الصبح رحنا للسوق واشترينا هدايا وبعدين رجعنا للفندق وتعشينا هناك ونمنا بدري لأن باچر عدنا زيارة"
        val r = TextMatch.find(t, TextMatch.query("للفندق"))!!
        val (piece, at) = TextMatch.snippet(t, r)
        assertEquals("للفندق", piece.substring(at.first, at.last + 1))
        assert(piece.length < t.length && piece.startsWith("…"))
    }

    @Test fun snippetKeepsShortText() {
        val t = "وين الفندق؟"
        val r = TextMatch.find(t, TextMatch.query("فندق"))!!
        assertEquals(t to r, TextMatch.snippet(t, r))
    }
}
