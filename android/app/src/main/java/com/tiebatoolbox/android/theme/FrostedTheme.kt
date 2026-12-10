package com.tiebatoolbox.android.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt

enum class FrostedThemePreset(val id: String, val label: String) {
    GRAPHITE("graphite", "黑曜冷灰"),
    OBSIDIAN("obsidian", "曜石霓虹"),
    EMERALD("emerald", "极夜翡翠"),
    LIGHT("light", "经典浅色");

    companion object {
        fun fromId(id: String?): FrostedThemePreset {
            return entries.firstOrNull { it.id == id } ?: GRAPHITE
        }
    }
}

data class FrostedThemeConfig(
    val preset: FrostedThemePreset = FrostedThemePreset.GRAPHITE,
    val useCustomAccent: Boolean = false,
    val accentArgb: Int = 0xFF94A3B8.toInt(),
    val grain: Float = 0.16f,
    val blur: Float = 32f,
    val milky: Float = 0.09f,
    val glow: Float = 0.65f
) {
    val isDark: Boolean get() = preset != FrostedThemePreset.LIGHT

    fun clamped(): FrostedThemeConfig = copy(
        grain = grain.coerceIn(0f, 0.30f),
        blur = blur.coerceIn(10f, 48f),
        milky = milky.coerceIn(0.02f, 0.18f),
        glow = glow.coerceIn(0f, 1f)
    )
}

data class FrostedPalette(
    val isDark: Boolean,
    val canvas: Color,
    val signCanvas: Color,
    val surface: Color,
    val surfaceSolid: Color,
    val surfaceAlt: Color,
    val barSurface: Color,
    val segmentTrack: Color,
    val segmentActive: Color,
    val border: Color,
    val borderStrong: Color,
    val rimHighlight: Color,
    val ink: Color,
    val inkSoft: Color,
    val muted: Color,
    val faint: Color,
    val brand: Color,
    val brandText: Color,
    val brandBlue: Color,
    val brandCyan: Color,
    val brandTint: Color,
    val brandBorder: Color,
    val emerald: Color,
    val emeraldDark: Color,
    val emeraldCyan: Color,
    val emeraldTint: Color,
    val emeraldBorder: Color,
    val amber: Color,
    val amberTint: Color,
    val amberBorder: Color,
    val rose: Color,
    val roseTint: Color,
    val roseBorder: Color,
    val orbPrimary: Color,
    val orbSecondary: Color,
    val orbTertiary: Color
)

object FrostedThemeState {
    private const val PREFS = "tieba_frosted_theme_v1"
    private const val K_PRESET = "preset"
    private const val K_CUSTOM = "use_custom_accent"
    private const val K_ACCENT = "accent_argb"
    private const val K_GRAIN = "grain"
    private const val K_BLUR = "blur"
    private const val K_MILKY = "milky"
    private const val K_GLOW = "glow"

    private var loaded = false
    var config by mutableStateOf(FrostedThemeConfig())
        private set
    var palette by mutableStateOf(buildPalette(FrostedThemeConfig()))
        private set

    fun ensureLoaded(context: Context) {
        if (loaded) return
        loaded = true
        val sp = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val cfg = FrostedThemeConfig(
            preset = FrostedThemePreset.fromId(sp.getString(K_PRESET, FrostedThemePreset.GRAPHITE.id)),
            useCustomAccent = sp.getBoolean(K_CUSTOM, false),
            accentArgb = sp.getInt(K_ACCENT, 0xFF94A3B8.toInt()),
            grain = sp.getFloat(K_GRAIN, 0.16f),
            blur = sp.getFloat(K_BLUR, 32f),
            milky = sp.getFloat(K_MILKY, 0.09f),
            glow = sp.getFloat(K_GLOW, 0.65f)
        ).clamped()
        config = cfg
        palette = buildPalette(cfg)
    }

    fun update(context: Context, next: FrostedThemeConfig) {
        val clamped = next.clamped()
        config = clamped
        palette = buildPalette(clamped)
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(K_PRESET, clamped.preset.id)
            .putBoolean(K_CUSTOM, clamped.useCustomAccent)
            .putInt(K_ACCENT, clamped.accentArgb)
            .putFloat(K_GRAIN, clamped.grain)
            .putFloat(K_BLUR, clamped.blur)
            .putFloat(K_MILKY, clamped.milky)
            .putFloat(K_GLOW, clamped.glow)
            .apply()
    }

