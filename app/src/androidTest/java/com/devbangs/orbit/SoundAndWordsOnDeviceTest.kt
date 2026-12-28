package com.devbangs.orbit

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sqrt

/** tiles.mp4 hums at 440. quiet.mp4 is the same without sound. tune.m4a plays 880 for two seconds, then 1320 for three. */
@RunWith(AndroidJUnit4::class)
class SoundAndWordsOnDeviceTest {
    private val tools = InstrumentationRegistry.getInstrumentation()
    private val app = tools.targetContext

    private fun asset(name: String): Uri = File(app.cacheDir, name).let { f ->
        tools.context.assets.open(name).use { i -> f.outputStream().use { i.copyTo(it) } }
        Uri.fromFile(f)
    }

    private val tune: AddedSound by lazy { (runBlocking { AddedSounds.take(app, asset("tune.m4a")) } as AddedSounds.Taken.Ready).sound }

    /** How strongly each pitch is heard between two moments. */
    private fun pitches(file: File, fromMs: Long, toMs: Long, vararg hz: Int): List<Double> {
        val x = MediaExtractor().apply { setDataSource(file.path) }
        val i = (0 until x.trackCount).first { x.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/") }
        x.selectTrack(i)
        val codec = MediaCodec.createDecoderByType(x.getTrackFormat(i).getString(MediaFormat.KEY_MIME)!!)
        codec.configure(x.getTrackFormat(i), null, null, 0); codec.start()
        val heard = ArrayList<Double>(); val info = MediaCodec.BufferInfo()
        var fed = false; var rate = 0; var channels = 1; var over = false
        while (!over) {
            if (!fed) codec.dequeueInputBuffer(10_000).takeIf { it >= 0 }?.let { b ->
                val n = x.readSampleData(codec.getInputBuffer(b)!!, 0)
                if (n < 0) { codec.queueInputBuffer(b, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true } else { codec.queueInputBuffer(b, 0, n, x.sampleTime, 0); x.advance() }
            }
            val out = codec.dequeueOutputBuffer(info, 10_000)
            if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { rate = codec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE); channels = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }
            if (out >= 0) {
                val s = codec.getOutputBuffer(out)!!.order(ByteOrder.nativeOrder()).asShortBuffer()
                val ms = info.presentationTimeUs / 1000
                if (ms in fromMs..toMs) while (s.remaining() >= channels) { heard += s.get() / 32768.0; repeat(channels - 1) { s.get() } }
                codec.releaseOutputBuffer(out, false)
                over = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
            }
        }
        codec.release(); x.release()
        return hz.map { f ->
            val k = 2 * cos(2 * Math.PI * f / rate); var a = 0.0; var b = 0.0
            heard.forEach { v -> val c = v + k * a - b; b = a; a = c }
            2 * sqrt(abs(a * a + b * b - k * a * b)) / heard.size.coerceAtLeast(1)
        }
    }

    private fun make(source: String, edit: VideoEdit, mark: String? = null): File = runBlocking { VideoMaker.make(app, asset(source), edit, mark) {} }

    private fun frame(file: File, ms: Long = 200): Bitmap = MediaMetadataRetriever().run { setDataSource(file.path); getFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST)!!.also { release() } }

    private fun light(b: Bitmap, x: Int, y: Int): Int = b.getPixel(x, y).let { ((it shr 16 and 255) * 30 + (it shr 8 and 255) * 59 + (it and 255) * 11) / 100 }

    @Test
    fun twoSoundsAreMixedAtTheirOwnLoudness() {
        val (was) = pitches(File(asset("tiles.mp4").path!!), 300, 900, 440)
        val (tuneWas) = pitches(AddedSounds.file(app, tune), 300, 900, 880)
        val out = make("tiles.mp4", VideoEdit(endMs = 1200, voice = 0.5f, track = tune.copy(volume = 0.8f)))
        val (voice, sound) = pitches(out, 300, 900, 440, 880)
        Log.i("SoundTest", "voice $was to $voice, sound $tuneWas to $sound, ${videoFacts(app, Uri.fromFile(out))}")
        assertEquals("the video's sound at half", was * 0.5, voice, was * 0.08)
        assertEquals("the added sound at 80", tuneWas * 0.8, sound, tuneWas * 0.08)
        assertEquals("no longer than the video", 1200.0, videoFacts(app, Uri.fromFile(out)).durationMs.toDouble(), 150.0)
        out.delete()
    }

    @Test
    fun aQuietVideoTakesAnAddedSoundFromWhereItWasSet() {
        val out = make("quiet.mp4", VideoEdit(startMs = 300, endMs = 1500, track = tune.copy(volume = 1f, fromMs = 2100)))
        val (early, late) = pitches(out, 200, 900, 880, 1320)
        Log.i("SoundTest", "880 at $early, 1320 at $late")
        assertTrue("it starts past the first part", late > 0.05 && early < late / 20)
        val muted = make("tiles.mp4", VideoEdit(endMs = 1000, sound = false, track = tune.copy(volume = 1f)))
        val (own, added) = pitches(muted, 200, 800, 440, 880)
        assertTrue("the video's own sound is gone: $own beside $added", added > 0.05 && own < added / 20)
        out.delete(); muted.delete()
    }

