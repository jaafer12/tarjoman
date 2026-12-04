package com.jaafer12.tarjoman.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jaafer12.tarjoman.AppViewModel
import com.jaafer12.tarjoman.ConvSide
import com.jaafer12.tarjoman.Lang
import com.jaafer12.tarjoman.LiveInterpreter

private val SaffronInk = Color(0xFF3A2400)
private val Night = Color(0xFF15181B)

/**
 * «وجه لوجه»: the phone lies between two people. The Persian half, in saffron, is turned upside down for the
 * person across the table; the Arabic half, in turquoise, faces the traveller. Each half has its own mic,
 * the last thing said in big letters, a keyboard and a replay button. Every turn is also saved as a chat.
 */
@Composable
fun FaceToFaceScreen(vm: AppViewModel, withMic: WithMic) {
    DisposableEffect(Unit) { vm.enterFace(); onDispose { vm.leaveFace() } }
    Column(Modifier.fillMaxSize().background(Night)) {
        FaceHalf(vm, Lang.FA, vm.convFa, withMic, Modifier.weight(1f).rotate(180f))
        FaceBar(vm)
        FaceHalf(vm, Lang.AR, vm.convAr, withMic, Modifier.weight(1f))
    }
}

/** The dark seam between the halves: a new conversation, hands-free, and the written messages. */
@Composable
private fun FaceBar(vm: AppViewModel) {
    Row(
        Modifier.fillMaxWidth().background(Night).padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BarButton(Ic.Update, "جديدة") { vm.freshFace() }
        Spacer(Modifier.weight(1f))
        val on = vm.handsFree
        val t = rememberInfiniteTransition(label = "hf")
        val glow by t.animateFloat(.35f, 1f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "g")
        Surface(
            onClick = { vm.toggleHandsFree() }, shape = RoundedCornerShape(50),
            color = if (on) Color(0xFF1F3B3C) else Color.White.copy(alpha = .1f), contentColor = Color.White,
        ) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(if (on) Color(0xFF5DCAA5).copy(alpha = glow) else Color.White.copy(alpha = .4f)))
                Spacer(Modifier.width(8.dp))
                Text(if (on) liveLabel(vm).ifEmpty { "بدون أزرار" } else "بدون أزرار", fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.weight(1f))
        BarButton(Ic.Chat, "الرسائل", enabled = vm.faceHasMessages) { vm.faceMessages() }
    }
}

@Composable
private fun BarButton(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(onClick = onClick, enabled = enabled, shape = RoundedCornerShape(50), color = Color.Transparent, contentColor = Color.White.copy(alpha = if (enabled) 1f else .35f)) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, fontSize = 13.sp)
        }
    }
}

