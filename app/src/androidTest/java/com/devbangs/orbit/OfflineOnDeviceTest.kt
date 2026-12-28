package com.devbangs.orbit

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.security.NetworkSecurityPolicy
import android.util.Log
import android.view.PixelCopy
import androidx.activity.compose.setContent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Watches two videos with a connection, takes the connection away for real, and opens Orbit again from nothing.
 * The videos come from a small server inside this test, so it needs a build that may use plain http:
 *   gradle assembleDebug assembleDebugAndroidTest -Porbit.emulator -Porbit.server=http://10.0.2.2:8900
 */
@RunWith(AndroidJUnit4::class)
class OfflineOnDeviceTest {
    private val tools = InstrumentationRegistry.getInstrumentation()
    private val app = tools.targetContext
    private val reader = HandlerThread("reader").apply { start() }
    private val server = ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"))
    private lateinit var activity: MainActivity
    private fun post(n: String) = FeedPost(n, "", "", "", "0", "0", videoUrl = "http://127.0.0.1:${server.localPort}/$n.mp4", id = n, width = 360, height = 640)

    private fun serve() = Thread {
        while (!server.isClosed) runCatching {
            server.accept().use { s ->
                val asked = s.getInputStream().bufferedReader().let { r -> generateSequence { r.readLine()?.ifEmpty { null } }.toList() }
                val all = tools.context.assets.open("page_" + asked[0].substringAfter("/").substringBefore(" ")).readBytes()
                val from = asked.firstOrNull { it.startsWith("Range:", true) }?.substringAfter("bytes=")?.split("-")
                val a = from?.get(0)?.toIntOrNull() ?: 0; val b = (from?.getOrNull(1)?.toIntOrNull() ?: (all.size - 1)).coerceAtMost(all.size - 1)
                s.getOutputStream().apply {
                    write(("HTTP/1.1 ${if (from == null) "200 OK" else "206 Partial Content"}\r\nContent-Type: video/mp4\r\nAccept-Ranges: bytes\r\nContent-Length: ${b - a + 1}\r\n" +
                        (if (from == null) "" else "Content-Range: bytes $a-$b/${all.size}\r\n") + "Connection: close\r\n\r\n").toByteArray())
                    write(all, a, b - a + 1); flush()
                }
            }
        }
    }.apply { isDaemon = true; start() }

    private fun shell(what: String) = tools.uiAutomation.executeShellCommand(what).let { android.os.ParcelFileDescriptor.AutoCloseInputStream(it).use { i -> i.readBytes() } }

    /** The colour in the middle of the left side, where the feed writes nothing. */
    private fun colour(): String {
        val v = activity.window.decorView; val dot = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888); val done = CountDownLatch(1); var ok = false
        // A window that has only just opened has nothing to read yet.
        if (runCatching { PixelCopy.request(activity.window, android.graphics.Rect(v.width / 5, v.height * 45 / 100, v.width / 5 + 4, v.height * 45 / 100 + 4), dot, { ok = it == PixelCopy.SUCCESS; done.countDown() }, Handler(reader.looper)) }.isFailure) return "?"
        done.await(3, TimeUnit.SECONDS); if (!ok) return "?"
        val p = dot.getPixel(0, 0); val r = p shr 16 and 255; val g = p shr 8 and 255
        return if (r > 110 && g < 110) "red" else if (g > 110 && r < 110) "green" else "nothing"
    }
    private fun until(what: String, seconds: Int = 60, ok: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + seconds * 1000
        while (!ok()) { assertTrue("waited for $what, the screen shows ${colour()}", SystemClock.uptimeMillis() < end); SystemClock.sleep(200) }
    }
    private fun open() { activity = tools.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity }
    private fun close() { tools.runOnMainSync { activity.finish() }; SystemClock.sleep(2000) }
    private fun feed(state: OrbitState) = tools.runOnMainSync { activity.setContent { OrbitTheme(true) { FeedPager(state, state.posts) } } }
    private fun position(state: OrbitState): Long { var at = -1L; tools.runOnMainSync { state.player?.let { if (it.playerError == null && it.isPlaying) at = it.currentPosition } }; return at }
    private fun moves(state: OrbitState): Boolean { val a = position(state); SystemClock.sleep(700); val b = position(state); return a >= 0 && b >= 0 && a != b }

    @After fun back() { server.close(); shell("cmd connectivity airplane-mode disable") }

    @Test
    fun whatWasWatchedPlaysWithoutAConnection() {
        assumeTrue("only in a build that may use plain http", NetworkSecurityPolicy.getInstance().isCleartextTrafficPermitted("127.0.0.1"))
        shell("input keyevent KEYCODE_WAKEUP"); shell("wm dismiss-keyguard"); serve()
        val red = post("red"); val green = post("green"); val never = post("yellow")

        // With a connection. The second one is only next in line, so it has to arrive by itself.
        val online = OrbitState().apply { posts = listOf(red, green) }
        open(); feed(online); until("red to play") { colour() == "red" && moves(online) }
        until("both to be on the phone") { FeedCache.holdsAll(app, red.videoUrl!!) && FeedCache.holdsAll(app, green.videoUrl!!) }
        close()

        // Gone: the phone has no network at all, and the server is off as well.
        server.close(); shell("cmd connectivity airplane-mode enable"); until("the phone to notice", 30) { Net.offline }

        // Orbit from nothing, as somebody who only watches. The feed is the one it showed last time, with one video that never arrived.
        app.getSharedPreferences("orbit", Context.MODE_PRIVATE).edit().clear().putBoolean("onboarded", true).commit()
        fun row(p: FeedPost) = """{"reason":"latest","post":{"id":"${p.id}","author_handle":"${p.handle}","video_url":"${p.videoUrl}","status":"published"}}"""
        Kept.keepAnswer(app, null, "discover_feed", "[${row(never)},${row(green)},${row(red)}]")
        open(); until("the real app to show a video that is here before the one that isn't") { colour() == "green" }
        close()

        // The picture could be a still. This one has to move.
        val offline = OrbitState().apply { posts = listOf(red, green) }
        open(); feed(offline); until("red to play without a connection") { colour() == "red" && moves(offline) }
        tools.runOnMainSync { offline.controls!!.move(1) }; until("green to play without a connection") { colour() == "green" && moves(offline) }
        Log.i("FeedScroll", "offline: both play, green at ${position(offline)} ms, offline ${Net.offline}")
        assertEquals(true, Net.offline); close()
    }
}
