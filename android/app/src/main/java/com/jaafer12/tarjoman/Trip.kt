package com.jaafer12.tarjoman

import androidx.compose.runtime.mutableStateListOf
import org.json.JSONArray
import org.json.JSONObject
import java.time.ZoneId
import java.time.ZonedDateTime

/** What kind of place: its emoji and its name in Arabic. */
enum class PlaceKind(val code: String, val emoji: String, val label: String) {
    RESTAURANT("restaurant", "🍽", "مطعم"),
    CAFE("cafe", "☕", "كافيه"),
    HOTEL("hotel", "🏨", "فندق"),
    SHRINE("shrine", "🕌", "مرقد"),
    MOSQUE("mosque", "🕌", "جامع"),
    MUSEUM("museum", "🏛", "متحف"),
    PARK("park", "🌳", "حديقة"),
    BAZAAR("bazaar", "🛍", "سوق"),
    SHOP("shop", "🛒", "محل"),
    SIGHT("sight", "📸", "معلم"),
    OTHER("other", "📍", "مكان");

    companion object {
        fun of(code: String?) = entries.firstOrNull { it.code == code } ?: OTHER
    }
}

/**
 * When a place is open on some days of the Iranian week (0 = Saturday … 6 = Friday), in minutes after midnight,
 * Tehran time. [to] at or before [from] means it closes after midnight.
 */
data class Hours(val days: Set<Int>, val from: Int, val to: Int) {
    fun toJson(): JSONObject = JSONObject().put("d", JSONArray(days.sorted())).put("f", clock(from)).put("t", clock(to))

    companion object {
        fun of(o: JSONObject): Hours? {
            val d = o.optJSONArray("d") ?: o.optJSONArray("days") ?: return null
            val days = (0 until d.length()).map { d.optInt(it, -1) }.filter { it in 0..6 }.toSet()
            val f = minutes(o.optString("f", o.optString("from"))) ?: return null
            val t = minutes(o.optString("t", o.optString("to"))) ?: return null
            return if (days.isEmpty() || f == t) null else Hours(days, f, t)
        }

        /** "09:30" → 570; "24:00" → 1440. Persian and Arabic digits are read too. */
        fun minutes(s: String): Int? {
            val m = Regex("(\\d{1,2}):(\\d{2})").find(TripBook.digits(s)) ?: return null
            val h = m.groupValues[1].toInt(); val min = m.groupValues[2].toInt()
            return if (h in 0..24 && min in 0..59) (h * 60 + min).coerceAtMost(24 * 60) else null
        }

        fun clock(m: Int) = "%02d:%02d".format(java.util.Locale.US, (m / 60) % 24, m % 60)
    }
}

/** A place the traveller wants to go to in Iran: found by Gemini from a shared post, kept on the phone. */
data class TripPlace(
    val id: Long,
    val name: String,
    val nameFa: String = "",
    val city: String = "",
    val kind: PlaceKind = PlaceKind.OTHER,
    val summary: String = "",
    /** The address in Persian, for a taxi driver. */
    val address: String = "",
    val lat: Double = 0.0,
    val lng: Double = 0.0,
    val phone: String = "",
    val hours: List<Hours> = emptyList(),
    val hoursNote: String = "",
    val rating: Double = 0.0,
    val reviews: Int = 0,
    val price: String = "",
    val tips: List<String> = emptyList(),
    /** What was shared: the link, or "صورة" / "فيديو". */
    val source: String = "",
    /** Pages Gemini used (only when it searched the web). */
    val sources: List<String> = emptyList(),
    /** Whether the details come from a Google search (true) or from what Gemini knows (false: may be old). */
    val searched: Boolean = false,
    /** The location was checked on OpenStreetMap. */
    val mapped: Boolean = false,
    /** Which day of the trip (1, 2, …); 0 = not planned yet. */
    val day: Int = 0,
    val note: String = "",
    /** A picture of it, a file name in the app's trip folder. */
    val image: String = "",
    val added: Long = id,
    /** When the details were looked up. */
    val checked: Long = id,
) {
    val hasPin get() = lat != 0.0 || lng != 0.0
    val title get() = name.ifBlank { nameFa }

    fun toJson(): JSONObject = JSONObject().put("id", id).put("n", name).put("nf", nameFa).put("c", city).put("k", kind.code)
        .put("s", summary).put("a", address).put("lat", lat).put("lng", lng).put("ph", phone)
        .put("h", JSONArray().apply { hours.forEach { put(it.toJson()) } }).put("hn", hoursNote)
        .put("r", rating).put("rv", reviews).put("p", price).put("tp", JSONArray(tips)).put("src", source)
        .put("srcs", JSONArray(sources)).put("se", searched).put("m", mapped).put("d", day).put("no", note)
        .put("img", image).put("ad", added).put("ck", checked)

    companion object {
        fun of(o: JSONObject): TripPlace {
            val h = o.optJSONArray("h") ?: JSONArray()
            return TripPlace(
                id = o.getLong("id"), name = o.optString("n"), nameFa = o.optString("nf"), city = o.optString("c"),
                kind = PlaceKind.of(o.optString("k")), summary = o.optString("s"), address = o.optString("a"),
                lat = o.optDouble("lat", 0.0), lng = o.optDouble("lng", 0.0), phone = o.optString("ph"),
                hours = (0 until h.length()).mapNotNull { Hours.of(h.getJSONObject(it)) }, hoursNote = o.optString("hn"),
                rating = o.optDouble("r", 0.0), reviews = o.optInt("rv"), price = o.optString("p"),
                tips = strings(o.optJSONArray("tp")), source = o.optString("src"), sources = strings(o.optJSONArray("srcs")),
                searched = o.optBoolean("se"), mapped = o.optBoolean("m"), day = o.optInt("d"), note = o.optString("no"),
                image = o.optString("img"), added = o.optLong("ad", o.getLong("id")), checked = o.optLong("ck", o.getLong("id")),
            )
        }

        fun strings(a: JSONArray?): List<String> =
            if (a == null) emptyList() else (0 until a.length()).map { a.optString(it).trim() }.filter { it.isNotEmpty() }
    }
}

