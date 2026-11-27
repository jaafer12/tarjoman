package com.jaafer12.tarjoman

import java.util.Locale

enum class Lang(val code: String, val label: String, val speechTag: String) {
    AR("ar", "العربية", "ar-IQ"),
    FA("fa", "فارسی", "fa-IR");

    val other: Lang get() = if (this == AR) FA else AR
    val locale: Locale get() = Locale.forLanguageTag(speechTag)

    companion object {
        // ی ک پ ژ are Persian only. Not چ and گ: Iraqis write them too (شگد، باچر، گلت), and typing
        // them flipped the app to Persian, so the Arabic was translated as if it were Persian.
        private val faOnly = Regex("[یکپژ]") // ی ک پ ژ
        private val arOnly = Regex("[يكةى]")             // ي ك ة ى

        /** Switches direction when the text is clearly in the other language. */
        fun detect(text: String, current: Lang): Lang = when {
            current == AR && faOnly.containsMatchIn(text) -> FA
            current == FA && arOnly.containsMatchIn(text) && !faOnly.containsMatchIn(text) -> AR
            else -> current
        }

        fun of(code: String?): Lang = entries.firstOrNull { it.code == code } ?: AR
    }
}

/** Loose form used to match typed text against the phrasebook. */
fun normalize(s: String): String = s
    .replace(Regex("[ً-ْـ؟?!.,،]"), "")
    .replace(Regex("[أإآ]"), "ا")
    .replace(Regex("[ىی]"), "ي")
    .replace('ة', 'ه')
    .replace('ک', 'ك')
    .replace(Regex("\\s+"), " ")
    .trim()
