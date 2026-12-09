package com.jaafer12.tarjoman

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * «رحلتي إلى إيران»: a post, photo or video shared to the app becomes a saved place with its hours, rating,
 * price, Persian address and tips. Finding it needs Gemini (internet, or a VPN in Iran); the saved places
 * work without internet.
 */
class TripCenter(
    private val app: Application,
    private val store: Store,
    private val scope: CoroutineScope,
    private val say: (String) -> Unit,
) {
    private val file = File(app.filesDir, "trip.json")
    private val dir = File(app.filesDir, "trip").apply { mkdirs() }
    private val saver = java.util.concurrent.Executors.newSingleThreadExecutor()
    val book = TripBook(
        load = { runCatching { file.takeIf { it.exists() }?.readText() }.getOrNull() },
        save = { s -> saver.execute { runCatching { val tmp = File(file.path + ".tmp"); tmp.writeText(s); tmp.renameTo(file) } } },
    )

    /** The trip screen is open. */
    var open by mutableStateOf(false)
    /** The place shown in full. */
    var current by mutableStateOf<Long?>(null)

    /** A shared post being looked at: [stage] 0 reading it, 1 finding the place, 2 its details, 3 the map. */
    data class Work(val what: String, val stage: Int = 0, val error: String? = null, val retry: (() -> Unit)? = null)
    var work by mutableStateOf<Work?>(null); private set
    private var job: Job? = null

    fun imageFile(p: TripPlace): File? = p.image.takeIf { it.isNotBlank() }?.let { File(dir, it) }?.takeIf { it.exists() }

    fun cancel() { job?.cancel(); work = null }

    /** A link or text shared from Instagram, TikTok, YouTube, a map, or typed in the app. */
    fun shareText(text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        val url = TripAI.firstUrl(t)
        start(if (url != null) "رابط" else "«${t.take(40)}»", retry = { shareText(t) }) {
            val page = url?.let { runCatching { TripAI.peek(it) }.getOrNull() }
            val img = page?.image?.takeIf { it.startsWith("http") }?.let { u ->
                runCatching { scaled(httpGet(u, timeoutMs = 10000), 1024) }.getOrNull()
            }
            TripAI.Shared(t, listOfNotNull(img?.let { TripAI.Media(it, "image/jpeg") }), page) to img
        }
    }

    /** A photo, screenshot or video shared from the gallery or another app. */
    fun shareMedia(uri: Uri, type: String?) {
        val video = type?.startsWith("video") == true
        start(if (video) "فيديو" else "صورة", retry = { shareMedia(uri, type) }) {
            val r = app.contentResolver
            if (!video) {
                val bytes = r.openInputStream(uri)?.use { TripAI.readUpTo(it, MAX_IMAGE) } ?: error("empty")
                val img = scaled(bytes, 1280)
                TripAI.Shared("", listOf(TripAI.Media(img, "image/jpeg"))) to img
            } else {
                val size = runCatching { r.openAssetFileDescriptor(uri, "r")?.use { it.length } }.getOrNull() ?: -1L
                val frames = frames(uri)
                // a short clip goes whole (Gemini hears what is said and reads the captions); a long one as 3 frames
                val media = if (size in 1..MAX_VIDEO) {
                    val bytes = r.openInputStream(uri)?.use { TripAI.readUpTo(it, MAX_VIDEO.toInt() + 1) } ?: error("empty")
                    listOf(TripAI.Media(bytes, type?.takeIf { it != "video/*" } ?: "video/mp4"))
                } else frames.map { TripAI.Media(it, "image/jpeg") }
                if (media.isEmpty()) error("no frames")
                TripAI.Shared("", media) to frames.firstOrNull()
            }
        }
    }

    /** Looks the place up again (hours change, a price was missing). */
    fun refresh(p: TripPlace) {
        start(p.title, retry = { refresh(p) }, stage = 1, keepId = p.id) {
            TripAI.Shared(listOf(p.nameFa, p.name, p.city, p.source).filter { it.isNotBlank() }.joinToString(" · ")) to null
        }
    }

    private fun start(what: String, retry: () -> Unit, stage: Int = 0, keepId: Long? = null, read: suspend () -> Pair<TripAI.Shared, ByteArray?>) {
        job?.cancel()
        open = true
        current = null
        val key = store.geminiKey
        if (key == null) { work = Work(what, error = "رحلتي تحتاج مفتاح Gemini من الإعدادات حتى تلگى المكان"); return }
        if (!app.isOnline()) { work = Work(what, error = "ماكو إنترنت. المكان يندور بس لما يكون إنترنت (بإيران شغّل VPN)", retry = retry); return }
        work = Work(what, stage)
        Telemetry.count("trip_share")
        job = scope.launch {
            try {
                val (shared, picture) = try {
                    withContext(Dispatchers.IO) { read() }
                } catch (e: CancellationException) { throw e } catch (e: Exception) {
                    // the shared file could not be opened (no permission, deleted, not a picture)
                    if (e.isNoConnection()) throw e else throw IllegalStateException("empty", e)
                }
                work = work?.copy(stage = 1)
                val (found, cityFa) = TripAI.analyse(shared, key, search = KeyTier.tier == KeyTier.Tier.PAID, id = keepId ?: System.currentTimeMillis())
                work = work?.copy(stage = 3)
                // OpenStreetMap's pin is exact; Gemini's location from memory can be off by kilometres
                val pin = runCatching { TripAI.pin(found.nameFa, cityFa) }.getOrNull()
                var place = if (pin != null) found.copy(lat = pin.lat, lng = pin.lng, mapped = true, address = found.address.ifBlank { pin.address }) else found
                if (picture != null) {
                    val name = "${place.id}.jpg"
                    runCatching { withContext(Dispatchers.IO) { File(dir, name).writeBytes(scaled(picture, 720)) } }.onSuccess { place = place.copy(image = name) }
                }
                val saved = book.put(place)
                work = null
                current = saved.id
                Telemetry.count("trip_found")
                say("انحفظ «${saved.title}» برحلتك")
            } catch (e: CancellationException) {
                throw e
            } catch (e: TripAI.NotFound) {
                Telemetry.count("trip_not_found")
                work = Work(what, error = "ما عرفت أي مكان هذا: ${e.why}. جرّب صورة تبيّن الاسم، أو اكتب اسم المكان والمدينة")
            } catch (e: Exception) {
                Telemetry.count("trip_fail")
                val msg = when {
                    e is GeminiVoice.KeyException || e is GeminiVoice.QuotaException || e is GeminiVoice.LocationException -> geminiErrorText(e)
                    e.isNoConnection() -> "Gemini ما يوصل. إذا أنت بإيران شغّل VPN وجرّب مرة ثانية"
                    e.message == "empty" || e.message == "no frames" -> "ما گدرت أفتح الملف"
                    else -> geminiErrorText(e)
                }
                work = Work(what, error = msg, retry = retry)
            }
        }
    }

    fun delete(p: TripPlace) {
        imageFile(p)?.delete()
        book.delete(p.id)
        if (current == p.id) current = null
    }

    // ---------- pictures ----------

    /** A JPEG no wider or taller than [max] pixels. */
    private fun scaled(bytes: ByteArray, max: Int): ByteArray {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= max) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: error("empty")
        return jpeg(bmp, max)
    }

    private fun jpeg(src: Bitmap, max: Int): ByteArray {
        val k = max.toFloat() / maxOf(src.width, src.height)
        val bmp = if (k < 1f) Bitmap.createScaledBitmap(src, (src.width * k).toInt().coerceAtLeast(1), (src.height * k).toInt().coerceAtLeast(1), true) else src
        return ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
    }

    /** Three frames of a video (near the start, the middle and the end), as JPEGs. */
    private fun frames(uri: Uri): List<ByteArray> {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(app, uri)
            val ms = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            listOf(0.15, 0.5, 0.85).mapNotNull { f ->
                r.getFrameAtTime((ms * f * 1000).toLong(), MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { jpeg(it, 1024) }
            }
        } catch (_: Exception) {
            emptyList()
        } finally {
            runCatching { r.release() }
        }
    }

    companion object {
        const val MAX_IMAGE = 20_000_000
        /** Gemini takes up to ~20 MB in one request; a 1-minute reel is usually under this. */
        const val MAX_VIDEO = 14_000_000L
    }
}
