package com.devbangs.orbit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

/** Makes real videos from photos on a real encoder, and looks at them. */
@RunWith(AndroidJUnit4::class)
class PhotosOnDeviceTest {
    private val app: Context = ApplicationProvider.getApplicationContext()

    private fun photo(colour: Int, w: Int = 1080, h: Int = 1920, ms: Int = 1000): Photo = runBlocking {
        val from = File(app.cacheDir, "p$colour.jpg")
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(colour) }.let { b -> from.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 95, it) } }
        PhotoFiles.take(app, Uri.fromFile(from))!!.copy(ms = ms)
    }

    private fun looks(file: File, atMs: Long, x: Float = 0.5f, y: Float = 0.5f): Int {
        val r = MediaMetadataRetriever()
        try { r.setDataSource(file.path); val b = r.getFrameAtTime(atMs * 1000, MediaMetadataRetriever.OPTION_CLOSEST)!!; return b.getPixel((b.width * x).toInt(), (b.height * y).toInt()) } finally { r.release() }
    }

    private fun assertLike(what: String, want: Int, got: Int) = assertTrue("$what: ${Integer.toHexString(got)}", abs(Color.red(want) - Color.red(got)) < 40 && abs(Color.green(want) - Color.green(got)) < 40 && abs(Color.blue(want) - Color.blue(got)) < 40)

    @Test
    fun photosBecomeAVideoInTheirOrderAndForTheirTime() {
        for (moving in listOf(true, false)) {
            val post = PhotoPost(listOf(photo(Color.RED), photo(Color.GREEN, ms = 2000), photo(Color.BLUE, 1600, 1200)), moving)
            val file = runBlocking { VideoMaker.photos(app, post) {} }
            val facts = videoFacts(app, Uri.fromFile(file))
            assertTrue("moving $moving lasts ${facts.durationMs}", abs(facts.durationMs - 4000) < 150)
            assertEquals("upright", 9f / 16f, facts.aspect, 0.01f)
            assertLike("first", Color.RED, looks(file, 400)); assertLike("second", Color.GREEN, looks(file, 1900)); assertLike("third", Color.BLUE, looks(file, 3700))
            assertLike("a wide photo is whole, with Void above it", Color.rgb(11, 11, 12), looks(file, 3700, y = 0.1f))
            // And it goes through the editor's own maker with a look and words, like any video.
            val done = runBlocking { VideoMaker.make(app, Uri.fromFile(file), VideoEdit(look = Look.Mono, texts = listOf(TextItem("1", "Hello")))) {} }
            looks(done, 400, y = 0.8f).let { assertTrue("grey: ${Integer.toHexString(it)}", abs(Color.red(it) - Color.green(it)) < 30 && abs(Color.green(it) - Color.blue(it)) < 30) }
            assertTrue(abs(videoFacts(app, Uri.fromFile(done)).durationMs - 4000) < 200)
            file.delete(); done.delete()
        }
    }

    @Test
    fun tenLargePhotosFitInMemoryAndInWhatOrbitTakes() {
        val post = PhotoPost((0 until 10).map { photo(Color.rgb(20 * it, 120, 250 - 20 * it), 3000, 4000) })
        val began = System.currentTimeMillis()
        val file = runBlocking { VideoMaker.photos(app, post) {} }
        android.util.Log.i("PhotosTest", "ten photos took ${System.currentTimeMillis() - began} ms, ${file.length() / 1024} KB")
        assertTrue(file.length() < SupabaseApi.MAX_VIDEO_BYTES); assertTrue(abs(videoFacts(app, Uri.fromFile(file)).durationMs - 10_000) < 200)
        file.delete()
    }
}
