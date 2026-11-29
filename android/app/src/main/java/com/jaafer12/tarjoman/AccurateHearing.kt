package com.jaafer12.tarjoman

/**
 * Remembers when the accurate hearing model ([GeminiSmart.HEAR_ACCURATE]) is not answering.
 *
 * In a test on 10 real Iraqi clips it timed out or was "overloaded" (503) every time, and each sentence then waited
 * the whole 35 s timeout before it was spoken. After [FAILS_TO_PAUSE] failures in a row it is left out for
 * [PAUSE_MS] and the fast model's words are used; then it is tried again.
 */
class AccurateGate(private val now: () -> Long) {
    private var fails = 0
    private var pausedUntil = 0L

    @Synchronized fun usable() = now() >= pausedUntil

    @Synchronized fun worked() { fails = 0; pausedUntil = 0L }

    @Synchronized fun failed() {
        if (++fails >= FAILS_TO_PAUSE) { fails = 0; pausedUntil = now() + PAUSE_MS }
    }

    companion object {
        const val FAILS_TO_PAUSE = 2
        const val PAUSE_MS = 5 * 60_000L

        /**
         * Once the fast words are in (~2 s), wait at most this long for the accurate ones. They usually take 8-15 s
         * in all, so a shorter wait would throw away most of them on a normal day.
         */
        const val WAIT_AFTER_FAST_MS = 12_000L
    }
}

val AccurateHearing = AccurateGate { android.os.SystemClock.elapsedRealtime() }
