package com.devbangs.orbit

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.media.MediaExtractor
import android.media.MediaFormat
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
import kotlin.math.abs

/** turned.mp4 is stored sideways and marked to be turned, as phones do. chat.mp4 uses the older colours chat apps use, and has no sound.
 * Both have a fine pattern along two edges, because Orbit turns down a picture with nothing sharp in it. */
@RunWith(AndroidJUnit4::class)
class LayoutOnDeviceTest {
    private val tools = InstrumentationRegistry.getInstrumentation()
    private val app = tools.targetContext
    private fun clip(name: String, sound: Boolean = false, panX: Float = 0.5f, panY: Float = 0.5f): LaidClip {
        val uri = Uri.fromFile(File(app.cacheDir, name).also { f -> tools.context.assets.open(name).use { i -> f.outputStream().use { i.copyTo(it) } } })
        return LaidClip(uri.toString(), videoFacts(app, uri), sound, panX, panY)
    }
    private fun frame(path: String): Bitmap = MediaMetadataRetriever().run { setDataSource(path); getFrameAtTime(500_000, MediaMetadataRetriever.OPTION_CLOSEST)!!.also { release() } }
    private fun Bitmap.rgb(x: Float, y: Float) = getPixel((x * width).toInt().coerceIn(0, width - 1), (y * height).toInt().coerceIn(0, height - 1)).let { listOf(it shr 16 and 255, it shr 8 and 255, it and 255) }

