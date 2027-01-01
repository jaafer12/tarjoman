package com.jaafer12.tarjoman.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.jaafer12.tarjoman.AppViewModel
import com.jaafer12.tarjoman.GeminiLink
import com.jaafer12.tarjoman.R
import kotlinx.coroutines.launch

fun Context.copyText(text: String) {
    getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("ترجمان", text))
}

/** Sends [text] to WhatsApp (or WhatsApp Business); without either, the phone's share sheet opens. */
fun Context.shareToWhatsApp(text: String) {
    com.jaafer12.tarjoman.Telemetry.count("share_whatsapp")
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text)
    for (pkg in listOf("com.whatsapp", "com.whatsapp.w4b")) {
        try { startActivity(android.content.Intent(send).setPackage(pkg)); return } catch (_: android.content.ActivityNotFoundException) {}
    }
    startActivity(android.content.Intent.createChooser(send, "مشاركة"))
}

/** Runs an action once the microphone permission is granted. */
typealias WithMic = (() -> Unit) -> Unit

/** The bottom tab of the split face-to-face screen, next to «ترجمة». */
private const val FACE_TAB = 2

@Composable
fun App(vm: AppViewModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val snack = remember { SnackbarHostState() }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { vm.messages.collect { snack.showSnackbar(it) } }

    var pendingMic by remember { mutableStateOf<(() -> Unit)?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) pendingMic?.invoke() else scope.launch { snack.showSnackbar("التطبيق يحتاج إذن المايك حتى يسمع الحچي") }
        pendingMic = null
    }
    val withMic: WithMic = { action ->
        when {
            !vm.micAvailable -> scope.launch { snack.showSnackbar("هاتفك ما بيه خدمة تعرّف على الصوت. أضف مفتاح Gemini من الإعدادات حتى التطبيق يسمع بنفسه") }
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED -> action()
            else -> { pendingMic = action; permission.launch(Manifest.permission.RECORD_AUDIO) }
        }
    }

    // opened from the widget or the quick-settings tile: straight to a listening mic
    LaunchedEffect(vm.quickMic) {
        val lang = vm.quickMic ?: return@LaunchedEffect
        vm.quickMic = null
        withMic { vm.startQuickMic(lang) }
    }

    var bannerClosed by rememberSaveable { mutableStateOf(false) }

    // The screen stays on while the app listens, translates or shows big text. In hands-free mode the phone
    // lies between two people: when the screen timed out, the app stopped and the conversation was cut.
    val view = LocalView.current
    val keepOn = vm.show != null || vm.liveOwner != null || vm.listeningOwner != null || vm.hearingOwner != null
    SideEffect { view.keepScreenOn = keepOn }

    // «رحلتي إلى إيران» fills the screen (opened from the menu, or by sharing a post or photo to the app)
    if (vm.trip.open) {
        Scaffold(snackbarHost = { SnackbarHost(snack) }, containerColor = MaterialTheme.colorScheme.background) { _ -> TripScreen(vm) }
        Dialogs(vm, withMic)
        return
    }

    // An open chat fills the screen, with its own header and mics, like a messaging app.
    vm.chats.current?.let { chat ->
        Scaffold(snackbarHost = { SnackbarHost(snack) }, containerColor = MaterialTheme.colorScheme.background) { _ ->
            Box(Modifier.imePadding().fillMaxSize()) { ChatScreen(vm, chat, withMic) }
        }
        Dialogs(vm, withMic)
        return
    }

    // The first opening: try a phrase, add the key, pick where to start. Something shared to the app, or a mic, goes first (above).
    vm.welcome.page?.let { page ->
        Scaffold(snackbarHost = { SnackbarHost(snack) }, containerColor = MaterialTheme.colorScheme.background) { pad ->
            WelcomeScreen(vm, page, modifier = Modifier.padding(pad), onStart = { start ->
                when (start) {
                    WelcomeStart.HOME -> tab = 0
                    WelcomeStart.TRANSLATE -> tab = 1
                    WelcomeStart.FACE -> tab = FACE_TAB
                    WelcomeStart.TRIP -> vm.trip.open = true
                }
                vm.welcome.finish()
            })
        }
        // the terms wait until the user has tried a phrase (nothing is sent or counted before accepting)
        Dialogs(vm, withMic, terms = page != com.jaafer12.tarjoman.WelcomeCenter.TRY || vm.note != null)
        return
    }

    Scaffold(
        topBar = { if (tab != FACE_TAB) TopBar(vm) },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                listOf("المحادثات" to Ic.Chat, "ترجمة" to Ic.Translate, "وجه لوجه" to Ic.Flip, "عبارات" to Ic.Book, "المحفوظة" to Ic.Star).forEachIndexed { i, (label, icon) ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { if (tab != i) { vm.stopAll(); tab = i } },
                        icon = { Icon(icon, null) },
                        label = { Text(label, fontWeight = if (tab == i) FontWeight.Bold else FontWeight.Normal) },
                        colors = androidx.compose.material3.NavigationBarItemDefaults.colors(
                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedIconColor = MaterialTheme.colorScheme.primary,
                            selectedTextColor = MaterialTheme.colorScheme.primary,
                        ),
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snack) },
        containerColor = if (tab == FACE_TAB) Saffron else MaterialTheme.colorScheme.background, // the status bar takes the Persian half's colour
    ) { pad ->
        Column(Modifier.padding(pad).consumeWindowInsets(pad).imePadding().fillMaxSize()) {
            val up = vm.updates.update
            if (up != null && !bannerClosed) UpdateBanner(up.version, up.notes.firstOrNull(), onOpen = { vm.updates.showUpdate = true }, onClose = { bannerClosed = true })
            Box(Modifier.weight(1f)) {
                when (tab) {
                    0 -> ChatListScreen(vm)
                    1 -> TranslateScreen(vm, withMic)
                    FACE_TAB -> FaceToFaceScreen(vm, withMic)
                    3 -> PhrasesScreen(vm)
                    else -> HistoryScreen(vm, startFav = true)
                }
            }
        }
    }

    Dialogs(vm, withMic)
}

