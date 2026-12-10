package com.liradio.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val LiRadioRed = Color(0xFFD32F2F)
val LiRadioRedDark = Color(0xFFB71C1C)
val LiRadioBackground = Color(0xFFFFF8F6)

private val LightColors = lightColorScheme(
    primary = LiRadioRed,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFCDD2),
    onPrimaryContainer = LiRadioRedDark,
    secondary = Color(0xFF8E2A2A),
    onSecondary = Color.White,
    background = LiRadioBackground,
    onBackground = Color(0xFF2C1A1A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF2C1A1A),
    surfaceVariant = Color(0xFFFFEBE7),
    onSurfaceVariant = Color(0xFF6E4C4C),
    outline = Color(0xFFE3C6C1),
    error = Color(0xFFC62828)
)

private val AppTypography = Typography(
    displayLarge = TextStyle(
        fontSize = 56.sp,
        fontWeight = FontWeight.Black,
        letterSpacing = 2.sp
    ),
    headlineMedium = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold),
    bodyMedium = TextStyle(fontSize = 14.sp),
    labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp)
)

@Composable
fun LiRadioTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LightColors,
        typography = AppTypography,
        shapes = AppShapes,
        content = content
    )
}
