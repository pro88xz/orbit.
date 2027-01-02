package com.devbangs.orbit

import android.Manifest
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.SurfaceTexture
import android.media.ImageReader
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** face.jpg is painted from ovals and belongs to nobody. Its eyes are at 290 and 430 across and 570 down, in 720 by 1280. */
@RunWith(AndroidJUnit4::class)
class CameraLookOnDeviceTest : HandsOn("looks") {
    private val w = 720; private val h = 1280

    /** Sends one picture through a look the way the camera does, and gives back what comes out and the time written on it. */
    private inner class Lens {
        val gl = CameraLookGl(); val tracker = CameraLookTracker(app); private val thread = HandlerThread("looks").also { it.start() }; private val handler = Handler(thread.looper)
        private val face = tools.context.assets.open("face.jpg").use { BitmapFactory.decodeStream(it) }; private val out = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3)
        private lateinit var texture: SurfaceTexture; private lateinit var into: Surface; private val matrix = FloatArray(16); private val same = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
        fun <T> on(work: () -> T): T { var r: Result<T>? = null; val done = CountDownLatch(1); handler.post { r = runCatching(work); done.countDown() }; assertTrue("the graphics are stuck", done.await(120, TimeUnit.SECONDS)); return r!!.getOrThrow() }
        init { on { gl.init(); gl.setSize(w, h); texture = SurfaceTexture(gl.oesTexture).apply { setDefaultBufferSize(w, h) }; into = Surface(texture) } }

