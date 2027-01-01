package com.jaafer12.tarjoman

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI

/** One earlier exchange, given to Gemini so it translates with the conversation in mind. */
data class Turn(val from: Lang, val text: String, val translation: String)

/**
 * A live interpreter on Gemini: translates the meaning (not word by word), understands Iraqi dialect,
 * and can hear a recording and translate it in one request. Uses the user's own key.
 * Tested: Iraqi sentences translate in ~0.7 s; a 4 s recording is heard and translated in ~2 s.
 */
object GeminiSmart {
    /*
     * Text translation, from a test of 40 travel sentences (20 Iraqi, 20 colloquial Persian) graded by a
     * stronger model: flash-lite-latest got 6 of 40 wrong (جواز → گواه "witness", 11 → 10 o'clock,
     * صرافی → ATMs, a garbled Iraqi phrase); 3.1-flash-lite got 1 wrong in ~1.2 s. The thinking models
     * (flash-latest, 3.8-flash) were right but took ~5 s and were cut off when the output limit was low.
     * 3.5-flash-lite is second: about 1 request in 5 failed for users (quota, busy, too slow) and flash-latest is often
     * busy at the same time. It answers in ~1.2 s; its Arabic is a little rougher, but better than the plain translators.
     */
    private val MODELS = listOf("gemini-3.1-flash-lite", "gemini-3.5-flash-lite", "gemini-flash-latest")

    /** How long a model may take while another one is left to try: the fast ones normally answer in 1-2 s. */
    private const val NEXT_MODEL_MS = 8000

    /** The model [GeminiLink] asks to count a word, to see whether Gemini answers. */
    val PROBE_MODEL get() = MODELS[0]

    private val IRAQI_HINTS get() = Iraqi.WORDS + Iraqi.mineText()

    private fun rules(from: Lang): String = when (from) {
        Lang.AR ->
            "You are a live interpreter for an Iraqi traveller in Iran. The speaker uses Iraqi Arabic dialect. $IRAQI_HINTS\n${Iraqi.EXAMPLES}\n" +
                "Translate the MEANING, not word by word, into natural, polite, everyday spoken Persian exactly as people in Tehran say it, " +
                "in Persian script with ی and ک. Keep names, numbers and prices. Keep it short like real speech."
        // Tested: forcing heavy dialect made the fast model invent words ("بخج", "للسدرة");
        // "clear Arabic, Iraqi words only where natural" stays accurate and still sounds Iraqi.
        Lang.FA ->
            "You are a live interpreter. An Iranian speaks Persian to an Iraqi traveller.\n" +
                "Translate what the Iranian MEANS accurately into clear, simple Arabic that an Iraqi understands easily. " +
                "You may use common Iraqi words (شكد، هسه، اكو، ماكو، زين، باچر) only where they fit naturally; never invent words. " +
                "Keep names of places, shops and banks as they are (بانک ملی = بنك ملي). Keep numbers and prices exact, with the currency (تومان or ريال).\n" +
                PERSIAN_IDIOMS
    }

