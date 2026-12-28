package com.devbangs.orbit

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class TemplatesOnDeviceTest {
    private val tools = InstrumentationRegistry.getInstrumentation()
    private val app = tools.targetContext
    private fun asset(name: String): Uri = Uri.fromFile(File(app.cacheDir, name).also { f -> tools.context.assets.open(name).use { i -> f.outputStream().use { i.copyTo(it) } } })

    /** three.mp4 is a second each of red, green and blue. So a frame says which moment of the original it is, and the card says whether the words are there. */
    @Test
    fun theFinishedVideoHasTheWordsAtTheirMoments() {
        val source = asset("three.mp4")
        // Kept from 0.5 s to 3 s. The light card is there from 1.5 s to 2.5 s of the original, which is 1.0 to 2.0 of the result.
        val edit = VideoEdit(startMs = 500, texts = listOf(TextItem("1", "Now", TextCard.Light, 0.5f, 0.25f, 0.12f, fromMs = 1500, toMs = 2500), TextItem("template-story-0", "", TextCard.Light, 0.5f, 0.7f, ask = "Name your story")))
        val out = runBlocking { VideoMaker.make(app, source, edit.forFile) {} }
        val r = MediaMetadataRetriever().apply { setDataSource(out.path) }
        val seen = listOf(100L, 300, 700, 900, 1100, 1250, 1450, 1550, 1700, 1900, 2150, 2350).map { ms ->
            val b = r.getFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST)!!
            fun bright(x: Float, y: Float) = b.getPixel((b.width * x).toInt(), (b.height * y).toInt()).let { minOf(it shr 16 and 255, it shr 8 and 255, it and 255) > 170 }
            // Just inside the card's left edge, clear of the letters.
            val card = TextPainter.place(edit.texts[0], b.width.toFloat(), b.height.toFloat()); val x = 0.5f - card.width / b.width / 2 + 0.02f
            val colour = b.getPixel(b.width / 2, b.height / 2).let { val c = listOf(it shr 16 and 255, it shr 8 and 255, it and 255); listOf("red", "green", "blue")[c.indexOf(c.max())] }
            assertTrue("a suggestion got into the video at $ms", (30..70).none { bright(it / 100f, 0.7f) })
            Triple(ms, colour, bright(x, 0.25f))
        }
        r.release()
        Log.i("TemplatesTest", "$seen")
        assertEquals("the right part of the original", listOf("red", "red", "green", "green", "green", "green", "green", "blue", "blue", "blue", "blue", "blue"), seen.map { it.second })
        assertEquals("the words", listOf(false, false, false, false, false, true, true, true, true, false, false, false).drop(5).take(4), seen.drop(5).take(4).map { it.third })
        assertTrue("not before", seen.take(4).none { it.third }); assertTrue("and not after", seen.takeLast(2).none { it.third })
        out.delete()
    }

    private fun all(node: AccessibilityNodeInfo?): List<AccessibilityNodeInfo> = if (node == null) emptyList() else listOf(node.also { it.refresh() }) + (0 until node.childCount).flatMap { all(node.getChild(it)) }
    private fun see(what: String): AccessibilityNodeInfo? = all(tools.uiAutomation.rootInActiveWindow).firstOrNull { it.text?.toString() == what || it.contentDescription?.toString() == what }
    private fun shot(name: String) = tools.uiAutomation.takeScreenshot().let { b -> File(app.cacheDir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun until(what: String, ok: () -> Boolean) { val end = SystemClock.uptimeMillis() + 60_000; while (!ok()) { if (SystemClock.uptimeMillis() > end) { shot("captions-stuck"); fail("waited for $what, but saw " + all(tools.uiAutomation.rootInActiveWindow).mapNotNull { it.text ?: it.contentDescription }) }; SystemClock.sleep(150) } }
    private fun touch(x: Float, y: Float) { val down = SystemClock.uptimeMillis(); listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { a -> tools.uiAutomation.injectInputEvent(MotionEvent.obtain(down, SystemClock.uptimeMillis(), a, x, y, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }, true); SystemClock.sleep(60) } }
    private fun tap(what: String) { until(what) { see(what) != null }; val r = Rect().also { see(what)!!.getBoundsInScreen(it) }; touch(r.exactCenterX(), r.exactCenterY()) }

    @Test
    fun aTemplateIsPutOnAndItsWordsWritten() {
        tools.uiAutomation.executeShellCommand("input keyevent KEYCODE_WAKEUP").close(); tools.uiAutomation.executeShellCommand("wm dismiss-keyguard").close()
        SystemClock.sleep(1500)
        var edit = VideoEdit(); val long = asset("long.mp4")
        val activity = tools.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        tools.runOnMainSync { activity.setContent { OrbitTheme(true) { MaterialTheme(colorScheme = orbitColorScheme(OrbitTheme.colors)) { EditorScreen(long, edit, onChange = { edit = it }, onNext = {}, onClose = {}) } } } }
        tap("Templates"); tap("Story")
        until("the template") { edit.template == Template.Story }
        SystemClock.sleep(1500); shot("captions-list")
        // The first suggestion sits a fifth of the way down the picture for the first six seconds.
        val stage = Rect().also { r -> all(tools.uiAutomation.rootInActiveWindow).first { it.contentDescription?.contains("Name your story") == true }.getBoundsInScreen(r) }
        touch(stage.exactCenterX(), stage.top + stage.height() * 0.2f)
        until("the writing") { see("Done") != null }
        tools.sendStringSync("My first shop")
        SystemClock.sleep(800); shot("captions-typing")
        tap("Done")
        until("the words") { edit.said.map { it.text } == listOf("My first shop") }
        assertEquals("only what was written goes in", 1, edit.forFile.texts.size); assertEquals("the others still wait", 3, edit.texts.size)
        SystemClock.sleep(1000); shot("captions-feed")
        tools.runOnMainSync { activity.finish() }
    }
}
