package com.jaafer12.tarjoman

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import androidx.core.content.FileProvider
import java.io.File

/** Voice messages for WhatsApp: the audio type Gemini expects, WAV → M4A, and sending the file. */
object VoiceNote {
    /** The audio type to give Gemini for a shared file (WhatsApp voice notes are ogg/opus). */
    fun mimeFor(type: String?, name: String?): String {
        val t = (type ?: "").lowercase() + " " + (name ?: "").lowercase()
        return when {
            "ogg" in t || "opus" in t -> "audio/ogg"
            "mpeg" in t || "mp3" in t -> "audio/mp3"
            "wav" in t -> "audio/wav"
            "aac" in t || "m4a" in t || "mp4" in t -> "audio/aac"
            "flac" in t -> "audio/flac"
            "amr" in t -> "audio/amr"
            else -> "audio/ogg"
        }
    }

    /** Encodes a 16-bit mono WAV to AAC in an .m4a file: small, and every messenger plays it. */
    fun toM4a(wav: ByteArray, out: File) {
        fun le32(p: Int) = (wav[p].toInt() and 0xff) or ((wav[p + 1].toInt() and 0xff) shl 8) or
            ((wav[p + 2].toInt() and 0xff) shl 16) or ((wav[p + 3].toInt() and 0xff) shl 24)
        val rate = le32(24)
        var dataStart = 44
        var dataLen = wav.size - 44
        var p = 12
        while (p + 8 <= wav.size) {
            val id = String(wav, p, 4, Charsets.US_ASCII)
            val len = le32(p + 4)
            if (id == "data") { dataStart = p + 8; dataLen = minOf(len, wav.size - dataStart); break }
            p += 8 + len
        }
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 48000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        out.parentFile?.mkdirs()
        val muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var track = -1
        var muxing = false
        val info = MediaCodec.BufferInfo()
        var pos = dataStart
        val end = dataStart + dataLen
        var inputDone = false
        try {
            while (true) {
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val buf = codec.getInputBuffer(i)!!
                        buf.clear()
                        val n = minOf(buf.remaining(), end - pos) and 1.inv() // whole samples only
                        val pts = (pos - dataStart).toLong() / 2 * 1_000_000L / rate
                        if (n <= 0) {
                            codec.queueInputBuffer(i, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true
                        } else {
                            buf.put(wav, pos, n); pos += n
                            codec.queueInputBuffer(i, 0, n, pts, 0)
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = muxer.addTrack(codec.outputFormat); muxer.start(); muxing = true
                } else if (o >= 0) {
                    val buf = codec.getOutputBuffer(o)!!
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                    if (info.size > 0 && muxing) {
                        buf.position(info.offset); buf.limit(info.offset + info.size)
                        muxer.writeSampleData(track, buf, info)
                    }
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
        } finally {
            runCatching { codec.stop() }
            codec.release()
            if (muxing) runCatching { muxer.stop() }
            muxer.release()
        }
    }

    /** Opens WhatsApp (or the share menu when it is missing) with the voice message ready to send. */
    fun share(ctx: Context, f: File) {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        val send = Intent(Intent.ACTION_SEND).setType("audio/mp4")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        for (pkg in listOf("com.whatsapp", "com.whatsapp.w4b")) {
            try {
                ctx.startActivity(Intent(send).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: ActivityNotFoundException) {
            }
        }
        ctx.startActivity(
            Intent.createChooser(send, "أرسل الرسالة الصوتية")
                // Tarjoman accepts shared audio itself; it should not offer itself here
                .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(android.content.ComponentName(ctx, MainActivity::class.java)))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