    /**
     * Colloquial Persian is full of idioms and taarof that come out absurd word by word
     * ("قربونت برم، شرمنده‌ام" came out as "فدایت شوم، اسفنده‌ام", "سرم شلوغه" as "راسي مشغول").
     * Tested on 12 colloquial sentences: with this list nearly all came out as an Iraqi would say them.
     */
    const val PERSIAN_IDIOMS =
        "Iranians speak colloquially and use many idioms and polite formulas (taarof). Never translate these word by word: say what an Iraqi would say in the same situation. " +
            "If you are not sure of an idiom, give its plain meaning; never invent an Arabic idiom and never leave Persian words in the Arabic.\n" +
            "- Taarof: قابل نداره (when you ask the price or try to pay) is a polite offer, not \"free\" and not a remark about the price: say ما يستاهل / خليها علينا, and the price is still expected. " +
            "خسته نباشید = الله يعطيك العافية. دستت درد نکنه = تسلم إيدك. قربونت برم / فدات شم = فدوة إلك. نوکرتم / چاکرم / مخلصیم = تدلل / حاضرين. " +
            "بفرمایید = تفضل. چشم = على عيني. شرمنده‌ام = عذراً / سامحني. ببخشید = عفواً / إسمحلي. زحمت کشیدی = تعبناك. خواهش می‌کنم = العفو. سلامت باشی = الله يسلمك.\n" +
            "- Everyday idioms: دمت گرم = عاشت إيدك / الله يخليك. حال کردم = انبسطت. سرم شلوغه = مشغول هواية. حالش گرفته شد = تضايق. کم آوردم = ما بقى عندي حيل. " +
            "بی‌خیال = خليها / ولا يهمك. فدای سرت = فدوة لراسك / ولا يهمك. ول کن = اتركه. حواست باشه = دير بالك. می‌پیچونن = يقشمرون / يلفّون عليك. " +
            "مگه دیوونه‌ای = انت مخبل؟ ردیفه = تمام / زين. جیگر = عيوني. داداش = أخوية. آبجی = خيتي. حاجی = حجي. یه دقه = دقيقة وحدة.\n" +
            "- Spoken forms: میخوام = أريد، میشه = يصير، نمیشه = ما يصير، چنده = بيش / شكد، کجاست = وين، باشه = زين / ماشي، آره = إي، نه بابا = لا والله.\n" +
            "Write the result as natural speech an Iraqi would say, short and warm, not formal written Arabic. Numbers stay as digits or plain words, never garbled."

    private fun contextText(context: List<Turn>): String =
        if (context.isEmpty()) "" else "\nThe conversation so far (for context only, do not translate it again):\n" +
            context.takeLast(6).joinToString("\n") { "- ${if (it.from == Lang.AR) "Iraqi" else "Iranian"}: ${it.text} → ${it.translation}" }

    private const val NAME_RULE =
        "\nRecognise proper names (people, hotels, streets, squares, shrines, shops, cities) the way a human interpreter does: " +
            "never translate a name word by word; use the other language's usual form if it has one (میدان آزادی = ساحة آزادي، امام رضا = الإمام الرضا), otherwise keep it as it sounds."

    /** The chat's topic (a taxi ride, a pharmacy…): helps with words that mean different things in different places. */
    private fun sceneText(scene: String) = if (scene.isBlank()) "" else "\nThe setting of this conversation: $scene."

    private fun namesText(names: List<String>) =
        if (names.isEmpty()) "" else "\nNames the traveller uses (keep them as names): " + names.joinToString("، ") + "."

    /**
     * On real recordings the model made up sentences that were never said: a spoken title "a Persian conversation in a
     * hospital, doctor and patient" came out as a patient describing chest pain and asking what the tests cost, and
     * "لا تحسبها علي غالية" gained "please look after me". With this rule and the words sent between markers (so they
     * read as words to translate, not a message to answer) the title was translated as a title (2 of 2), omissions and
     * additions dropped on 10 real clips, and 6 normal travel sentences stayed as good. The rule alone did not stop the
     * role play; a stronger wording made it worse.
     */
    private const val ONLY_WHAT_WAS_SAID =
        "\nTranslate ONLY what was actually said. Never add facts, feelings, questions or details that are not in the words, " +
            "never complete or continue the sentence, and never turn a remark into a request. If the words are a fragment, a title, " +
            "unclear, or about language itself (explaining a word), translate them as they are; never replace them with an apology or a guess." +
            "\nThe user message holds only the words to translate, between <<< and >>>. Translate them; never answer them."

