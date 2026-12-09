package com.jaafer12.tarjoman.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jaafer12.tarjoman.AppViewModel
import com.jaafer12.tarjoman.Place
import com.jaafer12.tarjoman.Telemetry
import com.jaafer12.tarjoman.TripCenter
import com.jaafer12.tarjoman.TripHours
import com.jaafer12.tarjoman.TripPlace
import com.jaafer12.tarjoman.enc
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** "مكان واحد", "مكانين", "3 أماكن", "11 مكان": Arabic counting. */
fun counted(n: Int, one: String, two: String, few: String) = when (n) {
    1 -> "$one واحد"; 2 -> two; in 3..10 -> "$n $few"; else -> "$n $one"
}

private val OpenGreen = Color(0xFF1E8A4C)
private val ClosedRed = Color(0xFFB3261E)

/** The navy header with the girih lattice: back arrow, title and a gold line under it. */
@Composable
private fun TripHeader(title: String, subtitle: String, onBack: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(Navy).girih()) {
        Row(Modifier.statusBarsPadding().fillMaxWidth().padding(horizontal = 4.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Ic.Back, "رجوع", tint = Color.White) }
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp, color = Color.White)
                if (subtitle.isNotBlank()) Text(subtitle, fontSize = 14.sp, color = Gold)
            }
        }
        Box(Modifier.fillMaxWidth().height(2.dp).background(Gold.copy(alpha = .7f)))
    }
}

/** «رحلتي إلى إيران»: the saved places by day, a shared post being looked at, and a button to add one. */
@Composable
fun TripScreen(vm: AppViewModel) {
    val t = vm.trip
    t.book[t.current]?.let { p -> PlaceScreen(vm, p); return }
    BackHandler { t.open = false }
    var city by rememberSaveable { mutableStateOf("") }
    var adding by rememberSaveable { mutableStateOf(false) }
    val all = t.book.places
    val cities = t.book.cities()
    val list = all.filter { city.isEmpty() || it.city == city }
    Box(Modifier.fillMaxSize().background(Ivory)) {
        Column(Modifier.fillMaxSize()) {
            TripHeader(
                "رحلتي إلى إيران ✈️",
                if (all.isEmpty()) "" else counted(all.size, "مكان", "مكانين", "أماكن") + if (cities.isNotEmpty()) " · " + counted(cities.size, "مدينة", "مدينتين", "مدن") else "",
            ) { t.open = false }
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 110.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                t.work?.let { w -> item(key = "work") { WorkCard(t, w) } }
                if (all.isEmpty() && t.work == null) item(key = "how") { HowTo { adding = true } }
                if (cities.size > 1) item(key = "cities") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        item { HeritageChip("الكل", city.isEmpty()) { city = "" } }
                        items(cities) { name -> HeritageChip(name, city == name) { city = if (city == name) "" else name } }
                    }
                }
                val days = list.groupBy { it.day }.toSortedMap(compareBy { if (it == 0) Int.MAX_VALUE else it })
                days.forEach { (day, places) ->
                    item(key = "day$day") { DayHeading(if (day == 0) (if (days.size > 1) "بعدين (بلا يوم)" else "أماكن محفوظة") else "اليوم $day") }
                    items(places, key = { it.id }) { p -> Box(Modifier.alpha(if (t.work?.error == null && t.work != null) .55f else 1f)) { PlaceRow(t, p) { t.current = p.id } } }
                }
            }
        }
        Surface(
            onClick = { adding = true },
            shape = RoundedCornerShape(28.dp), color = Color(0xFFF2C94C), contentColor = Ink,
            border = BorderStroke(1.dp, GoldText), shadowElevation = 6.dp,
            modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(22.dp), // the left side, as in the design
        ) { Text("＋ ضيف مكان", Modifier.padding(horizontal = 26.dp, vertical = 16.dp), fontWeight = FontWeight.ExtraBold, fontSize = 17.sp) }
    }
    if (adding) AddDialog(vm) { adding = false }
}

@Composable
private fun DayHeading(text: String) {
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(width = 5.dp, height = 22.dp).clip(RoundedCornerShape(3.dp)).background(Gold))
        Spacer(Modifier.width(10.dp))
        Text(text, fontWeight = FontWeight.ExtraBold, fontSize = 19.sp, color = GoldText)
    }
}

