package com.jaafer12.tarjoman

import java.util.Locale

/**
 * Amounts of money in Persian ("صد و پنجاه هزار تومن", "۲ میلیون ریال", "150,000"), read as numbers so the
 * traveller sees the figure itself and whether it is toman or rial: the thing visitors get wrong most.
 */
object PersianMoney {
    enum class Unit { TOMAN, RIAL, NONE }
    data class Amount(val value: Long, val unit: Unit)

    private val SMALL = mapOf(
        "یک" to 1, "یه" to 1, "دو" to 2, "سه" to 3, "چهار" to 4, "چار" to 4, "پنج" to 5, "شش" to 6, "شیش" to 6,
        "هفت" to 7, "هشت" to 8, "نه" to 9, "ده" to 10, "یازده" to 11, "دوازده" to 12, "سیزده" to 13, "چهارده" to 14,
        "چارده" to 14, "پانزده" to 15, "پونزده" to 15, "شانزده" to 16, "شونزده" to 16, "هفده" to 17, "هیفده" to 17,
        "هجده" to 18, "هیجده" to 18, "نوزده" to 19, "بیست" to 20, "سی" to 30, "چهل" to 40, "پنجاه" to 50, "شصت" to 60,
        "هفتاد" to 70, "هشتاد" to 80, "نود" to 90, "صد" to 100, "یکصد" to 100, "دویست" to 200, "سیصد" to 300,
        "چهارصد" to 400, "چارصد" to 400, "پانصد" to 500, "پونصد" to 500, "ششصد" to 600, "شیشصد" to 600,
        "هفتصد" to 700, "هشتصد" to 800, "نهصد" to 900,
    )
    private val BIG = mapOf("هزار" to 1_000L, "میلیون" to 1_000_000L, "ملیون" to 1_000_000L, "میلیارد" to 1_000_000_000L)

    /** Digits with thousands separators, a decimal ("1.5 میلیون"), plain digits, or a word. */
    private val TOKEN = Regex("""\d{1,3}(?:[,٬]\d{3})+|\d+[.٫/]\d{1,2}(?!\d)|\d+|[^\s\d,٬،؟?!.:؛;()«»"'\-]+""")

    private fun clean(text: String) = buildString {
        for (ch in text) append(
            when (ch) {
                in '۰'..'۹' -> '0' + (ch - '۰')
                in '٠'..'٩' -> '0' + (ch - '٠')
                'ي', 'ى' -> 'ی'
                'ك' -> 'ک'
                '‌', '‏', '‎' -> ' '
                in 'ً'..'ْ' -> null // vowel marks
                else -> ch
            } ?: continue,
        )
    }

    private fun unitOf(t: String) = when {
        t.startsWith("تومن") || t.startsWith("تومان") -> Unit.TOMAN
        t.startsWith("ریال") -> Unit.RIAL
        else -> Unit.NONE
    }

    /** A number token's value, or null. "صدو" (spoken "صدُ پنجاه") counts as صد. */
    private fun value(t: String): Double? {
        if (t[0].isDigit()) return t.replace(",", "").replace("٬", "").replace('٫', '.').replace('/', '.').toDoubleOrNull()
        BIG[t]?.let { return it.toDouble() }
        SMALL[t]?.let { return it.toDouble() }
        if (t.length > 2 && t.endsWith("و")) SMALL[t.dropLast(1)]?.let { return it.toDouble() }
        if (t.length > 2 && t.startsWith("و")) return value(t.drop(1)) // "وپنجاه"
        return null
    }

    fun find(text: String): List<Amount> {
        val tokens = TOKEN.findAll(clean(text)).map { it.value }.toList()
        val out = mutableListOf<Amount>()
        var i = 0
        while (i < tokens.size) {
            if (value(tokens[i]) == null) { i++; continue }
            var total = 0.0
            var cur = 0.0
            var j = i
            var phone = false
            while (j < tokens.size) {
                val t = tokens[j]
                val v = value(t)
                if (v != null) {
                    val big = BIG[t.removePrefix("و")]
                    if (big != null) { total += (if (cur == 0.0) 1.0 else cur) * big; cur = 0.0 }
                    else {
                        // "پنج شش هزار" is a range, not 11: a small number only adds to a round one (صد + پنجاه, بیست + پنج)
                        if (cur != 0.0 && cur % place(v) != 0.0) break
                        if (t[0] == '0' && t.length >= 7) phone = true
                        cur += v
                    }
                    j++
                } else if (t == "و" && j > i && j + 1 < tokens.size && value(tokens[j + 1]) != null) j++
                else break
            }
            val unit = tokens.getOrNull(j)?.let(::unitOf) ?: Unit.NONE
            if (unit != Unit.NONE) j++
            val amount = Math.round(total + cur)
            // small numbers with no currency are times, counts, rooms; long digit strings starting with 0 are phone numbers
            if (!phone && amount > 0 && (unit != Unit.NONE || amount >= 1000)) out += Amount(amount, unit)
            i = maxOf(j, i + 1)
        }
        return out.distinct()
    }

