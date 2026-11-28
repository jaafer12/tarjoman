package com.jaafer12.tarjoman

import org.junit.Assert.assertEquals
import org.junit.Test

class IraqiTest {
    private fun fix(heard: String, fixed: String) = Iraqi.corrections(heard, fixed)

    @Test fun oneMisHeardWord() =
        assertEquals(listOf("جنت" to "جنطتي"), fix("وين جنت؟", "وين جنطتي؟"))

    @Test fun iraqiSpelling() =
        assertEquals(listOf("قاعد" to "گاعد"), fix("انا قاعد بالفندق", "انا گاعد بالفندق"))

    @Test fun twoWords() =
        assertEquals(listOf("شقد" to "شكد", "الكروه" to "الكروة"), fix("شقد الكروه للحرم", "شكد الكروة للحرم"))

    @Test fun punctuationAndVowelsAreNotFixes() =
        assertEquals(emptyList<Pair<String, String>>(), fix("شكد السعر؟", "شكد السِّعر"))

    @Test fun differentWordIsNotAMisHearing() =
        assertEquals(emptyList<Pair<String, String>>(), fix("اريد ماي بارد", "اريد چاي بارد حار"))

    @Test fun replacedWordThatSoundsDifferent() =
        assertEquals(emptyList<Pair<String, String>>(), fix("اريد ماي بارد", "اريد عصير بارد"))

    @Test fun newSentenceTeachesNothing() =
        assertEquals(emptyList<Pair<String, String>>(), fix("وين الفندق", "شكد سعر الغرفة لليلتين"))

    @Test fun addedWordTeachesNothing() =
        assertEquals(emptyList<Pair<String, String>>(), fix("وين الفندق", "وين الفندق بالضبط"))

    @Test fun parseAndFormat() {
        val list = Iraqi.parse("گاعد\nجنت = جنطة\n\n  ")
        assertEquals(listOf("" to "گاعد", "جنت" to "جنطة"), list)
        assertEquals("گاعد\nجنت = جنطة", Iraqi.format(list))
    }

    @Test fun promptText() {
        Iraqi.mine = listOf("" to "گاعد", "جنت" to "جنطة")
        assertEquals(
            "\nWords this traveller uses (earlier they were mis-heard; write and understand them like this): گاعد، جنطة (not جنت).",
            Iraqi.mineText(),
        )
        Iraqi.mine = emptyList()
    }
}
