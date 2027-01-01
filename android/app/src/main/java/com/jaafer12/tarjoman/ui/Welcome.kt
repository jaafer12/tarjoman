package com.jaafer12.tarjoman.ui

import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jaafer12.tarjoman.AppViewModel
import com.jaafer12.tarjoman.GeminiLink
import com.jaafer12.tarjoman.Lang
import com.jaafer12.tarjoman.PHRASES
import com.jaafer12.tarjoman.Phrase
import com.jaafer12.tarjoman.R
import com.jaafer12.tarjoman.ShowData
import com.jaafer12.tarjoman.WelcomeCenter
import com.jaafer12.tarjoman.linkText

/** Where the last page leads. */
enum class WelcomeStart { HOME, FACE, TRANSLATE, TRIP }

/** Ready phrases to try at once: they need neither a key nor internet. */
private val TRY_PHRASES: List<Phrase> = listOf("بيش هذا؟", "وقف هنا", "عندي حجز").mapNotNull { ar -> PHRASES.flatMap { it.items }.find { it.ar == ar } }

@Composable
fun WelcomeScreen(vm: AppViewModel, page: Int, onStart: (WelcomeStart) -> Unit, modifier: Modifier = Modifier) {
    val w = vm.welcome
    val ctx = LocalContext.current
    val link by GeminiLink.state.collectAsState()
    BackHandler(enabled = page > WelcomeCenter.TRY) { w.go(page - 1) }
    when (page) {
        WelcomeCenter.TRY -> TryPage(
            onBig = { vm.show = ShowData(it.fa, Lang.FA, it.ar) },
            onNext = { w.go(WelcomeCenter.KEY) }, onSkip = { onStart(WelcomeStart.HOME) }, modifier = modifier,
        )
        WelcomeCenter.KEY -> KeyPage(
            checking = w.checking, error = w.keyError, canRetry = w.canRetry,
            onSite = { ctx.openLink(WelcomeCenter.KEY_URL, "welcome_site") },
            onPaste = { w.paste(ctx.copiedText()) }, onRetry = w::check,
            onVideo = { ctx.openLink(TUTORIAL_URL, "open_tutorial") },
            onLater = { w.go(WelcomeCenter.START) }, modifier = modifier,
        )
        else -> StartPage(hasKey = vm.hasKey, link = link, onStart = onStart, modifier = modifier)
    }
}

private fun Context.copiedText(): String? =
    runCatching { getSystemService(ClipboardManager::class.java)?.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString() }.getOrNull()

/** A page that scrolls on small phones, with its buttons always in sight below. */
@Composable
private fun Page(index: Int, modifier: Modifier, buttons: @Composable ColumnScope.() -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp), content = content,
        )
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
            repeat(3) { i -> Box(Modifier.height(8.dp).width(if (i == index) 24.dp else 8.dp).clip(CircleShape).background(if (i == index) c.primary else c.outline)) }
        }
        buttons()
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun MainButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = enabled) { Text(text, fontWeight = FontWeight.Bold, fontSize = 17.sp) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TryPage(onBig: (Phrase) -> Unit, onNext: () -> Unit, onSkip: () -> Unit, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    var picked by rememberSaveable { mutableIntStateOf(0) }
    val p = TRY_PHRASES[picked]
    Page(WelcomeCenter.TRY, modifier, buttons = {
        MainButton("التالي", onClick = onNext)
        TextButton(onSkip, Modifier.fillMaxWidth()) { Text("تخطّي") }
    }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.mipmap.ic_launcher), null, Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)))
            Spacer(Modifier.width(12.dp))
            Text("هلا بيك بترجمان", style = MaterialTheme.typography.headlineSmall)
        }
        Text("تحچي عراقي، والإيراني يفهمك. جرّب هسه:", style = MaterialTheme.typography.bodyLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TRY_PHRASES.forEachIndexed { i, x -> Pill(x.ar, selected = i == picked) { picked = i } }
        }
        Surface(shape = CardShape, color = c.surface, border = BorderStroke(1.dp, c.outline), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("بالعراقي", fontSize = 13.sp, color = c.onSurfaceVariant)
                Text(p.ar, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                HorizontalDivider(Modifier.padding(vertical = 6.dp), color = c.outlineVariant)
                Text("بالفارسي", fontSize = 13.sp, color = c.onSurfaceVariant)
                Text(p.fa, fontSize = 30.sp, lineHeight = 44.sp, fontWeight = FontWeight.ExtraBold, color = c.primary)
            }
        }
        Button(
            { onBig(p) }, Modifier.fillMaxWidth().heightIn(min = 52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = c.tertiary, contentColor = c.onTertiary),
        ) { Icon(Ic.Expand, null); Spacer(Modifier.width(8.dp)); Text("كبّرها حتى يقراها", fontWeight = FontWeight.Bold) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Ic.Check, null, Modifier.size(18.dp), tint = c.primary); Spacer(Modifier.width(6.dp))
            Text("العبارات الجاهزة تشتغل بدون مفتاح وبدون إنترنت", fontSize = 14.sp, color = c.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeyPage(
    checking: Boolean, error: String?, canRetry: Boolean,
    onSite: () -> Unit, onPaste: () -> Unit, onRetry: () -> Unit, onVideo: () -> Unit, onLater: () -> Unit, modifier: Modifier,
) {
    val c = MaterialTheme.colorScheme
    Page(WelcomeCenter.KEY, modifier, buttons = {
        error?.let { Text(it, Modifier.fillMaxWidth().padding(bottom = 8.dp), color = c.error, fontSize = 14.sp, textAlign = TextAlign.Center) }
        if (canRetry) MainButton("جرّب مرة ثانية", onClick = onRetry)
        else MainButton(if (checking) "يفحص المفتاح…" else "الصق المفتاح", enabled = !checking, onClick = onPaste)
        if (canRetry) TextButton(onPaste, Modifier.fillMaxWidth()) { Text("الصق مفتاح غيره") }
        TextButton(onLater, Modifier.fillMaxWidth(), enabled = !checking) { Text(if (canRetry) "أكمل هسه" else "بعدين، أكمل بدون مفتاح") }
    }) {
        Text("فعّل الميزات الذكية مجاناً", style = MaterialTheme.typography.headlineSmall)
        Text("تحتاج مفتاح Gemini مجاني من Google، وتسويه مرة وحدة. يفتحلك:", style = MaterialTheme.typography.bodyMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("صوت فارسي", "رسائل صوتية", "محادثة بدون أزرار", "رحلتي").forEach {
                Surface(shape = CircleShape, color = c.primaryContainer, contentColor = c.onPrimaryContainer) { Text(it, Modifier.padding(horizontal = 12.dp, vertical = 5.dp), fontSize = 13.sp) }
            }
        }
        Surface(shape = CardShape, color = c.surface, border = BorderStroke(1.dp, c.outline), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Step(1, "افتح موقع Google، ادخل بحسابك ووافق على الشروط")
                Step(2, "انسخ المفتاح الموجود، وإذا ماكو اضغط ⁦Create API key⁩")
                Step(3, "ارجع هنا واضغط «الصق المفتاح»")
                OutlinedButton(onSite, Modifier.fillMaxWidth().heightIn(min = 48.dp), border = BorderStroke(1.5.dp, c.primary)) {
                    Text("افتح موقع Google", color = c.primary, fontWeight = FontWeight.Bold)
                }
            }
        }
        Text("سوّيه قبل السفر، لأن بإيران يحتاج VPN. المفتاح ينحفظ بهاتفك بس.", fontSize = 14.sp, color = c.onSurfaceVariant)
        TextButton(onVideo) { Icon(Ic.Play, null); Spacer(Modifier.width(6.dp)); Text("شوف شرح التطبيق بالفيديو") }
    }
}

