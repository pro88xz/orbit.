package com.devbangs.orbit

import android.Manifest
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * song.mp3 is quiet, loud from 15 to 33 seconds, and quiet again. take1.mp4 was "recorded" while it played from 15 s, which
 * goes with the picture at 613 ms. take2.mp4 carries on from 19 s, with the picture at 380 ms. There is a room, some hiss, and
 * the 2048 samples by which a phone's encoder holds sound back. The finished videos stay in the folder "judge", so they can
 * also be measured by something that isn't Android. That is how it is known that the song in the MP3 starts 40.2 ms later than
 * the one the takes were made from, so in the MP3 the two moments come at 572.8 and 339.8 ms.
 */
@RunWith(AndroidJUnit4::class)
class RecordToSongOnDeviceTest : HandsOn("record") {
    private val rate = SongSync.RATE
    private val judge by lazy { File(app.cacheDir, "judge").apply { mkdirs() } }
    private fun asset(name: String) = File(app.cacheDir, name).also { f -> tools.context.assets.open(name).use { i -> f.outputStream().use { i.copyTo(it) } } }
    private fun whole() = (runBlocking { AddedSounds.take(app, Uri.fromFile(asset("song.mp3")), "Seven Rivers") } as AddedSounds.Taken.Ready).sound
    /** Always read from the beginning. After a jump, some decoders lose a piece and everything after it seems early. */
    private fun sound(f: File): FloatArray = runBlocking { SoundIn.mono({ it.setDataSource(f.path) }, 0L, 20_000, rate) }!!
    private fun FloatArray.at(ms: Long, forMs: Long) = copyOfRange((ms * rate / 1000).toInt(), ((ms + forMs) * rate / 1000).toInt())
    /** How much later the second is than the first, in milliseconds. */
    private fun apart(what: String, a: FloatArray, b: FloatArray): Double { val m = SongSync.match(b, a, 0.0, 400.0)!!; Log.i("RecordTest", "$what: ${m.ms} ms apart, ${"%.0f".format(m.strength)} times chance"); assertTrue("$what can't be compared", m.strength > 12); return m.ms }
    private fun near(what: String, off: Double, most: Double = 1.5) = assertTrue("$what is $off ms off", abs(off) <= most)

    @Test
    fun aPartIsCutToTheMillisecond() = runBlocking {
        val whole = whole()
        for (from in listOf(0L, 15_000L, 27_345L)) {
            val cut = AddedSounds.cut(app, whole, SongPart(from, 6_000, whole.lengthMs))!!
            // Read from the very beginning, so nothing depends on where a jump into the file lands.
            val all = FloatArray((from + 6_000).toInt() * rate / 1000); var n = -1L
            SoundIn.read({ it.setDataSource(AddedSounds.file(app, whole).path) }) { b, _ -> if (n < 0) n = b.atUs * b.rate / 1_000_000; for (i in 0 until b.frames) { val k = ((n + i) * rate / b.rate).toInt(); if (k < all.size) all[k] = b.mono(i) }; n += b.frames; n * rate / b.rate < all.size }
            near("cut at $from", apart("cut at $from", all.at(from, 6_000), sound(AddedSounds.file(app, cut)).at(AddedSounds.LEAD_MS, 6_000)), 1.0)
            assertEquals(AddedSounds.LEAD_MS, cut.fromMs); assertEquals(8_500.0, cut.lengthMs.toDouble(), 2.0)
        }
    }

    @Test
    fun thisPhoneKnowsHowFarItsEncoderHoldsBack() = runBlocking {
        val began = SystemClock.elapsedRealtime(); val n = EncoderDelay.samples(app); Log.i("RecordTest", "held back by $n samples, found in ${SystemClock.elapsedRealtime() - began} ms"); assertEquals(2048.0, n.toDouble(), 2.0)
    }

    /**
     * In the finished video the clean song has to be where the song itself is. The microphone's sound has to be what the
     * recording has [AddedSound.micLateMs] after the same picture, because that is how late it was. Then both are with the picture.
     */
    private fun inPlace(what: String, video: File, edit: VideoEdit, atMs: List<Long>): Long = runBlocking {
        val track = edit.track!!; val song = sound(AddedSounds.file(app, track)); val recorded = sound(video)
        val clean = VideoMaker.make(app, Uri.fromFile(video), edit) {}; val mic = VideoMaker.make(app, Uri.fromFile(video), edit.copy(sound = true, track = track.copy(volume = 0.0001f))) {}
        clean.copyTo(File(judge, "$what song.mp4".replace(' ', '-')), true); mic.copyTo(File(judge, "$what mic.mp4".replace(' ', '-')), true)
        val a = sound(clean); val b = sound(mic)
        for (at in atMs) { val s = song.at(track.startIn(edit.startMs) + at, 1_600); near("$what: the song at $at", apart("$what, song at $at", s, a.at(at, 1_600))); near("$what: the microphone at $at", apart("$what, microphone at $at", recorded.at(edit.startMs + track.micLateMs + at, 1_600), b.at(at, 1_600))) }
        val length = videoFacts(app, Uri.fromFile(clean)).durationMs; clean.delete(); mic.delete(); length
    }

