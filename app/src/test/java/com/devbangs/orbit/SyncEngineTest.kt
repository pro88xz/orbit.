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

class SyncEngineTest {
    private val rate = SongBeat.RATE

    /** Drums and a tune, with the first beat at [first] seconds. [off] puts the tune between the beats, as in a lot of highlife. */
    private fun song(bpm: Double, seconds: Int, first: Double = 0.0, seed: Long = 1, off: Boolean = false, claps: Boolean = true, loose: Double = 0.0): FloatArray {
        val r = Random(seed); val x = FloatArray(seconds * rate); val beat = 60 / bpm
        fun put(at: Double, long: Double, v: (Double) -> Double) { val a = (at * rate).toInt(); for (i in 0 until (long * rate).toInt()) if (a + i in x.indices) x[a + i] += v(i.toDouble() / rate).toFloat() }
        var k = 0
        while (first + k * beat < seconds) {
            val t = first + k * beat + r.nextGaussian() * loose
            if (k % 4 == 0 || k % 4 == 2) put(t, 0.2) { 0.8 * sin(2 * PI * 58 * it * (1 + 0.6 * exp(-it * 30))) * exp(-it * 16) }
            if (claps && k % 2 == 1) put(t, 0.12) { 0.45 * r.nextGaussian() * exp(-it * 40) }
            val hz = 220 * Math.pow(2.0, r.nextInt(12) / 12.0); put(t + if (off) beat / 2 else 0.0, beat * 0.8) { 0.22 * sin(2 * PI * hz * it) * exp(-it * 5) }
            k++
        }
        for (i in x.indices) x[i] += (r.nextGaussian() * 0.004).toFloat()
        return x
    }

    /** How far the found beats are from the real ones, once the engine has found its feet. */
    private fun off(b: SongBeat.Beats, bpm: Double, first: Double): Double { val beat = 60 / bpm; return b.times.filter { it > 2 }.map { val k = Math.round((it - first) / beat); abs(it - first - k * beat) }.sorted().let { it[it.size * 9 / 10] } }

    @Test
    fun theBeatIsFoundAtEveryPace() {
        for ((i, bpm) in listOf(74.0, 88.0, 96.5, 104.0, 118.0, 128.0, 140.0).withIndex()) {
            val first = 0.13 * i; val b = SongBeat.listen(song(bpm, 24, first, i + 1L))!!
            val times = b.bpm / bpm; assertTrue("$bpm was heard as ${b.bpm}", listOf(1.0, 2.0, 0.5).any { abs(times - it) < 0.02 * it })
            assertTrue("$bpm is ${off(b, bpm * times.let { if (it > 1.5) 2 else 1 }, first)} s off", off(b, bpm * (if (times > 1.5) 2 else 1), first) < 0.035)
        }
    }

    @Test
    fun aTuneBetweenTheBeatsDoesntTurnThemAround() { val b = SongBeat.listen(song(104.0, 24, 0.2, 5, off = true))!!; assertTrue("${off(b, 104.0, 0.2)}", off(b, 104.0, 0.2) < 0.04) }

    @Test
    fun aDrummerIsNotAMachine() { val b = SongBeat.listen(song(98.0, 24, 0.1, 6, loose = 0.012))!!; assertTrue("${off(b, 98.0, 0.1)}", off(b, 98.0, 0.1) < 0.05) }

    @Test
    fun withoutABeatNothingIsMadeUp() { assertNull(SongBeat.listen(FloatArray(20 * rate))); assertNull("too short", SongBeat.listen(FloatArray(rate))) }

    // Watching

    /** A scene is a pattern with its own light. A ball floats over it, and is thrown from one side to the other at the hits. */
    private fun watch(seconds: Double, cuts: List<Double>, hits: List<Double>, fps: Int = 30, sameLight: Boolean = false): List<Moment> {
        val w = VideoEye.WIDE; val h = VideoEye.HIGH; val eye = VideoEye(w * h); val r = Random(4)
        for (f in 0 until (seconds * fps).toInt()) {
            val t = f.toDouble() / fps; val scene = cuts.count { it <= t + 1e-9 }; val swing = hits.withIndex().sumOf { (k, it) -> if (t >= it) (if (k % 2 == 0) 1 else -1) * (1 - exp(-(t - it) * 14)) else 0.0 }
            val pattern = Random(scene * 77L + 1); val base = IntArray(w * h) { if (sameLight) 60 + pattern.nextInt(120) else 30 + (scene * 67) % 150 + pattern.nextInt(24) }
            val cx = 9 + swing * 20 + sin(t) * 1.5; val cy = 22 + swing * 24
            eye.see(t, ByteArray(w * h) { i -> val x = i % w; val y = i / w; val ball = (x - cx) * (x - cx) + (y - cy) * (y - cy) < 60; ((if (ball) 235 else base[i]) + r.nextInt(3)).coerceIn(0, 255).toByte() })
        }
        return eye.moments()
    }

