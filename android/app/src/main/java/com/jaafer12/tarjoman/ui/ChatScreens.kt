package com.jaafer12.tarjoman.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jaafer12.tarjoman.AppViewModel
import com.jaafer12.tarjoman.Chat
import com.jaafer12.tarjoman.ChatMessage
import com.jaafer12.tarjoman.GeminiLink
import com.jaafer12.tarjoman.Lang
import com.jaafer12.tarjoman.LiveInterpreter
import com.jaafer12.tarjoman.PersianMoney
import com.jaafer12.tarjoman.Telemetry
import com.jaafer12.tarjoman.TextMatch
import com.jaafer12.tarjoman.Topic
import com.jaafer12.tarjoman.UNHEARD
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** The Iranian's bubbles: saffron, like the app's second colour. */
private val SaffronSoft = Color(0xFFFBEBD0)

private fun isDark(c: androidx.compose.material3.ColorScheme) = c.background.red + c.background.green + c.background.blue < 1.5f

fun topicColor(t: Topic): Color = when (t) {
    Topic.TAXI -> Color(0xFFE3A03A)
    Topic.HOTEL -> Color(0xFF213F93)
    Topic.MARKET -> Color(0xFF9C4DCC)
    Topic.HEALTH -> Color(0xFFD9534F)
    Topic.ZIYARA -> Color(0xFF0B7F83)
    Topic.FOOD -> Color(0xFF5B8C2A)
    Topic.NONE -> Color(0xFF6B7A80)
}

private val arIQ = Locale.forLanguageTag("ar-IQ")

private fun dayStart(ts: Long) = Calendar.getInstance().apply {
    timeInMillis = ts; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis

/** The chat list's time: the hour today, «أمس», the weekday this week, else the date. */
fun chatTime(ts: Long, now: Long = System.currentTimeMillis()): String {
    val days = ((dayStart(now) - dayStart(ts)) / 86_400_000L).toInt()
    return when {
        days <= 0 -> SimpleDateFormat("h:mm a", arIQ).format(Date(ts))
        days == 1 -> "أمس"
        days < 7 -> SimpleDateFormat("EEEE", arIQ).format(Date(ts))
        else -> SimpleDateFormat("d/M/yyyy", Locale.US).format(Date(ts))
    }
}

private fun dayLabel(ts: Long, now: Long = System.currentTimeMillis()): String {
    val days = ((dayStart(now) - dayStart(ts)) / 86_400_000L).toInt()
    return when {
        days <= 0 -> "اليوم"
        days == 1 -> "أمس"
        else -> SimpleDateFormat("EEEE d MMMM", arIQ).format(Date(ts))
    }
}

/** Who said a message, as the list's last line starts. */
private fun speakerName(chat: Chat, m: ChatMessage) = if (m.from == Lang.AR) "آني" else chat.other.ifBlank { "الإيراني" }

@Composable
fun TopicAvatar(topic: Topic, size: Int = 48) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(topicColor(topic).copy(alpha = .18f)), contentAlignment = Alignment.Center) {
        Text(topic.emoji, fontSize = (size * 0.45).sp)
    }
}