    suspend fun translate(text: String, from: Lang, key: String, context: List<Turn> = emptyList(), names: List<String> = emptyList(), scene: String = ""): String {
        val body = JSONObject()
            .put("systemInstruction", parts(JSONObject().put("text", rules(from) + NAME_RULE + namesText(names) + sceneText(scene) + contextText(context) + ONLY_WHAT_WAS_SAID + "\nReply with ONE translation only: no alternatives, no brackets, no quotes, no notes, no transliteration.")))
            .put("contents", JSONArray().put(parts(JSONObject().put("text", "<<<$text>>>")).put("role", "user")))
            // The limit counts the fallback model's thinking too: at 400 its translations were cut off mid-sentence.
            .put("generationConfig", JSONObject().put("temperature", 0.3).put("maxOutputTokens", 4000))
        val out = call(body, key).trim().removePrefix("<<<").removeSuffix(">>>").trim().trim('"', '«', '»')
        if (out.isBlank()) throw IOException("empty")
        return out
    }

    /*
     * Hearing models, from a benchmark of Iraqi sentences with a quiet voice and street noise
     * (share of words heard right): flash-lite-latest 28% in 2 s (it guesses sentences),
     * 3.1-flash-lite 70% in 2 s, flash-latest 91% in 8-15 s. The app runs the fast one for an
     * instant draft and the accurate one in parallel, and only speaks the accurate result.
     * flash-latest later stopped answering (503 "high demand" or timeouts on 26 of 27 clips, then 9 of 10 real ones).
     * On 12 noisy clips 3.5-flash answered every time, 11 of them in 2.5-3.7 s, and heard 81% of the words
     * (3.1-flash-lite 75% in the same run); 3.8-flash failed all 12 (busy) on free keys, but on a paid key it
     * answered all 12 with 93%, so the accurate model depends on the key ([KeyTier]).
     */
    const val HEAR_FAST = "gemini-3.1-flash-lite"
    /** Null on free keys: no accurate model answers them (see [KeyTier]). */
    val HEAR_ACCURATE: String? get() = KeyTier.accurateModel()
    /** Only when the fast model fails and there is no accurate one: rougher in noise, but rarely busy. */
    const val HEAR_BACKUP = "gemini-3.5-flash-lite"

    /** Another model may still answer after this failure (busy, quota, slow), unlike a wrong key, the location or no network. */
    fun worthBackup(e: Throwable?): Boolean =
        e != null && e !is GeminiVoice.KeyException && e !is GeminiVoice.LocationException && !e.isNoConnection()

    /**
     * Writes down exactly what was said: verbatim, Iraqi spelling kept, nothing corrected or completed.
     * No conversation context here on purpose: context made the model "hear" earlier sentences.
     */
    suspend fun transcribe(wav: ByteArray, from: Lang, key: String, model: String, names: List<String> = emptyList()): String {
        val prompt = when (from) {
            Lang.AR ->
                "Transcribe this audio VERBATIM. The speaker is Iraqi and speaks Iraqi Arabic dialect, not Modern Standard Arabic.\n" +
                    "Write exactly the words spoken, in Arabic script, with Iraqi spelling (شكد not كم، هسه not الآن، اكو not يوجد، جنط not حقيبة، گ and چ where spoken). " +
                    "Do not correct, paraphrase, translate or complete the sentence. If a word is unclear, write it as it sounds.\n$IRAQI_HINTS"
            Lang.FA ->
                "Transcribe this audio VERBATIM. The speaker is Iranian and speaks everyday Persian (Tehran).\n" +
                    "Write exactly the words spoken, in Persian script with ی and ک, keeping spoken forms (میخوام، چنده، میشه). " +
                    "Do not correct, paraphrase, translate or complete the sentence. If a word is unclear, write it as it sounds."
        } + hearNames(names) + "\nIf the audio is silent or only noise, return an empty string."
        val schema = JSONObject().put("type", "OBJECT")
            .put("properties", JSONObject().put("heard", JSONObject().put("type", "STRING")))
            .put("required", JSONArray().put("heard"))
        val body = JSONObject()
            .put(
                "contents",
                JSONArray().put(
                    JSONObject().put("role", "user").put(
                        "parts",
                        JSONArray()
                            .put(JSONObject().put("inlineData", JSONObject().put("mimeType", "audio/wav").put("data", Base64.encodeToString(wav, Base64.NO_WRAP))))
                            .put(JSONObject().put("text", prompt)),
                    ),
                ),
            )
            .put("generationConfig", JSONObject().put("temperature", 0).put("responseMimeType", "application/json").put("responseSchema", schema))
        return JSONObject(post(model, body, key, timeoutMs = 30000)).optString("heard").trim()
    }

