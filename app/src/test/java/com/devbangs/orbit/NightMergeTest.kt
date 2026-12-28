package com.devbangs.orbit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Random
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

class NightMergeTest {
    private val w = 384
    private val h = 512

    /** A plain wall above, a dark striped floor below, and a red block that can be moved. */
    private fun scene(x: Int, y: Int, blockAt: Int?): IntArray = when {
        blockAt != null && x in blockAt until blockAt + 50 && y in 60 until 110 -> intArrayOf(190, 60, 50)
        y < h / 2 -> intArrayOf(150, 144, 130)
        (x / 12 + y / 24) % 2 == 0 -> intArrayOf(70, 48, 40)
        else -> intArrayOf(28, 30, 38)
    }

    private fun shot(seed: Long, dx: Int = 0, dy: Int = 0, blockAt: Int? = null, grain: Double = 7.0): IntArray {
        val random = Random(seed)
        return IntArray(w * h) { i ->
            val c = scene(i % w + dx, i / w + dy, blockAt?.plus(dx))
            val together = random.nextGaussian() * 0.8
            c.fold(255) { p, v -> (p shl 8) or (v + (together + random.nextGaussian() * 0.6) * grain).roundToInt().coerceIn(0, 255) }
        }
    }

    private fun whole(w: Int, p: IntArray) = object : NightMerge.Shot {
        override fun rows(top: Int, count: Int, into: IntArray) = p.copyInto(into, 0, top * w, (top + count) * w).let { }
    }

    private fun light(p: Int) = 0.299 * (p shr 16 and 255) + 0.587 * (p shr 8 and 255) + 0.114 * (p and 255)

    private fun grain(p: IntArray, left: Int, top: Int, right: Int, bottom: Int): Double {
        val v = (top until bottom).flatMap { y -> (left until right).map { x -> light(p[y * w + x]) } }
        val mean = v.average()
        return sqrt(v.sumOf { (it - mean) * (it - mean) } / v.size)
    }

    private fun error(p: IntArray, blockAt: Int? = null): Double {
        var sum = 0.0; var n = 0
        for (y in 40 until h - 40) for (x in 40 until w - 40) {
            val c = scene(x, y, blockAt)
            sum += abs(light(p[y * w + x]) - (0.299 * c[0] + 0.587 * c[1] + 0.114 * c[2])); n++
        }
        return sum / n
    }

    @Test
    fun mergingShakyShotsRemovesGrainAndKeepsEdges() {
        val shots = listOf(shot(1), shot(2, 5, -3), shot(3, -7, 4), shot(4, 2, 9), shot(5, -4, -6))
        val result = NightMerge.merge(w, h, shots.size) { whole(w, shots[it]) }
        val merged = result.pixels
        val before = grain(shots[0], 60, 40, 320, 220)
        assertTrue("merge", grain(merged, 60, 40, 320, 220) < before / 1.9)
        NightMerge.clean(w, h, merged, result.grain, result.thin)
        assertTrue("clean", grain(merged, 60, 40, 320, 220) < before / 5)
    }

    @Test
    fun stripesStayAsStrongAsTheyWere() {
        val shots = List(5) { shot(it + 10L) }
        val result = NightMerge.merge(w, h, 5) { whole(w, shots[it]) }
        val merged = result.pixels
        NightMerge.clean(w, h, merged, result.grain, result.thin)
        // Sharpening moves the edges themselves a little, which is limited below.
        assertTrue("${error(merged)} against ${error(shots[0])}", error(merged) < error(shots[0]) / 1.4)
        // Crisp, but without a bright or dark line drawn along the edge.
        val row = (h / 2 + 60) * w
        val across = (150 until 234).map { light(merged[row + it]) }
        assertTrue("${across.min()}", across.min() > light(0x1C1E26) - 24)
        assertTrue("${across.max()}", across.max() < light(0x463028) + 24)
        // The middles of a light and a dark stripe.
        assertEquals(light(0x463028), light(merged[(h / 2 + 60) * w + 186]), 4.0)
        assertEquals(light(0x1C1E26), light(merged[(h / 2 + 60) * w + 198]), 4.0)
    }