// ======================= Chat list =======================

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChatListScreen(vm: AppViewModel) {
    val c = MaterialTheme.colorScheme
    var filter by rememberSaveable { mutableStateOf("") }
    var q by rememberSaveable { mutableStateOf("") }
    var newChat by rememberSaveable { mutableStateOf(false) }
    var toDelete by remember { mutableStateOf<Chat?>(null) }
    val all = vm.chats.chats
    val query = TextMatch.query(q)
    val inTopic = all.filter { filter.isEmpty() || it.topic.code == filter }
    // searching: chats by their name, and every message that has the words, newest first
    val list = if (query.isEmpty()) inTopic else inTopic.filter { TextMatch.find(it.title, query) != null || TextMatch.find(it.other, query) != null }
    val hits = if (query.length < 2) emptyList() else searchMessages(inTopic, query)
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TripEntry(vm)
                    if (all.isNotEmpty()) {
                        Surface(shape = RoundedCornerShape(50), color = c.surface, shadowElevation = 1.dp) {
                            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Ic.Search, null, tint = c.onSurfaceVariant)
                                Spacer(Modifier.width(8.dp))
                                BasicTextField(
                                    q, { q = it }, singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.onSurface), cursorBrush = SolidColor(c.primary),
                                    modifier = Modifier.weight(1f).padding(vertical = 12.dp),
                                    decorationBox = { inner -> Box { if (q.isEmpty()) Text("دوّر بالرسائل… مثلاً: فندق", color = c.onSurfaceVariant); inner() } },
                                )
                                if (q.isNotEmpty()) IconButton(onClick = { q = "" }) { Icon(Ic.Close, "مسح") }
                            }
                        }
                    }
                    if (all.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item { Pill("الكل", filter.isEmpty()) { filter = "" } }
                        val used = Topic.entries.filter { t -> all.any { it.topic == t } && t != Topic.NONE }
                        items(used) { t -> Pill("${t.emoji} ${t.label}", filter == t.code) { filter = if (filter == t.code) "" else t.code } }
                    }
                }
            }
            if (all.isEmpty()) item { EmptyChats { newChat = true } }
            else if (list.isEmpty() && hits.isEmpty()) item {
                Text(if (query.length == 1) "اكتب حرفين أو أكثر" else "ما لگيت شي بهذا.", color = c.onSurfaceVariant, modifier = Modifier.fillMaxWidth().padding(32.dp), textAlign = TextAlign.Center)
            }
            if (query.isNotEmpty() && list.isNotEmpty()) item { SearchHeader("المحادثات") }
            items(list, key = { it.id }) { ch ->
                Row(
                    Modifier.fillMaxWidth()
                        .combinedClickable(onClick = { vm.openChat(ch.id) }, onLongClick = { toDelete = ch })
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TopicAvatar(ch.topic)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(ch.title, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text(chatTime(ch.updated), fontSize = 12.sp, color = if (ch.unread > 0) c.primary else c.onSurfaceVariant)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val l = ch.last
                            Text(
                                if (l == null) "محادثة جديدة، ما بيها شي بعد" else "${speakerName(ch, l)}: ${if (l.heard == UNHEARD) l.translation else l.heard}",
                                fontSize = 14.sp, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                            )
                            if (ch.unread > 0) Box(Modifier.padding(start = 6.dp).size(22.dp).clip(CircleShape).background(c.primary), contentAlignment = Alignment.Center) {
                                Text("${ch.unread}", color = c.onPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
            if (hits.isNotEmpty()) {
                item { SearchHeader("الرسائل · ${hits.size}${if (hits.size >= MAX_HITS) "+" else ""}") }
                items(hits, key = { "h${it.chat.id}|${it.m.ts}|${it.m.from}" }) { h -> HitRow(h) { vm.openAt(h.chat.id, h.m.ts) } }
            }
            if (all.isNotEmpty() && query.isEmpty()) item {
                Text(
                    "اضغط مطوّلاً على محادثة حتى تمسحها", fontSize = 12.sp, color = c.onSurfaceVariant.copy(alpha = .7f),
                    modifier = Modifier.fillMaxWidth().padding(16.dp), textAlign = TextAlign.Center,
                )
            }
        }
        Surface(
            onClick = { newChat = true }, shape = RoundedCornerShape(18.dp), color = c.primary, contentColor = c.onPrimary, shadowElevation = 6.dp,
            modifier = Modifier.align(Alignment.BottomStart).padding(16.dp),
        ) {
            Row(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.Chat, null)
                Spacer(Modifier.width(8.dp))
                Text("محادثة جديدة", fontWeight = FontWeight.ExtraBold)
            }
        }
    }
    if (newChat) NewChatSheet(onDismiss = { newChat = false }) { topic, name -> newChat = false; vm.newChat(topic, name) }
    toDelete?.let { ch ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("تمسح «${ch.title}»؟") },
            text = { Text("تنمسح المحادثة وكل رسائلها. الترجمات تبقى بالسجل.") },
            confirmButton = { TextButton(onClick = { vm.deleteChat(ch.id); toDelete = null }) { Text("امسح", color = c.error) } },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("لا") } },
        )
    }
}

private const val MAX_HITS = 80

/** "Fix the translation" and "say it more politely" in a message's menu: hidden until tested in the app (Google was busy). */
private const val GEMINI_REWORK = false

private class Hit(val chat: Chat, val m: ChatMessage, val text: String, val at: IntRange)

