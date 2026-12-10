package com.tiebatoolbox.android.desk.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object NeonColors {
    val Canvas = Color(0xFFF4F6FA)
    val Surface = Color(0xFFFFFFFF)
    val SurfaceAlt = Color(0xFFF8FAFC)
    val SegmentTrack = Color(0xFFEEF1F7)
    val Border = Color(0xFFE2E8F0)
    val BorderStrong = Color(0xFFCBD5E1)

    val Ink = Color(0xFF0F172A)
    val InkSoft = Color(0xFF334155)
    val Muted = Color(0xFF64748B)
    val Faint = Color(0xFF94A3B8)

    val Brand = Color(0xFF4F46E5)
    val BrandBlue = Color(0xFF3B82F6)
    val BrandCyan = Color(0xFF06B6D4)
    val BrandTint = Color(0xFFEEF2FF)
    val BrandBorder = Color(0xFFC7D2FE)

    val Emerald = Color(0xFF059669)
    val EmeraldTint = Color(0xFFECFDF5)
    val EmeraldBorder = Color(0xFFA7F3D0)

    val Amber = Color(0xFFD97706)
    val AmberTint = Color(0xFFFFFBEB)
    val AmberBorder = Color(0xFFFDE68A)

    val Rose = Color(0xFFE11D48)
    val RoseTint = Color(0xFFFFF1F2)
    val RoseBorder = Color(0xFFFECDD3)
}

private val NeonLightScheme = lightColorScheme(
    primary = NeonColors.Brand,
    onPrimary = Color.White,
    primaryContainer = NeonColors.BrandTint,
    onPrimaryContainer = NeonColors.Brand,
    secondary = NeonColors.BrandCyan,
    onSecondary = Color.White,
    background = NeonColors.Canvas,
    onBackground = NeonColors.Ink,
    surface = NeonColors.Surface,
    onSurface = NeonColors.Ink,
    surfaceVariant = NeonColors.SurfaceAlt,
    onSurfaceVariant = NeonColors.Muted,
    outline = NeonColors.BorderStrong,
    outlineVariant = NeonColors.Border,
    error = NeonColors.Rose
)

@Composable
fun NeonCatTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = NeonLightScheme,
        content = content
    )
}