@Composable
private fun HowTo(onAdd: () -> Unit) {
    Surface(shape = RoundedCornerShape(22.dp), color = Navy) {
        Column(Modifier.girih().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("شفت مكان عجبك بإيران؟", fontWeight = FontWeight.ExtraBold, fontSize = 19.sp, color = Gold)
            Text(
                "من إنستغرام أو تيك توك أو يوتيوب أو صورة بالمعرض: اضغط «مشاركة» واختار «رحلتي · ترجمان».\n" +
                    "الذكاء الاصطناعي يعرف المكان ويجيب: وين بالضبط، شوكت يفتح، التقييم، الأسعار، العنوان بالفارسي للسايق، ونصايح.\n" +
                    "كلشي ينحفظ بالهاتف ويشتغل بدون إنترنت.",
                color = Color.White, fontSize = 15.sp, lineHeight = 24.sp,
            )
            Surface(onClick = onAdd, shape = RoundedCornerShape(14.dp), color = Firuzeh, contentColor = Color.White) {
                Text("أو الصق رابط هنا", Modifier.padding(horizontal = 18.dp, vertical = 10.dp), fontWeight = FontWeight.Bold)
            }
        }
    }
}

private val STAGES = listOf("يقرا المنشور", "يعرف المكان", "يجيب الساعات والتقييم", "يحدد الموقع على الخريطة")

@Composable
private fun WorkCard(t: TripCenter, w: TripCenter.Work) {
    Surface(shape = RoundedCornerShape(22.dp), color = Color.White, border = GoldBorder, shadowElevation = 1.dp) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(width = 64.dp, height = 78.dp).clip(ArchShape).background(Navy).girih().border(2.dp, Gold, ArchShape), contentAlignment = Alignment.Center) {
                    Text(if (w.error != null) "⚠️" else "✨", fontSize = 26.sp)
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (w.error != null) "ما تمّت" else "جاري التحليل", color = if (w.error != null) ClosedRed else Firuzeh, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text(if (w.error != null) w.what else "يحلل ${w.what}…", color = Ink, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (w.error != null) {
                Text(w.error, color = ClosedRed, fontSize = 15.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    w.retry?.let { r -> Surface(onClick = r, shape = RoundedCornerShape(14.dp), color = Firuzeh, contentColor = Color.White) { Text("جرّب مرة ثانية", Modifier.padding(horizontal = 16.dp, vertical = 9.dp), fontWeight = FontWeight.Bold) } }
                    TextButton(onClick = { t.cancel() }) { Text("سدّ", color = Navy) }
                }
            } else {
                STAGES.forEachIndexed { i, s ->
                    // stage 1 asks Gemini for the place and its details at once
                    val done = i < w.stage || (w.stage >= 3 && i == 2)
                    val now = !done && (i == w.stage || (w.stage == 1 && i == 2))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(width = 36.dp, height = 40.dp).clip(ArchShape)
                                .background(if (done) Color(0xFFE9BE3F) else if (now) Firuzeh.copy(alpha = .1f) else IvoryCard)
                                .border(if (now) 2.dp else 1.dp, if (now) Firuzeh else Gold.copy(alpha = .4f), ArchShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            when {
                                done -> Text("✓", color = Ink, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
                                now -> CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Firuzeh)
                                else -> Text("•", color = InkSoft)
                            }
                        }
                        Spacer(Modifier.width(14.dp))
                        Text(s, color = if (now) Firuzeh else if (done) Ink else InkSoft.copy(alpha = .7f), fontSize = 16.sp, fontWeight = if (now) FontWeight.ExtraBold else FontWeight.Normal)
                    }
                }
                TextButton(onClick = { t.cancel() }) { Text("إلغاء", color = Navy, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

@Composable
private fun PlaceRow(t: TripCenter, p: TripPlace, onClick: () -> Unit) {
    val state = TripHours.state(p.hours)
    Surface(onClick = onClick, shape = RoundedCornerShape(22.dp), color = IvoryCard, border = GoldBorder) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Thumb(t, p, Modifier.size(width = 78.dp, height = 94.dp).clip(ArchShape).border(1.5.dp, Gold, ArchShape), 30)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(p.title, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, color = Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOf(p.kind.label, p.city).filter { it.isNotBlank() }.joinToString(" · "), fontSize = 14.sp, color = InkSoft, maxLines = 1)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.open != null) Tag(if (state.open) "مفتوح" else "مسدود", if (state.open) OpenGreen else ClosedRed)
                    if (p.rating > 0) Tag("★ " + String.format(Locale.US, "%.1f", p.rating), GoldText, Color(0xFFFFE08A))
                }
            }
        }
    }
}

@Composable
private fun Tag(text: String, color: Color, fill: Color = color.copy(alpha = .13f)) {
    Text(
        text, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = color,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(fill).padding(horizontal = 10.dp, vertical = 3.dp),
    )
}

/** The place's picture (saved on the phone), or its emoji on navy and turquoise. */
@Composable
private fun Thumb(t: TripCenter, p: TripPlace, modifier: Modifier, emojiSize: Int) {
    val file = t.imageFile(p)
    val img by produceState<ImageBitmap?>(null, file?.path) {
        value = file?.let { f -> withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(f.path)?.asImageBitmap() }.getOrNull() } }
    }
    Box(modifier.background(Brush.linearGradient(listOf(Navy, Firuzeh))), contentAlignment = Alignment.Center) {
        val i = img
        if (i != null) Image(i, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Text(p.kind.emoji, fontSize = emojiSize.sp)
    }
}