/** Messages holding [query] in what was said or in its translation; chats come newest first already. */
private fun searchMessages(chats: List<Chat>, query: String): List<Hit> {
    val out = ArrayList<Hit>()
    for (ch in chats) for (m in ch.messages.asReversed()) {
        if (out.size >= MAX_HITS) return out
        val heard = m.heard.takeIf { it != UNHEARD }.orEmpty()
        val h = TextMatch.find(heard, query)
        if (h != null) { out.add(Hit(ch, m, heard, h)); continue }
        TextMatch.find(m.translation, query)?.let { out.add(Hit(ch, m, m.translation, it)) }
    }
    return out
}

@Composable
private fun SearchHeader(text: String) {
    Text(
        text, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary,
    )
}

/** A message found by the search: which chat, who said it, and the words lit up. */
@Composable
private fun HitRow(h: Hit, onOpen: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val (piece, at) = remember(h) { TextMatch.snippet(h.text, h.at) }
    Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        TopicAvatar(h.chat.topic, 40)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(h.chat.title, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(chatTime(h.m.ts), fontSize = 12.sp, color = c.onSurfaceVariant)
            }
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = c.onSurfaceVariant)) { append(speakerName(h.chat, h.m) + ": ") }
                    append(piece.substring(0, at.first))
                    withStyle(SpanStyle(background = Saffron.copy(alpha = .4f), fontWeight = FontWeight.Bold)) { append(piece.substring(at.first, at.last + 1)) }
                    append(piece.substring(at.last + 1))
                },
                fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun EmptyChats(onNew: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("🚕 🏨 🕌", fontSize = 40.sp)
        Spacer(Modifier.height(16.dp))
        Text("ابدأ أول محادثة", fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
        Spacer(Modifier.height(6.dp))
        Text(
            "كل محادثة تنحفظ مثل الواتساب: تكسي، فندق، دكتور… وترجع لها بأي وقت. Gemini يتذكر شنو انحچى بيها حتى يترجم أحسن.",
            color = c.onSurfaceVariant, textAlign = TextAlign.Center, fontSize = 14.sp,
        )
        Spacer(Modifier.height(20.dp))
        Button(onClick = onNew) { Text("محادثة جديدة", fontWeight = FontWeight.Bold) }
    }
}

