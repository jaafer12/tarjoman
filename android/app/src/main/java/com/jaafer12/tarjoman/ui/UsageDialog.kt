package com.jaafer12.tarjoman.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.jaafer12.tarjoman.AppViewModel
import com.jaafer12.tarjoman.KeyTier
import com.jaafer12.tarjoman.Usage
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToLong

/** Dollars as a traveller reads them: cents below one dollar. */
fun money(usd: Double): String = when {
    usd <= 0.0 -> "0 سنت"
    usd < 0.01 -> String.format(Locale.US, "%.2f سنت", usd * 100)
    usd < 1.0 -> String.format(Locale.US, "%.1f سنت", usd * 100)
    else -> String.format(Locale.US, "%.2f$", usd)
}

/** Roughly, in Iraqi dinars (market rate, about 1450 for a dollar). */
fun dinars(usd: Double): String {
    val d = (usd * 1450).roundToLong()
    return when {
        usd <= 0.0 -> "ولا فلس"
        d < 1 -> "أقل من دينار"
        else -> "≈ " + String.format(Locale.US, "%,d", d) + " دينار"
    }
}

private val DAYS = arrayOf("", "أحد", "اثنين", "ثلاثاء", "أربعاء", "خميس", "جمعة", "سبت")

private fun dayLabel(date: String, index: Int, last: Int): String = when (index) {
    last -> "اليوم"
    last - 1 -> "أمس"
    else -> runCatching {
        val cal = Calendar.getInstance().apply { time = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(date)!! }
        DAYS[cal.get(Calendar.DAY_OF_WEEK)]
    }.getOrDefault("")
}

private val TextColor = Firuzeh
private val VoiceColor = Lapis
private val LiveColor = Saffron
private val FreeColor = Color(0xFF3FA66B)
// the ring sits on the dark tile gradient: the same colours, lighter, so each arc stands out
private val RingText = Color(0xFF6FE3D8)
private val RingVoice = Color(0xFF9DB3FF)

@Composable
fun UsageDialog(vm: AppViewModel) {
    val c = MaterialTheme.colorScheme
    val days by Usage.days.collectAsState()
    LaunchedEffect(Unit) { Usage.refresh() }
    val today = days.lastOrNull() ?: Usage.Day(Usage.today())
    val week = days.takeLast(7)
    val month = days.filter { it.date.startsWith(today.date.take(7)) }
    val free = vm.keyTier == KeyTier.Tier.FREE
    val grow = remember { Animatable(0f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }

    Dialog(onDismissRequest = { vm.showUsage = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = c.background) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                // header: the tile colours of the app, today's total in the middle of a ring
                Box(
                    Modifier.fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Firuzeh, Color(0xFF0D5E73), Lapis)))
                        .statusBarsPadding().padding(bottom = 28.dp),
                ) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("استهلاكي اليوم", color = Color.White, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                            IconButton(onClick = { vm.showUsage = false }) { Icon(Ic.Close, "إغلاق", tint = Color.White) }
                        }
                        Spacer(Modifier.height(8.dp))
                        Ring(today, grow.value)
                    }
                }

                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    // what today was spent on
                    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Tile(Ic.Translate, TextColor, "${today.text}", "ترجمة وسماع بـ Gemini", money(today.textUsd), Modifier.weight(1f))
                        Tile(Ic.Speaker, VoiceColor, "${today.voice}", "نطق بالصوت", money(today.voiceUsd) + if (today.elChars > 0) " + ElevenLabs" else "", Modifier.weight(1f))
                    }
                    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Tile(Ic.Chat, LiveColor, minutes(today.liveSec), "ترجمة فورية", money(today.liveUsd), Modifier.weight(1f))
                        Tile(Ic.Star, FreeColor, "${today.free}", "ترجمة Google عادية", "مجانية", Modifier.weight(1f))
                    }

                    Note(free, vm.hasKey)

                    // the week
                    Surface(shape = CardShape, color = c.surface, shadowElevation = 1.dp) {
                        Column(Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("آخر ٧ أيام", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                MoneyText(money(week.sumOf { it.usd }), c.primary)
                            }
                            Spacer(Modifier.height(14.dp))
                            WeekBars(week, grow.value)
                            Spacer(Modifier.height(12.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("هذا الشهر", color = c.onSurfaceVariant, modifier = Modifier.weight(1f))
                                MoneyText(money(month.sumOf { it.usd }), c.onSurface)
                                Text("  ·  " + dinars(month.sumOf { it.usd }), color = c.onSurfaceVariant, fontSize = 13.sp)
                            }
                        }
                    }

                    Text(
                        "تقدير من أسعار Google لكل طلب (تتغير الأسعار). الفاتورة الحقيقية تلگاها بـ Google AI Studio. " +
                            "الأرقام محفوظة بهذا الهاتف بس.",
                        fontSize = 12.sp, color = c.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.navigationBarsPadding())
                }
            }
        }
    }
}