    fun defaultAccentFor(preset: FrostedThemePreset): Color = when (preset) {
        FrostedThemePreset.OBSIDIAN -> Color(0xFF6366F1)
        FrostedThemePreset.EMERALD -> Color(0xFF10B981)
        FrostedThemePreset.LIGHT -> Color(0xFF4F46E5)
        FrostedThemePreset.GRAPHITE -> Color(0xFF94A3B8)
    }

    private fun shiftHue(color: Color, degrees: Float): Color {
        val hsv = FloatArray(3)
        AndroidColor.colorToHSV(color.toArgb(), hsv)
        hsv[0] = (hsv[0] + degrees + 360f) % 360f
        hsv[1] = hsv[1].coerceIn(0.32f, 0.92f)
        hsv[2] = hsv[2].coerceIn(0.62f, 0.96f)
        return Color(AndroidColor.HSVToColor(hsv))
    }

    private fun buildPalette(cfg: FrostedThemeConfig): FrostedPalette {
        val accent = if (cfg.useCustomAccent) Color(cfg.accentArgb) else defaultAccentFor(cfg.preset)

        if (!cfg.isDark) {
            val cyan = if (cfg.useCustomAccent) shiftHue(accent, 34f) else Color(0xFF06B6D4)
            return FrostedPalette(
                isDark = false,
                canvas = Color(0xFFF4F6FA),
                signCanvas = Color(0xFFF3F7F6),
                surface = Color(0xFFFFFFFF),
                surfaceSolid = Color(0xFFFFFFFF),
                surfaceAlt = Color(0xFFF8FAFC),
                barSurface = Color(0xFFFFFFFF),
                segmentTrack = Color(0xFFEEF1F7),
                segmentActive = Color(0xFFFFFFFF),
                border = Color(0xFFE2E8F0),
                borderStrong = Color(0xFFCBD5E1),
                rimHighlight = Color(0xFFFFFFFF),
                ink = Color(0xFF0F172A),
                inkSoft = Color(0xFF334155),
                muted = Color(0xFF64748B),
                faint = Color(0xFF94A3B8),
                brand = accent,
                brandText = accent,
                brandBlue = lerp(accent, cyan, 0.35f),
                brandCyan = cyan,
                brandTint = lerp(Color.White, accent, 0.10f),
                brandBorder = lerp(Color.White, accent, 0.32f),
                emerald = Color(0xFF059669),
                emeraldDark = Color(0xFF047857),
                emeraldCyan = Color(0xFF06B6D4),
                emeraldTint = Color(0xFFECFDF5),
                emeraldBorder = Color(0xFFA7F3D0),
                amber = Color(0xFFD97706),
                amberTint = Color(0xFFFFFBEB),
                amberBorder = Color(0xFFFDE68A),
                rose = Color(0xFFE11D48),
                roseTint = Color(0xFFFFF1F2),
                roseBorder = Color(0xFFFECDD3),
                orbPrimary = accent,
                orbSecondary = cyan,
                orbTertiary = Color(0xFF10B981)
            )
        }

        val milkyRatio = ((cfg.milky - 0.02f) / 0.16f).coerceIn(0f, 1f)
        val baseCanvas = when (cfg.preset) {
            FrostedThemePreset.OBSIDIAN -> Color(0xFF07090F)
            FrostedThemePreset.EMERALD -> Color(0xFF050B0A)
            else -> Color(0xFF0A0B0E)
        }
        val baseSolid = when (cfg.preset) {
            FrostedThemePreset.OBSIDIAN -> lerp(Color(0xFF141827), Color(0xFF23293E), milkyRatio * 0.55f)
            FrostedThemePreset.EMERALD -> lerp(Color(0xFF0E1B1A), Color(0xFF1B2E2C), milkyRatio * 0.55f)
            else -> lerp(Color(0xFF191B21), Color(0xFF282B33), milkyRatio * 0.55f)
        }
        val cardAlpha = (0.64f - milkyRatio * 0.18f).coerceIn(0.42f, 0.70f)
        val rimAlpha = (0.14f + milkyRatio * 0.14f).coerceIn(0.12f, 0.30f)

        val isNeutralGraphite = cfg.preset == FrostedThemePreset.GRAPHITE && !cfg.useCustomAccent
        val brandMain = if (isNeutralGraphite) Color(0xFF4B5568) else accent
        val brandText = if (isNeutralGraphite) Color(0xFFE2E8F0) else lerp(accent, Color.White, 0.38f)
        val brandCyan = if (isNeutralGraphite) {
            Color(0xFF64748B)
        } else if (cfg.useCustomAccent) {
            shiftHue(accent, 36f)
        } else {
            Color(0xFF06B6D4)
        }

        val orb1 = if (isNeutralGraphite) Color(0xFFA0AEC0) else accent
        val orb2 = if (isNeutralGraphite) Color(0xFF64748B) else brandCyan
        val orb3 = if (isNeutralGraphite) Color(0xFFCBD5E1) else shiftHue(accent, -34f)

        return FrostedPalette(
            isDark = true,
            canvas = baseCanvas,
            signCanvas = baseCanvas,
            surface = baseSolid.copy(alpha = cardAlpha),
            surfaceSolid = baseSolid,
            surfaceAlt = Color(0xFF06080E).copy(alpha = 0.54f),
            barSurface = lerp(baseCanvas, baseSolid, 0.58f).copy(alpha = (cardAlpha + 0.18f).coerceAtMost(0.86f)),
            segmentTrack = Color(0xFF04060A).copy(alpha = 0.54f),
            segmentActive = Color.White.copy(alpha = 0.16f + milkyRatio * 0.05f),
            border = Color.White.copy(alpha = rimAlpha),
            borderStrong = Color.White.copy(alpha = (rimAlpha + 0.08f).coerceAtMost(0.38f)),
            rimHighlight = Color.White.copy(alpha = (rimAlpha + 0.12f).coerceAtMost(0.42f)),
            ink = Color(0xFFF1F5F9),
            inkSoft = Color(0xFFCBD5E1),
            muted = Color(0xFF94A3B8),
            faint = Color(0xFF7B8CA3),
            brand = brandMain,
            brandText = brandText,
            brandBlue = lerp(brandMain, brandCyan, 0.45f),
            brandCyan = brandCyan,
            brandTint = if (isNeutralGraphite) Color.White.copy(alpha = 0.12f) else accent.copy(alpha = 0.22f),
            brandBorder = if (isNeutralGraphite) Color.White.copy(alpha = 0.24f) else lerp(accent, Color.White, 0.3f).copy(alpha = 0.40f),
            emerald = Color(0xFF34D399),
            emeraldDark = Color(0xFF6EE7B7),
            emeraldCyan = Color(0xFF22D3EE),
            emeraldTint = Color(0xFF10B981).copy(alpha = 0.20f),
            emeraldBorder = Color(0xFF6EE7B7).copy(alpha = 0.36f),
            amber = Color(0xFFFBBF24),
            amberTint = Color(0xFFF59E0B).copy(alpha = 0.18f),
            amberBorder = Color(0xFFFCD34D).copy(alpha = 0.35f),
            rose = Color(0xFFFB7185),
            roseTint = Color(0xFFF43F5E).copy(alpha = 0.20f),
            roseBorder = Color(0xFFFDA4AF).copy(alpha = 0.36f),
            orbPrimary = orb1,
            orbSecondary = orb2,
            orbTertiary = orb3
        )
    }
}

