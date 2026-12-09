package com.jaafer12.tarjoman

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI

/**
 * Finds a place in Iran from what the traveller shared (a post link, a photo, a video, a screenshot or a map link)
 * and looks up what he needs before going: hours, rating, price, the Persian address and tips.
 *
 * Tested 2026-12-09 on free keys: Google Search and Google Maps grounding answer 429 on every free model (their free
 * quota is 0), so a free key gets what Gemini knows (a well-known restaurant in Isfahan came back with the right
 * Persian name, street, phone and hours in ~2 s); a paid key searches the web. Reading pages by URL (url_context)
 * worked but fetched nothing from search pages and took 12 s, so it is not used. The location is then checked on
 * OpenStreetMap (free, no key), which had the restaurant's exact pin.
 */
object TripAI {
    private val MODELS = listOf("gemini-3.1-flash-lite", "gemini-flash-latest")

    class Media(val bytes: ByteArray, val mime: String)

    /** What was shared, ready to send to Gemini. */
    class Shared(val text: String, val media: List<Media> = emptyList(), val page: Peek? = null)

    class NotFound(val why: String) : Exception(why)

    /** One call: identify the place and give its details. [search] uses Google Search (paid keys only). */
    suspend fun analyse(shared: Shared, key: String, search: Boolean, id: Long = System.currentTimeMillis()): Pair<TripPlace, String> {
        val text = buildString {
            append(PROMPT)
            append("\n\nWhat the traveller shared:\n")
            if (shared.text.isNotBlank()) append("Text or link: ").append(shared.text.take(2000)).append('\n')
            shared.page?.let { p ->
                if (p.url.isNotBlank() && p.url != shared.text.trim()) append("The link opens: ").append(p.url).append('\n')
                if (p.title.isNotBlank()) append("Post title: ").append(p.title.take(500)).append('\n')
                if (p.description.isNotBlank()) append("Post text: ").append(p.description.take(1500)).append('\n')
                if (p.author.isNotBlank()) append("Posted by: ").append(p.author).append('\n')
            }
            if (shared.media.isNotEmpty()) append("Look at the attached picture or video too: signs, menus, text on screen, what is said.\n")
        }
        val parts = JSONArray()
        shared.media.forEach { m -> parts.put(JSONObject().put("inlineData", JSONObject().put("mimeType", m.mime).put("data", Base64.encodeToString(m.bytes, Base64.NO_WRAP)))) }
        parts.put(JSONObject().put("text", text))
        val out = if (search) {
            try {
                request(parts, key, search = true)
            } catch (e: GeminiVoice.KeyException) { throw e } catch (e: Exception) {
                if (e.isNoConnection()) throw e
                request(parts, key, search = false) // no search quota on this key: what Gemini knows
            }
        } else request(parts, key, search = false)
        return parse(out.first, id, out.second, source = shared.text.trim().ifBlank { shared.page?.url.orEmpty() }) to out.third
    }

