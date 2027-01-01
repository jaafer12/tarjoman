package com.jaafer12.tarjoman

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The first opening of the app, in three pages: try a ready phrase, add a free Gemini key, pick where to start.
 * Only for a new install: whoever used the app before has a [Store.lastSeenVersion].
 */
class WelcomeCenter(
    private val store: Store,
    private val scope: CoroutineScope,
    private val saveKey: (String) -> Unit,
    private val checkKey: suspend () -> GeminiLink.State,
    private val onDone: () -> Unit,
) {
    /** The page on screen, null when there is no welcome. Kept in the store: the app may be closed while the user gets the key. */
    var page by mutableStateOf(
        when {
            store.lastSeenVersion != null -> null
            store.geminiKey != null -> START
            else -> store.welcomePage.coerceIn(TRY, START)
        },
    ); private set
    var checking by mutableStateOf(false); private set
    /** Why the pasted key was not taken, or not accepted yet. */
    var keyError by mutableStateOf<String?>(null); private set
    /** The saved key was refused: a new one can take a minute to work, so it can be tried again as it is. */
    var canRetry by mutableStateOf(false); private set

    fun go(p: Int) { page = p; store.welcomePage = p }

    fun paste(clip: String?) {
        if (checking) return
        val key = keyIn(clip)
        if (key == null) {
            canRetry = false
            keyError = if (clip.isNullOrBlank()) "ماكو شي منسوخ. انسخ المفتاح من الموقع أول" else "المنسوخ مو مفتاح. ارجع للموقع وانسخ المفتاح كامل"
            return
        }
        saveKey(key)
        check()
    }

    fun check() {
        if (checking) return
        checking = true; keyError = null; canRetry = false
        scope.launch {
            try {
                if (checkKey() == GeminiLink.State.BAD_KEY) {
                    canRetry = true
                    keyError = "Google ما قبل المفتاح. إذا هسه سويته، انتظر دقيقة وجرّب مرة ثانية"
                } else { Telemetry.count("welcome_key"); if (page == KEY) go(START) }
            } finally { checking = false }
        }
    }

    fun finish() {
        if (page == null) return
        page = null
        onDone()
        Telemetry.count(if (store.geminiKey != null) "welcome_done_key" else "welcome_done_nokey")
    }

    companion object {
        const val TRY = 0
        const val KEY = 1
        const val START = 2
        const val KEY_URL = "https://aistudio.google.com/apikey"

        private val known = Regex("""AIza[A-Za-z0-9_-]{30,}|AQ\.[A-Za-z0-9._-]{20,}""")
        private val whole = Regex("""[A-Za-z0-9._-]{30,}""")

        /** The Gemini key in what was copied (maybe with words or invisible marks around it), or null if there is none. */
        fun keyIn(clip: String?): String? {
            val t = clip.orEmpty().filterNot { it in '\u200B'..'\u200F' || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' || it == '\uFEFF' }.trim()
            return known.find(t)?.value ?: t.takeIf { whole.matches(it) }
        }
    }
}
