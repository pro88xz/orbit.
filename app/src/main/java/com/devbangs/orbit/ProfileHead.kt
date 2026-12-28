package com.devbangs.orbit

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.zIndex
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.launch

/** One number on a profile. With [onClick] it opens the list behind it. */
internal class ProfileCount(val value: String, val label: String, val onClick: (() -> Unit)? = null)

/** One mark on the ring around somebody's photo. [reach] is 0 for a video nobody has seen and 1 for their most watched. */
internal data class PrintMark(val degrees: Float, val reach: Float, val fresh: Boolean)

/**
 * The orbit print: a ring drawn from what a person has really made. Every video is one mark, the newest where the
 * satellite sits on every Orbit ring and the rest behind it in order. A longer mark was watched more, and marks from
 * the last week are lit. It is different for everybody, and it fills up as they publish.
 */
internal object OrbitPrint {
    private const val WEEK = 7L * 24 * 60 * 60 * 1000

    /** Places on the ring. It starts with few, so somebody's first videos already show, and gets finer as they post. */
    fun slots(videos: Int): Int = when { videos <= 24 -> 24; videos <= 48 -> 48; else -> 72 }

    fun marks(videos: List<FeedPost>, now: Long): List<PrintMark> {
        val slots = slots(videos.size)
        val shown = videos.take(slots)
        val most = shown.maxOfOrNull { it.viewCount } ?: 0
        return shown.mapIndexed { i, v ->
            // Views run from one to millions, so each step out is ten times more and not one more.
            // Squared, because on a ring this small a mark half as good has to look it.
            val reach = if (most <= 0) 0f else (ln(1.0 + v.viewCount) / ln(1.0 + most)).toFloat().let { it * it }
            val at = LiveLogic.parseTimeMs(v.createdAt)
            PrintMark(OrbitNav.CREATE_SATELLITE_DEG - i * 360f / slots, reach, at > 0 && now - at < WEEK)
        }
    }
}

/** Where something is on a tilted orbit seen a little from above. [near] is 0 at the far side and 1 at the front. */
internal data class OrbitSpot(val x: Float, val y: Float, val near: Float)

internal object OrbitPath {
    const val TILT = -10f

    fun spot(degrees: Float, across: Float, deep: Float): OrbitSpot {
        val a = Math.toRadians(degrees.toDouble()); val t = Math.toRadians(TILT.toDouble())
        val x = across * cos(a); val y = deep * sin(a)
        return OrbitSpot((x * cos(t) - y * sin(t)).toFloat(), (x * sin(t) + y * cos(t)).toFloat(), ((sin(a) + 1) / 2).toFloat())
    }

    /** The videos that go round: the ones they pinned, then the ones people watched most. */
    fun moons(videos: List<FeedPost>, pinned: List<String>, most: Int): List<FeedPost> {
        val chosen = pinned.mapNotNull { url -> videos.firstOrNull { it.videoUrl == url } }
        return (chosen + videos.filter { it !in chosen }.sortedByDescending { it.viewCount }).filter { it.videoUrl != null }.take(most)
    }
}

/**
 * The top of every profile, yours and other people's. The photo is a planet with its print around it, and their videos
 * go round it. Flick it to turn it, tap a video to play it. [turned] adds the page's own scrolling to the turn.
 */