    /** Every place has to show the framed part of its own clip, the right way up. */
    private fun check(layout: ClipLayout) {
        val began = System.currentTimeMillis()
        val out = runBlocking { VideoMaker.together(app, layout) {} }
        val facts = videoFacts(app, Uri.fromFile(out))
        Log.i("LayoutTest", "${layout.split} made $facts in ${System.currentTimeMillis() - began} ms")
        assertEquals("1080 by 1920", 1080 to 1920, facts.width to facts.height)
        assertEquals("as long as the shortest", layout.lengthMs.toDouble(), facts.durationMs.toDouble(), 160.0)
        val got = frame(out.path)
        File(app.cacheDir, "layout-${layout.split.name}.png").outputStream().use { got.compress(Bitmap.CompressFormat.PNG, 100, it) }
        layout.split.cells.map { it.inset }.zip(layout.clips.filterNotNull()).forEachIndexed { n, (cell, clip) ->
            val was = frame(Uri.parse(clip.uri).path!!)
            val part = ClipLayout.frame(was.width.toFloat() / was.height, cell.aspect, clip.panX, clip.panY)
            var worst = 0; var off = 0; var all = 0
            for (i in 1..19) for (j in 1..19) {
                val a = got.rgb(cell.x + cell.w * i / 20f, cell.y + cell.h * j / 20f); val b = was.rgb(part.left + (part.right - part.left) * i / 20f, part.top + (part.bottom - part.top) * j / 20f)
                val d = a.zip(b).maxOf { (x, y) -> abs(x - y) }; all++; if (d > 32) off++; worst = maxOf(worst, d)
            }
            Log.i("LayoutTest", "${layout.split} place $n: $off of $all points off, worst $worst")
            assertTrue("place $n shows its own clip: $off of $all points are off", off <= all / 12)
        }
        val x = MediaExtractor().apply { setDataSource(out.path) }
        assertEquals("sound", layout.clips.any { it!!.sound }, (0 until x.trackCount).any { x.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/") }); x.release()
        // A fine dark line keeps the clips apart, the same as in the preview.
        assertTrue("the line", got.rgb(0.25f, 0.5f).max() < 90)
        out.delete()
    }

    @Test
    fun twoClipsOnOneScreen() = check(ClipLayout(ScreenSplit.Stacked, listOf(clip("tiles.mp4", panY = 0f), clip("turned.mp4", sound = true, panY = 0.8f))))

    @Test
    fun threeClipsOnOneScreen() = check(ClipLayout(ScreenSplit.OneAndTwo, listOf(clip("turned.mp4"), clip("chat.mp4"), clip("tiles.mp4", panY = 1f))))

    private fun all(node: AccessibilityNodeInfo?): List<AccessibilityNodeInfo> = if (node == null) emptyList() else listOf(node.also { it.refresh() }) + (0 until node.childCount).flatMap { all(node.getChild(it)) }
    private fun see(what: String): AccessibilityNodeInfo? = all(tools.uiAutomation.rootInActiveWindow).firstOrNull { it.text?.toString() == what || it.contentDescription?.toString() == what }
    private fun shot(name: String): Bitmap = tools.uiAutomation.takeScreenshot().copy(Bitmap.Config.ARGB_8888, false).also { b -> File(app.cacheDir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun until(what: String, seconds: Int = 60, ok: () -> Boolean) { val end = SystemClock.uptimeMillis() + seconds * 1000; while (!ok()) { if (SystemClock.uptimeMillis() > end) { shot("captions-stuck"); fail("waited for $what, but saw " + all(tools.uiAutomation.rootInActiveWindow).mapNotNull { it.text ?: it.contentDescription }) }; SystemClock.sleep(200) } }
    private fun tap(what: String) { until(what) { see(what) != null }; val r = Rect().also { see(what)!!.getBoundsInScreen(it) }; val down = SystemClock.uptimeMillis(); listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { a -> tools.uiAutomation.injectInputEvent(MotionEvent.obtain(down, SystemClock.uptimeMillis(), a, r.exactCenterX(), r.exactCenterY(), 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }, true); SystemClock.sleep(60) } }

    @Test
    fun aLayoutOpensInTheEditor() {
        tools.uiAutomation.executeShellCommand("input keyevent KEYCODE_WAKEUP").close(); tools.uiAutomation.executeShellCommand("wm dismiss-keyguard").close()
        SystemClock.sleep(1500)
        val state = OrbitState(); val first = clip("turned.mp4", sound = true, panY = 0f); val second = clip("chat.mp4", panY = 1f)
        val layout = ClipLayout(ScreenSplit.Stacked, listOf(first, second))
        val activity = tools.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        tools.runOnMainSync {
            state.layout = layout; state.layoutOpen = true
            activity.setContent { OrbitTheme(true) { MaterialTheme(colorScheme = orbitColorScheme(OrbitTheme.colors)) { CreateFlow(state); Notice.Host() } } }
        }
        until("both clips") { see("Clip 1") != null && see("Clip 2") != null }
        SystemClock.sleep(6000)
        // The preview has to frame each clip as the finished video will.
        val b = shot("captions-typing")
        listOf(first to "Clip 1", second to "Clip 2").forEach { (clip, name) ->
            val r = Rect().also { see(name)!!.getBoundsInScreen(it) }; val was = frame(Uri.parse(clip.uri).path!!)
            val part = ClipLayout.frame(was.width.toFloat() / was.height, layout.split.cells[0].inset.aspect, clip.panX, clip.panY)
            val off = (3..17).flatMap { i -> (3..14).map { j -> i to j } }.count { (i, j) ->
                val got = b.getPixel(r.left + r.width() * i / 20, r.top + r.height() * j / 20).let { listOf(it shr 16 and 255, it shr 8 and 255, it and 255) }
                got.zip(was.rgb(part.left + (part.right - part.left) * i / 20f, part.top + (part.bottom - part.top) * j / 20f)).maxOf { (x, y) -> abs(x - y) } > 45
            }
            Log.i("LayoutTest", "preview of $name: $off of 180 off"); assertTrue("$name is framed right: $off of 180 off", off < 24)
        }
        // A clip with nothing sharp in it is turned down, and the screen says so.
        tools.runOnMainSync { state.layoutOpen = false }; SystemClock.sleep(800)
        tools.runOnMainSync { state.layout = layout.copy(clips = listOf(first, clip("tiles.mp4"))); state.layoutOpen = true }
        tap("Next")
        until("the reason", 300) { all(tools.uiAutomation.rootInActiveWindow).any { it.text?.startsWith("Clip 2: ") == true } }
        tools.runOnMainSync { state.layoutOpen = false }; SystemClock.sleep(800)
        tools.runOnMainSync { state.layout = layout; state.layoutOpen = true }
        tap("Next")
        until("the editor", 500) { state.editing && state.pickedVideo != null }
        until("the editor's tools") { see("Templates") != null }
        SystemClock.sleep(2500); shot("captions-list")
        tools.runOnMainSync { state.layoutOpen = true }
        until("the clips again") { see("Clip 1") != null }
        tools.runOnMainSync { state.dropPicked(); activity.finish() }
        SystemClock.sleep(1500)
        assertEquals("nothing left behind", 0, File(app.cacheDir, "made").listFiles().orEmpty().size)
    }
}