private object FrostedNoiseCache {
    val shaderBrush: ShaderBrush by lazy {
        val size = 128
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(size * size)
        var seed = 0x5A17B321
        for (i in pixels.indices) {
            seed = seed xor (seed shl 13)
            seed = seed xor (seed ushr 17)
            seed = seed xor (seed shl 5)
            val r1 = seed and 0xFF
            seed = seed xor (seed shl 13)
            seed = seed xor (seed ushr 17)
            seed = seed xor (seed shl 5)
            val r2 = seed and 0xFF
            val n = (r1 + r2) shr 1
            val bright = n >= 128
            val dist = abs(n - 128) * 2
            val alpha = (dist * 175) / 255
            val rgb = if (bright) 0xFFFFFF else 0x000000
            pixels[i] = (alpha shl 24) or rgb
        }
        bmp.setPixels(pixels, 0, size, 0, 0, size, size)
        ShaderBrush(ImageShader(bmp.asImageBitmap(), TileMode.Repeated, TileMode.Repeated))
    }
}

@Composable
fun FrostedAppTheme(content: @Composable () -> Unit) {
    val p = FrostedThemeState.palette
    val scheme = if (p.isDark) {
        darkColorScheme(
            primary = p.brand,
            onPrimary = Color.White,
            primaryContainer = p.brandTint,
            onPrimaryContainer = p.brandText,
            secondary = p.brandCyan,
            onSecondary = Color.White,
            background = p.canvas,
            onBackground = p.ink,
            surface = p.surfaceSolid,
            onSurface = p.ink,
            surfaceVariant = p.surfaceAlt,
            onSurfaceVariant = p.muted,
            outline = p.borderStrong,
            outlineVariant = p.border,
            error = p.rose
        )
    } else {
        lightColorScheme(
            primary = p.brand,
            onPrimary = Color.White,
            primaryContainer = p.brandTint,
            onPrimaryContainer = p.brand,
            secondary = p.brandCyan,
            onSecondary = Color.White,
            background = p.canvas,
            onBackground = p.ink,
            surface = p.surfaceSolid,
            onSurface = p.ink,
            surfaceVariant = p.surfaceAlt,
            onSurfaceVariant = p.muted,
            outline = p.borderStrong,
            outlineVariant = p.border,
            error = p.rose
        )
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
fun FrostedBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val cfg = FrostedThemeState.config
    val p = FrostedThemeState.palette
    Box(modifier = modifier.background(p.canvas)) {
        if (p.isDark) {
            val blurMod = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Modifier.blur(((cfg.blur * 0.55f).coerceIn(6f, 28f)).dp)
            } else {
                Modifier
            }
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .then(blurMod)
            ) {
                val w = size.width
                val h = size.height
                val glow = cfg.glow

                if (glow > 0.01f) {
                    // Ambient top haze
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color.White.copy(alpha = 0.06f * glow), Color.Transparent),
                            startY = 0f,
                            endY = h * 0.45f
                        )
                    )
                    // Aurora radial glows
                    val r1 = w * 0.85f
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(p.orbPrimary.copy(alpha = 0.44f * glow), Color.Transparent),
                            center = Offset(w * 0.10f, h * 0.12f),
                            radius = r1
                        ),
                        radius = r1,
                        center = Offset(w * 0.10f, h * 0.12f)
                    )
                    val r2 = w * 0.90f
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(p.orbSecondary.copy(alpha = 0.36f * glow), Color.Transparent),
                            center = Offset(w * 0.92f, h * 0.42f),
                            radius = r2
                        ),
                        radius = r2,
                        center = Offset(w * 0.92f, h * 0.42f)
                    )
                    val r3 = w * 0.80f
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(p.orbTertiary.copy(alpha = 0.28f * glow), Color.Transparent),
                            center = Offset(w * 0.22f, h * 0.86f),
                            radius = r3
                        ),
                        radius = r3,
                        center = Offset(w * 0.22f, h * 0.86f)
                    )

                    // Soft diagonal light ribbons for vivid frosted glass refraction
                    rotate(degrees = -15f, pivot = Offset(w * 0.5f, h * 0.33f)) {
                        drawRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    p.orbPrimary.copy(alpha = 0.26f * glow),
                                    p.orbSecondary.copy(alpha = 0.22f * glow),
                                    Color.Transparent
                                )
                            ),
                            topLeft = Offset(-w * 0.2f, h * 0.28f),
                            size = Size(w * 1.4f, h * 0.11f)
                        )
                    }
                    rotate(degrees = -13f, pivot = Offset(w * 0.5f, h * 0.72f)) {
                        drawRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    p.orbSecondary.copy(alpha = 0.20f * glow),
                                    p.orbTertiary.copy(alpha = 0.18f * glow),
                                    Color.Transparent
                                )
                            ),
                            topLeft = Offset(-w * 0.2f, h * 0.67f),
                            size = Size(w * 1.4f, h * 0.10f)
                        )
                    }
                }
            }
            // Crisp subtle micro-grid layer behind frosted glass
            Canvas(modifier = Modifier.fillMaxSize()) {
                val step = 28.dp.toPx()
                val lineColor = Color.White.copy(alpha = 0.032f + cfg.glow * 0.020f)
                var x = 0f
                while (x < size.width) {
                    drawLine(lineColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                    x += step
                }
                var y = 0f
                while (y < size.height) {
                    drawLine(lineColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                    y += step
                }
            }
        }
        content()
    }
}

