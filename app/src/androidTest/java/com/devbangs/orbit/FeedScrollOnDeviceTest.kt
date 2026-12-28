package com.devbangs.orbit

import android.content.Intent
import android.graphics.Bitmap
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import android.view.PixelCopy
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Six videos, each one solid colour, so every pixel says which video it came from. The screen is read all through real
 * swipes. Going down the screen the videos have to come one after the other in feed order. A flash of the last video on
 * the next page breaks that. The feed before this one drew red under green, two pages late, and came to rest on it.
 */
@RunWith(AndroidJUnit4::class)
class FeedScrollOnDeviceTest {
    private val tools = InstrumentationRegistry.getInstrumentation()
    private val app = tools.targetContext
    private val names = listOf("red", "green", "blue", "yellow", "cyan", "magenta")
    private val reader = HandlerThread("reader").apply { start() }
    private lateinit var activity: MainActivity
    @Volatile private var looks = 0
    private val state = OrbitState()

    private fun page(p: Int): Int? {
        val r = (p shr 16 and 255) > 110; val g = (p shr 8 and 255) > 110; val b = (p and 255) > 110
        return when { r && !g && !b -> 0; !r && g && !b -> 1; !r && !g && b -> 2; r && g && !b -> 3; !r && g && b -> 4; r && !g && b -> 5; else -> null }
    }

    /** Which videos are on screen from top to bottom, read in a strip clear of the words and buttons. [BLACK] is a page with nothing on it. */
    private fun look(): List<Int> {
        val window = activity.window
        val strip = Bitmap.createBitmap(1, 60, Bitmap.Config.ARGB_8888)
        val w = window.decorView.width; val h = window.decorView.height
        val done = CountDownLatch(1); var ok = false
        PixelCopy.request(window, android.graphics.Rect(w / 4, h / 8, w / 4 + 4, h * 3 / 4), strip, { ok = it == PixelCopy.SUCCESS; done.countDown() }, Handler(reader.looper))
        done.await(3, TimeUnit.SECONDS)
        if (!ok) return emptyList()
        val rows = (0 until 60).map { page(strip.getPixel(0, it)) ?: BLACK }
        // A row or two where pages meet is the rounded corner. A fifth of the strip is a page with nothing on it.
        val black = rows.count { it == BLACK } > 12
        return rows.fold(emptyList<Int>()) { all, n -> if (all.lastOrNull() == n) all else all + n }.filter { it != BLACK || black }
    }

    private fun touch(action: Int, down: Long, y: Float) {
        val e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, activity.window.decorView.width * 0.45f, y, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
        tools.uiAutomation.injectInputEvent(e, action == MotionEvent.ACTION_DOWN)
        e.recycle()
    }

    private fun swipeUp(ms: Long) {
        val h = activity.window.decorView.height.toFloat()
        val down = SystemClock.uptimeMillis()
        touch(MotionEvent.ACTION_DOWN, down, h * 0.7f)
        val steps = 8
        for (i in 1..steps) { SystemClock.sleep(ms / steps); touch(MotionEvent.ACTION_MOVE, down, h * (0.7f - 0.45f * i / steps)) }
        touch(MotionEvent.ACTION_UP, down, h * 0.25f)
    }

    @Before
    fun open() {
        tools.uiAutomation.executeShellCommand("input keyevent KEYCODE_WAKEUP").close()
        tools.uiAutomation.executeShellCommand("wm dismiss-keyguard").close()
        SystemClock.sleep(1000)
        val posts = names.map { n ->
            val f = File(app.cacheDir, "page_$n.mp4").also { f -> tools.context.assets.open("page_$n.mp4").use { i -> f.outputStream().use { i.copyTo(it) } } }
            FeedPost(n, "", "", "", "0", "0", videoUrl = "file://${f.path}", width = 360, height = 640)
        }
        activity = tools.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        tools.runOnMainSync { activity.setContent { OrbitTheme(true) { MaterialTheme(colorScheme = orbitColorScheme(OrbitTheme.colors)) { FeedPager(state, posts) } } } }
        val until = SystemClock.uptimeMillis() + 40_000
        while (look() != listOf(0) && SystemClock.uptimeMillis() < until) SystemClock.sleep(200)
        // Time to read the first video, as a person would take. The pages after it get their pictures meanwhile.
        SystemClock.sleep(12_000)
    }

    /** Swipes [times] with [rest] between, reading the screen the whole way. Returns everything that was seen. */
    private fun travel(times: Int, swipeMs: Long, rest: Long): List<List<Int>> {
        looks = 0
        val seen = java.util.Collections.synchronizedList(ArrayList<List<Int>>())
        var going = true
        val watcher = Thread { while (going) { val now = look(); if (now.isNotEmpty()) looks++; if (now.isNotEmpty() && seen.lastOrNull() != now) seen.add(now) } }.apply { start() }
        repeat(times) { swipeUp(swipeMs); SystemClock.sleep(rest) }
        val until = SystemClock.uptimeMillis() + 15_000
        // It moves on by itself, or it doesn't, but it has to come to rest on one of them.
        while (look().let { it.size != 1 || it[0] == BLACK } && SystemClock.uptimeMillis() < until) SystemClock.sleep(200)
        SystemClock.sleep(1000)
        going = false
        watcher.join()
        return seen
    }

    private fun check(what: String, seen: List<List<Int>>) {
        val told = seen.joinToString(" | ") { s -> s.joinToString("/") { if (it == BLACK) "black" else names[it] } }
        Log.i("FeedScroll", "$what, $looks looks: $told")
        assertTrue("$what: the screen was never read", looks > 5)
        val broken = seen.filter { s -> s.filter { it != BLACK }.zipWithNext().any { (a, b) -> b != a + 1 } }
        assertTrue("$what: a page showed another page's video\n$told", broken.isEmpty())
        assertTrue("$what: the feed moved\n$told", seen.flatten().max() >= 1)
        assertTrue("$what: it comes to rest on a video\n$told", seen.last().let { it.size == 1 && it[0] != BLACK })
        Log.i("FeedScroll", "$what: black in ${seen.count { BLACK in it }} of ${seen.size} different views")
    }

    @Test
    fun aSlowSwipeNeverShowsAnotherVideo() = check("slow", travel(4, 500, 2500))

    @Test
    fun fastSwipesNeverShowAnotherVideo() = check("fast", travel(5, 130, 700))

    private companion object { const val BLACK = -1 }

    /** Undo in Discover, an alert and a video opened from a profile all name the video they want. */
    @Test
    fun aVideoAskedForByNameComesUp() {
        for (i in listOf(3, 1, 5, 0)) {
            tools.runOnMainSync { state.startKey = "file://${File(app.cacheDir, "page_${names[i]}.mp4").path}" }
            val until = SystemClock.uptimeMillis() + 20_000
            while (look() != listOf(i) && SystemClock.uptimeMillis() < until) SystemClock.sleep(150)
            assertTrue("${names[i]} was asked for, and the screen shows ${look().map { names.getOrNull(it) ?: "black" }}", look() == listOf(i))
        }
    }
}