    /** 10 for 1..9, 100 for 10..99, 1000 for 100..999: the place a number fills in a bigger one. */
    private fun place(v: Double): Double { var p = 10.0; while (v >= p) p *= 10; return p }

    private fun fmt(v: Long) = String.format(Locale.US, "%,d", v)

    /** "150 ألف", "2.5 مليون": how an Iraqi says the figure. */
    fun arabic(v: Long): String = when {
        v >= 1_000_000_000 -> short(v / 1e9) + " مليار"
        v >= 1_000_000 -> short(v / 1e6) + " مليون"
        v >= 1_000 -> short(v / 1e3) + " ألف"
        else -> v.toString()
    }

    private fun short(d: Double): String {
        val r = Math.round(d * 100) / 100.0
        return if (r == Math.floor(r)) r.toLong().toString() else r.toString().trimEnd('0')
    }

    /** The amount in toman, as it is most likely meant: rials are a tenth, small "تومن" amounts are thousands in speech. */
    fun toman(a: Amount): Long = when (a.unit) {
        Unit.TOMAN -> if (a.value < 1000) a.value * 1000 else a.value
        Unit.RIAL -> a.value / 10
        Unit.NONE -> a.value
    }

    /** " ≈ 9,500 دينار" at the traveller's own exchange rate (toman for one dinar), or "" with no rate set. */
    fun dinar(a: Amount, tomanPerDinar: Double?): String {
        if (tomanPerDinar == null || tomanPerDinar <= 0) return ""
        val d = toman(a) / tomanPerDinar
        val r = when { d >= 10_000 -> Math.round(d / 250) * 250L; d >= 1_000 -> Math.round(d / 50) * 50L; else -> Math.round(d) }
        return " ≈ ${fmt(r)} دينار"
    }

    /** One line for the chip under a message. A toman is 10 rials; small "تومن" amounts are thousands in speech. */
    fun describe(a: Amount, tomanPerDinar: Double? = null): String {
        val v = a.value
        val d = dinar(a, tomanPerDinar)
        return when (a.unit) {
            Unit.TOMAN ->
                if (v < 1000) "${fmt(v)} تومان · بالحچي يقصدون غالباً ${fmt(v * 1000)} تومان (${arabic(v * 1000)})$d"
                else "${fmt(v)} تومان (${arabic(v)}) = ${fmt(v * 10)} ريال$d"
            Unit.RIAL -> "${fmt(v)} ريال = ${fmt(v / 10)} تومان (${arabic(v / 10)})$d"
            Unit.NONE -> "${fmt(v)} (${arabic(v)}) · إذا تومان = ${fmt(v * 10)} ريال" + (if (d.isEmpty()) "" else " ·$d")
        }
    }

    /** The figure in Persian digits with its unit ("۲٬۰۰۰٬۰۰۰ تومان"), big on screen for the seller to say yes to. */
    fun persian(a: Amount): String {
        val digits = fmt(a.value).map { if (it in '0'..'9') '۰' + (it - '0') else if (it == ',') '٬' else it }.joinToString("")
        return digits + when (a.unit) { Unit.TOMAN -> " تومان"; Unit.RIAL -> " ریال"; Unit.NONE -> "" }
    }

    // ---------- the same amounts in the Arabic translation, to catch a figure the translation got wrong ----------

