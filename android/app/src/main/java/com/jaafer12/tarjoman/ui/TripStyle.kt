package com.jaafer12.tarjoman.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * «رحلتي»'s own look, "Persian heritage" (designed in Google Stitch, approved 2026-12-09): deep navy, gold,
 * turquoise tile and ivory, with iwan arches and a faint girih lattice. Only the trip screens use it.
 */
val Navy = Color(0xFF14213D)
val Gold = Color(0xFFC9A227)
val GoldText = Color(0xFF8A6A0E)
val Ivory = Color(0xFFF7F1E3)
val IvoryCard = Color(0xFFFBF6EA)
val Ink = Color(0xFF1E1B16)
val InkSoft = Color(0xFF6B6455)
val GoldBorder = BorderStroke(1.dp, Gold.copy(alpha = .55f))

/** A pointed iwan arch: straight sides, two curves meeting at a point on top, flat bottom. */
object ArchShape : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val w = size.width; val h = size.height
        val shoulder = minOf(w * 0.55f, h * 0.6f)
        val p = Path().apply {
            moveTo(0f, h)
            lineTo(0f, shoulder)
            cubicTo(0f, shoulder * 0.35f, w * 0.32f, shoulder * 0.08f, w / 2, 0f)
            cubicTo(w * 0.68f, shoulder * 0.08f, w, shoulder * 0.35f, w, shoulder)
            lineTo(w, h)
            close()
        }
        return Outline.Generic(p)
    }
}

/** A faint diamond lattice in gold, like the girih in the designs' headers. */
fun Modifier.girih(color: Color = Gold.copy(alpha = .13f), step: Float = 46f): Modifier = drawBehind {
    val s = step * density
    var x = -size.height
    while (x < size.width + size.height) {
        drawLine(color, Offset(x, 0f), Offset(x + size.height, size.height), strokeWidth = density)
        drawLine(color, Offset(x + size.height, 0f), Offset(x, size.height), strokeWidth = density)
        x += s
    }
    // small stars where the lines cross on the middle row
    var cx = s / 2
    while (cx < size.width) {
        drawCircle(color.copy(alpha = color.alpha * 1.6f), radius = 1.6f * density, center = Offset(cx, size.height / 2))
        cx += s
    }
}

/** A city or day choice: turquoise when chosen, ivory with a gold edge otherwise. */
@Composable
fun HeritageChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = if (selected) Firuzeh else IvoryCard,
        contentColor = if (selected) Color.White else Ink,
        border = if (selected) null else GoldBorder,
    ) {
        Text(text, Modifier.padding(horizontal = 18.dp, vertical = 10.dp), fontWeight = FontWeight.Bold, fontSize = 15.sp)
    }
}