    @Test
    fun somethingThatMovedLeavesNoGhost() {
        val shots = List(5) { shot(it + 20L, blockAt = 60 + it * 55) }
        val merged = NightMerge.merge(w, h, 5) { whole(w, shots[it]) }.pixels
        // Red shows in one place, solid, and nowhere else.
        fun red(at: Int): Double = (70 until 100).flatMap { y -> (at + 10 until at + 40).map { x -> merged[y * w + x].let { (it shr 16 and 255) - (it and 255) }.toDouble() } }.average()
        val places = List(5) { red(60 + it * 55) }
        assertEquals("$places", 1, places.count { it > 120 })
        assertEquals("$places", 4, places.count { abs(it - 20) < 6 })
    }

    @Test
    fun cleaningNeitherLightensNorRecolours() {
        val skins = listOf(0x3B2219, 0x5C3A28, 0x8D5B3E, 0xC68F6B, 0xF0CDB4)
        for (skin in skins) {
            val random = Random(skin.toLong())
            val p = IntArray(w * h) { listOf(16, 8, 0).fold(255) { all, by -> (all shl 8) or ((skin shr by and 255) + random.nextGaussian() * 5).roundToInt().coerceIn(0, 255) } }
            NightMerge.clean(w, h, p)
            for (by in listOf(16, 8, 0)) assertEquals("%06X".format(skin), (skin shr by and 255).toDouble(), p.map { it shr by and 255 }.average(), 1.0)
        }
    }

    @Test
    fun oddSizesAndASinglePhotoAreFine() {
        val p = IntArray(151 * 97) { (255 shl 24) or it }
        val out = NightMerge.merge(151, 97, 1) { whole(151, p) }.pixels
        assertTrue(out.contentEquals(p))
        NightMerge.clean(151, 97, out)
        val two = NightMerge.merge(151, 97, 2) { whole(151, p) }.pixels
        assertEquals(p.size, two.size)
    }

    @Test
    fun theCameraDoesNotFlickerBetweenDimAndBright() {
        val light = SceneLight()
        repeat(SceneLight.FRAMES - 1) { light.saw(60_000.0) }
        light.saw(3_000.0)
        assertFalse("one bright frame starts the count again", light.dim)
        repeat(SceneLight.FRAMES) { light.saw(60_000.0) }
        assertTrue(light.dim)
        repeat(50) { light.saw(12_000.0) }
        assertTrue("in between, it keeps its mind", light.dim)
        repeat(SceneLight.FRAMES) { light.saw(3_000.0) }
        assertFalse(light.dim)
    }

    @Test
    fun aDimPhotoIsBroughtUpWithoutFogOrBurning() {
        // Black, dark wood, a wall and a white label, in a dim room.
        val dim = IntArray(1000) { i -> when { i < 100 -> 0xFF000000.toInt(); i < 500 -> 0xFF121215.toInt(); i < 990 -> 0xFF918777.toInt(); else -> 0xFFF4F4F4.toInt() } }
        val p = dim.copyOf()
        NightMerge.brighten(p)
        assertEquals("black stays black", dim[0], p[0])
        assertEquals("dark wood stays dark", light(dim[200]), light(p[200]), 8.0)
        assertTrue("the wall comes up, not too far", light(p[700]) in 154.0..170.0)
        assertTrue("white isn't burnt", (p[995] and 255) in 244..254)
        // Warm stays warm, but brightening must not make it yellower.
        fun warmth(c: Int) = (c shr 16 and 255).toDouble() / (c and 255)
        assertTrue(warmth(p[700]) in 1.0..warmth(dim[700]))
        // Dark on purpose, against a bright wall.
        val bright = IntArray(1000) { i -> if (i < 400) 0xFF282828.toInt() else 0xFFDCD8D0.toInt() }
        val same = bright.copyOf()
        NightMerge.brighten(same)
        assertTrue("bright enough is left alone", same.contentEquals(bright))
    }

    @Test
    fun brighteningKeepsTheOrderOfSkinTones() {
        val skins = listOf(0x3B2219, 0x5C3A28, 0x8D5B3E, 0xC68F6B, 0xF0CDB4)
        val p = IntArray(5000) { i -> if (i < 4900) (255 shl 24) or 0x706A60 else (255 shl 24) or skins[i % 5] }
        NightMerge.brighten(p)
        val after = (4900 until 4905).map { light(p[it]) }
        assertEquals(after.sorted(), after)
        for (i in 4900 until 4905) {
            val was = skins[i % 5]
            fun warmth(c: Int) = (c shr 16 and 255).toDouble() / (c shr 8 and 255)
            // Still clearly that colour, and never redder than it was.
            assertTrue("%06X".format(was), warmth(p[i]) in 1.02..warmth(was) + 0.03)
        }
    }