@Composable
fun FrostedCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(14.dp),
    accentTint: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    val cfg = FrostedThemeState.config
    val p = FrostedThemeState.palette

    if (!p.isDark) {
        val bg = if (accentTint) p.brandTint else p.surfaceSolid
        val borderColor = if (accentTint) p.brandBorder else p.border
        Box(
            modifier = modifier
                .clip(shape)
                .background(bg)
                .drawWithContent {
                    drawContent()
                    if (cfg.grain > 0.01f) {
                        drawRect(brush = FrostedNoiseCache.shaderBrush, alpha = (cfg.grain * 0.45f).coerceAtMost(0.18f))
                    }
                }
                .border(1.dp, borderColor, shape),
            content = content
        )
        return
    }

    val topSheenAlpha = (cfg.milky * 1.45f).coerceIn(0.04f, 0.28f)
    val midAlpha = (0.58f - cfg.milky * 0.9f).coerceIn(0.38f, 0.62f)
    val botAlpha = (midAlpha + 0.16f).coerceAtMost(0.78f)
    val borderColor = if (accentTint) p.brandBorder else p.border
    val grainAlpha = (cfg.grain * 1.65f).coerceIn(0f, 0.55f)

    Box(
        modifier = modifier
            .clip(shape)
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = topSheenAlpha),
                        p.surfaceSolid.copy(alpha = midAlpha),
                        p.canvas.copy(alpha = botAlpha)
                    )
                )
            )
            .then(if (accentTint) Modifier.background(p.brandTint.copy(alpha = 0.55f)) else Modifier)
            .drawWithContent {
                if (grainAlpha > 0.005f) {
                    drawRect(brush = FrostedNoiseCache.shaderBrush, alpha = grainAlpha)
                }
                // Soft inner frosted sheen along top edge
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = topSheenAlpha * 0.65f),
                            Color.Transparent
                        ),
                        startY = 0f,
                        endY = size.height * 0.36f
                    )
                )
                drawContent()
                // Crisp 1px top specular highlight rim
                drawLine(
                    color = p.rimHighlight,
                    start = Offset(0f, 1f),
                    end = Offset(size.width, 1f),
                    strokeWidth = 1.4f
                )
            }
            .border(1.dp, borderColor, shape),
        content = content
    )
}

