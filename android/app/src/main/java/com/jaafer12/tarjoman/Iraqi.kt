package com.jaafer12.tarjoman

/**
 * What the models are told about Iraqi speech: a word list, example sentences, and the traveller's own
 * words, learned when he fixes a word Gemini heard wrong.
 */
object Iraqi {
    /** Everyday and travel words, with how Iraqis spell what they say (گ for ق, چ for ك). */
    const val WORDS =
        "Iraqi Arabic is written as spoken: گ where Iraqis say g (گال، گاعد، گدام، فوگ), چ where they say ch (چبير، چاي، هيچ، باچر).\n" +
            "Iraqi words: شكد / اشكد = how much / how long, بيش = for how much, شلون = how, اكو / ماكو = there is / there isn't, " +
            "هسه = now, باچر = tomorrow, البارحة = yesterday, شوكت = when, وين = where, شنو / شني = what, ليش = why, منو = who, " +
            "اريد = I want, انطيني = give me, جيب = bring, اكو مجال = is it possible, اگدر = I can, ما اگدر = I can't, " +
            "زين / خوش = good, هواية = a lot, شوية = a little, كلش = very, مو = not, بلكي = maybe / please, لعد = then / so, " +
            "چا = so / then, هيچ / هيچي = like this, خوما = surely not / I hope not, يمعود = come on man, عود = well then, اي = yes, " +
            "دا (before a verb) = am / is doing, راح (before a verb) = will, گاعد = sitting / staying, ديگول = he says, گلت = I said, " +
            "شسوي = what do I do, شبيك = what's wrong, صوچ = fault, على كيفك = slowly, بالعجل = quickly, يم = next to, " +
            "گدام = in front, ورا = behind, جوه = down, فوگ = up, اباوع = I look, جاي = coming, " +
            "كروة = fare (taxi, bus), خردة = small change, ورقة = 100 dollars, دفتر = 10,000 dollars, اصرّف = I change money, " +
            "جنطة = bag / suitcase, ماي = water, چاي = tea, گهوة = coffee, صمون = bread, دوا = medicine, مرافق = toilet, " +
            "كيا = minibus, بانزينخانة = petrol station, شحن = phone charge / top-up, عيوني / حبيبي / حجي / خالة / عمو = friendly address.\n" +
            "People and pointing: آني = I, احنا = we, انتو = you (plural), همه = they, هذا / هاي = this, ذاك / ذيج = that, " +
            "هنا / هنانة = here, هناك = there, منين = from where, شكو = what's up, صدگ = really / true, عدل = right / straight.\n" +
            "Doing: اروح = I go, اجي = I come, اگول = I say, اسوي = I do / make, احچي = I speak, افتهم / فتهمت = I understand / understood, " +
            "ادوّر = I'm looking for, لگيت = I found, ضيّعت = I lost, نسيت = I forgot, دزّ = send, نزّلني = drop me off, وصّلني = take me, " +
            "وگّف = stop, لف / اگلب = turn, انتظر / استنى = wait, خلّي = let / put, شيل = carry / take away, حط = put, يصير / ما يصير = it's OK / not allowed.\n" +
            "Describing: شين = bad, حلو = nice, چبير = big, زغير = small, بارد = cold, حار = hot, نظيف = clean, وصخ = dirty, " +
            "رخيص = cheap, غالي = expensive, تعبان = tired, جوعان = hungry, عطشان = thirsty, نعسان = sleepy, مريض = ill.\n" +
            "Time: الصبح = morning, الظهر = noon, العصر = afternoon, المغرب = sunset, بالليل = at night, اليوم = today, " +
            "بعدين = later, عگب = after, گبل = before, دگيگة = a minute, ساعة = hour.\n" +
            "Places: الحرم / الصحن / الضريح = the shrine, الزيارة = pilgrimage visit, زاير / زوار = pilgrim(s), الكراج = bus / taxi station, " +
            "المطار = airport, السوق = market, الصيدلية = pharmacy, المستشفى = hospital, الجامع = mosque, الصرّاف = money changer, " +
            "الدربونة = alley, الفلكة = roundabout, الشارع = street, الجسر = bridge.\n" +
            "Things: موبايل = phone, شاحنة = charger, شريحة / سيم كارت = SIM card, نت / وايفاي = internet, جواز = passport, " +
            "تذكرة / بطاقة = ticket, مفتاح = key, سبلت / مبردة = air conditioner, بطانية = blanket, خاولي = towel, ماي حار = hot water.\n" +
            "Food: تمن = rice, مرگ = stew, كباب / تكة = grilled meat, دجاج = chicken, لحم = meat, لبن = yoghurt drink, روب = yoghurt, " +
            "شكر = sugar, ملح = salt, عصير = juice, ثلج = ice, ريوگ = breakfast, غدا = lunch, عشا = dinner, الحساب = the bill.\n" +
            "Money: فلوس = money, الباقي = the change due, خصم / تنزيل = discount, دينار / تومان / دولار = currencies.\n" +
            "Hospital and doctor: دكتور / طبيب = doctor, مضمّد / ممرضة = nurse, عيادة = clinic, الطوارئ = emergency, اسعاف = ambulance, " +
            "ردهة = hospital ward, صيدلية خفر = night-duty pharmacy, كشفية = the doctor's fee, موعد = appointment, سرة / دور = queue, " +
            "راچيته / وصفة = prescription, تحليل / تحليل دم = (blood) test, سونار = ultrasound, أشعة / سونة = X-ray, رنين = MRI, عملية = operation.\n" +
            "Medicine: دوا = medicine, حبوب / حباية = pills / a pill, ابرة = injection, مغذي = IV drip, شراب = syrup, مرهم = ointment, " +
            "انسولين = insulin, مسكّن = painkiller, مضاد = antibiotic.\n" +
            "Symptoms: يوجعني = it hurts me (راسي يوجعني = my head hurts), وجع = pain, صخونة / حرارة = fever, نشلة / زكام = cold / flu, " +
            "گحة = cough, التهاب = infection / inflammation, لوز = tonsils, حساسية = allergy, مغص = stomach cramps, اسهال = diarrhoea, " +
            "استفراغ / طرش = vomiting, دوخة = dizziness, ضيجة نفس = short of breath, نزيف = bleeding, جرح = wound, كسر = fracture, " +
            "منفوخ = swollen, حكة = itch, ضرس / وجع ضرس = molar / toothache, ضغط = blood pressure (ضغطي صاعد / نازل = high / low), " +
            "سكر / سكري = diabetes, حامل = pregnant, من شوكت = since when.\n" +
            "Body: راسي = my head, عيوني = my eyes, اذني = my ear, سني = my tooth, رگبتي = my neck, صدري = my chest, گلبي = my heart, " +
            "بطني = my stomach, ظهري = my back, ايدي = my hand / arm, رجلي = my leg / foot, ركبتي = my knee.\n" +
            "Polite words: الله يخليك = please, الله يسلمك = God keep you, تدلل = at your service, عاشت ايدك / مشكور = thank you, " +
            "آسف = sorry, اي والله = yes indeed, لا والله = no really, يابه / يمه = dad / mum (also said to elders)."

