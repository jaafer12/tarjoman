package com.jaafer12.tarjoman.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.jaafer12.tarjoman.AppViewModel
import com.jaafer12.tarjoman.ShowData
import com.jaafer12.tarjoman.Usage

/** Full screen, huge text, for showing the other person. Keeps the screen on. */
@Composable
fun ShowDialog(data: ShowData, vm: AppViewModel) {
    val c = MaterialTheme.colorScheme
    var flipped by remember { mutableStateOf(false) }
    val speaking by vm.speaker.speaking.collectAsState()
    // The app's messages appear behind this window, so tapping «اسمع» without a key looked like nothing happened.
    var message by remember { mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(Unit) { vm.messages.collect { message = it } }
    // the screen is kept on by App() while this is shown
    Dialog(onDismissRequest = { vm.show = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = c.background) {
            Column(
                Modifier.statusBarsPadding().navigationBarsPadding().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    Modifier.weight(1f).fillMaxWidth().rotate(if (flipped) 180f else 0f).verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Spacer(Modifier.height(40.dp))
                    Text(data.title.ifEmpty { data.lang.label }, color = c.primary, fontWeight = FontWeight.ExtraBold, fontSize = if (data.title.isEmpty()) 14.sp else 22.sp, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(16.dp))
                    Text(
                        data.text, fontSize = if (data.text.length > 60) 34.sp else 46.sp, lineHeight = if (data.text.length > 60) 48.sp else 62.sp,
                        fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center,
                    )
                    if (data.original.isNotBlank()) {
                        Spacer(Modifier.height(16.dp))
                        Text(data.original, color = c.onSurfaceVariant, textAlign = TextAlign.Center)
                    }
                }
                message?.let { Text(it, Modifier.padding(bottom = 12.dp), color = c.onSurfaceVariant, fontSize = 14.sp, textAlign = TextAlign.Center) }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { message = null; if (speaking) vm.stopSpeaking() else vm.speak(data.text, data.lang) },
                        colors = ButtonDefaults.buttonColors(containerColor = if (speaking) Saffron else c.primary),
                        modifier = Modifier.height(54.dp),
                    ) {
                        Icon(if (speaking) Ic.Stop else Ic.Speaker, null); Spacer(Modifier.width(6.dp))
                        Text(if (speaking) "إيقاف" else "اسمع", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(onClick = { flipped = !flipped }, modifier = Modifier.height(54.dp)) {
                        Icon(Ic.Flip, null); Spacer(Modifier.width(6.dp)); Text("اقلب")
                    }
                    OutlinedButton(onClick = { vm.stopSpeaking(); vm.show = null }, modifier = Modifier.height(54.dp)) { Text("رجوع") }
                }
            }
        }
    }
}

/**
 * A WhatsApp voice message: either one shared to Tarjoman (its words + translation, read aloud),
 * or one the traveller recorded here (Persian voice ready to send).
 */