@Composable
internal fun ProfileHead(
    handle: String,
    name: String,
    photo: String,
    cover: String,
    bio: String,
    link: String,
    videos: List<FeedPost>,
    pinned: List<String>,
    counts: List<ProfileCount>,
    modifier: Modifier = Modifier,
    under: String = "@$handle",
    turned: () -> Float = { 0f },
    onPlay: (FeedPost) -> Unit,
    onNew: (() -> Unit)? = null,
    onPhoto: (() -> Unit)? = null,
    onAddBio: (() -> Unit)? = null,
    left: @Composable () -> Unit = {},
    right: @Composable RowScope.() -> Unit = {},
    dock: @Composable () -> Unit,
) {
    val c = OrbitTheme.colors
    Box(modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            OrbitSystem(handle, photo, cover, videos, pinned, turned, onPlay, onNew, onPhoto)
            Column(Modifier.padding(horizontal = OrbitSpace.gutter).column(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(name.ifBlank { handle }, color = c.ink, style = OrbitText.display, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
                    Text(under, color = c.muted, style = OrbitText.body, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (link.isNotBlank()) {
                        val opener = LocalUriHandler.current
                        Row(
                            Modifier.weight(1f, fill = false).height(OrbitSpace.touch).noRippleClickable(onClickLabel = "Open $link", role = Role.Button) { runCatching { opener.openUri(link) } },
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xxs)
                        ) {
                            Icon(Ph.LinkBold, null, tint = c.ink, modifier = Modifier.size(OrbitIcon.small))
                            Text(link.substringAfter("://").trimEnd('/'), color = c.ink, style = OrbitText.body.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (bio.isNotBlank()) Box(Modifier.padding(top = if (link.isBlank()) OrbitSpace.xs else 0.dp)) { ProfileBio(bio) }
                else if (onAddBio != null) OrbitButton("Add a bio", role = ButtonRole.Quiet, size = ButtonSize.Small, onClick = onAddBio)
                // On the narrowest phones, or with large text, a number that has no room goes to a second line. None is ever cut.
                androidx.compose.foundation.layout.FlowRow(
                    Modifier.padding(bottom = OrbitSpace.xxs), horizontalArrangement = Arrangement.spacedBy(if (orbitWindow.size.width < 360.dp) OrbitSpace.xs else OrbitSpace.md, Alignment.CenterHorizontally)
                ) { counts.forEach { CountOf(it) } }
                dock()
            }
            Spacer(Modifier.height(OrbitSpace.xs))
        }
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = OrbitSpace.xs, vertical = OrbitSpace.xxs), horizontalArrangement = Arrangement.SpaceBetween) {
            Box { left() }
            Row(content = right)
        }
    }
}

/** A number and what it counts, read as one phrase. */
@Composable
private fun CountOf(count: ProfileCount) {
    val c = OrbitTheme.colors
    Box(
        Modifier.height(OrbitSpace.touch).then(if (count.onClick != null) Modifier.noRippleClickable(role = Role.Button, onClick = count.onClick) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xxs)) {
            Text(count.value, color = c.ink, style = OrbitText.section.merge(OrbitType.tabular), maxLines = 1, softWrap = false, modifier = Modifier.alignByBaseline())
            Text(count.label, color = c.muted, style = OrbitText.label, maxLines = 1, softWrap = false, modifier = Modifier.alignByBaseline())
        }
    }
}

/** The photo, its print, and the videos going round them. */
@Composable
private fun OrbitSystem(
    handle: String, photo: String, cover: String, videos: List<FeedPost>, pinned: List<String>, turned: () -> Float,
    onPlay: (FeedPost) -> Unit, onNew: (() -> Unit)?, onPhoto: (() -> Unit)?
) {
    val c = OrbitTheme.colors
    val clock = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val reduced = rememberReducedMotion()
    val scope = rememberCoroutineScope()
    val moons = remember(videos, pinned) { OrbitPath.moons(videos, pinned, OrbitWorld.moons) }
    val marks = remember(videos) { OrbitPrint.marks(videos, System.currentTimeMillis()) }
    // They sweep into place the first time only. Coming back to a profile finds it as it was.
    var arrived by rememberSaveable(handle) { mutableStateOf(false) }
    val spin = remember { Animatable(if (arrived || reduced) 0f else -70f) }
    LaunchedEffect(moons.isNotEmpty()) {
        if (arrived || moons.isEmpty()) return@LaunchedEffect
        arrived = true
        if (!reduced) spin.animateTo(0f, tween(900, easing = OrbitMotion.easeOut))
    }
    val ink = if (cover.isNotBlank()) OrbitBone else c.ink
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(clock + OrbitWorld.above + OrbitWorld.below)
            .draggable(
                rememberDraggableState { by -> scope.launch { spin.snapTo(spin.value - by * OrbitWorld.TURN) } }, Orientation.Horizontal,
                onDragStopped = { speed -> spin.animateDecay(-speed * OrbitWorld.TURN, exponentialDecay(1.4f)) }
            )
    ) {
        val across = min(maxWidth * 0.40f, OrbitWorld.across)
        val deep = OrbitWorld.deep
        val middle = clock + OrbitWorld.above
        if (cover.isNotBlank()) {
            RemotePicture(cover, Modifier.fillMaxWidth().height(middle + OrbitPhoto.profile / 2), widest = 1280.dp)
            Box(
                Modifier.fillMaxWidth().height(middle + OrbitPhoto.profile / 2 + 1.dp)
                    .background(Brush.verticalGradient(0f to OrbitVoid.copy(alpha = OrbitAlpha.control), 0.45f to OrbitVoid.copy(alpha = OrbitAlpha.shade), 0.6f to c.bg.copy(alpha = 0f), 1f to c.bg))
            )
        }
        // The far half of the path is under the photo and the near half is over it. That is all the depth it needs.
        Box(Modifier.fillMaxSize().zIndex(0f).drawWithCache {
            val at = Offset(size.width / 2f, middle.toPx())
            val box = Size(across.toPx() * 2, deep.toPx() * 2)
            val corner = at - Offset(box.width / 2f, box.height / 2f)
            // Gone before the words begin.
            val chart = Brush.verticalGradient(0f to ink.copy(alpha = OrbitAlpha.line), 0.6f to ink.copy(alpha = OrbitAlpha.wash), 1f to ink.copy(alpha = 0f), endY = size.height)
            onDrawBehind {
                // Without a cover the sky is a chart: more orbits, further out.
                if (cover.isBlank()) for (i in 1..4) drawCircle(chart, across.toPx() * (0.72f + i * 0.34f), at, style = Stroke(1.dp.toPx()))
                rotate(OrbitPath.TILT, at) { drawArc(ink.copy(alpha = OrbitAlpha.edge), 180f, 180f, false, corner, box, style = Stroke(1.5.dp.toPx())) }
            }
        })
        Box(Modifier.fillMaxSize().zIndex(2f).drawBehind {
            val at = Offset(size.width / 2f, middle.toPx())
            val box = Size(across.toPx() * 2, deep.toPx() * 2)
            rotate(OrbitPath.TILT, at) { drawArc(c.ink.copy(alpha = OrbitAlpha.off), 0f, 180f, false, at - Offset(box.width / 2f, box.height / 2f), box, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round)) }
        })
        PrintedPhoto(
            handle, photo, marks, videos.size,
            Modifier.align(Alignment.TopCenter).padding(top = middle - OrbitWorld.printed / 2).zIndex(1f), onPhoto
        )
        val all = moons.size + if (onNew != null) 1 else 0
        for (i in 0 until all) {
            // On your own profile the first place is empty: it is where the next video goes, at the angle of every Orbit satellite.
            val video = if (onNew != null) moons.getOrNull(i - 1) else moons[i]
            Box(
                Modifier.layout { measurable, _ ->
                    val side = OrbitWorld.moon.roundToPx()
                    val body = measurable.measure(Constraints.fixed(side, side))
                    layout(0, 0) {
                        val spot = OrbitPath.spot(90f + OrbitNav.CREATE_SATELLITE_DEG + i * 360f / all + spin.value + turned(), across.toPx(), deep.toPx())
                        val x = maxWidth.toPx() / 2f + spot.x - side / 2f
                        val y = middle.toPx() + spot.y - side / 2f
                        // Moved while placing, so turning it never builds or measures anything again.
                        body.placeWithLayer(x.roundToInt(), y.roundToInt(), if (spot.near >= 0.5f) 3f else 0.5f) {
                            val size = 0.72f + 0.28f * spot.near
                            scaleX = size; scaleY = size
                            alpha = 0.6f + 0.4f * spot.near
                        }
                    }
                }
            ) { if (video == null) NewMoon { onNew?.invoke() } else Moon(video, video.videoUrl in pinned) { onPlay(video) } }
        }
    }
}