// ======================= New chat =======================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewChatSheet(onDismiss: () -> Unit, onStart: (Topic, String) -> Unit) {
    val c = MaterialTheme.colorScheme
    var topic by rememberSaveable { mutableStateOf<Topic?>(null) }
    var name by rememberSaveable { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.surface) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column {
                Text("محادثة جديدة", fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
                Text("وين انت؟ يساعد الترجمة تفهم الكلام أحسن", fontSize = 14.sp, color = c.onSurfaceVariant)
            }
            Topic.choices.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { t ->
                        val on = topic == t
                        Surface(
                            onClick = { topic = if (on) null else t }, shape = RoundedCornerShape(18.dp),
                            color = if (on) topicColor(t).copy(alpha = .16f) else c.surfaceVariant.copy(alpha = .5f),
                            border = BorderStroke(if (on) 2.dp else 1.dp, if (on) topicColor(t) else c.outline.copy(alpha = .5f)),
                            modifier = Modifier.weight(1f),
                        ) {
                            Column(Modifier.padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(t.emoji, fontSize = 26.sp)
                                Text(t.label, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Text(t.hint, fontSize = 11.sp, color = c.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            OutlinedTextField(
                name, { name = it.take(30) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                label = { Text("اسم الطرف الثاني (اختياري)") },
                supportingText = { Text("مثلاً: علي، السايق. المترجم يخلّيه اسم وما يترجمه") },
            )
            Button(
                onClick = { onStart(topic ?: Topic.NONE, name) }, modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(50),
            ) { Text(if (topic == null) "ابدأ" else "ابدأ · ${topic!!.emoji} ${topic!!.label}", fontWeight = FontWeight.ExtraBold, fontSize = 16.sp) }
            if (topic != null) TextButton(onClick = { onStart(Topic.NONE, name) }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text("ابدأ بدون موضوع")
            }
        }
    }
}

// ======================= One chat =======================

@Composable
fun ChatScreen(vm: AppViewModel, chat: Chat, withMic: WithMic) {
    val c = MaterialTheme.colorScheme
    DisposableEffect(chat.id) { vm.chats.visible = true; onDispose { vm.chats.visible = false } }
    androidx.activity.compose.BackHandler { vm.leaveChat() }
    var typing by rememberSaveable { mutableStateOf(false) }
    var typeLang by rememberSaveable { mutableStateOf(Lang.AR) }
    var text by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(typing, typeLang) { if (typing) runCatching { focus.requestFocus() } }
    val busy = vm.liveOwner != null || vm.hearingOwner != null || vm.listeningOwner != null
    val draft = vm.chats.draft.takeIf { busy }
    val listState = rememberLazyListState()
    val count = chat.messages.size + (if (draft != null) 1 else 0)
    LaunchedEffect(count, draft?.translation) {
        if (vm.jumpTo != null) return@LaunchedEffect // a message picked from the search: stay on it
        val total = listState.layoutInfo.totalItemsCount; if (total > 0) listState.animateScrollToItem(total - 1)
    }
    var lit by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(chat.id, vm.jumpTo) {
        val ts = vm.jumpTo ?: return@LaunchedEffect
        val i = rows(chat).indexOfFirst { it.message?.ts == ts }
        if (i >= 0) { listState.scrollToItem(maxOf(0, i - 1)); lit = ts }
        vm.jumpTo = null
    }
    LaunchedEffect(lit) { if (lit != null) { kotlinx.coroutines.delay(2500); lit = null } }

    Column(Modifier.fillMaxSize().background(if (isDark(c)) c.background else Color(0xFFEFF3F2))) {
        ChatHeader(vm, chat, withMic)
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(), state = listState,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (chat.messages.isEmpty() && draft == null) item { ChatHint(vm, chat) }
            items(rows(chat), key = { it.key }) { r ->
                if (r.day != null) DaySeparator(r.day)
                else r.message?.let { m ->
                    Bubble(vm, chat, m, lit = lit == m.ts, onFix = { typeLang = m.from; text = if (m.heard == UNHEARD) "" else m.heard; typing = true })
                }
            }
            if (draft != null) item(key = "draft") { Bubble(vm, chat, draft, draft = true, onFix = {}) }
        }
        ChatStatus(vm)
        if (vm.replies.isNotEmpty()) Box(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) { QuickReplies(vm, compact = true) }
        if (vm.canRedo && (vm.liveOwner == null || vm.handsFree) && vm.hearingOwner == null) {
            TextButton(onClick = { vm.redoAccurate(conv = true) }, modifier = Modifier.padding(horizontal = 8.dp)) {
                Text("أعد آخر جملة بدقة (للأسعار والأسماء)", fontSize = 13.sp)
            }
        }
        Surface(color = c.surface, shadowElevation = 8.dp) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (typing) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Surface(onClick = { typeLang = typeLang.other }, shape = RoundedCornerShape(50), color = if (typeLang == Lang.AR) c.primaryContainer else SaffronSoft) {
                            Text(if (typeLang == Lang.AR) "عربي" else "فارسی", Modifier.padding(horizontal = 12.dp, vertical = 10.dp), fontWeight = FontWeight.Bold, color = if (typeLang == Lang.AR) c.primary else Color(0xFF6B4300))
                        }
                        Surface(shape = RoundedCornerShape(50), color = c.surfaceVariant, border = BorderStroke(1.dp, c.outline), modifier = Modifier.weight(1f)) {
                            Row(Modifier.padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                val send = { vm.convType(typeLang, text); text = "" }
                                BasicTextField(
                                    text, { text = it },
                                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.onSurface),
                                    cursorBrush = SolidColor(c.primary), singleLine = true,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                    keyboardActions = KeyboardActions(onSend = { send() }),
                                    modifier = Modifier.weight(1f).padding(vertical = 12.dp).focusRequester(focus),
                                    decorationBox = { inner -> Box { if (text.isEmpty()) Text(if (typeLang == Lang.AR) "اكتب بالعربي…" else "فارسی بنویسید…", color = c.onSurfaceVariant); inner() } },
                                )
                                IconButton(onClick = send) { Icon(Ic.Send, "ترجم", tint = c.primary) }
                            }
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LangMic(vm, Lang.AR, withMic, Modifier.weight(1f))
                    LangMic(vm, Lang.FA, withMic, Modifier.weight(1f))
                    Surface(
                        onClick = { typing = !typing }, shape = CircleShape,
                        color = if (typing) c.primary else c.primaryContainer, contentColor = if (typing) c.onPrimary else c.primary,
                        modifier = Modifier.size(52.dp),
                    ) { Box(contentAlignment = Alignment.Center) { Icon(Ic.Keyboard, "كيبورد") } }
                }
            }
        }
    }
}

private class Row_(val key: String, val day: String? = null, val message: ChatMessage? = null)

