package com.jaafer12.tarjoman

import com.jaafer12.tarjoman.PersianMoney.Amount
import com.jaafer12.tarjoman.PersianMoney.Unit.NONE
import com.jaafer12.tarjoman.PersianMoney.Unit.RIAL
import com.jaafer12.tarjoman.PersianMoney.Unit.TOMAN
import org.junit.Assert.assertEquals
import org.junit.Test

class PersianMoneyTest {
    private fun f(s: String) = PersianMoney.find(s)

    @Test fun wordsWithToman() = assertEquals(listOf(Amount(100_000, TOMAN)), f("صد هزار تومن میشه"))
    @Test fun joinedWithVa() = assertEquals(listOf(Amount(150_000, TOMAN)), f("صد و پنجاه هزار تومان"))
    @Test fun spokenVa() = assertEquals(listOf(Amount(150_000, TOMAN)), f("صدو پنجاه هزار تومن"))
    @Test fun millionsAndThousands() = assertEquals(listOf(Amount(2_500_000, RIAL)), f("دو میلیون و پونصد هزار ریال"))
    @Test fun persianDigits() = assertEquals(listOf(Amount(150_000, TOMAN)), f("قیمتش ۱۵۰٬۰۰۰ تومانه"))
    @Test fun digitsWithWord() = assertEquals(listOf(Amount(1_500_000, NONE)), f("1.5 میلیون"))
    @Test fun aThousandAlone() = assertEquals(listOf(Amount(1_000, TOMAN)), f("هزار تومن"))
    @Test fun smallTomanIsKept() = assertEquals(listOf(Amount(50, TOMAN)), f("پنجاه تومن"))
    @Test fun noMoneyNoChip() = assertEquals(emptyList<Amount>(), f("ساعت پنج میام، نه دیگه، سه نفریم"))
    @Test fun phoneNumberIsNotMoney() = assertEquals(emptyList<Amount>(), f("شمارم ۰۹۱۲۳۴۵۶۷۸۹"))
    @Test fun ninetyNine() = assertEquals(listOf(Amount(99_000, TOMAN)), f("نود و نه هزار تومن"))
    @Test fun arabicLettersToo() = assertEquals(listOf(Amount(200_000, TOMAN)), f("دويست هزار تومن"))
    @Test fun twoPrices() = assertEquals(listOf(Amount(80_000, TOMAN), Amount(120_000, TOMAN)), f("اولی هشتاد هزار تومن، دومی صد و بیست هزار تومن"))

    @Test fun describeToman() = assertEquals("150,000 تومان (150 ألف) = 1,500,000 ريال", PersianMoney.describe(Amount(150_000, TOMAN)))
    @Test fun describeSpokenToman() = assertEquals("50 تومان · بالحچي يقصدون غالباً 50,000 تومان (50 ألف)", PersianMoney.describe(Amount(50, TOMAN)))
    @Test fun describeRial() = assertEquals("2,500,000 ريال = 250,000 تومان (250 ألف)", PersianMoney.describe(Amount(2_500_000, RIAL)))
    @Test fun arabicMillions() = assertEquals("2.5 مليون", PersianMoney.arabic(2_500_000))

    @Test fun dinarAtRate() = assertEquals(" ≈ 2,000 دينار", PersianMoney.dinar(Amount(100_000, TOMAN), 50.0))
    @Test fun dinarFromRial() = assertEquals(" ≈ 2,000 دينار", PersianMoney.dinar(Amount(1_000_000, RIAL), 50.0))
    @Test fun noRateNoDinar() = assertEquals("", PersianMoney.dinar(Amount(100_000, TOMAN), null))
    @Test fun describeWithDinar() = assertEquals("150,000 تومان (150 ألف) = 1,500,000 ريال ≈ 3,000 دينار", PersianMoney.describe(Amount(150_000, TOMAN), 50.0))
    @Test fun persianDigitsForTheSeller() = assertEquals("۲٬۰۰۰٬۰۰۰ تومان", PersianMoney.persian(Amount(2_000_000, TOMAN)))

    private fun ar(s: String) = PersianMoney.findArabic(s)
    @Test fun arabicDigitsAndWord() = assertEquals(listOf(200_000_000L), ar("السعر 200 مليون تومان"))
    @Test fun arabicDual() = assertEquals(listOf(2_000_000L), ar("مليونين تومان"))
    @Test fun arabicUnitsBeforeTens() = assertEquals(listOf(25_000L), ar("خمسة وعشرين ألف"))
    @Test fun arabicHundredFifty() = assertEquals(listOf(150_000L), ar("مية وخمسين ألف تومان"))
    @Test fun arabicHalfMillion() = assertEquals(listOf(500_000L), ar("نص مليون"))
    @Test fun arabicRoomIsNotMoney() = assertEquals(emptyList<Long>(), ar("غرفة 3 بالطابق الثاني"))

    @Test fun wrongFigureIsCaught() = assertEquals(Amount(2_000_000, TOMAN) to 200_000_000L, PersianMoney.mismatch("دو میلیون تومن", "200 مليون تومان"))
    @Test fun rightFigurePasses() = assertEquals(null, PersianMoney.mismatch("دو میلیون تومن", "2 مليون تومان"))
    @Test fun wordsInTranslationPass() = assertEquals(null, PersianMoney.mismatch("صد و پنجاه هزار تومان", "مية وخمسين ألف تومان"))
    @Test fun rialToTomanPasses() = assertEquals(null, PersianMoney.mismatch("دو میلیون ریال", "200 ألف تومان"))
    @Test fun spokenTomanPasses() = assertEquals(null, PersianMoney.mismatch("پنجاه تومن", "50 ألف تومان"))
    @Test fun noFigureInTranslationIsNoAlarm() = assertEquals(null, PersianMoney.mismatch("صد هزار تومن", "السعر مناسب"))
}
