package com.devbangs.orbit

import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver

/** Dark background; text and icons on Bone and on Signal. */
val OrbitVoid = Color(0xFF0B0B0C)
/** Day background; text and icons on Void. */
val OrbitBone = Color(0xFFF2EFE9)
/** The one accent: the main button, what is chosen or on, what is new, what is live, and progress. */
val OrbitSignal = Color(0xFFD9FF3D)
/** Signal text or icon on Bone, where bright Signal would fail contrast. */
val OrbitSignalDark = Color(0xFF7A9A00)
/** Destructive and error text only. */
val OrbitClay = Color(0xFFE4572E)
/** Liked feed and post hearts. */
val OrbitHeartRed = Color(0xFFFF2D55)

/**
 * Orbit is Void / Bone / Signal. Dark Void is the hero mode; Day Bone is the calm counterpart.
 * Neutrals carry structure. Signal is the one accent, never decoration. There is no neutral accent beside it: a white
 * or black button is how the app came to look like several. The rules are in README.md, under Design rules.
 *
 * The feed and camera stay Void in both themes, so video is judged on Void. Every other screen
 * follows Light / Dark / System.
 */
@Immutable
internal class OrbitColors(
    val isDark: Boolean,
    /** Screen background. */
    val bg: Color,
    /** Dialogs, sheets and cards. */
    val panel: Color,
    /** Thumbnails, fields and other quiet surfaces. */
    val tile: Color,
    /** Things that stand off the page: cards and buttons on a profile. The page's own colour, a step nearer the light. */
    val raised: Color,
    /** Main text and icons. */
    val ink: Color,
    /** Secondary text. */
    val muted: Color,
    /** Hairlines and outlines. */
    val line: Color,
    /** The one accent, as a shape with something on it: the main button, a count, a switch that is on, LIVE. */
    val signal: Color,
    /** Text and icons on [signal]. */
    val onSignal: Color,
    /** The one accent where nothing lies on it: a dot, an edge, a line, a word. Signal at night, deep enough to be seen by day. */
    val signalText: Color,
    /** Error and destructive text. */
    val clay: Color,
)

internal val OrbitDarkColors = OrbitColors(
    isDark = true,
    bg = OrbitVoid,
    panel = OrbitVoid,
    tile = OrbitVoid,
    raised = OrbitBone.copy(alpha = 0.10f).compositeOver(OrbitVoid),
    ink = OrbitBone,
    muted = OrbitBone.copy(alpha = 0.60f),
    line = OrbitBone.copy(alpha = 0.14f),
    signal = OrbitSignal,
    onSignal = OrbitVoid,
    signalText = OrbitSignal,
    clay = OrbitClay,
)

internal val OrbitLightColors = OrbitColors(
    isDark = false,
    bg = OrbitBone,
    panel = OrbitBone,
    tile = OrbitBone,
    raised = Color.White.copy(alpha = 0.62f).compositeOver(OrbitBone),
    ink = OrbitVoid,
    muted = OrbitVoid.copy(alpha = OrbitAlpha.mutedLight),
    line = OrbitVoid.copy(alpha = 0.12f),
    signal = OrbitSignal,
    onSignal = OrbitVoid,
    // Both are too pale to read as words on Bone (2.8 and 3.2 to 1). Laid over Void they keep their colour and pass 4.5.
    signalText = OrbitSignalDark.copy(alpha = 0.70f).compositeOver(OrbitVoid),
    clay = OrbitClay.copy(alpha = 0.78f).compositeOver(OrbitVoid),
)

internal val LocalOrbitColors = staticCompositionLocalOf { OrbitDarkColors }

/** Read the current colours: `OrbitTheme.colors.ink`. */
internal object OrbitTheme {
    val colors: OrbitColors
        @Composable @ReadOnlyComposable get() = LocalOrbitColors.current
}

/** What the person chose in Settings. */
enum class ThemeMode(val label: String) {
    System("System"), Light("Light"), Dark("Dark");

    companion object {
        private const val KEY = "theme_mode"
        fun load(context: Context): ThemeMode {
            val saved = context.getSharedPreferences("orbit", Context.MODE_PRIVATE).getString(KEY, null)
            return entries.firstOrNull { it.name == saved } ?: System
        }
        fun save(context: Context, mode: ThemeMode) {
            context.getSharedPreferences("orbit", Context.MODE_PRIVATE).edit().putString(KEY, mode.name).apply()
        }
    }
}

@Composable
internal fun resolveDark(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.System -> isSystemInDarkTheme()
    ThemeMode.Light -> false
    ThemeMode.Dark -> true
}

@Composable
internal fun OrbitTheme(dark: Boolean, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalOrbitColors provides (if (dark) OrbitDarkColors else OrbitLightColors), content = content)
}

/** Material components (dialogs, buttons, fields) pick up Orbit's colours instead of Material's purple defaults. */
internal fun orbitColorScheme(c: OrbitColors): ColorScheme {
    val base = if (c.isDark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = c.signal, onPrimary = c.onSignal,
        secondary = c.signal, onSecondary = c.onSignal,
        background = c.bg, onBackground = c.ink,
        surface = c.bg, onSurface = c.ink,
        surfaceVariant = c.tile, onSurfaceVariant = c.muted,
        surfaceContainer = c.panel, surfaceContainerHigh = c.panel, surfaceContainerHighest = c.tile,
        outline = c.line, outlineVariant = c.line,
        error = c.clay, onError = c.bg,
    )
}
