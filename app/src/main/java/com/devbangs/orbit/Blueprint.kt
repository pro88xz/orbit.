package com.devbangs.orbit

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * The Orbit blueprint, in code. docs/BLUEPRINT.md explains every number here and BlueprintTest fails when a screen
 * stops following it. Sizes sit on a 4 dp grid. If a design needs a number that isn't here, change the blueprint first.
 */

/** See-through steps. [wash] to [soft] are ink on the page. The rest are Void laid over a picture. */
internal object OrbitAlpha {
    /** Hover, skeletons and the faintest surface. */
    const val wash = 0.06f
    /** Quiet buttons and fields. */
    const val fill = 0.10f
    /** Hairlines. */
    const val line = 0.14f
    /** Outlines of things you can press, and handles. */
    const val edge = 0.24f
    /** Switched off, and hints inside fields. */
    const val off = 0.40f
    /** Secondary words on dark. Light needs a little more to read as easily. */
    const val muted = 0.60f
    const val mutedLight = 0.62f
    /** Main words over a video. */
    const val soft = 0.80f

    /** Shade at the top of a picture. */
    const val shade = 0.24f
    /** Behind an icon. The least that keeps a Bone icon at 3:1 on a pure white video. */
    const val control = 0.55f
    /** Behind words. Bone reads at 7:1 on a pure white video. */
    const val panel = 0.72f
    const val cover = 0.88f
}

/** Words come in these eight roles and four weights. The line height is part of the role, so rows always line up. */
internal object OrbitText {
    private fun role(size: Int, line: Int, weight: FontWeight, tracking: Float = 0f) =
        TextStyle(fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = tracking.sp)

    val display = role(28, 32, FontWeight.Bold, -0.5f)
    val title = role(22, 28, FontWeight.Bold, -0.3f)
    val section = role(18, 24, FontWeight.Bold, -0.2f)
    val name = role(16, 20, FontWeight.SemiBold)
    val body = role(15, 20, FontWeight.Normal)
    val label = role(13, 16, FontWeight.SemiBold)
    val meta = role(12, 16, FontWeight.Medium)
    /** Counts inside badges and on tiles only. */
    val micro = role(11, 16, FontWeight.SemiBold)
    /** The one number a launch is about. One on a screen, and only there. */
    val reach = role(80, 80, FontWeight.Bold, -4f)
    /** The number on a poster in Promote. */
    val poster = role(56, 56, FontWeight.Bold, -2.5f)
    /** The countdown before a recording or a live. */
    val countdown = role(96, 100, FontWeight.Bold, -2f)
}

/** The three sizes a button comes in. What takes the tap is always at least [OrbitSpace.touch] tall. */
internal enum class ButtonSize(val height: Dp, val side: Dp, val icon: Dp, val gap: Dp, val text: TextStyle) {
    /** In a row of a list, or over a video. */
    Small(36.dp, 16.dp, 16.dp, 4.dp, OrbitText.label),
    /** Side by side on a profile, a panel or a sheet. */
    Medium(44.dp, 20.dp, 20.dp, 8.dp, OrbitText.body.copy(fontWeight = FontWeight.SemiBold)),
    /** The one thing a screen is asking for. */
    Large(52.dp, 24.dp, 20.dp, 8.dp, OrbitText.name.copy(fontWeight = FontWeight.Bold)),
}

/** What a button is for. The colour follows from this and nobody picks it by hand. */
internal enum class ButtonRole {
    /**
     * The main thing to do, whatever it is: post, follow, send, save, next, try again. Never two beside each other.
     * There is no white or black one. There was, and the same step was lime on one screen, white on the next and black by day.
     */
    Signal,
    /** Something else you can do. */
    Quiet,
    /** Already done, or the lesser of two. */
    Outline,
    /** Can't be undone. */
    Danger,
    /** Words alone, for the way out. */
    Plain,
    /** Words only, in Clay. For taking something away, in a list with other choices. */
    Remove,
}

/** [lift] gives it a soft shadow. Only light needs one: on Bone a pale shape has nothing else to show where it ends. */
internal data class ButtonPaint(val fill: Color, val ink: Color, val edge: Color, val lift: Boolean = false)

