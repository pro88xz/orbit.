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
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.junit.Test
import org.junit.runner.RunWith

/** face.jpg is painted from ovals and belongs to nobody. Its eyes are at 290 and 430 across and 570 down, in 720 by 1280. */
@RunWith(AndroidJUnit4::class)
class CameraLookOnDeviceTest : HandsOn("looks") {
    private val w = 720; private val h = 1280

    /**
     * Sends one picture through a look the way a camera does, and gives back what comes out and the time written on it. The lens
     * is built in turned by [sensor], [front] is mirrored, and the phone is [held] turned. What comes out is as the phone holds it.
     */
    private inner class Lens(private val sensor: Int = 90, private val front: Boolean = false, private val held: Int = 0) {
        val gl = CameraLookGl(); val tracker = CameraLookTracker(app); private val thread = HandlerThread("looks").also { it.start() }; private val handler = Handler(thread.looper)
        private val w = if (held % 180 == 0) 720 else 1280; private val h = 2000 - w
        private val face = tools.context.assets.open("face.jpg").use { BitmapFactory.decodeStream(it) }; private val out = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3)
        private lateinit var texture: SurfaceTexture; private lateinit var into: Surface; private val same = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
        /** What the phone writes beside every picture: as CameraX works it out. */
        private val written = same.copyOf().also { m ->
            Matrix.translateM(m, 0, 0f, 1f, 0f); Matrix.scaleM(m, 0, 1f, -1f, 1f); Matrix.translateM(m, 0, 0.5f, 0.5f, 0f); Matrix.rotateM(m, 0, sensor.toFloat(), 0f, 0f, 1f); Matrix.translateM(m, 0, -0.5f, -0.5f, 0f)
            if (front) { Matrix.translateM(m, 0, 1f, 0f, 0f); Matrix.scaleM(m, 0, -1f, 1f, 1f) }
        }
        private fun turned(b: Bitmap, by: Int, mirror: Boolean = false) = Bitmap.createBitmap(b, 0, 0, b.width, b.height, android.graphics.Matrix().apply { if (mirror) postScale(-1f, 1f); postRotate(by.toFloat()) }, true)
        /** The scene as this phone shows it, and as its lens sees it. */
        val scene: Bitmap = turned(face, held)
        private val raw = turned(scene, (360 - sensor) % 360, front)
        fun <T> on(work: () -> T): T { var r: Result<T>? = null; val done = CountDownLatch(1); handler.post { r = runCatching(work); done.countDown() }; assertTrue("the graphics are stuck", done.await(120, TimeUnit.SECONDS)); return r!!.getOrThrow() }
        init { on { gl.init(); gl.setSize(w, h); texture = SurfaceTexture(gl.oesTexture).apply { setDefaultBufferSize(raw.width, raw.height) }; into = Surface(texture) } }

