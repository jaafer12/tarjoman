package com.jaafer12.tarjoman

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NameSuggestTest {
    @Test fun offersNamesThatStartTheSame() = assertTrue("عصام" in NameSuggest.suggest("عص"))
    @Test fun oneLetterIsTooLittle() = assertEquals(emptyList<String>(), NameSuggest.suggest("ع"))
    @Test fun onlyTheNameBeingTyped() = assertTrue("ضرغام" in NameSuggest.suggest("جعفر\nفندق الكوثر، ضر"))
    @Test fun spellingOfAlefDoesNotMatter() = assertTrue("أحمد" in NameSuggest.suggest("احم"))
    @Test fun abuAndUmm() {
        assertTrue("أبو عصام" in NameSuggest.suggest("ابو عص"))
        assertTrue("أم زينب" in NameSuggest.suggest("ام زين"))
    }
    @Test fun notANameAlreadyInTheList() = assertTrue("عصام" !in NameSuggest.suggest("عصام\nعص"))
    @Test fun notWhenTheWholeNameIsTyped() = assertTrue("عصام" !in NameSuggest.suggest("عصام"))
    @Test fun atMostSix() = assertTrue(NameSuggest.suggest("عب").size <= 6)
    @Test fun nothingAfterASeparator() = assertEquals(emptyList<String>(), NameSuggest.suggest("عصام\n"))

    @Test fun acceptReplacesWhatIsTyped() {
        assertEquals("عصام\n", NameSuggest.accept("عص", "عصام"))
        assertEquals("جعفر\nعصام\n", NameSuggest.accept("جعفر\nعص", "عصام"))
        assertEquals("جعفر، عصام\n", NameSuggest.accept("جعفر،عص", "عصام"))
    }
}
