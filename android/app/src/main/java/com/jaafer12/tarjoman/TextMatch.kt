package com.jaafer12.tarjoman

/**
 * Finding a typed word inside saved messages, loosely: vowel marks, hamza forms, ی/ي, ک/ك, ة/ه, the
 * Persian half-space and extra spaces are ignored, as [normalize] does, but the place found is in the
 * message's own letters so it can be highlighted.
 */
object TextMatch {
    /** Tatweel, punctuation, the half-space and the direction marks. */
    private const val SKIP = "ـ؟?!.,،‌‎‏"

    private fun fold(c: Char): Char? = when {
        c in 'ً'..'ْ' || c in SKIP -> null // vowel marks
        c == 'أ' || c == 'إ' || c == 'آ' -> 'ا'
        c == 'ى' || c == 'ی' -> 'ي'
        c == 'ة' -> 'ه'
        c == 'ک' -> 'ك'
        c.isWhitespace() -> ' '
        else -> c.lowercaseChar()
    }

    /** [s] folded, with the index in [s] of every folded letter. */
    private fun folded(s: String): Pair<String, IntArray> {
        val out = StringBuilder()
        val at = ArrayList<Int>()
        s.forEachIndexed { i, ch ->
            val f = fold(ch) ?: return@forEachIndexed
            if (f == ' ' && (out.isEmpty() || out.last() == ' ')) return@forEachIndexed
            out.append(f); at.add(i)
        }
        return out.toString() to at.toIntArray()
    }

    /** The search text as it is compared ("" when there is nothing to look for). */
    fun query(q: String): String = folded(q).first.trim()

    /** Where [query] (from [TextMatch.query]) is in [text], in [text]'s own indices; null if it is not there. */
    fun find(text: String, query: String): IntRange? {
        if (query.isEmpty()) return null
        val (f, at) = folded(text)
        val i = f.indexOf(query)
        if (i < 0) return null
        return at[i]..at[i + query.length - 1]
    }

    /** A short piece of a long [text] around [hit], with the hit's place in the piece. */
    fun snippet(text: String, hit: IntRange, room: Int = 28): Pair<String, IntRange> {
        if (text.length <= room * 2 + hit.count()) return text to hit
        var from = (hit.first - room).coerceAtLeast(0)
        // start at a word, not in the middle of one
        if (from > 0) text.indexOf(' ', from).takeIf { it in from until hit.first }?.let { from = it + 1 }
        val to = (hit.last + 1 + room).coerceAtMost(text.length)
        val head = if (from > 0) "…" else ""
        val piece = head + text.substring(from, to) + if (to < text.length) "…" else ""
        val shift = head.length - from
        return piece to (hit.first + shift)..(hit.last + shift)
    }
}
