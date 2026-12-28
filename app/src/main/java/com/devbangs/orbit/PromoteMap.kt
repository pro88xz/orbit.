package com.devbangs.orbit

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** One person on the map. [far] is in halves of the video, [near] says they are in the maker's country. */
internal class MapDot(val angle: Float, val far: Float, val near: Boolean, val order: Int)

/** Who is on the map. Every dot is counted by the server: [here] in the maker's country and [away] everywhere else. */
internal data class MapPeople(val here: Int, val away: Int) {
    val all: Int get() = here + away
    /** How many people a dot stands for. One, until there are more than fit. */
    val each: Int get() = ((all + OrbitMap.DOTS - 1) / OrbitMap.DOTS).coerceAtLeast(1)

    companion object {
        /** The same people are always in the same places, so the map stands still while the days change. */
        fun dots(people: MapPeople, split: Boolean): List<MapDot> {
            // Each one takes the emptiest of a few chance places, so a crowd is even and never falls into a pattern.
            fun band(count: Int, from: Float, to: Float, near: Boolean, salt: Int): List<MapDot> {
                val chance = Random(salt * 7919)
                val taken = ArrayList<Offset>()
                return List((count + people.each - 1) / people.each) { i ->
                    var best: MapDot? = null; var where = Offset.Zero; var room = -1f
                    repeat(6) {
                        val a = chance.nextFloat() * 2 * PI.toFloat(); val far = sqrt(from * from + (to * to - from * from) * chance.nextFloat())
                        val spot = Offset(cos(a) * far, sin(a) * far)
                        val free = taken.minOfOrNull { (it - spot).getDistanceSquared() } ?: Float.MAX_VALUE
                        if (free > room) { room = free; where = spot; best = MapDot(a, far, near, i) }
                    }
                    taken += where; best!!
                }
            }
            return if (!split) band(people.all, 1.6f, OrbitMap.ALONE - 0.3f, true, 1)
            else band(people.here, 1.5f, OrbitMap.COUNTRY - 0.2f, true, 1) + band(people.away, OrbitMap.COUNTRY + 0.25f, OrbitMap.EVERYWHERE - 0.25f, false, 2)
        }

        /** Where the ring is. [zoom] runs from the country at 0 to everywhere at 1. */
        fun edge(zoom: Float, split: Boolean): Float = if (!split) OrbitMap.ALONE else OrbitMap.COUNTRY * (OrbitMap.EVERYWHERE / OrbitMap.COUNTRY).pow(zoom)
    }
}

@Composable
internal fun rememberTint(post: FeedPost): VideoTint {
    val picture = post.videoUrl?.let { rememberThumb(it, post.coverMs) }
    return remember(picture) { picture?.let(VideoTint::of) ?: VideoTint.None }
}

/** The page takes its colour from the video that is on it. The only colours in Orbit that aren't Orbit's own. */
internal fun Modifier.videoSky(tint: () -> VideoTint): Modifier = drawBehind {
    val t = tint()
    drawRect(OrbitVoid); drawRect(t.deep)
    drawRect(Brush.radialGradient(listOf(t.glow, t.deep), Offset(size.width / 2f, size.height * 0.38f), maxOf(size.width, size.height) * 0.62f))
}

/**
 * The video in the middle and everyone it can reach around it. Pull the satellite outwards to go further. Nothing on it is
 * for show: a dot is a person who came to Discover, lit when this launch could reach them.
 */