/** Messages with a date line wherever the day changes. */
private fun rows(chat: Chat): List<Row_> {
    val out = ArrayList<Row_>()
    var lastDay = -1L
    chat.messages.forEachIndexed { i, m ->
        val d = dayStart(m.ts)
        if (d != lastDay) { out.add(Row_("d$d", day = dayLabel(m.ts))); lastDay = d }
        out.add(Row_("m$i|${m.ts}", message = m))
    }
    return out
}

@Composable
private fun ChatHeader(vm: AppViewModel, chat: Chat, withMic: WithMic) {
    val c = MaterialTheme.colorScheme
    val bar = if (isDark(c)) c.surface else Firuzeh
    val link by GeminiLink.state.collectAsState()
    var menu by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    Surface(color = bar, contentColor = Color.White) {
        Row(Modifier.statusBarsPadding().fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = vm::leaveChat) { Icon(Ic.Back, "رجوع", tint = Color.White) }
            TopicAvatar(chat.topic, 40)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(chat.title, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val gem = when (link) {
                    GeminiLink.State.OK -> "Gemini شغّال"
                    GeminiLink.State.NO_KEY -> "بدون Gemini"
                    GeminiLink.State.OFFLINE -> "ماكو إنترنت"
                    GeminiLink.State.BAD_KEY -> "مفتاح Gemini غلط"
                    GeminiLink.State.UNKNOWN -> "يفحص Gemini…"
                    else -> "Gemini يحتاج VPN"
                }
                Text(
                    gem + (if (chat.other.isNotBlank()) " · ${chat.other}" else ""),
                    fontSize = 12.sp, color = Color.White.copy(alpha = .85f), maxLines = 1,
                )
            }
            val on = vm.handsFree
            Surface(
                onClick = { withMic { vm.toggleHandsFree() } }, shape = RoundedCornerShape(50),
                color = if (on) Saffron else Color.White.copy(alpha = .16f), contentColor = if (on) Color(0xFF2B1A00) else Color.White,
            ) {
                Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (on) Box(Modifier.size(8.dp).scale(1f + vm.micLevel).clip(CircleShape).background(Color(0xFF2B1A00)))
                    else Icon(Ic.Mic, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(if (on) "إيقاف" else "بدون أزرار", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Ic.More, "المزيد", tint = Color.White) }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text("رسالة صوتية لواتساب") }, onClick = { menu = false; withMic { vm.recordNote() } })
                    if (vm.hasRecording) DropdownMenuItem(text = { Text("اسمع آخر تسجيل") }, onClick = { menu = false; vm.playRecording() })
                    if (chat.messages.isNotEmpty()) DropdownMenuItem(text = { Text("انسخ المحادثة كلها") }, onClick = {
                        menu = false
                        ctx.copyText(chat.messages.joinToString("\n\n") { "${speakerName(chat, it)}: ${it.heard}\n→ ${it.translation}" })
                        vm.toast("انتسخت المحادثة")
                    })
                    DropdownMenuItem(text = { Text("غيّر الاسم") }, onClick = { menu = false; rename = true })
                    DropdownMenuItem(text = { Text("امسح المحادثة", color = c.error) }, onClick = { menu = false; confirmDelete = true })
                }
            }
        }
    }
    if (rename) {
        var t by remember { mutableStateOf(chat.title) }
        AlertDialog(
            onDismissRequest = { rename = false },
            title = { Text("اسم المحادثة") },
            text = { OutlinedTextField(t, { t = it.take(40) }, singleLine = true) },
            confirmButton = { TextButton(onClick = { vm.chats.rename(chat.id, t); rename = false }) { Text("حفظ") } },
            dismissButton = { TextButton(onClick = { rename = false }) { Text("إلغاء") } },
        )
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("تمسح المحادثة؟") },
        text = { Text("تنمسح كل رسائلها. الترجمات تبقى بالسجل.") },
        confirmButton = { TextButton(onClick = { confirmDelete = false; vm.deleteChat(chat.id) }) { Text("امسح", color = c.error) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("لا") } },
    )
}