    /** Whole sentences, so the models hear the words in use and know what they mean in Persian. */
    const val EXAMPLES =
        "Examples of Iraqi sentences and their Persian:\n" +
            "شكد كروة التكسي للحرم؟ = کرایه تاکسی تا حرم چنده؟\n" +
            "اكو غرفة فارغة لليلتين؟ = برای دو شب اتاق خالی دارید؟\n" +
            "هاي هواية غالية، نزّل شوية = این خیلی گرونه، یه کم تخفیف بدید\n" +
            "وين اگدر اصرّف دولار؟ = کجا میتونم دلار تبدیل کنم؟\n" +
            "انطيني بطل ماي بارد = یه بطری آب سرد بدید\n" +
            "ما اريد شي، بس دا اباوع = چیزی نمی‌خوام، فقط دارم نگاه می‌کنم\n" +
            "شوكت يطلع الباص؟ = اتوبوس کی حرکت می‌کنه؟\n" +
            "المطعم بعيد لو يم الفندق؟ = رستوران دوره یا نزدیک هتله؟\n" +
            "اريد دكتور يحچي عربي، ابني صخونته عالية من البارحة = یه دکتر می‌خوام که عربی بلد باشه، پسرم از دیروز تب بالایی داره\n" +
            "عندي سكر وخلص الانسولين مالتي = دیابت دارم و انسولینم تموم شده\n" +
            "شكد الكشفية؟ = ویزیت چنده؟\n" +
            "وين اكو صيدلية خفر هسه؟ = الان داروخونه شبانه‌روزی کجا هست؟"