@Composable
internal fun LaunchMap(
    picture: Bitmap?,
    /** Everyone in the last seven days, and how many of them the chosen days reach. */
    people: MapPeople, lit: MapPeople,
    split: Boolean,
    zoom: () -> Float,
    modifier: Modifier = Modifier,
    waves: Boolean = true,
    onPull: ((Float) -> Unit)? = null,
    onLetGo: () -> Unit = {},
) {
    val dots = remember(people, split) { MapPeople.dots(people, split) }
    val image = remember(picture) { picture?.asImageBitmap() }
    val turn by rememberLoop(0f, 2 * PI.toFloat(), 240_000, rest = 0f, label = "map")
    val wave by rememberLoop(0f, 1f, 3_600, rest = 0f, label = "waves")
    val moving = !rememberReducedMotion()
    val pull by rememberUpdatedState(onPull)
    val letGo by rememberUpdatedState(onLetGo)
    val clip = remember { Path() }
    Canvas(
        modifier.then(
            if (onPull == null) Modifier else Modifier.pointerInput(Unit) {
                val middle = Offset(size.width / 2f, size.height / 2f)
                detectDragGestures(onDragEnd = { letGo() }, onDragCancel = { letGo() }) { change, by ->
                    val now = change.position - middle; val before = now - by
                    change.consume()
                    pull?.invoke((hypot(now.x, now.y) - hypot(before.x, before.y)) / (min(size.width, size.height) * 0.3f))
                }
            }
        )
    ) {
        val z = zoom()
        val ring = size.minDimension / 2f - OrbitMap.pull.toPx() / 2f
        val edge = MapPeople.edge(z, split)
        val unit = ring / edge
        if (waves && moving) for (i in 0..2) {
            val w = (wave + i / 3f) % 1f
            drawCircle(OrbitSignal.copy(alpha = OrbitAlpha.off * (1f - w)), unit + (ring - unit) * w, style = Stroke((1 + 2 * (1 - w)).dp.toPx()))
        }
        // The country's own edge stays to be seen from further out.
        if (split && z > 0.05f) drawCircle(OrbitBone.copy(alpha = OrbitAlpha.edge), OrbitMap.COUNTRY * unit, style = Stroke(1.dp.toPx()))
        // A handful of people is easy to see, and a crowd never runs into one another.
        val dot = OrbitMap.dot.toPx() / 2f * (1f - 0.6f * sqrt((dots.size / OrbitMap.DOTS.toFloat()).coerceAtMost(1f)))
        val hereLit = (lit.here + people.each - 1) / people.each; val awayLit = (lit.away + people.each - 1) / people.each
        for (d in dots) {
            val far = d.far * unit
            if (far > size.maxDimension) continue
            val a = d.angle + turn * (if (d.near) 1f else 0.6f)
            val on = if (d.near) d.order < hereLit else d.order < awayLit && z > 0.5f
            drawCircle(if (on) OrbitSignal else OrbitBone.copy(alpha = OrbitAlpha.edge), if (on) dot else dot * 0.75f, center + Offset(cos(a) * far, sin(a) * far))
        }
        drawCircle(OrbitSignal, ring, style = Stroke(2.dp.toPx()))
        middle(unit, clip, image)
        if (onPull != null) satellite(ring)
    }
}

/** The video, round, inside a Bone ring. */
private fun DrawScope.middle(radius: Float, clip: Path, image: androidx.compose.ui.graphics.ImageBitmap?) {
    drawCircle(OrbitBone, radius)
    val inner = radius - 3.dp.toPx()
    clip.reset(); clip.addOval(Rect(center, inner))
    drawCircle(OrbitVoid, inner)
    if (image != null) clipPath(clip) {
        val side = min(image.width, image.height)
        drawImage(image, IntOffset((image.width - side) / 2, (image.height - side) / 2), IntSize(side, side), IntOffset((center.x - inner).toInt(), (center.y - inner).toInt()), IntSize((inner * 2).toInt() + 1, (inner * 2).toInt() + 1))
    }
}

private fun DrawScope.satellite(ring: Float, degrees: Float = OrbitNav.CREATE_SATELLITE_DEG, size: Float = OrbitMap.pull.toPx()) {
    val (x, y) = orbitCreateSatelliteOffset(ring, degrees)
    drawCircle(OrbitVoid, size / 2f + 4.dp.toPx(), center + Offset(x, y))
    drawCircle(OrbitSignal, size / 2f, center + Offset(x, y))
}

/** The same picture, small: on a profile, and beside a launch in a list. [done] is how much of its time has gone, null when it hasn't started. */
@Composable
internal fun LaunchMark(picture: Bitmap?, done: Float?, modifier: Modifier = Modifier) {
    val image = remember(picture) { picture?.asImageBitmap() }
    val clip = remember { Path() }
    Canvas(modifier) {
        val ring = size.minDimension / 2f - 8.dp.toPx()
        for (i in 1..2) drawCircle(OrbitBone.copy(alpha = OrbitAlpha.line), ring * (0.5f + i * 0.18f), style = Stroke(1.dp.toPx()))
        val line = 2.5.dp.toPx()
        if (done == null) drawCircle(OrbitSignal, ring, style = Stroke(line))
        else {
            drawCircle(OrbitBone.copy(alpha = OrbitAlpha.edge), ring, style = Stroke(line))
            drawArc(OrbitSignal, OrbitNav.CREATE_SATELLITE_DEG, 360f * done, false, center - Offset(ring, ring), Size(ring * 2, ring * 2), style = Stroke(line * 1.6f, cap = StrokeCap.Round))
        }
        middle(ring * 0.5f, clip, image)
        satellite(ring, OrbitNav.CREATE_SATELLITE_DEG + 360f * (done ?: 0f), 14.dp.toPx())
    }
}
