package com.jaafer12.tarjoman

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Getting ready before the trip, while Gemini still works: the AI voice of every ready-made phrase,
 * and the on-phone translation packs, so both keep working in Iran without internet or a VPN.
 */
class TravelPrep(
    private val app: Application,
    private val store: Store,
    private val speaker: Speaker,
    private val translator: Translator,
    private val scope: CoroutineScope,
    private val say: (String) -> Unit,
) {
    // ---------- phrase voices ----------
    var prefetch by mutableStateOf<Pair<Int, Int>?>(null); private set
    private val phraseTexts = PHRASES.flatMap { it.items }.map { it.fa }.distinct()
    var phrasesCached by mutableStateOf(0); private set
    val phraseCount get() = phraseTexts.size
    fun countCached() { phrasesCached = phraseTexts.count { speaker.hasAiVoice(it, Lang.FA) } }

    /** Saves the AI voice of every ready-made phrase, so they all play without internet in Iran. */
    fun prefetchPhrases() {
        if (prefetch != null) return
        if (store.geminiKey == null && store.elevenKey == null) { say("أضف مفتاح Gemini أولاً"); return }
        scope.launch {
            val todo = phraseTexts.filterNot { speaker.hasAiVoice(it, Lang.FA) }
            var failures = 0
            for ((i, t) in todo.withIndex()) {
                prefetch = i to todo.size
                var f = speaker.aiFile(t, Lang.FA)
                // a refused voice model rests a minute (GeminiVoice), so wait it out once before trying again
                if (f == null && (speaker.lastAiError as? GeminiVoice.QuotaException)?.credit == false) { delay(61_000); f = speaker.aiFile(t, Lang.FA) }
                failures = if (f == null) failures + 1 else 0
                val e = speaker.lastAiError
                // Without a VPN in Iran every phrase waited out its own timeout: stop and say why instead.
                if (f == null && (e is GeminiVoice.KeyException || e is GeminiVoice.LocationException || e?.isNoConnection() == true ||
                        failures >= 3 || !app.isOnline())
                ) { say(geminiErrorText(speaker.lastAiError)); break }
                countCached()
            }
            prefetch = null
            countCached()
            if (phrasesCached == phraseCount) say("كل أصوات العبارات محفوظة ✓ تشتغل بدون إنترنت")
        }
    }

    // ---------- offline translation packs ----------
    var offlineReady by mutableStateOf(false); private set
    var offlineDownloading by mutableStateOf(false); private set
    fun refreshOffline() { scope.launch { offlineReady = translator.offlineReady() } }
    fun downloadOffline() {
        if (offlineDownloading) return
        offlineDownloading = true
        scope.launch {
            try { translator.downloadOffline(); offlineReady = true; say("حزمة الترجمة بدون إنترنت جاهزة ✓") }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { say("ما گدرت أنزّل الحزمة، تأكد من الإنترنت") }
            finally { offlineDownloading = false }
        }
    }
}