@Composable
private fun FaceHalf(vm: AppViewModel, lang: Lang, side: ConvSide, withMic: WithMic, modifier: Modifier) {
    val fa = lang == Lang.FA
    val bg = if (fa) Saffron else Firuzeh
    val ink = if (fa) SaffronInk else Color.White
    val owner = "conv-" + lang.code
    val listening = vm.listeningOwner == owner || vm.liveOwner == owner
    val busy = vm.hearingOwner == owner
    var typing by rememberSaveable { mutableStateOf(false) }
    var text by rememberSaveable { mutableStateOf("") }

    Column(
        modifier.fillMaxWidth().background(bg).padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // the far edge of this half: which language it is
        Surface(shape = RoundedCornerShape(50), color = ink.copy(alpha = .14f), contentColor = ink) {
            Text(if (fa) "فارسی" else "العربية", Modifier.padding(horizontal = 14.dp, vertical = 5.dp), fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        // what was said, big
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val caption = when {
                    busy -> if (fa) "ترجمه…" else "يترجم…"
                    listening && vm.liveState == LiveInterpreter.State.CONNECTING -> "…"
                    listening -> if (fa) "گوش می‌دهم… صحبت کنید" else "أسمعك… احچي"
                    else -> side.caption
                }
                if (caption.isNotBlank()) Text(caption, fontSize = 13.sp, color = ink.copy(alpha = .75f), textAlign = TextAlign.Center)
                Text(
                    side.text,
                    Modifier.alpha(if (side.provisional) .6f else 1f).padding(top = 4.dp),
                    fontSize = when { side.text.length < 60 -> 30.sp; side.text.length < 140 -> 24.sp; else -> 20.sp },
                    lineHeight = when { side.text.length < 60 -> 42.sp; side.text.length < 140 -> 34.sp; else -> 29.sp },
                    fontWeight = FontWeight.Bold, color = ink, textAlign = TextAlign.Center,
                )
            }
        }
        if (!fa) {
            if (vm.replies.isNotEmpty()) Box(Modifier.padding(bottom = 6.dp)) { QuickReplies(vm, compact = true) }
            if (vm.canRedo && (vm.liveOwner == null || vm.handsFree) && vm.hearingOwner == null) {
                Surface(onClick = { vm.redoAccurate(conv = true) }, shape = RoundedCornerShape(50), color = ink.copy(alpha = .14f), contentColor = ink, modifier = Modifier.padding(bottom = 6.dp)) {
                    Text("أعد آخر جملة بدقة", Modifier.padding(horizontal = 14.dp, vertical = 6.dp), fontSize = 13.sp)
                }
            }
        }
        if (typing) FaceField(lang, text, onText = { text = it }) { vm.convType(lang, text); text = "" }
        // the near edge, by the seam: keyboard, the mic, replay
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            Round(Ic.Keyboard, if (fa) "کیبورد" else "كيبورد", ink, on = typing) { typing = !typing }
            FaceMic(bg, listening, busy, vm.micLevel) { withMic { vm.convMic(lang) } }
            Round(Ic.Speaker, if (fa) "دوباره بشنو" else "أعد الصوت", ink) { vm.replay(lang) }
        }
    }
}

@Composable
private fun FaceField(lang: Lang, text: String, onText: (String) -> Unit, onSend: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Surface(shape = RoundedCornerShape(50), color = Color.White.copy(alpha = .92f), modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(
                text, onText,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = Color(0xFF1B1B1B)),
                cursorBrush = SolidColor(Color(0xFF1B1B1B)), singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSend() }),
                modifier = Modifier.weight(1f).padding(vertical = 12.dp).focusRequester(focus),
                decorationBox = { inner -> Box { if (text.isEmpty()) Text(if (lang == Lang.AR) "اكتب بالعربي…" else "فارسی بنویسید…", color = Color(0xFF777777)); inner() } },
            )
            IconButton(onClick = onSend) { Icon(Ic.Send, if (lang == Lang.AR) "ترجم" else "ترجمه کن", tint = if (lang == Lang.AR) Firuzeh else Color(0xFF9A5E0C)) }
        }
    }
}

/** A big white mic on the coloured half; it breathes with the voice while it listens. */
@Composable
private fun FaceMic(bg: Color, listening: Boolean, busy: Boolean, level: Float, onClick: () -> Unit) {
    val t = rememberInfiniteTransition(label = "pulse")
    val s by t.animateFloat(1f, 1.4f, infiniteRepeatable(tween(900), RepeatMode.Restart), label = "s")
    val a by t.animateFloat(.5f, 0f, infiniteRepeatable(tween(900), RepeatMode.Restart), label = "a")
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(96.dp)) {
        if (listening) Box(Modifier.size(76.dp).scale(s + level * .6f).clip(CircleShape).background(Color.White.copy(alpha = a + level * .3f)))
        Surface(onClick = onClick, shape = CircleShape, color = Color.White, contentColor = bg, shadowElevation = 6.dp, modifier = Modifier.size(76.dp)) {
            Box(contentAlignment = Alignment.Center) {
                if (busy) Dots() else Icon(if (listening) Ic.Stop else Ic.Mic, "المايك", Modifier.size(34.dp))
            }
        }
    }
}

@Composable
private fun Round(icon: ImageVector, label: String, ink: Color, on: Boolean = false, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = CircleShape, color = if (on) ink else ink.copy(alpha = .16f), contentColor = if (on) (if (ink == Color.White) Firuzeh else Saffron) else ink, modifier = Modifier.size(48.dp)) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, label, Modifier.size(22.dp)) }
    }
}
