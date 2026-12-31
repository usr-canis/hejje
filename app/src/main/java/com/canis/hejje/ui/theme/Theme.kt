package com.canis.hejje.ui.theme

import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.canis.hejje.R
import com.canis.hejje.obd.FuelScale

/** The one accent colour. Everything orange in the app comes from here (and res/values/colors.xml for the icon). */
val Accent = Color(0xFFE8590C)
private val AccentDark = Color(0xFFFF7A33)

/** Colours beyond Material's roles. Dark mode uses slightly brighter route colours for contrast. */
@Immutable
class Palette(
    val isDark: Boolean,
    /** Fills, lines, indicators. */
    val accent: Color,
    /** Accent for small text on the background; darker (light mode) or lighter (dark mode) so it stays readable. */
    val accentText: Color,
    val onAccent: Color,
    /** Slow to fast. One perceptual ramp, not a red/green judgement. */
    val speedRamp: List<Color>,
    val mapBackground: Color,
    val routeCasing: Color,
    /** Hard braking: indigo, told apart from the orange of acceleration by hue for every kind of colour vision. */
    val brake: Color = Color(0xFF483A9A),
    /** Parts of a whole that go up, from least to most: speed and RPM bands. */
    val steps: List<Color>,
    /** Parts of a whole that are different things, such as kinds of road. */
    val kinds: List<Color>,
    /** Behind the night in a graph. */
    val night: Color,
    /** What comes after [kinds] where there are more things. */
    val more: List<Color>,
) {
    /** A colour for each of [n] different things, however many they are: past the last one the first come again, each time paler. */
    fun kinds(n: Int): List<Color> = (kinds + more).let { all ->
        List(n) { lerp(all[it % all.size], if (isDark) Color(0xFF3A342E) else Color(0xFFE4DDD5), 1f - 1f / (1f + it / all.size * .6f)) }
    }

    /** [n] colours along [steps]. */
    fun steps(n: Int): List<Color> = if (n == steps.size) steps else List(n) {
        val f = it.toFloat() / (n - 1).coerceAtLeast(1) * (steps.size - 1)
        val i = f.toInt().coerceAtMost(steps.size - 2)
        lerp(steps[i], steps[i + 1], f - i)
    }

    /** Colour for a speed in m/s on a fixed 0-120 km/h scale, so colours mean the same on every trip. */
    fun speedColor(speedMs: Float): Color {
        val f = (speedMs * 3.6f / 120f).coerceIn(0f, 1f) * (speedRamp.size - 1)
        val i = f.toInt().coerceAtMost(speedRamp.size - 2)
        return lerp(speedRamp[i], speedRamp[i + 1], f - i)
    }

    /**
     * Colour for fuel economy in distance per unit of fuel (km/L) on [scale]: green at its frugal
     * end and better, through yellow and orange, to red at its thirsty end and worse; grey where it
     * is not known.
     */
    fun fuelColor(kmPerUnit: Float, scale: FuelScale = FuelScale.FIXED): Color {
        if (kmPerUnit.isNaN()) return if (isDark) Color(0xFF7D838B) else Color(0xFF9AA0A8)
        val ramp = fuelRamp
        val f = ((scale.frugal - kmPerUnit) / (scale.frugal - scale.thirsty)).coerceIn(0f, 1f) * (ramp.size - 1)
        val i = f.toInt().coerceAtMost(ramp.size - 2)
        return lerp(ramp[i], ramp[i + 1], f - i)
    }

    /** The fuel colours from frugal (green) to thirsty (red), for the legend. */
    val fuelRamp: List<Color> get() =
        if (isDark) listOf(Color(0xFF4CC47A), Color(0xFFE9C44A), Color(0xFFF08A3C), Color(0xFFEF5A5A))
        else listOf(Color(0xFF2E9E5B), Color(0xFFD9A62B), Color(0xFFE2721F), Color(0xFFD03F3F))

    /** Shade of the accent for heatmaps and charts; [level] 0..1. */
    fun accentShade(level: Float): Color = lerp(accent.copy(alpha = if (isDark) 0.22f else 0.16f), accent, level.coerceIn(0f, 1f))
}

