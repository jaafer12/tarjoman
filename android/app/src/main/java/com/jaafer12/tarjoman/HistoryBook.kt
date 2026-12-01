package com.jaafer12.tarjoman

import androidx.compose.runtime.mutableStateListOf

/** The history screen: every translation, newest first, saved on the phone; starred ones survive clearing. */
class HistoryBook(private val store: Store, private val say: (String) -> Unit) {
    val items = mutableStateListOf<HistoryItem>().apply { addAll(store.loadHistory()) }

    fun add(src: String, out: String, from: Lang) {
        if (src.isBlank() || src == UNHEARD || out.isBlank()) return
        val i = items.indexOfFirst { it.src == src && it.from == from }
        val fav = if (i >= 0) items[i].fav else false
        if (i >= 0) items.removeAt(i)
        items.add(0, HistoryItem(src, out, from, System.currentTimeMillis(), fav))
        store.saveHistory(items)
    }

    /** The live turn was heard again: its entry gets the exact words (and the corrected translation). */
    fun replace(oldSrc: String, oldOut: String, src: String, out: String, from: Lang) {
        val i = items.indexOfFirst { it.src == oldSrc && it.out == oldOut && it.from == from }
        if (i >= 0) items.removeAt(i)
        add(src, out, from) // saves
    }

    fun isFav(src: String, out: String) = items.any { it.src == src && it.out == out && it.fav }

    fun toggleFav(src: String, out: String, from: Lang) {
        if (items.none { it.src == src && it.out == out }) add(src, out, from)
        val i = items.indexOfFirst { it.src == src && it.out == out }
        if (i < 0) return
        items[i] = items[i].copy(fav = !items[i].fav)
        store.saveHistory(items)
        say(if (items[i].fav) "انحفظت بالمحفوظات" else "انشالت من المحفوظات")
    }

    fun clear() { items.removeAll { !it.fav }; store.saveHistory(items); say("انمسح السجل (المحفوظات بقت)") }
}