    private fun heard(name: String, song: File, fromMs: Long, guess: Double) = runBlocking { SongSync.measure(app, Uri.fromFile(asset(name)), song, fromMs, guess) }.also { Log.i("RecordTest", "$name heard at ${it.ms}, microphone ${it.micLateMs} late") }

    @Test
    fun theCleanSongGoesWhereTheMicrophoneHeardIt() {
        val whole = whole(); val cut = runBlocking { AddedSounds.cut(app, whole, SongPart(15_000, 3_500, whole.lengthMs)) }!!; val take = asset("take1.mp4")
        AddedSounds.file(app, cut).copyTo(File(judge, "cut.wav"), true)
        val at = heard("take1.mp4", AddedSounds.file(app, cut), cut.fromMs, 480.0); assertEquals(46.4, at.micLateMs, 0.2); near("the first picture", at.ms - 572.8, 1.0)
        val edit = songEdit(cut, Math.round(at.ms), 3_500, videoFacts(app, Uri.fromFile(take)).durationMs, Math.round(at.micLateMs))
        assertEquals("exactly the part", 3_500.0, inPlace("one take", take, edit, listOf(0, 1_800)).toDouble(), 70.0)
        inPlace("trimmed", take, edit.copy(startMs = edit.startMs + 913), listOf(0))
    }

    @Test
    fun theSongRunsOnFromOneTakeToTheNext() {
        val whole = whole(); val cut = runBlocking { AddedSounds.cut(app, whole, SongPart(15_000, 8_000, whole.lengthMs)) }!!; val file = AddedSounds.file(app, cut)
        val a = heard("take1.mp4", file, cut.fromMs, 500.0); val b = heard("take2.mp4", file, cut.fromMs + 4_000, 300.0); near("take 1", a.ms - 572.8, 1.0)
        // The second take was made in a harsher room, with echoes ten times louder than the song. A picture lasts 33 ms.
        near("take 2", b.ms - 339.8, 3.0)
        fun take(name: String, at: SongSync.Heard) = SongTake(Uri.fromFile(asset(name)), Math.round(at.ms), 4_000, Math.round(at.micLateMs))
        val joined = runBlocking { VideoMaker.joined(app, listOf(take("take1.mp4", a), take("take2.mp4", b)), 2_000_000) {} }
        val length = videoFacts(app, Uri.fromFile(joined)).durationMs; assertEquals(8_000.0, length.toDouble(), 80.0)
        val all = sound(joined); joined.copyTo(File(judge, "joined.mp4"), true)
        near("the first take's own sound", apart("joined, first take", sound(asset("take1.mp4")).at(Math.round(a.ms + a.micLateMs) + 500, 1_600), all.at(500, 1_600)))
        near("the second take's own sound", apart("joined, second take", sound(asset("take2.mp4")).at(Math.round(b.ms + b.micLateMs) + 2_000, 1_600), all.at(6_000, 1_600)))
        // In the first take, right across the join, and in the second.
        inPlace("two takes", joined, songEdit(cut, 0, 8_000, length), listOf(500, 3_200, 6_000)); joined.delete()
    }

    /** With the real camera of this phone, from the pill to the editor. */
    @Test
    fun recordingToASong() {
        listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO, Songs.permission).forEach { tools.uiAutomation.grantRuntimePermission(app.packageName, it) }
        wake(); prefs.edit().clear().putBoolean("onboarded", true).commit(); start(); SystemClock.sleep(4000)
        val whole = whole(); val part = SongPart(15_000, 5_000, whole.lengthMs); val cut = runBlocking { AddedSounds.cut(app, whole, part) }!!
        val state = OrbitState().apply { createOpen = true }
        show { CreateFlow(state) }
        until("the camera", 200) { see("Add a song") != null }; shot("camera")
        tools.runOnMainSync { state.songToRecord = SongToRecord(whole, part, cut) }
        until("the song", 200) { see("Seven Rivers") != null && see("Films while it plays, for 00:05") != null }; shot("ready")
        press(screen().first { it.contentDescription?.toString() == "Film" })
        SystemClock.sleep(3500); shot("filming")
        until("the editor", 300) { state.pickedVideo != null && state.editing }; SystemClock.sleep(6000); shot("editor")
        val edit = state.edit; val track = edit.track!!; val facts = videoFacts(app, state.pickedVideo!!); Log.i("RecordTest", "recorded: $facts, $edit")
        assertEquals(cut.file, track.file); assertEquals("tied to where it was heard", edit.startMs, track.anchorMs); assertEquals(500L, track.startIn(edit.startMs)); assertTrue("no longer than the part: $edit", edit.keptMs(facts.durationMs) in 300..5_060)
        // A software phone plays sound at half its speed, so how long and how exact can only be judged from files, as above.
        assertTrue("the video starts before the song: $edit", edit.startMs > 0)
        close(); deleteCapturedClip(app, state.pickedVideo!!)
    }
}
