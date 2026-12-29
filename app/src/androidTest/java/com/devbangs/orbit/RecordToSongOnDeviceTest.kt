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
 * song.mp3 is quiet, loud from 15 to 33 seconds, and quiet again. take1.mp4 was "recorded" while it played from 15 s, heard
 * after 613 ms, in a room with some hiss. take2.mp4 carries on from 19 s, heard after 380 ms. Both were made from the song
 * before it was an MP3, and an MP3 starts with 50 ms of nothing, so in the MP3 the same moments come after 563 and 330 ms.
 */
@RunWith(AndroidJUnit4::class)
class RecordToSongOnDeviceTest : HandsOn("record") {
    private val rate = SongSync.RATE
    private fun asset(name: String) = File(app.cacheDir, name).also { f -> tools.context.assets.open(name).use { i -> f.outputStream().use { i.copyTo(it) } } }
    private fun whole() = (runBlocking { AddedSounds.take(app, Uri.fromFile(asset("song.mp3")), "Seven Rivers") } as AddedSounds.Taken.Ready).sound
    private fun sound(f: File, fromMs: Long, forMs: Long) = runBlocking { SoundIn.mono({ it.setDataSource(f.path) }, fromMs, forMs, rate) }!!
    /** How much later the second is than the first, in milliseconds. */
    private fun apart(what: String, a: FloatArray, b: FloatArray): Double { val m = SongSync.match(b, a, 0.0, 400.0)!!; Log.i("RecordTest", "$what: ${m.ms} ms apart, ${"%.0f".format(m.strength)} times chance"); assertTrue("$what can't be compared", m.strength > 12); return m.ms }

    @Test
    fun aPartIsCutToTheMillisecond() = runBlocking {
        val whole = whole()
        for (from in listOf(0L, 15_000L, 27_345L)) {
            val cut = AddedSounds.cut(app, whole, SongPart(from, 6_000, whole.lengthMs))!!
            // Read from the very beginning, so nothing depends on where a jump into the file lands.
            val all = FloatArray((from + 6_000).toInt() * rate / 1000); var n = 0L
            SoundIn.read({ it.setDataSource(AddedSounds.file(app, whole).path) }) { b, _ -> for (i in 0 until b.frames) { val k = ((n + i) * rate / b.rate).toInt(); if (k < all.size) all[k] = b.mono(i) }; n += b.frames; n * rate / b.rate < all.size }
            val off = apart("cut at $from", all.copyOfRange(from.toInt() * rate / 1000, all.size), sound(AddedSounds.file(app, cut), AddedSounds.LEAD_MS, 6_000))
            assertTrue("$off", abs(off) <= 1.0); assertEquals(AddedSounds.LEAD_MS, cut.fromMs); assertEquals(8_500.0, cut.lengthMs.toDouble(), 2.0)
        }
    }

    /** The finished video with only the microphone in it, and the same with only the clean song, have to sound at the same time. */
    private fun together(what: String, video: Uri, edit: VideoEdit, atMs: List<Long>) = runBlocking {
        val mic = VideoMaker.make(app, video, edit.copy(sound = true, track = null)) {}; val song = VideoMaker.make(app, video, edit) {}
        for (at in atMs) { val off = apart("$what at $at", sound(mic, at, 1_800), sound(song, at, 1_800)); assertTrue("$what at $at: $off ms apart", abs(off) <= 5.0) }
        // And against the song itself: what should be heard with the first picture is heard with the first picture.
        val track = edit.track!!; val late = apart("$what, finished video", sound(AddedSounds.file(app, track), track.startIn(edit.startMs), 1_800), sound(song, 0, 1_800)); assertTrue("$what: sound $late ms behind the picture", abs(late) <= 12.0)
        val length = videoFacts(app, Uri.fromFile(song)).durationMs; mic.delete(); song.delete(); length
    }

    @Test
    fun theCleanSongGoesWhereTheMicrophoneHeardIt() = runBlocking {
        val whole = whole(); val part = SongPart(15_000, 4_000, whole.lengthMs); val cut = AddedSounds.cut(app, whole, part)!!; val take = Uri.fromFile(asset("take1.mp4"))
        val at = SongSync.measure(app, take, AddedSounds.file(app, cut), cut.fromMs, 480.0); Log.i("RecordTest", "heard at $at"); assertTrue("$at", abs(at - 563) <= 15)
        val edit = songEdit(cut, Math.round(at), 4_000, videoFacts(app, take).durationMs)
        assertEquals("exactly the part", 4_000.0, together("one take", take, edit, listOf(0, 2_100)).toDouble(), 70.0)
        together("trimmed afterwards", take, edit.copy(startMs = edit.startMs + 900), listOf(0, 1_200)); Unit
    }

    @Test
    fun theSongRunsOnFromOneTakeToTheNext() = runBlocking {
        val whole = whole(); val cut = AddedSounds.cut(app, whole, SongPart(15_000, 8_000, whole.lengthMs))!!; val file = AddedSounds.file(app, cut)
        val one = Uri.fromFile(asset("take1.mp4")); val two = Uri.fromFile(asset("take2.mp4"))
        val a = SongSync.measure(app, one, file, cut.fromMs, 500.0); val b = SongSync.measure(app, two, file, cut.fromMs + 4_000, 500.0); Log.i("RecordTest", "heard at $a and $b"); assertTrue("$b", abs(b - 330) <= 15)
        val began = SystemClock.elapsedRealtime(); val joined = VideoMaker.joined(app, listOf(SongTake(one, Math.round(a), 4_000), SongTake(two, Math.round(b), 4_000)), 2_000_000) {}; Log.i("RecordTest", "joined in ${SystemClock.elapsedRealtime() - began} ms")
        val length = videoFacts(app, Uri.fromFile(joined)).durationMs; assertEquals(8_000.0, length.toDouble(), 80.0)
        // In the first take, right across the join, and in the second.
        together("two takes", Uri.fromFile(joined), songEdit(cut, 0, 8_000, length), listOf(500, 3_100, 5_800)); joined.delete(); Unit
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
        assertEquals(cut.file, track.file); assertEquals("tied to where it was heard", edit.startMs, track.anchorMs); assertEquals(500L, track.startIn(edit.startMs)); assertEquals("exactly the part", 5_000.0, edit.keptMs(facts.durationMs).toDouble(), 60.0)
        assertTrue("the video starts before the song: $edit", edit.startMs in 1..4_000)
        close(); deleteCapturedClip(app, state.pickedVideo!!)
    }
}