@Composable
private fun Dialogs(vm: AppViewModel, withMic: WithMic, terms: Boolean = true) {
    vm.show?.let { ShowDialog(it, vm) }
    if (vm.updates.showNews) NewsDialog(vm)
    if (vm.showSettings) SettingsDialog(vm)
    if (vm.showUsage) UsageDialog(vm)
    if (vm.updates.showUpdate) UpdateDialog(vm)
    if (vm.note != null) NoteDialog(vm, withMic)
    vm.crashReport?.let { report -> if (!vm.updates.showNews) CrashDialog(report, vm) }
    if (terms && vm.askTerms && !vm.updates.showNews && vm.crashReport == null) TermsDialog(vm)
    if (vm.rating != null) RateDialog(vm)
}

@Composable
private fun TopBar(vm: AppViewModel) {
    val bar = if (MaterialTheme.colorScheme.background.luminance() > 0.5f) Firuzeh else MaterialTheme.colorScheme.surface
    Surface(color = bar, contentColor = Color.White) {
        Row(
            Modifier.statusBarsPadding().fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(painterResource(R.mipmap.ic_launcher), null, Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("ترجمان", style = MaterialTheme.typography.headlineSmall, color = Color.White)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "v" + vm.version, fontSize = 12.sp, color = Color.White.copy(alpha = .8f),
                        style = MaterialTheme.typography.labelMedium.copy(textDirection = TextDirection.Ltr),
                        modifier = Modifier.clickable { vm.updates.showNews = true },
                    )
                    Spacer(Modifier.width(8.dp))
                    GeminiIndicator(vm)
                }
            }
            var menu by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Ic.Menu, "القائمة", tint = Color.White) }
                if (vm.updates.update != null) Box(Modifier.padding(10.dp).size(10.dp).clip(CircleShape).background(Saffron).align(Alignment.TopStart))
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text("رحلتي إلى إيران ✈️", fontWeight = FontWeight.Bold) }, leadingIcon = { Icon(Ic.Star, null) }, onClick = { menu = false; vm.stopAll(); vm.trip.open = true })
                    DropdownMenuItem(text = { Text("استهلاكي اليوم") }, leadingIcon = { Icon(Ic.Meter, null) }, onClick = { menu = false; vm.showUsage = true })
                    DropdownMenuItem(
                        text = { Text(if (vm.updates.update != null) "تحديث جديد ${vm.updates.update!!.version}" else "تحقق من التحديث") },
                        leadingIcon = { Icon(Ic.Update, null, tint = if (vm.updates.update != null) Saffron else LocalContentColor.current) },
                        onClick = { menu = false; if (vm.updates.update != null) vm.updates.showUpdate = true else vm.updates.checkUpdate(true) },
                    )
                    DropdownMenuItem(text = { Text("الإعدادات") }, leadingIcon = { Icon(Ic.Settings, null) }, onClick = { menu = false; vm.prep.refreshOffline(); vm.showSettings = true })
                    val ctx = LocalContext.current
                    DropdownMenuItem(text = { Text("شرح التطبيق (فيديو)") }, leadingIcon = { Icon(Ic.Play, null) }, onClick = { menu = false; ctx.openLink(TUTORIAL_URL, "open_tutorial") })
                    DropdownMenuItem(text = { Text("تواصل معي") }, leadingIcon = { Icon(Ic.Chat, null) }, onClick = { menu = false; ctx.openLink(CONTACT_URL, "open_contact") })
                }
            }
        }
    }
}

