package com.jaafer12.tarjoman

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch

data class ShowData(val text: String, val lang: Lang, val original: String = "")

/** One half of the conversation screen: what its owner reads, in their language. */
data class ConvSide(val caption: String = "", val text: String = "", val provisional: Boolean = false)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    val store = Store(app)
    private val translator = Translator(app, store)
    val speaker = Speaker(app, store)
    private val listener = Listener(app)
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

    /** Gemini is used for meaning-aware translation and hearing when the user has a key and is online. */
    private fun smartReady() = store.geminiKey != null && store.smart && getApplication<Application>().isOnline()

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
            if (commit) { addHistory(text.trim(), r.text, from); remember(from, text.trim(), r.text) }
            else hJob = viewModelScope.launch { delay(2500); addHistory(text.trim(), r.text, from); remember(from, text.trim(), r.text) }
            if (speakAfter && store.autoSpeak) speak(r.text, from.other)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Translator.Failed) {
            error = if (e.offline) "ماكو إنترنت. نزّل حزمة الترجمة بدون نت من الإعدادات، أو استخدم العبارات الجاهزة." else "ما گدرت أترجم هسه، حاول مرة ثانية."
        } finally {
            busy = false
        }
    }

    fun clearInput() { input = ""; output = ""; engine = ""; error = null }

    // ---------- microphone ----------
    val micAvailable: Boolean get() = listener.available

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
                say("ما گدرت أفتح المايك"); null
            } finally {
                listeningOwner = null; micLevel = 0f
            }
            if (wav == null) { say("ما سمعت شي، احچي بعد ما تضغط المايك"); return@launch }
            runCatching { lastRecording.writeBytes(wav); hasRecording = true }
            hearingOwner = owner
            hearingStage = if (lang == Lang.AR) "يكتب كلامك…" else "در حال نوشتن…"
            try {
                coroutineScope {
                    val accurate = async { runCatching { withTimeout(35_000) { GeminiSmart.transcribe(wav, lang, key, GeminiSmart.HEAR_ACCURATE) } } }
                    val fast = async { runCatching { GeminiSmart.transcribe(wav, lang, key, GeminiSmart.HEAR_FAST) } }
                    val quick = fast.await().getOrNull()
                    if (!quick.isNullOrBlank() && accurate.isActive) {
                        hearingStage = if (lang == Lang.AR) "يتأكد من كلامك…" else "در حال بررسی…"
                        val draft = runCatching { translator.translate(quick, lang, smart = true, context = turns.toList()).text }.getOrDefault("")
                        if (accurate.isActive) onDraft(quick, draft)
                    }
                    val sure = accurate.await()
                    val heard = sure.getOrNull()?.takeIf { it.isNotBlank() } ?: quick
                    if (heard.isNullOrBlank()) {
                        val e = sure.exceptionOrNull() ?: fast.await().exceptionOrNull()
                        say(
                            when (e) {
                                null -> "الصوت ما وضح، قرّب الهاتف من فمك واحچي مرة ثانية"
                                is GeminiVoice.KeyException -> "مفتاح Gemini غلط أو مو مفعّل"
                                is GeminiVoice.QuotaException -> "خلصت الحصة المجانية هسه، جرّب بعد شوية"
                                else -> "ما گدرت أوصل لـ Gemini، تأكد من الإنترنت"
                            },
                        )
                        return@coroutineScope
                    }
                    hearingStage = if (lang == Lang.AR) "يترجم…" else "در حال ترجمه…"
                    val t = translator.translate(heard, lang, smart = true, context = turns.toList()).text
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
        speakJob = viewModelScope.launch { speaker.playFile(lastRecording) }
    }

    fun mainMic() {
        // smart mode, or a smart recording already running (so a second tap stops it)
        if (smartHearingReady() || recJob?.isActive == true) {
            val lang = from
            smartListen(
                lang, "main",
                onDraft = { heard, t -> input = heard; output = t; engine = "مسودة…"; provisional = true; error = null },
                onFinal = { heard, t ->
                    input = heard; output = t; engine = "Gemini ذكي"; provisional = false; error = null
                    addHistory(heard, t, lang)
                    if (store.autoSpeak) speak(t, lang.other)
                },
            )
            return
        }
        if (listeningOwner == "main") { listener.stop(); return }
        speaker.stop()
        val lang = from
        listener.start(lang, "main", object : Listener.Callbacks {
            override fun onPartial(text: String) {
                input = text
                tJob?.cancel(); tJob = viewModelScope.launch { delay(200); translateNow(partial = true) }
            }
            override fun onFinal(text: String) {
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

    fun convMic(lang: Lang) {
        val owner = "conv-" + lang.code
        if (smartHearingReady() || recJob?.isActive == true) {
            val other = lang.other
            val mine = if (lang == Lang.AR) "أنت حچيت:" else "شما گفتید:"
            val theirs = if (other == Lang.FA) "طرف مقابل می‌گوید:" else "الطرف الثاني يگول:"
            smartListen(
                lang, owner,
                onDraft = { heard, t -> setSide(lang, ConvSide(mine, heard, true)); setSide(other, ConvSide(theirs, t, true)) },
                onFinal = { heard, t ->
                    setSide(lang, ConvSide(mine, heard)); setSide(other, ConvSide(theirs, t))
                    lastSpoken[other] = t
                    addHistory(heard, t, lang)
                    speak(t, other) // the other person always hears it
                },
            )
            return
        }
        if (listeningOwner == owner) { listener.stop(); return }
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

    fun quick(q: String) { changeFrom(Lang.AR); input = q; submit() }

    // ---------- history ----------
    val history = mutableStateListOf<HistoryItem>().apply { addAll(store.loadHistory()) }

    private fun addHistory(src: String, out: String, from: Lang) {
        if (src.isBlank() || out.isBlank()) return
        val i = history.indexOfFirst { it.src == src && it.from == from }
        val fav = if (i >= 0) history[i].fav else false
        if (i >= 0) history.removeAt(i)
        history.add(0, HistoryItem(src, out, from, System.currentTimeMillis(), fav))
        store.saveHistory(history)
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
        if (hasKey) testVoice()
    }

    fun removeKey() { store.geminiKey = null; hasKey = false; say("انحذف المفتاح") }

    fun aiErrorText(): String = when (speaker.lastAiError) {
        is GeminiVoice.KeyException -> "مفتاح Gemini غلط أو مو مفعّل"
        is GeminiVoice.QuotaException -> "خلصت الحصة المجانية هسه، جرّب بعد شوية"
        else -> "ما گدرت أوصل لـ Gemini، تأكد من الإنترنت"
    }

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
            for ((i, t) in todo.withIndex()) {
                prefetch = i to todo.size
                if (speaker.aiFile(t, Lang.FA) == null) {
                    if (speaker.lastAiError is GeminiVoice.QuotaException) { delay(20_000); speaker.aiFile(t, Lang.FA) }
                    if (speaker.lastAiError is GeminiVoice.KeyException || !getApplication<Application>().isOnline()) { say(aiErrorText()); break }
                }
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
        if (store.lastSeenVersion != version) showNews = true // marked seen when the window is closed
        refreshOffline()
        countCached()
        viewModelScope.launch { delay(1500); checkUpdate(false) }
    }

    fun stopAll() { listener.cancel(); recJob?.cancel(); recorder?.stop(); listeningOwner = null; hearingOwner = null; micLevel = 0f; stopSpeaking() }

    override fun onCleared() { listener.cancel(); speaker.release() }
}
