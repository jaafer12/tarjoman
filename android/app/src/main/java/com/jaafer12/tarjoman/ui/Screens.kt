package com.jaafer12.tarjoman.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jaafer12.tarjoman.AppViewModel
import com.jaafer12.tarjoman.ConvSide
import com.jaafer12.tarjoman.Lang
import com.jaafer12.tarjoman.LiveInterpreter
import com.jaafer12.tarjoman.PHRASES
import com.jaafer12.tarjoman.QUICK
import com.jaafer12.tarjoman.ShowData
import com.jaafer12.tarjoman.normalize
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ======================= Translate =======================

@Composable
fun TranslateScreen(vm: AppViewModel, withMic: WithMic) {
    val c = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val speaking by vm.speaker.speaking.collectAsState()
    val lastVoice by vm.speaker.lastVoice.collectAsState()
    val inputFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    // The microphone sits in its own bar under the content, so it never covers anything.
    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Gap,
        ) {
            // language bar
            Surface(shape = RoundedCornerShape(50), color = c.surface, shadowElevation = 2.dp) {
                Row(Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    LangChip(vm.from.label, true, Modifier.weight(1f)) { vm.swap() }
                    Surface(onClick = { vm.swap() }, shape = CircleShape, color = c.primary, contentColor = c.onPrimary, modifier = Modifier.size(46.dp)) {
                        Box(contentAlignment = Alignment.Center) { Icon(Ic.Swap, "بدّل اللغات") }
                    }
                    LangChip(vm.from.other.label, false, Modifier.weight(1f)) { vm.swap() }
                }
            }

            // input
            Surface(shape = CardShape, color = c.surface, shadowElevation = 1.dp) {
                Column(Modifier.padding(16.dp)) {
                    BasicTextField(
                        value = vm.input,
                        onValueChange = vm::onInput,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 21.sp, lineHeight = 32.sp, color = c.onSurface),
                        cursorBrush = SolidColor(c.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { vm.submit() }),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 84.dp).focusRequester(inputFocus),
                        decorationBox = { inner ->
                            Box {
                                if (vm.input.isEmpty()) Text(
                                    if (vm.from == Lang.AR) "اكتب أو اضغط المايك واحچي…" else "بنویسید یا میکروفون را بزنید…",
                                    fontSize = 19.sp, color = c.onSurfaceVariant,
                                )
                                inner()
                            }
                        },
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            when {
                                vm.liveOwner == "main" -> liveLabel(vm)
                                vm.listeningOwner == "main" -> "● يسمع… احچي، ويوقف لحاله لمن تسكت ثانيتين"
                                vm.hearingOwner == "main" -> vm.hearingStage
                                vm.verifying -> "⏳ يتأكد من الترجمة…"
                                else -> ""
                            },
                            color = c.error, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.weight(1f),
                        )
                        if (vm.input.isNotEmpty()) TextButton(onClick = vm::clearInput) { Text("مسح") }
                    }
                    // After a recording: check the microphone, redo with the accurate hearing, or fix a word by hand
                    if (vm.hasRecording && vm.listeningOwner == null && vm.hearingOwner == null && vm.liveOwner == null && vm.input.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (vm.canRedo) item { Pill("أعد بدقة (للأسعار والأسماء)") { vm.redoAccurate(conv = false) } }
                            item { Pill("اسمع تسجيلك") { vm.playRecording() } }
                            item { Pill("مو هذا قصدي؟ صحّحه") { inputFocus.requestFocus() } }
                        }
                    }
                }
            }

            // output
            Surface(shape = CardShape, color = c.surfaceVariant, border = BorderStroke(1.dp, c.outline)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(vm.from.other.label, color = c.primary, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                        if (vm.busy) { Spacer(Modifier.width(8.dp)); Dots() }
                        Spacer(Modifier.weight(1f))
                        Text(vm.engine, fontSize = 11.sp, color = c.onSurfaceVariant)
                    }
                    val err = vm.error
                    when {
                        err != null -> Text(err, color = c.error)
                        vm.output.isEmpty() -> Text("الترجمة تظهر هنا فوراً", color = c.onSurfaceVariant)
                        else -> Text(
                            vm.output, fontSize = 26.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold,
                            color = c.secondary.copy(alpha = if (vm.provisional) .55f else 1f),
                        )
                    }
                    val ready = vm.output.isNotEmpty() && err == null && !vm.provisional
                    Button(
                        onClick = { if (speaking) vm.stopSpeaking() else vm.speak(vm.output, vm.from.other) },
                        enabled = ready,
                        modifier = Modifier.fillMaxWidth().height(56.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = if (speaking) Saffron else c.primary, contentColor = if (speaking) Color(0xFF2B1A00) else c.onPrimary),
                    ) {
                        Icon(if (speaking) Ic.Stop else Ic.Speaker, null)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            if (speaking) "إيقاف الصوت" else if (vm.from.other == Lang.FA) "شغّل الصوت بالفارسي للطرف الثاني" else "شغّل الصوت بالعربي",
                            fontSize = 16.sp, fontWeight = FontWeight.ExtraBold,
                        )
                    }
                    lastVoice?.takeIf { ready && it.text == vm.output }?.let {
                        Text(it.label, fontSize = 11.sp, color = c.onSurfaceVariant, modifier = Modifier.align(Alignment.CenterHorizontally))
                    }
                    Row {
                        SmallAction(Ic.Expand, "كبّر", ready, Modifier.weight(1f)) { vm.show = ShowData(vm.output, vm.from.other, vm.input) }
                        SmallAction(Ic.Copy, "نسخ", ready, Modifier.weight(1f)) { ctx.copyText(vm.output) }
                        SmallAction(Ic.Send, "صوت لواتساب", ready && vm.hasKey, Modifier.weight(1f)) { vm.noteFromOutput() }
                        SmallAction(
                            Ic.Star, "حفظ", ready, Modifier.weight(1f),
                            tint = if (ready && vm.history.isFav(vm.input.trim(), vm.output)) Saffron else null,
                        ) { vm.history.toggleFav(vm.input.trim(), vm.output, vm.from) }
                    }
                }
            }

            QuickReplies(vm)

            // WhatsApp voice messages: record Arabic → a Persian voice message to send
            Surface(
                onClick = { withMic { vm.recordNote() } }, shape = CardShape, color = c.primaryContainer, contentColor = c.primary,
            ) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Ic.Send, null)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("رسالة صوتية بالفارسي لواتساب", fontWeight = FontWeight.ExtraBold)
                        Text("احچي بالعربي، ويطلع لك صوت فارسي ترسله. وللرسائل اللي تجيك: شارك الرسالة من واتساب ← ترجمان", fontSize = 12.sp, color = c.onSurfaceVariant)
                    }
                }
            }

            Text("عبارات سريعة", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = c.onSurfaceVariant)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(QUICK) { q -> Pill(q) { vm.quick(q) } }
            }
        }

        // microphone
        HorizontalDivider(color = c.outline.copy(alpha = .5f))
        Column(Modifier.fillMaxWidth().background(c.background).padding(top = 10.dp, bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val liveHere = vm.liveOwner == "main"
            MicButton(
                listening = vm.listeningOwner == "main" || liveHere, size = 78, level = vm.micLevel,
                busy = vm.hearingOwner == "main" || (liveHere && vm.liveState == LiveInterpreter.State.CONNECTING),
            ) { withMic { vm.mainMic() } }
            Spacer(Modifier.height(4.dp))
            Text(
                when {
                    liveHere -> "احچي عربي أو فارسي · اضغط إذا خلصت"
                    vm.listeningOwner == "main" -> "اضغط إذا خلصت حچي"
                    vm.hearingOwner == "main" -> "يترجم…"
                    vm.liveVoice && vm.hasKey -> "ترجمة صوتية فورية"
                    vm.from == Lang.AR -> "احچي بالعربي"
                    else -> "فارسی صحبت کنید"
                },
                fontSize = 13.sp, color = c.onSurfaceVariant,
            )
        }
    }
}

