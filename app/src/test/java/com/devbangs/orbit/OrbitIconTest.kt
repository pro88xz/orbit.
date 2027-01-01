package com.devbangs.orbit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.zip.InflaterInputStream
import kotlin.math.abs
import kotlin.math.hypot

/** The launcher icon is one drawing. Every file comes from brand/make_icons.py, and these fail if one is changed by hand. */
class OrbitIconTest {
    private val root = listOf(File("."), File("..")).first { File(it, "brand/make_icons.py").isFile }
    private fun drawable(name: String) = File(root, "app/src/main/res/drawable/$name.xml").readText()
    private fun shapes(xml: String) = Regex("pathData=\"([^\"]+)\"").findAll(xml).map { it.groupValues[1] }.toList()
    private fun strokes(xml: String) = Regex("android:strokeWidth=\"([^\"]+)\"").findAll(xml).map { it.groupValues[1] }.toList()

    private class Picture(val width: Int, val height: Int, private val rgba: Array<IntArray>) {
        fun at(x: Int, y: Int): List<Int> = rgba[y].slice(x * 4 until x * 4 + 4)
    }

    /** Reads the plain 8-bit RGBA PNGs the script writes. Android's test classpath has no image reader. */
    private fun picture(path: String): Picture {
        val bytes = ByteBuffer.wrap(File(root, path).readBytes())
        val packed = ByteArrayOutputStream()
        var width = 0
        var height = 0
        bytes.position(8)
        while (bytes.hasRemaining()) {
            val chunk = ByteArray(bytes.getInt())
            val type = ByteArray(4).also { bytes.get(it) }.decodeToString()
            bytes.get(chunk)
            bytes.getInt()
            if (type == "IHDR") {
                val header = ByteBuffer.wrap(chunk)
                width = header.getInt()
                height = header.getInt()
                assertEquals("$path must be 8-bit RGBA", listOf<Byte>(8, 6, 0, 0, 0), chunk.drop(8))
            }
            if (type == "IDAT") packed.write(chunk)
        }
        val raw = InflaterInputStream(packed.toByteArray().inputStream()).readBytes()
        val stride = width * 4
        val rows = Array(height) { IntArray(stride) }
        for (y in 0 until height) for (i in 0 until stride) {
            val left = if (i >= 4) rows[y][i - 4] else 0
            val up = if (y > 0) rows[y - 1][i] else 0
            val corner = if (y > 0 && i >= 4) rows[y - 1][i - 4] else 0
            val guess = when (raw[y * (stride + 1)].toInt()) {
                0 -> 0
                1 -> left
                2 -> up
                3 -> (left + up) / 2
                else -> listOf(left, up, corner).minByOrNull { abs(left + up - corner - it) }!!
            }
            rows[y][i] = (raw[y * (stride + 1) + 1 + i] + guess) and 0xFF
        }
        return Picture(width, height, rows)
    }

    private fun gold(pixel: List<Int>) = pixel[0] > 140 && pixel[1] > 90 && pixel[2] < 150 && pixel[3] > 128

    /** Where the gold star's left, right, top and bottom edges fall, as a share of the picture. */
    private fun edges(image: Picture): List<Double> {
        val lit = (0 until image.height).flatMap { y ->
            (0 until image.width).filter { x -> gold(image.at(x, y)) }.map { x -> x to y }
        }
        assertTrue("the star must be drawn", lit.isNotEmpty())
        return listOf(lit.minOf { it.first }, lit.maxOf { it.first } + 1, lit.minOf { it.second }, lit.maxOf { it.second } + 1)
            .map { it.toDouble() / image.width }
    }

