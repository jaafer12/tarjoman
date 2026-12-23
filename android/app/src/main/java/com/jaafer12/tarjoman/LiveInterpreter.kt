package com.jaafer12.tarjoman

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.NoiseSuppressor
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.sqrt

/**
 * Voice-to-voice interpreter on Gemini Live: the phone streams the microphone, Gemini translates
 * Iraqi Arabic <-> Persian and speaks the translation back about a second after the speaker stops.
 * One session handles both directions (it hears which language is spoken).
 *
 * Tested (noisy test voices): Iraqi→Persian and Persian→Iraqi with names kept (میدان آزادی = ساحة آزادي),
 * first audio ~1 s after speech ends, ~0.6 s when the user taps stop. It hears less exactly than the
 * slow two-pass hearing, so the app keeps "redo accurately" next to every live turn.
 *
 * [continuous] = hands-free conversation: keeps listening turn after turn until [stop].
 * Otherwise one turn: listen, translate, speak, close.
 */
class LiveInterpreter(
    private val ctx: Context,
    private val key: String,
    private val store: Store,
    private val continuous: Boolean,
    private val events: Events,
    /** True while the app plays other audio (quick replies), so the mic does not translate it back. */
    private val externalSpeaking: () -> Boolean = { false },
    /**
     * One turn whose direction is known (face to face: whose button was pressed): the language to translate into.
     * Then Gemini Live Translate is tried first, the model made for interpreting, and the usual live models after it.
     */
    private val target: Lang? = null,
) {
    /** The models to try, best first. */
    private val models = if (target != null && !continuous) listOf(TRANSLATE_MODEL) + MODELS else MODELS
    /** The current model is Live Translate: it speaks while the person is still talking and sends no "turn complete". */
    private val translating get() = models[modelIndex] == TRANSLATE_MODEL

    interface Events {
        fun onState(state: State) {}
        fun onLevel(level: Float) {}
        /** Running text of what is being heard / said in the current turn. */
        fun onProgress(heard: String, said: String) {}
        /** A finished turn. [from] is the language that was spoken; [wav] is the speaker's audio. */
        fun onTurn(heard: String, said: String, from: Lang, wav: ByteArray?) {}
        fun onError(message: String) {}
        /** The live connection never opened (network blocks or stalls it). [reason] is short, for the user to report. */
        fun onConnectFailed(reason: String) {}
    }

    enum class State { CONNECTING, LISTENING, SPEAKING, CLOSED }

    private val main = Handler(Looper.getMainLooper())
    private fun ui(block: () -> Unit) = main.post(block)

    @Volatile private var active = true
    @Volatile private var micOn = true
    @Volatile private var ws: WebSocket? = null
    @Volatile private var ready = false
    @Volatile private var playEndAt = 0L // uptime ms when queued translation audio finishes
    private var modelIndex = 0
    private var reconnects = 0
    private var startedAt = SystemClock.uptimeMillis()
    @Volatile private var gotAnything = false
    /** The user tapped "done": the mic thread sends the end once connected, after the words kept while connecting. */
    @Volatile private var endWanted = false

    private val heard = StringBuilder()
    private val said = StringBuilder()
    private val turnAudio = ByteArrayOutputStream()
    private val lock = Any()
    private var finishing: Runnable? = null

    private val playQueue = LinkedBlockingQueue<ByteArray>()
    private var track: AudioTrack? = null
    private var enhancer: LoudnessEnhancer? = null
    private val audio = ctx.getSystemService(AudioManager::class.java)
    private var savedVolume: Int? = null

    fun start() {
        ui { events.onState(State.CONNECTING) }
        connect()
        // Seen on a real phone (Zain Iraq): the connection hung on "…" for ~10 s and then gave up silently.
        // If it is not open in 7 s, stop waiting so the app can switch to the normal way of hearing.
        main.postDelayed({ if (active && !gotAnything) connectFailed("timeout") }, CONNECT_LIMIT_MS)
        // An error in these threads would close the whole app (some phones refuse the mic while
        // "Hey Google" or another app holds it), so any failure ends the session with a message instead.
        thread(name = "live-mic") {
            try { micLoop() } catch (t: Throwable) { close(MIC_BUSY) }
        }
        thread(name = "live-play") {
            try { playLoop() } catch (t: Throwable) { close("ما گدرت أشغّل الصوت على هذا الهاتف") }
        }
    }

    /** One-turn mode: the user tapped "done talking", so translate now without waiting for silence. */
    fun endTurn() {
        if (continuous) return
        micOn = false
        // Not sent from here: tapped while still connecting, the end went out before the setup message,
        // the server closed the session, and the app said "no connection, turn on VPN" on a good network.
        endWanted = true
    }

    fun stop() = close(null)

    /** Sends silence for [ms]: the app's own signal sound must not be heard as speech and translated. */
    fun muteFor(ms: Long) { muteUntil = SystemClock.uptimeMillis() + ms }
    @Volatile private var muteUntil = 0L

    val isActive get() = active

    // ---------------- connection ----------------

    private fun dbg(m: String) { if (BuildConfig.DEBUG) android.util.Log.d("LiveInterp", m) }

    private fun connect() {
        ready = false
        dbg("connect " + models[modelIndex])
        // Debug builds only: a "live_block" file in the cache simulates a network that stalls the connection.
        val blocked = BuildConfig.DEBUG && (java.io.File(ctx.cacheDir, "live_block").isFile || GeminiLink.testBlocked)
        // Debug builds only: "live_slow" makes connecting take 3 s more, like a slow VPN.
        testDelayMs = if (BuildConfig.DEBUG && java.io.File(ctx.cacheDir, "live_slow").isFile) 3000L else 0L
        val req = try {
            Request.Builder()
                .url(
                    if (blocked) "wss://10.255.255.1/stall"
                    else "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent",
                )
                .header("x-goog-api-key", key)
                .build()
        } catch (e: IllegalArgumentException) { // a key with characters a header cannot carry
            close("مفتاح Gemini بيه رموز غلط. احذفه من الإعدادات والصقه مرة ثانية"); return
        }
        ws = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) { webSocket.send(setup()) }
            override fun onMessage(webSocket: WebSocket, text: String) { if (webSocket == ws) runCatching { handle(text) } }
            override fun onMessage(webSocket: WebSocket, bytes: okio.ByteString) { if (webSocket == ws) runCatching { handle(bytes.utf8()) } }
            // The server ending the session arrives here, not in onClosed (that comes only after we close too).
            // Without this, a wrong key, used-up quota or Iran's blocked location waited 7 s and showed "timeout".
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                gone(webSocket, code, reason)
                runCatching { webSocket.close(1000, null) }
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { gone(webSocket, code, reason) }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                gone(webSocket, response?.code ?: -1, (t.message ?: "") + " " + t.javaClass.simpleName)
            }
        })
    }

    /** The current socket ended: handled once, even when both "closing" and "closed" arrive. */
    @Volatile private var goneSocket: WebSocket? = null
    private fun gone(webSocket: WebSocket, code: Int, reason: String) {
        synchronized(lock) {
            if (webSocket != ws || webSocket === goneSocket) return
            goneSocket = webSocket
        }
        dropped(code, reason)
    }

    private fun dropped(code: Int, reason: String) {
        dbg("dropped $code $reason")
        if (!active) return
        ready = false
        when {
            // the key is fine, only this model has no free tier on its project: the next model may have one
            reason.contains("free tier", true) && !gotAnything && modelIndex < models.lastIndex -> { modelIndex++; connect() }
            reason.contains("free tier", true) -> close("الترجمة الفورية ما تشتغل بهذا المفتاح المجاني. استخدم زر المايك العادي")
            code == 401 || code == 403 || reason.contains("API key", true) -> {
                GeminiLink.failed(GeminiVoice.KeyException())
                close("مفتاح Gemini غلط أو مو مفعّل")
            }
            reason.contains("prepayment", true) || reason.contains("credits are depleted", true) -> close(NO_CREDIT)
            // Live Translate refused for any other reason (its own quota, a setting it does not take, not on this key):
            // the usual live model may still answer. Iran's blocked location and a wrong key are handled above.
            translating && !gotAnything && !reason.contains("location", true) -> {
                Telemetry.count("live_translate_fallback")
                modelIndex++; connect()
            }
            // this model is busy or its own quota is used up: another one may still answer
            !gotAnything && modelIndex < models.lastIndex && (
                code == 429 || code == 503 || code == 1011 || code == 1013 || reason.contains("quota", true) ||
                    reason.contains("exhausted", true) || reason.contains("high demand", true) || reason.contains("unavailable", true) || reason.contains("overloaded", true)
                ) && !reason.contains("location", true) -> {
                Telemetry.count("live_model_fallback")
                modelIndex++; connect()
            }
            reason.contains("quota", true) || reason.contains("exhausted", true) || code == 429 -> close("خلصت الحصة المجانية هسه، جرّب بعد شوية")
            // the newest model may be missing on some keys: try the next one before giving up
            // Google refuses Iran's internet: no other model or retry helps, only a VPN
            reason.contains("location", true) -> {
                GeminiLink.failed(GeminiVoice.LocationException())
                close(GEMINI_LOCATION)
            }
            !gotAnything && modelIndex < models.lastIndex && (code == 1008 || reason.contains("model", true) || reason.contains("not found", true)) -> {
                modelIndex++; connect()
            }
            !ctx.isOnline() -> close("ماكو إنترنت")
            // never opened at all: the network blocks or stalls it, so let the app use the normal way
            !gotAnything -> connectFailed(
                when {
                    code >= 1000 -> "$code ${reason.take(40)}".trim() // closed by the server, with its reason
                    code > 0 -> "HTTP $code"
                    else -> reason.trim().substringAfterLast(' ').ifEmpty { "error" }
                },
            )
            // sessions last ~10 minutes: hands-free mode quietly opens a new one (only once it has worked)
            continuous && reconnects < 20 -> { reconnects++; main.postDelayed({ if (active) connect() }, 600) }
            else -> close(if (!continuous) null else "انقطع الاتصال بـ Gemini، حاول مرة ثانية")
        }
    }

    private fun connectFailed(reason: String) {
        if (!active) return
        val socket = ws
        close(null, connectFailure = reason)
        runCatching { socket?.cancel() }
    }

    private fun setup(): String {
        val voice = if (store.maleVoice) "Charon" else "Kore"
        if (translating && target != null) return translateSetup(target, voice)
        val s = JSONObject()
            .put("model", "models/" + models[modelIndex])
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt(store.names)))))
            // Only Arabic and Persian are spoken here. Without saying so, the transcription often heard Iraqi
            // dialect as English, Turkish or Spanish ("This means drop off.", "Es mi jefa."), and the
            // translation went wrong with it. Tested on both live models: with these codes it stayed in Arabic.
            .put("inputAudioTranscription", JSONObject().put("languageCodes", JSONArray().put("ar").put("fa")))
            .put("outputAudioTranscription", JSONObject())
            .put(
                "generationConfig",
                JSONObject().put("responseModalities", JSONArray().put("AUDIO"))
                    .put("speechConfig", JSONObject().put("voiceConfig", JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", voice)))),
            )
            // Street noise must not cut the translation off; 0.8 s of quiet ends a turn.
            .put(
                "realtimeInputConfig",
                JSONObject().put("activityHandling", "NO_INTERRUPTION")
                    .put("automaticActivityDetection", JSONObject().put("silenceDurationMs", 800)),
            )
        return JSONObject().put("setup", s).toString()
    }

    /**
     * Tested (6 clips, Iraqi and Tehran Persian): without the instruction its Arabic came out Egyptian ("ده بكام؟ أنا عايز اتنين")
     * and an Iraqi price became toman; with it, "أريد اثنين" and dinar. All 12 sessions answered on free keys on a day
     * the accurate hearing model was busy every time, and the translation ended ~1.7 s after the speaker stopped.
     */
    private fun translateSetup(to: Lang, voice: String): String {
        val rule = if (to == Lang.AR)
            "Translate into Iraqi Arabic (Baghdadi dialect), the way people speak in Iraq. Use Iraqi words, not Egyptian or formal Arabic."
        else
            "Translate into natural everyday spoken Tehran Persian."
        val names = store.names
        val text = rule + " Keep names as names and numbers exactly as said. Never add or change a currency." +
            (if (names.isNotEmpty()) " Names the traveller uses: " + names.joinToString("، ") + "." else "")
        val s = JSONObject()
            .put("model", "models/$TRANSLATE_MODEL")
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", text))))
            .put("inputAudioTranscription", JSONObject().put("languageCodes", JSONArray().put(to.other.code)))
            .put("outputAudioTranscription", JSONObject())
            .put(
                "generationConfig",
                JSONObject().put("responseModalities", JSONArray().put("AUDIO"))
                    .put("speechConfig", JSONObject().put("voiceConfig", JSONObject().put("prebuiltVoiceConfig", JSONObject().put("voiceName", voice))))
                    // false: speech already in the target language (its own voice coming back into the mic) stays silent
                    .put("translationConfig", JSONObject().put("targetLanguageCode", to.code).put("echoTargetLanguage", false)),
            )
        return JSONObject().put("setup", s).toString()
    }

    /** Live Translate: when the last words or audio came from the server, to tell when the turn is over. */
    @Volatile private var lastReplyAt = 0L
    @Volatile private var quietFrom = 0L

    /** Live Translate never says "turn complete": the turn ends once the person is quiet and nothing more comes back. */
    private fun watchTranslateEnd() {
        main.postDelayed(object : Runnable {
            override fun run() {
                if (!active || !translating) return
                val now = SystemClock.uptimeMillis()
                val spoke = synchronized(lock) { heard.isNotEmpty() || said.isNotEmpty() }
                val quiet = !micOn || (quietFrom > 0 && now - quietFrom > TRANSLATE_QUIET_MS)
                if (spoke && quiet && now - lastReplyAt > TRANSLATE_QUIET_MS && now >= playEndAt && finishing == null) scheduleFinish()
                else main.postDelayed(this, 250)
            }
        }, 250)
    }

    private fun handle(text: String) {
        val d = runCatching { JSONObject(text) }.getOrNull() ?: return
        if (d.has("setupComplete")) {
            ready = true; gotAnything = true; reconnects = 0
            GeminiLink.worked()
            if (translating) { Telemetry.count("live_translate"); watchTranslateEnd() }
            ui { events.onState(State.LISTENING) }
            return
        }
        if (d.has("goAway") && continuous) { // the server is about to end the session: start a fresh one
            main.post { if (active) { ws?.close(1000, null); connect() } }
            return
        }
        val sc = d.optJSONObject("serverContent") ?: return
        var changed = false
        synchronized(lock) {
            sc.optJSONObject("inputTranscription")?.optString("text")?.let { if (it.isNotEmpty()) { heard.append(it); changed = true } }
            sc.optJSONObject("outputTranscription")?.optString("text")?.let { if (it.isNotEmpty()) { said.append(it); changed = true } }
        }
        // Live Translate keeps sending empty transcripts and silent audio every second while the session is open:
        // only real words or sound count as "still translating" (seen on the emulator: the turn never ended).
        if (changed) lastReplyAt = SystemClock.uptimeMillis()
        sc.optJSONObject("modelTurn")?.optJSONArray("parts")?.let { parts ->
            for (i in 0 until parts.length()) {
                val data = parts.getJSONObject(i).optJSONObject("inlineData")?.optString("data") ?: continue
                val pcm = Base64.decode(data, Base64.DEFAULT)
                if (pcm.isEmpty()) continue
                if (translating) {
                    if (silent(pcm)) { heardBytes.addAndGet(pcm.size.toLong()); continue } // paid for, but nothing to play
                    lastReplyAt = SystemClock.uptimeMillis()
                }
                val now = SystemClock.uptimeMillis()
                playEndAt = maxOf(playEndAt, now) + pcm.size * 1000L / (OUT_RATE * 2)
                heardBytes.addAndGet(pcm.size.toLong())
                playQueue.put(pcm)
                ui { events.onState(State.SPEAKING) }
            }
        }
        if (changed) {
            val h: String; val s: String
            synchronized(lock) { h = heard.toString(); s = said.toString() }
            ui { events.onProgress(h.trim(), s.trim()) }
        }
        if (sc.optBoolean("turnComplete")) scheduleFinish()
    }

    /** Audio with nothing in it: Live Translate streams silence between sentences. */
    private fun silent(pcm: ByteArray): Boolean {
        var peak = 0
        var i = 0
        while (i + 1 < pcm.size) {
            val v = kotlin.math.abs(((pcm[i].toInt() and 0xff) or (pcm[i + 1].toInt() shl 8)).toShort().toInt())
            if (v > peak) peak = v
            i += 2
        }
        return peak < 300
    }

    /** Waits for the spoken translation to finish (and late transcript pieces), then reports the turn. */
    private fun scheduleFinish() {
        main.post {
            finishing?.let { main.removeCallbacks(it) }
            val r = Runnable { finishTurn() }
            finishing = r
            main.postDelayed(r, maxOf(0L, playEndAt - SystemClock.uptimeMillis()) + 500)
        }
    }

    /** Audio sent to and received from Gemini since the last count, for [Usage]. */
    private val sentBytes = java.util.concurrent.atomic.AtomicLong()
    private val heardBytes = java.util.concurrent.atomic.AtomicLong()
    private fun countUsage() = Usage.live(sentBytes.getAndSet(0) / (IN_RATE * 2.0), heardBytes.getAndSet(0) / (OUT_RATE * 2.0), translate = translating)

    private fun finishTurn() {
        countUsage()
        finishing = null
        if (!active) return
        if (SystemClock.uptimeMillis() < playEndAt) { scheduleFinish(); return }
        val h: String; val s: String; val wav: ByteArray?
        synchronized(lock) {
            h = heard.toString().trim(); s = said.toString().trim()
            heard.setLength(0); said.setLength(0)
            wav = if (turnAudio.size() > IN_RATE) Recorder.wav(turnAudio.toByteArray(), IN_RATE) else null
            turnAudio.reset()
        }
        if (s.isNotEmpty()) {
            val from = if (translating && target != null) target.other else spokenLang(h, s)
            events.onTurn(h, if (from == Lang.FA) toArabicLetters(s) else s, from, wav)
        }
        when {
            continuous -> events.onState(State.LISTENING)
            // nothing translated: say so instead of closing without a word
            s.isEmpty() && playEndAt == 0L -> close(if (h.isEmpty()) NOTHING_HEARD else "ما طلعت ترجمة، عيد الجملة مرة ثانية")
            else -> close(null)
        }
    }

    private fun close(error: String?, connectFailure: String? = null) {
        dbg("close $error $connectFailure")
        if (!active) return
        active = false
        ready = false
        countUsage()
        finishing?.let { main.removeCallbacks(it) }
        runCatching { ws?.close(1000, null) }
        ws = null
        playQueue.clear(); playQueue.put(ByteArray(0)) // wakes the player so it ends
        ui {
            if (error != null) events.onError(error)
            events.onLevel(0f)
            events.onState(State.CLOSED)
            if (connectFailure != null) events.onConnectFailed(connectFailure)
        }
    }

    // ---------------- microphone ----------------

    @SuppressLint("MissingPermission") // the UI asks for the microphone first
    private fun micLoop() {
        val minBuf = AudioRecord.getMinBufferSize(IN_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        // VOICE_COMMUNICATION turns on the phone's echo cancelling, so it does not hear its own translation
        val rec = runCatching {
            AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, IN_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, IN_RATE))
        }.getOrNull()
        if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) { rec?.release(); close("ما گدرت أفتح المايك"); return }
        val aec = if (AcousticEchoCanceler.isAvailable()) runCatching { AcousticEchoCanceler.create(rec.audioSessionId)?.apply { enabled = true } }.getOrNull() else null
        val ns = if (NoiseSuppressor.isAvailable()) runCatching { NoiseSuppressor.create(rec.audioSessionId)?.apply { enabled = true } }.getOrNull() else null
        val chunk = ShortArray(IN_RATE / 10) // 100 ms, as the Live API recommends
        val bytes = ByteArray(chunk.size * 2)
        val zero = ByteArray(chunk.size * 2)
        val pending = ArrayDeque<ByteArray>()
        var quietSince = SystemClock.uptimeMillis()
        // Debug builds only: a test recording (16 kHz PCM) in the cache stands in for the microphone,
        // so the whole path can be tested on an emulator. It is used once and deleted.
        val fake = java.io.File(ctx.cacheDir, "live_test.pcm").takeIf { BuildConfig.DEBUG && it.isFile }
            ?.let { f -> f.readBytes().also { f.delete() } }
        var fakePos = 0
        var failures = 0
        var endSent = false
        try {
            rec.startRecording()
            if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) { close(MIC_BUSY); return }
            while (active) {
                var n = rec.read(chunk, 0, chunk.size)
                // a mic that only returns errors used to spin here, stuck on "listening"
                if (n < 0) { if (++failures > 20) { close(MIC_BUSY); break }; Thread.sleep(50); continue }
                failures = 0
                if (fake != null && n > 0) {
                    for (i in 0 until n) {
                        val j = fakePos + 2 * i
                        chunk[i] = if (j + 1 < fake.size) ((fake[j].toInt() and 0xff) or (fake[j + 1].toInt() shl 8)).toShort() else 0
                    }
                    fakePos += n * 2
                    if (fakePos > fake.size + IN_RATE * 2 * 20) n = 0
                }
                if (n == 0) { Thread.sleep(20); continue }
                var sum = 0.0
                for (i in 0 until n) {
                    val v = chunk[i].toInt(); sum += v * v
                    bytes[2 * i] = v.toByte(); bytes[2 * i + 1] = (v shr 8).toByte()
                }
                val rms = sqrt(sum / n)
                val now = SystemClock.uptimeMillis()
                // Half-duplex: while a translation plays, send silence so it is not translated back.
                // Not with Live Translate: it speaks while the person is still talking, and muting then lost their next words.
                // Its own voice coming back is in the target language, which it does not repeat.
                val muted = !micOn || (!translating && now < playEndAt + 350) || now < muteUntil || externalSpeaking()
                ui { events.onLevel(if (muted) 0f else (rms / 6000).toFloat().coerceIn(0f, 1f)) }
                val out = (if (muted) zero else bytes).copyOf(n * 2)
                // People start talking the moment they tap: keep what they say while connecting, send it once ready.
                pending.addLast(out)
                while (pending.size > 80) pending.removeFirst() // 8 s at most
                val socket = ws
                if (ready && socket != null) while (pending.isNotEmpty()) {
                    // take the chunk first: with no socket the queue must still empty (it once spun forever here)
                    val chunkBytes = pending.removeFirst()
                    sentBytes.addAndGet(chunkBytes.size.toLong())
                    val data = Base64.encodeToString(chunkBytes, Base64.NO_WRAP)
                    socket.send(
                        JSONObject().put(
                            "realtimeInput",
                            JSONObject().put("audio", JSONObject().put("data", data).put("mimeType", "audio/pcm;rate=$IN_RATE")),
                        ).toString(),
                    )
                }
                if (endWanted && !endSent && ready && socket != null) {
                    endSent = true
                    socket.send(JSONObject().put("realtimeInput", JSONObject().put("audioStreamEnd", true)).toString())
                    // If nothing comes back (nothing was said), close and say so.
                    main.postDelayed({ if (active && heard.isEmpty() && said.isEmpty() && playQueue.isEmpty()) close(NOTHING_HEARD) }, 5000)
                }
                if (!muted) synchronized(lock) {
                    turnAudio.write(bytes, 0, n * 2)
                    if (turnAudio.size() > IN_RATE * 2 * 30) { // keep the last 30 s only
                        val all = turnAudio.toByteArray(); turnAudio.reset(); turnAudio.write(all, all.size - IN_RATE * 2 * 20, IN_RATE * 2 * 20)
                    }
                }
                // One-turn mode gives up when nobody speaks.
                if (rms > 700) { quietSince = now; quietFrom = 0L } else if (quietFrom == 0L) quietFrom = now
                if (!continuous && micOn && heard.isEmpty() && now - quietSince > 8000 && now - startedAt > 8000) {
                    close(NOTHING_HEARD)
                }
            }
        } finally {
            runCatching { rec.stop() }
            aec?.release(); ns?.release()
            rec.release()
        }
    }

    // ---------------- speaker ----------------

    private fun playLoop() {
        val minBuf = AudioTrack.getMinBufferSize(OUT_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val t = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(OUT_RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(maxOf(minBuf, OUT_RATE)) // 0.5 s
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        track = t
        if (store.loud) {
            enhancer = runCatching { LoudnessEnhancer(t.audioSessionId).apply { setTargetGain(900); enabled = true } }.getOrNull()
            savedVolume = runCatching {
                val cur = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                val target = (audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) * 0.9).toInt()
                if (cur < target) { audio.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0); cur } else null
            }.getOrNull()
        }
        try {
            t.play()
            while (active) {
                val pcm = playQueue.poll(200, TimeUnit.MILLISECONDS) ?: continue
                if (pcm.isEmpty() || !active) break
                t.write(pcm, 0, pcm.size)
            }
        } finally {
            runCatching { t.pause(); t.flush(); t.stop() }
            enhancer?.release()
            t.release()
            savedVolume?.let { v -> runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0) } }
        }
    }

    companion object {
        /**
         * Best first. Live 1 against 3.1 Flash Live in the app (2026-12-23): equal on single sentences (8 each, clean and
         * with noise), but over two hands-free conversations (16 turns each) Live 1 cut two translations short and once
         * said the previous one again; 3.1 did neither. So Live 1 is the backup when 3.1 is busy or out of quota.
         * 3.8 Live mis-heard short Iraqi questions.
         */
        val MODELS = listOf("gemini-3.1-flash-live-preview", "gemini-live-1", "gemini-3.8-live")
        /** Made for interpreting; needs the target language, so only for turns whose direction is known. */
        const val TRANSLATE_MODEL = "gemini-4-live-translate"
        /** Quiet this long, with nothing new from the server, ends a Live Translate turn. */
        const val TRANSLATE_QUIET_MS = 1500L
        const val IN_RATE = 16000
        const val OUT_RATE = 24000

        const val CONNECT_LIMIT_MS = 7000L

        const val MIC_BUSY = "المايك مشغول أو ما يشتغل هسه. سكّر التطبيقات اللي تستخدم المايك وحاول مرة ثانية"
        const val NOTHING_HEARD = "ما سمعت شي، احچي بعد ما تضغط المايك"

        /**
         * IPv4 addresses first: on mobile networks whose IPv6 does not really work, the connection
         * library waits out a whole timeout on IPv6 before trying IPv4 (the "…" that hung for 10 s).
         */
        private val ipv4First = object : okhttp3.Dns {
            override fun lookup(hostname: String): List<java.net.InetAddress> {
                if (testDelayMs > 0) Thread.sleep(testDelayMs)
                return okhttp3.Dns.SYSTEM.lookup(hostname).sortedBy { it is java.net.Inet6Address }
            }
        }
        @Volatile private var testDelayMs = 0L

        private val client by lazy {
            OkHttpClient.Builder()
                .dns(ipv4First)
                .connectTimeout(4, TimeUnit.SECONDS)
                .pingInterval(20, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .build()
        }

        /** Tested wording: names said as names, numbers never changed, Iraqi words understood. */
        fun prompt(names: List<String>): String = buildString {
            append(
                """
                You are a live voice interpreter between an Iraqi traveller and Iranians. You never answer, comment or chat: you only translate.
                Only two languages exist in this conversation: Arabic and Persian. Never speak English or any other language.
                - When you hear Arabic (Iraqi dialect), say its translation in natural everyday Tehran Persian (فارسی).
                - When you hear Persian, say its translation in clear Iraqi Arabic (العربية).
                Translate the full meaning, not word by word. Say only the translation, nothing else. If you hear only noise, say nothing.
                Names: recognise proper names the way a human interpreter does - people, hotels, streets, squares, shrines, shops, banks, cities. Never translate a name word by word: say it as a name, in the other language's usual form if it has one (امام رضا = الإمام الرضا، میدان آزادی = ساحة آزادي، بانک ملی = بنك ملي), otherwise as it sounds. Titles stay polite (آقای رضایی = السيد رضائي، حاج = حجي).
                Numbers and prices: repeat them exactly as heard, with the currency (تومان / ریال / دينار). Never change a number.
                """.trimIndent(),
            )
            append('\n').append(Iraqi.WORDS).append(Iraqi.mineText())
            // Tested on 40 noisy Iraqi clips: with the example sentences 36 were translated right, without 34; each
            // way made its own mistakes (without: الكيا → "the property owner"; with: التوت رجلي → "broke"), so about even.
            append('\n').append(Iraqi.EXAMPLES)
            append("\nWhen translating Persian into Arabic: ").append(GeminiSmart.PERSIAN_IDIOMS)
            if (names.isNotEmpty()) append("\nNames the traveller uses (people, hotel, places): ").append(names.joinToString("، ")).append('.')
        }

        // Letters and common words found only in one of the two languages (\b does not see Arabic letters).
        private val faMarks = Regex("[یکپژ‌]|(?<!\\p{L})(است|می|که|را|برای|هست|من|شما|چی)(?!\\p{L})")
        private val arMarks = Regex("[يكةىأإ]|(?<!\\p{L})ال|(?<!\\p{L})(اريد|شكد|هسه|اكو|ماكو|وين|شنو|زين|هذا|هاي|بس|عيني)(?!\\p{L})")

        /** Which language was spoken: from the heard text and, the other way round, the translation. */
        fun spokenLang(heard: String, said: String): Lang {
            fun score(s: String) = faMarks.findAll(s).count() - arMarks.findAll(s).count()
            return if (score(heard) - score(said) > 0) Lang.FA else Lang.AR
        }

        /**
         * The live hearing sometimes writes Arabic or Persian speech in English or German letters
         * ("الدوش ما بيه ماي حار" → "Dash may be my heart"), though the translation itself is usually right.
         */
        fun misheard(heard: String): Boolean {
            val latin = heard.count { it in 'A'..'Z' || it in 'a'..'z' }
            return latin > 0 && latin >= heard.count { it in '؀'..'ۿ' }
        }

        /** The Live voice sometimes writes Arabic with Persian letters (سید رضایی): fix the text for reading. */
        fun toArabicLetters(s: String) = s.replace('ی', 'ي').replace('ک', 'ك')
    }
}