@Composable
private fun Moon(video: FeedPost, pinned: Boolean, onClick: () -> Unit) {
    val c = OrbitTheme.colors
    val views = SupabaseApi.compact(video.viewCount)
    Box(
        Modifier.fillMaxSize().noRippleClickable(role = Role.Button, onClick = onClick).semantics { contentDescription = "Play ${if (pinned) "pinned " else ""}video, $views views" }
            .clip(CircleShape).background(c.bg).padding(2.dp).clip(CircleShape).background(OrbitVoid),
        contentAlignment = Alignment.Center
    ) {
        video.videoUrl?.let { VideoThumb(it, Modifier.fillMaxSize(), video.coverMs) }
        Box(Modifier.fillMaxSize().background(OrbitVoid.copy(alpha = OrbitAlpha.shade)))
        Icon(Ph.PlayFill, null, tint = OrbitBone, modifier = Modifier.size(OrbitIcon.small))
    }
}

/** The empty place in your own orbit. */
@Composable
private fun NewMoon(onClick: () -> Unit) {
    val c = OrbitTheme.colors
    Box(
        Modifier.fillMaxSize().noRippleClickable(role = Role.Button, onClick = onClick).semantics { contentDescription = "Publish a video" }
            .clip(CircleShape).background(c.bg).padding(2.dp).clip(CircleShape).background(OrbitSignal),
        contentAlignment = Alignment.Center
    ) { Icon(Ph.PlusBold, null, tint = OrbitVoid, modifier = Modifier.size(OrbitIcon.button)) }
}