/** One place in full: when it is open, the price, the address for the driver, tips, and what to do with it. */
@Composable
private fun PlaceScreen(vm: AppViewModel, p: TripPlace) {
    val t = vm.trip
    val ctx = LocalContext.current
    BackHandler { t.current = null }
    var pickDay by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val state = TripHours.state(p.hours)
    Column(Modifier.fillMaxSize().background(Ivory).verticalScroll(rememberScrollState())) {
        // the photo in a gold-edged arch, on the navy lattice
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)).background(Navy).girih()) {
            Row(Modifier.statusBarsPadding().fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { t.current = null }) { Icon(Ic.Back, "رجوع", tint = Color.White) }
                Spacer(Modifier.weight(1f))
                Text("رحلتي إلى إيران", color = Gold, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = 16.dp))
            }
            Box(Modifier.padding(start = 22.dp, end = 22.dp, bottom = 26.dp).fillMaxWidth().height(250.dp).clip(ArchShape).background(Color.White).padding(5.dp)) {
                Thumb(t, p, Modifier.fillMaxSize().clip(ArchShape), 80)
            }
        }
        Column(Modifier.padding(horizontal = 20.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Column {
                Text(p.title, color = Ink, fontWeight = FontWeight.ExtraBold, fontSize = 28.sp)
                if (p.nameFa.isNotBlank() && p.nameFa != p.title) Text(p.nameFa, color = InkSoft, fontSize = 18.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (state.open != null) Tag(state.text, if (state.open) OpenGreen else ClosedRed)
                if (p.rating > 0) Tag("★ " + String.format(Locale.US, "%.1f", p.rating) + if (p.reviews > 0) " (${p.reviews})" else "", GoldText, Color(0xFFFFE08A))
            }
            Tag("${p.kind.emoji} ${p.kind.label}" + if (p.city.isNotBlank()) " · ${p.city}" else "", Ink, IvoryCard)
            if (p.summary.isNotBlank()) Text(p.summary, fontSize = 16.sp, color = Ink, lineHeight = 25.sp)

            Surface(shape = RoundedCornerShape(22.dp), color = Navy, border = BorderStroke(1.dp, Gold.copy(alpha = .6f))) {
                Column(Modifier.padding(horizontal = 18.dp, vertical = 8.dp)) {
                    val rows = buildList {
                        val hours = TripHours.lines(p.hours)
                        add(Triple("🕐 الدوام", if (hours.isEmpty()) "ما معروف" else hours.joinToString("\n"), p.hoursNote))
                        if (p.price.isNotBlank()) add(Triple("💰 الأسعار", p.price, ""))
                        if (p.address.isNotBlank()) add(Triple("📍 العنوان", p.address, if (!p.mapped && p.hasPin) "الموقع تقريبي" else ""))
                        if (p.phone.isNotBlank()) add(Triple("☎ الهاتف", p.phone, ""))
                    }
                    rows.forEachIndexed { i, (label, value, note) ->
                        if (i > 0) HorizontalDivider(color = Gold.copy(alpha = .25f))
                        Info(label, value, note, selectable = i > 0)
                    }
                }
            }

            if (p.tips.isNotEmpty()) Surface(shape = RoundedCornerShape(22.dp), color = IvoryCard, border = GoldBorder) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("💡 نصايح", fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, color = Ink)
                    p.tips.forEach { Text("•  $it", fontSize = 15.sp, color = Ink, lineHeight = 24.sp) }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Action("🚕", "للسايق", Modifier.weight(1f), primary = true, enabled = p.address.isNotBlank() || p.nameFa.isNotBlank()) {
                    vm.showPlace(Place(p.title, p.address.ifBlank { listOf(p.nameFa, p.city).filter { it.isNotBlank() }.joinToString("، ") }))
                }
                Action("🗺", "الخريطة", Modifier.weight(1f)) { openMap(ctx, p) }
                Action("☎", "اتصل", Modifier.weight(1f), enabled = p.phone.isNotBlank()) {
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + p.phone))) }
                }
                Action("📅", if (p.day > 0) "اليوم ${p.day}" else "لليوم", Modifier.weight(1f)) { pickDay = true }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(enabled = t.work == null, onClick = { t.refresh(p) }) { Text("حدّث المعلومات", color = Firuzeh, fontWeight = FontWeight.Bold) }
                TextButton(enabled = p.address.isNotBlank() && vm.places.none { it.fa == p.address }, onClick = {
                    vm.savePlace(Place(p.title, p.address, p.phone)); vm.toast("انضاف لعناويني")
                }) { Text("أضفه لعناويني", color = Firuzeh, fontWeight = FontWeight.Bold) }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { confirmDelete = true }) { Text("امسح", color = ClosedRed) }
            }

            Text(
                (if (p.searched) "المعلومات من بحث Google" else "المعلومات من الذكاء الاصطناعي، ممكن تكون قديمة: تأكد من الدوام قبل لا تروح") +
                    " · " + SimpleDateFormat("d/M/yyyy", Locale.US).format(Date(p.checked)),
                fontSize = 12.sp, color = InkSoft,
            )
            val src = p.source.takeIf { it.startsWith("http") }
            if (src != null) Text(
                "المصدر: " + src.take(60), fontSize = 12.sp, color = Firuzeh, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clickable { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(src))) } },
            )
            Spacer(Modifier.navigationBarsPadding().height(8.dp))
        }
    }
    if (pickDay) DayDialog(t.book.lastDay(), p.day, onPick = { t.book.setDay(p.id, it); pickDay = false }) { pickDay = false }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("تمسح «${p.title}» من رحلتك؟") },
        confirmButton = { TextButton(onClick = { confirmDelete = false; t.delete(p) }) { Text("امسح", color = ClosedRed) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("لا") } },
    )
}