@Composable
private fun ChatHint(vm: AppViewModel, chat: Chat) {
    val c = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(16.dp), color = c.surface.copy(alpha = .9f), modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp, horizontal = 12.dp)) {
        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(chat.topic.emoji, fontSize = 32.sp)
            Text("اضغط «عربي» واحچي، أو خلّي الطرف الثاني يضغط «فارسی»", fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text(
                "الترجمة تنقرى بصوت للطرف الثاني وتنحفظ هنا. «بدون أزرار» فوق: حط الهاتف بينكم واحچوا.",
                fontSize = 13.sp, color = c.onSurfaceVariant, textAlign = TextAlign.Center,
            )
            // in a taxi: the saved addresses, one tap to show and read one to the driver
            if (chat.topic == Topic.TAXI && vm.places.isNotEmpty()) {
                Text("📍 ورّي السايق وين رايح:", fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                vm.places.take(4).forEach { p -> Pill(p.name.ifBlank { p.fa.take(24) }) { vm.showPlace(p) } }
            }
        }
    }
}

@Composable
private fun DaySeparator(label: String) {
    val c = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
        Surface(shape = RoundedCornerShape(50), color = c.surface.copy(alpha = .85f)) {
            Text(label, Modifier.padding(horizontal = 12.dp, vertical = 4.dp), fontSize = 12.sp, color = c.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Bubble(vm: AppViewModel, chat: Chat, m: ChatMessage, draft: Boolean = false, lit: Boolean = false, onFix: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val mine = m.from == Lang.AR
    val speakingNow by vm.speaker.speaking.collectAsState()
    val lastVoice by vm.speaker.lastVoice.collectAsState()
    val isPlaying = !draft && speakingNow && lastVoice?.text == m.translation
    var menu by remember { mutableStateOf(false) }
    val bg = when {
        mine -> c.surface
        isDark(c) -> Color(0xFF4A3816)
        else -> SaffronSoft
    }
    // RTL: Start is the right side. The traveller's bubbles are on the right, the Iranian's on the left.
    Box(Modifier.fillMaxWidth(), contentAlignment = if (mine) Alignment.CenterStart else Alignment.CenterEnd) {
        Box {
            Surface(
                shape = RoundedCornerShape(topStart = if (mine) 4.dp else 18.dp, topEnd = if (mine) 18.dp else 4.dp, bottomStart = 18.dp, bottomEnd = 18.dp),
                color = bg, shadowElevation = 1.dp,
                border = when {
                    lit -> BorderStroke(3.dp, Saffron) // picked from the search
                    isPlaying -> BorderStroke(2.dp, if (mine) c.primary else Saffron)
                    else -> null
                },
                modifier = Modifier.widthIn(max = 320.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .combinedClickable(enabled = !draft, onClick = { vm.replayMessage(m) }, onLongClick = { menu = true }),
            ) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 9.dp)) {
                    Text(
                        (if (mine) "آني" else chat.other.ifBlank { "الطرف الثاني" }) + " · " + if (m.heard == UNHEARD) "…" else m.heard,
                        fontSize = 13.sp, color = c.onSurfaceVariant.copy(alpha = if (draft) .6f else 1f),
                    )
                    if (m.translation.isNotEmpty()) Text(
                        m.translation, fontSize = 20.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold,
                        color = (if (mine) c.onSurface else if (isDark(c)) Color(0xFFFFE2B0) else Color(0xFF3D2800)).copy(alpha = if (draft) .5f else 1f),
                    )
                    else Dots()
                    if (!draft) {
                        // the Persian side: what the traveller says translated, or what the Iranian said
                        if (mine) Saying(vm, m.translation)
                        // the Iranian's figure comes from his own Persian words; the Arabic translation is checked against it
                        MoneyChips(vm, if (mine) m.translation else m.heard, arabic = if (mine) "" else m.translation)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                        if (draft) Text("يترجم…", fontSize = 11.sp, color = c.onSurfaceVariant)
                        else if (vm.reworking == m.ts) Text("Gemini يشتغل عليها…", fontSize = 11.sp, color = c.primary, fontWeight = FontWeight.Bold)
                        else {
                            Text(SimpleDateFormat("h:mm a", arIQ).format(Date(m.ts)), fontSize = 11.sp, color = c.onSurfaceVariant)
                            if (lastVoice?.text == m.translation) {
                                Text(" · " + lastVoice!!.label, fontSize = 11.sp, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                            }
                            Spacer(Modifier.width(6.dp))
                            Icon(Ic.Speaker, "اسمع", Modifier.size(15.dp), tint = if (isPlaying) (if (mine) c.primary else Saffron) else c.onSurfaceVariant.copy(alpha = .6f))
                            // one tap: the translation fills the screen, to show it where the voice is not heard
                            Box(Modifier.padding(start = 6.dp).size(30.dp).clip(CircleShape).clickable { vm.showMessage(m) }, contentAlignment = Alignment.Center) {
                                Icon(Ic.Expand, "ورّي الشاشة", Modifier.size(18.dp), tint = if (mine) c.primary else Saffron)
                            }
                            if (vm.history.isFav(m.heard, m.translation)) Icon(Ic.Star, null, Modifier.padding(start = 4.dp).size(14.dp), tint = Saffron)
                        }
                    }
                }
            }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem(text = { Text("كبّر") }, leadingIcon = { Icon(Ic.Expand, null) }, onClick = { menu = false; vm.showMessage(m) })
                DropdownMenuItem(text = { Text("نسخ") }, leadingIcon = { Icon(Ic.Copy, null) }, onClick = { menu = false; ctx.copyText(m.translation); vm.toast("انتسخت") })
                DropdownMenuItem(text = { Text("مشاركة بالواتساب") }, leadingIcon = { Icon(Ic.Share, null) }, onClick = { menu = false; ctx.shareToWhatsApp(m.translation) })
                DropdownMenuItem(text = { Text("رسالة صوتية لواتساب") }, leadingIcon = { Icon(Ic.Send, null) }, onClick = { menu = false; vm.noteFromMessage(m) })
                val fav = vm.history.isFav(m.heard, m.translation)
                DropdownMenuItem(text = { Text(if (fav) "شيل من المحفوظة" else "حفظ") }, leadingIcon = { Icon(Ic.Star, null, tint = if (fav) Saffron else c.onSurfaceVariant) }, onClick = { menu = false; vm.history.toggleFav(m.heard, m.translation, m.from) })
                if (GEMINI_REWORK && m.heard != UNHEARD) {
                    DropdownMenuItem(
                        text = { Column { Text("صحّح الترجمة"); Text("Gemini يراجعها ويصلّحها إذا بيها غلط", fontSize = 11.sp, color = c.onSurfaceVariant) } },
                        leadingIcon = { Icon(Ic.Check, null) }, onClick = { menu = false; vm.fixTranslation(m) },
                    )
                    if (mine) DropdownMenuItem(
                        text = { Column { Text("قولها بأدب أكثر"); Text("بالتعارف الإيراني: لطفاً، ببخشید…", fontSize = 11.sp, color = c.onSurfaceVariant) } },
                        leadingIcon = { Icon(Ic.Heart, null, tint = Saffron) }, onClick = { menu = false; vm.politer(m) },
                    )
                }
                DropdownMenuItem(text = { Text(if (mine) "عدّل كلامي واكتبه من جديد" else "اكتب كلامه من جديد") }, leadingIcon = { Icon(Ic.Keyboard, null) }, onClick = { menu = false; Telemetry.count("fix_by_hand"); onFix() })
                if (Telemetry.available && m.heard != UNHEARD) {
                    HorizontalDivider()
                    DropdownMenuItem(text = { Text("👍  الترجمة صحيحة") }, onClick = { menu = false; vm.rate(m, good = true) })
                    DropdownMenuItem(text = { Text("👎  الترجمة غلط") }, onClick = { menu = false; vm.rate(m, good = false) })
                }
            }
        }
    }
}

/** How to say a Persian translation in Arabic letters, so the traveller can say it himself. */
@Composable
fun Saying(vm: AppViewModel, fa: String, fontSize: Int = 15) {
    // a short wait: while typing, the translation changes many times and only the one that stays is asked about
    LaunchedEffect(fa) { kotlinx.coroutines.delay(700); vm.askSaying(fa) }
    if (!vm.showSaying) return
    val s = vm.sayings[fa.trim()] ?: return
    val c = MaterialTheme.colorScheme
    Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.Top) {
        Text("تُلفظ: ", fontSize = 12.sp, color = c.primary, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 2.dp))
        Text(s, fontSize = fontSize.sp, lineHeight = (fontSize * 1.6).sp, color = c.onSurfaceVariant)
    }
}

