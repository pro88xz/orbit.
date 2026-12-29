package com.devbangs.orbit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/** Songs played by a small speaker into a room and picked up by a microphone. The start has to be found to the millisecond. */
class SongSyncTest {
    private val rate = SongSync.RATE

    /** Chords, a tune and drums at 120 beats a minute. A [loop] is the same two seconds over and over, as in much dance music. */
    private fun song(seconds: Int, seed: Long, loop: Boolean = false, tuning: Double = 1.0, bpm: Int = 120): FloatArray {
        val r = Random(seed); val out = FloatArray(seconds * rate); val beat = rate * 60 / bpm
        val notes = IntArray(seconds * 4) { r.nextInt(12) }; val hits = Array(8) { FloatArray(rate / 5) { i -> (r.nextGaussian() * exp(-i / 300.0)).toFloat() } }
        for (i in out.indices) {
            val step = (i / (beat / 2)).let { if (loop) it % 8 else it }; val t = i.toDouble() / rate; val into = i % (beat / 2)
            val hz = tuning * 220 * Math.pow(2.0, notes[step % notes.size] / 12.0); val chord = tuning * 110 * Math.pow(2.0, notes[(step / 4 * 4) % notes.size] / 12.0)
            var v = 0.0
            for (h in 1..6) v += sin(2 * PI * hz * h * t) / h * 0.3 * exp(-into / 2500.0) + sin(2 * PI * chord * h * t) / h * 0.15
            val hit = i % beat; if (hit < rate / 5) v += hits[if (loop) (i / beat) % 4 else (i / beat) % 8][hit] * 0.5
            out[i] = v.toFloat()
        }
        return out
    }

    /** What a microphone gets: no low notes, echoes for [echo] seconds, then hiss and somebody singing on top. */
    private fun heard(song: FloatArray, lateMs: Double, seed: Long, echo: Double = 0.4, hiss: Double = 0.0, voice: Double = 0.0, far: Double = 0.12): FloatArray {
        val r = Random(seed); val late = (lateMs * rate / 1000).toInt(); val out = FloatArray(song.size)
        val room = FloatArray((echo * rate).toInt().coerceAtLeast(1)) { i -> if (i == 0) 1f else (r.nextGaussian() * far * exp(-6.9 * i / (echo * rate))).toFloat() }
        val thin = FloatArray(song.size); var low = 0f; for (i in song.indices) { low += 0.3f * (song[i] - low); thin[i] = song[i] - low }
        for (i in thin.indices) if (thin[i] != 0f) for (k in room.indices step (if (far > 0.12) 1 else 3)) { val at = i + late + k; if (at < out.size) out[at] += thin[i] * room[k] }
        val loud = kotlin.math.sqrt(out.sumOf { (it * it).toDouble() } / out.size)
        for (i in out.indices) { val t = i.toDouble() / rate; out[i] = (out[i] + r.nextGaussian() * loud * hiss + voice * loud * (1..12).sumOf { h -> sin(2 * PI * (190 + 25 * sin(t * 5)) * h * t) / h } * (0.6 + 0.4 * sin(t * 3))).toFloat() }
        return out
    }

    private fun right(what: String, late: Double, heard: FloatArray, song: FloatArray, guess: Double) {
        val m = SongSync.match(heard, song, guess, 700.0)!!; val said = "$what: late by $late, found ${m.ms}, ${"%.1f".format(m.strength)} times chance"; println(said)
        assertTrue(said, abs(m.ms - late) <= 1.0); assertEquals(said, m.ms, SongSync.find(heard, song, guess, 700.0)!!, 0.0)
    }
    private fun wrong(what: String, heard: FloatArray, song: FloatArray) {
        val m = SongSync.match(heard, song, 300.0, 700.0); println("$what: ${"%.1f".format(m?.strength ?: 0.0)} times chance"); assertNull(what, SongSync.find(heard, song, 300.0, 700.0))
    }

    @Test
    fun theStartIsFoundToTheMillisecond() {
        for ((i, late) in listOf(0.0, 37.0, 412.5, 988.0).withIndex()) { val s = song(8, 10L + i); right("a room", late, heard(s, late, i.toLong()), s, late + 180) }
    }

    @Test
    fun noiseEchoesAndSingingDontMoveIt() {
        val s = song(8, 3)
        right("a noisy street", 300.0, heard(s, 300.0, 1, hiss = 2.0), s, 200.0); right("a big hall", 300.0, heard(s, 300.0, 2, echo = 1.2), s, 400.0)
        right("singing louder than the song", 300.0, heard(s, 300.0, 3, voice = 3.0, hiss = 0.3), s, 200.0)
    }

    /** A speaker across a bare room: the echoes together are ten times louder than the sound itself, and one of them often louder too. */
    @Test
    fun theSoundItselfComesBeforeItsEchoes() {
        for (seed in 1L..6L) { val s = song(6, 40 + seed); right("across the room $seed", 300.0, heard(s, 300.0, seed, echo = 0.4, hiss = 0.2, far = 0.21), s, 380.0) }
    }

    /** The same two seconds again and again match at every turn, so only the clocks can say which turn it was. */
    @Test
    fun aLoopIsNotPutOneTurnAway() { val s = song(8, 5, loop = true); right("a loop", 520.0, heard(s, 520.0, 4), s, 640.0) }

    @Test
    fun aShortTakeIsEnough() { val s = song(8, 6); right("two seconds", 250.0, heard(s, 250.0, 5).copyOf(2 * rate + 2000), s, 300.0) }

    @Test
    fun withHeadphonesNothingIsMadeUp() {
        val s = song(8, 7); val r = Random(1)
        wrong("only a voice", heard(FloatArray(8 * rate) { 1e-4f * r.nextGaussian().toFloat() }, 0.0, 6, voice = 2.0, hiss = 0.5), s)
        for (i in 1..6) wrong("another song $i", heard(song(8, 90L + i, tuning = 1 + i * 0.013, bpm = 84 + i * 13), 300.0, 7), s)
        wrong("silence", FloatArray(8 * rate), s); wrong("nothing", FloatArray(10), s)
    }

    @Test
    fun theClocksSayWhereToListen() {
        val c = SongClock(); assertEquals(0.0, c.guess(), 0.0)
        // The recording began at 1 s. News of it takes 60 to 200 ms. The song was heard from 1.4 s.
        for (i in 1..40) { val now = 1_000_000_000L + i * 100_000_000L; c.video(now + 60_000_000L + (i * 37 % 140) * 1_000_000L, i * 100_000_000L); c.song(now, i * 100L - 400) }
        assertTrue("${c.guess()}", c.guess() in 330.0..400.0)
    }
}