fun liveLabel(vm: AppViewModel): String = when (vm.liveState) {
    LiveInterpreter.State.CONNECTING -> "يتصل…"
    LiveInterpreter.State.LISTENING -> "● يسمع… احچي بأي لغة"
    LiveInterpreter.State.SPEAKING -> "🔊 يترجم بصوت…"
    else -> ""
}

/** Three suggested replies to what the Iranian said: tap one and it is spoken in Persian. */
@Composable
fun QuickReplies(vm: AppViewModel, compact: Boolean = false) {
    if (vm.replies.isEmpty()) return
    val c = MaterialTheme.colorScheme
    if (compact) { // one swipeable row, for the small conversation half
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(vm.replies) { r ->
                Surface(onClick = { vm.sayReply(r) }, shape = RoundedCornerShape(16.dp), color = c.primaryContainer) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Text(r.ar, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text(r.fa, fontSize = 12.sp, color = c.onSurfaceVariant)
                    }
                }
            }
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("ردود سريعة", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = c.primary, modifier = Modifier.weight(1f))
            TextButton(onClick = vm::dismissReplies) { Text("إخفاء", fontSize = 12.sp) }
        }
        vm.replies.forEach { r ->
            Surface(onClick = { vm.sayReply(r) }, shape = RoundedCornerShape(16.dp), color = c.primaryContainer) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(r.ar, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text(r.fa, fontSize = 13.sp, color = c.onSurfaceVariant)
                    }
                    Icon(Ic.Speaker, "قلها", tint = c.primary)
                }
            }
        }
    }
}

