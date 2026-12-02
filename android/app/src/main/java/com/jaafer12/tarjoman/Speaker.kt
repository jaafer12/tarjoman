package com.jaafer12.tarjoman

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.audiofx.LoudnessEnhancer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.security.MessageDigest
import kotlin.coroutines.resume

/** Which voice spoke a translation, shown small under the speak button. */
enum class VoiceSource(val label: String) { ELEVEN("صوت ElevenLabs"), GEMINI("صوت Gemini"), GOOGLE("صوت Google"), PHONE("صوت الهاتف") }

/** The voice that spoke [text]; [why] says in a few words why ElevenLabs was skipped for Gemini. */
data class VoiceUsed(val text: String, val source: VoiceSource, val why: String? = null) {
    val label: String get() = source.label + (why?.let { " — $it" } ?: "")
}

/**
 * Speaks a translation out loud for the other person.
 * 0) Persian with an ElevenLabs key: the ElevenLabs voice (optional, faster), then the Gemini voice.
 * 1) A natural Google voice (Persian or Arabic), saved to the phone so it replays offline.
 * 2) If that fails, the phone's own text-to-speech voice, when it has that language.
 * "Loud" mode raises media volume while speaking and adds a loudness boost.
 */
class Speaker(private val ctx: Context, private val store: Store) {
    private val _speaking = MutableStateFlow(false)
    val speaking: StateFlow<Boolean> = _speaking

    private val _lastVoice = MutableStateFlow<VoiceUsed?>(null)
    /** The voice of the last spoken translation (null while none has played). */
    val lastVoice: StateFlow<VoiceUsed?> = _lastVoice

    private val audio = ctx.getSystemService(AudioManager::class.java)
    private val cacheDir = File(ctx.cacheDir, "voice").apply { mkdirs() }
    private var player: MediaPlayer? = null
    private var enhancer: LoudnessEnhancer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    /** The playback now waiting to finish, so [stop] can end it (a released player never reports "done"). */
    private var waiting: CancellableContinuation<Boolean>? = null
    /** Bumped by every new sound and by [stop]: an older, stopped request must not keep playing or reset the state. */
    private var gen = 0
    /** The media volume before "loud" raised it, restored once the last sound ends. */
    private var savedVolume: Int? = null

    init {
        tts = TextToSpeech(ctx) { status -> ttsReady = status == TextToSpeech.SUCCESS }
    }