private fun minutes(sec: Double): String = when {
    sec < 1 -> "0"
    sec < 60 -> "${sec.toInt()} ث"
    else -> String.format(Locale.US, "%.1f د", sec / 60)
}

/** Today's cost in the middle; around it, one arc per kind of use, in proportion to what it cost. */
@Composable
private fun Ring(d: Usage.Day, grow: Float) {
    val parts = listOf(d.textUsd to RingText, d.voiceUsd to RingVoice, d.liveUsd to LiveColor).filter { it.first > 0 }
    val total = parts.sumOf { it.first }
    Box(Modifier.size(210.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(10.dp)) {
            val w = 18.dp.toPx()
            val box = Size(size.width - w, size.height - w)
            val tl = Offset(w / 2, w / 2)
            drawArc(Color.White.copy(alpha = .14f), 0f, 360f, false, tl, box, style = Stroke(w))
            if (total > 0) {
                var start = -90f
                val gap = if (parts.size > 1) 6f else 0f
                for ((usd, col) in parts) {
                    val sweep = (usd / total * 360).toFloat() * grow
                    drawArc(col, start + gap / 2, (sweep - gap).coerceAtLeast(1f), false, tl, box, style = Stroke(w, cap = StrokeCap.Round))
                    start += sweep
                }
            } else if (d.free > 0) {
                drawArc(FreeColor, -90f, 360f * grow, false, tl, box, style = Stroke(w, cap = StrokeCap.Round))
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                money(d.usd), color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold,
                style = TextStyle(textDirection = TextDirection.Rtl),
            )
            Text(dinars(d.usd), color = Color.White.copy(alpha = .85f), fontSize = 14.sp)
            Spacer(Modifier.height(4.dp))
            val n = d.text + d.voice + d.free
            Text(if (n == 0 && d.liveSec < 1) "ما ترجمت شي بعد" else "$n طلب", color = Color.White.copy(alpha = .7f), fontSize = 12.sp)
        }
    }
}

@Composable
private fun Tile(icon: androidx.compose.ui.graphics.vector.ImageVector, color: Color, big: String, label: String, cost: String, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    Surface(modifier.fillMaxHeight(), shape = CardShape, color = c.surface, shadowElevation = 1.dp) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(38.dp).clip(CircleShape).background(color.copy(alpha = .15f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = color, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column {
                Text(big, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                Text(label, fontSize = 12.sp, color = c.onSurfaceVariant, lineHeight = 15.sp)
                Text(cost, fontSize = 12.sp, color = color, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun MoneyText(text: String, color: Color) = Text(text, color = color, fontWeight = FontWeight.ExtraBold)

/** Who pays: a free key costs nothing, so its numbers are what it would cost. */
@Composable
private fun Note(free: Boolean, hasKey: Boolean) {
    val (text, col) = when {
        !hasKey -> "ما عندك مفتاح Gemini: كل ترجماتك من Google المجانية، ما تدفع شي." to FreeColor
        free -> "مفتاحك مجاني، فما تدفع شي. الأرقام هنا هي الكلفة لو كان المفتاح مدفوع." to FreeColor
        else -> "هاي كلفة تقريبية تنحسب من مفتاحك المدفوع. الترجمة الفورية هي الأغلى، والترجمة العادية سنتات." to Saffron
    }
    Row(
        Modifier.fillMaxWidth().clip(CardShape).background(col.copy(alpha = .12f)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(col))
        Spacer(Modifier.width(10.dp))
        Text(text, fontSize = 13.sp, lineHeight = 19.sp)
    }
}

/** Seven bars; in right-to-left order the oldest day is on the right and today on the left, as Arabic is read. */
@Composable
private fun WeekBars(week: List<Usage.Day>, grow: Float) {
    val c = MaterialTheme.colorScheme
    val max = week.maxOfOrNull { it.usd }?.takeIf { it > 0 } ?: 0.0
    Row(Modifier.fillMaxWidth().height(120.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
        week.forEachIndexed { i, d ->
            val isToday = i == week.lastIndex
            val frac = if (max > 0) (d.usd / max).toFloat() else 0f
            Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                    Box(
                        Modifier.fillMaxWidth(.7f).fillMaxHeight((frac * grow).coerceAtLeast(.04f))
                            .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp, bottomStart = 3.dp, bottomEnd = 3.dp))
                            .background(
                                if (isToday) Brush.verticalGradient(listOf(Saffron, Color(0xFFC9772A)))
                                else Brush.verticalGradient(listOf(Firuzeh.copy(alpha = if (d.usd > 0) .85f else .2f), Firuzeh.copy(alpha = if (d.usd > 0) .55f else .2f))),
                            ),
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    dayLabel(d.date, i, week.lastIndex), fontSize = 11.sp, maxLines = 1,
                    color = if (isToday) c.onSurface else c.onSurfaceVariant, fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                )
            }
        }
    }
}
