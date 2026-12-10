package com.yash.geminideck.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object DeckColors {
    val ObsidianBg = Color(0xFF0D0E11)
    val MatteSlatePanel = Color(0xFF16181D)
    val RecessedWell = Color(0xFF101216)
    val MiniBarSurface = Color(0xFF1A1D23)
    val HairlineBorder = Color.White.copy(alpha = 0.08f)
    val HairlineStrong = Color.White.copy(alpha = 0.14f)

    val TextPrimary = Color(0xFFF5F7FA)
    val TextSecondary = Color(0xFF9CA3AF)
    val TextMuted = Color(0xFF6B7280)

    val SpotifyEmerald = Color(0xFF1DB954)
    val CyanAccent = Color(0xFF22D3EE)
    val AmberAccent = Color(0xFFF59E0B)
    val VioletAccent = Color(0xFFA855F7)
    val DangerRed = Color(0xFFEF4444)
}

private val DeckColorScheme = darkColorScheme(
    primary = DeckColors.SpotifyEmerald,
    onPrimary = DeckColors.ObsidianBg,
    secondary = DeckColors.CyanAccent,
    onSecondary = DeckColors.ObsidianBg,
    background = DeckColors.ObsidianBg,
    onBackground = DeckColors.TextPrimary,
    surface = DeckColors.MatteSlatePanel,
    onSurface = DeckColors.TextPrimary,
    surfaceVariant = DeckColors.RecessedWell,
    onSurfaceVariant = DeckColors.TextSecondary,
    outline = DeckColors.HairlineBorder,
    error = DeckColors.DangerRed,
    onError = DeckColors.TextPrimary
)

private val DeckTypography = Typography(
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        color = DeckColors.TextPrimary
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        color = DeckColors.TextPrimary
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        color = DeckColors.TextPrimary
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        color = DeckColors.TextSecondary
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.8.sp,
        color = DeckColors.TextPrimary
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 10.sp,
        lineHeight = 13.sp,
        letterSpacing = 0.6.sp,
        color = DeckColors.TextSecondary
    )
)

@Composable
fun GeminiDeckTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DeckColorScheme,
        typography = DeckTypography,
        content = content
    )
}