    /** Without this, "عصام وسجاد ينتظرونا" was written "اي صايم وسجاد"; with the names, right (tested). */
    private fun hearNames(names: List<String>) =
        if (names.isEmpty()) "" else "\nNames the traveller uses (people, hotel, places); when one is spoken, write it this way: " + names.joinToString("، ") + "."

    /**
     * Checks a live translation against what the accurate model heard. Returns null when it is right,
     * or the corrected translation. Tested: caught a wrong name and 108 instead of 180, passed correct ones (6/6, ~1 s).
     */
    suspend fun check(
        said: String, live: String, from: Lang, key: String, names: List<String> = emptyList(),
        context: List<Turn> = emptyList(), scene: String = "", asked: Boolean = false,
    ): String? {
        val target = if (from == Lang.AR) "natural everyday Tehran Persian" else "clear Iraqi Arabic"
        val prompt = "A live voice interpreter translated a sentence. Check it." + sceneText(scene) + contextText(context) + "\n" +
            "What the speaker actually said (${if (from == Lang.AR) "Iraqi Arabic" else "Persian"}): $said\n" +
            "What the interpreter said: $live\n" +
            "ok = true if the interpreter conveyed the same meaning, with the same names and the same numbers. Small wording differences are fine.\n" +
            "ok = false if the meaning, a name or a number is wrong or missing; then fixed = the correct translation in $target, one sentence, names kept as names." +
            (if (from == Lang.FA) "\nA Persian idiom translated by its meaning is right, not a mistake. " + PERSIAN_IDIOMS else "") +
            namesText(names)
        val schema = JSONObject().put("type", "OBJECT")
            .put("properties", JSONObject().put("ok", JSONObject().put("type", "BOOLEAN")).put("fixed", JSONObject().put("type", "STRING")))
            .put("required", JSONArray().put("ok"))
        val body = JSONObject()
            .put("contents", JSONArray().put(parts(JSONObject().put("text", prompt)).put("role", "user")))
            .put("generationConfig", JSONObject().put("temperature", 0).put("responseMimeType", "application/json").put("responseSchema", schema))
        // asked by the user (a message's "fix the translation"): worth waiting for the second model if the first is busy
        val o = JSONObject(if (asked) call(body, key, timeoutMs = 12000) else post(MODELS[0], body, key, timeoutMs = 10000))
        return if (o.optBoolean("ok", true)) null else o.optString("fixed").trim().ifEmpty { null }
    }

    /**
     * The traveller's sentence said again more politely in Persian: Iranians soften requests with taarof, and a
     * plain translation ("give me water") can sound rude to them. Same meaning, names and numbers.
     */
    suspend fun politer(ar: String, fa: String, key: String, scene: String = ""): String {
        val prompt = "An Iraqi traveller in Iran said (Iraqi Arabic): $ar\n" +
            "An interpreter said it in Persian as: $fa\n" +
            "Say it again in Persian so it sounds more polite and warm, the way a courteous Iranian speaks to a stranger: " +
            "شما with plural verbs, and a fitting polite formula where it is natural (ببخشید، لطفاً، اگه زحمتی نیست، خیلی ممنون، قربون شما، خسته نباشید). " +
            "Keep exactly the same meaning, names, numbers and prices; never add a request, a fact or a question. " +
            "One or two short sentences of everyday spoken Tehran Persian (not formal written Persian), in Persian script with ی and ک." + sceneText(scene)
        val schema = JSONObject().put("type", "OBJECT")
            .put("properties", JSONObject().put("fa", JSONObject().put("type", "STRING")))
            .put("required", JSONArray().put("fa"))
        val body = JSONObject()
            .put("contents", JSONArray().put(parts(JSONObject().put("text", prompt)).put("role", "user")))
            .put("generationConfig", JSONObject().put("temperature", 0.3).put("maxOutputTokens", 4000).put("responseMimeType", "application/json").put("responseSchema", schema))
        return JSONObject(call(body, key, timeoutMs = 12000)).optString("fa").trim()
    }