private fun Color.luminance(): Float = 0.299f * red + 0.587f * green + 0.114f * blue

/**
 * Whether Gemini answers on this network, always in sight: in Iran it decides between the smart way and
 * the normal one. Tap = check again now (after turning a VPN on, for example).
 */
@Composable
private fun GeminiIndicator(vm: AppViewModel) {
    val state by GeminiLink.state.collectAsState()
    val checking by GeminiLink.checking.collectAsState()
    if (state == GeminiLink.State.NO_KEY) return
    val (label, dot) = when {
        checking || state == GeminiLink.State.UNKNOWN -> "يفحص Gemini…" to Color.White.copy(alpha = .6f)
        state == GeminiLink.State.OK -> "Gemini شغّال" to Color(0xFF7CE38B)
        state == GeminiLink.State.BAD_KEY -> "مفتاح Gemini غلط" to Color(0xFFFF8A80)
        state == GeminiLink.State.OFFLINE -> "ماكو إنترنت" to Color.White.copy(alpha = .6f)
        else -> "Gemini يحتاج VPN" to Saffron
    }
    Row(
        Modifier.clip(RoundedCornerShape(50)).clickable { vm.recheckGemini() }
            .background(Color.White.copy(alpha = .12f)).padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
        Spacer(Modifier.width(5.dp))
        Text(label, fontSize = 12.sp, color = Color.White, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun UpdateBanner(version: String, note: String?, onOpen: () -> Unit, onClose: () -> Unit) {
    Surface(color = Lapis, contentColor = Color.White, modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("تحديث جديد $version", fontWeight = FontWeight.Bold, color = Color.White)
                if (note != null) Text(note, fontSize = 13.sp, maxLines = 1, color = Color.White.copy(alpha = .85f))
            }
            TextButton(onClick = onOpen) { Text("حدّث", color = Saffron, fontWeight = FontWeight.ExtraBold) }
            IconButton(onClick = onClose) { Icon(Ic.Close, "إغلاق", tint = Color.White) }
        }
    }
}

@Composable
fun SectionGap() = Spacer(Modifier.height(4.dp))

@Composable
fun Pill(text: String, selected: Boolean = false, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = if (selected) c.primary else c.surface,
        contentColor = if (selected) c.onPrimary else c.onSurface,
        border = if (selected) null else androidx.compose.foundation.BorderStroke(1.dp, c.outline),
    ) {
        Text(text, Modifier.padding(horizontal = 14.dp, vertical = 8.dp), fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
    }
}

val CardShape = RoundedCornerShape(22.dp)
val Gap = Arrangement.spacedBy(12.dp)
