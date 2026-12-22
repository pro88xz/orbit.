package com.orbit.social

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

/**
 * Orbit is black and white, with rings. The dark theme is the stage (pure black, white ink). The light
 * theme keeps the same identity: a cool paper tone that matches the blue-black of the app icon, with that
 * same ink (#101116) as text and as the highlight colour. Never plain #FFFFFF, never a third brand colour.
 *
 * The feed itself is always black in both themes, so video is judged on black. Only the screens around it
 * (profile, orbit, inbox, search, settings, comments, create) follow the theme.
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
    /** Main text and icons. */
    val ink: Color,
    /** Secondary text. */
    val muted: Color,
    /** Hairlines and outlines. */
    val line: Color,
    /** The one highlight colour: primary buttons, selected tab, rings, your own dot. */
    val accent: Color,
    /** Text and icons on top of [accent]. */
    val onAccent: Color,
)

internal val OrbitDarkColors = OrbitColors(
    isDark = true,
    bg = Color(0xFF000000),
    panel = Color(0xFF16171C),
    tile = Color(0xFF1B1C22),
    ink = Color(0xFFFFFFFF),
    muted = Color(0xFF9A9CA6),
    line = Color(0xFF48484A),
    accent = Color(0xFFFFFFFF),
    onAccent = Color(0xFF000000),
)

internal val OrbitLightColors = OrbitColors(
    isDark = false,
    bg = Color(0xFFF2F3F7),
    panel = Color(0xFFE7E9F0),
    tile = Color(0xFFE3E5EC),
    ink = Color(0xFF101116),
    muted = Color(0xFF5C5F6B),
    line = Color(0xFFC8CBD6),
    accent = Color(0xFF101116),
    onAccent = Color(0xFFF2F3F7),
)

internal val LocalOrbitColors = staticCompositionLocalOf { OrbitDarkColors }

/** Read the current colours: `OrbitTheme.colors.ink`. */
internal object OrbitTheme {
    val colors: OrbitColors
        @Composable @ReadOnlyComposable get() = LocalOrbitColors.current
}

/** What the person chose in Settings. */
internal enum class ThemeMode(val label: String) {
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

/**
 * Stays fixed for places that are always dark (the launch screen, onboarding, anything drawn over video).
 * Kept as tokens so those places read as deliberate rather than forgotten.
 */
internal val OrbitAccent = Color.White
internal val OrbitOnAccent = Color.Black

/** Material components (dialogs, buttons, fields) pick up Orbit's colours instead of Material's purple defaults. */
internal fun orbitColorScheme(c: OrbitColors): ColorScheme {
    val base = if (c.isDark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = c.accent, onPrimary = c.onAccent,
        secondary = c.accent, onSecondary = c.onAccent,
        background = c.bg, onBackground = c.ink,
        surface = c.bg, onSurface = c.ink,
        surfaceVariant = c.tile, onSurfaceVariant = c.muted,
        surfaceContainer = c.panel, surfaceContainerHigh = c.panel, surfaceContainerHighest = c.tile,
        outline = c.line, outlineVariant = c.line,
    )
}
