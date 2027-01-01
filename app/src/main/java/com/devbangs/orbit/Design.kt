package com.devbangs.orbit

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.runtime.State
import androidx.compose.runtime.rememberUpdatedState
import android.provider.Settings
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.sin

/** Locked Void / Bone / Signal tokens plus the shared spacing, radius, type and motion grammar. */
internal object OrbitTokens {
    val Void = OrbitVoid
    val Bone = OrbitBone
    val Signal = OrbitSignal
    val SignalDark = OrbitSignalDark
    val Clay = OrbitClay
    val Heart = OrbitHeartRed
}

internal object OrbitSpace {
    val xxs = 4.dp
    val xs = 8.dp
    val sm = 12.dp
    val md = 16.dp
    val lg = 20.dp
    val xl = 24.dp
    val xxl = 32.dp
    val gutter = 20.dp
    val touch = 48.dp
}

internal object OrbitRadius {
    val compact = 8.dp
    val input = 12.dp
    val sheet = 18.dp
    val pill = 999.dp
}

internal object OrbitType {
    val countdown = 96.sp
    /** A number that is the point of the screen. */
    val count = 44.sp
    val display = 28.sp
    val title = 22.sp
    val section = 18.sp
    /** People, and rows in a list. */
    val name = 16.sp
    val body = 15.sp
    val label = 13.sp
    val meta = 12.sp
    /** Counts in badges and on tiles. Nothing is smaller. */
    val micro = 11.sp
    val tabular = TextStyle(fontFeatureSettings = "tnum")
}

internal object OrbitMotion {
    const val MICRO_MS = 120
    const val COMPONENT_MS = 180
    const val ROUTE_MS = 260
    const val MEDIA_MS = 320
    const val PRESS_SCALE = 0.98f
    val easeOut: Easing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
    val easeIn: Easing = CubicBezierEasing(0.4f, 0f, 1f, 1f)
    val standard: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    fun micro() = tween<Float>(MICRO_MS, easing = standard)
    fun component() = tween<Float>(COMPONENT_MS, easing = easeOut)
    fun route() = tween<Float>(ROUTE_MS, easing = easeOut)
}

/** Frozen navigation. Labels, order and destinations stay exactly as implemented. */
internal object OrbitNav {
    val bottomTabs = listOf("Home", "Friends", "Create", "Inbox", "You")
    val homeFilters = listOf("Your Orbit", "Nearby", "Discover")
    const val BAR_CONTENT_DP = 58
    const val ICON_DP = 26
    const val LABEL_SP = 12
    /** The line a name stands on. It never grows, or it would push the name out of the bar. */
    const val LABEL_LINE_DP = 21
    /** The letters grow with the phone's own text size, up to here. */
    const val LABEL_LARGEST = 1.2f
    const val ICON_LABEL_GAP_DP = 3
    const val CREATE_RING_DP = 43
    const val CREATE_RING_STROKE_DP = 2
    const val CREATE_RING_GAP_DP = 3
    const val CREATE_DISC_DP = 33
    const val CREATE_PLUS_DP = 16
    const val CREATE_PLUS_STROKE_DP = 2.4f
    const val CREATE_SATELLITE_DEG = -38f
    const val CREATE_SATELLITE_HALO_DP = 4.5f
    const val CREATE_SATELLITE_DOT_DP = 3f
    const val CREATE_CANVAS_DP = 52
    /** Light-mode Void badge matches the dark-mode Create footprint. */
    const val CREATE_LIGHT_BADGE_DP = CREATE_RING_DP
    /** Signal ring sits inside the Void badge at 82% of the badge radius. */
    const val CREATE_LIGHT_RING_RADIUS_RATIO = 0.82f
    const val VISIBLE_LABELS = true
    const val CREATE_VISIBLE_LABEL = false
    const val CREATE_CONTENT_DESCRIPTION = "Create"
}

/**
 * Create-button colours. Dark mode keeps the Orbit Ring; light mode uses the
 * Void Badge + Signal Ring so the control stays high-contrast on Bone bars.
 */
internal data class OrbitCreateButtonSpec(
    val dark: Boolean,
    val badge: Color?,
    val ring: Color,
    val disc: Color?,
    val plus: Color,
    val satellite: Color,
    val halo: Color,
)

internal fun orbitCreateButtonSpec(dark: Boolean): OrbitCreateButtonSpec =
    if (dark) {
        OrbitCreateButtonSpec(
            dark = true,
            badge = null,
            ring = OrbitSignal,
            disc = OrbitBone,
            plus = OrbitVoid,
            satellite = OrbitSignal,
            halo = OrbitVoid,
        )
    } else {
        OrbitCreateButtonSpec(
            dark = false,
            badge = OrbitVoid,
            ring = OrbitSignal,
            disc = null,
            plus = OrbitBone,
            satellite = OrbitSignal,
            halo = OrbitVoid,
        )
    }

/** Light-mode Signal ring radius, inset inside the Void badge. */
internal fun orbitCreateLightRingRadius(badgeDiameter: Float): Float =
    (badgeDiameter / 2f) * OrbitNav.CREATE_LIGHT_RING_RADIUS_RATIO

/** Liked posts use Heart Red; unliked posts stay Bone. */
internal fun orbitLikeIconTint(liked: Boolean): Color = if (liked) OrbitHeartRed else OrbitBone

/** Saved posts use Signal; unsaved posts stay Bone. */
internal fun orbitSaveIconTint(saved: Boolean): Color = if (saved) OrbitSignal else OrbitBone

/**
 * Satellite sits on the Create ring at [OrbitNav.CREATE_SATELLITE_DEG] from 3 o'clock.
 * Screen y grows downward, so a negative angle lands in the top-right.
 */
internal fun orbitCreateSatelliteOffset(
    ringRadiusPx: Float,
    angleDeg: Float = OrbitNav.CREATE_SATELLITE_DEG
): Pair<Float, Float> {
    val rad = Math.toRadians(angleDeg.toDouble())
    return (cos(rad) * ringRadiusPx).toFloat() to (sin(rad) * ringRadiusPx).toFloat()
}

/** Signal scrubber stays hidden during clean playback, and returns for pause, drag, or a stall. */
internal fun seekBarVisible(playing: Boolean, dragging: Boolean, stalled: Boolean): Boolean =
    dragging || !playing || stalled

/** Tabular clock used while scrubbing, matching `00:15 / 00:27`. */
internal fun formatScrubTime(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val hours = total / 3600
    val minutes = (total % 3600) / 60
    val seconds = total % 60
    return if (hours > 0) "%02d:%02d:%02d".format(hours, minutes, seconds)
    else "%02d:%02d".format(minutes, seconds)
}

internal enum class ScreenPhase { Loading, Empty, Ready, Error, Offline, PermissionDenied }

internal enum class SafetyAction { Report, Block, Mute }

@Composable
internal fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember {
        val scale = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        scale == 0f
    } || Comfort.ReduceMotion.on
}

/** A value that loops for ever, or stands still at [rest] for people who asked for less movement. */
@Composable
internal fun rememberLoop(from: Float, to: Float, ms: Int, back: Boolean = false, rest: Float = to, label: String): State<Float> {
    if (rememberReducedMotion()) return rememberUpdatedState(rest)
    return rememberInfiniteTransition(label).animateFloat(
        from, to, infiniteRepeatable(tween(ms, easing = LinearEasing), if (back) RepeatMode.Reverse else RepeatMode.Restart), label
    )
}
