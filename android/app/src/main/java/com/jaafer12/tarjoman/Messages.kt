package com.jaafer12.tarjoman

/** Inside Iran, Google's AI is filtered: the connection silently stalls unless a VPN is on. */
const val NO_GEMINI = "ما گدرت أوصل لـ Gemini. إذا أنت بإيران شغّل VPN، وإلا تأكد من الإنترنت"

/** Google answered but refuses Gemini from this country (an Iranian internet address). */
const val GEMINI_LOCATION = "Google ما يسمح بـ Gemini من إيران. شغّل VPN على دولة ثانية وحاول مرة ثانية"

/** Shown in place of a live turn's words until the recording is heard again. */
const val UNHEARD = "…"

/** The key works but its prepaid balance is used up: waiting does not help. */
const val NO_CREDIT = "رصيد مفتاح Gemini خلص. اشحنه من aistudio.google.com أو حط مفتاح ثاني بالإعدادات"

/** The same words, ignoring punctuation, spaces and Arabic marks (the two hearing models write those differently). */
fun sameWords(a: String?, b: String?): Boolean {
    fun core(s: String?) = s.orEmpty().filter { it.isLetterOrDigit() && it !in 'ً'..'ٟ' }
        .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ى', 'ي').replace('ي', 'ی').replace('ك', 'ک')
    val x = core(a)
    return x.isNotEmpty() && x == core(b)
}

/** What to tell the user when a Gemini request failed. */
fun geminiErrorText(e: Throwable?): String = when (e) {
    is ElevenVoice.Failure -> e.message ?: NO_GEMINI
    is GeminiVoice.KeyException -> "مفتاح Gemini غلط أو مو مفعّل"
    is GeminiVoice.QuotaException -> if (e.credit) NO_CREDIT else "خلصت الحصة المجانية هسه، جرّب بعد شوية"
    is GeminiVoice.LocationException -> GEMINI_LOCATION
    is GeminiVoice.NotFreeException -> "حساب Google لهذا المفتاح ما يسمح بالصوت المجاني. سوّ مفتاح من حساب Google ثاني"
    // Google answered "busy" (503 "high demand" was seen for hours on every model): the network is fine, no VPN needed
    else -> if (e?.message?.matches(Regex("HTTP 5\\d\\d")) == true) "Gemini زحمة هسه من جهة Google، جرّب بعد دقيقة" else NO_GEMINI
}

/** What the Gemini indicator means: said when the user taps it, or when it changes while the app is used. */
fun linkText(s: GeminiLink.State): String = when (s) {
    GeminiLink.State.OK -> "Gemini شغّال ✓ الترجمة الذكية والصوت الفارسي يشتغلون"
    GeminiLink.State.BLOCKED -> "Gemini ما يوصل على هذا النت. إذا أنت بإيران شغّل VPN. لحد ما يرجع، التطبيق يترجم ويسمع بالطريقة العادية"
    GeminiLink.State.LOCATION -> GEMINI_LOCATION
    GeminiLink.State.BAD_KEY -> "مفتاح Gemini غلط أو مو مفعّل. غيّره من الإعدادات"
    GeminiLink.State.OFFLINE -> "ماكو إنترنت"
    GeminiLink.State.NO_KEY -> "ما مضاف مفتاح Gemini. أضفه من الإعدادات"
    GeminiLink.State.UNKNOWN -> "يفحص الاتصال بـ Gemini…"
}