        fun shoot(look: CameraLook, timeNs: Long): Bitmap {
            into.lockCanvas(null).let { it.drawBitmap(face, 0f, 0f, null); into.unlockCanvasAndPost(it) }; SystemClock.sleep(300)
            val small = on { gl.makeCurrentOffscreen(); texture.updateTexImage(); texture.getTransformMatrix(matrix); gl.copyCamera(matrix); if (look.needsFace || look.needsPerson) gl.readTiny(192) else null }
            if (small != null) { val before = SystemClock.uptimeMillis(); repeat(6) { if (!(if (look.needsPerson) tracker.mask != null else tracker.shades != null)) { tracker.submit(small.copy(Bitmap.Config.ARGB_8888, false), look, 0); val end = SystemClock.uptimeMillis() + 60_000; val cost = tracker.lastCostMs; while (tracker.lastCostMs == cost && SystemClock.uptimeMillis() < end) SystemClock.sleep(50) } }; Log.i("LooksTest", "${look.id}: found in ${SystemClock.uptimeMillis() - before} ms, eyes ${tracker.shades}, mask ${tracker.maskW}x${tracker.maskH}") }
            on { gl.makeCurrentOffscreen(); gl.apply(look, 0f, tracker.oval, tracker.shades, tracker.mask, tracker.maskW, tracker.maskH); gl.drawTo(out.surface, same, timeNs) }
            var image = out.acquireLatestImage(); val end = SystemClock.uptimeMillis() + 30_000; while (image == null && SystemClock.uptimeMillis() < end) { SystemClock.sleep(50); image = out.acquireLatestImage() }
            return image!!.use { i -> assertEquals("a picture keeps the time the lens saw it", timeNs, i.timestamp); val p = i.planes[0]; Bitmap.createBitmap(p.rowStride / p.pixelStride, h, Bitmap.Config.ARGB_8888).also { it.copyPixelsFromBuffer(p.buffer) }.let { Bitmap.createBitmap(it, 0, 0, w, h) } }
                .also { b -> File(app.cacheDir, "looks-${look.id}.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        }
        fun close() { on { gl.release() }; tracker.release(); thread.quitSafely() }
    }

    private fun Bitmap.mean(x: Int, y: Int, r: Int = 12): IntArray { val s = IntArray(3); var n = 0; for (j in y - r..y + r) for (i in x - r..x + r) { val c = getPixel(i, j); s[0] += Color.red(c); s[1] += Color.green(c); s[2] += Color.blue(c); n++ }; return IntArray(3) { s[it] / n } }
    /** How much neighbours differ: fine grain and sharp edges. */
    private fun Bitmap.rough(x0: Int, y0: Int, x1: Int, y1: Int): Double { var s = 0.0; var n = 0; for (j in y0 until y1) for (i in x0 until x1) { s += abs(Color.green(getPixel(i, j)) - Color.green(getPixel(i + 1, j))); n++ }; return s / n }

    @Test
    fun everyLookDoesWhatItSays() {
        val lens = Lens()
        try {
            val t = 5_000_000_123L; val plain = lens.shoot(CameraLook.None, t); assertTrue("the right way up: ${plain.mean(360, 1150).toList()}", plain.mean(360, 1150).let { it[0] > it[2] + 60 })
            val warm = lens.shoot(CameraLook.Warm, t + 1); val a = plain.mean(360, 120, 60); val b = warm.mean(360, 120, 60); assertTrue("warmer: ${a.toList()} to ${b.toList()}", b[0] - b[2] > a[0] - a[2] + 4)
            val mono = lens.shoot(CameraLook.Mono, t + 2); for ((x, y) in listOf(360 to 1150, 360 to 620, 100 to 200)) mono.mean(x, y).let { assertTrue("no colour: ${it.toList()}", it.max() - it.min() <= 4) }
            val shades = lens.shoot(CameraLook.Shades, t + 3); val eyes = lens.tracker.shades
            assertTrue("the eyes are found: $eyes", eyes != null && abs(eyes.midX * w - 360) < 30 && abs(eyes.midY * h - 570) < 40)
            for (x in listOf(290, 430)) assertTrue("dark glass over the eye at $x: ${shades.mean(x, 570).toList()}", shades.mean(x, 570).max() < 70 && plain.mean(x, 570).max() > 80)
            assertTrue("and the mouth is free", abs(shades.mean(360, 744)[0] - plain.mean(360, 744)[0]) < 12)
            val smooth = lens.shoot(CameraLook.Smooth, t + 4); assertTrue("softer skin: ${plain.rough(270, 620, 320, 680)} to ${smooth.rough(270, 620, 320, 680)}", smooth.rough(270, 620, 320, 680) < plain.rough(270, 620, 320, 680) * 0.8)
            assertTrue("and the shirt stays as it is", smooth.rough(200, 1050, 300, 1150) > plain.rough(200, 1050, 300, 1150) * 0.8)
            val blur = lens.shoot(CameraLook.BlurBg, t + 5); Log.i("LooksTest", "stripes ${plain.rough(0, 60, 700, 200)} to ${blur.rough(0, 60, 700, 200)}, eyes ${plain.rough(250, 540, 330, 600)} to ${blur.rough(250, 540, 330, 600)}")
            assertTrue("the room is out of focus", blur.rough(0, 60, 700, 200) < plain.rough(0, 60, 700, 200) * 0.75); assertTrue("the person is not", blur.rough(250, 540, 330, 600) > plain.rough(250, 540, 330, 600) * 0.8)
        } finally { lens.close() }
    }

    /** With the phone's own camera, from the button to the finished file. */
    @Test
    fun aLookIsInTheVideo() {
        listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO).forEach { tools.uiAutomation.grantRuntimePermission(app.packageName, it) }
        wake(); prefs.edit().clear().putBoolean("onboarded", true).commit(); start(); SystemClock.sleep(4000)
        val state = OrbitState().apply { createOpen = true }; show { CreateFlow(state) }
        fun button(says: String) = screen().firstOrNull { it.contentDescription?.toString() == says }
        until("the looks", 200) { button("Black and white") != null }; SystemClock.sleep(3000); shot("row"); press(button("Black and white")!!); SystemClock.sleep(4000); shot("mono")
        press(button("Film")!!); SystemClock.sleep(9000); shot("filming"); until("the stop", 60) { button("Pause") != null }; press(button("Pause")!!); until("the tick", 200) { button("Finish recording") != null && button("Pause") == null }; press(button("Finish recording")!!)
        until("the editor", 300) { state.pickedVideo != null && state.editing }; val clip = state.pickedVideo!!
        val b = runBlocking { stills(app, clip, 3, 160, exactly = true) }; assertTrue("${b.size}", b.isNotEmpty())
        val most = b.maxOf { p -> var m = 0; for (y in 0 until p.height step 4) for (x in 0 until p.width step 4) { val c = p.getPixel(x, y); m = maxOf(m, maxOf(Color.red(c), Color.green(c), Color.blue(c)) - minOf(Color.red(c), Color.green(c), Color.blue(c))) }; m }
        Log.i("LooksTest", "the strongest colour left is $most, the clip ${videoFacts(app, clip)}"); assertTrue("the file has the look too: $most", most < 24)
        // Photos are taken without looks, so none are offered there.
        tools.runOnMainSync { state.dropPicked() }; until("the camera again", 200) { button("Film") != null }; tap("Photo"); until("no looks for photos", 100) { button("Take a photo") != null && button("Warm colour") == null && button("Sunglasses") == null }; shot("photo")
        close(); deleteCapturedClip(app, clip)
    }
}
