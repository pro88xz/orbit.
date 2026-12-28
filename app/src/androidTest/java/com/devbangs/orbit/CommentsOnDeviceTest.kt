package com.devbangs.orbit

import android.content.Intent
import android.graphics.Bitmap
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.view.PixelCopy
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Opens and closes the comments over a video that is one solid colour, and measures how tall that colour is on screen
 * the whole time. On the way up it may only get smaller and on the way down only larger. It used to snap to its small
 * size, and on the way back jump past the end when the bar returned.
 */
@RunWith(AndroidJUnit4::class)
class CommentsOnDeviceTest {
    private val tools = InstrumentationRegistry.getInstrumentation()
    private val app = tools.targetContext
    private val reader = HandlerThread("reader").apply { start() }
    private lateinit var activity: MainActivity

    /** How much of the screen's height is the red video, from 0 to 100, down the left third where nothing is written. */
    private fun tall(): Int {
        val window = activity.window; val w = window.decorView.width; val h = window.decorView.height
        val strip = Bitmap.createBitmap(1, 200, Bitmap.Config.ARGB_8888)
        val done = CountDownLatch(1); var ok = false
        PixelCopy.request(window, android.graphics.Rect(w * 9 / 20, 0, w * 9 / 20 + 4, h), strip, { ok = it == PixelCopy.SUCCESS; done.countDown() }, Handler(reader.looper))
        done.await(3, TimeUnit.SECONDS)
        if (!ok) return -1
        fun red(y: Int) = strip.getPixel(0, y).let { (it shr 16 and 255) > 50 && (it shr 8 and 255) < 60 && (it and 255) < 60 }
        // One block from the top. A word of the header may cross it, which is a gap of a few rows. The hearts in an emoji
        // further down are red too, and those are a long way off.
        val from = (0 until 200).firstOrNull(::red) ?: return 0
        var last = from
        for (y in from until 200) if (red(y)) { if (y - last > 14) break; last = y }
        return (last - from + 1) / 2
    }

    /** Watches until [there] has held for a while. A clock would only measure how fast the computer is. */
    private fun film(there: (Int) -> Boolean, act: () -> Unit): List<Int> {
        val seen = ArrayList<Int>()
        act()
        val until = SystemClock.uptimeMillis() + 90_000
        var since = 0L
        while (SystemClock.uptimeMillis() < until) {
            val now = tall(); if (now < 0) continue
            seen += now
            if (!there(now)) since = 0L else if (since == 0L) since = SystemClock.uptimeMillis() else if (SystemClock.uptimeMillis() - since > 4000) break
        }
        return seen
    }

    @Test
    fun theVideoNeverJumps() {
        tools.uiAutomation.executeShellCommand("input keyevent KEYCODE_WAKEUP").close()
        tools.uiAutomation.executeShellCommand("wm dismiss-keyguard").close()
        SystemClock.sleep(1000)
        val f = File(app.cacheDir, "page_red.mp4").also { f -> tools.context.assets.open("page_red.mp4").use { i -> f.outputStream().use { i.copyTo(it) } } }
        val state = OrbitState().apply { posts = listOf(FeedPost("red", "", "", "", "0", "0", videoUrl = "file://${f.path}", width = 176, height = 320)); loadState = 2 }
        val stage = CommentStage()
        activity = tools.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        tools.runOnMainSync {
            activity.setContent { CompositionLocalProvider(LocalOrbitWindow provides rememberOrbitWindow(), LocalCommentStage provides stage) { OrbitShell(state, signedIn = false, themedDark = true) { HomeScreen(state) } } }
        }
        val until = SystemClock.uptimeMillis() + 40_000
        while (tall() < 60 && SystemClock.uptimeMillis() < until) SystemClock.sleep(300)
        SystemClock.sleep(8000)
        val full = tall()
        val up = film({ it < full * 6 / 10 }) { tools.runOnMainSync { state.commentsFor = state.posts[0] } }
        val small = tall()
        Log.i("FeedScroll", "comments: open ${stage.open}, taking ${stage.space} of ${activity.window.decorView.height}, posts ${state.commentsFor != null}")
        val down = film({ it >= full - 1 }) { tools.runOnMainSync { activity.onBackPressedDispatcher.onBackPressed() } }
        val again = tall()
        Log.i("FeedScroll", "comments: full $full, up ${up.distinct()}, small $small, down ${down.distinct()}, again $again, ${up.size + down.size} looks")
        assertTrue("it was read", up.size > 3 && down.size > 3)
        assertTrue("it makes room: $full to $small", small in 15..(full * 6 / 10))
        assertTrue("up: $up", up.zipWithNext().all { (a, b) -> b <= a + 1 })
        assertTrue("down: $down", down.zipWithNext().all { (a, b) -> b >= a - 1 })
        assertTrue("back to exactly where it was: $full and $again", kotlin.math.abs(again - full) <= 1)
        assertTrue(state.commentsFor == null)
    }
}