    @Test
    fun theStarIsOneDrawing() {
        val icon = shapes(drawable("ic_launcher_foreground"))
        assertEquals(27, icon.size)
        assertEquals(icon, shapes(drawable("ic_splash_icon")))
        assertEquals(icon, shapes(drawable("ic_launcher_monochrome")))
        assertEquals(strokes(drawable("ic_launcher_foreground")), strokes(drawable("ic_splash_icon")))
        assertEquals(strokes(drawable("ic_launcher_foreground")), strokes(drawable("ic_launcher_monochrome")))
        assertEquals(icon, Regex(" d=\"([^\"]+)\"").findAll(File(root, "brand/orbit-icon.svg").readText()).map { it.groupValues[1] }.toList())
        assertTrue(drawable("ic_launcher_foreground").contains("#DAAF51"))
        assertTrue(File(root, "app/src/main/res/values/ic_launcher_background.xml").readText().contains("#133924"))
        val adaptive = File(root, "app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml").readText()
        assertTrue(adaptive.contains("@drawable/ic_launcher_monochrome"))
        assertTrue(adaptive.contains("@color/ic_launcher_background"))
    }

    @Test
    fun theWordmarkStaysTheOrbitLetters() {
        val dark = shapes(drawable("ic_orbit_wordmark"))
        assertEquals(5, dark.size)
        assertEquals(dark, shapes(drawable("ic_orbit_wordmark_ink")))
    }

    @Test
    fun playStoreIconMeetsGooglesRules() {
        val image = picture("brand/play-store-icon-512.png")
        assertEquals(512, image.width)
        assertEquals(512, image.height)
        assertTrue("Google's limit is 1024 KB", File(root, "brand/play-store-icon-512.png").length() <= 1024 * 1024)
        for (x in listOf(0, 511)) for (y in listOf(0, 511)) {
            assertEquals("corners must be solid deep green", listOf(0x13, 0x39, 0x24, 0xFF), image.at(x, y))
        }
        val box = edges(image)
        val width = box[1] - box[0]
        val height = box[3] - box[2]
        assertEquals("star stays centred", 0.5, (box[0] + box[1]) / 2, 0.02)
        assertEquals("star stays centred", 0.5, (box[2] + box[3]) / 2, 0.02)
        assertTrue("star stays inside the adaptive safe zone", width < 66.0 / 72.0 && height < 66.0 / 72.0)
        assertTrue("star fills the tile without crowding the edges", width in 0.80..0.86 && height in 0.80..0.86)
        val stroke = strokes(drawable("ic_launcher_foreground")).first().toDouble()
        assertEquals("stroke stays the bold launcher width", 1.740, stroke, 0.001)
        // Circle and squircle masks show the middle of the icon; the points must not reach the rim.
        val cx = 255.5
        val cy = 255.5
        val rim = (0 until 512).flatMap { y -> (0 until 512).map { x -> x to y } }
            .filter { (x, y) -> gold(image.at(x, y)) }
            .maxOf { (x, y) -> hypot(x - cx, y - cy) }
        assertTrue("points stay clear of a circle mask", rim < 512 * 33.0 / 72.0)
    }

    @Test
    fun olderPhonesShowTheSameIconAsThePlayStore() {
        val store = edges(picture("brand/play-store-icon-512.png"))
        for ((density, px) in mapOf("mdpi" to 48, "hdpi" to 72, "xhdpi" to 96, "xxhdpi" to 144, "xxxhdpi" to 192)) {
            for (name in listOf("ic_launcher", "ic_launcher_round")) {
                val image = picture("app/src/main/res/mipmap-$density/$name.png")
                assertEquals(px, image.width)
                assertEquals(px, image.height)
                edges(image).zip(store).forEach { (here, there) -> assertEquals("$density $name", there, here, 1.5 / px) }
            }
        }
    }

    @Test
    fun theLauncherNameIsDeenBitesAndTheInstallIdIsUnchanged() {
        val manifest = File(root, "app/src/main/AndroidManifest.xml").readText()
        val strings = File(root, "app/src/main/res/values/strings.xml").readText()
        val gradle = File(root, "app/build.gradle.kts").readText()
        assertTrue(manifest.contains("android:label=\"@string/app_name\""))
        assertTrue(strings.contains(">DeenBites<"))
        assertTrue(gradle.contains("applicationId = \"com.devbangs.orbit\""))
        assertTrue(gradle.contains("namespace = \"com.devbangs.orbit\""))
    }
}
