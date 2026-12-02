package com.jaafer12.tarjoman

import android.content.Context
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

/**
 * Translation in order: phrasebook → saved answers → Google → MyMemory → ML Kit on the phone.
 * The last one needs its language packs downloaded once (Settings).
 */
class Translator(private val ctx: Context, private val store: Store) {
    data class Result(val text: String, val engine: String)
    class Failed(val offline: Boolean) : Exception()

    private val phraseIndex: Map<Lang, Map<String, String>> = mapOf(
        Lang.AR to PHRASES.flatMap { it.items }.associate { normalize(it.ar) to it.fa },
        Lang.FA to PHRASES.flatMap { it.items }.associate { normalize(it.fa) to it.ar },
    )

    private val clients = mutableMapOf<Lang, com.google.mlkit.nl.translate.Translator>()
    private fun mlCode(l: Lang) = if (l == Lang.AR) TranslateLanguage.ARABIC else TranslateLanguage.PERSIAN
    private fun client(from: Lang) = clients.getOrPut(from) {
        Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(mlCode(from)).setTargetLanguage(mlCode(from.other)).build())
    }

    suspend fun translate(
        text: String, from: Lang, smart: Boolean = false, context: List<Turn> = emptyList(),
        scene: String = "", names: List<String> = store.names,
    ): Result {
        val t = text.trim()
        if (t.isEmpty()) return Result("", "")
        phraseIndex[from]?.get(normalize(t))?.let { return Result(it, "عبارة جاهزة") }
        // Gemini: understands Iraqi dialect and translates the meaning, not word by word
        val key = store.geminiKey
        if (smart && key != null) {
            // "g3|": translations saved before 2.7.3 came from a model that got more of them wrong, so they are not reused
            store.memo(from, "g3|$t")?.let { if (context.isEmpty()) return Result(it, "Gemini ذكي") }
            attempt { GeminiSmart.translate(t, from, key, context, names, scene) }?.let { store.putMemo(from, "g3|$t", it); return Result(it, "Gemini ذكي") }
        }
        // The plain translators know only standard Arabic: Iraqi words go to them in standard form.
        // "s2|": answers saved before 2.8.2 were made from the raw Iraqi words, so they are not reused.
        val plain = if (from == Lang.AR) IraqiStandard.convert(t) else t
        // A saved answer came from Google or MyMemory, not Gemini: say so, it is word by word.
        store.memo(from, "s2|$t")?.let { return Result(it, "Google (محفوظة)") }
        val online = ctx.isOnline()
        if (online) {
            attempt { googleTranslate(plain, from) }?.let { store.putMemo(from, "s2|$t", it); Usage.freeTranslation(); return Result(it, "Google") }
            attempt { myMemory(plain, from) }?.let { store.putMemo(from, "s2|$t", it); Usage.freeTranslation(); return Result(it, "MyMemory") }
        }
        attempt { client(from).translate(plain).await() }?.let { Usage.freeTranslation(); return Result(it, "بدون إنترنت") }
        throw Failed(offline = !online)
    }

    private inline fun attempt(block: () -> String): String? = try {
        block().takeIf { it.isNotBlank() }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend fun myMemory(t: String, from: Lang): String {
        val url = "https://api.mymemory.translated.net/get?q=${enc(t)}&langpair=${from.code}|${from.other.code}"
        val o = JSONObject(String(httpGet(url, timeoutMs = 6000)))
        if (o.optString("responseStatus") != "200") error("mymemory")
        return o.getJSONObject("responseData").getString("translatedText")
    }

    /** True when both Arabic and Persian packs are on the phone. */
    suspend fun offlineReady(): Boolean = runCatching {
        val have = RemoteModelManager.getInstance().getDownloadedModels(TranslateRemoteModel::class.java).await().map { it.language }
        TranslateLanguage.ARABIC in have && TranslateLanguage.PERSIAN in have
    }.getOrDefault(false)

    suspend fun downloadOffline() {
        val cond = DownloadConditions.Builder().build()
        client(Lang.AR).downloadModelIfNeeded(cond).await()
        client(Lang.FA).downloadModelIfNeeded(cond).await()
    }
}

/** Google's free translator (no key). Top level so the translation eval tests the same request. */
suspend fun googleTranslate(t: String, from: Lang): String {
    val url = "https://translate.googleapis.com/translate_a/single?client=gtx&dt=t&sl=${from.code}&tl=${from.other.code}&q=${enc(t)}"
    val arr = JSONArray(String(httpGet(url, timeoutMs = 6000))).getJSONArray(0)
    return buildString { for (i in 0 until arr.length()) append(arr.getJSONArray(i).optString(0)) }
}
