package com.jaafer12.tarjoman

import android.app.Application
import androidx.compose.runtime.getValue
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

/** What the full screen shows: [title] replaces the language name on top ("می‌خوام برم به این آدرس"). */
data class ShowData(val text: String, val lang: Lang, val original: String = "", val title: String = "")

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
    fun toast(m: String) = say(m)

    val history = HistoryBook(store, ::say)
    private val chatFile = java.io.File(app.filesDir, "chats.json")
    private val chatSaver = java.util.concurrent.Executors.newSingleThreadExecutor()
    /** The saved conversations (the chats screen). */
    val chats = ChatBook(
        load = { runCatching { chatFile.takeIf { it.exists() }?.readText() }.getOrNull() },
        save = { s -> chatSaver.execute { runCatching { val tmp = java.io.File(chatFile.path + ".tmp"); tmp.writeText(s); tmp.renameTo(chatFile) } } },
    )
    val updates = UpdateCenter(app, store, viewModelScope, ::say)
    val prep = TravelPrep(app, store, speaker, translator, viewModelScope, ::say)
    /** «رحلتي إلى إيران»: places shared from Instagram, TikTok, photos and videos. */
    val trip = TripCenter(app, store, viewModelScope, ::say)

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
            val r = translator.translate(text, from, smart = smart && smartReady(), context = turns.toList(), scene = scene(), names = chatNames())
            output = r.text; engine = r.engine; provisional = partial; error = null
            if (partial) return
            if (commit) { history.add(text.trim(), r.text, from); remember(from, text.trim(), r.text); learnFix(text) }
            else hJob = viewModelScope.launch { delay(2500); history.add(text.trim(), r.text, from); remember(from, text.trim(), r.text); learnFix(text) }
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
            hearAndTranslate(wav, lang, owner, key, onDraft = onDraft, onFinal = onFinal)
        }
    }

    /** The accurate hearing model, or null when this key has none or it keeps failing (see [AccurateGate]). */
    private fun accurateHearing(): String? = GeminiSmart.HEAR_ACCURATE?.takeIf { AccurateHearing.usable() }

    /** The careful path: on a paid key two models hear the recording, on a free one the fast model; then Gemini translates the words. */
    private suspend fun hearAndTranslate(
        wav: ByteArray, lang: Lang, owner: String, key: String,
        backup: Boolean = true,
        onDraft: (heard: String, translation: String) -> Unit,
        onFinal: (heard: String, translation: String) -> Unit,
    ) {
        run {
            hearingOwner = owner
            hearingStage = if (lang == Lang.AR) "يكتب كلامك…" else "در حال نوشتن…"
            try {
                coroutineScope {
                    // Left out for a few minutes after it failed twice in a row (see AccurateGate).
                    val accurate = accurateHearing()?.let { m ->
                        async { runCatching { withTimeout(35_000) { GeminiSmart.transcribe(wav, lang, key, m, chatNames()) } } }
                    }
                    val fast = async { runCatching { GeminiSmart.transcribe(wav, lang, key, GeminiSmart.HEAR_FAST, chatNames()) } }
                    var first = fast.await()
                    if (backup && accurate == null && GeminiSmart.worthBackup(first.exceptionOrNull()))
                        first = runCatching { GeminiSmart.transcribe(wav, lang, key, GeminiSmart.HEAR_BACKUP, chatNames()) }
                    val quick = first.getOrNull()
                    val quickAt = SystemClock.elapsedRealtime()
                    var draft = ""
                    if (!quick.isNullOrBlank() && accurate?.isActive == true) {
                        hearingStage = if (lang == Lang.AR) "يتأكد من كلامك…" else "در حال بررسی…"
                        draft = runCatching { translator.translate(quick, lang, smart = true, context = turns.toList(), scene = scene(), names = chatNames()).text }.getOrDefault("")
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
                        val e = sure?.exceptionOrNull() ?: first.exceptionOrNull()
                        say(if (e == null) "الصوت ما وضح، قرّب الهاتف من فمك واحچي مرة ثانية" else geminiErrorText(e))
                        return@coroutineScope
                    }
                    hearingStage = if (lang == Lang.AR) "يترجم…" else "در حال ترجمه…"
                    // The accurate model heard the same words: the draft is already their translation. Asking again
                    // costs a request (free keys get few a minute) and a second or two of waiting.
                    val t = if (draft.isNotBlank() && sameWords(heard, quick)) draft
                        else translator.translate(heard, lang, smart = true, context = turns.toList(), scene = scene(), names = chatNames()).text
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
        history.add(heard, t, lang)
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
    private val arHello = ConvSide("أنا · العربية", "اضغط المايك واحچي، والترجمة تنقرى بصوت فارسي للطرف الثاني")
    private val faHello = ConvSide("طرف مقابل · فارسی", "سلام! برای صحبت، دکمه را بزنید")
    var convAr by mutableStateOf(arHello); private set
    var convFa by mutableStateOf(faHello); private set
    private var convJob: Job? = null
    private val lastSpoken = mutableMapOf<Lang, String>()

    private fun mine(lang: Lang) = if (lang == Lang.AR) "أنت حچيت:" else "شما گفتید:"
    private fun theirs(other: Lang) = if (other == Lang.FA) "طرف مقابل می‌گوید:" else "الطرف الثاني يگول:"
    private fun convDraft(lang: Lang, heard: String, t: String) {
        setSide(lang, ConvSide(mine(lang), heard, true)); setSide(lang.other, ConvSide(theirs(lang.other), t, true))
        chats.draft = ChatMessage(lang, heard, t, 0)
    }
    private fun convFinal(lang: Lang, heard: String, t: String, spoken: Boolean = false) {
        setSide(lang, ConvSide(mine(lang), heard)); setSide(lang.other, ConvSide(theirs(lang.other), t))
        lastSpoken[lang.other] = t
        history.add(heard, t, lang)
        chats.add(lang, heard, t)
        if (!spoken) speak(t, lang.other) { yourTurn(lang.other) } // the other person always hears it
        else yourTurn(lang.other)
    }

    fun convMic(lang: Lang) {
        faceTurn = null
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
            val r = translator.translate(text, lang, smart = !partial && smartReady(), context = turns.toList(), scene = scene(), names = chatNames())
            val other = lang.other
            setSide(other, ConvSide(if (other == Lang.FA) "طرف مقابل می‌گوید:" else "الطرف الثاني يگول:", r.text, partial))
            if (partial) chats.draft = ChatMessage(lang, text, r.text, 0)
            else {
                remember(lang, text, r.text)
                lastSpoken[other] = r.text
                history.add(text, r.text, lang)
                chats.add(lang, text, r.text)
                if (lang == Lang.FA) loadReplies()
                speak(r.text, other) { yourTurn(other) } // the other person always hears it
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            chats.draft = null
            say(if ((e as? Translator.Failed)?.offline == true) "ماكو إنترنت، ما گدرت أترجم" else "ما گدرت أترجم هسه، حاول مرة ثانية")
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
        }, externalSpeaking = { speaker.speaking.value }, target = faceTarget(owner))
        interp = li
        if (owner == "hands" && store.cues) { li.muteFor(300); cues.listening() }
        li.start()
    }

    fun stopLive() { interp?.stop() }

    /**
     * Face to face, one person's button: the language to translate into, so Live Translate can be used.
     * Off (null) for now. Tested 2026-12-07 on 9 clips with the app's own setups: Live Translate got 3 of 6
     * Iraqi → Persian right (التكسي وكف → "the weather hurts", الجامع → university) and dropped the pharmacy
     * from a Persian sentence; gemini-3.1-flash-live-preview got all 9. Its Persian was also reported wrong
     * by a user after 2.9.4. To turn it back on (once it hears Iraqi dialect better): inFace and "conv-ar" → FA, "conv-fa" → AR.
     */
    @Suppress("UNUSED_PARAMETER")
    private fun faceTarget(owner: String): Lang? = null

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
        Telemetry.count("hands_free")
        startLive("hands", continuous = true)
    }

    private fun liveProgress(owner: String, heard: String, said: String) {
        if (replies.isNotEmpty()) replies = emptyList()
        // Someone is already speaking again: a late correction of the old sentence would only confuse.
        if (verifyJob?.isActive == true) { verifyJob?.cancel(); verifying = false }
        // Face to face, Live Translate only translates into one language, so the button says who speaks.
        val from = faceTarget(owner)?.other ?: LiveInterpreter.spokenLang(heard, said)
        val heard = if (LiveInterpreter.misheard(heard)) UNHEARD else heard // English letters for Arabic speech: hide them
        if (owner == "main") {
            input = heard; output = said; engine = "مباشر"; provisional = true; error = null
        } else {
            setSide(from, ConvSide(mine(from), heard, true))
            if (said.isNotEmpty()) setSide(from.other, ConvSide(theirs(from.other), said, true))
            chats.draft = ChatMessage(from, heard, said, 0)
        }
    }

    private fun liveTurn(owner: String, heard: String, said: String, from: Lang, wav: ByteArray?) {
        // When the live hearing wrote nothing or English letters, "…" stands in until the recording is heard again.
        val h = if (heard.isBlank() || LiveInterpreter.misheard(heard)) UNHEARD else heard
        if (wav != null) { lastLive = from to wav; canRedo = true; runCatching { lastRecording.writeBytes(wav); hasRecording = true } }
        // Rarely the live voice answers in English: redo that turn with the accurate hearing instead.
        val latin = said.count { it in 'A'..'Z' || it in 'a'..'z' }
        if (latin > said.count { it in '؀'..'ۿ' }) {
            if (wav != null) { say("الترجمة الفورية طلعت غلط، يعيدها بدقة…"); redoAccurate(conv = owner != "main", liveWrong = true) }
            return
        }
        if (h != UNHEARD) remember(from, h, said)
        if (owner == "main") {
            changeFrom(from)
            heardArabic(if (from == Lang.AR && h != UNHEARD) h else null)
            input = h; output = said; engine = "Gemini مباشر"; provisional = false; error = null
            history.add(h, said, from)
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
        // No check on a free key, or while the accurate model is paused (it kept failing): it would only time out.
        val sureModel = if (store.liveCheck) accurateHearing() else null
        val check = sureModel != null
        val names = chatNames()
        verifyJob?.cancel()
        verifyJob = viewModelScope.launch {
            verifying = check
            try {
                coroutineScope {
                    val accurate = sureModel?.let { m ->
                        async { runCatching { withTimeout(30_000) { GeminiSmart.transcribe(wav, from, key, m, names) } } }
                    }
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
                    history.replace(shown, live, sure, fixed, from)
                    lastSpoken[from.other] = fixed
                    canRedo = false
                    if (owner == "main") { input = sure; if (from == Lang.AR) heardArabic(sure); output = fixed; engine = "تصحيح تلقائي"; provisional = false }
                    else { chats.replace(from, shown, live, sure!!, fixed); setSide(from, ConvSide(mine(from), sure)); setSide(from.other, ConvSide(if (from.other == Lang.FA) "اصلاح شد:" else "تصحيح:", fixed)) }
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
        history.replace(old, live, words, live, from)
        if (owner == "main") {
            if (output != live) return // a newer sentence is on screen
            input = words; if (from == Lang.AR) heardArabic(words)
            if (sure) engine = "Gemini مباشر ✓ متأكد"
        } else {
            setSide(from, ConvSide(mine(from) + if (sure) " ✓" else "", words))
            chats.replace(from, old, live, words, live)
        }
    }

    /**
     * Runs the last live turn through the careful hearing (for prices and names that matter).
     * If the hearing is busy, the live translation stays and the button comes back: the rough backup model turned a
     * right "شكد الكروة" into "شوكت الكروة" here. It is used only when the live translation is known to be wrong ([liveWrong]).
     */
    fun redoAccurate(conv: Boolean, liveWrong: Boolean = false) {
        val (lang, wav) = lastLive ?: return
        val key = store.geminiKey ?: return
        if (hearingOwner != null) return
        if (!GeminiLink.usable) { say(linkText(GeminiLink.state.value)); GeminiLink.recheck(); return }
        if (!handsFree) stopLive() // hands-free keeps listening; the mic is muted while the answer plays
        stopSpeaking()
        canRedo = false
        val owner = if (conv) "conv-" + lang.code else "main"
        recJob = viewModelScope.launch {
            var done = false
            if (conv) hearAndTranslate(wav, lang, owner, key, backup = liveWrong, { h, t -> convDraft(lang, h, t) }, { h, t -> done = true; convFinal(lang, h, t) })
            else { changeFrom(lang); hearAndTranslate(wav, lang, owner, key, backup = liveWrong, ::mainDraft) { h, t -> done = true; mainFinal(lang, h, t) } }
            if (!done) canRedo = true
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
                val accurate = accurateHearing()?.let { m ->
                    async { runCatching { withTimeout(60_000) { GeminiSmart.hearNote(bytes, mime, key, m, store.names) } } }
                }
                // No rough backup model here: it turned "2 million a night" into "2 million for two nights", and the traveller can't tell.
                val first = runCatching { GeminiSmart.hearNote(bytes, mime, key, GeminiSmart.HEAR_FAST, store.names) }
                val fast = first.getOrNull()
                if (fast != null && fast.heard.isNotBlank() && accurate?.isActive == true) {
                    note = note?.copy(stage = "يتأكد…", lang = fast.lang, heard = fast.heard, translation = fast.translation, draft = true)
                }
                // A voice message is read, not spoken face to face: it keeps waiting the whole time for the sure words.
                val sure = accurate?.await()
                if (sure != null) { if (sure.isSuccess) AccurateHearing.worked() else AccurateHearing.failed() }
                val r = sure?.getOrNull()?.takeIf { it.heard.isNotBlank() } ?: fast
                if (r == null || r.heard.isBlank()) {
                    note = note?.copy(stage = "", draft = false, error = if (r != null) "ما بيها كلام واضح" else noteError(sure?.exceptionOrNull() ?: first.exceptionOrNull())); return@coroutineScope
                }
                note = note?.copy(stage = "", lang = r.lang, heard = r.heard, translation = r.translation, draft = false)
                remember(r.lang, r.heard, r.translation)
                history.add(r.heard, r.translation, r.lang)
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
                .recoverCatching { GeminiSmart.hearNote(wav, "audio/wav", key, GeminiSmart.HEAR_ACCURATE ?: GeminiSmart.HEAR_BACKUP, store.names, hint = Lang.AR) }
            val res = t.getOrNull()
            if (res == null || res.heard.isBlank()) { note = Note(incoming = false, error = if (res != null) "الصوت ما وضح، سجّل مرة ثانية" else noteError(t.exceptionOrNull())); return@launch }
            remember(res.lang, res.heard, res.translation)
            history.add(res.heard, res.translation, res.lang)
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
            replies = runCatching { GeminiSmart.replies(turns.toList(), key, scene()) }.getOrDefault(emptyList())
        }
    }

    /** The traveller taps a suggested reply: the Iranian hears it in Persian. */
    fun sayReply(r: GeminiSmart.Reply) {
        replies = emptyList()
        remember(Lang.AR, r.ar, r.fa)
        history.add(r.ar, r.fa, Lang.AR)
        chats.add(Lang.AR, r.ar, r.fa)
        lastSpoken[Lang.FA] = r.fa
        setSide(Lang.AR, ConvSide(mine(Lang.AR), r.ar)); setSide(Lang.FA, ConvSide(theirs(Lang.FA), r.fa))
        changeFrom(Lang.AR); heardArabic(null); input = r.ar; output = r.fa; engine = "رد سريع"; provisional = false; error = null
        speak(r.fa, Lang.FA)
    }

    fun dismissReplies() { repliesJob?.cancel(); replies = emptyList() }

    // ---------- speech out ----------
    fun speak(text: String, lang: Lang, after: (() -> Unit)? = null) {
        speakJob?.cancel()
        speakJob = viewModelScope.launch {
            val ok = speaker.speak(text, lang)
            after?.invoke()
            if (!ok) say(
                when {
                    lang == Lang.FA && store.geminiKey == null && store.elevenKey == null -> "حتى تسمع صوت فارسي، أضف مفتاح Gemini من الإعدادات"
                    speaker.lastAiError != null -> aiErrorText()
                    else -> "ما گدرت أشغّل الصوت بدون إنترنت. استخدم «كبّر» خلّي الطرف يقرا"
                },
            )
        }
    }

    fun stopSpeaking() { speakJob?.cancel(); speaker.stop() }

    fun phraseTap(p: Phrase) { show = ShowData(p.fa, Lang.FA, p.ar); speak(p.fa, Lang.FA) }

    // ---------- prices: the figure big for the seller, and in dinar at the traveller's own rate ----------
    var tomanPerDinar by mutableStateOf(store.tomanPerDinar); private set
    /** From "100 ألف دينار = X تومان": the toman the traveller got for 100,000 dinar. */
    fun changeRate(tomanFor100k: Long?) {
        val r = tomanFor100k?.takeIf { it > 0 }?.let { it / 100_000.0 }
        tomanPerDinar = r; store.tomanPerDinar = r
    }
    fun showMoney(a: PersianMoney.Amount) {
        Telemetry.count("money_show")
        show = ShowData(PersianMoney.persian(a), Lang.FA, PersianMoney.describe(a, tomanPerDinar), title = "قیمتش اینه؟")
    }

    // ---------- my places: the hotel and other addresses in Persian, for the taxi, without internet ----------
    val places = androidx.compose.runtime.mutableStateListOf<Place>().apply { addAll(store.places) }
    fun savePlace(p: Place) {
        val i = places.indexOfFirst { it.id == p.id }
        if (i >= 0) places[i] = p else places.add(0, p)
        store.places = places.toList()
    }
    fun deletePlace(p: Place) { places.removeAll { it.id == p.id }; store.places = places.toList() }
    fun showPlace(p: Place) {
        Telemetry.count("place_show")
        show = ShowData(p.fa, Lang.FA, listOf(p.name, p.note).filter { it.isNotBlank() }.joinToString(" · "), title = "می‌خوام برم به این آدرس 👇")
        speak("می‌خوام برم به این آدرس: " + p.fa, Lang.FA)
    }
    /** Arabic written in the address box, in Persian (needs internet, or the offline pack). */
    suspend fun toPersian(ar: String): String? = runCatching { translator.translate(ar, Lang.AR, smart = smartReady(), scene = "an address to show a taxi driver").text }.getOrNull()?.takeIf { it.isNotBlank() }

    fun quick(q: String) { changeFrom(Lang.AR); heardArabic(null); input = q; submit() }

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
    var showSaying by mutableStateOf(store.showSaying); private set
    fun changeShowSaying(v: Boolean) { showSaying = v; store.showSaying = v }

    /** How to say a Persian sentence in Arabic letters, filled in as Gemini answers (see [GeminiSmart.pronounce]). */
    val sayings = androidx.compose.runtime.mutableStateMapOf<String, String>()
    private val sayingAsked = mutableSetOf<String>()

    /** Asked by each Persian translation on screen; answers once per sentence and remembers it on the phone. */
    fun askSaying(fa: String) {
        val t = fa.trim()
        if (!showSaying || t.isEmpty() || t in sayings || t in sayingAsked) return
        store.memo(Lang.FA, "pr1|$t")?.let { sayings[t] = it; return }
        val key = store.geminiKey ?: return
        if (!GeminiLink.usable) return
        sayingAsked += t
        viewModelScope.launch {
            val s = runCatching { GeminiSmart.pronounce(t, key) }.getOrNull()
            if (!s.isNullOrBlank()) { sayings[t] = s; store.putMemo(Lang.FA, "pr1|$t", s) }
            else sayingAsked -= t // try again when it is shown next time
        }
    }

    /** A mic asked for from outside the app (home-screen widget, quick-settings tile), waiting for the screen. */
    var quickMic by mutableStateOf<Lang?>(null)

    /** Opens a chat (the one in use if it is recent, otherwise a new one) and starts listening in [lang]. */
    fun startQuickMic(lang: Lang) {
        Telemetry.count("quick_mic")
        quickMic = null
        val c = chats.current
        if (c == null || System.currentTimeMillis() - c.updated > 30 * 60_000L) {
            if (c != null) leaveChat()
            newChat(Topic.NONE, "")
        } else stopAll()
        convMic(lang)
    }

    var cuesOn by mutableStateOf(store.cues); private set
    fun changeCues(v: Boolean) { cuesOn = v; store.cues = v; if (v) cues.listening() } // let the user hear it
    val names: String get() = store.names.joinToString("\n")
    fun changeNames(text: String) { store.names = text.split('\n', '،', ',').map { it.trim() }.filter { it.isNotEmpty() } }

    // ---------- AI voice (Gemini) ----------
    var hasKey by mutableStateOf(store.geminiKey != null); private set
    var maleVoice by mutableStateOf(store.maleVoice); private set
    var voiceTesting by mutableStateOf(false); private set

    fun changeMaleVoice(v: Boolean) { maleVoice = v; store.maleVoice = v; prep.countCached() }

    /** [test] speaks a Persian sentence with the new key. */
    fun saveKey(k: String, test: Boolean = true) {
        store.geminiKey = k.ifBlank { null }
        hasKey = store.geminiKey != null
        liveFailedAt = null // a new key deserves a fresh try
        hintedFor = null
        GeminiLink.keyChanged()
        checkKeyTier()
        if (hasKey && test) testVoice()
    }

    fun removeKey() { store.geminiKey = null; hasKey = false; GeminiLink.keyChanged(); checkKeyTier(); say("انحذف المفتاح") }

    // ---------- optional ElevenLabs Persian voice ----------
    var hasElevenKey by mutableStateOf(store.elevenKey != null); private set
    var elevenTesting by mutableStateOf(false); private set

    fun saveElevenKey(k: String) {
        store.elevenKey = k.ifBlank { null }
        hasElevenKey = store.elevenKey != null
        prep.countCached()
        if (hasElevenKey) testEleven()
    }

    fun removeElevenKey() {
        store.elevenKey = null; hasElevenKey = false; prep.countCached()
        say(if (store.geminiKey != null) "انحذف مفتاح ElevenLabs. الصوت الفارسي يرجع لـ Gemini" else "انحذف مفتاح ElevenLabs")
    }

    /** Speaks a Persian sentence with ElevenLabs itself, so a wrong key or empty credit shows here, not mid-conversation. */
    fun testEleven() {
        if (elevenTesting) return
        elevenTesting = true
        viewModelScope.launch {
            val text = "سلام! من ترجمان هستم. صدای من را واضح می‌شنوید؟"
            val f = speaker.elevenFile(text, Lang.FA)
            elevenTesting = false
            if (f != null) speak(text, Lang.FA) else say(geminiErrorText(speaker.lastElevenError ?: java.io.IOException()).let {
                if (speaker.lastElevenError == null) "ماكو إنترنت" else it
            })
        }
    }

    /** Paid or free key, which picks the accurate hearing model (see [KeyTier]). */
    var keyTier by mutableStateOf(KeyTier.Tier.UNKNOWN); private set
    private fun checkKeyTier() {
        viewModelScope.launch { KeyTier.refresh(store.geminiKey, store); keyTier = KeyTier.tier }
    }

    // ---------- Gemini connection indicator ----------
    /** The user tapped the indicator: check now and say what it means (the change itself is not announced twice). */
    @Volatile private var manualCheck = false

    /** The first opening of the app; its key check speaks for itself, so the change is not announced too. */
    val welcome: WelcomeCenter = WelcomeCenter(
        store, viewModelScope, saveKey = { saveKey(it, test = false) },
        checkKey = { manualCheck = true; try { GeminiLink.checkNow() } finally { manualCheck = false } },
        onDone = updates::closeNews,
    )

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

    // ---------- crash report from the last run ----------
    var crashReport by mutableStateOf(CrashLog.read(app)); private set
    fun closeCrash() { CrashLog.clear(getApplication()); crashReport = null }

    var showSettings by mutableStateOf(false)
    /** The "my usage today" screen: what the Gemini key spent (see [Usage]). */
    var showUsage by mutableStateOf(false)

    init {
        Usage.init(app)
        Iraqi.mine = Iraqi.parse(store.myWords)
        GeminiLink.onChange = linkListener
        GeminiLink.start(app) { store.geminiKey }
        prep.refreshOffline()
        prep.countCached()
        checkKeyTier()
        viewModelScope.launch { delay(1500); updates.checkUpdate(false) }
    }

    // ---------- chats ----------
    /** The open chat's setting, for Gemini ("" outside a chat or without a topic). */
    private fun scene(): String = chats.current?.topic?.scene.orEmpty()
    /** The traveller's saved names plus the open chat's other person. */
    private fun chatNames(): List<String> = store.names + listOfNotNull(chats.current?.other?.takeIf { it.isNotBlank() })

    /** Gemini remembers the open chat: its last exchanges are the context for the next translation. */
    private fun chatContext() {
        turns.clear()
        chats.current?.messages?.filter { it.heard != UNHEARD }?.takeLast(10)?.forEach { remember(it.from, it.heard, it.translation) }
        replies = emptyList(); repliesJob?.cancel(); canRedo = false
    }

    fun newChat(topic: Topic, other: String) { stopAll(); chats.create(topic, other); chats.visible = true; chatContext() }
    fun openChat(id: Long) { stopAll(); chats.open(id); chats.visible = true; chatContext() }
    fun leaveChat() {
        stopAll()
        chats.current?.takeIf { it.messages.isEmpty() }?.let { chats.delete(it.id) } // opened and left without a word
        chats.close(); turns.clear(); replies = emptyList() }
    // ---------- face to face: its own tab, the phone between two people ----------
    /** The tab is on screen: what is said is saved to a chat of its own without leaving the tab. */
    fun enterFace() { chats.background = true; inFace = true }
    fun leaveFace() { stopAll(); chats.background = false; inFace = false; faceTurn = null }
    private var inFace = false
    /** Face to face: whose turn it is to answer, lit up on their half once the translation was read out to them. */
    var faceTurn by mutableStateOf<Lang?>(null); private set
    private fun yourTurn(l: Lang) {
        if (!inFace) return
        faceTurn = l
        cues.turn()
    }
    /** A new conversation: the halves are cleared and the next turn starts another saved chat. */
    fun freshFace() {
        stopAll(); chats.backgroundId = null; turns.clear(); replies = emptyList(); canRedo = false
        convAr = arHello; convFa = faHello; faceTurn = null; Telemetry.count("face_new")
    }
    val faceHasMessages: Boolean get() = chats.backgroundId?.let { id -> chats.chats.any { it.id == id && it.messages.isNotEmpty() } } == true
    /** The written conversation, as bubbles; back returns to the tab. */
    fun faceMessages() { chats.backgroundId?.let { openChat(it) } }

    fun deleteChat(id: Long) { if (chats.currentId == id) leaveChat(); chats.delete(id) }

    fun replayMessage(m: ChatMessage) = speak(m.translation, m.from.other)
    fun showMessage(m: ChatMessage) { Telemetry.count("show_screen"); show = ShowData(m.translation, m.from.other, m.heard) }
    /** A chat message's translation as a voice message to send on WhatsApp. */
    fun noteFromMessage(m: ChatMessage) {
        stopAll(); noteJob?.cancel()
        if (store.geminiKey == null) { say("الرسائل الصوتية تحتاج مفتاح Gemini من الإعدادات"); return }
        noteJob = viewModelScope.launch { makeNoteVoice(m.heard, m.translation, m.from.other) }
    }

    // ---------- one message reworked: checked again, or said more politely ----------
    /** The time of the message being reworked, so its bubble shows it is busy. */
    var reworking by mutableStateOf<Long?>(null); private set

    /** Gemini checks a message's translation against what was said (with the chat as context) and fixes it if wrong. */
    fun fixTranslation(m: ChatMessage) = rework(m) { key ->
        val ctx = chats.current?.messages.orEmpty().filter { it.ts < m.ts && it.heard != UNHEARD }.takeLast(6).map { Turn(it.from, it.heard, it.translation) }
        val fixed = GeminiSmart.check(m.heard, m.translation, m.from, key, chatNames(), ctx, scene(), asked = true)
        if (fixed == null) say("الترجمة صحيحة ✓")
        fixed
    }

    /** The traveller's Persian said again with the courtesy Iranians expect. */
    fun politer(m: ChatMessage) = rework(m) { key -> GeminiSmart.politer(m.heard, m.translation, key, scene()) }

    private fun rework(m: ChatMessage, work: suspend (String) -> String?) {
        if (m.heard == UNHEARD || reworking != null) return
        val key = store.geminiKey ?: run { say("هذي تحتاج مفتاح Gemini من الإعدادات"); return }
        if (!GeminiLink.usable) { say("Gemini مو واصل هسه. شغّل الإنترنت أو VPN وحاول مرة ثانية"); return }
        stopSpeaking()
        reworking = m.ts
        viewModelScope.launch {
            try {
                // Google's "busy" (503) comes and goes within seconds: one quiet retry before telling the user
                val t = (try { work(key) } catch (e: java.io.IOException) {
                    if (e.message?.startsWith("HTTP 5") != true) throw e
                    delay(2000); work(key)
                })?.trim()?.trim('"', '«', '»')
                if (!t.isNullOrBlank() && t != m.translation) {
                    chats.replace(m.from, m.heard, m.translation, m.heard, t)
                    history.replace(m.heard, m.translation, m.heard, t, m.from)
                    speak(t, m.from.other) // the other person hears the better one
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("Tarjoman", "rework failed: $e")
                say(geminiErrorText(e))
            } finally {
                reworking = null
            }
        }
    }

    /** A message picked from the search: the chat scrolls to it and lights it up. */
    var jumpTo by mutableStateOf<Long?>(null)
    fun openAt(chatId: Long, ts: Long) { Telemetry.count("search_open"); openChat(chatId); jumpTo = ts }

    // ---------- helping improve the app (see Telemetry) ----------
    /** The terms of use, shown once after "what's new": anonymous counts and crash reports are part of them. */
    var askTerms by mutableStateOf(Telemetry.available && !store.termsAccepted); private set
    fun acceptTerms() {
        store.termsAccepted = true; askTerms = false
        Telemetry.accepted()
    }

    /** The message whose translation the user just marked wrong: asked whether to send it. */
    var rating by mutableStateOf<ChatMessage?>(null); private set
    fun rate(m: ChatMessage, good: Boolean) {
        if (good) { Telemetry.rate(m, good = true, send = false, topic = topicCode()); say("شكراً! 👍") }
        else rating = m
    }
    fun sendRating(send: Boolean) {
        val m = rating ?: return
        rating = null
        Telemetry.rate(m, good = false, send = send, topic = topicCode())
        say(if (send) "وصلت، شكراً. راح نستفاد منها بتحسين الترجمة" else "تمام، انسجلت")
    }
    fun cancelRating() { rating = null }
    private fun topicCode() = chats.current?.topic?.code.orEmpty()

    fun stopAll() { stopLive(); listener.cancel(); recJob?.cancel(); recorder?.stop(); listeningOwner = null; hearingOwner = null; micLevel = 0f; stopSpeaking() }

    override fun onCleared() {
        stopLive(); listener.cancel(); speaker.release(); cues.release()
        if (GeminiLink.onChange === linkListener) GeminiLink.onChange = null
    }
}
