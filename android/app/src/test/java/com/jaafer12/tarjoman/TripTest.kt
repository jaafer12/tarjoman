package com.jaafer12.tarjoman

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZonedDateTime

class TripTest {
    private fun at(s: String) = ZonedDateTime.parse("$s+03:30[Asia/Tehran]")

    // 2026-12-12 is a Saturday (day 0 of the Iranian week), 2026-12-18 a Friday (day 6)
    private val everyDay = listOf(Hours((0..6).toSet(), 11 * 60 + 30, 22 * 60 + 30))

    @Test fun openAndClosed() {
        assertTrue(TripHours.state(everyDay, at("2026-12-12T13:00")).open!!)
        assertFalse(TripHours.state(everyDay, at("2026-12-12T10:00")).open!!)
        assertEquals("مسدود · يفتح 11:30", TripHours.state(everyDay, at("2026-12-12T10:00")).text)
        assertEquals("يسد بعد 30 دقيقة", TripHours.state(everyDay, at("2026-12-12T22:00")).text)
        assertEquals("مسدود · يفتح باچر 11:30", TripHours.state(everyDay, at("2026-12-12T23:00")).text)
        assertNull(TripHours.state(emptyList(), at("2026-12-12T13:00")).open)
    }

    @Test fun closedOnFriday() {
        val h = listOf(Hours((0..5).toSet(), 9 * 60, 17 * 60))
        assertTrue(TripHours.state(h, at("2026-12-17T10:00")).open!!) // Thursday
        assertFalse(TripHours.state(h, at("2026-12-18T10:00")).open!!) // Friday
    }

    @Test fun afterMidnight() {
        val h = listOf(Hours(setOf(0), 18 * 60, 2 * 60)) // Saturday 18:00 – 02:00
        assertTrue(TripHours.state(h, at("2026-12-13T01:00")).open!!) // Sunday 1 am, still Saturday night
        assertFalse(TripHours.state(h, at("2026-12-13T03:00")).open!!)
        assertTrue(TripHours.state(h, at("2026-12-12T23:00")).open!!)
    }

    @Test fun otherTimeZoneIsTehranTime() {
        // 08:50 in Baghdad is 09:20 in Tehran: not open yet; 25 minutes later it is
        val baghdad = ZonedDateTime.parse("2026-12-12T08:50+03:00[Asia/Baghdad]")
        assertTrue(TripHours.state(listOf(Hours((0..6).toSet(), 9 * 60 + 30, 12 * 60)), baghdad).open == false)
        assertTrue(TripHours.state(listOf(Hours((0..6).toSet(), 9 * 60 + 30, 12 * 60)), baghdad.plusMinutes(25)).open!!)
    }

    @Test fun weekLines() {
        assertEquals(listOf("كل يوم  11:30 – 22:30"), TripHours.lines(everyDay))
        assertEquals(listOf("السبت – الخميس  09:00 – 17:00"), TripHours.lines(listOf(Hours((0..5).toSet(), 540, 1020))))
    }

    @Test fun hoursFromGemini() {
        val h = Hours.of(org.json.JSONObject("""{"days":[0,1,9],"from":"۱۱:۳۰","to":"24:00"}"""))!!
        assertEquals(setOf(0, 1), h.days)
        assertEquals(690, h.from)
        assertEquals(1440, h.to)
        assertNull(Hours.of(org.json.JSONObject("""{"days":[0],"from":"","to":"22:00"}""")))
    }

    @Test fun parsesAnswerInsideText() {
        val answer = "Here it is:\n```json\n" + """{"found":true,"name":"مطعم شهرزاد","nameFa":"رستوران شهرزاد","city":"أصفهان","cityFa":"اصفهان","kind":"restaurant",
            "address":"اصفهان، خیابان عباس آباد","lat":32.65,"lng":51.66,"phone":"۰۳۱-۳۲۲۰۴۴۹۰","hours":[{"days":[0,1,2,3,4,5,6],"from":"11:30","to":"22:30"}],
            "rating":4.2,"reviews":4500,"price":"","tips":["احجز","جرب البرياني"],"sources":["https://example.com/page"]}""" + "\n```"
        val p = TripAI.parse(answer, 1L, searched = true, source = "https://www.instagram.com/p/x")
        assertEquals("مطعم شهرزاد", p.name)
        assertEquals(PlaceKind.RESTAURANT, p.kind)
        assertEquals("03132204490", p.phone)
        assertEquals(1, p.hours.size)
        assertEquals(2, p.tips.size)
        assertTrue(p.hasPin)
    }

    @Test fun locationOutsideIranIsDropped() {
        val p = TripAI.parse("""{"found":true,"name":"x","lat":48.8,"lng":2.3}""", 1L, false, "")
        assertFalse(p.hasPin)
    }

    @Test(expected = TripAI.NotFound::class) fun notFound() {
        TripAI.parse("""{"found":false,"why":"المنشور ما بيه اسم"}""", 1L, false, "")
    }

    @Test fun bookKeepsDayWhenSharedAgain() {
        var saved = ""
        val book = TripBook({ null }, { saved = it })
        val a = book.put(TripPlace(1, "مطعم شهرزاد", "رستوران شهرزاد", "أصفهان"))
        book.setDay(a.id, 2)
        book.put(TripPlace(2, "شهرزاد", "رستوران شهرزاد", "أصفهان", rating = 4.2))
        assertEquals(1, book.places.size)
        assertEquals(2, book.places[0].day)
        assertEquals(4.2, book.places[0].rating, 0.0)
        val again = TripBook({ saved }, {})
        assertEquals(book.places.toList(), again.places.toList())
        assertEquals(listOf("أصفهان"), again.cities())
    }

    @Test fun linkPreviewTags() {
        val html = """<meta property="og:title" content="Shahrzad &amp; co" /><meta content="Best kebab in Isfahan &#x1F525;" property="og:description">"""
        assertEquals("Shahrzad & co", TripAI.meta(html, "og:title"))
        assertEquals("Best kebab in Isfahan 🔥", TripAI.meta(html, "og:description"))
        assertEquals("https://vt.tiktok.com/ZS123/", TripAI.firstUrl("شوف هذا https://vt.tiktok.com/ZS123/ حلو"))
    }
}
