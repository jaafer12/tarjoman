package com.jaafer12.tarjoman

/**
 * Turns everyday Iraqi words into standard Arabic before the plain translators (Google, MyMemory, the
 * on-phone pack), which know only standard Arabic: without it "شكرا هواية" became "ممنون سرگرمی"
 * (هواية = hobby in standard Arabic, "a lot" in Iraqi). Gemini gets the Iraqi words as they are.
 * Word by word only: a word that is not in the list is left alone.
 */
object IraqiStandard {
    /** Several words that mean one thing: matched before single words. */
    private val PHRASES = listOf(
        "عاشت ايدك" to "شكراً لك", "الله يخليك" to "من فضلك", "ما يصير" to "لا يجوز", "ما اگدر" to "لا أستطيع",
        "على كيفك" to "على مهلك", "اكو مجال" to "هل يمكن", "ماي حار" to "ماء ساخن",
        // checked on Google: بطل alone became "hero" (قهرمان), and نزّل شوية "bring it down" instead of a discount
        "بطل ماي" to "قنينة ماء", "نزل شوية" to "خفّض السعر قليلاً", "نزل شويه" to "خفّض السعر قليلاً",
        // from the translation eval: الحساب became "account", خفر "guard", عيد "Eid", على طول was dropped
        "اريد الحساب" to "أريد الفاتورة", "صيدلية خفر" to "صيدلية مناوبة ليلية", "عيد مرة ثانية" to "أعد مرة ثانية",
        "على طول" to "إلى الأمام مباشرة", "شنو رمزه" to "ما هي كلمة السر",
    )

    private val WORDS: Map<String, String> = mapOf(
        // questions
        "شكد" to "كم", "اشكد" to "كم", "شگد" to "كم", "بيش" to "بكم", "شلون" to "كيف", "شوكت" to "متى", "وين" to "أين",
        "شنو" to "ماذا", "شني" to "ماذا", "منو" to "من", "ليش" to "لماذا", "منين" to "من أين", "شكو" to "ما الأمر",
        "شسوي" to "ماذا أفعل", "شبيك" to "ما بك",
        // there is, now, time
        "اكو" to "يوجد", "ماكو" to "لا يوجد", "هسه" to "الآن", "هسة" to "الآن", "هسا" to "الآن", "باچر" to "غداً", "باكر" to "غداً",
        "البارحة" to "أمس", "الصبح" to "الصباح", "بعدين" to "لاحقاً", "عگب" to "بعد", "گبل" to "قبل", "دگيگة" to "دقيقة",
        // amounts and manner
        "هواية" to "كثيراً", "هوايه" to "كثيراً", "شوية" to "قليلاً", "شويه" to "قليلاً", "كلش" to "جداً", "مو" to "ليس",
        "بلكي" to "ربما", "لعد" to "إذن", "هيچ" to "هكذا", "هيچي" to "هكذا", "زين" to "جيد", "خوش" to "جيد", "صدگ" to "حقاً",
        "بالعجل" to "بسرعة", "يمعود" to "يا أخي", "اي" to "نعم", // يا رجل came out "آدم"; يا أخي gives "داداش"
        // people and pointing
        "آني" to "أنا", "اني" to "أنا", "احنا" to "نحن", "انتو" to "أنتم", "همه" to "هم", "هاي" to "هذه", "ذيج" to "تلك",
        "هنانة" to "هنا", "عدنا" to "عندنا", "عدي" to "عندي", "يم" to "بجانب", "گدام" to "أمام", "ورا" to "وراء", "جوه" to "تحت", "فوگ" to "فوق",
        // doing
        "انطيني" to "أعطني", "اگدر" to "أستطيع", "تگدر" to "تستطيع", "نگدر" to "نستطيع", "اروح" to "أذهب", "تروح" to "تذهب",
        "يروح" to "يذهب", "نروح" to "نذهب", "اجي" to "آتي", "اگول" to "أقول", "گال" to "قال", "گلت" to "قلت", "ديگول" to "يقول",
        "اسوي" to "أفعل", "يسوي" to "يفعل", "احچي" to "أتكلم", "تحچي" to "تتكلم", "يحچي" to "يتكلم", "نحچي" to "نتكلم", "حچي" to "كلام",
        "اباوع" to "أنظر", "لگيت" to "وجدت", "ضيعت" to "أضعت", "دز" to "أرسل", "نزلني" to "أنزلني", "وصلني" to "أوصلني",
        "وگف" to "قف", "استنى" to "انتظر", "خلي" to "دع", "شيل" to "احمل", "حط" to "ضع", "يصير" to "ممكن", "افتهم" to "أفهم",
        "فتهمت" to "فهمت", "ادور" to "أبحث عن", "يوجعني" to "يؤلمني", "تعبان" to "متعب",
        // describing
        "شين" to "سيء", "چبير" to "كبير", "زغير" to "صغير", "وصخ" to "متسخ",
        // things, food, money, health
        "ماي" to "ماء", "چاي" to "شاي", "گهوة" to "قهوة", "صمون" to "خبز", "تمن" to "أرز", "مرگ" to "مرق", "ريوگ" to "فطور",
        "كروة" to "أجرة", "خردة" to "فكة", "جنطة" to "حقيبة", "مرافق" to "حمام", "صخونة" to "حمى", "صخونته" to "حرارته",
        "گحة" to "سعال", "طرش" to "تقيؤ", "مبردة" to "مكيف", "سبلت" to "مكيف", "خاولي" to "منشفة", "دربونة" to "زقاق",
        "مشكور" to "شكراً",
    )