/** Open or closed now, from the hours Gemini found. */
data class OpenState(val open: Boolean?, val text: String)

object TripHours {
    val TEHRAN: ZoneId = ZoneId.of("Asia/Tehran")
    val DAYS = listOf("السبت", "الأحد", "الاثنين", "الثلاثاء", "الأربعاء", "الخميس", "الجمعة")

    /** The Iranian week: Saturday is 0, Friday is 6. */
    fun dayIndex(t: ZonedDateTime) = (t.dayOfWeek.value + 1) % 7

    /** Open now (Tehran time)? Overnight hours count on the day they start. Unknown without hours. */
    fun state(hours: List<Hours>, now: ZonedDateTime = ZonedDateTime.now(TEHRAN)): OpenState {
        if (hours.isEmpty()) return OpenState(null, "")
        val t = now.withZoneSameInstant(TEHRAN)
        val day = dayIndex(t)
        val yesterday = (day + 6) % 7
        val m = t.hour * 60 + t.minute
        // spans of today, in minutes from today's midnight (an overnight span from yesterday runs from -1440)
        val spans = hours.flatMap { h ->
            val end = if (h.to <= h.from) h.to + 1440 else h.to
            buildList {
                if (day in h.days) add(h.from to end)
                if (yesterday in h.days && end > 1440) add(h.from - 1440 to end - 1440)
            }
        }
        spans.firstOrNull { (a, b) -> m in a until b }?.let { (_, b) ->
            val left = b - m
            return OpenState(true, if (left <= 60) "يسد بعد $left دقيقة" else "مفتوح هسه · يسد ${Hours.clock(b)}")
        }
        val next = spans.filter { it.first > m }.minByOrNull { it.first }
        if (next != null) return OpenState(false, "مسدود · يفتح ${Hours.clock(next.first)}")
        val tomorrow = hours.filter { (day + 1) % 7 in it.days }.minOfOrNull { it.from }
        return OpenState(false, if (tomorrow != null) "مسدود · يفتح باچر ${Hours.clock(tomorrow)}" else "مسدود هسه")
    }

    /** The week in short lines: "كل يوم 11:30 – 22:30", or the days for each time. */
    fun lines(hours: List<Hours>): List<String> = hours.map { h ->
        val days = when {
            h.days.size == 7 -> "كل يوم"
            h.days.size > 1 && h.days.sorted().zipWithNext().all { (a, b) -> b == a + 1 } -> "${DAYS[h.days.min()]} – ${DAYS[h.days.max()]}"
            else -> h.days.sorted().joinToString("، ") { DAYS[it] }
        }
        "$days  ${Hours.clock(h.from)} – ${Hours.clock(h.to)}"
    }
}

/**
 * «رحلتي»: the places the traveller saved for the trip, newest first.
 * [load] / [save] hold the whole list as JSON (a file on the phone; memory in tests).
 */
class TripBook(load: () -> String?, private val save: (String) -> Unit) {
    val places = mutableStateListOf<TripPlace>()

    init {
        runCatching { load()?.let { s -> JSONArray(s).let { a -> (0 until a.length()).forEach { places.add(TripPlace.of(a.getJSONObject(it))) } } } }
        places.sortByDescending { it.added }
    }

    operator fun get(id: Long?) = places.firstOrNull { it.id == id }

    /** Adds the place, or updates it when it is already saved (same id, or the same place shared again). */
    fun put(p: TripPlace): TripPlace {
        val i = places.indexOfFirst { it.id == p.id }.takeIf { it >= 0 } ?: places.indexOfFirst { same(it, p) }
        val kept = if (i >= 0) {
            val old = places[i]
            p.copy(id = old.id, day = old.day, note = old.note.ifBlank { p.note }, added = old.added, image = p.image.ifBlank { old.image })
                .also { places[i] = it }
        } else p.also { places.add(0, it) }
        persist()
        return kept
    }

    fun delete(id: Long) { places.removeAll { it.id == id }; persist() }

    fun setDay(id: Long, day: Int) {
        val i = places.indexOfFirst { it.id == id }
        if (i < 0) return
        places[i] = places[i].copy(day = day.coerceAtLeast(0))
        persist()
    }

    /** The cities, the one with most places first. */
    fun cities(): List<String> = places.map { it.city }.filter { it.isNotBlank() }.groupingBy { it }.eachCount()
        .entries.sortedByDescending { it.value }.map { it.key }

    /** The days that have places, and the next empty one to plan. */
    fun lastDay(): Int = places.maxOfOrNull { it.day } ?: 0

    private fun persist() = save(JSONArray().apply { places.forEach { put(it.toJson()) } }.toString())

    companion object {
        /** The same place (shared twice): same Persian or Arabic name in the same city. */
        fun same(a: TripPlace, b: TripPlace): Boolean {
            fun n(s: String) = digits(s).replace('ي', 'ی').replace('ك', 'ک').filter { it.isLetterOrDigit() }
            if (n(a.city) != n(b.city)) return false
            return (n(a.nameFa).isNotEmpty() && n(a.nameFa) == n(b.nameFa)) || (n(a.name).isNotEmpty() && n(a.name) == n(b.name))
        }

        fun digits(s: String) = s.map { ch ->
            when (ch) { in '۰'..'۹' -> '0' + (ch - '۰'); in '٠'..'٩' -> '0' + (ch - '٠'); else -> ch }
        }.joinToString("")
    }
}