@Composable
fun FrostedBar(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val cfg = FrostedThemeState.config
    val p = FrostedThemeState.palette
    if (!p.isDark) {
        Box(modifier = modifier.background(p.barSurface), content = content)
        return
    }
    val grainAlpha = (cfg.grain * 1.35f).coerceIn(0f, 0.45f)
    Box(
        modifier = modifier
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = (cfg.milky * 0.85f).coerceAtMost(0.16f)),
                        p.barSurface
                    )
                )
            )
            .drawWithContent {
                if (grainAlpha > 0.005f) {
                    drawRect(brush = FrostedNoiseCache.shaderBrush, alpha = grainAlpha)
                }
                drawContent()
            },
        content = content
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ThemeSettingsSheet(
    onDismiss: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val cfg = FrostedThemeState.config
    val p = FrostedThemeState.palette
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val curatedSwatches = remember {
        listOf(
            Color(0xFF94A3B8),
            Color(0xFF6366F1),
            Color(0xFF10B981),
            Color(0xFF06B6D4),
            Color(0xFFA855F7),
            Color(0xFFF43F5E),
            Color(0xFFF59E0B),
            Color(0xFF3B82F6)
        )
    }

    val currentHue = remember(cfg.accentArgb) {
        val hsv = FloatArray(3)
        AndroidColor.colorToHSV(cfg.accentArgb, hsv)
        hsv[0]
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = p.surfaceSolid
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.Palette, contentDescription = null, tint = p.brandText, modifier = Modifier.size(20.dp))
                Text(
                    text = "主题与磨砂设置",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = p.ink
                )
            }

            // 1. Theme Presets
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("主题配色", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.inkSoft)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (preset in FrostedThemePreset.entries) {
                        val selected = cfg.preset == preset
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    FrostedThemeState.update(
                                        context,
                                        cfg.copy(
                                            preset = preset,
                                            accentArgb = if (cfg.useCustomAccent) cfg.accentArgb else FrostedThemeState.defaultAccentFor(preset).toArgb()
                                        )
                                    )
                                },
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) p.brandTint else p.surfaceAlt,
                            border = BorderStroke(1.dp, if (selected) p.brandBorder else p.border)
                        ) {
                            Box(
                                modifier = Modifier.padding(vertical = 9.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = preset.label,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) p.brandText else p.muted,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            // 2. Custom Color Swatches + Continuous Hue Slider
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("自定义强调与光晕色", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.inkSoft)
                    if (cfg.useCustomAccent) {
                        Text(
                            text = "恢复预设色",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = p.brandText,
                            modifier = Modifier.clickable {
                                FrostedThemeState.update(
                                    context,
                                    cfg.copy(
                                        useCustomAccent = false,
                                        accentArgb = FrostedThemeState.defaultAccentFor(cfg.preset).toArgb()
                                    )
                                )
                            }
                        )
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (col in curatedSwatches) {
                        val isSel = cfg.useCustomAccent && cfg.accentArgb == col.toArgb()
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(col)
                                .border(
                                    width = if (isSel) 2.5.dp else 1.dp,
                                    color = if (isSel) p.ink else Color.White.copy(alpha = 0.25f),
                                    shape = CircleShape
                                )
                                .clickable {
                                    FrostedThemeState.update(
                                        context,
                                        cfg.copy(useCustomAccent = true, accentArgb = col.toArgb())
                                    )
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            if (isSel) {
                                Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }

                // Rainbow hue bar + slider for arbitrary custom color
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    Color(0xFFFF4D6D),
                                    Color(0xFFF59E0B),
                                    Color(0xFF10B981),
                                    Color(0xFF06B6D4),
                                    Color(0xFF6366F1),
                                    Color(0xFFA855F7),
                                    Color(0xFFFF4D6D)
                                )
                            )
                        )
                )
                Slider(
                    value = currentHue,
                    onValueChange = { hue ->
                        val c = AndroidColor.HSVToColor(floatArrayOf(hue, 0.72f, 0.92f))
                        FrostedThemeState.update(context, cfg.copy(useCustomAccent = true, accentArgb = c))
                    },
                    valueRange = 0f..360f,
                    colors = SliderDefaults.colors(
                        thumbColor = Color(cfg.accentArgb),
                        activeTrackColor = Color(cfg.accentArgb),
                        inactiveTrackColor = p.border
                    ),
                    modifier = Modifier.height(28.dp)
                )
            }

            // 3. Frost Texture Presets & Fine Sliders
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("磨砂质感与通透度", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = p.inkSoft)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val levels = listOf(
                        Triple("细腻微磨砂", 0.09f, Triple(22f, 0.06f, 0.50f)),
                        Triple("经典强磨砂", 0.16f, Triple(32f, 0.09f, 0.65f)),
                        Triple("重度冰霜", 0.24f, Triple(42f, 0.13f, 0.80f))
                    )
                    for ((label, gVal, rest) in levels) {
                        val (bVal, mVal, glVal) = rest
                        val selected = abs(cfg.grain - gVal) < 0.015f && abs(cfg.milky - mVal) < 0.01f
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    FrostedThemeState.update(
                                        context,
                                        cfg.copy(grain = gVal, blur = bVal, milky = mVal, glow = glVal)
                                    )
                                },
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) p.brandTint else p.surfaceAlt,
                            border = BorderStroke(1.dp, if (selected) p.brandBorder else p.border)
                        ) {
                            Box(
                                modifier = Modifier.padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) p.brandText else p.muted
                                )
                            }
                        }
                    }
                }

                FrostSliderRow(
                    label = "磨砂颗粒感",
                    valueText = "${(cfg.grain * 100).roundToInt()}%",
                    value = cfg.grain,
                    range = 0f..0.30f,
                    onValueChange = { FrostedThemeState.update(context, cfg.copy(grain = it)) }
                )
                FrostSliderRow(
                    label = "雾化模糊度",
                    valueText = "${cfg.blur.roundToInt()}px",
                    value = cfg.blur,
                    range = 10f..48f,
                    onValueChange = { FrostedThemeState.update(context, cfg.copy(blur = it)) }
                )
                FrostSliderRow(
                    label = "霜白透光度",
                    valueText = "${(cfg.milky * 100).roundToInt()}%",
                    value = cfg.milky,
                    range = 0.02f..0.18f,
                    onValueChange = { FrostedThemeState.update(context, cfg.copy(milky = it)) }
                )
                FrostSliderRow(
                    label = "背景光晕度",
                    valueText = "${(cfg.glow * 100).roundToInt()}%",
                    value = cfg.glow,
                    range = 0f..1f,
                    onValueChange = { FrostedThemeState.update(context, cfg.copy(glow = it)) }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { FrostedThemeState.update(context, FrostedThemeConfig()) },
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, p.borderStrong),
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 10.dp)
                ) {
                    Text("恢复默认磨砂黑", color = p.inkSoft, fontSize = 13.sp)
                }
                Button(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = p.brand, contentColor = Color.White),
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 10.dp)
                ) {
                    Text("完成", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun FrostSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    val p = FrostedThemeState.palette
    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, fontSize = 12.sp, color = p.muted)
            Text(valueText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = p.ink)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = p.brandText,
                activeTrackColor = p.brand,
                inactiveTrackColor = p.border
            ),
            modifier = Modifier.height(28.dp)
        )
    }
}