@Composable
fun NoteDialog(vm: AppViewModel, withMic: WithMic) {
    val n = vm.note ?: return
    val c = MaterialTheme.colorScheme
    val speaking by vm.speaker.speaking.collectAsState()
    val recording = vm.listeningOwner == "note"
    AlertDialog(
        onDismissRequest = { vm.closeNote() },
        title = { Text(if (n.incoming) "رسالة صوتية" else if (n.lang == com.jaafer12.tarjoman.Lang.FA) "رسالة صوتية بالعربي" else "رسالة صوتية بالفارسي") },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (n.stage.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                    if (recording) MicButton(listening = true, size = 44, level = vm.micLevel) { vm.recordNote() } else Dots()
                    Spacer(Modifier.width(10.dp))
                    Text(n.stage, color = c.primary, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                }
                n.error?.let { Text(it, color = c.error) }
                if (n.heard.isNotEmpty()) {
                    val l = n.lang
                    Text(
                        when {
                            n.incoming -> if (l == com.jaafer12.tarjoman.Lang.FA) "قال بالفارسي:" else "قال:"
                            l == com.jaafer12.tarjoman.Lang.FA -> "الأصل:"
                            else -> "أنت حچيت:"
                        },
                        fontSize = 13.sp, color = c.onSurfaceVariant,
                    )
                    Text(n.heard, fontSize = 16.sp)
                }
                if (n.translation.isNotEmpty()) {
                    Text(if (n.incoming) "المعنى:" else "الرسالة اللي تنرسل:", fontSize = 13.sp, color = c.onSurfaceVariant)
                    Text(
                        n.translation, fontSize = 22.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold,
                        color = c.secondary.copy(alpha = if (n.draft) .55f else 1f),
                    )
                }
                if (n.stage.isEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    if (n.incoming) {
                        if (n.translation.isNotEmpty()) Pill(if (speaking) "إيقاف" else "اسمع الترجمة") {
                            if (speaking) vm.stopSpeaking() else vm.speak(n.translation, n.lang?.other ?: com.jaafer12.tarjoman.Lang.AR)
                        }
                        if (n.original != null) Pill("اسمع الأصل") { vm.playNote(original = true) }
                    } else {
                        if (n.file != null) Pill(if (speaking) "إيقاف" else "اسمعها") { if (speaking) vm.stopSpeaking() else vm.playNote(original = false) }
                        Pill("سجّل غيرها") { withMic { vm.recordNote() } }
                    }
                }
            }
        },
        confirmButton = {
            when {
                !n.incoming && n.file != null -> Button(onClick = vm::sendNote) {
                    Icon(Ic.Send, null); Spacer(Modifier.width(6.dp)); Text("أرسل بواتساب", fontWeight = FontWeight.Bold)
                }
                n.incoming && n.stage.isEmpty() && n.error == null -> Button(onClick = { withMic { vm.recordNote() } }) {
                    Icon(Ic.Mic, null); Spacer(Modifier.width(6.dp)); Text("ردّ برسالة صوتية")
                }
                recording -> Button(onClick = { vm.recordNote() }) { Text("خلصت") }
                else -> {}
            }
        },
        dismissButton = { TextButton(onClick = { vm.closeNote() }) { Text("سدّ") } },
    )
}

/** The app closed by itself last time: offer to send the details (no key inside) so it can be fixed. */
@Composable
fun CrashDialog(report: String, vm: AppViewModel) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    AlertDialog(
        onDismissRequest = { vm.closeCrash() },
        title = { Text("التطبيق توقف آخر مرة") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("آسفين! أرسل هذا التقرير للمطوّر حتى ينصلح. ما بيه مفتاحك ولا كلامك، بس نوع الهاتف ومكان الخطأ.")
                Text(
                    report.lineSequence().take(4).joinToString("\n"),
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr),
                )
            }
        },
        confirmButton = {
            Button(onClick = {
                val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(android.content.Intent.EXTRA_TEXT, report)
                runCatching { ctx.startActivity(android.content.Intent.createChooser(send, "أرسل التقرير")) }
                vm.closeCrash()
            }) { Text("أرسل التقرير") }
        },
        dismissButton = {
            TextButton(onClick = { ctx.copyText(report); vm.closeCrash() }) { Text("انسخ") }
        },
    )
}

/** Shown once: the terms of use, which include the anonymous counts and crash reports. */
@Composable
fun TermsDialog(vm: AppViewModel) {
    AlertDialog(
        onDismissRequest = {}, // the app is used only after accepting
        title = { Text("شروط استخدام ترجمان") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("حتى نحسّن الترجمة ونصلّح الأخطاء، التطبيق يرسل مرة باليوم أرقام بدون اسمك:")
                Text("• شگد استخدمت كل ميزة، وكم مرة Gemini فشل وليش.\n• رقم عشوائي ينصنع بتلفونك، حتى نعرف عدد المستخدمين بدون ما نعرف منو انت.\n• نوع التلفون ونسخة أندرويد، وإذا التطبيق توقف وين صار الخطأ.")
                Text(
                    "ما نرسل كلامك ولا تسجيلاتك ولا مفاتيحك ولا موقعك ولا رقمك. الجملة اللي تقيّمها 👎 ما تنرسل إلا إذا انت اخترت ترسلها.",
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text("هذا جزء من شروط استخدام التطبيق. باستخدامك ترجمان انت موافق عليه.", fontWeight = FontWeight.Bold)
            }
        },
        confirmButton = { Button(onClick = vm::acceptTerms) { Text("أوافق") } },
    )
}

