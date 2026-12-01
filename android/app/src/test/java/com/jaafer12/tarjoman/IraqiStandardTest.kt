package com.jaafer12.tarjoman

import org.junit.Assert.assertEquals
import org.junit.Test

class IraqiStandardTest {
    private fun c(s: String) = IraqiStandard.convert(s)

    // The case that went wrong on the emulator: Google made it "ممنون سرگرمی" (hobby).
    @Test fun hawayaIsALot() = assertEquals("شكرا كثيراً", c("شكرا هواية"))

    @Test fun questionsAndTime() {
        assertEquals("كم سعر هذا؟", c("شكد سعر هذا؟"))
        assertEquals("عندي موعد بالمستشفى غداً الصباح", c("عندي موعد بالمستشفى باچر الصبح"))
        assertEquals("يوجد غرفة؟ لا يوجد", c("اكو غرفة؟ ماكو"))
    }

    @Test fun punctuationAndSpacesStay() = assertEquals("أين، الآن!  كيف؟", c("وين، هسه!  شلون؟"))

    @Test fun andPrefix() = assertEquals("وكم الأجرة", c("وشكد الأجرة"))

    @Test fun vowelMarksAndShaddaStillMatch() = assertEquals("أنزلني هنا", c("نزّلني هنا"))

    @Test fun phrases() {
        assertEquals("شكراً لك يا أخي", c("عاشت ايدك يمعود"))
        assertEquals("لا أستطيع أذهب", c("ما اگدر اروح"))
        assertEquals("أعطني قنينة ماء بارد", c("انطيني بطل ماي بارد"))
        assertEquals("غالي جداً، خفّض السعر قليلاً", c("غالي كلش، نزّل شوية"))
    }

    @Test fun withTheArticle() {
        assertEquals("بس المكيف عاطلة", c("بس المبردة عاطلة"))
        assertEquals("اليم", c("اليم")) // the sea, not "next to"
    }

    @Test fun iraqiLettersBecomeStandard() = assertEquals("قاعد بالفندق", c("گاعد بالفندق"))

    @Test fun standardWordsAreLeftAlone() {
        assertEquals("أي شارع؟", c("أي شارع؟")) // which, not Iraqi "yes"
        assertEquals("أريد تكسي للحرم", c("أريد تكسي للحرم"))
        assertEquals("", c(""))
    }
}
