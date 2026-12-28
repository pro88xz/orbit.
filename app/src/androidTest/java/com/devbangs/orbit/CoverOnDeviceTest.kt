package com.devbangs.orbit

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** three.mp4 is a second each of red, green and blue, with only one full frame at the start: the hardest kind to land in. */
@RunWith(AndroidJUnit4::class)
class CoverOnDeviceTest {
    private val tools = InstrumentationRegistry.getInstrumentation()
    private val app = tools.targetContext
    private val clip: File by lazy { File(app.cacheDir, "three.mp4").also { f -> tools.context.assets.open("three.mp4").use { i -> f.outputStream().use { i.copyTo(it) } } } }

    private fun colour(b: Bitmap, x: Int = b.width / 2, y: Int = b.height / 2): String = b.getPixel(x, y).let {
        val r = it shr 16 and 255; val g = it shr 8 and 255; val bl = it and 255
        when { r > 150 && g < 90 && bl < 90 -> "red"; g > 80 && r < 90 && bl < 90 -> "green"; bl > 150 && r < 90 && g < 90 -> "blue"; else -> "other $r $g $bl" }
    }

    @Test
    fun thePictureIsTheExactMoment() {
        File(app.cacheDir, "thumbs").deleteRecursively()
        val seen = listOf(null, 0, 900, 1100, 1900, 2100, 2900).map { it to VideoThumbs.load(app, "file://${clip.path}", it)?.let(::colour) }
        Log.i("CoverTest", "$seen")
        assertEquals(listOf(null to "red", 0 to "red", 900 to "red", 1100 to "green", 1900 to "green", 2100 to "blue", 2900 to "blue"), seen)
        assertEquals("the same from what was kept", "green", colour(VideoThumbs.load(app, "file://${clip.path}", 1100)!!))
    }

    @Test
    fun aTrimmedVideoStillShowsTheMomentThatWasPicked() {
        val edit = VideoEdit(startMs = 700, coverMs = 2300)
        val out = runBlocking { VideoMaker.make(app, Uri.fromFile(clip), edit.forFile) {} }
        val cover = edit.coverInPost(videoFacts(app, Uri.fromFile(clip)).durationMs)
        assertEquals(1600, cover)
        assertEquals("blue", colour(VideoThumbs.load(app, "file://${out.path}", cover)!!))
        out.delete()
    }

    @Test
    fun aFingerOnTheStripPicksIt() {
        tools.uiAutomation.executeShellCommand("input keyevent KEYCODE_WAKEUP").close()
        tools.uiAutomation.executeShellCommand("wm dismiss-keyguard").close()
        SystemClock.sleep(1500)
        var edit = VideoEdit()
        val activity = tools.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        tools.runOnMainSync { activity.setContent { OrbitTheme(true) { MaterialTheme(colorScheme = orbitColorScheme(OrbitTheme.colors)) { EditorScreen(Uri.fromFile(clip), edit, onChange = { edit = it }, onNext = {}, onClose = {}) } } } }
        SystemClock.sleep(12_000)
        val d = app.resources.displayMetrics.density
        fun shot(): Bitmap = tools.uiAutomation.takeScreenshot().copy(Bitmap.Config.ARGB_8888, false)
        val w = shot().width; val h = shot().height
        fun send(action: Int, x: Float, y: Float, down: Long) = tools.uiAutomation.injectInputEvent(MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }, true)
        fun until(what: String, ok: () -> Boolean) { val end = SystemClock.uptimeMillis() + 60_000; while (!ok()) { assertTrue("waited for $what, cover is ${edit.coverMs}", SystemClock.uptimeMillis() < end); SystemClock.sleep(300) } }
        // Cover is the last of five tools, along the bottom.
        var down = SystemClock.uptimeMillis()
        send(MotionEvent.ACTION_DOWN, w * 0.9f, h - 58 * d, down); SystemClock.sleep(60); send(MotionEvent.ACTION_UP, w * 0.9f, h - 58 * d, down)
        SystemClock.sleep(4000)
        assertEquals("looking is not choosing", null, edit.coverMs)
        // The strip sits just above the tools. Drag from its start to half way.
        val y = h - (OrbitSpace.xs.value * 2 + 4 + 48 + 6 + 16 + 4 + 8 + 8 + 32) * d
        down = SystemClock.uptimeMillis()
        send(MotionEvent.ACTION_DOWN, w * 0.12f, y, down)
        for (i in 1..10) { send(MotionEvent.ACTION_MOVE, w * (0.12f + 0.038f * i), y, down); SystemClock.sleep(50) }
        send(MotionEvent.ACTION_UP, w * 0.5f, y, down)
        until("the choice") { (edit.coverMs ?: 0) in 1300L..1700L }
        until("green on the stage") { colour(shot(), w / 2, h / 3) == "green" }
        SystemClock.sleep(1500)
        assertEquals("and it holds still", "green", colour(shot(), w / 2, h / 3))
        until("a strip that shows the video as it is") { shot().let { s -> colour(s, (w * 0.12f).toInt(), y.toInt()) == "red" && colour(s, w / 2, y.toInt()) == "green" && colour(s, (w * 0.88f).toInt(), y.toInt()) == "blue" } }
        File(app.cacheDir, "cover.png").outputStream().use { shot().compress(Bitmap.CompressFormat.PNG, 100, it) }
        Log.i("CoverTest", "picked ${edit.coverMs}")
        tools.runOnMainSync { activity.finish() }
    }
}
