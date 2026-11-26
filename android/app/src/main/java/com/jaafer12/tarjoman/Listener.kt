package com.jaafer12.tarjoman

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/** Speech-to-text with live partial results. Call from the main thread. */
class Listener(private val ctx: Context) {
    interface Callbacks {
        fun onPartial(text: String)
        fun onFinal(text: String)
        fun onError(message: String)
        fun onState(listening: Boolean)
    }

    private var rec: SpeechRecognizer? = null
    var owner: String? = null
        private set

    val available: Boolean get() = SpeechRecognizer.isRecognitionAvailable(ctx)

    fun start(lang: Lang, owner: String, cb: Callbacks) {
        stop()
        this.owner = owner
        val r = SpeechRecognizer.createSpeechRecognizer(ctx)
        rec = r
        var lastPartial = ""
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = cb.onState(true)
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
            override fun onPartialResults(partialResults: Bundle?) {
                val t = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (t.isNotBlank()) { lastPartial = t; cb.onPartial(t) }
            }
            override fun onResults(results: Bundle?) {
                val t = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().ifBlank { lastPartial }
                finish()
                if (t.isNotBlank()) cb.onFinal(t)
            }
            override fun onError(error: Int) {
                finish()
                if (lastPartial.isNotBlank() && error in listOf(SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT)) {
                    cb.onFinal(lastPartial); return
                }
                cb.onError(
                    when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "ما سمعت شي، حاول مرة ثانية"
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "المايك يحتاج إنترنت، أو نزّل لغة الكلام من إعدادات Google"
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "اسمح للتطبيق يستخدم المايك"
                        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "هاللغة ما مدعومة بمايك هذا الهاتف"
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "المايك مشغول، حاول بعد ثانية"
                        SpeechRecognizer.ERROR_CLIENT -> return
                        else -> "خطأ بالمايك ($error)"
                    },
                )
            }
            private fun finish() {
                cb.onState(false)
                r.destroy()
                if (rec === r) { rec = null; this@Listener.owner = null }
            }
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang.speechTag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, lang.speechTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, ctx.packageName)
        }
        r.startListening(intent)
    }

    /** Stops listening; the last words still arrive in onFinal. */
    fun stop() {
        rec?.stopListening()
    }

    fun cancel() {
        rec?.run { cancel(); destroy() }
        rec = null
        owner = null
    }
}
