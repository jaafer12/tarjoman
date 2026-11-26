package com.jaafer12.tarjoman

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.sqrt

/**
 * Records 16 kHz mono speech for Gemini to hear. Starts counting once someone speaks
 * and stops by itself after a pause, so the user just taps and talks.
 */
class Recorder {
    @Volatile private var stopRequested = false

    fun stop() { stopRequested = true }

    /**
     * Returns a WAV recording, or null when nobody spoke.
     * [onLevel] gets 0..1 loudness for the microphone animation; [onSpeech] fires once speech starts.
     */
    @SuppressLint("MissingPermission") // checked by the UI before starting
    suspend fun record(onLevel: (Float) -> Unit, onSpeech: () -> Unit): ByteArray? = withContext(Dispatchers.IO) {
        stopRequested = false
        val rate = 16000
        val minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, rate))
        if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); throw IllegalStateException("mic") }
        val frame = ShortArray(rate / 50) // 20 ms
        val pcm = ByteArrayOutputStream()
        var noise = 0.0; var frames = 0
        var speaking = false; var silentMs = 0; var totalMs = 0; var speechMs = 0
        try {
            rec.startRecording()
            while (isActive && !stopRequested) {
                val n = rec.read(frame, 0, frame.size)
                if (n <= 0) continue
                var sum = 0.0
                for (i in 0 until n) { val s = frame[i].toInt(); sum += s * s; pcm.write(s and 0xff); pcm.write((s shr 8) and 0xff) }
                val rms = sqrt(sum / n)
                totalMs += 20
                if (frames < 15) { noise += rms / 15; frames++ } // learn the room's noise in the first 0.3 s
                val threshold = maxOf(500.0, noise * 2.8)
                onLevel((rms / 6000).toFloat().coerceIn(0f, 1f))
                if (rms > threshold) {
                    if (!speaking) { speaking = true; onSpeech() }
                    silentMs = 0; speechMs += 20
                } else if (speaking) {
                    silentMs += 20
                    if (silentMs >= 1300 && speechMs >= 300) break // a natural pause: done
                }
                if (!speaking && totalMs >= 7000) return@withContext null // nobody spoke
                if (totalMs >= 30000) break
            }
        } finally {
            runCatching { rec.stop() }
            rec.release()
        }
        if (!speaking && !stopRequested) return@withContext null
        val data = pcm.toByteArray()
        if (data.size < rate) return@withContext null // under half a second
        wav(data, rate)
    }

    private fun wav(pcm: ByteArray, rate: Int): ByteArray {
        val out = ByteArrayOutputStream(pcm.size + 44)
        fun i32(v: Int) = out.write(byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte()))
        fun i16(v: Int) = out.write(byteArrayOf(v.toByte(), (v shr 8).toByte()))
        out.write("RIFF".toByteArray()); i32(36 + pcm.size); out.write("WAVE".toByteArray())
        out.write("fmt ".toByteArray()); i32(16); i16(1); i16(1); i32(rate); i32(rate * 2); i16(2); i16(16)
        out.write("data".toByteArray()); i32(pcm.size); out.write(pcm)
        return out.toByteArray()
    }
}
