package com.devbangs.orbit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.zip.InflaterInputStream
import kotlin.math.abs

/** The icon is one drawing. Every file comes from brand/make_icons.py, and these fail if one is changed by hand. */
class OrbitIconTest {
    private val root = listOf(File("."), File("..")).first { File(it, "brand/make_icons.py").isFile }
    private fun drawable(name: String) = File(root, "app/src/main/res/drawable/$name.xml").readText()
    private fun shapes(xml: String) = Regex("pathData=\"([^\"]+)\"").findAll(xml).map { it.groupValues[1] }.toList()
    private fun placement(xml: String) = Regex("android:(scale[XY]|translate[XY])=\"[^\"]+\"").findAll(xml).map { it.value }.toList()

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

    /** Where the wordmark's left, right, top and bottom edges fall, as a share of the picture. */
    private fun edges(image: Picture): List<Double> {
        val lit = (0 until image.height).flatMap { y ->
            (0 until image.width).filter { x -> image.at(x, y).let { it[1] > 128 && it[3] > 128 } }.map { x -> x to y }
        }
        return listOf(lit.minOf { it.first }, lit.maxOf { it.first } + 1, lit.minOf { it.second }, lit.maxOf { it.second } + 1)
            .map { it.toDouble() / image.width }
    }

    @Test
    fun everyWordmarkUsesTheSameShapes() {
        val icon = shapes(drawable("ic_launcher_foreground"))
        assertEquals(5, icon.size)
        for (name in listOf("ic_splash_icon", "ic_orbit_wordmark", "ic_orbit_wordmark_ink")) {
            assertEquals(name, icon, shapes(drawable(name)))
        }
        assertEquals(icon, Regex(" d=\"([^\"]+)\"").findAll(File(root, "brand/orbit-icon.svg").readText()).map { it.groupValues[1] }.toList())
    }

    @Test
    fun launchScreenMatchesTheIcon() {
        val icon = placement(drawable("ic_launcher_foreground"))
        assertEquals(4, icon.size)
        assertEquals(icon, placement(drawable("ic_splash_icon")))
    }

    @Test
    fun playStoreIconMeetsGooglesRules() {
        val image = picture("brand/play-store-icon-512.png")
        assertEquals(512, image.width)
        assertEquals(512, image.height)
        assertTrue("Google's limit is 1024 KB", File(root, "brand/play-store-icon-512.png").length() <= 1024 * 1024)
        for (x in listOf(0, 511)) for (y in listOf(0, 511)) {
            assertEquals("corners must be solid Void", listOf(0x0B, 0x0B, 0x0C, 0xFF), image.at(x, y))
        }
    }

    @Test
    fun theWordmarkKeepsItsSizeInTheLauncherAndThePlayStore() {
        val locked = listOf(0.0988, 0.9018, 0.3143, 0.6858)
        edges(picture("brand/play-store-icon-512.png")).zip(locked).forEach { (here, there) -> assertEquals(there, here, 1.01 / 512) }
        val placed = placement(drawable("ic_launcher_foreground")).associate { it.substringAfter(':').substringBefore('=') to it.split('"')[1].toDouble() }
        assertEquals(1.0, placed.getValue("scaleX"), 0.0)
        assertEquals(1.0, placed.getValue("scaleY"), 0.0)
        assertEquals(0.0, placed.getValue("translateX"), 0.05)
        assertEquals(0.0, placed.getValue("translateY"), 0.05)
    }

    @Test
    fun olderPhonesShowTheSameIconAsThePlayStore() {
        val store = edges(picture("brand/play-store-icon-512.png"))
        for ((density, px) in mapOf("mdpi" to 48, "hdpi" to 72, "xhdpi" to 96, "xxhdpi" to 144, "xxxhdpi" to 192)) {
            for (name in listOf("ic_launcher", "ic_launcher_round")) {
                val image = picture("app/src/main/res/mipmap-$density/$name.png")
                assertEquals(px, image.width)
                assertEquals(px, image.height)
                edges(image).zip(store).forEach { (here, there) -> assertEquals("$density $name", there, here, 1.01 / px) }
            }
        }
    }
}