@Composable
private fun Step(n: Int, text: String) {
    val c = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(c.primaryContainer), contentAlignment = Alignment.Center) { Text("$n", color = c.onPrimaryContainer, fontWeight = FontWeight.Bold, fontSize = 14.sp) }
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun StartPage(hasKey: Boolean, link: GeminiLink.State, onStart: (WelcomeStart) -> Unit, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    Page(WelcomeCenter.START, modifier, buttons = { MainButton("ابدي") { onStart(WelcomeStart.HOME) } }) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(64.dp).clip(CircleShape).background(c.primaryContainer), contentAlignment = Alignment.Center) { Icon(if (hasKey && link == GeminiLink.State.BAD_KEY) Ic.Update else Ic.Check, null, Modifier.size(34.dp), tint = c.primary) }
            Text(
                when { !hasKey -> "التطبيق جاهز"; link == GeminiLink.State.OK -> "المفتاح شغّال"; link == GeminiLink.State.BAD_KEY -> "المفتاح بعده ما اشتغل"; else -> "المفتاح محفوظ" },
                style = MaterialTheme.typography.headlineSmall,
            )
            val note = when { !hasKey -> "تگدر تضيف المفتاح بأي وقت من الإعدادات"; link == GeminiLink.State.OK -> null; link == GeminiLink.State.BAD_KEY -> "إذا هسه سويته، ممكن يشتغل بعد دقيقة. وإذا لا، غيّره من الإعدادات"; else -> linkText(link) }
            if (note != null) Text(note, fontSize = 14.sp, color = c.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        Text("بشنو تريد تبدي؟", style = MaterialTheme.typography.titleMedium)
        Choice(Ic.Flip, "أحچي ويه شخص گدامي", "وجه لوجه") { onStart(WelcomeStart.FACE) }
        Choice(Ic.Mic, "أترجم جملة", "حچي أو كتابة") { onStart(WelcomeStart.TRANSLATE) }
        Choice(Ic.Star, "أرتّب رحلتي", if (hasKey) "أماكن وعناوين" else "تحتاج مفتاح Gemini") { onStart(WelcomeStart.TRIP) }
    }
}

@Composable
private fun Choice(icon: ImageVector, title: String, sub: String, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Surface(onClick, shape = CardShape, color = c.surface, border = BorderStroke(1.dp, c.outline), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(28.dp), tint = c.primary)
            Spacer(Modifier.width(14.dp))
            Column { Text(title, style = MaterialTheme.typography.titleMedium); Text(sub, fontSize = 13.sp, color = c.onSurfaceVariant) }
        }
    }
}
