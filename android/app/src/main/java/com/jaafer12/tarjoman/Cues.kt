package com.jaafer12.tarjoman

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * A short sound and vibration for hands-free conversation: the phone lies on the table between two
 * people and nobody watches the screen, so they hear and feel when it listens and when it stopped.
 */
class Cues(ctx: Context) {
    private val vibrator: Vibrator? = runCatching {
        if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") ctx.getSystemService(Vibrator::class.java)
    }.getOrNull()
    private var tones: ToneGenerator? = null

    /** Listening now: one light beep and a tap. */
    fun listening() = play(ToneGenerator.TONE_PROP_BEEP, 120, longArrayOf(0, 40))

    /** Stopped listening: two beeps and two taps, so it is clearly different. */
    fun ended() = play(ToneGenerator.TONE_PROP_BEEP2, 400, longArrayOf(0, 60, 120, 60))

    /** Face to face: the translation was read out, now the other person answers. A longer double buzz, no beep. */
    fun turn() = play(null, 0, longArrayOf(0, 90, 110, 90))

    private fun play(tone: Int?, ms: Int, vibration: LongArray) {
        // Some phones refuse a tone generator when their audio is busy: then only the vibration.
        if (tone != null) runCatching {
            val t = tones ?: ToneGenerator(AudioManager.STREAM_MUSIC, 45).also { tones = it }
            t.startTone(tone, ms)
        }
        runCatching {
            val v = vibrator ?: return@runCatching
            if (v.hasVibrator()) v.vibrate(VibrationEffect.createWaveform(vibration, -1))
        }
    }

    fun release() {
        runCatching { tones?.release() }
        tones = null
    }
}