@Composable
private fun LangChip(text: String, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Surface(onClick = onClick, shape = RoundedCornerShape(50), color = if (active) c.primaryContainer else Color.Transparent, modifier = modifier) {
        Text(
            text, Modifier.padding(vertical = 12.dp).fillMaxWidth(), fontWeight = FontWeight.Bold,
            color = if (active) c.primary else c.onSurface, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

@Composable
private fun SmallAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean, modifier: Modifier, tint: Color? = null, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).clickable(enabled = enabled, onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val col = tint ?: if (enabled) c.onSurface else c.onSurfaceVariant.copy(alpha = .4f)
        Icon(icon, null, tint = col)
        Text(label, fontSize = 12.sp, color = col)
    }
}

@Composable
fun Dots() {
    val t = rememberInfiniteTransition(label = "dots")
    val a by t.animateFloat(.3f, 1f, infiniteRepeatable(tween(500), RepeatMode.Reverse), label = "a")
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        repeat(3) { Box(Modifier.size(6.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = if (it == 1) a else 1.3f - a))) }
    }
}

@Composable
fun MicButton(listening: Boolean, size: Int, level: Float = 0f, busy: Boolean = false, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val t = rememberInfiniteTransition(label = "pulse")
    val s by t.animateFloat(1f, 1.35f, infiniteRepeatable(tween(900), RepeatMode.Restart), label = "s")
    val alpha by t.animateFloat(.45f, 0f, infiniteRepeatable(tween(900), RepeatMode.Restart), label = "al")
    Box(contentAlignment = Alignment.Center) {
        if (listening) Box(Modifier.size(size.dp).scale(s + level * 0.6f).clip(CircleShape).background(Saffron.copy(alpha = alpha + level * 0.3f)))
        Surface(
            onClick = onClick, shape = CircleShape, shadowElevation = 8.dp,
            color = if (listening) Saffron else c.primary, contentColor = if (listening) Color(0xFF2B1A00) else c.onPrimary,
            modifier = Modifier.size(size.dp),
        ) {
            Box(contentAlignment = Alignment.Center) { if (busy) Dots() else Icon(if (listening) Ic.Stop else Ic.Mic, "المايك", Modifier.size((size * 0.42).dp)) }
        }
    }
}

// ======================= Conversation =======================

@Composable
fun ConversationScreen(vm: AppViewModel, withMic: WithMic) {
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize()) {
        ConvHalf(vm, Lang.FA, vm.convFa, "طرف مقابل · فارسی", "صحبت کنید", "اینجا بنویسید…", withMic, Modifier.weight(1f).rotate(180f).background(c.surface))
        HorizontalDivider(color = c.outline)
        // Hands-free: the phone hears who is speaking, translates out loud, and listens again.
        val on = vm.handsFree
        Surface(
            onClick = { withMic { vm.toggleHandsFree() } },
            color = if (on) Saffron else c.primaryContainer, contentColor = if (on) Color(0xFF2B1A00) else c.primary,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (on) Ic.Stop else Ic.Mic, null)
                Spacer(Modifier.width(8.dp))
                Text(
                    if (on) "محادثة بدون أزرار · ${liveLabel(vm)}${if (vm.verifying) " · يتأكد…" else ""}  (اضغط للإيقاف)" else "محادثة بدون أزرار: حط الهاتف بينكم واحچوا",
                    fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, modifier = Modifier.weight(1f),
                )
                if (on) Box(Modifier.size(10.dp).scale(1f + vm.micLevel).clip(CircleShape).background(Color(0xFF2B1A00)))
            }
        }
        HorizontalDivider(color = c.outline)
        ConvHalf(vm, Lang.AR, vm.convAr, "أنا · العربية", "احچي", "اكتب هنا…", withMic, Modifier.weight(1f))
    }
}

