package com.jaafer12.tarjoman

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch

/** Inside Iran, Google's AI is filtered: the connection silently stalls unless a VPN is on. */
const val NO_GEMINI = "ما گدرت أوصل لـ Gemini. إذا أنت بإيران شغّل VPN، وإلا تأكد من الإنترنت"

/** Google answered but refuses Gemini from this country (an Iranian internet address). */
const val GEMINI_LOCATION = "Google ما يسمح بـ Gemini من إيران. شغّل VPN على دولة ثانية وحاول مرة ثانية"

/** The key works but its prepaid balance is used up: waiting does not help. */
/** Shown in place of a live turn's words until the recording is heard again. */
const val UNHEARD = "…"

const val NO_CREDIT = "رصيد مفتاح Gemini خلص. اشحنه من aistudio.google.com أو حط مفتاح ثاني بالإعدادات"

/** What to tell the user when a Gemini request failed. */
/** The same words, ignoring punctuation, spaces and Arabic marks (the two hearing models write those differently). */
fun sameWords(a: String?, b: String?): Boolean {
    fun core(s: String?) = s.orEmpty().filter { it.isLetterOrDigit() && it !in 'ً'..'ٟ' }
        .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ى', 'ي').replace('ي', 'ی').replace('ك', 'ک')
    val x = core(a)
    return x.isNotEmpty() && x == core(b)
}

fun geminiErrorText(e: Throwable?): String = when (e) {
    is GeminiVoice.KeyException -> "مفتاح Gemini غلط أو مو مفعّل"
    is GeminiVoice.QuotaException -> if (e.credit) NO_CREDIT else "خلصت الحصة المجانية هسه، جرّب بعد شوية"
    is GeminiVoice.LocationException -> GEMINI_LOCATION
    is GeminiVoice.NotFreeException -> "حساب Google لهذا المفتاح ما يسمح بالصوت المجاني. سوّ مفتاح من حساب Google ثاني"
    else -> NO_GEMINI
}

/** What the Gemini indicator means: said when the user taps it, or when it changes while the app is used. */
fun linkText(s: GeminiLink.State): String = when (s) {
    GeminiLink.State.OK -> "Gemini شغّال ✓ الترجمة الذكية والصوت الفارسي يشتغلون"
    GeminiLink.State.BLOCKED -> "Gemini ما يوصل على هذا النت. إذا أنت بإيران شغّل VPN. لحد ما يرجع، التطبيق يترجم ويسمع بالطريقة العادية"
    GeminiLink.State.LOCATION -> GEMINI_LOCATION
    GeminiLink.State.BAD_KEY -> "مفتاح Gemini غلط أو مو مفعّل. غيّره من الإعدادات"
    GeminiLink.State.OFFLINE -> "ماكو إنترنت"
    GeminiLink.State.NO_KEY -> "ما مضاف مفتاح Gemini. أضفه من الإعدادات"
    GeminiLink.State.UNKNOWN -> "يفحص الاتصال بـ Gemini…"
}

/** Gemini takes at most 20 MB per request, and the audio grows by a third when sent. */
private const val MAX_NOTE_BYTES = 14_000_000

/** Reads at most [limit] bytes (plus one block), so a bigger file is seen as too big without filling the memory. */
private fun java.io.InputStream.readAtMost(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(64 * 1024)
    while (out.size() <= limit) {
        val n = read(buf)
        if (n < 0) break
        out.write(buf, 0, n)
    }
    return out.toByteArray()
}

data class ShowData(val text: String, val lang: Lang, val original: String = "")

