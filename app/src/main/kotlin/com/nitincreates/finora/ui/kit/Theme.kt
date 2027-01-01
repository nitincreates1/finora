package com.nitincreates.finora.ui.kit

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.nitincreates.finora.R
import com.nitincreates.finora.data.Accent
import com.nitincreates.finora.data.ThemeMode

@Immutable
data class Palette(
    val dark: Boolean, val bg: Color, val surface: Color, val raised: Color, val line: Color,
    val ink: Color, val muted: Color, val accent: Color, val onAccent: Color,
    val income: Color, val expense: Color, val warn: Color, val info: Color,
    /** Deep ground for the one number that leads a screen, and [spark], the line drawn on it. */
    val hero: Color, val spark: Color, val heroDown: Color,
)

// Midnight with a blue cast instead of black; emerald and marigold carry the brand.
private val DarkBase = Palette(
    true, bg = Color(0xFF0D1420), surface = Color(0xFF151E2D), raised = Color(0xFF202B3D), line = Color(0xFF2E3B50),
    ink = Color(0xFFF2F5FA), muted = Color(0xFFA3B1C6), accent = Color(0xFF41DCA4), onAccent = Color(0xFF05271C),
    income = Color(0xFF41DCA4), expense = Color(0xFFFF9080), warn = Color(0xFFF6C358), info = Color(0xFF86B6FF),
    hero = Color(0xFF0B5B45), spark = Color(0xFFFFCB5C), heroDown = Color(0xFFFFC2B5),
)
private val LightBase = Palette(
    false, bg = Color(0xFFFFFFFF), surface = Color(0xFFF3F6F9), raised = Color(0xFFE6ECF2), line = Color(0xFFD3DCE6),
    ink = Color(0xFF0F1B2D), muted = Color(0xFF526075), accent = Color(0xFF0A7050), onAccent = Color(0xFFFFFFFF),
    income = Color(0xFF0A7050), expense = Color(0xFFB93A2A), warn = Color(0xFF835300), info = Color(0xFF1C5BC0),
    hero = Color(0xFF0B5B45), spark = Color(0xFFFFCB5C), heroDown = Color(0xFFFFC2B5),
)

fun palette(dark: Boolean, a: Accent): Palette = (if (dark) DarkBase else LightBase).let { p ->
    when (a) {
        Accent.EMERALD -> p
        Accent.COBALT -> (if (dark) p.copy(accent = Color(0xFF8FB8FF), onAccent = Color(0xFF071C3D)) else p.copy(accent = Color(0xFF1D53B4))).copy(hero = Color(0xFF1C3F8C))
        Accent.AMBER -> (if (dark) p.copy(accent = Color(0xFFF6C358), onAccent = Color(0xFF2A1C00)) else p.copy(accent = Color(0xFF805000))).copy(hero = Color(0xFF7A4708), spark = Color(0xFF9FF0CF), heroDown = Color(0xFFFFD0C6))
        Accent.ROSE -> (if (dark) p.copy(accent = Color(0xFFFF9FBA), onAccent = Color(0xFF3D0A1C)) else p.copy(accent = Color(0xFFA82851))).copy(hero = Color(0xFF8C2449), spark = Color(0xFFFFD27A), heroDown = Color(0xFFFFD0C6))
    }
}

/** Category colours. Used for marks and icon badges, never as text colours. */
val Hues = listOf(0xFF1FAF83, 0xFFF2705A, 0xFF3F82F2, 0xFFE0A020, 0xFF7D6BF0, 0xFFD85FA6, 0xFF1FA6C0, 0xFFD64B4B, 0xFF7FA52E, 0xFF72839A).map { Color(it) }
/** The same ten hues, deep enough to carry white text. */
val Notes = listOf(0xFF0F6249, 0xFFA83F2E, 0xFF2350A8, 0xFF8A5A00, 0xFF4B3DAE, 0xFF96327A, 0xFF0D6479, 0xFF9C2B35, 0xFF4C6A12, 0xFF3F4F66).map { Color(it) }
fun note(i: Int) = Notes[Math.floorMod(i, Notes.size)]
fun hue(i: Int) = Hues[Math.floorMod(i, Hues.size)]

@OptIn(ExperimentalTextApi::class)
private fun manrope(w: Int) = Font(R.font.manrope, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
val Manrope = FontFamily(manrope(400), manrope(500), manrope(600), manrope(700), manrope(800))
private fun t(size: Int, w: Int, lh: Int, track: Float = 0f) = TextStyle(fontFamily = Manrope, fontWeight = FontWeight(w), fontSize = size.sp, lineHeight = lh.sp, letterSpacing = track.em, fontFeatureSettings = "tnum")

private val Type = Typography(
    displayLarge = t(46, 700, 52, -0.03f), displayMedium = t(36, 700, 42, -0.025f), displaySmall = t(28, 700, 34, -0.02f),
    headlineLarge = t(28, 700, 34, -0.02f), headlineMedium = t(24, 700, 30, -0.015f), headlineSmall = t(20, 700, 26, -0.01f),
    titleLarge = t(20, 700, 26, -0.01f), titleMedium = t(16, 600, 22), titleSmall = t(14, 600, 20),
    bodyLarge = t(16, 500, 24), bodyMedium = t(14, 500, 21), bodySmall = t(13, 500, 18),
    labelLarge = t(15, 700, 20), labelMedium = t(13, 600, 18), labelSmall = t(12, 600, 16),
)

val LocalPalette = staticCompositionLocalOf { DarkBase }

@Composable
fun FinoraTheme(mode: ThemeMode = ThemeMode.SYSTEM, accent: Accent = Accent.EMERALD, content: @Composable () -> Unit) {
    val dark = when (mode) { ThemeMode.SYSTEM -> isSystemInDarkTheme(); ThemeMode.DARK -> true; ThemeMode.LIGHT -> false }
    val p = palette(dark, accent)
    val s = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = p.accent, onPrimary = p.onAccent, primaryContainer = p.raised, onPrimaryContainer = p.ink, secondary = p.accent, onSecondary = p.onAccent, secondaryContainer = p.raised, onSecondaryContainer = p.ink, tertiary = p.info,
        background = p.bg, onBackground = p.ink, surface = p.bg, onSurface = p.ink, surfaceVariant = p.raised, onSurfaceVariant = p.muted, surfaceTint = Color.Transparent,
        surfaceContainerLowest = p.bg, surfaceContainerLow = p.surface, surfaceContainer = p.surface, surfaceContainerHigh = p.surface, surfaceContainerHighest = p.raised,
        outline = p.line, outlineVariant = p.line, error = p.expense, onError = if (dark) Color(0xFF3A0B03) else Color.White, inverseSurface = if (dark) p.raised else Color(0xFF17233A), inverseOnSurface = Color(0xFFF2F5FA), inversePrimary = Color(0xFF6FE3B8),
    )
    CompositionLocalProvider(LocalPalette provides p) {
        SystemIcons(dark)
        MaterialTheme(s, typography = Type, shapes = Shapes(RoundedCornerShape(8.dp), RoundedCornerShape(12.dp), RoundedCornerShape(16.dp), RoundedCornerShape(20.dp), RoundedCornerShape(28.dp)), content = content)
    }
}

object F {
    val c: Palette @Composable @ReadOnlyComposable get() = LocalPalette.current
    val t: Typography @Composable @ReadOnlyComposable get() = MaterialTheme.typography
}
