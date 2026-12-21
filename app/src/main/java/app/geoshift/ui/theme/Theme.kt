package app.geoshift.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.geoshift.data.ThemeMode
import app.geoshift.data.VisualStyle
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.lerp

/*
 * Geoshift design theme — see DESIGN.md at the repo root.
 * Four visual styles share typography, status colours and the same interaction model.
 * Structure (after Uber's map-first system): pill-shaped controls, flat hairline cards,
 * solid floating surfaces with a short shadow only for things that sit on the map.
 */

/** Tint colours (Fresh & Energetic palette, light / dark variants picked by [Palette]). */
data class Palette(
    val blue: Color, val green: Color, val red: Color, val orange: Color, val yellow: Color,
    val teal: Color, val indigo: Color, val purple: Color, val pink: Color, val gray: Color,
    /** Hairline separators inside grouped lists. */
    val separator: Color,
    /** Fill behind controls (segmented control track, search field). */
    val fill: Color,
    /** Solid surfaces floating over the map (search bar, tool groups, bottom cards) and their hairline rim. */
    val glass: Color,
    val glassEdge: Color,
    val dark: Boolean,
    val style: VisualStyle = VisualStyle.AURORA,
    val lowPower: Boolean = false,
    val accent: Color = indigo,
    val radius: Int = 20,
)

private val LightPalette = Palette(
    blue = Color(0xFF5367E8), green = Color(0xFF008F70), red = Color(0xFFD93645), orange = Color(0xFFFF9F43),
    yellow = Color(0xFFFFD166), teal = Color(0xFF06D6A0), indigo = Color(0xFF6C5CE7), purple = Color(0xFFA29BFE),
    pink = Color(0xFFFF6584), gray = Color(0xFF8C8CA1),
    separator = Color(0xFFE8EAF0), fill = Color(0x0D283B63),
    glass = Color(0xFFFFFFFF), glassEdge = Color(0x1417191F), dark = false,
)

private val DarkPalette = Palette(
    blue = Color(0xFF8999FF), green = Color(0xFF36D6A4), red = Color(0xFFFF747C), orange = Color(0xFFFFA94D),
    yellow = Color(0xFFFFE066), teal = Color(0xFF38D9A9), indigo = Color(0xFF9775FA), purple = Color(0xFFB197FC),
    pink = Color(0xFFFF8787), gray = Color(0xFFA6A7B5),
    separator = Color(0xFF2C3038), fill = Color(0x1A8999FF),
    glass = Color(0xFF1B1D22), glassEdge = Color(0x1AFFFFFF), dark = true,
)

val LocalPalette = staticCompositionLocalOf { LightPalette }

/** Brand / action colour (Energetic Periwinkle). */
val Indigo = Color(0xFF5367E8)
/** "Simulating" green: vibrant fresh mint green. */
val Success = Color(0xFF008F70)
val Warning = Color(0xFFFF9F43)
val Danger = Color(0xFFD93645)


private val Light = lightColorScheme(
    primary = LightPalette.blue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEEF0FE),
    onPrimaryContainer = Color(0xFF2C3575),
    secondary = Color(0xFF8C8CA1),
    secondaryContainer = Color(0xFFEFF1F8),
    onSecondaryContainer = Color(0xFF2D2E3A),
    tertiary = LightPalette.green,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE2F9F3),
    onTertiaryContainer = Color(0xFF005B44),
    background = Color(0xFFF5F6F8),
    onBackground = Color(0xFF17191F),
    surface = Color.White,
    onSurface = Color(0xFF17191F),
    surfaceVariant = Color(0xFFF0F2FA),
    onSurfaceVariant = Color(0xFF646C7A),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color(0xFFF5F6F8),
    surfaceContainerHigh = Color(0xFFEFF1F8),
    surfaceContainerHighest = Color(0xFFE5E8F3),
    outline = Color(0xFFC7CBDD),
    outlineVariant = Color(0xFFE8EAF0),
    error = LightPalette.red,
)

private val Dark = darkColorScheme(
    primary = DarkPalette.blue,
    onPrimary = Color(0xFF101634),
    primaryContainer = Color(0xFF252F53),
    onPrimaryContainer = Color(0xFFD8DCFF),
    secondary = Color(0xFFA6A7B5),
    secondaryContainer = Color(0xFF262A33),
    onSecondaryContainer = Color(0xFFEDEDF5),
    tertiary = DarkPalette.green,
    onTertiary = Color.Black,
    tertiaryContainer = Color(0xFF0E382D),
    onTertiaryContainer = Color(0xFFB8F3E2),
    background = Color(0xFF101114),
    onBackground = Color.White,
    surface = Color(0xFF1B1D22),
    onSurface = Color.White,
    surfaceVariant = Color(0xFF24262D),
    onSurfaceVariant = Color(0xFFA1A7B3),
    surfaceContainerLowest = Color(0xFF0D0E11),
    surfaceContainerLow = Color(0xFF1B1D22),
    surfaceContainer = Color(0xFF1B1D22),
    surfaceContainerHigh = Color(0xFF262931),
    surfaceContainerHighest = Color(0xFF30343D),
    outline = Color(0xFF606674),
    outlineVariant = Color(0xFF2C3038),
    error = DarkPalette.red,
)

