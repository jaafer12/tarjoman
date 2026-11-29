package com.jaafer12.tarjoman

/**
 * Suggestions for the "important names" box in Settings: while a name is being typed (the text after the last
 * line break or comma), Iraqi first names that start the same way are offered; tapping one writes it, spelled
 * right, and starts a new line. "ابو عص" offers "أبو عصام" (people are often called أبو X / أم X).
 */
object NameSuggest {
    private val SEPARATORS = charArrayOf('\n', '،', ',')
    private val PREFIXES = listOf("أبو ", "أم ")

    /** Up to [max] names for what is being typed at the end of [text]; none for less than 2 letters. */
    fun suggest(text: String, max: Int = 6, names: List<String> = IraqiNames.ALL): List<String> {
        val typed = current(text).trim()
        if (typed.isEmpty()) return emptyList()
        val have = text.split(*SEPARATORS).map { norm(it.trim()) }.toSet()
        // "أبو"/"أم" + the start of a name
        val prefix = PREFIXES.firstOrNull { norm(typed).startsWith(norm(it)) }
        val start = norm(if (prefix != null) typed.substring(typed.indexOf(' ') + 1) else typed)
        if (start.length < 2) return emptyList()
        return names.asSequence()
            .filter { norm(it).startsWith(start) }
            .map { (prefix ?: "") + it }
            .filter { norm(it) != norm(typed) && norm(it) !in have }
            .distinct().take(max).toList()
    }

    /** [text] with the name being typed replaced by [name], and a new line for the next one. */
    fun accept(text: String, name: String): String {
        val cut = text.lastIndexOfAny(SEPARATORS) + 1
        val sep = if (cut > 0 && text[cut - 1] != '\n') " " else ""
        return text.substring(0, cut) + sep + name + "\n"
    }

    private fun current(text: String) = text.substring(text.lastIndexOfAny(SEPARATORS) + 1)

    /** Spelling differences people type either way: أ إ آ ا, ة ه, ى ي, and harakat. */
    private fun norm(s: String) = s.replace(Regex("[ً-ْـ]"), "")
        .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ة', 'ه').replace('ى', 'ي').replace('ی', 'ي')
        .replace("  ", " ")
}
