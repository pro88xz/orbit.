package com.devbangs.orbit

import com.devbangs.orbit.OriginSigns.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class OriginTest {
    @Test
    fun marksAreFoundOnThePicture() {
        listOf("TikTok", "TikTck", "TikTok @ama.k", "d TikTok", "CapCut", "KineMaster").forEach { assertEquals(it, Kind.App, OriginSigns.inLine(it)) }
        listOf("shutterstock", "shutterst0ck", "www.shutterstock.com · 1234567890", "gettyimages", "Getty Images", "iStock by Getty Images", "Credit: Getty Images", "Adobe Stock | #345678901", "alamy", "dreamstime.com", "depositphotos", "123RF", "shutterstock shutterstock shutterstock")
            .forEach { assertEquals(it, Kind.Stock, OriginSigns.inLine(it)) }
    }

    @Test
    fun talkingAboutAnAppIsNotItsMark() {
        listOf("Follow me on TikTok", "TikTok dance challenge", "My TikTok got banned", "Why I left Shutterstock", "Pexels Bakery", "How to sell on Adobe Stock in 2027", "Stock is running low", "New stock 2 for 1", "Tick tock", "Instagram @shop", "Freetown", "")
            .forEach { assertNull(it, OriginSigns.inLine(it)) }
    }

    @Test
    fun aMarkStaysAndAPosterDoesNot() {
        val mark = listOf("TikTok", "@ama.k"); val none = listOf("Lumley beach")
        assertEquals(Kind.App, OriginSigns.inFrames(listOf(mark, none, mark, none), video = true))
        assertNull("walked past once", OriginSigns.inFrames(listOf(none, mark, none, none), video = true))
        assertEquals("an end card", Kind.App, OriginSigns.inFrames(listOf(none, none, listOf("CapCut")), video = true))
        assertEquals("tiled over one picture", Kind.Stock, OriginSigns.inFrames(listOf(List(3) { "shutterstock" }, none, none), video = true))
        assertEquals("a photo has only one", Kind.Stock, OriginSigns.inFrames(listOf(listOf("gettyimages")), video = false))
    }

    @Test
    fun downloadsAreKnownByTheirNames() {
        listOf("pexels-ama-koroma-1234567.jpg", "pexels_videos_1409899 (1080p).mp4", "ama-k-Xy12-unsplash.jpg", "ama-k-unsplash (1).jpg", "shutterstock_123456.jpg", "GettyImages-12345.jpg", "iStock-12345.jpg", "istockphoto-1-612x612.jpg", "AdobeStock_1234.jpeg", "depositphotos_1-stock-photo.jpg", "mixkit-waves-1234.mp4")
            .forEach { assertEquals(it, Kind.Stock, OriginSigns.inName(it)) }
        assertEquals(Kind.App, OriginSigns.inName("ssstik.io_1234.mp4"))
        listOf("20261229_101500.mp4", "VID-20261229-WA0004.mp4", "orbit_20261229_101500.jpg", "1000012345.mp4", "IMG_2031.HEIC", "Stock check.mp4", "alma.jpg").forEach { assertNull(it, OriginSigns.inName(it)) }
    }

    @Test
    fun creditsInsideTheFileAreRead() {
        fun file(words: String) = ByteArray(5000) { (it * 7).toByte() } + words.toByteArray() + ByteArray(5000) { (it * 13).toByte() }
        assertEquals(Kind.Stock, OriginSigns.inFile(file("<photoshop:Credit>Getty Images</photoshop:Credit>")))
        assertEquals(Kind.Stock, OriginSigns.inFile(file("https://www.pexels.com/photo/1")))
        assertEquals("two bytes to a letter", Kind.Stock, OriginSigns.inFile(ByteArray(9) { 1 } + "Shutterstock".toByteArray(Charsets.UTF_16LE)))
        assertEquals(Kind.App, OriginSigns.inFile(file("vid:v09044g40000abc")))
        listOf("samsung SM-A175F", "Adobe Photoshop Lightroom", "Lavf61.7.100", "CapCut", "").forEach { assertNull(it, OriginSigns.inFile(file(it))) }
        // Ten megabytes of noise, the way a picture looks from inside.
        val noise = java.util.Random(7).let { r -> ByteArray(10_000_000).also(r::nextBytes) }; assertNull(OriginSigns.inFile(noise))
    }

    @Test
    fun peopleAreNeverToldWhichApp() {
        val names = Regex("tiktok|capcut|shutterstock|getty|pexels|instagram|youtube|snapchat", RegexOption.IGNORE_CASE)
        Kind.entries.forEach { assertFalse(names.containsMatchIn(WatermarkCheck.Result.Blocked(it).why)) }
        val root = listOf("src/main", "app/src/main").map { File(it) }.first { it.isDirectory }
        val told = root.walk().filter { it.extension in setOf("kt", "xml") && it.name != "WatermarkCheck.kt" }.flatMap { f -> f.readLines().filter { l -> Regex("\"[^\"]*(tiktok|capcut|shutterstock)[^\"]*\"", RegexOption.IGNORE_CASE).containsMatchIn(l) }.map { "${f.name}: ${it.trim()}" } }.toList()
        assertTrue(told.joinToString("\n"), told.isEmpty())
    }
}
