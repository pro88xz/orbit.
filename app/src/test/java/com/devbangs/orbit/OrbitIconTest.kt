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

    private fun lime(pixel: List<Int>) = pixel[1] - pixel[2] > 60 && pixel[1] > 90 && pixel[3] > 128

    private fun edges(image: Picture): List<Double> {
        val lit = (0 until image.height).flatMap { y ->
            (0 until image.width).filter { x -> lime(image.at(x, y)) }.map { x -> x to y }
        }
        assertTrue("the Nalipo n must be drawn", lit.isNotEmpty())
        return listOf(lit.minOf { it.first }, lit.maxOf { it.first } + 1, lit.minOf { it.second }, lit.maxOf { it.second } + 1)
            .map { it.toDouble() / image.width }
    }

    private val densityHalves = mapOf("mdpi" to 2, "hdpi" to 3, "xhdpi" to 4, "xxhdpi" to 6, "xxxhdpi" to 8)

    @Test
    fun theNalipoArtworkIsOneImage() {
        val source = File(root, "brand/nalipo-w1.jpg")
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(source.readBytes())
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        assertEquals("the supplied W1 image is unchanged", "4913cb12cf7e1ef777652b4f26e20d9816e18513d3bd6e18cd0bb9627211bf66", digest)
        assertTrue(File(root, "app/src/main/res/values/ic_launcher_background.xml").readText().contains("#1B1B1B"))
        for (name in listOf("ic_launcher", "ic_launcher_round")) {
            val adaptive = File(root, "app/src/main/res/mipmap-anydpi-v26/$name.xml").readText()
            assertTrue(adaptive.contains("@drawable/ic_launcher_foreground"))
            assertTrue(adaptive.contains("@drawable/ic_launcher_monochrome"))
            assertTrue(adaptive.contains("@color/ic_launcher_background"))
        }
        for ((density, half) in densityHalves) {
            val px = 108 * half / 2
            val foreground = picture("app/src/main/res/drawable-$density/ic_launcher_foreground.png")
            val splash = picture("app/src/main/res/drawable-$density/ic_splash_icon.png")
            val mono = picture("app/src/main/res/drawable-$density/ic_launcher_monochrome.png")
            for (image in listOf(foreground, splash, mono)) {
                assertEquals("$density width", px, image.width)
                assertEquals("$density height", px, image.height)
                assertEquals("$density transparent corner", 0, image.at(0, 0)[3])
            }
            for (y in 0 until px) for (x in 0 until px) {
                val pixel = foreground.at(x, y)
                assertEquals("$density splash artwork", pixel, splash.at(x, y))
                assertEquals("$density themed silhouette", pixel[3], mono.at(x, y)[3])
                if (pixel[3] > 128) {
                    val distance = hypot(x + 0.5 - px / 2.0, y + 0.5 - px / 2.0)
                    assertTrue("$density artwork stays inside the adaptive safe zone", distance < px * 33.0 / 108.0)
                }
            }
            edges(foreground)
        }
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
            assertEquals("corners must be solid dark grey", listOf(0x1B, 0x1B, 0x1B, 0xFF), image.at(x, y))
        }
        val box = edges(image)
        assertEquals("n stays centred", 0.5, (box[0] + box[1]) / 2, 0.02)
        assertEquals("n stays centred", 0.5, (box[2] + box[3]) / 2, 0.02)
        assertTrue("n keeps the proportions of the supplied icon", box[1] - box[0] in 0.57..0.63 && box[3] - box[2] in 0.60..0.66)
    }

    @Test
    fun olderPhonesShowTheSameIconAsThePlayStore() {
        val store = edges(picture("brand/play-store-icon-512.png"))
        for ((density, half) in densityHalves) {
            val px = 48 * half / 2
            for (name in listOf("ic_launcher", "ic_launcher_round")) {
                val image = picture("app/src/main/res/mipmap-$density/$name.png")
                assertEquals(px, image.width)
                assertEquals(px, image.height)
                edges(image).zip(store).forEach { (here, there) -> assertEquals("$density $name", there, here, 1.5 / px) }
            }
        }
    }

    @Test
    fun theLauncherNameIsNalipoAndTheInstallIdIsUnchanged() {
        val manifest = File(root, "app/src/main/AndroidManifest.xml").readText()
        val strings = File(root, "app/src/main/res/values/strings.xml").readText()
        val gradle = File(root, "app/build.gradle.kts").readText()
        assertTrue(manifest.contains("android:label=\"@string/app_name\""))
        assertTrue(strings.contains(">Nalipo<"))
        assertTrue(gradle.contains("applicationId = \"com.devbangs.orbit\""))
        assertTrue(gradle.contains("namespace = \"com.devbangs.orbit\""))
    }
}