    /** The answer, whether it searched, and the Persian city name (for the map). */
    private suspend fun request(parts: JSONArray, key: String, search: Boolean): Triple<String, Boolean, String> {
        val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
        val gen = JSONObject().put("temperature", 0)
        if (search) body.put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject())))
        else gen.put("responseMimeType", "application/json")
        body.put("generationConfig", gen)
        var last: Exception? = null
        for (m in MODELS) {
            try {
                val s = GeminiSmart.post(m, body, key, timeoutMs = 90000)
                val city = runCatching { JSONObject(json(s)).optString("cityFa") }.getOrDefault("")
                return Triple(s, search, city)
            } catch (e: GeminiVoice.KeyException) { throw e } catch (e: GeminiVoice.LocationException) { throw e } catch (e: Exception) {
                if (e.isNoConnection()) throw e
                last = e
            }
        }
        throw last ?: IOException("gemini")
    }

    /** The JSON object in Gemini's answer (with search it may come inside ``` or after a sentence). */
    fun json(s: String): String {
        val a = s.indexOf('{'); val b = s.lastIndexOf('}')
        if (a < 0 || b <= a) throw IOException("no json")
        return s.substring(a, b + 1)
    }

    fun parse(answer: String, id: Long, searched: Boolean, source: String): TripPlace {
        val o = JSONObject(json(answer))
        if (!o.optBoolean("found", true) || (o.optString("name").isBlank() && o.optString("nameFa").isBlank()))
            throw NotFound(o.optString("why").ifBlank { "ما لگيت اسم مكان بهذا" })
        val h = o.optJSONArray("hours") ?: JSONArray()
        fun num(k: String) = o.optDouble(k, 0.0).takeUnless { it.isNaN() } ?: 0.0
        val lat = num("lat"); val lng = num("lng")
        val inIran = lat in 25.0..40.0 && lng in 44.0..64.0
        return TripPlace(
            id = id,
            name = o.optString("name").trim(),
            nameFa = o.optString("nameFa").trim(),
            city = o.optString("city").trim(),
            kind = PlaceKind.of(o.optString("kind")),
            summary = o.optString("summary").trim(),
            address = o.optString("address").trim(),
            lat = if (inIran) lat else 0.0,
            lng = if (inIran) lng else 0.0,
            phone = TripBook.digits(o.optString("phone")).filter { it.isDigit() || it == '+' },
            hours = (0 until h.length()).mapNotNull { h.optJSONObject(it)?.let(Hours::of) },
            hoursNote = o.optString("hoursNote").trim(),
            rating = num("rating").takeIf { it in 1.0..5.0 } ?: 0.0,
            reviews = o.optInt("reviews").coerceAtLeast(0),
            price = o.optString("price").trim(),
            tips = TripPlace.strings(o.optJSONArray("tips")).take(4),
            source = source,
            sources = TripPlace.strings(o.optJSONArray("sources")).filter { it.startsWith("http") && it.length > 15 }.take(4),
            searched = searched,
            checked = System.currentTimeMillis(),
        )
    }

    private val PROMPT = """
        You help an Iraqi traveller plan a trip to Iran. He saw a place he liked (in an Instagram or TikTok post, a YouTube video, a photo, a screenshot or a map link) and shared it.
        Work out which real place in Iran it is, then give what he needs before going there.
        Answer with ONLY one JSON object:
        {"found": true, "why": "", "name": "", "nameFa": "", "city": "", "cityFa": "", "kind": "", "summary": "", "address": "", "lat": 0, "lng": 0, "phone": "",
         "hours": [{"days": [0,1,2,3,4,5,6], "from": "HH:MM", "to": "HH:MM"}], "hoursNote": "", "rating": 0, "reviews": 0, "price": "", "tips": [], "sources": []}
        found: false if you cannot tell which place in Iran it is; then "why" says in short Iraqi Arabic what is missing (for example: the post does not name the place).
        name: its name in Arabic letters as Iraqis would say it. nameFa: its Persian name. city / cityFa: the city in Arabic / in Persian.
        kind: one of restaurant, cafe, hotel, shrine, mosque, museum, park, bazaar, shop, sight, other.
        summary: one short Arabic sentence: what it is and why people go.
        address: the full street address in Persian, as a taxi driver reads it. lat, lng: its location, or 0 if you do not know it well.
        hours: when it is open, in 24-hour Tehran time. days: 0 = Saturday, 1 = Sunday … 6 = Friday (the Iranian week). Several entries if days differ; a closing time after midnight is fine (from 18:00 to 02:00). Empty list if unknown.
        hoursNote: in Arabic, anything special about the hours (closed in Muharram, opens only for dinner…), or "".
        rating: its Google Maps rating out of 5 and reviews: how many reviews; 0 if you do not know them.
        price: in Arabic, the usual price per person in toman, or the ticket price, or "".
        tips: 2 to 4 short practical tips in Arabic for an Iraqi visitor (what to order or see, best time, dress code, booking, how to get there).
        sources: the pages you used, if you searched.
        Use real information only. Never make up numbers, hours or phone numbers: leave them 0, "" or empty when you are not sure.
    """.trimIndent()

    // ---------- the shared link: what the post says ----------

    /** What a shared link shows: its title, text and picture (Instagram, TikTok, YouTube give these to link previews). */
    class Peek(val url: String, val title: String = "", val description: String = "", val author: String = "", val image: String = "")

    fun firstUrl(text: String): String? = Regex("https?://[^\\s<>\"']+").find(text)?.value?.trimEnd('.', ',', ')', '،')

    suspend fun peek(url: String): Peek = withContext(Dispatchers.IO) {
        val host = runCatching { URI(url).host.orEmpty().lowercase() }.getOrDefault("")
        val oembed = when {
            "tiktok.com" in host -> "https://www.tiktok.com/oembed?url=" + enc(url)
            "youtube.com" in host || "youtu.be" in host -> "https://www.youtube.com/oembed?format=json&url=" + enc(url)
            else -> null
        }
        val fromEmbed = oembed?.let { u ->
            runCatching {
                val o = JSONObject(String(httpGet(u, timeoutMs = 10000)))
                Peek(url, o.optString("title"), "", o.optString("author_name"), o.optString("thumbnail_url"))
            }.getOrNull()
        }
        val page = runCatching { page(url, instagram = "instagram.com" in host) }.getOrNull()
        Peek(
            url = page?.url ?: url,
            title = fromEmbed?.title?.ifBlank { null } ?: page?.title.orEmpty(),
            description = page?.description.orEmpty().takeIf { it != fromEmbed?.title }.orEmpty(),
            author = fromEmbed?.author.orEmpty(),
            image = fromEmbed?.image?.ifBlank { null } ?: page?.image.orEmpty(),
        )
    }

    /** The page's preview tags. Instagram gives them to link-preview robots, not to browsers without a login. */
    private fun page(url: String, instagram: Boolean): Peek {
        var u = url
        repeat(5) { // follow redirects by hand: short links (maps.app.goo.gl, vt.tiktok.com) jump between hosts
            val c = URI(u).toURL().openConnection() as HttpURLConnection
            try {
                c.instanceFollowRedirects = false
                c.connectTimeout = 8000; c.readTimeout = 10000
                c.setRequestProperty("User-Agent", if (instagram) "facebookexternalhit/1.1" else USER_AGENT)
                c.setRequestProperty("Accept-Language", "fa,ar;q=0.8,en;q=0.5")
                val code = c.responseCode
                if (code in 300..399) {
                    u = URI(u).resolve(c.getHeaderField("Location") ?: return Peek(u)).toString()
                    return@repeat
                }
                if (code !in 200..299) return Peek(u)
                val html = c.inputStream.use { s -> String(readUpTo(s, 600_000)) }
                return Peek(u, meta(html, "og:title") ?: tag(html, "title").orEmpty(), meta(html, "og:description") ?: meta(html, "description").orEmpty(), "", meta(html, "og:image").orEmpty())
            } finally { c.disconnect() }
        }
        return Peek(u)
    }

    /** At most [limit] bytes (readNBytes needs Android 13). */
    fun readUpTo(s: java.io.InputStream, limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (out.size() < limit) {
            val n = s.read(buf, 0, minOf(buf.size, limit - out.size()))
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    fun meta(html: String, name: String): String? {
        val n = Regex.escape(name)
        val a = Regex("<meta[^>]+(?:property|name)=[\"']$n[\"'][^>]*content=[\"']([^\"']*)", RegexOption.IGNORE_CASE).find(html)
        val b = Regex("<meta[^>]+content=[\"']([^\"']*)[\"'][^>]*(?:property|name)=[\"']$n[\"']", RegexOption.IGNORE_CASE).find(html)
        return (a ?: b)?.groupValues?.get(1)?.let(::unescape)?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun tag(html: String, t: String) = Regex("<$t[^>]*>([^<]*)</$t>", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)?.let(::unescape)?.trim()

    fun unescape(s: String): String = Regex("&(#x[0-9a-fA-F]+|#\\d+|amp|quot|apos|lt|gt|nbsp|#39);").replace(s) { m ->
        when (val e = m.groupValues[1]) {
            "amp" -> "&"; "quot" -> "\""; "apos", "#39" -> "'"; "lt" -> "<"; "gt" -> ">"; "nbsp" -> " "
            else -> runCatching { String(Character.toChars(if (e.startsWith("#x")) e.drop(2).toInt(16) else e.drop(1).toInt())) }.getOrDefault(m.value)
        }
    }

    // ---------- the exact location, from OpenStreetMap ----------

    class Pin(val lat: Double, val lng: Double, val address: String)

    /** Looks the place up on OpenStreetMap (Nominatim: free, no key, one request at a time). */
    suspend fun pin(nameFa: String, cityFa: String): Pin? {
        if (nameFa.isBlank()) return null
        val q = listOf(nameFa, cityFa).filter { it.isNotBlank() }.joinToString("، ")
        val url = "https://nominatim.openstreetmap.org/search?format=jsonv2&limit=1&countrycodes=ir&accept-language=fa&q=" + enc(q)
        val a = JSONArray(String(httpGet(url, mapOf("User-Agent" to "Tarjoman-Android"), timeoutMs = 10000)))
        val o = a.optJSONObject(0) ?: return null
        val lat = o.optString("lat").toDoubleOrNull() ?: return null
        val lng = o.optString("lon").toDoubleOrNull() ?: return null
        // "name, street, district, …, city, county, province, postcode, ایران" → the first parts, without the province and country
        val address = o.optString("display_name").split(", ").filter { p -> p.none { it.isDigit() } && "استان" !in p && "شهرستان" !in p && "بخش" !in p && p != "ایران" }
            .take(5).joinToString("، ")
        return Pin(lat, lng, address)
    }
}