    /** Returns false when no voice could be played at all. */
    suspend fun speak(text: String, lang: Lang): Boolean {
        if (text.isBlank()) return true
        stop()
        val my = ++gen
        _speaking.value = true
        _lastVoice.value = null
        boostVolume()
        try {
            // 1) ElevenLabs or Gemini AI voice (saved after the first time, so it replays offline)
            for (attempt in 1..2) { // a damaged saved voice is deleted and made again once
                val v = aiVoice(text, lang) ?: break
                if (gen != my) return true // stopped while the voice was being made
                _lastVoice.value = VoiceUsed(text, v.source, v.why)
                if (play(v.file) || gen != my) return true
                v.file.delete()
            }
            if (gen != my) return true
            // 2) Google's free voice has Arabic but no Persian (it answers 400): Persian falls back to the phone's engine.
            if (lang == Lang.FA) return phoneSpeak(text, lang)
            val files = try {
                chunks(text).map { voiceFile(it, lang) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (gen != my) return true
            if (files != null) {
                _lastVoice.value = VoiceUsed(text, VoiceSource.GOOGLE)
                var played = false
                for (f in files) {
                    if (play(f)) played = true else if (gen == my) f.delete()
                    if (gen != my) return true
                }
                if (played) return true
            }
            return phoneSpeak(text, lang)
        } finally {
            if (gen == my) { restoreVolume(); _speaking.value = false }
        }
    }

    private suspend fun phoneSpeak(text: String, lang: Lang): Boolean {
        _lastVoice.value = if (hasSystemVoice(lang)) VoiceUsed(text, VoiceSource.PHONE) else null
        return systemSpeak(text, lang).also { if (!it) _lastVoice.value = null }
    }

    /**
     * Plays any audio file (the user's own recording, a voice message), without the volume boost.
     * Returns false when this phone cannot play it (older phones cannot play WhatsApp's .opus files).
     */
    suspend fun playFile(f: File): Boolean {
        stop()
        val my = ++gen
        _speaking.value = true
        try { return play(f) || gen != my } finally { if (gen == my) _speaking.value = false }
    }

    fun stop() {
        gen++
        player?.runCatching { stop(); release() }
        player = null
        enhancer?.runCatching { release() }
        enhancer = null
        tts?.stop()
        waiting?.let { if (it.isActive) it.resume(false) }
        waiting = null
        restoreVolume()
        _speaking.value = false
    }

    fun hasSystemVoice(lang: Lang): Boolean =
        ttsReady && (tts?.isLanguageAvailable(lang.locale) ?: TextToSpeech.LANG_NOT_SUPPORTED) >= TextToSpeech.LANG_AVAILABLE

    private fun chunks(t: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        for (w in t.trim().split(Regex("\\s+"))) {
            if (cur.length + w.length + 1 > 180 && cur.isNotEmpty()) { out += cur.toString(); cur.clear() }
            if (cur.isNotEmpty()) cur.append(' ')
            cur.append(w)
        }
        if (cur.isNotEmpty()) out += cur.toString()
        return out
    }

    /** Why the AI voice last failed (bad key, quota, network), for the settings screen. */
    var lastAiError: Exception? = null
        private set

    private fun aiCacheFile(text: String, lang: Lang): File =
        File(cacheDir, sha1("ai2|${lang.code}|${store.maleVoice}|${text.trim()}") + ".wav")

    private fun elevenCacheFile(text: String, lang: Lang): File =
        File(cacheDir, sha1("el1|${lang.code}|${store.maleVoice}|${text.trim()}") + ".wav")

    /** ElevenLabs speaks Persian only: the Arabic side is Iraqi, which Gemini's voice says better. */
    private fun usesEleven(lang: Lang) = lang == Lang.FA && store.elevenKey != null

    private fun File.ready() = isFile && length() > 1000

    fun hasAiVoice(text: String, lang: Lang): Boolean =
        (usesEleven(lang) && elevenCacheFile(text, lang).ready()) || aiCacheFile(text, lang).ready()

    /** Why the ElevenLabs voice last failed, for its test button. */
    var lastElevenError: Exception? = null
        private set

    /** The ElevenLabs voice only (saved like the others), or null with [lastElevenError] set. */
    suspend fun elevenFile(text: String, lang: Lang): File? {
        val f = elevenCacheFile(text, lang)
        if (f.ready()) return f
        val key = store.elevenKey ?: return null
        lastElevenError = null // a stale error must not explain this attempt
        if (!ctx.isOnline()) return null
        return try {
            writeAtomically(f, ElevenVoice.synthesize(text.trim(), lang, key, store.maleVoice))
            lastElevenError = null
            f
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            lastElevenError = e
            null
        }
    }

    /**
     * The saved AI voice for this text, or a new one: from ElevenLabs first when its key is set (Persian),
     * else or after it fails from Gemini, when a key is set and the phone is online.
     */
    suspend fun aiFile(text: String, lang: Lang): File? = aiVoice(text, lang)?.file

    private class AiVoice(val file: File, val source: VoiceSource, val why: String?)

    private suspend fun aiVoice(text: String, lang: Lang): AiVoice? {
        var why: String? = null
        if (usesEleven(lang)) {
            elevenFile(text, lang)?.let { return AiVoice(it, VoiceSource.ELEVEN, null) }
            why = ElevenVoice.shortWhy(lastElevenError)
        }
        val v = geminiFile(text, lang) ?: return null
        return AiVoice(v, VoiceSource.GEMINI, why)
    }

    private suspend fun geminiFile(text: String, lang: Lang): File? {
        val f = aiCacheFile(text, lang)
        if (f.ready()) return f
        val key = store.geminiKey ?: return lastElevenError?.let { lastAiError = it; null }
        if (!ctx.isOnline()) return null
        // Gemini does not answer on this network (Iran without a VPN): say so now instead of waiting ~10 s
        if (!GeminiLink.usable) { lastAiError = GeminiLink.error(); return null }
        return try {
            val bytes = GeminiVoice.synthesize(text.trim(), lang, key, store.maleVoice, store.slow)
            writeAtomically(f, bytes)
            lastAiError = null
            f
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            lastAiError = e
            null
        }
    }

    /** A file half-written when the app was closed would be "saved" but unplayable: write aside, then rename. */
    private fun writeAtomically(f: File, bytes: ByteArray) {
        val tmp = File(f.path + ".part")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(f)) { f.writeBytes(bytes); tmp.delete() }
    }

    private fun sha1(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    private suspend fun voiceFile(chunk: String, lang: Lang): File {
        val speed = if (store.slow) "0.6" else "1"
        val key = MessageDigest.getInstance("SHA-1").digest("${lang.code}|$speed|$chunk".toByteArray()).joinToString("") { "%02x".format(it) }
        val f = File(cacheDir, "$key.mp3")
        if (f.isFile && f.length() > 500) return f
        if (!ctx.isOnline()) error("offline")
        val url = "https://translate.google.com/translate_tts?ie=UTF-8&client=tw-ob&tl=${lang.code}&ttsspeed=$speed&q=${enc(chunk)}"
        val bytes = httpGet(url, mapOf("Referer" to "https://translate.google.com/"))
        if (bytes.size < 500) error("empty audio")
        writeAtomically(f, bytes)
        return f
    }

    /**
     * Plays one file to the end. Returns false when it cannot be played: a file the phone does not
     * support or a damaged one used to throw here and close the whole app.
     */
    private suspend fun play(f: File): Boolean = suspendCancellableCoroutine { c ->
        val mp = MediaPlayer()
        fun done(ok: Boolean) {
            runCatching { mp.release() }
            if (player === mp) { player = null; enhancer?.runCatching { release() }; enhancer = null }
            if (waiting === c) waiting = null
            if (c.isActive) c.resume(ok)
        }
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
            )
            mp.setDataSource(f.absolutePath)
            mp.prepare()
        } catch (_: Exception) {
            done(false)
            return@suspendCancellableCoroutine
        }
        player = mp
        waiting = c
        mp.setOnCompletionListener { done(true) }
        mp.setOnErrorListener { _, _, _ -> done(false); true }
        if (store.slow && f.name.endsWith(".wav")) runCatching { mp.playbackParams = mp.playbackParams.setSpeed(0.8f) }
        if (store.loud) runCatching {
            enhancer = LoudnessEnhancer(mp.audioSessionId).apply { setTargetGain(900); enabled = true }
        }
        try { mp.start() } catch (_: Exception) { done(false); return@suspendCancellableCoroutine }
        c.invokeOnCancellation { runCatching { mp.stop(); mp.release() } }
    }

    private suspend fun systemSpeak(text: String, lang: Lang): Boolean {
        val engine = tts ?: return false
        if (!hasSystemVoice(lang)) return false
        engine.language = lang.locale
        engine.setSpeechRate(if (store.slow) 0.75f else 1f)
        return suspendCancellableCoroutine { c ->
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) { if (c.isActive) c.resume(true) }
                override fun onStop(id: String?, interrupted: Boolean) { if (c.isActive) c.resume(true) } // stopped by the user
                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) { if (c.isActive) c.resume(false) }
            })
            engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "t" + System.nanoTime())
            c.invokeOnCancellation { engine.stop() }
        }
    }

    private fun boostVolume() {
        if (!store.loud || savedVolume != null) return
        runCatching {
            val cur = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val target = (max * 0.9).toInt()
            if (cur < target) { audio.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0); savedVolume = cur }
        }
    }

    private fun restoreVolume() {
        val v = savedVolume ?: return
        savedVolume = null
        runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0) }
    }

    fun release() {
        stop()
        tts?.shutdown()
    }
}