    @Test
    fun everyCutIsSeenOnItsPicture() {
        val cuts = listOf(1.4, 3.1, 4.7, 6.3, 8.2)
        for (same in listOf(false, true)) { val m = watch(10.0, cuts, emptyList(), sameLight = same).filter { it.cut }; assertEquals("same light $same: $m", cuts.size, m.size); m.zip(cuts).forEach { (a, b) -> assertTrue("$a for $b", abs(a.t - b) <= 0.034) } }
    }

    @Test
    fun suddenMovesAreSeenToo() {
        val hits = listOf(1.0, 2.2, 3.9, 5.5, 7.1); val m = watch(9.0, emptyList(), hits); assertTrue("$m", m.none { it.cut })
        hits.forEach { h -> assertTrue("$h in $m", m.any { abs(it.t - h) < 0.08 }) }; assertTrue("nothing invented: $m", m.size <= hits.size + 1)
    }

    @Test
    fun aStillVideoHasNoMoments() = assertEquals(emptyList<Moment>(), watch(6.0, emptyList(), emptyList()).filter { it.cut })

    // Matching

    private fun beats(bpm: Double, seconds: Int, first: Double = 0.0) = SongBeat.Beats(bpm, DoubleArray((seconds * bpm / 60).toInt()) { first + it * 60 / bpm })
    private fun ms(m: List<Moment>) = m.map { Math.round(it.t * 1000) }
    private fun ms(b: SongBeat.Beats) = b.times.map { Math.round(it * 1000) }

    @Test
    fun momentsLandOnTheBeatWithoutBendingTooFar() {
        val r = Random(9); var before = 0; var natural = 0; var tight = 0; var all = 0
        for (n in 0 until 30) {
            val song = beats(80.0 + r.nextInt(60), 60, 0.1); var t = 0.6; val m = ArrayList<Moment>(); while (t < 18) { m += Moment(t, r.nextInt(3) > 0, 0.5 + r.nextDouble() / 2); t += 0.5 + r.nextDouble() * 1.6 }
            val start = 5.0; val plain = SyncMatch.untouched(5_000, 20_000)
            for ((most, count) in listOf(0.10 to { b: Bend -> natural += SyncMatch.together(ms(m), ms(song), b).count { it } }, 0.25 to { b: Bend -> tight += SyncMatch.together(ms(m), ms(song), b).count { it } })) {
                val b = SyncMatch.bend(m, song, start, 20.0, most); count(b)
                assertTrue("bent ${b.most}", b.most <= most + 0.012); assertEquals(0L, b.points.first().shown); assertEquals(0L, b.points.first().source); assertEquals("nothing is left out", 20_000L, b.points.last().source)
                assertTrue("time only runs forward", b.points.zipWithNext().all { (a, c) -> c.shown > a.shown && c.source > a.source }); assertTrue("starts within half a beat", abs(b.songFromMs - 5_000) <= 30_000 / song.bpm + 1)
            }
            before += SyncMatch.together(ms(m), ms(song), plain).count { it }; all += m.size
        }
        println("on the beat: before $before, natural $natural, tight $tight of $all"); assertTrue("natural helps", natural > before * 1.6); assertTrue("tight nearly always", tight > all * 0.9)
    }

    @Test
    fun aVideoThatIsAlreadyOnTheBeatIsLeftAlone() {
        val song = beats(120.0, 40); val m = (1..18).map { Moment(it * 1.0, true, 1.0) }; val b = SyncMatch.bend(m, song, 4.0, 20.0, 0.25); assertTrue("${b.most}", b.most < 0.002); assertEquals(4_000L, b.songFromMs); assertEquals(20_000L, b.lengthMs)
    }

    @Test
    fun withNothingToMatchItRunsAsFilmed() { val b = SyncMatch.bend(emptyList(), beats(100.0, 30), 2.0, 12.0, 0.25); assertEquals(listOf(Bend.Point(0, 0), Bend.Point(12_000, 12_000)), b.points) }

    @Test
    fun theSongNeverStartsBeforeItCan() { val b = SyncMatch.bend(listOf(Moment(1.3, true, 1.0), Moment(2.1, true, 1.0)), beats(70.0, 30, 0.3), 0.5, 10.0, 0.1, earliest = 0.4); assertTrue("${b.songFromMs}", b.songFromMs >= 400) }

    @Test
    fun timeCanBeReadBothWays() {
        val b = Bend(listOf(Bend.Point(0, 0), Bend.Point(1_000, 1_100), Bend.Point(3_000, 2_900), Bend.Point(4_000, 3_900)), 500)
        assertEquals(1_100L, b.sourceAt(1_000)); assertEquals(550L, b.sourceAt(500)); assertEquals(2_000L, b.shownAt(2_000)); assertEquals(4_000L, b.lengthMs); assertEquals(1.1, b.speedAt(0), 1e-9); assertEquals(0.9, b.speedAt(1_100), 1e-9); assertEquals(1.0, b.speedAt(3_800), 1e-9)
        for (s in 0L..3_900L step 37) assertTrue(abs(b.sourceAt(b.shownAt(s)) - s) <= 1); assertEquals("past the end it runs on", 4_100L, b.shownAt(4_000)); assertEquals(0.1, b.most, 1e-9)
    }

