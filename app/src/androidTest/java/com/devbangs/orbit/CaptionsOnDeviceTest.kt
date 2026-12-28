package com.devbangs.orbit

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Writes captions and watches them on a real screen, finding things the way a screen reader does. */
@RunWith(AndroidJUnit4::class)
class CaptionsOnDeviceTest {
    private val tools = InstrumentationRegistry.getInstrumentation()
    private val app = tools.targetContext
    private fun asset(name: String): Uri = Uri.fromFile(File(app.cacheDir, name).also { f -> tools.context.assets.open(name).use { i -> f.outputStream().use { i.copyTo(it) } } })

    private fun open(content: @Composable () -> Unit): MainActivity {
        tools.uiAutomation.executeShellCommand("input keyevent KEYCODE_WAKEUP").close()
        tools.uiAutomation.executeShellCommand("wm dismiss-keyguard").close()
        SystemClock.sleep(1500)
        val activity = tools.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        tools.runOnMainSync { activity.setContent { OrbitTheme(true) { MaterialTheme(colorScheme = orbitColorScheme(OrbitTheme.colors)) { content() } } } }
        return activity
    }

    private fun all(node: AccessibilityNodeInfo?): List<AccessibilityNodeInfo> = if (node == null) emptyList() else listOf(node.also { it.refresh() }) + (0 until node.childCount).flatMap { all(node.getChild(it)) }
    private fun see(what: String): AccessibilityNodeInfo? = all(tools.uiAutomation.rootInActiveWindow).firstOrNull { it.text?.toString() == what || it.contentDescription?.toString() == what }
    /** Everything on screen, read once, because words change between one look and the next. */
    private fun texts(): Set<String> = all(tools.uiAutomation.rootInActiveWindow).mapNotNull { it.text?.toString() }.toSet()
    private fun until(what: String, seconds: Int = 60, ok: () -> Boolean) { val end = SystemClock.uptimeMillis() + seconds * 1000; while (!ok()) { if (SystemClock.uptimeMillis() > end) { shot("captions-stuck"); fail("waited for $what, but saw " + all(tools.uiAutomation.rootInActiveWindow).mapNotNull { it.text ?: it.contentDescription }) }; SystemClock.sleep(120) } }
    private fun tap(what: String) {
        until(what) { see(what) != null }
        val r = Rect().also { see(what)!!.getBoundsInScreen(it) }; val down = SystemClock.uptimeMillis()
        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { a ->
            tools.uiAutomation.injectInputEvent(MotionEvent.obtain(down, SystemClock.uptimeMillis(), a, r.exactCenterX(), r.exactCenterY(), 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }, true); SystemClock.sleep(60)
        }
    }
    private fun shot(name: String) = tools.uiAutomation.takeScreenshot().let { b -> File(app.cacheDir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }

    @Test
    fun aLineTakesTheTimeThatWasPlayed() {
        var written: List<CaptionLine>? = null
        val long = asset("long.mp4")
        val activity = open { CaptionsScreen(long, VideoEdit(endMs = 14_000), emptyList(), onDone = { lines, _ -> written = lines; true }, onClose = {}) }
        until("the video") { see("Pause") != null }
        SystemClock.sleep(1300)
        // Touching the field makes the video wait.
        tap("Type what was said")
        until("the video to wait") { see("Play") != null }
        tools.sendStringSync("Hello there")
        until("the words over the video") { all(tools.uiAutomation.rootInActiveWindow).count { it.text?.toString() == "Hello there" } >= 2 }
        shot("captions-typing")
        tap("Add")
        until("it to play on") { see("Pause") != null }
        until("the line in the list") { see("Delete this line") != null }
        until("the end of the part that is kept") { see("Play") != null && see("00:14") != null }
        shot("captions-list")
        tap("Done")
        until("Done") { written != null }
        Log.i("CaptionsTest", "$written")
        val line = written!!.single()
        assertEquals("Hello there", line.text)
        assertTrue("from where it began to where it waited: $line", line.startMs == 0L && line.endMs in 600L..13_000L)
        tools.runOnMainSync { activity.finish() }
    }

    @Test
    fun peopleWatchingSeeThemAndCanSwitchThemOff() {
        val state = OrbitState()
        val post = FeedPost("ama", "", "", "A caption of two words", "0", "0", videoUrl = asset("tiles.mp4").toString(), id = "x", captions = listOf(CaptionLine(0, 1400, "First words"), CaptionLine(1500, 3000, "Then these")))
        tools.runOnMainSync { Comfort.Captions.set(app, true) }
        val activity = open { FeedPager(state, listOf(post)) }
        until("the first line") { see("First words") != null }
        until("the second") { texts().let { "Then these" in it && "First words" !in it } }
        shot("captions-feed")
        // It plays round again, so they come back, unless they are switched off.
        until("the first again") { see("First words") != null }
        tools.runOnMainSync { Comfort.Captions.set(app, false) }
        until("none") { texts().none { it == "First words" || it == "Then these" } }
        repeat(12) { assertTrue("they stay off", texts().let { "ama" in it && "First words" !in it && "Then these" !in it }); SystemClock.sleep(150) }
        tools.runOnMainSync { Comfort.Captions.set(app, true) }
        until("them back") { see("First words") != null || see("Then these") != null }
        tools.runOnMainSync { activity.finish() }
    }
}
