package com.jaafer12.tarjoman

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MisheardTest {
    @Test fun englishLettersForArabicSpeech() = assertTrue(LiveInterpreter.misheard("Dash may be my heart."))
    @Test fun germanLetters() = assertTrue(LiveInterpreter.misheard("Chemie und auch noch in diese"))
    @Test fun arabicIsFine() = assertFalse(LiveInterpreter.misheard("باص المطار وين يوقف؟"))
    @Test fun persianLettersAreFine() = assertFalse(LiveInterpreter.misheard("تاکسی دلیپینا، طریق مو هیک"))
    @Test fun aFewEnglishWordsAreFine() = assertFalse(LiveInterpreter.misheard("Aco Wi-Fi شنو الباسورد؟"))
    @Test fun emptyIsNotMisheard() = assertFalse(LiveInterpreter.misheard(""))
}