/** A translation marked wrong: send that one sentence (and only it) so the translation can be improved? */
@Composable
fun RateDialog(vm: AppViewModel) {
    val m = vm.rating ?: return
    AlertDialog(
        onDismissRequest = vm::cancelRating,
        title = { Text("الترجمة غلط؟") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("ترسل هالجملة وترجمتها للمطوّر حتى نحسّن الترجمة؟ ما يروح وياها أي شي ثاني من المحادثة.")
                Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                    Column(Modifier.padding(10.dp)) {
                        Text(m.heard, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(m.translation, fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        confirmButton = { Button(onClick = { vm.sendRating(true) }) { Text("أرسلها") } },
        dismissButton = { TextButton(onClick = { vm.sendRating(false) }) { Text("لا، بس سجّل إنها غلط") } },
    )
}

@Composable
fun NewsDialog(vm: AppViewModel) {
    val c = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = { vm.updates.closeNews() },
        title = { Text("ما الجديد · v${vm.version}") },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                vm.updates.changelog.forEach { e ->
                    val current = e.version == vm.version
                    Surface(
                        shape = RoundedCornerShape(16.dp), color = if (current) c.primaryContainer else c.surface,
                        border = BorderStroke(1.dp, if (current) c.primary else c.outline),
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("v" + e.version, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr))
                                if (current) { Spacer(Modifier.width(8.dp)); Text("الحالي", color = c.primary, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                                Spacer(Modifier.weight(1f))
                                Text(e.date, fontSize = 12.sp, color = c.onSurfaceVariant)
                            }
                            e.notes.forEach { Text("• $it", fontSize = 15.sp) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { vm.updates.closeNews() }) { Text("تمام") } },
    )
}

@Composable
fun SettingsDialog(vm: AppViewModel) {
    val c = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = { vm.showSettings = false },
        title = { Text("الإعدادات") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                SwitchRow("صوت عالي للطرف الثاني", "يرفع الصوت ويقوّيه وقت تشغيل الترجمة", vm.loud, vm::changeLoud)
                SwitchRow("نطق الترجمة تلقائياً", "بعد ما تخلص حچي، الترجمة تنقرى بصوت", vm.autoSpeak, vm::changeAutoSpeak)
                SwitchRow("نطق أبطأ", "أوضح للي يسمع لأول مرة", vm.slow, vm::changeSlow)
                SwitchRow("ترجمة فورية أثناء الكتابة", "بدون ما تضغط زر", vm.live, vm::changeLive)
                HorizontalDivider(Modifier.padding(vertical = 8.dp), color = c.outline)
                RateSection(vm)
                HorizontalDivider(Modifier.padding(vertical = 8.dp), color = c.outline)
                AiVoiceSection(vm)
                HorizontalDivider(Modifier.padding(vertical = 8.dp), color = c.outline)
                ElevenSection(vm)
                val today = Usage.days.collectAsState().value.lastOrNull()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("استهلاكي اليوم", fontWeight = FontWeight.Bold)
                        Text(money(today?.usd ?: 0.0) + "  ·  " + dinars(today?.usd ?: 0.0), fontSize = 13.sp, color = c.onSurfaceVariant)
                    }
                    TextButton(onClick = { vm.showSettings = false; vm.showUsage = true }) { Text("التفاصيل") }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp), color = c.outline)
                Text("ترجمة بدون إنترنت", fontWeight = FontWeight.Bold)
                Text(
                    if (vm.prep.offlineReady) "جاهزة ✓ لو انقطع النت، الترجمة تشتغل على الهاتف."
                    else "نزّل حزمة العربي والفارسي (حوالي ٦٠ ميغا) قبل السفر، حتى تترجم بدون نت.",
                    fontSize = 13.sp, color = c.onSurfaceVariant,
                )
                if (!vm.prep.offlineReady) {
                    Spacer(Modifier.height(6.dp))
                    Button(onClick = vm.prep::downloadOffline, enabled = !vm.prep.offlineDownloading) {
                        Text(if (vm.prep.offlineDownloading) "ينزّل…" else "نزّل الحزمة")
                    }
                    if (vm.prep.offlineDownloading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp), color = c.outline)
                if (com.jaafer12.tarjoman.Telemetry.available) {
                    Text("شروط الاستخدام", fontWeight = FontWeight.Bold)
                    Text(
                        "التطبيق يرسل مرة باليوم أرقام بدون اسمك: شنو تستخدم، وأخطاء Gemini، وأعطال التطبيق، ورقم عشوائي حتى ينعرف عدد المستخدمين. بدون كلامك ولا مفاتيحك ولا موقعك",
                        fontSize = 13.sp, color = c.onSurfaceVariant,
                    )
                    HorizontalDivider(Modifier.padding(vertical = 8.dp), color = c.outline)
                }
                HelpSection()
                HorizontalDivider(Modifier.padding(vertical = 8.dp), color = c.outline)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("الإصدار ${vm.version}", fontWeight = FontWeight.Bold)
                        Text("التحديثات من GitHub", fontSize = 13.sp, color = c.onSurfaceVariant)
                    }
                    TextButton(onClick = { vm.updates.checkUpdate(true) }, enabled = !vm.updates.checking) { Text(if (vm.updates.checking) "يتحقق…" else "تحقق من التحديث") }
                }
                TextButton(onClick = { vm.showSettings = false; vm.updates.showNews = true }) { Text("ما الجديد") }
            }
        },
        confirmButton = { TextButton(onClick = { vm.showSettings = false }) { Text("تم") } },
    )
}