val LightPalette = Palette(
    isDark = false,
    accent = Accent,
    accentText = Color(0xFF9B3500),
    onAccent = Color(0xFF1C0A00),
    speedRamp = listOf(Color(0xFF3F3A9E), Color(0xFF8E3AA6), Color(0xFFD04476), Color(0xFFE8590C), Color(0xFFF2A413)),
    mapBackground = Color(0xFFF1EEEA),
    routeCasing = Color(0xFFFFFFFF),
    steps = listOf(Color(0xFFF4C89D), Color(0xFFF29E5B), Color(0xFFEA630C), Color(0xFFAB3D09), Color(0xFF5D2311)),
    kinds = listOf(Color(0xFFED6714), Color(0xFF1C1711), Color(0xFF2F7F80), Color(0xFFB9A98F)),
    night = Color(0xFF3C4F8A),
    more = listOf(Color(0xFF3C4F8A), Color(0xFFE0A92E), Color(0xFF8A2F1B), Color(0xFF86C5C4), Color(0xFF9A8FD0), Color(0xFF6F7F3E), Color(0xFFF4BE92), Color(0xFF7A5A48)),
)

val DarkPalette = Palette(
    isDark = true,
    accent = AccentDark,
    accentText = Color(0xFFFEA47C),
    onAccent = Color(0xFF2B0E00),
    speedRamp = listOf(Color(0xFF7C78FF), Color(0xFFC06BE0), Color(0xFFF0689B), Color(0xFFFF7A33), Color(0xFFFFC247)),
    mapBackground = Color(0xFF181B1E),
    routeCasing = Color(0xFF0E1012),
    brake = Color(0xFFAAA7F4),
    steps = listOf(Color(0xFF5B301C), Color(0xFF93421D), Color(0xFFDB5D0F), Color(0xFFF4A25C), Color(0xFFF9DCB6)),
    kinds = listOf(Color(0xFFFC7F41), Color(0xFFEFEAE6), Color(0xFF5FB0B0), Color(0xFF6B6053)),
    night = Color(0xFF6E8AD6),
    more = listOf(Color(0xFF6E8AD6), Color(0xFFE9C44A), Color(0xFFB4482E), Color(0xFF2F7F80), Color(0xFFB3A7EE), Color(0xFFA3B568), Color(0xFFF7C9A4), Color(0xFF9C7763)),
)

val LocalPalette = staticCompositionLocalOf { LightPalette }
val LocalReduceMotion = staticCompositionLocalOf { false }

private val LightColors = lightColorScheme(
    primary = Color(0xFFED6714),
    onPrimary = Color(0xFF1D0902),
    primaryContainer = Color(0xFFFFC994),
    onPrimaryContainer = Color(0xFF431800),
    secondary = Color(0xFF574E43),
    onSecondary = Color(0xFFFCFAF7),
    secondaryContainer = Color(0xFFBCE8E7),
    onSecondaryContainer = Color(0xFF003030),
    tertiary = Color(0xFF3A2C01),
    onTertiary = Color(0xFFFADB90),
    tertiaryContainer = Color(0xFFFADB90),
    onTertiaryContainer = Color(0xFF3A2C01),
    background = Color(0xFFFCFAF7),
    onBackground = Color(0xFF1C1711),
    surface = Color(0xFFFCFAF7),
    onSurface = Color(0xFF1C1711),
    surfaceVariant = Color(0xFFEAE3DB),
    onSurfaceVariant = Color(0xFF574E43),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF4EFEA),
    surfaceContainer = Color(0xFFEFE9E2),
    surfaceContainerHigh = Color(0xFFEAE3DB),
    surfaceContainerHighest = Color(0xFFDFD6CB),
    outline = Color(0xFF7D7368),
    outlineVariant = Color(0xFFCFCAC2),
    error = Color(0xFFB3261E),
    inverseSurface = Color(0xFF1C1711),
    inverseOnSurface = Color(0xFFFCFAF7),
    inversePrimary = Color(0xFFFC7F41),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFC7F41),
    onPrimary = Color(0xFF1D0902),
    primaryContainer = Color(0xFF5F2807),
    onPrimaryContainer = Color(0xFFFFE5D8),
    secondary = Color(0xFFBCB2AA),
    onSecondary = Color(0xFF100E0C),
    secondaryContainer = Color(0xFF173F3F),
    onSecondaryContainer = Color(0xFFC7EDED),
    tertiary = Color(0xFFFBE6B3),
    onTertiary = Color(0xFF514013),
    tertiaryContainer = Color(0xFF514013),
    onTertiaryContainer = Color(0xFFFBE6B3),
    background = Color(0xFF100E0C),
    onBackground = Color(0xFFEFEAE6),
    surface = Color(0xFF100E0C),
    onSurface = Color(0xFFEFEAE6),
    surfaceVariant = Color(0xFF2A241F),
    onSurfaceVariant = Color(0xFFBCB2AA),
    surfaceContainerLowest = Color(0xFF0B0908),
    surfaceContainerLow = Color(0xFF1D1915),
    surfaceContainer = Color(0xFF24201B),
    surfaceContainerHigh = Color(0xFF2A241F),
    surfaceContainerHighest = Color(0xFF3C342D),
    outline = Color(0xFF8D837A),
    outlineVariant = Color(0xFF48413B),
    error = Color(0xFFF2B8B5),
    inverseSurface = Color(0xFFEFEAE6),
    inverseOnSurface = Color(0xFF100E0C),
    inversePrimary = Color(0xFF9B3500),
)

