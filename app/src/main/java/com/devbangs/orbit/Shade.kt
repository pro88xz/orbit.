package com.devbangs.orbit

import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp

/**
 * How much a video is darkened behind words: what those words need on this video, and no more. A dark video gets next
 * to nothing, a white one gets the most, and neither shows where it ends.
 */
internal object Shade {
    /** The brightest a video may be behind Bone words, from 0 to 1. Bone reads at 3.5:1 there, and at more with the shadow each word has. */
    const val READS = 0.50f
    const val MOST = 1f - READS
    /** A video goes on after its first picture, so a little is always there. */
    const val LEAST = 0.08f
    /** Until its picture is known. */
    const val UNKNOWN = 0.24f

    fun over(light: Float?): Float = if (light == null) UNKNOWN else (1f - READS / light.coerceAtLeast(0.01f)).coerceIn(LEAST, MOST)

    /** How bright [still] is on a page of [width] by [height], from [top] to [bottom]. The bright parts count, because a word has to be read on those too. */
    fun light(still: Bitmap, width: Float, height: Float, top: Float, bottom: Float): Float? {
        if (width <= 0f || height <= 0f || bottom <= top || (android.os.Build.VERSION.SDK_INT >= 26 && still.config == Bitmap.Config.HARDWARE)) return null
        val byWidth = width / still.width; val byHeight = height / still.height
        val scale = if (fillsPage(still.width, still.height)) maxOf(byWidth, byHeight) else minOf(byWidth, byHeight)
        val left = (width - still.width * scale) / 2; val over = (height - still.height * scale) / 2
        val found = FloatArray(ACROSS * DOWN)
        for (i in 0 until ACROSS) for (j in 0 until DOWN) {
            val x = ((width * (i + 0.5f) / ACROSS - left) / scale).toInt(); val y = ((top + (bottom - top) * (j + 0.5f) / DOWN - over) / scale).toInt()
            // Beside a wide video there is only Void.
            if (x !in 0 until still.width || y !in 0 until still.height) continue
            val p = still.getPixel(x, y)
            found[i * DOWN + j] = (0.2126f * (p shr 16 and 255) + 0.7152f * (p shr 8 and 255) + 0.0722f * (p and 255)) / 255f
        }
        found.sort()
        return found[(found.size * 0.85f).toInt()]
    }

    private const val ACROSS = 24
    private const val DOWN = 8

    /** Falls away slowly at both ends. A straight fade has a corner where it stops, and the eye finds it. */
    fun fades(t: Float): Float = 1f - t * t * (3f - 2f * t)
    val steps = List(9) { it / 8f }
}

/** Shade for the words at the top and the bottom of one video. It belongs to the page, so it moves with it. */
@Composable
internal fun VideoShade(still: Bitmap?, page: DpSize, clock: Dp, headed: Dp, wordsHigh: () -> Float) {
    val w = page.width.value; val h = page.height.value
    val head = remember(still, page, clock, headed) { still?.let { Shade.light(it, w, h, 0f, clock.value + headed.value) } }
    val foot = remember(still, page) { still?.let { Shade.light(it, w, h, h - 176f, h - 16f) } }
    val above by animateFloatAsState(Shade.over(head), tween(OrbitMotion.COMPONENT_MS), label = "shadeAbove")
    val below by animateFloatAsState(Shade.over(foot), tween(OrbitMotion.COMPONENT_MS), label = "shadeBelow")
    Box(Modifier.fillMaxSize().drawBehind {
        val solid = (clock + headed - 36.dp).toPx().coerceAtLeast(1f); val end = (clock + headed + 88.dp).toPx()
        drawRect(
            Brush.verticalGradient(
                *(listOf(0f to OrbitVoid.copy(alpha = above)) + Shade.steps.map { (solid + (end - solid) * it) / end to OrbitVoid.copy(alpha = above * Shade.fades(it)) }).toTypedArray(), startY = 0f, endY = end
            ), size = Size(size.width, end)
        )
        // As high as the words are, and then away.
        val words = wordsHigh().coerceAtLeast(96.dp.toPx()); val full = words * 0.6f; val high = words + 88.dp.toPx(); val from = size.height - high
        drawRect(
            Brush.verticalGradient(
                *(Shade.steps.map { (high - full) * it / high to OrbitVoid.copy(alpha = below * Shade.fades(1f - it)) } + (1f to OrbitVoid.copy(alpha = below))).toTypedArray(), startY = from, endY = size.height
            ), topLeft = Offset(0f, from), size = Size(size.width, high)
        )
    })
}

/** Where everything in the top line of Home goes. [between] is the gap between two words, [outside] the one before the first and after the last. */
internal data class HeaderLine(val small: Boolean, val mark: Boolean, val between: Float, val outside: Float) {
    companion object {
        private const val CLOSEST = 14f
        private const val WIDEST = 24f

        /**
         * One gap for the whole line: wordmark, words, search. On a wide phone the words stay together and the rest goes
         * evenly to both sides. When the letters are set large the words get smaller first, and then the wordmark makes room.
         */
        fun fit(room: Float, words: List<Float>, small: List<Float>, mark: Float, smallMark: Float, icon: Float): HeaderLine {
            val tries = listOf(Triple(words, mark, false to true), Triple(small, smallMark, true to true), Triple(small, 0f, true to false))
            for ((i, t) in tries.withIndex()) {
                val (w, m, how) = t
                val free = room - w.sum() - m - icon
                val gaps = w.size + if (how.second) 1 else 0
                if (free / gaps < CLOSEST && i < tries.lastIndex) continue
                val between = (free / gaps).coerceIn(0f, WIDEST)
                return HeaderLine(how.first, how.second, between, ((free - between * (w.size - 1)) / if (how.second) 2 else 1).coerceAtLeast(0f))
            }
            error("the last one always fits")
        }
    }
}
