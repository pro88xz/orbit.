package com.devbangs.orbit

import android.graphics.Bitmap
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

/** Makes real videos on a real Android and measures what came out. tiles.mp4 is six flat colours for 3 seconds, with a tone. */
@RunWith(AndroidJUnit4::class)
class VideoMakerTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val source: Uri by lazy {
        val f = File(app.cacheDir, "tiles.mp4")
        InstrumentationRegistry.getInstrumentation().context.assets.open("tiles.mp4").use { i -> f.outputStream().use { i.copyTo(it) } }
        Uri.fromFile(f)
    }

    private fun make(edit: VideoEdit): File = runBlocking {
        val began = System.currentTimeMillis()
        VideoMaker.make(app, source, edit) {}.also { Log.i("VideoMakerTest", "made ${it.length()} bytes in ${System.currentTimeMillis() - began} ms") }
    }

    private fun frame(file: File, ms: Long = 1000): Bitmap = MediaMetadataRetriever().run {
        setDataSource(file.path); getFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST)!!.also { release() }
    }

    /** The middle of each of the six tiles, two across and three down. */
    private fun tiles(b: Bitmap): List<Triple<Float, Float, Float>> = (0 until 6).map { i ->
        val x = b.width * (1 + 2 * (i % 2)) / 4; val y = b.height * (1 + 2 * (i / 2)) / 6
        var r = 0; var g = 0; var bl = 0
        for (dx in -4..4) for (dy in -4..4) { val p = b.getPixel(x + dx, y + dy); r += p shr 16 and 255; g += p shr 8 and 255; bl += p and 255 }
        Triple(r / 81f / 255f, g / 81f / 255f, bl / 81f / 255f)
    }

    private fun tracks(file: File): List<String> = MediaExtractor().run {
        setDataSource(file.path); List(trackCount) { getTrackFormat(it).getString(MediaFormat.KEY_MIME)!! }.also { release() }
    }

    /**
     * The editor shows a video with the look's numbers applied, so the finished one has to be the plain one with the
     * same numbers applied. Measured against a plain export, because an emulator reads the original's colours slightly
     * wrong on the way in, with a look or without.
     */
    @Test
    fun everyLookComesOutAsItWasShown() {
        val clip = VideoEdit(endMs = 500, sound = false)
        val plain = tiles(frame(make(clip), 200))
        (Look.entries.filter { it != Look.Original }.map { it to 1f } + (Look.Punch to 0.5f)).forEach { (look, strength) ->
            val edit = clip.copy(look = look, strength = strength)
            val out = make(edit)
            val off = tiles(frame(out, 200)).zip(plain).maxOf { (got, was) ->
                val want = edit.tint.apply(was.first, was.second, was.third)
                maxOf(abs(got.first - want.first), abs(got.second - want.second), abs(got.third - want.third))
            }
            Log.i("VideoMakerTest", "${look.label} at $strength is off by ${"%.3f".format(off)}")
            assertTrue("${look.label} is off by $off", off < 0.045f)
            out.delete()
        }
    }

    @Test
    fun wordsLandWhereTheyWerePut() {
        val out = make(VideoEdit(texts = listOf(TextItem("1", "IIIIIIIIII", TextCard.Light, x = 0.5f, y = 0.25f, size = 0.09f), TextItem("2", "I", TextCard.Dark, x = 0.2f, y = 0.8f, size = 0.12f))))
        val b = frame(out)
        fun lum(x: Float, y: Float): Int { val p = b.getPixel((x * b.width).toInt(), (y * b.height).toInt()); return ((p shr 16 and 255) * 30 + (p shr 8 and 255) * 59 + (p and 255) * 11) / 100 }
        val card = TextPainter.place(TextItem("1", "IIIIIIIIII", TextCard.Light, 0.5f, 0.25f, 0.09f), b.width.toFloat(), b.height.toFloat())
        val edge = card.width / b.width / 2
        assertTrue("the light card is there: ${lum(0.5f - edge + 0.02f, 0.25f)}", lum(0.5f - edge + 0.02f, 0.25f) > 215)
        assertTrue("and ends where it should", lum(0.5f - edge - 0.02f, 0.25f) < 215)
        val dark = TextPainter.place(TextItem("2", "I", TextCard.Dark, 0.2f, 0.8f, 0.12f), b.width.toFloat(), b.height.toFloat())
        assertTrue("the dark card is there", lum(0.2f - dark.width / b.width / 2 + 0.015f, 0.8f) < 40)
        out.delete()
    }

    @Test
    fun trimSoundAndSize() {
        val out = make(VideoEdit(startMs = 500, endMs = 2000, sound = false))
        val facts = videoFacts(app, Uri.fromFile(out))
        val was = videoFacts(app, source)
        assertEquals("length", 1500.0, facts.durationMs.toDouble(), 150.0)
        assertEquals("upright stays upright", was.width to was.height, facts.width to facts.height)
        assertEquals("only a picture", listOf("video/avc"), tracks(out))
        out.delete()
        val loud = make(VideoEdit(look = Look.Mono))
        assertEquals(setOf("video/avc", "audio/mp4a-latm"), tracks(loud).toSet())
        assertEquals("nothing lost at the end", was.durationMs.toDouble(), videoFacts(app, Uri.fromFile(loud)).durationMs.toDouble(), 150.0)
        loud.delete()
    }

    @Test
    fun leavingStopsTheWorkAndCleansUp() = runBlocking {
        VideoMaker.clear(app)
        val job = launch(Dispatchers.Default) { VideoMaker.make(app, source, VideoEdit(look = Look.Warm)) {} }
        kotlinx.coroutines.delay(400)
        job.cancelAndJoin()
        assertEquals("nothing left behind", 0, File(app.cacheDir, "made").listFiles().orEmpty().size)
        assertTrue("the original is untouched", File(source.path!!).length() > 0)
        // And the next one still works.
        assertFalse(make(VideoEdit(sound = false)).length() == 0L)
    }

    /** Runs the grain cleaner on a real graphics chip. It may smooth, but colours and places have to stay. */
    @Test
    fun cleaningKeepsThePicture() {
        val plain = tiles(frame(make(VideoEdit(sound = false))))
        val began = System.currentTimeMillis()
        val out = runBlocking { VideoMaker.make(app, source, VideoEdit(sound = false), grain = 5f) {} }
        Log.i("VideoMakerTest", "cleaned in ${System.currentTimeMillis() - began} ms")
        val off = tiles(frame(out)).zip(plain).maxOf { (got, was) -> maxOf(abs(got.first - was.first), abs(got.second - was.second), abs(got.third - was.third)) }
        assertTrue("off by $off", off < 0.03f)
        assertTrue(VideoGrain.looksRight(app, source, Uri.fromFile(out), 0, videoFacts(app, source).durationMs))
        out.delete()
    }
}