    @Test
    fun aFileThatIsNotSoundIsRefused() = runBlocking {
        val junk = File(app.cacheDir, "junk.mp3").apply { writeText("not a song") }
        assertTrue(AddedSounds.take(app, Uri.fromFile(junk)) is AddedSounds.Taken.Refused)
        assertTrue(AddedSounds.take(app, asset("quiet.mp4")) is AddedSounds.Taken.Refused)
        tune
        AddedSounds.clearUnused(app)
        assertEquals("nothing a draft doesn't need is kept", 0, File(app.filesDir, "sounds").listFiles().orEmpty().size)
    }

    @Test
    fun wordsBecomeAVideoThatLooksLikeTheWords() {
        listOf(TextPost("Doors open at seven. Come hungry.", TextCard.Light), TextPost("Small steps, every day.", TextCard.Dark)).forEach { post ->
            val out = runBlocking { VideoMaker.still(app, 1, { c, w, h -> PostPainter.draw(c, w, h, post) }) {} }
            val facts = videoFacts(app, Uri.fromFile(out))
            Log.i("SoundTest", "text post $facts")
            assertEquals(1080 to 1920, facts.width to facts.height)
            assertEquals(1000.0, facts.durationMs.toDouble(), 120.0)
            val got = frame(out)
            val want = Bitmap.createBitmap(got.width, got.height, Bitmap.Config.ARGB_8888).also { PostPainter.draw(Canvas(it), it.width.toFloat(), it.height.toFloat(), post) }
            var off = 0; var all = 0
            for (x in 20 until got.width step 23) for (y in 20 until got.height step 23) { all++; if (abs(light(got, x, y) - light(want, x, y)) > 40) off++ }
            assertTrue("$off of $all points differ", off < all / 60)
            File(app.cacheDir, "words-${post.card.id}.png").outputStream().use { got.compress(Bitmap.CompressFormat.PNG, 100, it) }
            out.delete()
        }
    }

