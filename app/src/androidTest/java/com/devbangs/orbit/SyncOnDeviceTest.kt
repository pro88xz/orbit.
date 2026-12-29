package com.devbangs.orbit

import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * cuts.mp4 has eight cuts and four sudden moves at known times, and beeps at each of them. song.mp3 has a beat every 60/104 of
 * a second, counted from 40 ms into the file. Everything is measured again in the finished video, with nothing carried over.
 */
@RunWith(AndroidJUnit4::class)
class SyncOnDeviceTest : HandsOn("sync") {
    private val cuts = listOf(1.4, 2.5, 3.7, 5.3, 6.6, 8.1, 9.4, 10.9); private val hits = listOf(2.0, 4.6, 7.3, 10.2)
    private val beat = 60.0 / 104
    private fun asset(name: String) = File(app.cacheDir, name).also { f -> tools.context.assets.open(name).use { i -> f.outputStream().use { i.copyTo(it) } } }
    private fun look(f: File, startMs: Long, endMs: Long) = runBlocking { VideoWatch.look({ it.setDataSource(f.path) }, startMs, endMs) {} }!!
    private fun sound(f: File) = runBlocking { SoundIn.mono({ it.setDataSource(f.path) }, 0L, 40_000, SongSync.RATE) }!!

    @Test
    fun theFinishedVideoIsOnTheBeat() {
        val clip = asset("cuts.mp4"); val whole = (runBlocking { AddedSounds.take(app, Uri.fromFile(asset("song.mp3")), "Seven Rivers") } as AddedSounds.Taken.Ready).sound
        val facts = videoFacts(app, Uri.fromFile(clip)); val before = VideoEdit(startMs = 200, endMs = 11_700, track = whole.copy(fromMs = 16_000, volume = 1f), voice = 0.6f)
        val news = ArrayList<SyncNews>(); val began = SystemClock.elapsedRealtime()
        val synced = (runBlocking { Syncing.run(app, Uri.fromFile(clip), before, facts.durationMs) { news += it } } as Syncing.Done.Ready).synced
        Log.i("SyncTest", "synced in ${SystemClock.elapsedRealtime() - began} ms, ${synced.bpm} beats a minute, natural ${synced.natural.most}, tight ${synced.tight.most}, moments ${synced.moments}, points ${synced.tight.points}")
        // What was seen, against what is really there.
        val real = (cuts.map { it to true } + hits.map { it to false }).sortedBy { it.first }
        assertEquals("every one of them, and nothing else", real.size, synced.moments.size); synced.moments.zip(real).forEach { (found, r) -> assertTrue("$found for ${r.first}", abs(found + 200 - r.first * 1000) <= 70) }; assertEquals(real.map { it.second }, synced.cuts)
        assertTrue("${synced.bpm}", listOf(104.0, 52.0, 208.0).any { abs(synced.bpm - it) < 1.5 }); assertEquals("somebody could be talking", SyncMode.Natural, synced.mode); assertEquals(listOf(0, 1, 2), news.map { it.step }.distinct())

        for (mode in listOf(SyncMode.Natural, SyncMode.Tight)) {
            val edit = before.copy(sync = synced.copy(mode = mode)); val made = runBlocking { VideoMaker.make(app, Uri.fromFile(clip), edit) {} }; made.copyTo(File(app.cacheDir, "sync-${mode.id}.mp4"), true)
            val length = videoFacts(app, Uri.fromFile(made)).durationMs; assertEquals("as long as promised", edit.postMs(facts.durationMs).toDouble(), length.toDouble(), 80.0)
            // Where the song is in the finished video, found by listening to it.
            val heard = edit.heard!!; val quiet = runBlocking { VideoMaker.make(app, Uri.fromFile(clip), edit.copy(voice = 0f)) {} }
            val song = sound(AddedSounds.file(app, heard)); val from = (heard.fromMs * SongSync.RATE / 1000).toInt(); val at = SongSync.match(sound(quiet), song.copyOfRange(from, from + 8 * SongSync.RATE), 0.0, 300.0)!!
            Log.i("SyncTest", "${mode.id}: the song is ${at.ms} ms late, ${at.strength.toInt()} times chance"); assertTrue("${at.ms}", abs(at.ms) <= 1.5)
            // Where the cuts and moves are, found by watching it again, against the beat the song really has.
            val seen = look(made, 0, length).map { it.t * 1000 }; val zero = 16_000 - AddedSounds.LEAD_MS + heard.fromMs - 40.2
            val off = seen.map { t -> val b = (t + zero) / 1000 / (beat / 2); abs(b - Math.round(b)) * beat / 2 * 1000 }
            Log.i("SyncTest", "${mode.id}: ${off.count { it <= 50 }} of ${seen.size} on the beat, off by ${off.map { Math.round(it) }}")
            assertTrue("$seen", seen.size in 11..13); // These cuts are spaced so awkwardly that a tenth faster or slower only reaches half of them.
            assertTrue("${mode.id}: $off", off.count { it <= 50 } >= if (mode == SyncMode.Tight) 10 else 5)
            made.delete(); quiet.delete()
        }
    }

    /** From the button to the finished match, and there and back between the three. */
    @Test
    fun fromTheButtonToTheBeat() {
        wake(); prefs.edit().clear().putBoolean("onboarded", true).commit(); start(); SystemClock.sleep(4000)
        val clip = asset("cuts.mp4"); val whole = (runBlocking { AddedSounds.take(app, Uri.fromFile(asset("song.mp3")), "Seven Rivers") } as AddedSounds.Taken.Ready).sound
        var edit = VideoEdit(startMs = 200, endMs = 11_700, track = whole.copy(fromMs = 16_000, volume = 1f), sound = false)
        show { EditorScreen(Uri.fromFile(clip), edit, { edit = it }, {}, {}) }
        tap("Sound"); tap("Sync video"); until("the explanation", 200) { see("Make them one") != null }; shot("tell")
        press(screen().filter { it.text?.toString() == "Sync video" }.maxByOrNull { n -> android.graphics.Rect().also(n::getBoundsInScreen).top }!!)
        until("the work", 200) { see("found") != null || see("Watching") != null }; shot("work")
        until("the result", 400) { edit.sync != null && see("Tight") != null }; SystemClock.sleep(4000); shot("result")
        assertEquals("nobody is talking", SyncMode.Tight, edit.sync!!.mode); assertTrue(edit.bend != null)
        tap("Original"); until("the original", 200) { edit.sync!!.mode == SyncMode.Original }; assertEquals("nothing is lost", null, edit.bend); shot("original")
        tap("Natural"); until("the gentle one", 200) { edit.sync!!.mode == SyncMode.Natural }
        close()
    }
}
