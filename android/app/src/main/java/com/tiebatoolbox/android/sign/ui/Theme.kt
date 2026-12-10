package com.tiebatoolbox.android.sign.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object SignColors {
    val Canvas = Color(0xFFF3F7F6)
    val Surface = Color(0xFFFFFFFF)
    val SurfaceAlt = Color(0xFFF8FAFC)
    val SegmentTrack = Color(0xFFEAF1EF)
    val Border = Color(0xFFE2E8F0)
    val BorderStrong = Color(0xFFCBD5E1)

    val Ink = Color(0xFF0F172A)
    val InkSoft = Color(0xFF334155)
    val Muted = Color(0xFF64748B)
    val Faint = Color(0xFF94A3B8)

    val Emerald = Color(0xFF059669)
    val EmeraldDark = Color(0xFF047857)
    val EmeraldCyan = Color(0xFF06B6D4)
    val EmeraldTint = Color(0xFFECFDF5)
    val EmeraldBorder = Color(0xFFA7F3D0)

    val Indigo = Color(0xFF4F46E5)
    val IndigoTint = Color(0xFFEEF2FF)
    val IndigoBorder = Color(0xFFC7D2FE)

    val Amber = Color(0xFFD97706)
    val AmberTint = Color(0xFFFFFBEB)
    val AmberBorder = Color(0xFFFDE68A)

    val Rose = Color(0xFFE11D48)
    val RoseTint = Color(0xFFFFF1F2)
    val RoseBorder = Color(0xFFFECDD3)
}

private val SignLightScheme = lightColorScheme(
    primary = SignColors.Emerald,
    onPrimary = Color.White,
    primaryContainer = SignColors.EmeraldTint,
    onPrimaryContainer = SignColors.EmeraldDark,
    secondary = SignColors.EmeraldCyan,
    onSecondary = Color.White,
    background = SignColors.Canvas,
    onBackground = SignColors.Ink,
    surface = SignColors.Surface,
    onSurface = SignColors.Ink,
    surfaceVariant = SignColors.SurfaceAlt,
    onSurfaceVariant = SignColors.Muted,
    outline = SignColors.BorderStrong,
    outlineVariant = SignColors.Border,
    error = SignColors.Rose
)

@Composable
fun SignNeonTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SignLightScheme,
        content = content
    )
}