    @Test
    fun colouredClothDoesNotFade() {
        fun strength(c: Int): Double { val v = listOf(c shr 16 and 255, c shr 8 and 255, c and 255); return (v.max() - v.min()).toDouble() / v.max() }
        // Dark red, blue, green and yellow cloth in a dim room with a pale wall.
        val cloth = listOf(0x5A2C30, 0x26304E, 0x24402C, 0x6E5A24)
        val p = IntArray(5000) { i -> if (i < 4000) (255 shl 24) or 0x8C867C else (255 shl 24) or cloth[i % 4] }
        NightMerge.neutral(p)
        NightMerge.brighten(p)
        for (i in 4000 until 4004) {
            assertTrue("brighter", light(p[i]) > light(cloth[i % 4]) + 4)
            assertTrue("%06X %.2f of %.2f".format(cloth[i % 4], strength(p[i]), strength(cloth[i % 4])), strength(p[i]) > strength(cloth[i % 4]) * 0.93)
        }
    }

    @Test
    fun lampLightIsTakenOutOfPaleWallsOnly() {
        fun warmth(c: Int) = (c shr 16 and 255).toDouble() / (c and 255)
        val wall = IntArray(7000) { i -> if (i % 10 < 6) 0xFFBDB59B.toInt() else 0xFF2A2624.toInt() }
        val before = warmth(wall[0])
        NightMerge.neutral(wall)
        assertTrue("less yellow, still warm", warmth(wall[0]) in 1.05..before - 0.05)

        // A face filling the picture says nothing about the light, whatever its tone.
        for (skin in listOf(0x3B2219, 0x5C3A28, 0x8D5B3E, 0xC68F6B, 0xF0CDB4)) {
            val p = IntArray(7000) { (255 shl 24) or skin }
            NightMerge.neutral(p)
            assertEquals("%06X".format(skin), (255 shl 24) or skin, p[0])
        }
        // Even next to a yellow wall, nothing moves by more than a few percent.
        val both = IntArray(7000) { i -> if (i % 10 < 8) 0xFFC8BC9E.toInt() else 0xFF8D5B3E.toInt() }
        NightMerge.neutral(both)
        assertEquals(0x8D.toDouble(), (both[9] shr 16 and 255).toDouble(), 0x8D * 0.085)
        assertEquals(0x3E.toDouble(), (both[9] and 255).toDouble(), 0x3E * 0.085 + 1)
    }

    @Test
    fun photosAreNotShrunkToKeepUpWithThePreview() {
        val quality = listOf("src", "app/src").map { File("$it/main/java/com/devbangs/orbit/CameraQuality.kt") }.first { it.isFile }.readText()
        // Asking CameraX for a frame rate while taking photos cost Orbit nine tenths of every photo.
        assertEquals(1, Regex("\\.setTargetFrameRate\\(").findAll(quality).count())
        assertTrue(quality.contains("if (photo) Camera2Interop.Extender(builder).setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, pace)\n"))
        assertTrue(quality.contains("ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY"))
        assertTrue(quality.contains(".setAllowedResolutionMode(ResolutionSelector.PREFER_HIGHER_RESOLUTION_OVER_CAPTURE_RATE)"))
    }

    @Test
    fun aPhotoIsWhatFillsTheScreen() {
        fun source(name: String) = listOf("src", "app/src").map { File("$it/main/java/com/devbangs/orbit/$name") }.first { it.isFile }.readText()
        val camera = source("CreateFlow.kt").substringAfter("private fun CameraCapture")
        assertTrue(camera.contains("AndroidView({ previewView }, Modifier.fillMaxSize())"))
        assertTrue(camera.contains("CameraQuality.bind("))
        assertFalse(camera.contains(".bindToLifecycle("))
        // Shading made the live picture far darker than the camera saw it.
        val shades = Regex("Brush.verticalGradient\\(.*alpha = \\.(\\d+)f").findAll(camera).map { "0.${it.groupValues[1]}".toDouble() }.toList()
        assertEquals(2, shades.size)
        assertTrue("$shades", shades.all { it <= 0.35 })
        assertTrue(source("CameraQuality.kt").contains("if (output is ImageCapture && view.width > 0 && view.height > 0) Rational(view.width, view.height) else Rational(9, 16)"))
    }
}