    @Test
    fun aSavedCopyReachesTheGalleryWithTheMark() {
        fun mine() = app.contentResolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.MediaColumns._ID), null, null, "${MediaStore.MediaColumns._ID} DESC")!!.use { c -> generateSequence { if (c.moveToNext()) c.getLong(0) else null }.toList() }
        val before = mine()
        val url = asset("tiles.mp4").toString()
        tools.runOnMainSync { SavedCopies.save(app, CoroutineScope(Dispatchers.Main), url, "ama.cooks", mine = false) }
        val end = SystemClock.uptimeMillis() + 300_000
        while (mine() == before || File(app.cacheDir, "made").listFiles().orEmpty().isNotEmpty()) { assertTrue("waited five minutes", SystemClock.uptimeMillis() < end); SystemClock.sleep(1000) }
        val saved = Uri.withAppendedPath(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, mine().first().toString())
        val copy = File(app.cacheDir, "saved.mp4")
        app.contentResolver.openInputStream(saved)!!.use { i -> copy.outputStream().use { i.copyTo(it) } }
        val got = frame(copy, 1000); val was = frame(File(asset("tiles.mp4").path!!), 1000)
        File(app.cacheDir, "saved.png").outputStream().use { got.compress(Bitmap.CompressFormat.PNG, 100, it) }
        var corner = 0; var rest = 0
        for (x in 0 until got.width step 3) for (y in 0 until got.height step 3) if (abs(light(got, x, y) - light(was, x, y)) > 45) if (x < got.width * 0.45 && y > got.height * 0.88) corner++ else rest++
        Log.i("SoundTest", "saved copy: $corner points changed in the corner, $rest elsewhere")
        assertTrue("the mark is there", corner > 150)
        assertTrue("and nothing else changed: $rest", rest < 60)
        assertTrue("with its sound", pitches(copy, 500, 1500, 440)[0] > 0.02)
        app.contentResolver.delete(saved, null, null)
    }

    @Test
    fun writingAPostEndsOnThePostScreen() {
        tools.uiAutomation.executeShellCommand("input keyevent KEYCODE_WAKEUP").close()
        tools.uiAutomation.executeShellCommand("wm dismiss-keyguard").close()
        SystemClock.sleep(1500)
        val state = OrbitState()
        val activity = tools.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        tools.runOnMainSync {
            // Anything that reads or writes files while the screen waits for it is written to the log.
            android.os.StrictMode.setThreadPolicy(android.os.StrictMode.ThreadPolicy.Builder().detectDiskReads().detectDiskWrites().detectNetwork().penaltyLog().build())
            state.createOpen = true
            state.words = TextPost("Today I sold my first ten bags. Thank you.", TextCard.Light)
            state.writingPost = true
            activity.setContent { OrbitTheme(true) { MaterialTheme(colorScheme = orbitColorScheme(OrbitTheme.colors)) { CreateFlow(state) } } }
        }
        SystemClock.sleep(9_000)
        val b = tools.uiAutomation.takeScreenshot()
        File(app.cacheDir, "writing.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        // Next sits top right, 56 dp tall under the status bar.
        val d = app.resources.displayMetrics.density
        @Suppress("DEPRECATION") val inset = activity.window.decorView.rootWindowInsets.systemWindowInsetTop
        val x = b.width - 50 * d; val y = inset + 28 * d; val down = SystemClock.uptimeMillis()
        listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP).forEach { a ->
            tools.uiAutomation.injectInputEvent(android.view.MotionEvent.obtain(down, SystemClock.uptimeMillis(), a, x, y, 0).apply { source = android.view.InputDevice.SOURCE_TOUCHSCREEN }, true)
            SystemClock.sleep(80)
        }
        val end = SystemClock.uptimeMillis() + 300_000
        while (state.pickedVideo == null) { assertTrue("waited five minutes for the post", SystemClock.uptimeMillis() < end); SystemClock.sleep(1000) }
        val made = SystemClock.uptimeMillis()
        SystemClock.sleep(500)
        assertTrue("the writing is done", !state.writingPost && !state.editing)
        // The Post button is Signal, and nothing on the writing screen is.
        fun signal(b: Bitmap) = (0 until b.width step 4).any { x -> (b.height * 3 / 4 until b.height step 3).any { y -> b.getPixel(x, y).let { (it shr 16 and 255) in 200..230 && (it shr 8 and 255) > 240 && (it and 255) < 90 } } }
        var shot = tools.uiAutomation.takeScreenshot()
        while (!signal(shot.copy(Bitmap.Config.ARGB_8888, false))) {
            assertTrue("the post screen never came", SystemClock.uptimeMillis() < made + 90_000)
            SystemClock.sleep(500)
            shot = tools.uiAutomation.takeScreenshot()
        }
        Log.i("SoundTest", "the post screen was ready to post after ${SystemClock.uptimeMillis() - made} ms")
        File(app.cacheDir, "text-post.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
        tools.runOnMainSync { state.backFromPost() }
        assertTrue("back goes to the words", state.writingPost && state.words?.text?.startsWith("Today") == true)
        tools.runOnMainSync { state.dropPicked(); activity.finish() }
        SystemClock.sleep(1500)
        assertEquals("nothing left behind", 0, File(app.cacheDir, "made").listFiles().orEmpty().size)
    }

    @Test
    fun theAddedSoundPlaysWithTheVideoAndStopsWithIt() {
        tools.uiAutomation.executeShellCommand("input keyevent KEYCODE_WAKEUP").close()
        tools.uiAutomation.executeShellCommand("wm dismiss-keyguard").close()
        SystemClock.sleep(1500)
        val uri = asset("quiet.mp4")
        val audio = app.getSystemService(android.media.AudioManager::class.java)
        fun heard() = audio.activePlaybackConfigurations.size
        fun until(what: String, ok: () -> Boolean) { val end = SystemClock.uptimeMillis() + 90_000; while (!ok()) { assertTrue("waited for $what", SystemClock.uptimeMillis() < end); SystemClock.sleep(200) } }
        // Whatever an earlier screen was playing has to stop by itself once that screen is gone.
        until("silence from the screen before") { heard() == 0 }
        val activity = tools.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        // Orbit tidies up as it starts, so the sound is added after that, as it would be by a person.
        SystemClock.sleep(4000)
        val edit = VideoEdit(track = tune.copy(volume = 1f, fromMs = 500))
        tools.runOnMainSync { activity.setContent { OrbitTheme(true) { MaterialTheme(colorScheme = orbitColorScheme(OrbitTheme.colors)) { EditorScreen(uri, edit, {}, {}, {}) } } } }
        until("the added sound") { Log.i("SoundTest", "playing: ${audio.activePlaybackConfigurations}"); heard() == 1 }
        // The quiet video has no sound of its own, so what is playing is the added one. A tap on the video stops both.
        val w = app.resources.displayMetrics.widthPixels; val h = app.resources.displayMetrics.heightPixels; val down = SystemClock.uptimeMillis()
        listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP).forEach { a ->
            tools.uiAutomation.injectInputEvent(android.view.MotionEvent.obtain(down, SystemClock.uptimeMillis(), a, w / 2f, h * 0.45f, 0).apply { source = android.view.InputDevice.SOURCE_TOUCHSCREEN }, true)
            SystemClock.sleep(60)
        }
        until("silence after the tap") { heard() == 0 }
        SystemClock.sleep(2000)
        assertEquals("and it stays quiet", 0, heard())
        tools.runOnMainSync { activity.finish() }
    }
}