/** One half of the conversation screen: what its owner reads, in their language. */
data class ConvSide(val caption: String = "", val text: String = "", val provisional: Boolean = false)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    val store = Store(app)
    private val translator = Translator(app, store)
    val speaker = Speaker(app, store)
    private val listener = Listener(app)
    private val cues = Cues(app)
    val version: String = BuildConfig.VERSION_NAME

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages
    private fun say(m: String) { _messages.tryEmit(m) }

    // ---------- translate screen ----------
    var from by mutableStateOf(store.from); private set
    var input by mutableStateOf(""); private set
    var output by mutableStateOf(""); private set
    var engine by mutableStateOf(""); private set
    var busy by mutableStateOf(false); private set
    var provisional by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var listeningOwner by mutableStateOf<String?>(null); private set
    var show by mutableStateOf<ShowData?>(null)

    private var tJob: Job? = null
    private var hJob: Job? = null
    private var speakJob: Job? = null

    fun onInput(text: String) {
        input = text
        error = null
        val d = Lang.detect(text, from)
        if (d != from) changeFrom(d)
        tJob?.cancel()
        if (!store.live) return
        // Instant draft from Google while typing, then Gemini's smart translation once the user pauses.
        tJob = viewModelScope.launch {
            delay(300)
            val smart = smartReady()
            translateNow(smart = false, partial = smart)
            if (smart) { delay(600); translateNow() }
        }
    }

    /** Gemini is used for meaning-aware translation and hearing when the user has a key and Gemini answers. */
    private fun smartReady() = store.geminiKey != null && store.smart && getApplication<Application>().isOnline() && GeminiLink.usable

    /** Recent exchanges, so Gemini translates with the conversation in mind. */
    private val turns = ArrayDeque<Turn>()
    private fun remember(from: Lang, text: String, out: String) {
        turns.addLast(Turn(from, text, out))
        while (turns.size > 10) turns.removeFirst()
    }

    fun submit() { tJob?.cancel(); tJob = viewModelScope.launch { translateNow(commit = true) } }

    private fun changeFrom(l: Lang) { from = l; store.from = l }

    fun swap() {
        val prev = output
        changeFrom(from.other)
        heardArabic(null)
        if (prev.isNotBlank()) { input = prev; submit() } else { output = ""; engine = "" }
    }

    private suspend fun translateNow(commit: Boolean = false, speakAfter: Boolean = false, partial: Boolean = false, smart: Boolean = true) {
        hJob?.cancel()
        val text = input
        if (text.isBlank()) { output = ""; engine = ""; busy = false; return }
        busy = true
        try {
            val r = translator.translate(text, from, smart = smart && smartReady(), context = turns.toList())
            output = r.text; engine = r.engine; provisional = partial; error = null
            if (partial) return
            if (commit) { addHistory(text.trim(), r.text, from); remember(from, text.trim(), r.text); learnFix(text) }
            else hJob = viewModelScope.launch { delay(2500); addHistory(text.trim(), r.text, from); remember(from, text.trim(), r.text); learnFix(text) }
            if (speakAfter && store.autoSpeak) speak(r.text, from.other)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Translator.Failed) {
            error = if (e.offline) "ماكو إنترنت. نزّل حزمة الترجمة بدون نت من الإعدادات، أو استخدم العبارات الجاهزة." else "ما گدرت أترجم هسه، حاول مرة ثانية."
        } finally {
            busy = false
        }
    }

    fun clearInput() { input = ""; output = ""; engine = ""; error = null; heardArabic(null) }

    // ---------- the traveller's own words ----------
    // When Gemini (or the phone) heard an Arabic sentence and the user then fixes a word in it, the fix is
    // kept and sent with every later recording, so the same word is heard right next time.
    private var heardText: String? = null
    private var learnedNow: List<Pair<String, String>> = emptyList()

    private fun heardArabic(text: String?) { heardText = text?.takeIf { it.isNotBlank() }; learnedNow = emptyList() }

    private fun learnFix(text: String) {
        val heard = heardText ?: return
        if (from != Lang.AR) return
        val fixes = Iraqi.corrections(heard, text)
        if (fixes == learnedNow) return
        // A later edit of the same sentence replaces what the earlier one taught (it may have been half typed).
        val kept = Iraqi.parse(store.myWords).filter { it !in learnedNow }
        val new = fixes.filter { it !in kept }
        learnedNow = new
        val all = (kept + new).takeLast(Iraqi.MAX_MINE)
        store.myWords = Iraqi.format(all); Iraqi.mine = all; myWords = store.myWords
        if (new.isNotEmpty()) say("حفظت: " + new.joinToString("، ") { "«${it.second}» مو «${it.first}»" } + ". المرة الجاية يسمعها صح")
    }

    var myWords by mutableStateOf(store.myWords); private set
    fun changeMyWords(text: String) {
        myWords = text; store.myWords = text; Iraqi.mine = Iraqi.parse(text); learnedNow = emptyList()
    }

    // ---------- microphone ----------
    /**
     * With a Gemini key the app records and hears by itself; only without one does it need the phone's
     * speech service. Phones without Google's service (Huawei, some others) could not use the mic at all.
     */
    val micAvailable: Boolean get() = store.geminiKey != null || listener.available

    /** The phone's own speech service is the last way to hear; some phones do not have it. */
    private fun noSpeechService(): Boolean {
        if (listener.available) return false
        say(
            if (store.geminiKey == null) "هاتفك ما بيه خدمة تعرّف على الصوت. أضف مفتاح Gemini من الإعدادات حتى التطبيق يسمع بنفسه"
            else if (!getApplication<Application>().isOnline()) "ماكو إنترنت، وهاتفك ما بيه خدمة تعرّف على الصوت بدون نت. اكتب الجملة"
            else if (!GeminiLink.usable) "Gemini ما يوصل هسه (شغّل VPN)، وهاتفك ما بيه خدمة تعرّف على الصوت. اكتب الجملة لحد ما يرجع"
            else "شغّل «ترجمة ذكية» و«التقاط ذكي للصوت» من الإعدادات، لأن هاتفك ما بيه خدمة تعرّف على الصوت",
        )
        return true
    }

    /** The bad state the user was already told about, so the mic does not repeat it on every tap. */
    private var hintedFor: GeminiLink.State? = null

    /** The mic uses the phone's own speech service because Gemini does not answer: say it once, it hears Iraqi less well. */
    private fun hintFallback() {
        val s = GeminiLink.state.value
        if (store.geminiKey == null || GeminiLink.usable || s == GeminiLink.State.OFFLINE || hintedFor == s) return
        hintedFor = s
        say((if (s == GeminiLink.State.BAD_KEY) "مفتاح Gemini غلط" else "Gemini ما يوصل على هذا النت (شغّل VPN)") + "، فهسه أسمعك بمايك الهاتف")
    }

    // ---------- smart hearing ----------
    // Record → two Gemini models hear it in parallel: the fast one shows a draft at once, the accurate one
    // replaces it, and only the accurate words are translated and spoken (so nobody hears a wrong sentence).
    var micLevel by mutableStateOf(0f); private set
    var hearingOwner by mutableStateOf<String?>(null); private set
    /** What the hearing step is doing, shown under the microphone. */
    var hearingStage by mutableStateOf(""); private set
    var hasRecording by mutableStateOf(false); private set
    private val lastRecording = java.io.File(app.cacheDir, "last_recording.wav")
    private var recorder: Recorder? = null
    private var recJob: Job? = null

    private fun smartHearingReady() = smartReady() && store.smartHearing

    private fun smartListen(
        lang: Lang,
        owner: String,
        onDraft: (heard: String, translation: String) -> Unit,
        onFinal: (heard: String, translation: String) -> Unit,
    ) {
        if (listeningOwner == owner) { recorder?.stop(); return } // tap again = done talking
        if (hearingOwner != null) return
        listener.cancel(); recorder?.stop(); speaker.stop()
        val key = store.geminiKey ?: return
        val r = Recorder()
        recorder = r
        listeningOwner = owner
        recJob = viewModelScope.launch {
            val wav = try {
                r.record(onLevel = { micLevel = it }, onSpeech = {})
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                say(LiveInterpreter.MIC_BUSY); return@launch // (it also said "heard nothing" right after)
            } finally {
                listeningOwner = null; micLevel = 0f
            }
            if (wav == null) { say(LiveInterpreter.NOTHING_HEARD); return@launch }
            runCatching { lastRecording.writeBytes(wav); hasRecording = true }
            hearAndTranslate(wav, lang, owner, key, onDraft, onFinal)
        }
    }

    /** The accurate path: two models hear the recording, then Gemini translates the sure words. */
    private suspend fun hearAndTranslate(
        wav: ByteArray, lang: Lang, owner: String, key: String,
        onDraft: (heard: String, translation: String) -> Unit,
        onFinal: (heard: String, translation: String) -> Unit,
    ) {
        run {
            hearingOwner = owner
            hearingStage = if (lang == Lang.AR) "يكتب كلامك…" else "در حال نوشتن…"
            try {
                coroutineScope {
                    // Left out for a few minutes after it failed twice in a row (see AccurateGate).
                    val accurate = if (!AccurateHearing.usable()) null
                        else async { runCatching { withTimeout(35_000) { GeminiSmart.transcribe(wav, lang, key, GeminiSmart.HEAR_ACCURATE, store.names) } } }
                    val fast = async { runCatching { GeminiSmart.transcribe(wav, lang, key, GeminiSmart.HEAR_FAST, store.names) } }
                    val quick = fast.await().getOrNull()
                    val quickAt = SystemClock.elapsedRealtime()
                    var draft = ""
                    if (!quick.isNullOrBlank() && accurate?.isActive == true) {
                        hearingStage = if (lang == Lang.AR) "يتأكد من كلامك…" else "در حال بررسی…"
                        draft = runCatching { translator.translate(quick, lang, smart = true, context = turns.toList()).text }.getOrDefault("")
                        if (accurate.isActive) onDraft(quick, draft)
                    }
                    val sure: Result<String>? = when {
                        accurate == null -> null
                        // Nothing else to go on: give the accurate model its whole time.
                        quick.isNullOrBlank() -> accurate.await()
                        // The fast words are ready: wait a little for the sure ones, not the whole 35 s.
                        else -> withTimeoutOrNull(maxOf(0L, AccurateGate.WAIT_AFTER_FAST_MS - (SystemClock.elapsedRealtime() - quickAt))) { accurate.await() }
                            ?: run { accurate.cancel(); Result.failure(java.io.IOException("accurate hearing too slow")) }
                    }
                    if (sure != null) { if (sure.isSuccess) AccurateHearing.worked() else AccurateHearing.failed() }
                    val heard = sure?.getOrNull()?.takeIf { it.isNotBlank() } ?: quick
                    if (heard.isNullOrBlank()) {
                        val e = sure?.exceptionOrNull() ?: fast.await().exceptionOrNull()
                        say(if (e == null) "الصوت ما وضح، قرّب الهاتف من فمك واحچي مرة ثانية" else geminiErrorText(e))
                        return@coroutineScope
                    }
                    hearingStage = if (lang == Lang.AR) "يترجم…" else "در حال ترجمه…"
                    // The accurate model heard the same words: the draft is already their translation. Asking again
                    // costs a request (free keys get few a minute) and a second or two of waiting.
                    val t = if (draft.isNotBlank() && sameWords(heard, quick)) draft
                        else translator.translate(heard, lang, smart = true, context = turns.toList()).text
                    remember(lang, heard, t)
                    onFinal(heard, t)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Translator.Failed) {
                say(if (e.offline) "ماكو إنترنت" else "ما گدرت أترجم هسه، حاول مرة ثانية")
            } finally {
                hearingOwner = null; hearingStage = ""
            }
        }
    }

    /** Plays back the last recording, to check the phone's microphone is clear. */
    fun playRecording() {
        if (!lastRecording.isFile) return
        speakJob?.cancel()
        speakJob = viewModelScope.launch { if (!speaker.playFile(lastRecording)) say("ما گدرت أشغّل التسجيل") }
    }

    private fun mainDraft(heard: String, t: String) { input = heard; output = t; engine = "مسودة…"; provisional = true; error = null }
    private fun mainFinal(lang: Lang, heard: String, t: String) {
        heardArabic(if (lang == Lang.AR) heard else null)
        input = heard; output = t; engine = "Gemini ذكي"; provisional = false; error = null
        addHistory(heard, t, lang)
        if (store.autoSpeak) speak(t, lang.other)
    }

    fun mainMic() {
        // live voice interpreting: tap again = "done talking", translate now
        if (liveOwner == "main") { interp?.endTurn(); return }
        if (liveOwner != null) { stopLive(); return }
        if (liveReady() && recJob?.isActive != true && hearingOwner == null) { startLive("main", continuous = false); return }
        // smart mode, or a smart recording already running (so a second tap stops it)
        if (smartHearingReady() || recJob?.isActive == true) {
            val lang = from
            smartListen(lang, "main", onDraft = ::mainDraft, onFinal = { heard, t -> mainFinal(lang, heard, t) })
            return
        }
        if (listeningOwner == "main") { listener.stop(); return }
        if (noSpeechService()) return
        hintFallback()
        speaker.stop()
        val lang = from
        listener.start(lang, "main", object : Listener.Callbacks {
            override fun onPartial(text: String) {
                input = text
                tJob?.cancel(); tJob = viewModelScope.launch { delay(200); translateNow(partial = true) }
            }
            override fun onFinal(text: String) {
                heardArabic(if (lang == Lang.AR) text else null)
                input = text
                tJob?.cancel(); tJob = viewModelScope.launch { translateNow(commit = true, speakAfter = true) }
            }
            override fun onError(message: String) = say(message)
            override fun onState(listening: Boolean) { listeningOwner = if (listening) "main" else null }
        })
    }

    // ---------- conversation ----------
    var convAr by mutableStateOf(ConvSide("أنا · العربية", "اضغط المايك واحچي، والترجمة تنقرى بصوت فارسي للطرف الثاني")); private set
    var convFa by mutableStateOf(ConvSide("طرف مقابل · فارسی", "سلام! برای صحبت، دکمه را بزنید")); private set
    private var convJob: Job? = null
    private val lastSpoken = mutableMapOf<Lang, String>()

    private fun mine(lang: Lang) = if (lang == Lang.AR) "أنت حچيت:" else "شما گفتید:"
    private fun theirs(other: Lang) = if (other == Lang.FA) "طرف مقابل می‌گوید:" else "الطرف الثاني يگول:"
    private fun convDraft(lang: Lang, heard: String, t: String) {
        setSide(lang, ConvSide(mine(lang), heard, true)); setSide(lang.other, ConvSide(theirs(lang.other), t, true))
    }
    private fun convFinal(lang: Lang, heard: String, t: String, spoken: Boolean = false) {
        setSide(lang, ConvSide(mine(lang), heard)); setSide(lang.other, ConvSide(theirs(lang.other), t))
        lastSpoken[lang.other] = t
        addHistory(heard, t, lang)
        if (!spoken) speak(t, lang.other) // the other person always hears it
    }

    fun convMic(lang: Lang) {
        val owner = "conv-" + lang.code
        if (liveOwner == owner) { interp?.endTurn(); return }
        if (liveOwner != null) { stopLive(); return }
        if (liveReady() && recJob?.isActive != true && hearingOwner == null) { startLive(owner, continuous = false); return }
        if (smartHearingReady() || recJob?.isActive == true) {
            smartListen(lang, owner, onDraft = { h, t -> convDraft(lang, h, t) }, onFinal = { h, t -> convFinal(lang, h, t) })
            return
        }
        if (listeningOwner == owner) { listener.stop(); return }
        if (noSpeechService()) return
        hintFallback()
        speaker.stop()
        listener.start(lang, owner, object : Listener.Callbacks {
            override fun onPartial(text: String) {
                convJob?.cancel(); convJob = viewModelScope.launch { delay(250); convTranslate(lang, text, partial = true) }
            }
            override fun onFinal(text: String) {
                convJob?.cancel(); convJob = viewModelScope.launch { convTranslate(lang, text, partial = false) }
            }
            override fun onError(message: String) = say(message)
            override fun onState(listening: Boolean) { listeningOwner = if (listening) owner else null }
        })
    }

    fun convType(lang: Lang, text: String) {
        if (text.isBlank()) return
        convJob?.cancel(); convJob = viewModelScope.launch { convTranslate(lang, text.trim(), partial = false) }
    }

    private fun setSide(l: Lang, s: ConvSide) { if (l == Lang.AR) convAr = s else convFa = s }

    private suspend fun convTranslate(lang: Lang, text: String, partial: Boolean) {
        setSide(lang, ConvSide(if (lang == Lang.AR) "أنت حچيت:" else "شما گفتید:", text, partial))
        try {
            val r = translator.translate(text, lang, smart = !partial && smartReady(), context = turns.toList())
            val other = lang.other
            setSide(other, ConvSide(if (other == Lang.FA) "طرف مقابل می‌گوید:" else "الطرف الثاني يگول:", r.text, partial))
            if (!partial) {
                remember(lang, text, r.text)
                lastSpoken[other] = r.text
                addHistory(text, r.text, lang)
                speak(r.text, other) // the other person always hears it
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            setSide(lang.other, ConvSide("", if ((e as? Translator.Failed)?.offline == true) "ماكو إنترنت / اینترنت نیست" else "خطأ بالترجمة"))
        }
    }

    fun replay(lang: Lang) { lastSpoken[lang]?.let { speak(it, lang) } }

    // ---------- live voice interpreting (Gemini Live) ----------
    // The phone streams the mic; Gemini speaks the translation ~1 s after the speaker stops.
    // "main" / "conv-xx" = one turn from a mic button; "hands" = hands-free conversation, turn after turn.
    private var interp: LiveInterpreter? = null
    var liveOwner by mutableStateOf<String?>(null); private set
    var liveState by mutableStateOf<LiveInterpreter.State?>(null); private set
    val handsFree: Boolean get() = liveOwner == "hands"
    /** Language and audio of the last live turn, for "redo accurately". */
    private var lastLive: Pair<Lang, ByteArray>? = null
    var canRedo by mutableStateOf(false); private set

    /**
     * When live could not connect on this network, the normal hearing is used for 10 minutes before trying again,
     * unless the network changes: turning a VPN on (what the message asks) lets live try again at once.
     */
    private var liveFailedAt: Long? = null
    private var liveFailedNet: String? = null
    private fun liveCoolingDown() = liveFailedAt?.let { android.os.SystemClock.elapsedRealtime() - it < 10 * 60_000 } == true &&
        liveFailedNet == getApplication<Application>().networkKey()

    private fun liveReady(ignoreFailures: Boolean = false) =
        store.geminiKey != null && store.liveVoice && getApplication<Application>().isOnline() && GeminiLink.usable &&
            (ignoreFailures || !liveCoolingDown())

    /** Live never connected (seen on a real phone): switch this tap to the normal hearing so the user is not stuck. */
    private fun liveFailed(owner: String, reason: String) {
        liveFailedAt = android.os.SystemClock.elapsedRealtime()
        liveFailedNet = getApplication<Application>().networkKey()
        GeminiLink.recheck() // does the rest of Gemini answer on this network?
        val lang = when (owner) { "main" -> from; "conv-ar" -> Lang.AR; "conv-fa" -> Lang.FA; else -> null }
        if (lang != null && smartHearingReady()) {
            say("الترجمة الفورية ما وصلت لـ Gemini ($reason). إذا أنت بإيران شغّل VPN. هسه حوّلت للطريقة العادية: احچي")
            // a moment for the live mic to let go, or this recording could not open it
            viewModelScope.launch {
                delay(300)
                if (liveOwner != null || listeningOwner != null || hearingOwner != null) return@launch
                if (owner == "main") smartListen(lang, "main", ::mainDraft) { h, t -> mainFinal(lang, h, t) }
                else smartListen(lang, owner, { h, t -> convDraft(lang, h, t) }, { h, t -> convFinal(lang, h, t) })
            }
        } else {
            say("الترجمة الفورية ما وصلت لـ Gemini ($reason). إذا أنت بإيران شغّل VPN، أو استخدم زر «احچي» لكل طرف")
        }
    }

    private fun startLive(owner: String, continuous: Boolean) {
        val key = store.geminiKey ?: return
        listener.cancel(); recorder?.stop(); stopSpeaking()
        replies = emptyList()
        liveOwner = owner
        liveState = LiveInterpreter.State.CONNECTING
        lateinit var li: LiveInterpreter
        li = LiveInterpreter(getApplication(), key, store, continuous, object : LiveInterpreter.Events {
            override fun onState(state: LiveInterpreter.State) {
                if (interp !== li) return
                val before = liveState
                liveState = state
                // Hands-free: the phone lies on the table, so a beep and a tap say "speak now" and "stopped".
                // (The first "speak now" sounds at the tap: what is said while connecting is kept and sent.
                // Sounding it once connected muted the middle of a sentence already being spoken.)
                if (owner == "hands" && store.cues) {
                    if (state == LiveInterpreter.State.LISTENING && before == LiveInterpreter.State.SPEAKING) {
                        li.muteFor(300) // its own beep must not be translated; people answer after it
                        cues.listening()
                    } else if (state == LiveInterpreter.State.CLOSED) {
                        cues.ended()
                    }
                }
                if (state == LiveInterpreter.State.CLOSED) { interp = null; liveOwner = null; liveState = null; micLevel = 0f }
            }
            override fun onLevel(level: Float) { if (interp === li) micLevel = level }
            override fun onProgress(heard: String, said: String) { if (interp === li) liveProgress(owner, heard, said) }
            override fun onTurn(heard: String, said: String, from: Lang, wav: ByteArray?) { liveTurn(owner, heard, said, from, wav) }
            override fun onError(message: String) = say(message)
            override fun onConnectFailed(reason: String) = liveFailed(owner, reason)
        }, externalSpeaking = { speaker.speaking.value })
        interp = li
        if (owner == "hands" && store.cues) { li.muteFor(300); cues.listening() }
        li.start()
    }

    fun stopLive() { interp?.stop() }

    /** Hands-free conversation: put the phone between you; it hears who speaks, translates and listens again. */
    fun toggleHandsFree() {
        if (handsFree) { stopLive(); return }
        stopLive()
        if (!liveReady(ignoreFailures = true)) {
            say(
                when {
                    store.geminiKey == null -> "المحادثة بدون أزرار تحتاج مفتاح Gemini من الإعدادات"
                    !store.liveVoice -> "شغّل «ترجمة صوتية فورية» من الإعدادات"
                    !getApplication<Application>().isOnline() -> "ماكو إنترنت"
                    else -> "المحادثة بدون أزرار تحتاج Gemini. " + linkText(GeminiLink.state.value)
                },
            )
            GeminiLink.recheck() // in case the network changed a moment ago
            return
        }
        startLive("hands", continuous = true)
    }

    private fun liveProgress(owner: String, heard: String, said: String) {
        if (replies.isNotEmpty()) replies = emptyList()
        // Someone is already speaking again: a late correction of the old sentence would only confuse.
        if (verifyJob?.isActive == true) { verifyJob?.cancel(); verifying = false }
        val from = LiveInterpreter.spokenLang(heard, said)
        val heard = if (LiveInterpreter.misheard(heard)) UNHEARD else heard // English letters for Arabic speech: hide them
        if (owner == "main") {
            input = heard; output = said; engine = "مباشر"; provisional = true; error = null
        } else {
            setSide(from, ConvSide(mine(from), heard, true))
            if (said.isNotEmpty()) setSide(from.other, ConvSide(theirs(from.other), said, true))
        }
    }

    private fun liveTurn(owner: String, heard: String, said: String, from: Lang, wav: ByteArray?) {
        // When the live hearing wrote nothing or English letters, "…" stands in until the recording is heard again.
        val h = if (heard.isBlank() || LiveInterpreter.misheard(heard)) UNHEARD else heard
        if (wav != null) { lastLive = from to wav; canRedo = true; runCatching { lastRecording.writeBytes(wav); hasRecording = true } }
        // Rarely the live voice answers in English: redo that turn with the accurate hearing instead.
        val latin = said.count { it in 'A'..'Z' || it in 'a'..'z' }
        if (latin > said.count { it in '؀'..'ۿ' }) {
            if (wav != null) { say("الترجمة الفورية طلعت غلط، يعيدها بدقة…"); redoAccurate(conv = owner != "main") }
            return
        }
        if (h != UNHEARD) remember(from, h, said)
        if (owner == "main") {
            changeFrom(from)
            heardArabic(if (from == Lang.AR && h != UNHEARD) h else null)
            input = h; output = said; engine = "Gemini مباشر"; provisional = false; error = null
            addHistory(h, said, from)
            lastSpoken[from.other] = said
        } else {
            convFinal(from, h, said, spoken = true)
        }
        if (from == Lang.FA) loadReplies()
        if (wav != null) verifyLive(owner, from, wav, said, h)
    }

    // ---------- automatic check of live translations ----------
    // The live voice is fast but hears less exactly. After each turn:
    // 1. the fast model writes the words again (~2 s): on 30 noisy Iraqi clips it got 75% of words right, live 66%,
    //    and it writes Iraqi spelling and names the traveller saved; this only fixes the words shown and kept.
    // 2. with the check on, the accurate model re-hears the same recording (~10 s) and compares the meaning, names
    //    and numbers; if the translation was wrong, the correction is shown and spoken.
    var verifying by mutableStateOf(false); private set
    private var verifyJob: Job? = null

    /** [heard] is what the live hearing wrote ([UNHEARD] when it wrote nothing usable). */
    private fun verifyLive(owner: String, from: Lang, wav: ByteArray, live: String, heard: String) {
        val key = store.geminiKey ?: return
        if (!GeminiLink.usable) return
        // While the accurate model is paused (it kept failing), there is no check: it would only time out.
        val check = store.liveCheck && AccurateHearing.usable()
        val names = store.names
        verifyJob?.cancel()
        verifyJob = viewModelScope.launch {
            verifying = check
            try {
                coroutineScope {
                    val accurate = if (!check) null
                        else async { runCatching { withTimeout(30_000) { GeminiSmart.transcribe(wav, from, key, GeminiSmart.HEAR_ACCURATE, names) } } }
                    var shown = heard
                    // The re-hearing can write English letters too (fast model on "الدوش ما بيه ماي حار"): then keep what is shown.
                    fun usable(t: String?) = !t.isNullOrBlank() && !LiveInterpreter.misheard(t)

                    val quick = runCatching { withTimeout(15_000) { GeminiSmart.transcribe(wav, from, key, GeminiSmart.HEAR_FAST, names) } }.getOrNull()
                    if (usable(quick) && accurate?.isCompleted != true) {
                        if (shown == UNHEARD) remember(from, quick!!, live)
                        showLiveWords(owner, from, live, shown, quick!!, sure = false)
                        shown = quick
                    }
                    if (accurate == null) return@coroutineScope
                    val got = accurate.await()
                    val e = got.exceptionOrNull()
                    // Cancelled because someone spoke again is not the model's fault; its own timeout is.
                    if (e == null) AccurateHearing.worked()
                    else if (e !is CancellationException || e is kotlinx.coroutines.TimeoutCancellationException) AccurateHearing.failed()
                    val sure = got.getOrNull()
                    if (!usable(sure)) return@coroutineScope
                    val fixed = try { GeminiSmart.check(sure!!, live, from, key, names) } catch (e: CancellationException) { throw e } catch (_: Exception) { return@coroutineScope }
                    if (fixed == null) { // right: show the exact words, and say so quietly
                        if (shown == UNHEARD) remember(from, sure!!, live)
                        showLiveWords(owner, from, live, shown, sure!!, sure = true)
                        return@coroutineScope
                    }
                    remember(from, sure!!, fixed)
                    replaceHistory(shown, live, sure, fixed, from)
                    lastSpoken[from.other] = fixed
                    canRedo = false
                    if (owner == "main") { input = sure; if (from == Lang.AR) heardArabic(sure); output = fixed; engine = "تصحيح تلقائي"; provisional = false }
                    else { setSide(from, ConvSide(mine(from), sure)); setSide(from.other, ConvSide(if (from.other == Lang.FA) "اصلاح شد:" else "تصحيح:", fixed)) }
                    say("الترجمة الفورية كان بيها غلط، انقرى التصحيح")
                    speak((if (from.other == Lang.FA) "ببخشید، درستش اینه: " else "عفواً، التصحيح: ") + fixed, from.other)
                    if (from == Lang.FA) loadReplies()
                }
            } finally {
                verifying = false
            }
        }
    }

    /** A live turn's words heard again ([sure]: by the accurate model, and the translation checked right). */
    private fun showLiveWords(owner: String, from: Lang, live: String, old: String, words: String, sure: Boolean) {
        replaceHistory(old, live, words, live, from)
        if (owner == "main") {
            if (output != live) return // a newer sentence is on screen
            input = words; if (from == Lang.AR) heardArabic(words)
            if (sure) engine = "Gemini مباشر ✓ متأكد"
        } else {
            setSide(from, ConvSide(mine(from) + if (sure) " ✓" else "", words))
        }
    }

    /** Runs the last live turn through the slow, accurate hearing (for prices and names that matter). */
    fun redoAccurate(conv: Boolean) {
        val (lang, wav) = lastLive ?: return
        val key = store.geminiKey ?: return
        if (hearingOwner != null) return
        if (!GeminiLink.usable) { say(linkText(GeminiLink.state.value)); GeminiLink.recheck(); return }
        if (!handsFree) stopLive() // hands-free keeps listening; the mic is muted while the answer plays
        stopSpeaking()
        canRedo = false
        val owner = if (conv) "conv-" + lang.code else "main"
        recJob = viewModelScope.launch {
            if (conv) hearAndTranslate(wav, lang, owner, key, { h, t -> convDraft(lang, h, t) }, { h, t -> convFinal(lang, h, t) })
            else { changeFrom(lang); hearAndTranslate(wav, lang, owner, key, ::mainDraft) { h, t -> mainFinal(lang, h, t) } }
        }
    }

    // ---------- WhatsApp voice messages ----------
    /**
     * One voice message on screen. [incoming] = shared from WhatsApp (we translate it for the traveller);
     * otherwise the traveller made it here and [file] is the translated voice ready to send.
     */
    data class Note(
        val incoming: Boolean,
        val stage: String = "",
        val lang: Lang? = null,
        val heard: String = "",
        val translation: String = "",
        val draft: Boolean = false,
        val original: java.io.File? = null,
        val file: java.io.File? = null,
        val error: String? = null,
    )
    var note by mutableStateOf<Note?>(null)
    private var noteJob: Job? = null
    private val notesDir get() = java.io.File(getApplication<Application>().cacheDir, "notes").apply { mkdirs() }

    fun closeNote() { noteJob?.cancel(); recorder?.stop(); stopSpeaking(); note = null; listeningOwner = null; micLevel = 0f }

    private fun noteError(e: Throwable?): String =
        if (!getApplication<Application>().isOnline()) "ماكو إنترنت" else geminiErrorText(e)

    /** A voice message shared from WhatsApp: the fast model shows its words at once, the accurate one confirms them. */
    fun openSharedAudio(uri: android.net.Uri, type: String?) {
        stopAll(); noteJob?.cancel()
        note = Note(incoming = true, stage = "يسمع الرسالة…")
        val key = store.geminiKey ?: run { note = Note(incoming = true, error = "ترجمة الرسائل الصوتية تحتاج مفتاح Gemini من الإعدادات"); return }
        if (!GeminiLink.usable) { note = Note(incoming = true, error = noteError(GeminiLink.error())); GeminiLink.recheck(); return }
        noteJob = viewModelScope.launch {
            val app = getApplication<Application>()
            val (bytes, name) = try {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val name = runCatching {
                        app.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                    }.getOrNull()
                    // Read no more than the limit: a very long recording (~100 MB) read whole closed the app (out of memory)
                    (app.contentResolver.openInputStream(uri)?.use { it.readAtMost(MAX_NOTE_BYTES) } ?: error("empty")) to name
                }
            } catch (e: CancellationException) { throw e } catch (_: Exception) {
                note = Note(incoming = true, error = "ما گدرت أفتح الملف الصوتي"); return@launch
            }
            if (bytes.size > MAX_NOTE_BYTES) { note = Note(incoming = true, error = "الرسالة طويلة كلش، ما تنبعث للترجمة"); return@launch }
            val mime = VoiceNote.mimeFor(type, name)
            val original = runCatching {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    java.io.File(notesDir, "incoming." + mime.substringAfter('/')).apply { writeBytes(bytes) }
                }
            }.getOrNull()
            note = Note(incoming = true, stage = "يسمع الرسالة…", original = original)
            coroutineScope {
                val accurate = if (!AccurateHearing.usable()) null
                    else async { runCatching { withTimeout(60_000) { GeminiSmart.hearNote(bytes, mime, key, GeminiSmart.HEAR_ACCURATE, store.names) } } }
                val fast = runCatching { GeminiSmart.hearNote(bytes, mime, key, GeminiSmart.HEAR_FAST, store.names) }.getOrNull()
                if (fast != null && fast.heard.isNotBlank() && accurate?.isActive == true) {
                    note = note?.copy(stage = "يتأكد…", lang = fast.lang, heard = fast.heard, translation = fast.translation, draft = true)
                }
                // A voice message is read, not spoken face to face: it keeps waiting the whole time for the sure words.
                val sure = accurate?.await()
                if (sure != null) { if (sure.isSuccess) AccurateHearing.worked() else AccurateHearing.failed() }
                val r = sure?.getOrNull()?.takeIf { it.heard.isNotBlank() } ?: fast
                if (r == null || r.heard.isBlank()) {
                    note = note?.copy(stage = "", draft = false, error = if (r != null) "ما بيها كلام واضح" else noteError(sure?.exceptionOrNull())); return@coroutineScope
                }
                note = note?.copy(stage = "", lang = r.lang, heard = r.heard, translation = r.translation, draft = false)
                remember(r.lang, r.heard, r.translation)
                addHistory(r.heard, r.translation, r.lang)
                lastSpoken[r.lang.other] = r.translation
                if (store.autoSpeak) speak(r.translation, r.lang.other)
            }
        }
    }

    /** Record Arabic; Tarjoman makes it a Persian voice message to send on WhatsApp. Tap again = done. */
    fun recordNote() {
        if (listeningOwner == "note") { recorder?.stop(); return }
        val key = store.geminiKey ?: run { say("الرسائل الصوتية تحتاج مفتاح Gemini من الإعدادات"); return }
        // say it before recording, not after the user has spoken a whole message for nothing
        if (!GeminiLink.usable) { note = Note(incoming = false, error = noteError(GeminiLink.error())); GeminiLink.recheck(); return }
        stopAll(); noteJob?.cancel()
        val r = Recorder()
        recorder = r
        listeningOwner = "note"
        note = Note(incoming = false, stage = "● يسمع… احچي بالعربي، ويوقف لحاله لمن تسكت")
        noteJob = viewModelScope.launch {
            val wav = try {
                r.record(onLevel = { micLevel = it }, onSpeech = {})
            } catch (e: CancellationException) { throw e } catch (_: Exception) { null } finally { listeningOwner = null; micLevel = 0f }
            if (wav == null) { note = Note(incoming = false, error = "ما سمعت شي، اضغط «سجّل» واحچي"); return@launch }
            runCatching { lastRecording.writeBytes(wav); hasRecording = true }
            note = Note(incoming = false, stage = "يكتب ويترجم…")
            // The fast model is enough here: the traveller sees the Arabic it heard and can record again.
            val t = runCatching { GeminiSmart.hearNote(wav, "audio/wav", key, GeminiSmart.HEAR_FAST, store.names, hint = Lang.AR) }
                .recoverCatching { GeminiSmart.hearNote(wav, "audio/wav", key, GeminiSmart.HEAR_ACCURATE, store.names, hint = Lang.AR) }
            val res = t.getOrNull()
            if (res == null || res.heard.isBlank()) { note = Note(incoming = false, error = if (res != null) "الصوت ما وضح، سجّل مرة ثانية" else noteError(t.exceptionOrNull())); return@launch }
            remember(res.lang, res.heard, res.translation)
            addHistory(res.heard, res.translation, res.lang)
            makeNoteVoice(res.heard, res.translation, res.lang.other)
        }
    }

    /** The translation on the translate screen, as a voice message. */
    fun noteFromOutput() {
        if (output.isBlank()) return
        stopAll(); noteJob?.cancel()
        if (store.geminiKey == null) { say("الرسائل الصوتية تحتاج مفتاح Gemini من الإعدادات"); return }
        val src = input.trim(); val text = output; val lang = from.other
        noteJob = viewModelScope.launch { makeNoteVoice(src, text, lang) }
    }

    /** Speaks [text] with the AI voice, saves it as .m4a and plays it once so the traveller hears what will be sent. */
    private suspend fun makeNoteVoice(heard: String, text: String, lang: Lang) {
        note = Note(incoming = false, stage = "يسوّي الصوت…", lang = lang.other, heard = heard, translation = text)
        val wavFile = speaker.aiFile(text, lang)
        if (wavFile == null) { note = note?.copy(stage = "", error = aiErrorText()); return }
        val out = java.io.File(notesDir, "tarjoman-${System.currentTimeMillis()}.m4a")
        val ok = runCatching {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                notesDir.listFiles { f -> f.name.startsWith("tarjoman-") }?.forEach { it.delete() } // keep only the newest
                VoiceNote.toM4a(wavFile.readBytes(), out)
            }
        }.isSuccess
        note = note?.copy(stage = "", file = if (ok && out.length() > 500) out else null, error = if (ok) null else "ما گدرت أسوّي الملف الصوتي")
        if (ok) speaker.playFile(out)
    }

    fun playNote(original: Boolean) {
        val f = (if (original) note?.original else note?.file) ?: return
        speakJob?.cancel()
        speakJob = viewModelScope.launch {
            // older phones cannot play WhatsApp's opus files: this used to close the app
            if (!speaker.playFile(f)) say("هذا الهاتف ما يگدر يشغّل الملف الأصلي. الترجمة موجودة فوگ")
        }
    }

    fun sendNote() {
        val f = note?.file ?: return
        runCatching { VoiceNote.share(getApplication(), f) }.onFailure { say("ما لگيت تطبيق أرسل بيه") }
    }

    // ---------- quick replies ----------
    var replies by mutableStateOf<List<GeminiSmart.Reply>>(emptyList()); private set
    private var repliesJob: Job? = null

    private fun loadReplies() {
        val key = store.geminiKey ?: return
        if (!store.quickReplies || !GeminiLink.usable) return
        repliesJob?.cancel()
        repliesJob = viewModelScope.launch {
            replies = runCatching { GeminiSmart.replies(turns.toList(), key) }.getOrDefault(emptyList())
        }
    }

    /** The traveller taps a suggested reply: the Iranian hears it in Persian. */
    fun sayReply(r: GeminiSmart.Reply) {
        replies = emptyList()
        remember(Lang.AR, r.ar, r.fa)
        addHistory(r.ar, r.fa, Lang.AR)
        lastSpoken[Lang.FA] = r.fa
        setSide(Lang.AR, ConvSide(mine(Lang.AR), r.ar)); setSide(Lang.FA, ConvSide(theirs(Lang.FA), r.fa))
        changeFrom(Lang.AR); heardArabic(null); input = r.ar; output = r.fa; engine = "رد سريع"; provisional = false; error = null
        speak(r.fa, Lang.FA)
    }

    fun dismissReplies() { repliesJob?.cancel(); replies = emptyList() }

    // ---------- speech out ----------
    fun speak(text: String, lang: Lang) {
        speakJob?.cancel()
        speakJob = viewModelScope.launch {
            val ok = speaker.speak(text, lang)
            if (!ok) say(
                when {
                    lang == Lang.FA && store.geminiKey == null -> "حتى تسمع صوت فارسي، أضف مفتاح Gemini من الإعدادات"
                    speaker.lastAiError != null -> aiErrorText()
                    else -> "ما گدرت أشغّل الصوت بدون إنترنت. استخدم «كبّر» خلّي الطرف يقرا"
                },
            )
        }
    }

    fun stopSpeaking() { speakJob?.cancel(); speaker.stop() }

    fun phraseTap(p: Phrase) { show = ShowData(p.fa, Lang.FA, p.ar); speak(p.fa, Lang.FA) }

    fun quick(q: String) { changeFrom(Lang.AR); heardArabic(null); input = q; submit() }

    // ---------- history ----------
    val history = mutableStateListOf<HistoryItem>().apply { addAll(store.loadHistory()) }

    private fun addHistory(src: String, out: String, from: Lang) {
        if (src.isBlank() || src == UNHEARD || out.isBlank()) return
        val i = history.indexOfFirst { it.src == src && it.from == from }
        val fav = if (i >= 0) history[i].fav else false
        if (i >= 0) history.removeAt(i)
        history.add(0, HistoryItem(src, out, from, System.currentTimeMillis(), fav))
        store.saveHistory(history)
    }

    /** The live turn was heard again: its history entry gets the exact words (and the corrected translation). */
    private fun replaceHistory(oldSrc: String, oldOut: String, src: String, out: String, from: Lang) {
        val i = history.indexOfFirst { it.src == oldSrc && it.out == oldOut && it.from == from }
        if (i >= 0) history.removeAt(i)
        addHistory(src, out, from) // saves
    }

    fun isFav(src: String, out: String) = history.any { it.src == src && it.out == out && it.fav }

    fun toggleFav(src: String, out: String, from: Lang) {
        if (history.none { it.src == src && it.out == out }) addHistory(src, out, from)
        val i = history.indexOfFirst { it.src == src && it.out == out }
        if (i < 0) return
        history[i] = history[i].copy(fav = !history[i].fav)
        store.saveHistory(history)
        say(if (history[i].fav) "انحفظت بالمحفوظات" else "انشالت من المحفوظات")
    }

    fun clearHistory() { history.removeAll { !it.fav }; store.saveHistory(history); say("انمسح السجل (المحفوظات بقت)") }

    // ---------- settings ----------
    var autoSpeak by mutableStateOf(store.autoSpeak); private set
    var loud by mutableStateOf(store.loud); private set
    var slow by mutableStateOf(store.slow); private set
    var live by mutableStateOf(store.live); private set
    fun changeAutoSpeak(v: Boolean) { autoSpeak = v; store.autoSpeak = v }
    fun changeLoud(v: Boolean) { loud = v; store.loud = v }
    fun changeSlow(v: Boolean) { slow = v; store.slow = v }
    fun changeLive(v: Boolean) { live = v; store.live = v }
    var smart by mutableStateOf(store.smart); private set
    var smartHearing by mutableStateOf(store.smartHearing); private set
    fun changeSmart(v: Boolean) { smart = v; store.smart = v }
    fun changeSmartHearing(v: Boolean) { smartHearing = v; store.smartHearing = v }
    var liveVoice by mutableStateOf(store.liveVoice); private set
    var quickReplies by mutableStateOf(store.quickReplies); private set
    var liveCheck by mutableStateOf(store.liveCheck); private set
    fun changeLiveCheck(v: Boolean) { liveCheck = v; store.liveCheck = v; if (!v) verifyJob?.cancel() }
    fun changeLiveVoice(v: Boolean) { liveVoice = v; store.liveVoice = v; if (!v) stopLive() }
    fun changeQuickReplies(v: Boolean) { quickReplies = v; store.quickReplies = v; if (!v) dismissReplies() }
    var cuesOn by mutableStateOf(store.cues); private set
    fun changeCues(v: Boolean) { cuesOn = v; store.cues = v; if (v) cues.listening() } // let the user hear it
    val names: String get() = store.names.joinToString("\n")
    fun changeNames(text: String) { store.names = text.split('\n', '،', ',').map { it.trim() }.filter { it.isNotEmpty() } }

    // ---------- AI voice (Gemini) ----------
    var hasKey by mutableStateOf(store.geminiKey != null); private set
    var maleVoice by mutableStateOf(store.maleVoice); private set
    var voiceTesting by mutableStateOf(false); private set
    var prefetch by mutableStateOf<Pair<Int, Int>?>(null); private set
    private val phraseTexts = PHRASES.flatMap { it.items }.map { it.fa }.distinct()
    var phrasesCached by mutableStateOf(0); private set
    val phraseCount get() = phraseTexts.size
    private fun countCached() { phrasesCached = phraseTexts.count { speaker.hasAiVoice(it, Lang.FA) } }

    fun changeMaleVoice(v: Boolean) { maleVoice = v; store.maleVoice = v; countCached() }

    fun saveKey(k: String) {
        store.geminiKey = k.ifBlank { null }
        hasKey = store.geminiKey != null
        liveFailedAt = null // a new key deserves a fresh try
        hintedFor = null
        GeminiLink.keyChanged()
        checkKeyTier()
        if (hasKey) testVoice()
    }

    fun removeKey() { store.geminiKey = null; hasKey = false; GeminiLink.keyChanged(); checkKeyTier(); say("انحذف المفتاح") }

    /** Paid or free key, which picks the accurate hearing model (see [KeyTier]). */
    var keyTier by mutableStateOf(KeyTier.Tier.UNKNOWN); private set
    private fun checkKeyTier() {
        viewModelScope.launch { KeyTier.refresh(store.geminiKey, store); keyTier = KeyTier.tier }
    }

    // ---------- Gemini connection indicator ----------
    /** The user tapped the indicator: check now and say what it means (the change itself is not announced twice). */
    @Volatile private var manualCheck = false

    fun recheckGemini() {
        if (manualCheck) return
        manualCheck = true
        viewModelScope.launch {
            val s = try { GeminiLink.checkNow() } finally { manualCheck = false }
            if (s == GeminiLink.State.OK) hintedFor = null
            say(linkText(s))
        }
    }

    /** Called on any thread when the check changes its mind. */
    private val linkListener: (GeminiLink.State, GeminiLink.State) -> Unit = { from, to ->
        if (!manualCheck) viewModelScope.launch { linkChanged(from, to) }
    }

    private fun linkChanged(from: GeminiLink.State, to: GeminiLink.State) {
        if (to == GeminiLink.State.OK) hintedFor = null
        val bad = listOf(GeminiLink.State.BLOCKED, GeminiLink.State.LOCATION, GeminiLink.State.BAD_KEY)
        val liveJustSaidIt = liveFailedAt?.let { android.os.SystemClock.elapsedRealtime() - it < 15_000 } == true
        when {
            // it stopped answering while in use (the VPN dropped): say what the app does now
            from == GeminiLink.State.OK && to in bad && !liveJustSaidIt -> { hintedFor = to; say(linkText(to)) }
            // the VPN came on
            from in bad && to == GeminiLink.State.OK -> say("رجع Gemini يشتغل ✓")
        }
    }

    fun aiErrorText(): String = geminiErrorText(speaker.lastAiError)

    fun testVoice() {
        if (voiceTesting) return
        voiceTesting = true
        viewModelScope.launch {
            val text = "سلام! من ترجمان هستم. صدای من را واضح می‌شنوید؟"
            val f = speaker.aiFile(text, Lang.FA)
            voiceTesting = false
            if (f != null) speak(text, Lang.FA) else say(aiErrorText())
        }
    }

    /** Saves the AI voice of every ready-made phrase, so they all play without internet in Iran. */
    fun prefetchPhrases() {
        if (prefetch != null) return
        if (!hasKey) { say("أضف مفتاح Gemini أولاً"); return }
        viewModelScope.launch {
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
                        failures >= 3 || !getApplication<Application>().isOnline())
                ) { say(aiErrorText()); break }
                countCached()
            }
            prefetch = null
            countCached()
            if (phrasesCached == phraseCount) say("كل أصوات العبارات محفوظة ✓ تشتغل بدون إنترنت")
        }
    }

    var offlineReady by mutableStateOf(false); private set
    var offlineDownloading by mutableStateOf(false); private set
    fun refreshOffline() { viewModelScope.launch { offlineReady = translator.offlineReady() } }
    fun downloadOffline() {
        if (offlineDownloading) return
        offlineDownloading = true
        viewModelScope.launch {
            try { translator.downloadOffline(); offlineReady = true; say("حزمة الترجمة بدون إنترنت جاهزة ✓") }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { say("ما گدرت أنزّل الحزمة، تأكد من الإنترنت") }
            finally { offlineDownloading = false }
        }
    }

    // ---------- crash report from the last run ----------
    var crashReport by mutableStateOf(CrashLog.read(app)); private set
    fun closeCrash() { CrashLog.clear(getApplication()); crashReport = null }

    // ---------- updates & what's new ----------
    val changelog: List<ChangeEntry> = Updater.changelog(app)
    var showNews by mutableStateOf(false)
    fun closeNews() { showNews = false; store.lastSeenVersion = version }
    var showSettings by mutableStateOf(false)
    var update by mutableStateOf<Updater.Release?>(null); private set
    var showUpdate by mutableStateOf(false)
    var checking by mutableStateOf(false); private set
    var downloadProgress by mutableStateOf<Float?>(null); private set

    fun checkUpdate(manual: Boolean) {
        if (checking) return
        checking = true
        viewModelScope.launch {
            try {
                val r = Updater.latest()
                if (r != null && Updater.isNewer(r.version, version)) {
                    update = r
                    if (manual) showUpdate = true
                } else if (manual) say("عندك آخر إصدار ($version) ✓")
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { if (manual) say("ما گدرت أتحقق من التحديث، تأكد من الإنترنت") }
            finally { checking = false }
        }
    }

    fun installUpdate() {
        val r = update ?: return
        if (downloadProgress != null) return
        downloadProgress = 0f
        viewModelScope.launch {
            try {
                val f = Updater.download(getApplication(), r) { p -> downloadProgress = p }
                if (!Updater.install(getApplication(), f)) say("اسمح بتثبيت التحديثات من هذا التطبيق، وبعدين اضغط «نزّل وثبّت» مرة ثانية")
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { say("فشل تنزيل التحديث، حاول مرة ثانية") }
            finally { downloadProgress = null }
        }
    }

    init {
        Iraqi.mine = Iraqi.parse(store.myWords)
        GeminiLink.onChange = linkListener
        GeminiLink.start(app) { store.geminiKey }
        if (store.lastSeenVersion != version) showNews = true // marked seen when the window is closed
        refreshOffline()
        countCached()
        checkKeyTier()
        viewModelScope.launch { delay(1500); checkUpdate(false) }
    }

    fun stopAll() { stopLive(); listener.cancel(); recJob?.cancel(); recorder?.stop(); listeningOwner = null; hearingOwner = null; micLevel = 0f; stopSpeaking() }

    override fun onCleared() {
        stopLive(); listener.cancel(); speaker.release(); cues.release()
        if (GeminiLink.onChange === linkListener) GeminiLink.onChange = null
    }
}