    /** A voice message understood: its language, its words, and their meaning in the other language. */
    data class NoteText(val lang: Lang, val heard: String, val translation: String)

    /**
     * Hears a voice message (WhatsApp sends ogg/opus) and translates it in one request.
     * Tested on opus voice notes: 3.1-flash-lite ~2 s, flash-latest 10-17 s, both right on names and prices.
     */
    suspend fun hearNote(audio: ByteArray, mime: String, key: String, model: String, names: List<String> = emptyList(), hint: Lang? = null): NoteText {
        val prompt = "This is a voice message in a chat between an Iraqi traveller and Iranians. It is in Persian or in Arabic (Iraqi dialect)." +
            (if (hint != null) " It is most likely in ${if (hint == Lang.AR) "Iraqi Arabic" else "Persian"}." else "") + "\n" +
            "lang: \"fa\" or \"ar\".\n" +
            "heard: exactly what was said, verbatim, in its own script (Persian with ی and ک; Iraqi Arabic with Iraqi spelling such as شكد، هسه، اكو). Do not correct or complete it.\n" +
            "translation: the meaning in the other language - Persian becomes clear, simple Arabic an Iraqi understands (common Iraqi words only where natural); " +
            "Arabic becomes natural everyday Tehran Persian. Keep names as names and numbers and prices exact with the currency.\n" +
            "If the message is silent or only noise, heard and translation are empty.\nFor Arabic messages: " + IRAQI_HINTS +
            "\nFor Persian messages: " + PERSIAN_IDIOMS + namesText(names)
        val schema = JSONObject().put("type", "OBJECT")
            .put(
                "properties",
                JSONObject().put("lang", JSONObject().put("type", "STRING").put("enum", JSONArray().put("fa").put("ar")))
                    .put("heard", JSONObject().put("type", "STRING")).put("translation", JSONObject().put("type", "STRING")),
            )
            .put("required", JSONArray().put("lang").put("heard").put("translation"))
        val body = JSONObject()
            .put(
                "contents",
                JSONArray().put(
                    JSONObject().put("role", "user").put(
                        "parts",
                        JSONArray()
                            .put(JSONObject().put("inlineData", JSONObject().put("mimeType", mime).put("data", Base64.encodeToString(audio, Base64.NO_WRAP))))
                            .put(JSONObject().put("text", prompt)),
                    ),
                ),
            )
            .put("generationConfig", JSONObject().put("temperature", 0).put("responseMimeType", "application/json").put("responseSchema", schema))
        val o = JSONObject(post(model, body, key, timeoutMs = 60000))
        return NoteText(Lang.of(o.optString("lang")), o.optString("heard").trim(), o.optString("translation").trim())
    }

    /** A reply the traveller can tap: what he says (Iraqi Arabic) and what the Iranian hears (Persian). */
    data class Reply(val ar: String, val fa: String)