/** Somebody's photo with their print around it. Hold it, or rest a mouse on it, to be told what the marks are. */
@Composable
private fun PrintedPhoto(handle: String, photo: String, marks: List<PrintMark>, videos: Int, modifier: Modifier, onPhoto: (() -> Unit)?) {
    val c = OrbitTheme.colors
    val slots = OrbitPrint.slots(videos)
    Box(modifier) {
        OrbitTip("Each mark is a video. Longer means more views.", always = true) {
            Box(
                Modifier.size(OrbitWorld.printed).semantics { contentDescription = "$handle, $videos videos" }.drawBehind {
                    val inner = OrbitPhoto.profile.toPx() / 2f + 8.dp.toPx()
                    val room = size.minDimension / 2f - inner
                    // The page shows through between the marks, whatever cover is behind.
                    drawCircle(c.bg, size.minDimension / 2f + 4.dp.toPx())
                    val line = 3.dp.toPx()
                    fun mark(degrees: Float, reach: Float, color: Color) {
                        val a = Math.toRadians(degrees.toDouble()); val dx = cos(a).toFloat(); val dy = sin(a).toFloat()
                        drawLine(color, center + Offset(dx * inner, dy * inner), center + Offset(dx * (inner + reach), dy * (inner + reach)), line, StrokeCap.Round)
                    }
                    for (i in marks.size until slots) mark(OrbitNav.CREATE_SATELLITE_DEG - i * 360f / slots, 0.1f, c.ink.copy(alpha = OrbitAlpha.line))
                    marks.forEach { mark(it.degrees, 2.dp.toPx() + (room - 2.dp.toPx() - line) * it.reach, if (it.fresh) c.signalText else c.ink) }
                },
                contentAlignment = Alignment.Center
            ) { OrbitAvatar(handle, OrbitPhoto.profile, photo = photo, onClick = onPhoto) }
        }
    }
}

/** One side of [ProfileDock]. */
internal class DockSide(val icon: ImageVector, val label: String, val onClick: () -> Unit)

