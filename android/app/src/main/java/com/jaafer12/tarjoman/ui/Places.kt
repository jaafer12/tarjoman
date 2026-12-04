package com.jaafer12.tarjoman.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import java.util.Locale
import com.jaafer12.tarjoman.AppViewModel
import com.jaafer12.tarjoman.Place
import kotlinx.coroutines.launch

/**
 * «عناويني»: the hotel and other places saved in Persian. A tap fills the screen with the address and reads it
 * for the taxi driver; it all works without internet. A long press edits or deletes.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PlacesBlock(vm: AppViewModel) {
    val c = MaterialTheme.colorScheme
    var editing by remember { mutableStateOf<Place?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("📍 عناويني", fontWeight = FontWeight.Bold, fontSize = 16.sp)
        if (vm.places.isEmpty()) {
            Surface(onClick = { editing = Place("", "") }, shape = RoundedCornerShape(18.dp), color = c.primaryContainer, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("احفظ عنوان فندقك بالفارسي", fontWeight = FontWeight.Bold, color = c.onPrimaryContainer)
                    Text("بضغطة يطلع كبير ويتقرا للسايق، حتى بدون إنترنت. اضغط هنا حتى تضيفه.", fontSize = 13.sp, color = c.onPrimaryContainer)
                }
            }
        } else LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(vm.places, key = { it.id }) { p ->
                Surface(shape = RoundedCornerShape(16.dp), color = c.surface, shadowElevation = 1.dp, modifier = Modifier.widthIn(max = 220.dp)) {
                    Column(
                        Modifier.clip(RoundedCornerShape(16.dp))
                            .combinedClickable(onClick = { vm.showPlace(p) }, onLongClick = { editing = p })
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        Text(p.name.ifBlank { "عنوان" }, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(p.fa, fontSize = 13.sp, color = c.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            item {
                Surface(onClick = { editing = Place("", "") }, shape = RoundedCornerShape(16.dp), color = c.primaryContainer) {
                    Text("+ أضف", Modifier.padding(horizontal = 18.dp, vertical = 18.dp), fontWeight = FontWeight.Bold, color = c.onPrimaryContainer)
                }
            }
        }
        if (vm.places.isNotEmpty()) Text("اضغط على العنوان حتى يكبر للسايق، واضغط مطوّل حتى تعدّله.", fontSize = 12.sp, color = c.onSurfaceVariant)
    }
    editing?.let { p -> PlaceDialog(vm, p) { editing = null } }
}

@Composable
private fun PlaceDialog(vm: AppViewModel, start: Place, onClose: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(start.name) }
    var fa by remember { mutableStateOf(start.fa) }
    var note by remember { mutableStateOf(start.note) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val isNew = start.fa.isBlank()
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (isNew) "عنوان جديد" else "عدّل العنوان") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("شنو هذا المكان؟") }, placeholder = { Text("مثلاً: الفندق") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(fa, { fa = it; error = null }, label = { Text("العنوان بالفارسي") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                Text("انسخه من الحجز أو من الخريطة. إذا ما عندك بالفارسي، اكتبه بالعربي واضغط «ترجمه».", fontSize = 12.sp, color = c.onSurfaceVariant)
                Row {
                    TextButton(enabled = fa.isNotBlank() && !busy, onClick = {
                        busy = true
                        scope.launch {
                            val out = vm.toPersian(fa)
                            if (out != null) fa = out else error = "ما گدرت أترجمه، تأكد من الإنترنت"
                            busy = false
                        }
                    }) { Text(if (busy) "يترجم…" else "ترجمه للفارسي") }
                }
                error?.let { Text(it, color = c.error, fontSize = 13.sp) }
                OutlinedTextField(note, { note = it }, label = { Text("ملاحظة (رقم الغرفة، تلفون الفندق)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(enabled = fa.isNotBlank() && !busy, onClick = {
                vm.savePlace(start.copy(name = name.trim(), fa = fa.trim(), note = note.trim()))
                onClose()
            }) { Text("احفظ") }
        },
        dismissButton = {
            Row {
                if (!isNew) TextButton(onClick = { vm.deletePlace(start); onClose() }) { Text("امسح", color = c.error) }
                TextButton(onClick = onClose) { Text("إلغاء") }
            }
        },
    )
}

/** Settings: what 100,000 Iraqi dinar bought at the exchange, so prices also show in dinar. */
@Composable
fun RateSection(vm: AppViewModel) {
    val c = MaterialTheme.colorScheme
    var text by remember { mutableStateOf(vm.tomanPerDinar?.let { String.format(Locale.US, "%,d", Math.round(it * 100_000)) } ?: "") }
    Text("سعر صرف الدينار", fontWeight = FontWeight.Bold)
    Text("كل سعر يطلع بالتومان يتحوّل للدينار. اكتب شگد أخذت تومان لما صرفت 100 ألف دينار. السعر يتغيّر، فحدّثه كل ما تصرف.", fontSize = 13.sp, color = c.onSurfaceVariant)
    OutlinedTextField(
        text,
        { v ->
            text = v
            val digits = v.map { ch -> if (ch in '۰'..'۹') '0' + (ch - '۰') else if (ch in '٠'..'٩') '0' + (ch - '٠') else ch }.filter { it.isDigit() }.joinToString("")
            vm.changeRate(digits.toLongOrNull())
        },
        label = { Text("100 ألف دينار = كم تومان؟") }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
    )
}
