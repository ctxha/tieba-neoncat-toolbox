package com.tiebatoolbox.android.sign.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.tiebatoolbox.android.theme.FrostedAppTheme
import com.tiebatoolbox.android.theme.FrostedThemeState

object SignColors {
    val IsDark: Boolean get() = FrostedThemeState.palette.isDark
    val Canvas: Color get() = FrostedThemeState.palette.signCanvas
    val Surface: Color get() = FrostedThemeState.palette.surface
    val SurfaceSolid: Color get() = FrostedThemeState.palette.surfaceSolid
    val SurfaceAlt: Color get() = FrostedThemeState.palette.surfaceAlt
    val SegmentTrack: Color get() = FrostedThemeState.palette.segmentTrack
    val Border: Color get() = FrostedThemeState.palette.border
    val BorderStrong: Color get() = FrostedThemeState.palette.borderStrong

    val Ink: Color get() = FrostedThemeState.palette.ink
    val InkSoft: Color get() = FrostedThemeState.palette.inkSoft
    val Muted: Color get() = FrostedThemeState.palette.muted
    val Faint: Color get() = FrostedThemeState.palette.faint

    val Emerald: Color get() = FrostedThemeState.palette.emerald
    val EmeraldDark: Color get() = FrostedThemeState.palette.emeraldDark
    val EmeraldCyan: Color get() = FrostedThemeState.palette.emeraldCyan
    val EmeraldTint: Color get() = FrostedThemeState.palette.emeraldTint
    val EmeraldBorder: Color get() = FrostedThemeState.palette.emeraldBorder

    val Indigo: Color get() = FrostedThemeState.palette.brandText
    val IndigoTint: Color get() = FrostedThemeState.palette.brandTint
    val IndigoBorder: Color get() = FrostedThemeState.palette.brandBorder

    val Amber: Color get() = FrostedThemeState.palette.amber
    val AmberTint: Color get() = FrostedThemeState.palette.amberTint
    val AmberBorder: Color get() = FrostedThemeState.palette.amberBorder

    val Rose: Color get() = FrostedThemeState.palette.rose
    val RoseTint: Color get() = FrostedThemeState.palette.roseTint
    val RoseBorder: Color get() = FrostedThemeState.palette.roseBorder
}

@Composable
fun SignNeonTheme(content: @Composable () -> Unit) {
    FrostedAppTheme(content = content)
}
