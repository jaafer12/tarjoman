package com.jaafer12.tarjoman

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/** Where a conversation happens: shown on the chat, and told to Gemini so it understands the talk better. */
enum class Topic(val code: String, val emoji: String, val label: String, val hint: String, val scene: String) {
    TAXI("taxi", "🚕", "تكسي", "كروة، طريق", "a taxi ride: the fare, the route, where to stop"),
    HOTEL("hotel", "🏨", "فندق", "غرفة، فطور", "a hotel: the room, check-in and out, breakfast, the bill"),
    MARKET("market", "🛍", "سوق", "سعر، تخفيض", "shopping at a market: prices, sizes, bargaining"),
    HEALTH("health", "💊", "صحة", "دكتور، دوا", "a doctor or pharmacy: symptoms, medicine, doses"),
    ZIYARA("ziyara", "🕌", "زيارة", "حرم، أبواب", "visiting a holy shrine: gates, directions, rules"),
    FOOD("food", "🍽", "مطعم", "أكل، حساب", "a restaurant: the menu, ordering, the bill"),
    NONE("none", "💬", "محادثة", "", "");

    companion object {
        fun of(code: String?) = entries.firstOrNull { it.code == code } ?: NONE
        val choices get() = entries.filter { it != NONE }
    }
}

/** One exchange in a chat: what [from]'s speaker said ([heard]) and what the other side heard ([translation]). */
data class ChatMessage(val from: Lang, val heard: String, val translation: String, val ts: Long) {
    fun toJson(): JSONObject = JSONObject().put("f", from.code).put("h", heard).put("t", translation).put("ts", ts)

    companion object {
        fun of(o: JSONObject) = ChatMessage(Lang.of(o.getString("f")), o.optString("h"), o.optString("t"), o.optLong("ts"))
    }
}

data class Chat(
    val id: Long,
    val topic: Topic,
    val title: String,
    /** The other person's name, kept as a name by the translator. */
    val other: String = "",
    val messages: List<ChatMessage> = emptyList(),
    val updated: Long = id,
    val unread: Int = 0,
) {
    val last get() = messages.lastOrNull()

    fun toJson(): JSONObject = JSONObject().put("id", id).put("p", topic.code).put("n", title).put("o", other)
        .put("u", updated).put("r", unread).put("m", JSONArray().apply { messages.forEach { put(it.toJson()) } })

    companion object {
        fun of(o: JSONObject): Chat {
            val m = o.optJSONArray("m") ?: JSONArray()
            return Chat(
                o.getLong("id"), Topic.of(o.optString("p")), o.optString("n"), o.optString("o"),
                (0 until m.length()).map { ChatMessage.of(m.getJSONObject(it)) }, o.optLong("u"), o.optInt("r"),
            )
        }
    }
}

/**
 * The saved conversations, like a messaging app: newest first, each with its own messages.
 * [load] / [save] hold the whole list as JSON (a file on the phone; memory in tests).
 */
class ChatBook(load: () -> String?, private val save: (String) -> Unit, private val now: () -> Long = System::currentTimeMillis) {
    val chats = mutableStateListOf<Chat>()
    var currentId by mutableStateOf<Long?>(null); private set
    /** A sentence still being heard or translated, shown as a faint bubble at the end of the open chat. */
    var draft by mutableStateOf<ChatMessage?>(null)
    /** Whether the open chat is on screen; messages that arrive otherwise count as unread. */
    var visible = false
    /** The face-to-face tab: its turns go into a chat of their own that stays closed, so the tab stays on screen. */
    var background = false
    var backgroundId by mutableStateOf<Long?>(null)

    init {
        runCatching { load()?.let { s -> JSONArray(s).let { a -> (0 until a.length()).forEach { chats.add(Chat.of(a.getJSONObject(it))) } } } }
        chats.removeAll { it.messages.isEmpty() } // opened and never used (the app was closed inside it)
        chats.sortByDescending { it.updated }
    }

    val current: Chat? get() = currentId?.let { id -> chats.firstOrNull { it.id == id } }

    fun create(topic: Topic, other: String = "", open: Boolean = true): Chat {
        var id = now()
        while (chats.any { it.id == id }) id++
        val name = other.trim()
        val chat = Chat(id, topic, if (name.isEmpty()) topic.label else "${topic.label} · $name", name)
        chats.add(0, chat)
        while (chats.size > MAX_CHATS) chats.removeAt(chats.lastIndex)
        if (open) currentId = id
        draft = null
        persist()
        return chat
    }

    fun open(id: Long) {
        currentId = id
        draft = null
        change(id) { it.copy(unread = 0) }
    }

    fun close() { currentId = null; draft = null; visible = false }

    fun delete(id: Long) {
        chats.removeAll { it.id == id }
        if (currentId == id) close()
        persist()
    }

    fun rename(id: Long, title: String) { if (title.isNotBlank()) change(id) { it.copy(title = title.trim()) } }

    /** A finished exchange; with no chat open (should not happen from the chat screen) a plain one is started. */
    fun add(from: Lang, heard: String, translation: String) {
        draft = null
        if (translation.isBlank()) return
        Telemetry.count("turn_" + from.code)
        val id = currentId ?: (if (background) backgroundId?.takeIf { b -> chats.any { it.id == b } } ?: create(Topic.NONE, open = false).id.also { backgroundId = it; rename(it, FACE_TITLE) } else null) ?: create(Topic.NONE).id
        change(id, bump = true) { c ->
            val l = c.last
            if (l != null && l.from == from && l.heard == heard && l.translation == translation) c // the same turn reported twice
            else c.copy(
                messages = (c.messages + ChatMessage(from, heard, translation, now())).takeLast(MAX_MESSAGES),
                unread = if (visible || id == backgroundId) 0 else c.unread + 1,
            )
        }
    }

    /** A turn heard again more exactly (and maybe its translation corrected): the newest matching message changes. */
    fun replace(from: Lang, oldHeard: String, oldTranslation: String, heard: String, translation: String) {
        val id = currentId ?: backgroundId?.takeIf { background } ?: return
        change(id) { c ->
            val i = c.messages.indexOfLast { it.from == from && it.heard == oldHeard && it.translation == oldTranslation }
            if (i < 0) c else c.copy(messages = c.messages.toMutableList().also { it[i] = it[i].copy(heard = heard, translation = translation) })
        }
    }

    private fun change(id: Long, bump: Boolean = false, f: (Chat) -> Chat) {
        val i = chats.indexOfFirst { it.id == id }
        if (i < 0) return
        val old = chats[i]
        val new = f(old).let { if (bump && it !== old) it.copy(updated = now()) else it }
        if (new == old) return
        if (bump && i != 0) { chats.removeAt(i); chats.add(0, new) } else chats[i] = new
        persist()
    }

    private fun persist() = save(JSONArray().apply { chats.forEach { put(it.toJson()) } }.toString())

    companion object {
        const val MAX_CHATS = 100
        const val FACE_TITLE = "وجه لوجه"
        const val MAX_MESSAGES = 400
    }
}
