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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

/** Opens the real editor on a real Android, looks at the screen and puts a finger on it. */
@RunWith(AndroidJUnit4::class)
class EditorOnDeviceTest {
    private val tools = InstrumentationRegistry.getInstrumentation()
    private val app = tools.targetContext
    @Volatile private var edit = VideoEdit(look = Look.Mono, texts = listOf(TextItem("1", "Move me", TextCard.Light, 0.5f, 0.25f, 0.1f)))

    private fun shot(name: String): Bitmap = tools.uiAutomation.takeScreenshot().also { b ->
        File(app.cacheDir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }.copy(Bitmap.Config.ARGB_8888, false)

    private fun touch(action: Int, x: Float, y: Float, down: Long) {
        val e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
        tools.uiAutomation.injectInputEvent(e, true); e.recycle()
    }

    private fun until(what: String, seconds: Int, ok: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + seconds * 1000L
        while (!ok()) { assertTrue("waited $seconds s for $what", SystemClock.uptimeMillis() < end); SystemClock.sleep(500) }
    }

    /** How far a colour is from grey, over the lower part of the picture. */
    private fun colourfulness(b: Bitmap): Int {
        var most = 0
        for (i in 0 until 40) for (j in 0 until 20) {
            val p = b.getPixel(b.width * (30 + i) / 100, b.height * (45 + j) / 100)
            val r = p shr 16 and 255; val g = p shr 8 and 255; val bl = p and 255
            most = maxOf(most, maxOf(r, g, bl) - minOf(r, g, bl))
        }
        return most
    }

    @Test
    fun thePreviewShowsTheLookAndWordsFollowAFinger() {
        val f = File(app.cacheDir, "tiles.mp4")
        tools.context.assets.open("tiles.mp4").use { i -> f.outputStream().use { i.copyTo(it) } }
        val activity = tools.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        tools.runOnMainSync {
            activity.setContent {
                OrbitTheme(true) { MaterialTheme(colorScheme = orbitColorScheme(OrbitTheme.colors)) { EditorScreen(Uri.fromFile(f), edit, { edit = it }, {}, {}) } }
            }
        }
        // Grey tiles on screen, and not an empty stage: the light card is there and so is the picture behind it.
        until("the picture", 150) {
            val b = shot("editor-look")
            val bright = b.getPixel(b.width / 2, b.height / 2).let { (it shr 8 and 255) }
            bright > 40 && colourfulness(b) < 24
        }
        Log.i("EditorTest", "mono preview is at most ${colourfulness(shot("editor-look"))} away from grey")

        // The stage is as wide as the screen allows at this shape. Find the card by its colour and drag it down.
        val b = shot("editor-look")
        val x = b.width / 2f
        val y = (b.height / 10 until b.height / 2).first { row -> (-3..3).all { c -> val p = b.getPixel((x + b.width * 0.18f + c).toInt(), row); (p shr 16 and 255) > 225 && (p and 255) > 215 } } + b.width * 0.02f
        val began = edit.texts[0]
        val down = SystemClock.uptimeMillis()
        touch(MotionEvent.ACTION_DOWN, x, y, down)
        for (i in 1..12) { touch(MotionEvent.ACTION_MOVE, x + i * 3, y + i * b.height * 0.02f, down); SystemClock.sleep(60) }
        shot("editor-moving")
        touch(MotionEvent.ACTION_UP, x + 36, y + 12 * b.height * 0.02f, down)
        until("the words to move", 60) { edit.texts[0].y > began.y + 0.15f }
        Log.i("EditorTest", "moved from ${began.y} to ${edit.texts[0].y}")
        assertEquals("only the place changed", began.copy(x = edit.texts[0].x, y = edit.texts[0].y), edit.texts[0])
        assertTrue("sideways too", abs(edit.texts[0].x - began.x) < 0.2f)
        SystemClock.sleep(3000)
        shot("editor-moved")
        tools.runOnMainSync { activity.finish() }
    }

    @Test
    fun thePostScreenOpensWithTheChangesInPlace() {
        val f = File(app.cacheDir, "tiles.mp4")
        tools.context.assets.open("tiles.mp4").use { i -> f.outputStream().use { i.copyTo(it) } }
        val state = OrbitState()
        val activity = tools.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        tools.runOnMainSync {
            state.startEditing(Uri.fromFile(f))
            state.edit = edit
            state.editing = false
            state.postCaption = "Kept"
            activity.setContent { OrbitTheme(false) { MaterialTheme(colorScheme = orbitColorScheme(OrbitTheme.colors)) { CreateFlow(state) } } }
        }
        SystemClock.sleep(45_000)
        shot("post")
        // Back to the editor and forward again: nothing written or changed is lost.
        tools.runOnMainSync { state.editing = true }
        SystemClock.sleep(12_000)
        tools.runOnMainSync { state.editing = false }
        SystemClock.sleep(8_000)
        assertEquals("Kept", state.postCaption)
        assertEquals(edit, state.edit)
        tools.runOnMainSync { activity.finish() }
    }
}