/** The only place that decides a button's colours. Every pair here is measured in BlueprintTest. */
internal fun buttonPaint(role: ButtonRole, c: OrbitColors): ButtonPaint = when (role) {
    // Signal on Bone is 1.0 to 1, so by itself the shape would melt into the page. The shadow draws its edge.
    ButtonRole.Signal -> ButtonPaint(OrbitSignal, OrbitVoid, Color.Transparent, lift = !c.isDark)
    ButtonRole.Quiet -> ButtonPaint(c.ink.copy(alpha = OrbitAlpha.fill), c.ink, Color.Transparent)
    ButtonRole.Outline -> ButtonPaint(Color.Transparent, c.ink, c.ink.copy(alpha = OrbitAlpha.edge))
    ButtonRole.Danger -> ButtonPaint(OrbitClay, OrbitVoid, Color.Transparent)
    ButtonRole.Plain -> ButtonPaint(Color.Transparent, c.ink, Color.Transparent)
    ButtonRole.Remove -> ButtonPaint(Color.Transparent, c.clay, Color.Transparent)
}

/**
 * One of several: a chip, a card, a tool. The chosen one has a lime edge and a breath of lime. It is never filled,
 * because a filled lime shape is a button that does something, and a white or black one is nothing in Orbit.
 */
internal fun choicePaint(on: Boolean, c: OrbitColors): ButtonPaint =
    if (on) ButtonPaint(c.signalText.copy(alpha = OrbitAlpha.line), c.ink, c.signalText)
    else ButtonPaint(c.ink.copy(alpha = OrbitAlpha.fill), c.ink, Color.Transparent)

/** The same for a tool that lies on a video or the camera, where the page behind it can have any colour. */
internal fun toolPaint(on: Boolean): ButtonPaint =
    ButtonPaint(OrbitVoid.copy(alpha = OrbitAlpha.control), if (on) OrbitSignal else OrbitBone, if (on) OrbitSignal else OrbitBone.copy(alpha = OrbitAlpha.line))

/** Round photos of people come in these sizes. */
internal object OrbitPhoto {
    /** An answer to a comment. With its gap it still takes a tap of 44. */
    val inline = 28.dp
    /** Top bars and replies. */
    val small = 36.dp
    /** Lists. */
    val row = 44.dp
    /** Conversations. */
    val large = 56.dp
    /** A profile. */
    val profile = 96.dp
}

/** Icons come in these sizes. The feed's column is larger because it sits on a moving picture. */
internal object OrbitIcon {
    val small = 16.dp
    val button = 20.dp
    val bar = 24.dp
    val feed = 32.dp
}

/** Fixed sizes of the parts that make up a screen. */
internal object OrbitFrame {
    val topBar = 56.dp
    /** The wordmark where it stands alone. Half the bar. */
    val wordmark = 28.dp
    val tab = 48.dp
    /** The satellite under the tab you are on. */
    val tabMark = 4.dp
    val field = 48.dp
    /** The menu under the word at the top of Home is never narrower. */
    val menuMin = 160.dp
    val sheetHandleWidth = 36.dp
    val sheetHandleHeight = 4.dp
    /** Past these widths a line of words or a button only gets harder to use, so wide screens stop here. */
    val sheetMax = 640.dp
    val columnMax = 560.dp
    val buttonMax = 400.dp
    val railNarrow = 80.dp
    val railWide = 220.dp
    /** Space kept free over a video for the column of actions. */
    val feedActions = 72.dp
    /** Each action in that column: an icon of 28 over a line of 16, in a box that is easy to hit. */
    val feedAction = 56.dp
    /** Two to one, as the picture is cropped when it is chosen. It is about the shape of the sky over a profile. */
    const val coverRatio = 2f
    /** An upright video is never drawn wider than this share of its height. */
    const val upright = 9f / 16f
    val gridGap = 4.dp
    /** A video in a grid. The lead video of a block is two of these each way. */
    const val tile = 4f / 5f
}

/**
 * The map in Promote. The video is in the middle and each dot is one person. Distances are in halves of the video: the
 * nearer band is the maker's country and the outer one everywhere else.
 */
