package com.jaafer12.tarjoman

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatBookTest {
    private var saved: String? = null
    private var clock = 1_000L
    private fun book() = ChatBook({ saved }, { saved = it }, { clock++ })

    @Test fun newChatIsOpenAndNamedAfterItsTopic() {
        val b = book()
        val c = b.create(Topic.TAXI, " علي ")
        assertEquals(c.id, b.currentId)
        assertEquals("تكسي · علي", c.title)
        assertEquals("علي", c.other)
    }

    @Test fun messagesAreSavedAndComeBack() {
        val b = book()
        b.create(Topic.HOTEL)
        b.add(Lang.AR, "عندكم غرفة؟", "اتاق دارید؟")
        b.add(Lang.FA, "بله", "إي")
        val again = book()
        val c = again.chats.single()
        assertEquals(Topic.HOTEL, c.topic)
        assertEquals(listOf("عندكم غرفة؟", "بله"), c.messages.map { it.heard })
        assertEquals(Lang.FA, c.last!!.from)
        assertNull(again.currentId) // reopening the app shows the list, not a chat
    }

    @Test fun theSameTurnTwiceIsKeptOnce() {
        val b = book()
        b.create(Topic.NONE)
        b.add(Lang.AR, "شكد؟", "چنده؟")
        b.add(Lang.AR, "شكد؟", "چنده؟")
        assertEquals(1, b.current!!.messages.size)
    }

    @Test fun aLiveTurnHeardAgainIsCorrectedInPlace() {
        val b = book()
        b.create(Topic.TAXI)
        b.add(Lang.AR, UNHEARD, "به حرم")
        b.add(Lang.FA, "باشه", "زين")
        b.replace(Lang.AR, UNHEARD, "به حرم", "للحرم", "به حرم برو")
        val m = b.current!!.messages
        assertEquals("للحرم", m[0].heard)
        assertEquals("به حرم برو", m[0].translation)
        assertEquals("باشه", m[1].heard)
    }

    @Test fun theNewestChatComesFirst() {
        val b = book()
        val first = b.create(Topic.TAXI)
        b.create(Topic.FOOD)
        b.open(first.id)
        b.add(Lang.AR, "وكف هنا", "اینجا نگه دار")
        assertEquals(first.id, b.chats.first().id)
    }

    @Test fun messagesWhileAwayCountAsUnread() {
        val b = book()
        val c = b.create(Topic.NONE)
        b.visible = false
        b.add(Lang.FA, "سلام", "هلا")
        assertEquals(1, b.current!!.unread)
        b.open(c.id)
        assertEquals(0, b.current!!.unread)
    }

    @Test fun deleteClosesTheChat() {
        val b = book()
        val c = b.create(Topic.NONE)
        b.delete(c.id)
        assertTrue(b.chats.isEmpty())
        assertNull(b.current)
    }

    @Test fun aFinishedTurnClearsTheDraft() {
        val b = book()
        b.create(Topic.NONE)
        b.draft = ChatMessage(Lang.AR, "شل", "", 0)
        b.add(Lang.AR, "شلونك", "چطوری")
        assertNull(b.draft)
    }

    @Test fun unknownTopicReadsAsPlain() = assertEquals(Topic.NONE, Topic.of("x"))
}