    private val AR_SMALL = mapOf(
        "واحد" to 1, "اثنين" to 2, "ثنين" to 2, "اثنان" to 2, "ثلاث" to 3, "ثلاثة" to 3, "ثلاثه" to 3, "اربع" to 4, "اربعة" to 4, "اربعه" to 4,
        "خمس" to 5, "خمسة" to 5, "خمسه" to 5, "ست" to 6, "ستة" to 6, "سته" to 6, "سبع" to 7, "سبعة" to 7, "سبعه" to 7,
        "ثمان" to 8, "ثمانية" to 8, "ثمانيه" to 8, "ثمن" to 8, "تسع" to 9, "تسعة" to 9, "تسعه" to 9, "عشر" to 10, "عشرة" to 10, "عشره" to 10,
        "عشرين" to 20, "ثلاثين" to 30, "اربعين" to 40, "خمسين" to 50, "ستين" to 60, "سبعين" to 70, "ثمانين" to 80, "تسعين" to 90,
        "مية" to 100, "ميه" to 100, "مئة" to 100, "مائة" to 100, "ميت" to 100, "ميتين" to 200, "مئتين" to 200, "مئتان" to 200,
        "ثلاثمية" to 300, "ثلاثمئة" to 300, "اربعمية" to 400, "اربعمئة" to 400, "خمسمية" to 500, "خمسمئة" to 500,
        "ستمية" to 600, "ستمئة" to 600, "سبعمية" to 700, "سبعمئة" to 700, "ثمنمية" to 800, "ثمانمئة" to 800, "تسعمية" to 900, "تسعمئة" to 900,
    )
    private val AR_BIG = mapOf(
        "الف" to 1_000L, "آلاف" to 1_000L, "الاف" to 1_000L, "مليون" to 1_000_000L, "ملايين" to 1_000_000L, "مليار" to 1_000_000_000L,
    )
    private val AR_DUAL = mapOf("الفين" to 2_000L, "مليونين" to 2_000_000L, "مليارين" to 2_000_000_000L)

    private fun arWord(t: String): String {
        // clean() wrote Persian ی and ک; the Arabic words here use ي and ك
        var w = t.replace('ی', 'ي').replace('ک', 'ك').replace('أ', 'ا').replace('إ', 'ا').replace('ى', 'ي').replace('ـ', ' ').trim()
        if (w.startsWith("و") && w.length > 2 && (AR_SMALL.containsKey(w.drop(1)) || AR_BIG.containsKey(w.drop(1)) || AR_DUAL.containsKey(w.drop(1)) || w[1].isDigit())) w = w.drop(1)
        if (w.startsWith("ب") && w.length > 3 && w[1].isDigit()) w = w.drop(1) // "ب200"
        return w
    }

    /** Amounts of money in Arabic text ("200 مليون", "مليونين تومان", "خمسة وعشرين ألف"), in their own units. */
    fun findArabic(text: String): List<Long> {
        val tokens = TOKEN.findAll(clean(text)).map { arWord(it.value) }.filter { it.isNotEmpty() }.toList()
        val out = mutableListOf<Long>()
        var i = 0
        fun num(t: String): Double? = when {
            t[0].isDigit() -> t.replace(",", "").replace("٬", "").replace('٫', '.').replace('/', '.').toDoubleOrNull()
            else -> AR_SMALL[t]?.toDouble()
        }
        while (i < tokens.size) {
            val t0 = tokens[i]
            if (num(t0) == null && AR_BIG[t0] == null && AR_DUAL[t0] == null && t0 != "نص" && t0 != "نصف") { i++; continue }
            var total = 0.0
            var cur = 0.0
            var half = false
            var j = i
            while (j < tokens.size) {
                val t = tokens[j]
                val big = AR_BIG[t]
                val dual = AR_DUAL[t]
                val v = num(t)
                when {
                    dual != null -> { total += (if (cur == 0.0) 1.0 else cur) * dual; cur = 0.0 }
                    big != null -> { total += (if (half) 0.5 else if (cur == 0.0) 1.0 else cur) * big; cur = 0.0; half = false }
                    t == "نص" || t == "نصف" -> half = true
                    v != null -> {
                        // "خمسة وعشرين": Arabic says the units before the tens
                        val unitsThenTens = cur in 1.0..9.0 && v in 20.0..90.0 && v % 10 == 0.0
                        if (cur != 0.0 && !unitsThenTens && cur % place(v) != 0.0) break
                        cur += v
                    }
                    t == "و" && j > i -> {}
                    else -> break
                }
                j++
            }
            val currency = tokens.getOrNull(j)?.let { it.startsWith("تومان") || it.startsWith("تومن") || it.startsWith("ريال") || it.startsWith("ریال") || it.startsWith("دينار") } == true
            val amount = Math.round(total + cur)
            if (amount > 0 && (currency || amount >= 1000)) out += amount
            i = maxOf(j, i + 1)
        }
        return out.distinct()
    }

    /**
     * A price the translation got wrong: what the Iranian said ([persian]) next to the figure the Arabic translation shows,
     * or null when they agree (also as toman ↔ rial, or "50 تومن" meaning 50 thousand) or the translation has no figure.
     */
    fun mismatch(persian: String, arabic: String): Pair<Amount, Long>? {
        val said = find(persian)
        val shown = findArabic(arabic)
        if (said.isEmpty() || shown.isEmpty()) return null
        val fits = said.any { a -> val v = a.value; shown.any { it == v || it == v * 10 || it * 10 == v || it == v * 1000 } }
        return if (fits) null else said[0] to shown[0]
    }
}