    /** The traveller's corrections: what Gemini wrote → what he actually said. */
    @Volatile var mine: List<Pair<String, String>> = emptyList()

    /** Shown to the models with every recording and translation, so they write his words right. */
    fun mineText(): String {
        val m = mine
        if (m.isEmpty()) return ""
        return "\nWords this traveller uses (earlier they were mis-heard; write and understand them like this): " +
            m.joinToString("، ") { (wrong, right) -> if (wrong.isEmpty()) right else "$right (not $wrong)" } + "."
    }

    const val MAX_MINE = 60

    /** One entry per line: "right" or "wrong = right". */
    fun parse(text: String): List<Pair<String, String>> = text.split('\n').mapNotNull { line ->
        val parts = line.split('=', '←', '→').map { it.trim() }.filter { it.isNotEmpty() }
        when (parts.size) {
            0 -> null
            1 -> "" to parts[0]
            else -> parts[0] to parts[1]
        }
    }.distinctBy { it.second + "|" + it.first }.takeLast(MAX_MINE)

    fun format(list: List<Pair<String, String>>) = list.joinToString("\n") { (w, r) -> if (w.isEmpty()) r else "$w = $r" }

    /**
     * The words the user changed after Gemini heard him, when the edit looks like a fix of a mis-heard word:
     * at most 3 short changes, each sounding close to what was heard. A rewritten sentence teaches nothing.
     */
    fun corrections(heard: String, fixed: String): List<Pair<String, String>> {
        val a = words(heard)
        val b = words(fixed)
        if (a.isEmpty() || b.isEmpty() || a == b) return emptyList()
        // Longest common subsequence of words, then the stretches between the shared words are the changes.
        val n = a.size; val m = b.size
        val l = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) for (j in m - 1 downTo 0)
            l[i][j] = if (a[i] == b[j]) l[i + 1][j + 1] + 1 else maxOf(l[i + 1][j], l[i][j + 1])
        val out = mutableListOf<Pair<String, String>>()
        var i = 0; var j = 0
        val wa = mutableListOf<String>(); val wb = mutableListOf<String>()
        fun flush(): Boolean {
            if (wa.isEmpty() && wb.isEmpty()) return true
            // Same number of words: each one was mis-heard on its own (شقد الكروه → شكد الكروة).
            val pairs = if (wa.size == wb.size) wa.zip(wb) else listOf(wa.joinToString(" ") to wb.joinToString(" "))
            val sizes = wa.size to wb.size
            wa.clear(); wb.clear()
            if (sizes.first == 0 || sizes.second == 0) return false // a word added or removed, not a mis-heard one
            if (sizes.first > 2 || sizes.second > 2) return false // a rewritten part of the sentence
            if (!pairs.all { (w, r) -> soundsClose(w, r) }) return false
            out += pairs
            return true
        }
        while (i < n || j < m) {
            if (i < n && j < m && a[i] == b[j]) {
                if (!flush()) return emptyList()
                i++; j++
            } else if (j < m && (i == n || l[i][j + 1] >= l[i + 1][j])) wb += b[j++] else wa += a[i++]
        }
        if (!flush()) return emptyList()
        return if (out.size in 1..3) out else emptyList()
    }

    /** Mis-heard words sound like the right one: close in letters once ق/گ, ك/چ and the alefs are treated alike. */
    private fun soundsClose(a: String, b: String): Boolean {
        val x = norm(a); val y = norm(b)
        if (x == y) return true
        val d = distance(x, y)
        return d <= maxOf(1, maxOf(x.length, y.length) * 2 / 5)
    }

    private fun norm(s: String) = s.map {
        when (it) { 'گ', 'ق', 'ك', 'ک' -> 'ك'; 'چ' -> 'ج'; 'أ', 'إ', 'آ' -> 'ا'; 'ة' -> 'ه'; 'ى', 'ی' -> 'ي'; else -> it }
    }.joinToString("")

    private fun distance(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1); cur[0] = i
            for (j in 1..b.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            prev = cur
        }
        return prev[b.length]
    }

    /** Words without punctuation or Arabic short vowels, so a comma or a ّ does not count as a change. */
    private fun words(s: String) = s.replace(Regex("[\\u064B-\\u0652\\u0640]"), "")
        .split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
}
