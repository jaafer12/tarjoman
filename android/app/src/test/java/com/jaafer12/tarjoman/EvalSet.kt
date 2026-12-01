package com.jaafer12.tarjoman

/** The translation eval's sentences (test resource eval/sentences.txt) and how an answer is checked. */
object EvalSet {
    data class Case(val line: Int, val from: Lang, val text: String, val must: List<List<String>>, val mustNot: List<String>) {
        /** Each required group needs one of its words; none of the forbidden words may appear. Empty = passed. */
        fun problems(answer: String): List<String> {
            val a = norm(answer)
            val missing = must.filter { group -> group.none { norm(it) in a } }.map { "missing: " + it.joinToString("/") }
            val invented = mustNot.filter { norm(it) in a }.map { "wrong: $it" }
            return missing + invented
        }
    }

    fun load(): List<Case> {
        val text = EvalSet::class.java.classLoader!!.getResource("eval/sentences.txt")!!.readText()
        return text.lines().mapIndexedNotNull { i, raw ->
            val l = raw.trim()
            if (l.isEmpty() || l.startsWith("#")) return@mapIndexedNotNull null
            val f = l.split('|').map { it.trim() }
            require(f.size in 3..4) { "line ${i + 1}: expected 3 or 4 fields" }
            val from = when (f[0]) { "ar" -> Lang.AR; "fa" -> Lang.FA; else -> error("line ${i + 1}: from must be ar or fa") }
            val must = f[2].split(';').map { g -> g.split('/').map { it.trim() }.filter { it.isNotEmpty() } }.filter { it.isNotEmpty() }
            require(must.isNotEmpty()) { "line ${i + 1}: no required words" }
            val mustNot = f.getOrNull(3)?.split('/')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
            Case(i + 1, from, f[1], must, mustNot)
        }
    }

    /** One spelling for Arabic and Persian letters, no marks, no spaces or half-spaces. */
    fun norm(s: String): String = s.lowercase()
        .replace(Regex("[\\u064B-\\u0652\\u0640\\u200C\\u200F\\s]"), "")
        .replace('ی', 'ي').replace('ى', 'ي').replace('ک', 'ك')
        .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ة', 'ه')
}