/** Words are set in Inter, titles and figures in its display cut. Letters it does not have, such as Kannada, come from the phone. */
val TextFont = FontFamily(Font(R.font.inter_regular, FontWeight.Normal), Font(R.font.inter_medium, FontWeight.Medium), Font(R.font.inter_semibold, FontWeight.SemiBold))
val DisplayFont = FontFamily(Font(R.font.display_semibold, FontWeight.SemiBold), Font(R.font.display_extrabold, FontWeight.ExtraBold))

/** Tabular figures keep numbers from jumping. */
private fun style(size: Int, weight: FontWeight, line: Int, font: FontFamily = TextFont, tight: Float = 0f) = TextStyle(
    fontFamily = font, fontSize = size.sp, fontWeight = weight, lineHeight = line.sp, fontFeatureSettings = "tnum", letterSpacing = tight.em,
)

/** A figure in a tile: big, and tight enough for three beside each other. */
val FigureStyle = style(22, FontWeight.ExtraBold, 27, DisplayFont, -.02f)

private val HejjeTypography = Typography().let { base ->
    val display = style(40, FontWeight.ExtraBold, 44, DisplayFont, -.03f)
    val name = style(28, FontWeight.ExtraBold, 32, DisplayFont, -.025f)
    val title = style(20, FontWeight.SemiBold, 26, DisplayFont, -.01f)
    val section = style(18, FontWeight.SemiBold, 24, DisplayFont, -.01f)
    val body = style(16, FontWeight.Normal, 23)
    val small = style(14, FontWeight.Normal, 20)
    val label = style(13, FontWeight.Medium, 17)
    base.copy(
        displayLarge = display, displayMedium = display, displaySmall = display,
        headlineLarge = display, headlineMedium = name, headlineSmall = title,
        titleLarge = title, titleMedium = section, titleSmall = style(15, FontWeight.SemiBold, 21),
        bodyLarge = body, bodyMedium = small, bodySmall = label.copy(fontWeight = FontWeight.Normal),
        labelLarge = small.copy(fontWeight = FontWeight.SemiBold), labelMedium = label, labelSmall = label.copy(fontSize = 12.sp, lineHeight = 16.sp),
    )
}

/** Fields and menus are a little round, cards more, sheets most. */
private val HejjeShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp), small = RoundedCornerShape(14.dp), medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(22.dp), extraLarge = RoundedCornerShape(32.dp),
)

/**
 * @param themeSetting 0 = follow the system, 1 = light, 2 = dark. No Material You dynamic colour.
 */
@Composable
fun HejjeTheme(themeSetting: Int = 0, content: @Composable () -> Unit) {
    val dark = when (themeSetting) {
        1 -> false
        2 -> true
        else -> isSystemInDarkTheme()
    }
    val context = LocalContext.current
    // Honour the system "Remove animations" setting.
    val reduceMotion = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    CompositionLocalProvider(LocalPalette provides if (dark) DarkPalette else LightPalette, LocalReduceMotion provides reduceMotion) {
        MaterialTheme(colorScheme = if (dark) DarkColors else LightColors, typography = HejjeTypography, shapes = HejjeShapes, content = content)
    }
}