    // What the rest of Orbit sees of it

    private val bend = Bend(listOf(Bend.Point(0, 0), Bend.Point(1_000, 1_100), Bend.Point(3_000, 2_900), Bend.Point(4_100, 4_000)), 620)
    private val track = AddedSound("whole.mp3", "Harmattan", 200_000, 0.7f, 40_000)
    private fun synced(mode: SyncMode) = Synced(mode, AddedSound("cut.wav", "Harmattan", 7_500, 0.5f, 500), bend, bend.copy(songFromMs = 700), 104.0, listOf(1_100, 2_900), listOf(true, false), listOf(500, 1_077, 1_654), "whole.mp3", 40_000, 300, 4_300)
    private val edit = VideoEdit(startMs = 300, endMs = 4_300, track = track, coverMs = 1_400, sync = synced(SyncMode.Natural))

    @Test
    fun aSyncedVideoRunsByItsOwnTime() {
        assertEquals(4_100L, edit.postMs(9_000)); assertEquals("the exact copy plays, as loud as before", AddedSound("cut.wav", "Harmattan", 7_500, 0.7f, 620), edit.heard)
        assertEquals("the cover stays the picture that was chosen", 1_000, edit.coverInPost(9_000)); assertEquals(1_000L, edit.inPost(1_400))
        val plain = edit.copy(sync = synced(SyncMode.Original)); assertNull(plain.bend); assertEquals(track, plain.heard); assertEquals(4_000L, plain.postMs(9_000)); assertEquals(1_100, plain.coverInPost(9_000))
    }

    /** Anything that makes the match wrong puts it aside. Changing it back brings it back. */
    @Test
    fun aMatchOnlyHoldsForWhatItWasMadeFor() {
        listOf(edit.copy(startMs = 500), edit.copy(endMs = 0), edit.copy(track = track.copy(fromMs = 41_000)), edit.copy(track = track.copy(file = "other.mp3")), edit.copy(track = null)).forEach { assertNull("$it", it.bend); assertEquals(it.track, it.heard) }
        assertEquals("a volume changes nothing", bend, edit.copy(track = track.copy(volume = 0.1f), voice = 0.2f).bend); assertEquals(bend, edit.copy(startMs = 500).copy(startMs = 300).bend)
    }

    @Test
    fun aDraftKeepsItsMatch() {
        assertEquals(edit, VideoEdit.decode(edit.encode())); assertNull(VideoEdit.decode("""{"track":{"file":"a","length":9000}}""").sync)
        val broken = edit.encode().replace("[0,0,1000,1100,3000,2900,4100,4000]", "[0,0,1000,1100,900,2900,4100,4000]"); assertTrue(broken != edit.encode()); assertNull("time never runs backwards", VideoEdit.decode(broken).sync); assertEquals(track, VideoEdit.decode(broken).track)
        assertNull("only files of our own", VideoEdit.decode(edit.encode().replace("cut.wav", "../cut.wav")).sync)
    }

    @Test
    fun theVideoMakerGetsTheSameTime() {
        val s = BendSpeeds(bend); assertEquals(1.1f, s.getSpeed(0), 1e-6f); assertEquals(1.1f, s.getSpeed(1_099_999), 1e-6f); assertEquals(0.9f, s.getSpeed(1_100_000), 1e-6f); assertEquals(1f, s.getSpeed(9_000_000), 1e-6f)
        assertEquals(1_100_000L, s.getNextSpeedChangeTimeUs(0)); assertEquals(2_900_000L, s.getNextSpeedChangeTimeUs(1_100_000)); assertEquals(androidx.media3.common.C.TIME_UNSET, s.getNextSpeedChangeTimeUs(2_900_000))
        assertEquals("one stretch", androidx.media3.common.C.TIME_UNSET, BendSpeeds(SyncMatch.untouched(0, 5_000)).getNextSpeedChangeTimeUs(0))
    }

    /** The song leads. A video that starts 200 ms late, and is heard about every 50 ms, is soon with it and then stays. */
    @Test
    fun thePreviewCatchesUpWithoutAStumble() {
        val long = SyncMatch.bend(List(20) { Moment(0.8 + it * 0.93, true, 1.0) }, beats(104.0, 60), 5.0, 20.0, 0.25); var video = 0.0; var speed = 1.0; var worst = 0L
        for (t in 0L..19_000L step 50) {
            video += speed * 50; val ahead = video.toLong() - long.sourceAt(t + 200); assertTrue("never lost", !BendFollow.lost(ahead)); speed = BendFollow.speed(long, video.toLong(), ahead).toDouble()
            if (t > 2_500) worst = maxOf(worst, abs(ahead))
        }
        assertTrue("$worst ms apart", worst <= 40)
    }
}