internal object OrbitMap {
    /** How far the ring is out when only the country is reached, everywhere, and when the country isn't known. */
    const val COUNTRY = 3.2f
    const val EVERYWHERE = 6f
    const val ALONE = 4.4f
    /** Past this many, a dot stands for more than one person and the page says how many. */
    const val DOTS = 300
    val least = 200.dp
    val most = 380.dp
    /** One person when there are few. Two fifths of it in a full crowd. */
    val dot = 9.dp
    /** The satellite you pull, and the part of it that takes the finger. */
    val pull = 24.dp
    val card = 132.dp
}

/** The top of a profile: a photo on its cover. */
internal object OrbitProfile {
    /** From under the clock to the photo, with a cover to see and without one. */
    val sky = 40.dp
    val bare = 16.dp
    /** The line of page around the photo, so it stands clear of any cover. */
    val edge = 4.dp
    val dock = 48.dp
}

/**
 * The shutter is the Create button at twice the size: the same ring, gap, disc and satellite at the same angle. Two
 * parts of one machine.
 */
internal object OrbitShutter {
    const val SCALE = 2f
    val ring = 86.dp
    val stroke = 4.dp
    val disc = 66.dp
    val satellite = OrbitNav.CREATE_SATELLITE_DOT_DP * SCALE
    val halo = OrbitNav.CREATE_SATELLITE_HALO_DP * SCALE
    /** While recording the disc closes to a rounded square, half its width. */
    val stop = 32.dp
    val stopCorner = 8.dp
    /** The buttons either side of it. */
    val side = 52.dp
    val sideIcon = 24.dp
}

// ───────────────────────────── The window ─────────────────────────────

/** Width decides the frame. These are Android's own steps, so Orbit changes shape where other apps do. */
internal enum class WidthStep { Compact, Medium, Expanded, Large }

/** How a foldable is being held. [hinge] is where the fold is, from the top for [Tabletop] and from the left for [Book]. */
internal enum class Posture { Flat, Tabletop, Book }

internal data class OrbitWindow(
    val size: DpSize = DpSize(400.dp, 860.dp),
    val posture: Posture = Posture.Flat,
    val hinge: Dp = 0.dp,
    /** A mouse or a trackpad is connected. */
    val mouse: Boolean = false,
) {
    val width: WidthStep = when {
        size.width < 600.dp -> WidthStep.Compact
        size.width < 840.dp -> WidthStep.Medium
        size.width < 1200.dp -> WidthStep.Expanded
        else -> WidthStep.Large
    }

    /** Too short to give a row of the screen to the bottom bar, such as a phone on its side. */
    val short: Boolean = size.height < 480.dp

    /** Navigation moves to the side when there is width for it, or no height for a bar. */
    val rail: Boolean = width != WidthStep.Compact || short

    /** The side navigation shows its names beside the icons. */
    val wideRail: Boolean = width == WidthStep.Large && !short

    /** A list and what it opens fit next to each other. */
    val twoPanes: Boolean = width == WidthStep.Expanded || width == WidthStep.Large || posture == Posture.Book

    /** Comments open beside the video instead of over it. */
    val sidePanel: Boolean = twoPanes || (short && size.width >= 600.dp)

    /** How wide the list is when there are two panes. A fold down the middle decides it, because nothing may cross a hinge. */
    fun listPane(available: Dp, wanted: Dp = 360.dp): Dp =
        if (posture == Posture.Book && hinge > 0.dp) (hinge - (size.width - available)).coerceIn(280.dp, available - 280.dp)
        else wanted.coerceIn(280.dp, (available - 320.dp).coerceAtLeast(280.dp))

    /** Columns in a grid of videos: three on a phone, then as many as keep each one a useful size. */
    fun columns(available: Dp): Int = if (available < 480.dp) 3 else (available / 160.dp).toInt().coerceIn(3, 8)
}

internal val LocalOrbitWindow = compositionLocalOf { OrbitWindow() }

/** The window as it is now: `orbitWindow.rail`. */
internal val orbitWindow: OrbitWindow
    @Composable @ReadOnlyComposable get() = LocalOrbitWindow.current