/**
 * Prices in a Persian sentence as figures, with toman and rial told apart (and in dinar at the traveller's rate):
 * what confuses visitors most. A tap shows the figure big for the seller. With [arabic], the translation's own figure
 * is checked against the Persian, and a different one is warned about.
 */
@Composable
fun MoneyChips(vm: AppViewModel, fa: String, arabic: String = "") {
    val amounts = remember(fa) { PersianMoney.find(fa).take(3) }
    if (amounts.isEmpty()) return
    val wrong = remember(fa, arabic) { if (arabic.isBlank()) null else PersianMoney.mismatch(fa, arabic) }
    val c = MaterialTheme.colorScheme
    Column(Modifier.padding(top = 5.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (wrong != null) Surface(shape = RoundedCornerShape(10.dp), color = c.errorContainer) {
            Text(
                "⚠️ انتبه للسعر: الترجمة تگول ${PersianMoney.arabic(wrong.second)}، بس هو گال ${PersianMoney.arabic(wrong.first.value)}" +
                    when (wrong.first.unit) { PersianMoney.Unit.TOMAN -> " تومان"; PersianMoney.Unit.RIAL -> " ريال"; else -> "" },
                Modifier.padding(horizontal = 8.dp, vertical = 4.dp), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = c.onErrorContainer,
            )
        }
        amounts.forEach { a ->
            Surface(onClick = { vm.showMoney(a) }, shape = RoundedCornerShape(10.dp), color = if (isDark(c)) Color(0xFF1E3A2A) else Color(0xFFE3F4EA)) {
                Text(
                    "💰 " + PersianMoney.describe(a, vm.tomanPerDinar), Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (isDark(c)) Color(0xFFB8E8C8) else Color(0xFF14532D),
                )
            }
        }
    }
}

/** What the phone is doing right now, above the mics. */
@Composable
private fun ChatStatus(vm: AppViewModel) {
    val c = MaterialTheme.colorScheme
    val s = when {
        vm.hearingOwner != null -> vm.hearingStage.ifEmpty { "يترجم…" }
        vm.liveOwner != null -> liveLabel(vm) + if (vm.verifying) " · يتأكد…" else ""
        vm.listeningOwner != null -> "● يسمع… اضغط المايك إذا خلصت"
        vm.verifying -> "يتأكد من آخر ترجمة…"
        else -> return
    }
    Text(s, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), fontSize = 13.sp, color = c.primary, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
}

@Composable
private fun LangMic(vm: AppViewModel, lang: Lang, withMic: WithMic, modifier: Modifier) {
    val owner = "conv-" + lang.code
    val liveHere = vm.liveOwner == owner
    val listening = vm.listeningOwner == owner || liveHere
    val thinking = vm.hearingOwner == owner
    val base = if (lang == Lang.AR) Firuzeh else Saffron
    val on = listening || thinking
    Surface(
        onClick = { withMic { vm.convMic(lang) } }, shape = RoundedCornerShape(50),
        color = if (on) base.copy(alpha = .18f) else base, contentColor = if (on) base else if (lang == Lang.AR) Color.White else Color(0xFF2B1A00),
        border = if (on) BorderStroke(2.dp, base) else null,
        modifier = modifier.height(56.dp),
    ) {
        Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            if (thinking) Dots() else Icon(if (listening) Ic.Stop else Ic.Mic, null, Modifier.scale(if (listening) 1f + vm.micLevel * .5f else 1f))
            Spacer(Modifier.width(6.dp))
            Text(
                when {
                    thinking -> if (lang == Lang.FA) "ترجمه…" else "يترجم…"
                    liveHere && vm.liveState == LiveInterpreter.State.CONNECTING -> "…"
                    listening -> if (lang == Lang.FA) "تمام شد؟" else "خلصت؟"
                    else -> if (lang == Lang.AR) "عربي" else "فارسی"
                },
                fontWeight = FontWeight.ExtraBold, fontSize = 17.sp,
            )
        }
    }
}

/** The way into «رحلتي إلى إيران», on top of the chats: how many places are saved, or what it does. */
@Composable
private fun TripEntry(vm: AppViewModel) {
    val c = MaterialTheme.colorScheme
    val n = vm.trip.book.places.size
    Surface(onClick = { vm.stopAll(); vm.trip.open = true }, shape = RoundedCornerShape(20.dp), color = c.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("✈️", fontSize = 26.sp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("رحلتي إلى إيران", fontWeight = FontWeight.Bold, color = c.onSecondaryContainer)
                Text(
                    if (n == 0) "شارك منشور أو صورة لمكان، والذكاء الاصطناعي يجيب دوامه وتقييمه وعنوانه"
                    else "محفوظ: " + counted(n, "مكان", "مكانين", "أماكن") + (vm.trip.work?.let { if (it.error == null) " · يحلل مكان جديد…" else "" } ?: ""),
                    fontSize = 13.sp, color = c.onSecondaryContainer, maxLines = 2,
                )
            }
        }
    }
}