@Composable
private fun ConvHalf(
    vm: AppViewModel, lang: Lang, side: ConvSide, title: String, micLabel: String, hint: String,
    withMic: WithMic, modifier: Modifier,
) {
    val c = MaterialTheme.colorScheme
    var typing by rememberSaveable { mutableStateOf(false) }
    var text by rememberSaveable { mutableStateOf("") }
    val liveHere = vm.liveOwner == "conv-" + lang.code
    val listening = vm.listeningOwner == "conv-" + lang.code || liveHere
    val thinking = vm.hearingOwner == "conv-" + lang.code
    Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = c.primary, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, modifier = Modifier.weight(1f))
            IconButton(onClick = { vm.replay(lang) }) { Icon(Ic.Speaker, "أعد الصوت", tint = c.primary) }
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center) {
            if (side.caption.isNotEmpty()) Text(side.caption, fontSize = 13.sp, color = c.onSurfaceVariant)
            Text(
                side.text, fontSize = 24.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold,
                color = c.secondary.copy(alpha = if (side.provisional) .55f else 1f),
            )
        }
        if (lang == Lang.AR) {
            QuickReplies(vm, compact = true)
            if (vm.canRedo && (vm.liveOwner == null || vm.handsFree) && vm.hearingOwner == null) {
                TextButton(onClick = { vm.redoAccurate(conv = true) }, contentPadding = PaddingValues(0.dp)) {
                    Text("أعد آخر جملة بدقة (للأسعار والأسماء)", fontSize = 13.sp)
                }
            }
        }
        if (typing) {
            Surface(shape = RoundedCornerShape(50), color = c.surfaceVariant, border = BorderStroke(1.dp, c.outline)) {
                Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    BasicTextField(
                        text, { text = it },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.onSurface),
                        cursorBrush = SolidColor(c.primary), singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { vm.convType(lang, text); text = "" }),
                        modifier = Modifier.weight(1f).padding(vertical = 12.dp),
                        decorationBox = { inner -> Box { if (text.isEmpty()) Text(hint, color = c.onSurfaceVariant); inner() } },
                    )
                    IconButton(onClick = { vm.convType(lang, text); text = "" }) { Icon(Ic.Send, "ترجم", tint = c.primary) }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = { withMic { vm.convMic(lang) } },
                modifier = Modifier.weight(1f).height(60.dp), shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(containerColor = if (listening) Saffron else c.primary, contentColor = if (listening) Color(0xFF2B1A00) else c.onPrimary),
            ) {
                Icon(if (listening) Ic.Stop else Ic.Mic, null)
                Spacer(Modifier.width(8.dp))
                Text(
                    when {
                        thinking -> vm.hearingStage.ifEmpty { if (lang == Lang.FA) "در حال ترجمه…" else "يترجم…" }
                        liveHere && vm.liveState == LiveInterpreter.State.SPEAKING -> if (lang == Lang.FA) "در حال ترجمه…" else "يترجم بصوت…"
                        liveHere && vm.liveState == LiveInterpreter.State.CONNECTING -> "…"
                        listening -> if (lang == Lang.FA) "گوش می‌دهم… (تمام شد؟ بزنید)" else "يسمع… (اضغط إذا خلصت)"
                        else -> micLabel
                    },
                    fontSize = 17.sp, fontWeight = FontWeight.ExtraBold,
                )
            }
            Surface(onClick = { typing = !typing }, shape = CircleShape, color = c.primaryContainer, contentColor = c.primary, modifier = Modifier.size(52.dp)) {
                Box(contentAlignment = Alignment.Center) { Icon(Ic.Keyboard, "كيبورد") }
            }
        }
    }
}

// ======================= Phrases =======================