/**
 * What you can do on a profile, in one piece. On somebody else's, following them is the ring in the middle, so it is
 * under either thumb. On your own there is nobody to follow and the two sides meet.
 */
@Composable
internal fun ProfileDock(left: DockSide, right: DockSide, middle: (@Composable () -> Unit)? = null) {
    val c = OrbitTheme.colors
    Box(Modifier.column(OrbitFrame.buttonMax), contentAlignment = Alignment.Center) {
        Row(
            Modifier.fillMaxWidth().height(OrbitWorld.dock).then(if (c.isDark) Modifier else Modifier.lifted(OrbitWorld.dock / 2))
                .clip(RoundedCornerShape(OrbitRadius.pill)).background(c.raised),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Side(left)
            if (middle == null) Box(Modifier.width(1.dp).height(OrbitSpace.xl).background(c.line)) else Spacer(Modifier.width(OrbitWorld.follow))
            Side(right)
        }
        middle?.invoke()
    }
}

@Composable
private fun RowScope.Side(side: DockSide) {
    val c = OrbitTheme.colors
    Row(
        Modifier.weight(1f).fillMaxHeight().noRippleClickable(role = Role.Button, onClick = side.onClick),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs, Alignment.CenterHorizontally)
    ) {
        Icon(side.icon, null, tint = c.ink, modifier = Modifier.size(OrbitIcon.button))
        Text(side.label, color = c.ink, style = ButtonSize.Medium.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * Follow, built like the Create button. Following somebody sends the satellite once round the ring, and then the ring
 * goes quiet and the satellite stays: they are in your orbit.
 */
@Composable
internal fun FollowRing(label: String, on: Boolean, onClick: () -> Unit) {
    val c = OrbitTheme.colors
    val reduced = rememberReducedMotion()
    val lap = remember { Animatable(if (on) 1f else 0f) }
    LaunchedEffect(on) {
        if (on) lap.animateTo(1f, tween(if (reduced) 0 else 700, easing = OrbitMotion.easeOut)) else lap.animateTo(0f, OrbitMotion.component())
    }
    val size = OrbitWorld.follow
    val scale = size.value / OrbitNav.CREATE_RING_DP
    Box(
        Modifier.size(size).noRippleClickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label }.drawBehind {
            val stroke = OrbitNav.CREATE_RING_STROKE_DP * scale * density
            val radius = (this.size.minDimension - stroke) / 2f
            drawCircle(if (c.isDark) OrbitVoid else c.bg, this.size.minDimension / 2f + 4.dp.toPx())
            val turn = lap.value
            drawCircle(OrbitVoid, radius)
            drawCircle(OrbitBone.copy(alpha = OrbitAlpha.edge), radius, style = Stroke(stroke))
            // Lit all the way round while you could follow, and put out behind the satellite as it goes.
            drawArc(OrbitSignal, OrbitNav.CREATE_SATELLITE_DEG + 360f * turn, 360f * (1f - turn), false, center - Offset(radius, radius), Size(radius * 2, radius * 2), style = Stroke(stroke))
            drawCircle(androidx.compose.ui.graphics.lerp(OrbitBone, OrbitVoid, turn), OrbitNav.CREATE_DISC_DP / 2f * scale * density)
            val (x, y) = orbitCreateSatelliteOffset(radius, OrbitNav.CREATE_SATELLITE_DEG + 360f * turn)
            drawCircle(OrbitVoid, OrbitNav.CREATE_SATELLITE_HALO_DP * scale * density, center + Offset(x, y))
            drawCircle(OrbitSignal, OrbitNav.CREATE_SATELLITE_DOT_DP * scale * density, center + Offset(x, y))
        },
        contentAlignment = Alignment.Center
    ) {
        Icon(if (on) Ph.CheckBold else Ph.PlusBold, null, tint = if (on) OrbitBone else OrbitVoid, modifier = Modifier.size(OrbitIcon.bar))
    }
}