const val TUTORIAL_URL = "https://www.tiktok.com/@jaafer.sabah8/video/7715384838865440020"
const val CONTACT_URL = "https://www.tiktok.com/@jaafer.sabah8"

/** Opens [url] in TikTok (or the browser), counted as [what]. */
fun android.content.Context.openLink(url: String, what: String) {
    com.jaafer12.tarjoman.Telemetry.count(what)
    runCatching {
        startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** The how-to video and the developer's TikTok account, for questions and suggestions. */
@Composable
private fun HelpSection() {
    val c = MaterialTheme.colorScheme
    val ctx = androidx.compose.ui.platform.LocalContext.current
    fun open(url: String, what: String) = ctx.openLink(url, what)
    Text("شرح التطبيق والتواصل", fontWeight = FontWeight.Bold)
    Text(
        "فيديو يشرح شلون تستخدم ترجمان. ولأي سؤال أو مشكلة أو اقتراح، راسلني على تيك توك: ⁦@jaafer.sabah8⁩",
        fontSize = 13.sp, color = c.onSurfaceVariant,
    )
    Spacer(Modifier.height(6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { open(TUTORIAL_URL, "open_tutorial") }) { Text("شوف الشرح") }
        OutlinedButton(onClick = { open(CONTACT_URL, "open_contact") }) { Text("تواصل معي") }
    }
}

/** The optional ElevenLabs Persian voice: a key field, or the key's state with a test and a remove button. */
@Composable
private fun ElevenSection(vm: AppViewModel) {
    val c = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("صوت فارسي ElevenLabs", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        Text("اختياري", fontSize = 12.sp, color = c.onSurfaceVariant)
    }
    if (!vm.hasElevenKey) {
        var key by remember { mutableStateOf("") }
        Text(
            "صوت فارسي أوضح وأسرع (ثانية وحدة بدل ثلاث)، وما ينقطع مثل مفتاح Gemini المجاني. يحتاج اشتراك ElevenLabs ومفتاحه من elevenlabs.io. ينحفظ بهذا الهاتف بس.",
            fontSize = 13.sp, color = c.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        androidx.compose.material3.OutlinedTextField(
            value = key, onValueChange = { key = it }, singleLine = true,
            label = { Text("مفتاح ElevenLabs") },
            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        if (key.isNotBlank() && !com.jaafer12.tarjoman.ElevenVoice.looksLikeKey(key)) {
            Text(com.jaafer12.tarjoman.ElevenVoice.KEY_ID_HINT, fontSize = 12.sp, color = c.error, modifier = Modifier.padding(top = 4.dp))
        }
        Spacer(Modifier.height(6.dp))
        Button(onClick = { vm.saveElevenKey(key) }, enabled = key.trim().length > 20) { Text("احفظ وجرّب الصوت") }
        return
    }
    Text(
        if (vm.elevenTesting) "يجرّب الصوت…" else "المفتاح محفوظ ✓ الجمل الفارسية تنقرى بصوت ElevenLabs. إذا ما اشتغل، يرجع لصوت Gemini.",
        fontSize = 13.sp, color = c.onSurfaceVariant,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = vm::testEleven, enabled = !vm.elevenTesting) { Text("جرّب الصوت") }
        TextButton(onClick = vm::removeElevenKey) { Text("احذف المفتاح", color = c.error) }
    }
}

@Composable
private fun AiVoiceSection(vm: AppViewModel) {
    val c = MaterialTheme.colorScheme
    Text("الذكاء الاصطناعي (Gemini)", fontWeight = FontWeight.Bold)
    if (!vm.hasKey) {
        var key by remember { mutableStateOf("") }
        Text(
            "Google ما عنده صوت فارسي مجاني، فنستخدم Gemini بمفتاحك الشخصي. اعمل مفتاح مجاني من aistudio.google.com والصقه هنا. ينحفظ بهذا الهاتف بس.",
            fontSize = 13.sp, color = c.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        androidx.compose.material3.OutlinedTextField(
            value = key, onValueChange = { key = it }, singleLine = true,
            label = { Text("مفتاح Gemini API") },
            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(6.dp))
        Button(onClick = { vm.saveKey(key) }, enabled = key.length > 20) { Text("احفظ وجرّب الصوت") }
        return
    }
    Text(
        if (vm.voiceTesting) "يجرّب الصوت…" else "المفتاح محفوظ ✓ الترجمة الفارسية تنقرى بصوت طبيعي، وكل جملة تنحفظ وتنعاد بدون نت.",
        fontSize = 13.sp, color = c.onSurfaceVariant,
    )
    Text(
        when (vm.keyTier) {
            com.jaafer12.tarjoman.KeyTier.Tier.PAID -> "مفتاح مدفوع: يستخدم أدق نموذج للسماع"
            com.jaafer12.tarjoman.KeyTier.Tier.FREE -> "مفتاح مجاني: يستخدم النموذج السريع للسماع، لأن الدقيق مضغوط وما يجاوب بالمجاني"
            com.jaafer12.tarjoman.KeyTier.Tier.UNKNOWN -> "نوع المفتاح بعده ما انعرف: يستخدم النموذج السريع لحد ما يتأكد"
        },
        fontSize = 13.sp, color = c.onSurfaceVariant,
    )
    SwitchRow("ترجمة صوتية فورية", "مثل المترجم البشري: الصوت المترجم يطلع بعد ثانية من ما تسكت. إذا طفّيته، يرجع للالتقاط الدقيق البطيء", vm.liveVoice, vm::changeLiveVoice)
    SwitchRow("تأكيد تلقائي للترجمة الفورية", "يشتغل بالمفتاح المدفوع بس: بعد كل جملة، الموديل الدقيق يعيد يسمعها. إذا لگى غلط بالمعنى أو اسم أو رقم، يقرا التصحيح", vm.liveCheck, vm::changeLiveCheck)
    SwitchRow("صفرة واهتزاز بالمحادثة بدون أزرار", "الهاتف على الطاولة وما أحد يباوع عليه: صفرة واهتزاز لما يبدأ يسمع، وصفرتين لما يوقف", vm.cuesOn, vm::changeCues)
    SwitchRow("ردود سريعة مقترحة", "بعد ما الإيراني يحچي، تطلع ٣ ردود تضغط عليها", vm.quickReplies, vm::changeQuickReplies)
    SwitchRow("لفظ الفارسي بالحروف العربية", "تحت كل ترجمة فارسية تطلع طريقة لفظها، حتى تگدر تگولها بصوتك", vm.showSaying, vm::changeShowSaying)
    SwitchRow("ترجمة ذكية تفهم المعنى", "تفهم اللهجة العراقية وتترجم مثل مترجم حقيقي، مو كلمة بكلمة", vm.smart, vm::changeSmart)
    SwitchRow("التقاط ذكي للصوت", "Gemini يسمع كلامك نفسه: أدق بكثير ويا اللهجة العراقية. يوقف لحاله لمن تسكت", vm.smartHearing, vm::changeSmartHearing)
    var names by remember { mutableStateOf(vm.names) }
    Text("أسماء مهمة", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
    Text(
        "اسمك، فندقك، اللي وياك، الأماكن اللي تروحها. المترجم يقولها كأسماء وما يترجمها. كل اسم بسطر أو بينهم فاصلة.",
        fontSize = 13.sp, color = c.onSurfaceVariant,
    )
    androidx.compose.material3.OutlinedTextField(
        value = names, onValueChange = { names = it; vm.changeNames(it) },
        placeholder = { Text("جعفر، فندق قصر طلایی، حرم الإمام الرضا") },
        minLines = 2, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    )
    // Iraqi first names that start like the one being typed: one tap writes it spelled right.
    val suggestions = remember(names) { com.jaafer12.tarjoman.NameSuggest.suggest(names) }
    if (suggestions.isNotEmpty()) {
        @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
        ) {
            suggestions.forEach { s ->
                Pill(s) { names = com.jaafer12.tarjoman.NameSuggest.accept(names, s); vm.changeNames(names) }
            }
        }
    }
    Text("كلماتك", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
    Text(
        "إذا Gemini كتب كلمة غلط وصححتها بخانة الترجمة، تنحفظ هنا لحالها ويسمعها صح المرة الجاية. تگدر تضيف كلمات تستخدمها هواية: كلمة بسطر، أو «الغلط = الصح».",
        fontSize = 13.sp, color = c.onSurfaceVariant,
    )
    androidx.compose.material3.OutlinedTextField(
        value = vm.myWords, onValueChange = vm::changeMyWords,
        placeholder = { Text("گاعد\nجنت = جنطة") },
        minLines = 2, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    )
    Row(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("الصوت:", fontSize = 14.sp)
        Pill("امرأة", !vm.maleVoice) { vm.changeMaleVoice(false) }
        Pill("رجل", vm.maleVoice) { vm.changeMaleVoice(true) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = vm::testVoice, enabled = !vm.voiceTesting) { Text("جرّب الصوت") }
        TextButton(onClick = vm::removeKey) { Text("احذف المفتاح", color = c.error) }
    }
    Spacer(Modifier.height(6.dp))
    Text("أصوات العبارات الجاهزة بدون إنترنت: ${vm.prep.phrasesCached} من ${vm.prep.phraseCount}", fontSize = 13.sp)
    val p = vm.prep.prefetch
    if (p != null) {
        LinearProgressIndicator(progress = { if (p.second == 0) 1f else p.first.toFloat() / p.second }, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
        Text("ينزّل ${p.first + 1} من ${p.second}… خلّي التطبيق مفتوح", fontSize = 12.sp, color = c.onSurfaceVariant)
    } else if (vm.prep.phrasesCached < vm.prep.phraseCount) {
        OutlinedButton(onClick = vm.prep::prefetchPhrases) { Text("نزّل أصوات كل العبارات قبل السفر") }
    }
}

@Composable
private fun SwitchRow(title: String, sub: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Bold)
            Text(sub, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = value, onCheckedChange = onChange)
    }
}

@Composable
fun UpdateDialog(vm: AppViewModel) {
    val r = vm.updates.update ?: run { vm.updates.showUpdate = false; return }
    val p = vm.updates.downloadProgress
    AlertDialog(
        onDismissRequest = { if (p == null) vm.updates.showUpdate = false },
        title = { Text("تحديث جديد ${r.version}") },
        text = {
            Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("عندك ${vm.version}. شنو الجديد:", color = MaterialTheme.colorScheme.onSurfaceVariant)
                r.notes.forEach { Text("• $it") }
                if (p != null) {
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                    Text("ينزّل… ${(p * 100).toInt()}٪", fontSize = 13.sp)
                }
            }
        },
        confirmButton = {
            Button(onClick = vm.updates::installUpdate, enabled = p == null) { Text("نزّل وثبّت") }
        },
        dismissButton = { TextButton(onClick = { vm.updates.showUpdate = false }, enabled = p == null) { Text("بعدين", color = Color.Unspecified) } },
    )
}