    /** Three short, likely replies to what the Iranian just said, already translated. */
    suspend fun replies(context: List<Turn>, key: String, scene: String = ""): List<Reply> {
        val last = context.lastOrNull { it.from == Lang.FA } ?: return emptyList()
        val item = JSONObject().put("type", "OBJECT")
            .put("properties", JSONObject().put("ar", JSONObject().put("type", "STRING")).put("fa", JSONObject().put("type", "STRING")))
            .put("required", JSONArray().put("ar").put("fa"))
        val schema = JSONObject().put("type", "ARRAY").put("items", item)
        val prompt = "An Iraqi traveller in Iran is talking with an Iranian through an interpreter." + sceneText(scene) + contextText(context.dropLast(1)) +
            "\nThe Iranian just said: ${last.text} (meaning: ${last.translation})\n" +
            "Suggest the 3 most likely short replies the traveller would say next, each different (for example agree, ask or bargain, decline politely). " +
            "Each reply: under 8 words, in Iraqi Arabic (ar), and its natural spoken Tehran Persian translation (fa). Keep names and numbers."
        val body = JSONObject()
            .put("contents", JSONArray().put(parts(JSONObject().put("text", prompt)).put("role", "user")))
            .put("generationConfig", JSONObject().put("temperature", 0.5).put("responseMimeType", "application/json").put("responseSchema", schema))
        val arr = JSONArray(post(MODELS[0], body, key, timeoutMs = 10000))
        return (0 until minOf(3, arr.length())).map { arr.getJSONObject(it) }
            .map { Reply(it.optString("ar").trim(), it.optString("fa").trim()) }
            .filter { it.ar.isNotEmpty() && it.fa.isNotEmpty() }
    }

    /**
     * How an Iraqi who reads Arabic but knows no Persian says a Persian sentence himself: the spoken Tehran form
     * in Arabic letters, with the vowel marks that written Persian leaves out (می‌خوام → ميخام).
     */
    suspend fun pronounce(fa: String, key: String): String {
        val prompt = "Write how to pronounce this Persian sentence for an Iraqi who reads Arabic letters but knows no Persian.\n" +
            "Write it in Arabic letters exactly as it is spoken in Tehran (spoken forms: می‌خوام → ميخام، نان → نون، خواهش → خاهِش; " +
            "a silent و after خ is left out). Keep the letters پ چ گ ژ. Put vowel marks (فتحة، كسرة، ضمة، سكون) wherever a reader could " +
            "say a word wrongly, and mark the ezafe linking words with a kasra. Keep the words and their order; never translate, " +
            "never explain, never use Latin letters.\nSentence: $fa"
        val schema = JSONObject().put("type", "OBJECT")
            .put("properties", JSONObject().put("say", JSONObject().put("type", "STRING")))
            .put("required", JSONArray().put("say"))
        val body = JSONObject()
            .put("contents", JSONArray().put(parts(JSONObject().put("text", prompt)).put("role", "user")))
            .put("generationConfig", JSONObject().put("temperature", 0).put("responseMimeType", "application/json").put("responseSchema", schema))
        return JSONObject(post(MODELS[0], body, key, timeoutMs = 10000)).optString("say").trim()
    }

    private fun parts(p: JSONObject) = JSONObject().put("parts", JSONArray().put(p))

    private suspend fun call(body: JSONObject, key: String, timeoutMs: Int = 15000): String {
        var last: Exception? = null
        for (m in MODELS) {
            try {
                return post(m, body, key, if (m == MODELS.last()) timeoutMs else minOf(timeoutMs, NEXT_MODEL_MS))
            } catch (e: GeminiVoice.KeyException) {
                throw e
            } catch (e: GeminiVoice.LocationException) {
                throw e
            } catch (e: Exception) {
                if (e.isNoConnection()) throw e // same server: the other model will not answer either
                last = e
            }
        }
        throw last ?: IOException("gemini")
    }

    internal suspend fun post(model: String, body: JSONObject, key: String, timeoutMs: Int): String = withContext(Dispatchers.IO) {
        val c = URI("https://${GeminiLink.host}/v1beta/models/$model:generateContent").toURL().openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 8000
            c.readTimeout = timeoutMs
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.setRequestProperty("x-goog-api-key", key)
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            // a wrong key answers 400, which was shown as "no connection, turn on VPN"
            if (c.responseCode !in 200..299) throw GeminiVoice.failure(c)
            GeminiLink.worked()
            val json = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            Usage.gemini(model, json)
            val parts = json.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
            buildString { for (i in 0 until parts.length()) append(parts.getJSONObject(i).optString("text")) }
        } catch (e: Exception) {
            GeminiLink.failed(e)
            throw e
        } finally {
            c.disconnect()
        }
    }
}
