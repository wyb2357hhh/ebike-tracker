package com.ebike.tracker.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val Accent = Color(0xFFFF6B35)
val AccentSoft = Color(0x2EFF6B35)
val Background = Color(0xFF0E1116)
val Surface = Color(0xFF171B22)
val SurfaceHigh = Color(0xFF232A34)
val TextPrimary = Color(0xFFF2F4F7)
val TextMuted = Color(0xFF8B95A5)
val GridColor = Color(0xFF2A303A)
val Danger = Color(0xFFFF5C5C)
val TrackColor = Color(0xFFDDE3EA)

val TrackPalette = listOf(
    Color(0xFFFF6B35),
    Color(0xFF4EA8DE),
    Color(0xFF57CC99),
    Color(0xFFE9C46A),
    Color(0xFFB388EB),
    Color(0xFFF28482)
)

private val AppColors = darkColorScheme(
    primary = Accent,
    onPrimary = Color(0xFF1B0C05),
    background = Background,
    onBackground = TextPrimary,
    surface = Surface,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceHigh,
    onSurfaceVariant = TextMuted,
    outline = GridColor,
    error = Danger
)

@Composable
fun EbikeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AppColors,
        typography = Typography(
            displayLarge = TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Light,
                fontSize = 56.sp,
                letterSpacing = (-1).sp
            ),
            headlineSmall = TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.SemiBold,
                fontSize = 20.sp
            ),
            titleMedium = TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Medium,
                fontSize = 16.sp
            ),
            bodyMedium = TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Normal,
                fontSize = 14.sp
            ),
            bodySmall = TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Normal,
                fontSize = 12.sp
            ),
            labelSmall = TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Medium,
                fontSize = 11.sp,
                letterSpacing = 0.5.sp
            )
        ),
        content = content
    )
}
