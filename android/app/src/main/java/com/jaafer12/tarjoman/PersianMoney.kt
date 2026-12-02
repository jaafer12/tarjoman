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

    /** One line for the chip under a message. A toman is 10 rials; small "تومن" amounts are thousands in speech. */
    fun describe(a: Amount): String {
        val v = a.value
        return when (a.unit) {
            Unit.TOMAN ->
                if (v < 1000) "${fmt(v)} تومان · بالحچي يقصدون غالباً ${fmt(v * 1000)} تومان (${arabic(v * 1000)})"
                else "${fmt(v)} تومان (${arabic(v)}) = ${fmt(v * 10)} ريال"
            Unit.RIAL -> "${fmt(v)} ريال = ${fmt(v / 10)} تومان (${arabic(v / 10)})"
            Unit.NONE -> "${fmt(v)} (${arabic(v)}) · إذا تومان = ${fmt(v * 10)} ريال"
        }
    }
}