    /** For matching only: no vowel marks, one alef, ي for ى (the result keeps the matched list's spelling). */
    private fun key(w: String) = w.replace(Regex("[\\u064B-\\u0652\\u0640]"), "")
        .replace('أ', 'ا').replace('إ', 'ا').replace('ى', 'ي')

    private val wordsByKey = WORDS.mapKeys { key(it.key) }
    private val phrasesByKey = PHRASES.map { key(it.first).split(' ') to it.second }

    private val TOKEN = Regex("[\\p{L}\\u064B-\\u0652\\u0640]+|[^\\p{L}\\u064B-\\u0652\\u0640]+")

    fun convert(text: String): String {
        val parts = TOKEN.findAll(text).map { it.value }.toList()
        val out = StringBuilder()
        var i = 0
        while (i < parts.size) {
            val p = parts[i]
            if (!p[0].isLetter()) { out.append(p); i++; continue }
            // a phrase: its words with single spaces between them
            val hit = phrasesByKey.firstOrNull { (ws, _) ->
                ws.indices.all { k -> val j = i + 2 * k; j < parts.size && key(parts[j]) == ws[k] && (k == 0 || parts[j - 1] == " ") }
            }
            if (hit != null) { out.append(hit.second); i += 2 * hit.first.size - 1; continue }
            out.append(word(p)); i++
        }
        return out.toString()
    }

    private val ARTICLES = listOf("وال", "بال", "لل", "ال")

    /** Iraqi only as written without hamza: أي (which) and أني / إني (that I) are standard words. */
    private val NO_HAMZA_ONLY = setOf("اي", "اني")

    private fun word(w: String): String {
        val k = key(w)
        if (k in NO_HAMZA_ONLY && w.replace(Regex("[\\u064B-\\u0652]"), "") != k) return w
        wordsByKey[k]?.let { return it }
        // "and …": وشكد، وهسه
        if (k.length > 2 && k[0] == 'و') wordsByKey[k.substring(1)]?.let { return "و$it" }
        // "the / with the / for the …": المبردة, بالجنطة (the eval caught المبردة left alone, then "fridge")
        for (p in ARTICLES) if (k.length > p.length + 2 && k.startsWith(p)) { // short rests (اليم = the sea) stay
            val v = wordsByKey[k.substring(p.length)] ?: continue
            if (' ' !in v && !v.startsWith("ال")) return p + v // one-word nouns only: المكيف, الحمى, بالماء
        }
        // Iraqi letters the standard translators do not know: گ is ق (گاعد → قاعد), چ is ك (چنت → كنت)
        return if ('گ' in w || 'چ' in w) w.replace('گ', 'ق').replace('چ', 'ك') else w
    }
}
