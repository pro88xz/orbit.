package com.devbangs.orbit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.roundToInt

class VideoCleanTest {
    private val w = 320
    private val h = 480

    /** A wall getting slowly darker above, busy stripes below. */
    private fun frame(grain: Double): IntArray {
        val random = Random(3)
        return IntArray(w * h) { i ->
            val x = i % w; val y = i / w
            val c = if (y < h / 2) 160 - y / 8 else if ((x / 5 + y / 7) % 2 == 0) 90 else 40
            val v = (c + random.nextGaussian() * grain).roundToInt().coerceIn(0, 255)
            (255 shl 24) or (v shl 16) or (v shl 8) or v
        }
    }

    @Test
    fun grainIsMeasuredAndDetailIsNotMistakenForIt() {
        assertTrue("clean and busy", VideoGrain.of(w, h, frame(0.0)) < VideoGrain.WORTH_IT)
        val some = VideoGrain.of(w, h, frame(4.0)); val lots = VideoGrain.of(w, h, frame(8.0))
        assertTrue("$some", some > VideoGrain.WORTH_IT)
        assertEquals("twice the grain", 2.0, (lots / some).toDouble(), 0.25)
        assertEquals("a black picture says nothing", 0f, VideoGrain.of(w, h, IntArray(w * h) { 255 shl 24 }), 0f)
    }

    @Test
    fun theShadersStayWithinWhatEveryPhoneRuns() {
        for (s in listOf(VideoCleanShaders.SHRINK, VideoCleanShaders.FIND, VideoCleanShaders.SETTLE, VideoCleanShaders.BLEND, VideoCleanShaders.FINISH)) {
            assertTrue(s.contains("precision highp float"))
            // OpenGL ES 2 has none of these.
            for (word in listOf("#version", "texture(", "texelFetch", " out ", "layout(", "round(")) assertFalse(word, s.contains(word))
        }
    }
}
