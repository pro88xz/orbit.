package com.devbangs.orbit

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Reads real pictures with the phone's own reader: marks as faint as they come, and words that are not marks. */
@RunWith(AndroidJUnit4::class)
class OriginOnDeviceTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext

    private fun picture(name: String, seen: Int, size: Float, vararg lines: String): File {
        val b = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888); val c = Canvas(b)
        c.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 400f, 1920f, 0xFF31546B.toInt(), 0xFFD08A5A.toInt(), Shader.TileMode.CLAMP) })
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; alpha = seen; textSize = size }
        lines.forEachIndexed { i, t -> c.drawText(t, 80f, 500f + i * 360f, p) }
        return File(app.cacheDir, name).also { f -> f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 92, it) } }
    }

    private fun kind(f: File) = runBlocking { (WatermarkCheck.scan(app, Uri.fromFile(f)) as? WatermarkCheck.Result.Blocked)?.kind }

    @Test
    fun marksOnPhotos() {
        assertEquals(OriginSigns.Kind.Stock, kind(picture("a1.jpg", 150, 90f, "shutterstock", "shutterstock", "shutterstock")))
        assertEquals("faint", OriginSigns.Kind.Stock, kind(picture("a2.jpg", 90, 110f, "gettyimages")))
        assertEquals(OriginSigns.Kind.App, kind(picture("a3.jpg", 230, 60f, "TikTok", "@ama.k")))
        assertEquals("somebody's own words", null, kind(picture("a4.jpg", 255, 60f, "Follow me on TikTok", "Lumley beach")))
    }

    @Test
    fun aMarkOnAVideo() {
        val photo = runBlocking { PhotoFiles.take(app, Uri.fromFile(picture("b1.jpg", 200, 80f, "TikTok", "@ama.k"))) }!!
        val marked = runBlocking { VideoMaker.photos(app, PhotoPost(listOf(photo.copy(ms = 4000)))) {} }
        val began = System.currentTimeMillis()
        assertEquals(OriginSigns.Kind.App, kind(marked)); android.util.Log.i("OriginTest", "found in ${System.currentTimeMillis() - began} ms")
        val own = runBlocking { PhotoFiles.take(app, Uri.fromFile(picture("b2.jpg", 255, 80f, "Lumley beach"))) }!!
        val clean = runBlocking { VideoMaker.photos(app, PhotoPost(listOf(own.copy(ms = 4000)))) {} }
        assertEquals(null, kind(clean))
        marked.delete(); clean.delete()
    }
}
