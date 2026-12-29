package com.devbangs.orbit

import android.content.ContentValues
import android.media.AudioManager
import android.net.Uri
import android.os.SystemClock
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** Songs that are really saved on the phone, from the question to the part that ends up on the video. Needs Android 10 or later. */
@RunWith(AndroidJUnit4::class)
class SongsOnDeviceTest : HandsOn("songs") {
    /** Saves a sound the way another app would: quiet, loud from [loudFrom] for twelve seconds, quiet again. */
    private fun save(name: String, seconds: Int, loudFrom: Int): Uri {
        val rate = 8000; val n = seconds * rate; val b = ByteBuffer.allocate(44 + n * 2).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + n * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(n * 2)
        for (i in 0 until n) b.putShort((sin(2 * PI * 440 * i / rate) * 32000 * if (i / rate in loudFrom until loudFrom + 12) 0.9 else 0.08).toInt().toShort())
        val at = app.contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, ContentValues().apply { put(MediaStore.Audio.Media.DISPLAY_NAME, "$name.wav"); put(MediaStore.Audio.Media.MIME_TYPE, "audio/wav"); put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/OrbitTest"); put(MediaStore.Audio.Media.IS_PENDING, 1) })!!
        app.contentResolver.openOutputStream(at)!!.use { it.write(b.array()) }
        app.contentResolver.update(at, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
        return at
    }
    /** Whether there is a picture where the video belongs, and not an empty stage. */
    private fun lit() = tools.uiAutomation.takeScreenshot()?.let { b -> android.graphics.Color.luminance(b.copy(android.graphics.Bitmap.Config.ARGB_8888, false).getPixel(b.width / 2, b.height / 3)) > 0.05f } == true
    private fun step(what: String) { android.util.Log.i("SongsTest", "done: $what") }
    private fun sounding() = app.getSystemService(AudioManager::class.java).activePlaybackConfigurations.size

    @Test
    fun fromTheQuestionToTheVideo() {
        // A run that was stopped half way leaves its songs behind.
        app.contentResolver.delete(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, "${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?", arrayOf("Music/OrbitTest%"))
        val made = listOf(save("Palm_Wine Sunday", 45, 20), save("Night Bus Home", 150, 5), save("Copper Wire", 3, 0))
        try {
            wake(); prefs.edit().clear().putBoolean("onboarded", true).commit(); start(); SystemClock.sleep(4000)
            val clip = File(app.cacheDir, "quiet.mp4").also { f -> tools.context.assets.open("quiet.mp4").use { i -> f.outputStream().use { i.copyTo(it) } } }
            var edit = VideoEdit()
            show { EditorScreen(Uri.fromFile(clip), edit, { edit = it }, {}, {}) }
            tap("Sound"); tap("Add a sound")
            // Asked in Orbit's own words first, then by the phone.
            if (!Songs.allowed(app)) { until("Orbit's own question") { see("Your music, right here") != null }; shot("ask"); tap("Show my music"); until("the phone's question") { words().any { it.equals("Allow", true) } }; press(screen().first { it.text?.toString().equals("Allow", true) }) }
            until("the songs") { see("Palm Wine Sunday") != null && see("Night Bus Home") != null && see("Copper Wire") != null }
            assertEquals("nothing plays by itself", 0, sounding())
            // From here on something is always moving, and a software phone can need half a minute just to read its own screen.
            tap("Night Bus Home"); until("it to be heard", 200) { sounding() == 1 && see("Pause") != null && see("Use it") != null }; SystemClock.sleep(2500); shot("listen")
            tap("Pause"); until("it to stop", 200) { sounding() == 0 }; assertTrue("a tap on Pause pauses", see("Play") != null)
            type("palm"); until("only the one looked for", 200) { see("Palm Wine Sunday") != null && screen().none { it.text?.toString() == "Copper Wire" } }; shot("search")
            step("search"); tap("Palm Wine Sunday"); until("the next song", 200) { screen().count { it.text?.toString() == "Palm Wine Sunday" } == 2 }
            tap("Use it"); until("the parts", 200) { see("Choose the part") != null }
            until("the song to be read", 200) { screen().firstOrNull { it.text?.toString() == "Strongest part" || it.contentDescription?.toString() == "Strongest part" }?.let { n -> generateSequence(n) { it.parent }.take(3).all { it.isEnabled } } == true }; SystemClock.sleep(1500); until("the video beside the song", 200) { lit() }; shot("part")
            step("part"); tap("Strongest part"); until("the loud part", 200) { see("0:20 to") != null || see("0:19 to") != null }; SystemClock.sleep(1500); shot("strong")
            assertEquals("nothing is changed before it is used", null, edit.track)
            step("strongest"); tap("Use it"); until("it on the video", 200) { edit.track != null && see("Change") != null }; until("the video to be back in the editor", 200) { lit() }; shot("added")
            val track = edit.track!!; assertEquals("Palm Wine Sunday", track.name); assertTrue("${track.fromMs}", abs(track.fromMs - 20_000) <= 300); assertEquals(45_000L, track.lengthMs)
            tap("Part: "); until("the part again", 200) { see("Choose the part") != null }; tools.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK); until("the editor", 200) { see("Choose the part") == null && see("Change") != null }
            assertEquals("going back changes nothing", track, edit.track)
            close(); assertEquals(3, runBlocking { Songs.load(app) }.count { it.title in setOf("Palm Wine Sunday", "Night Bus Home", "Copper Wire") })
        } finally { made.forEach { app.contentResolver.delete(it, null, null) } }
    }
}