/** Scale corners consistently across cards, inputs and sheets. */
private fun appShapes(radius: Int) = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape((radius * .7f).dp),
    large = RoundedCornerShape(radius.dp),
    extraLarge = RoundedCornerShape((radius + 7).dp),
)

/** Compact page titles, readable body text and tabular metrics. */
private val AppType = Typography().let { t ->
    fun s(size: Int, line: Int, weight: FontWeight = FontWeight.Normal, track: Double = 0.0) =
        TextStyle(fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = track.sp)
    t.copy(
        displaySmall = s(30, 37, FontWeight.Bold, 0.4),
        headlineLarge = s(30, 37, FontWeight.Bold, 0.4),
        headlineMedium = s(28, 34, FontWeight.Bold, 0.36),
        headlineSmall = s(25, 32, FontWeight.Bold, 0.0),
        titleLarge = s(20, 26, FontWeight.SemiBold),
        titleMedium = s(16, 22, FontWeight.SemiBold),
        titleSmall = s(15, 20, FontWeight.SemiBold, -0.24),
        bodyLarge = s(16, 21),
        bodyMedium = s(15, 20, track = -0.24),
        bodySmall = s(13, 18, track = -0.08),
        labelLarge = s(15, 20, FontWeight.SemiBold, -0.24),
        labelMedium = s(13, 18, FontWeight.Medium, 0.06),
        labelSmall = s(12, 16, FontWeight.Medium, 0.07),
    )
}

@Composable
fun isDark(theme: ThemeMode): Boolean = when (theme) {
    ThemeMode.DARK -> true
    ThemeMode.LIGHT -> false
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
}

internal data class StyleColors(
    val primary: Color, val accent: Color, val backdrop: Color, val panel: Color, val radius: Int,
)

internal fun VisualStyle.colors(dark: Boolean): StyleColors = when (this) {
    VisualStyle.AURORA -> if (dark) StyleColors(Color(0xFF81BAFF), Color(0xFFBAA3FF), Color(0xFF0B1020), Color(0xFF171F34), 20)
        else StyleColors(Color(0xFF0062DA), Color(0xFF7042DD), Color(0xFFF1F4FC), Color.White, 20)
    VisualStyle.FOREST -> if (dark) StyleColors(Color(0xFF63E7BD), Color(0xFFA8D77E), Color(0xFF071915), Color(0xFF122C25), 25)
        else StyleColors(Color(0xFF00755D), Color(0xFF197549), Color(0xFFEDF6F0), Color(0xFFFCFFFB), 25)
    VisualStyle.SUNSET -> if (dark) StyleColors(Color(0xFFFFA579), Color(0xFFFF8BAC), Color(0xFF211115), Color(0xFF361F25), 17)
        else StyleColors(Color(0xFFBC4225), Color(0xFFBD235E), Color(0xFFFFF2EB), Color(0xFFFFFDFC), 17)
    VisualStyle.ORBIT -> if (dark) StyleColors(Color(0xFFBF9AFF), Color(0xFF75E6FF), Color(0xFF090916), Color(0xFF19182A), 12)
        else StyleColors(Color(0xFF6A37C6), Color(0xFF006D94), Color(0xFFF2F0FA), Color(0xFFFEFDFF), 12)
}

@Composable
fun GeoshiftTheme(theme: ThemeMode, style: VisualStyle, lowPower: Boolean, content: @Composable () -> Unit) {
    val dark = isDark(theme)
    val colors = remember(style, dark) { style.colors(dark) }
    val scheme = remember(colors, dark) {
        val base = if (dark) Dark else Light
        val surface = colors.panel
        fun wash(amount: Float) = lerp(surface, colors.primary, amount)
        base.copy(
            primary = colors.primary, surfaceTint = colors.primary, secondary = colors.accent,
            onSecondary = if (dark) Color.Black else Color.White,
            primaryContainer = wash(if (dark) .19f else .11f),
            onPrimaryContainer = lerp(colors.primary, base.onSurface, .28f),
            background = colors.backdrop, surface = surface, surfaceContainerLowest = surface,
            surfaceContainerLow = surface, surfaceContainer = wash(.035f), surfaceVariant = wash(.06f),
            secondaryContainer = wash(.09f), surfaceContainerHigh = wash(.085f),
            surfaceContainerHighest = wash(.14f), outlineVariant = wash(if (dark) .19f else .13f),
            inversePrimary = style.colors(!dark).primary,
        )
    }
    val p = remember(style, dark, lowPower) {
        (if (dark) DarkPalette else LightPalette).copy(
            style = style, lowPower = lowPower, radius = colors.radius, blue = colors.primary,
            accent = colors.accent, glass = colors.panel, separator = scheme.outlineVariant,
            fill = colors.primary.copy(alpha = if (dark) .13f else .07f),
            glassEdge = colors.primary.copy(alpha = if (dark) .26f else .15f),
        )
    }
    val shapes = remember(colors.radius) { appShapes(colors.radius) }
    CompositionLocalProvider(LocalPalette provides p) {
        MaterialTheme(colorScheme = scheme, shapes = shapes, typography = AppType, content = content)
    }
}

/** The current system palette. */
val palette: Palette @Composable get() = LocalPalette.current
