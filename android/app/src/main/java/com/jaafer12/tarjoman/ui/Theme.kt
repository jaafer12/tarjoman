package com.jaafer12.tarjoman.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp

// Persian tile palette: firuzeh (turquoise), lapis, saffron
val Firuzeh = Color(0xFF0B7F83)
val Saffron = Color(0xFFE3A03A)
val Lapis = Color(0xFF213F93)

private val Light = lightColorScheme(
    primary = Firuzeh, onPrimary = Color.White,
    primaryContainer = Color(0xFFDCEFEE), onPrimaryContainer = Color(0xFF07484B),
    secondary = Lapis, onSecondary = Color.White,
    tertiary = Saffron, onTertiary = Color(0xFF2B1A00),
    background = Color(0xFFEEF4F4), onBackground = Color(0xFF0F2328),
    surface = Color.White, onSurface = Color(0xFF0F2328),
    surfaceVariant = Color(0xFFF3F8F8), onSurfaceVariant = Color(0xFF5D7378),
    surfaceContainer = Color.White, outline = Color(0xFFD7E4E5), outlineVariant = Color(0xFFE3ECEC),
    error = Color(0xFFB4441D),
)
private val Dark = darkColorScheme(
    primary = Color(0xFF2FC2BD), onPrimary = Color(0xFF04201F),
    primaryContainer = Color(0xFF163236), onPrimaryContainer = Color(0xFFBFEDEB),
    secondary = Color(0xFF9DB3FF), onSecondary = Color(0xFF0B1A4A),
    tertiary = Color(0xFFF0B55A), onTertiary = Color(0xFF2B1A00),
    background = Color(0xFF0A1517), onBackground = Color(0xFFE4F1F1),
    surface = Color(0xFF112326), onSurface = Color(0xFFE4F1F1),
    surfaceVariant = Color(0xFF0E1D20), onSurfaceVariant = Color(0xFF8EA9AD),
    surfaceContainer = Color(0xFF112326), outline = Color(0xFF1F3A3D), outlineVariant = Color(0xFF1A3134),
    error = Color(0xFFF0946B),
)

private val Type = Typography(
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.ExtraBold),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Bold),
    bodyLarge = TextStyle(fontSize = 17.sp, lineHeight = 26.sp),
    bodyMedium = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
    labelLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Bold),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun TarjomanTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, typography = Type) {
        // The app is always right-to-left, whatever the phone language.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl, content = content)
    }
}
