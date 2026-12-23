package com.example.rawfilm.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object RawFilmColors {
    val TrueBlack = Color(0xFF0D0D0F)
    val SurfacePill = Color(0xCC18181C)
    val SurfacePanel = Color(0xD9121216)
    val BorderSubtle = Color(0x33F5F5F7)
    val TextPrimary = Color(0xFFF5F5F7)
    val TextSecondary = Color(0xB3F5F5F7)
    val AmberAccent = Color(0xFFE5A952)
    val ErrorRed = Color(0xFFE05D5D)
}

private val RawFilmDarkColorScheme = darkColorScheme(
    primary = RawFilmColors.AmberAccent,
    onPrimary = RawFilmColors.TrueBlack,
    background = RawFilmColors.TrueBlack,
    onBackground = RawFilmColors.TextPrimary,
    surface = RawFilmColors.SurfacePanel,
    onSurface = RawFilmColors.TextPrimary,
    surfaceVariant = RawFilmColors.SurfacePill,
    onSurfaceVariant = RawFilmColors.TextSecondary,
    error = RawFilmColors.ErrorRed,
    onError = RawFilmColors.TextPrimary,
)

val RawFilmMonoStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontWeight = FontWeight.Medium,
    fontSize = 11.sp,
    color = RawFilmColors.TextPrimary,
    letterSpacing = 0.2.sp,
)

private val RawFilmTypography = Typography(
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        color = RawFilmColors.TextPrimary,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        color = RawFilmColors.TextPrimary,
        letterSpacing = 0.4.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        color = RawFilmColors.TextSecondary,
    ),
)

@Composable
fun RawFilmTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = RawFilmDarkColorScheme,
        typography = RawFilmTypography,
        content = content,
    )
}