@Composable
fun PhrasesScreen(vm: AppViewModel) {
    val c = MaterialTheme.colorScheme
    var cat by rememberSaveable { mutableIntStateOf(0) }
    var q by rememberSaveable { mutableStateOf("") }
    val items = remember(cat, q) {
        val n = normalize(q)
        if (n.isEmpty()) PHRASES[cat].items
        else PHRASES.flatMap { it.items }.filter { normalize(it.ar).contains(n) || normalize(it.fa).contains(n) }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Surface(shape = RoundedCornerShape(50), color = c.surface, shadowElevation = 1.dp) {
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Ic.Search, null, tint = c.onSurfaceVariant)
                    Spacer(Modifier.width(8.dp))
                    BasicTextField(
                        q, { q = it }, singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.onSurface), cursorBrush = SolidColor(c.primary),
                        modifier = Modifier.weight(1f).padding(vertical = 14.dp),
                        decorationBox = { inner -> Box { if (q.isEmpty()) Text("دوّر على عبارة…", color = c.onSurfaceVariant); inner() } },
                    )
                }
            }
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(PHRASES) { i, g -> Pill(g.title, selected = q.isEmpty() && i == cat) { cat = i; q = "" } }
            }
        }
        item {
            Text("اضغط على أي عبارة: تنقرى بصوت فارسي وتكبر على الشاشة. تشتغل بدون إنترنت.", fontSize = 13.sp, color = c.onSurfaceVariant)
        }
        items(items) { p ->
            Surface(onClick = { vm.phraseTap(p) }, shape = RoundedCornerShape(18.dp), color = c.surface, shadowElevation = 1.dp) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(p.ar, fontSize = 14.sp, color = c.onSurfaceVariant)
                        Text(p.fa, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    }
                    IconButton(onClick = { vm.speak(p.fa, Lang.FA) }) { Icon(Ic.Speaker, "اسمع", tint = c.primary) }
                }
            }
        }
        if (items.isEmpty()) item { Text("ما لگيت عبارة. جرّب تكتبها بشاشة الترجمة.", color = c.onSurfaceVariant, modifier = Modifier.padding(24.dp)) }
    }
}

// ======================= History =======================

@Composable
fun HistoryScreen(vm: AppViewModel) {
    val c = MaterialTheme.colorScheme
    var favOnly by rememberSaveable { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    val list = vm.history.items.filter { !favOnly || it.fav }
    val fmt = remember { SimpleDateFormat("d MMM · h:mm a", Locale.forLanguageTag("ar-IQ")) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Pill("الكل", !favOnly) { favOnly = false }
                Pill("المحفوظة", favOnly) { favOnly = true }
                Spacer(Modifier.weight(1f))
                if (!favOnly && vm.history.items.isNotEmpty()) TextButton(onClick = { confirm = true }) { Text("مسح السجل", color = c.error) }
            }
        }
        if (list.isEmpty()) item {
            Column(Modifier.fillMaxWidth().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Ic.History, null, Modifier.size(48.dp), tint = c.onSurfaceVariant.copy(alpha = .5f))
                Spacer(Modifier.height(8.dp))
                Text(
                    if (favOnly) "ما حفظت شي بعد. اضغط النجمة على أي ترجمة." else "ماكو ترجمات بعد. كل شي تترجمه ينحفظ هنا ويشتغل بدون إنترنت.",
                    color = c.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
        items(list, key = { "${it.ts}|${it.from.code}|${it.src}" }) { h ->
            Surface(onClick = { vm.show = ShowData(h.out, h.from.other, h.src); vm.speak(h.out, h.from.other) }, shape = RoundedCornerShape(18.dp), color = c.surface, shadowElevation = 1.dp) {
                Row(Modifier.padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(h.src, fontSize = 14.sp, color = c.onSurfaceVariant)
                        Text(h.out, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Text("${h.from.label} ← ${h.from.other.label} · ${fmt.format(Date(h.ts))}", fontSize = 11.sp, color = c.onSurfaceVariant)
                    }
                    IconButton(onClick = { vm.history.toggleFav(h.src, h.out, h.from) }) {
                        Icon(Ic.Star, "حفظ", tint = if (h.fav) Saffron else c.onSurfaceVariant.copy(alpha = .35f))
                    }
                }
            }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("مسح السجل؟") },
        text = { Text("تنمسح كل الترجمات عدا المحفوظة بالنجمة. ما تگدر ترجعها.") },
        confirmButton = { TextButton(onClick = { vm.history.clear(); confirm = false }) { Text("إي، امسح", color = c.error) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("لا") } },
    )
}