/** A row of the navy info card: gold label, white value. */
@Composable
private fun Info(label: String, value: String, note: String = "", selectable: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        Text(label, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Gold, modifier = Modifier.width(104.dp))
        Column(Modifier.weight(1f)) {
            val v: @Composable () -> Unit = { Text(value, fontSize = 16.sp, color = Color.White, lineHeight = 24.sp) }
            if (selectable) SelectionContainer { v() } else v()
            if (note.isNotBlank()) Text(note, fontSize = 13.sp, color = Color.White.copy(alpha = .65f))
        }
    }
}

/** One of the four arch buttons; the first (for the driver) is turquoise. */
@Composable
private fun Action(icon: String, label: String, modifier: Modifier, primary: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(
        onClick = onClick, enabled = enabled, shape = ArchShape,
        color = if (primary) Firuzeh else IvoryCard,
        border = if (primary) null else BorderStroke(1.5.dp, Gold.copy(alpha = if (enabled) .7f else .3f)),
        modifier = modifier.height(96.dp).alpha(if (enabled) 1f else .45f),
    ) {
        Column(Modifier.padding(top = 24.dp, bottom = 10.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(icon, fontSize = 22.sp)
            Text(label, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = if (primary) Color.White else Ink, maxLines = 1)
        }
    }
}

/** Opens the place in a map app (Neshan and Balad work in Iran without a VPN; Google Maps too). */
private fun openMap(ctx: android.content.Context, p: TripPlace) {
    Telemetry.count("trip_map")
    val q = listOf(p.nameFa.ifBlank { p.name }, p.city).filter { it.isNotBlank() }.joinToString(" ")
    val uri = if (p.mapped || p.hasPin) Uri.parse("geo:${p.lat},${p.lng}?q=${p.lat},${p.lng}(${enc(q)})") else Uri.parse("geo:0,0?q=" + enc(q))
    try {
        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW, uri), "افتح بالخريطة"))
    } catch (_: ActivityNotFoundException) {
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.openstreetmap.org/?mlat=${p.lat}&mlon=${p.lng}#map=17/${p.lat}/${p.lng}"))) }
    }
}

@Composable
private fun DayDialog(last: Int, current: Int, onPick: (Int) -> Unit, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("بأي يوم تروح؟") },
        text = {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items((1..maxOf(last + 1, 3)).toList()) { d -> HeritageChip("اليوم $d", d == current) { onPick(d) } }
            }
        },
        confirmButton = { TextButton(onClick = { onPick(0) }) { Text("بلا يوم") } },
        dismissButton = { TextButton(onClick = onClose) { Text("إلغاء") } },
    )
}

/** Paste a link or type a place's name, or pick a photo or video from the phone. */
@Composable
private fun AddDialog(vm: AppViewModel, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var text by remember { mutableStateOf("") }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) { onClose(); vm.trip.shareMedia(uri, ctx.contentResolver.getType(uri)) }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("ضيف مكان") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    text, { text = it }, minLines = 2, modifier = Modifier.fillMaxWidth(),
                    label = { Text("رابط منشور، أو اسم المكان والمدينة") }, placeholder = { Text("مثلاً: مطعم شهرزاد أصفهان") },
                )
                Surface(
                    onClick = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
                    shape = RoundedCornerShape(16.dp), color = Firuzeh, contentColor = Color.White, modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("🖼 اختار صورة أو فيديو أو سكرين شوت", Modifier.padding(14.dp), fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                }
            }
        },
        confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = { onClose(); vm.trip.shareText(text) }) { Text("دوّره") } },
        dismissButton = { TextButton(onClick = onClose) { Text("إلغاء") } },
    )
}