        fun shoot(look: CameraLook, timeNs: Long): Bitmap {
            into.lockCanvas(null).let { it.drawBitmap(raw, 0f, 0f, null); into.unlockCanvasAndPost(it) }; SystemClock.sleep(300)
            val standing = CameraLookMath.standing(written, if (front) (sensor + held) % 360 else (sensor - held + 360) % 360)
            assertEquals(sensor % 180 != 0, standing.swapped)
            fun small() = on { gl.makeCurrentOffscreen(); gl.copyCamera(written); gl.readTiny(256)!! }
            on { gl.makeCurrentOffscreen(); texture.updateTexImage() }
            if (look.needsFace || look.needsPerson) { val before = SystemClock.uptimeMillis(); var tries = 0
                while (tracker.found?.takeIf { it.look == look && (it.face != null || it.mask != null) } == null && tries++ < 4) { tracker.submit(small(), look, standing.turn); val end = SystemClock.uptimeMillis() + 90_000; while (!tracker.free && SystemClock.uptimeMillis() < end) SystemClock.sleep(50) }
                Log.i("LooksTest", "${look.id} $sensor $front $held: $tries tries, ${SystemClock.uptimeMillis() - before} ms, last ${tracker.costMs} ms, ${tracker.found?.face}, mask ${tracker.found?.maskW}x${tracker.found?.maskH}") }
            on { gl.makeCurrentOffscreen(); if (look == CameraLook.None) gl.passOn(out.surface, written, timeNs) else { gl.copyCamera(written); gl.apply(look, 0f, tracker.found?.takeIf { it.look == look }); gl.drawTo(out.surface, same, timeNs) } }
            var image = out.acquireLatestImage(); val end = SystemClock.uptimeMillis() + 30_000; while (image == null && SystemClock.uptimeMillis() < end) { SystemClock.sleep(50); image = out.acquireLatestImage() }
            return image!!.use { i -> assertEquals("a picture keeps the time the lens saw it", timeNs, i.timestamp); val p = i.planes[0]; Bitmap.createBitmap(p.rowStride / p.pixelStride, h, Bitmap.Config.ARGB_8888).also { it.copyPixelsFromBuffer(p.buffer) }.let { Bitmap.createBitmap(it, 0, 0, w, h) } }
                .let { b -> if (held == 0) b else turned(b, 360 - held) }.also { b -> File(app.cacheDir, "looks-${look.id}${if (front) "-front" else ""}${if (held != 0) "-held$held" else ""}.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        }
        fun close() { on { gl.release() }; tracker.release(); thread.quitSafely() }
    }

    /** Dark glass over both eyes and a free mouth. The glasses are as wide as the face and no higher than they are made. */
    private fun wearsGlasses(what: String, plain: Bitmap, b: Bitmap) {
        for (x in listOf(262, 458)) assertTrue("$what: dark glass beside the eye at $x: ${plain.mean(x, 600, 6).toList()} to ${b.mean(x, 600, 6).toList()}", b.mean(x, 600, 6).max() < 70 && plain.mean(x, 600, 6).max() > 110)
        for ((x, y) in listOf(360 to 744, 360 to 470, 290 to 690)) assertTrue("$what: free at $x, $y: ${plain.mean(x, y, 6).toList()} to ${b.mean(x, y, 6).toList()}", abs(b.mean(x, y, 6)[0] - plain.mean(x, y, 6)[0]) < 14)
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
            val shades = lens.shoot(CameraLook.Shades, t + 3); val eyes = lens.tracker.found?.face
            assertTrue("the eyes are found: $eyes", eyes != null && abs(eyes.leftEye.x * w - 255) < 25 && abs(eyes.rightEye.x * w - 465) < 25 && abs(eyes.leftEye.y * h - 570) < 30)
            wearsGlasses("upright", plain, shades)
            val smooth = lens.shoot(CameraLook.Smooth, t + 4); assertTrue("softer skin: ${plain.rough(270, 620, 320, 680)} to ${smooth.rough(270, 620, 320, 680)}", smooth.rough(270, 620, 320, 680) < plain.rough(270, 620, 320, 680) * 0.8)
            assertTrue("and the shirt stays as it is", smooth.rough(200, 1050, 300, 1150) > plain.rough(200, 1050, 300, 1150) * 0.8)
            val blur = lens.shoot(CameraLook.BlurBg, t + 5); Log.i("LooksTest", "stripes ${plain.rough(0, 60, 700, 200)} to ${blur.rough(0, 60, 700, 200)}, eyes ${plain.rough(250, 540, 330, 600)} to ${blur.rough(250, 540, 330, 600)}")
            assertTrue("the room is out of focus", blur.rough(0, 60, 700, 200) < plain.rough(0, 60, 700, 200) * 0.75); assertTrue("the person is not", blur.rough(250, 540, 330, 600) > plain.rough(250, 540, 330, 600) * 0.8)
            // The mask is the right way up: the shirt is a person, and the room beside the head is not.
            assertTrue("the shirt stays: ${plain.rough(200, 1100, 500, 1200)} to ${blur.rough(200, 1100, 500, 1200)}", blur.rough(200, 1100, 500, 1200) > plain.rough(200, 1100, 500, 1200) * 0.8); assertTrue("the wall beside the head goes", blur.rough(0, 400, 140, 700) < plain.rough(0, 400, 140, 700) * 0.75)
            // Without a look nothing is lost: the eyes are as sharp as the picture that went in.
            assertTrue("untouched: ${lens.scene.rough(250, 540, 330, 600)} to ${plain.rough(250, 540, 330, 600)}", plain.rough(250, 540, 330, 600) > lens.scene.rough(250, 540, 330, 600) * 0.95)
        } finally { lens.close() }
    }

    /** The front camera mirrors, and a phone on its side still has people standing up in front of it. */
    @Test
    fun glassesFitHoweverThePhoneIsHeld() {
        for ((sensor, front, held) in listOf(Triple(270, true, 0), Triple(90, false, 90), Triple(270, true, 270))) { val lens = Lens(sensor, front, held)
            try { val plain = lens.shoot(CameraLook.None, 1_000L); assertTrue("the right way up, $sensor $front $held: ${plain.mean(360, 1150).toList()}", plain.mean(360, 1150).let { it[0] > it[2] + 60 }); wearsGlasses("$sensor $front $held", plain, lens.shoot(CameraLook.Shades, 2_000L)) } finally { lens.close() } }
    }

    /** The phone's own camera and CameraX: the copy that is searched for faces stands up the way the screen shows it. */
    @Test
    fun theFinderSeesWhatTheScreenShows() {
        tools.uiAutomation.grantRuntimePermission(app.packageName, Manifest.permission.CAMERA); wake(); prefs.edit().clear().putBoolean("onboarded", true).commit(); start(); SystemClock.sleep(4000)
        val seen = java.util.concurrent.atomic.AtomicReference<Bitmap>()
        val finder = object : LookFinder {
            override val free = true; override val found: Found? = null; override val costMs = 0L; override fun release() {}
            override fun submit(small: Bitmap, look: CameraLook, turn: Int) { Log.i("LooksTest", "searched ${small.width}x${small.height}, turned by $turn"); seen.set(Bitmap.createBitmap(small, 0, 0, small.width, small.height, android.graphics.Matrix().apply { postRotate(turn.toFloat()) }, true)) }
        }
        var broke = false; val work = CameraLookProcessor(app, CameraLookPick(CameraLook.Shades), { broke = true }, finder); var view: PreviewView? = null
        show { val owner = LocalLifecycleOwner.current
            AndroidView({ c -> PreviewView(c).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE; scaleType = PreviewView.ScaleType.FIT_CENTER; view = this } }, Modifier.fillMaxSize())
            LaunchedEffect(Unit) { val p = ProcessCameraProvider.awaitInstance(app); val preview = Preview.Builder().build().apply { surfaceProvider = view!!.surfaceProvider }
                p.unbindAll(); p.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, UseCaseGroup.Builder().addUseCase(preview).addUseCase(VideoCapture.withOutput(Recorder.Builder().build())).addEffect(CameraLookEffect(work)).build()) } }
        until("a picture", 300) { seen.get() != null && view?.let { v -> var b: Bitmap? = null; tools.runOnMainSync { b = v.bitmap }; b != null } == true }; SystemClock.sleep(3000)
        var shown: Bitmap? = null; tools.runOnMainSync { shown = view!!.bitmap }; val got = seen.get(); assertTrue("the graphics broke", !broke)
        for ((n, b) in listOf("searched" to got, "shown" to shown!!)) File(app.cacheDir, "looks-$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        // Only the picture itself: the view has bars around it. Both are then made the same small size and compared turned every way.
        val scale = minOf(shown!!.width / got.width.toFloat(), shown!!.height / got.height.toFloat()); val pw = (got.width * scale).toInt(); val ph = (got.height * scale).toInt()
        val a = Bitmap.createScaledBitmap(Bitmap.createBitmap(shown!!, (shown!!.width - pw) / 2, (shown!!.height - ph) / 2, pw, ph), 24, 24, true)
        fun apart(turn: Int, mirror: Boolean): Long { val b = Bitmap.createScaledBitmap(Bitmap.createBitmap(got, 0, 0, got.width, got.height, android.graphics.Matrix().apply { if (mirror) postScale(-1f, 1f); postRotate(turn.toFloat()) }, true), 24, 24, true); var d = 0L
            for (y in 0 until 24) for (x in 0 until 24) { val p = a.getPixel(x, y); val q = b.getPixel(x, y); d += abs(Color.red(p) - Color.red(q)) + abs(Color.green(p) - Color.green(q)) + abs(Color.blue(p) - Color.blue(q)) }; return d / (24 * 24 * 3) }
        val all = listOf(false, true).flatMap { m -> listOf(0, 90, 180, 270).map { t -> (t to m) to apart(t, m) } }; Log.i("LooksTest", "how far apart, by turn and mirror: $all"); close(); work.release()
        assertEquals("it stands as the screen shows it: $all", 0 to false, all.minBy { it.second }.first); assertTrue("and it is the same picture: $all", all.first().second < 25)
    }

    /** With the phone's own camera, from the button to the finished file. */
    @Test
    fun aLookIsInTheVideo() {
        listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO).forEach { tools.uiAutomation.grantRuntimePermission(app.packageName, it) }
        wake(); prefs.edit().clear().putBoolean("onboarded", true).commit(); start(); SystemClock.sleep(4000)
        val state = OrbitState().apply { createOpen = true }; show { CreateFlow(state) }
        fun button(says: String) = screen().firstOrNull { it.contentDescription?.toString() == says }
        until("the looks", 200) { button("Warm colour") != null }; SystemClock.sleep(3000); shot("row"); press(button("Warm colour")!!); until("the next look", 60) { button("Black and white") != null }; SystemClock.sleep(1500); shot("warm"); press(button("Black and white")!!); SystemClock.sleep(4000); shot("mono")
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
