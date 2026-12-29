package com.devbangs.orbit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class RecordToSongTest {
    private fun levels(vararg part: Pair<Int, Float>) = part.flatMap { (seconds, loud) -> List(seconds * 20) { i -> loud * (if (i % 10 < 3) 1f else 0.86f) } }.toFloatArray()

    /** Verse, chorus, verse, a louder chorus, and a quiet end. */
    @Test
    fun theStrongestPartIsAWholeChorus() {
        val l = levels(8 to 0.3f, 40 to 0.6f, 24 to 0.85f, 40 to 0.6f, 32 to 0.95f, 12 to 0.3f); val best = SoundShape.best(l, 156_000)
        assertTrue("$best", abs(best.fromMs - 112_000) <= 400 && abs(best.toMs - 144_000) <= 400)
    }

    @Test
    fun aLongStrongEndIsNotCutShort() {
        val best = SoundShape.best(levels(60 to 0.4f, 90 to 0.9f), 150_000); assertEquals("as long as it may be", 60_000L, best.forMs, 1_000L); assertTrue("$best", best.fromMs >= 59_000)
    }

    @Test
    fun songsWithNothingToFindStillHaveAPart() {
        assertEquals(SongPart(0, 30_000, 200_000), SoundShape.best(FloatArray(4000) { 0.5f }, 200_000)); assertEquals(SongPart(0, 9_000, 9_000), SoundShape.best(FloatArray(180) { 0.5f }, 9_000)); assertEquals(0L, SoundShape.best(FloatArray(0), 100_000).fromMs)
    }

    private fun assertEquals(what: String, a: Long, b: Long, off: Long) = assertTrue("$what: $a and $b", abs(a - b) <= off)

    @Test
    fun eitherEndMovesAlone() {
        val p = SongPart(60_000, 30_000, 240_000)
        assertEquals(SongPart(40_000, 50_000, 240_000), p.startingAt(40_000)); assertEquals(SongPart(60_000, 100_000, 240_000), p.endingAt(160_000))
        assertEquals("never shorter than three seconds", SongPart(87_000, 3_000, 240_000), p.startingAt(89_500)); assertEquals(SongPart(60_000, 3_000, 240_000), p.endingAt(10))
        assertEquals("never longer than the camera records", 180_000L, SongPart(0, 30_000, 400_000).endingAt(400_000).forMs); assertEquals(SongPart(120_000, 180_000, 400_000), SongPart(200_000, 100_000, 400_000).startingAt(0))
        assertEquals("never past the end", SongPart(60_000, 180_000, 240_000), p.endingAt(999_999))
    }

    @Test
    fun movingAndLengthsStayInsideTheSong() {
        val p = SongPart(200_000, 30_000, 240_000)
        assertEquals(210_000L, p.movedTo(999_999).fromMs); assertEquals(0L, p.movedTo(-5).fromMs); assertEquals(SongPart(180_000, 60_000, 240_000), p.lasting(60_000)); assertEquals(SongPart(200_000, 15_000, 240_000), p.lasting(15_000))
        val short = SongPart(0, 2_000, 2_000); assertEquals(short, short.lasting(60_000)); assertEquals(short, short.startingAt(1_000)); assertEquals(short, short.endingAt(1_000)); assertEquals(short, short.movedTo(500))
    }

    @Test
    fun aFingerTakesHoldOfTheNearestThing() {
        assertEquals(Grab.Start, grabAt(95f, 100f, 300f, 30f)); assertEquals(Grab.Start, grabAt(110f, 100f, 300f, 30f)); assertEquals(Grab.End, grabAt(320f, 100f, 300f, 30f)); assertEquals(Grab.Move, grabAt(200f, 100f, 300f, 30f)); assertEquals(Grab.Jump, grabAt(20f, 100f, 300f, 30f))
        assertEquals("even a narrow part can be held in the middle", Grab.Move, grabAt(106f, 100f, 112f, 30f)); assertEquals(Grab.End, grabAt(111f, 100f, 112f, 30f))
    }

    /** The song is heard 740 ms into the file. From then on they belong together. */
    @Test
    fun trimmingNeverPullsTheSongFromThePicture() {
        val cut = AddedSound("c.wav", "Harmattan", 34_500, fromMs = AddedSounds.LEAD_MS); val edit = songEdit(cut, 740, 32_000, 33_100); val track = edit.track!!
        assertEquals(740L, edit.startMs); assertEquals(32_740L, edit.endMs); assertEquals("only the clean song", 0f, edit.voiceVolume, 0f); assertEquals(1f, track.volume, 0f); assertEquals(740L, edit.floorMs)
        assertEquals("the part starts with the first picture", 500L, track.at(740, 740)); assertEquals(5_500L, track.at(5_740, 740))
        assertEquals("trimmed by four seconds, the same moment still goes with the same picture", 5_500L, track.at(5_740, 4_740)); assertEquals(4_500L, track.startIn(4_740)); assertNull(track.at(4_000, 4_740))
        assertEquals("moved later by ear", 5_400L, track.copy(lateMs = 100).at(5_740, 740)); assertEquals("even at the start of the part", 400L, track.copy(lateMs = 100).startIn(740)); assertEquals(600L, track.copy(lateMs = -100).startIn(740))
        assertEquals("a take that ran to the end needs no cut", 0L, songEdit(cut, 740, 32_360, 33_100).endMs)
    }

    /** A sound added afterwards is not tied to anything. It starts wherever the video starts. */
    @Test
    fun anAddedSoundStillStartsWithTheVideo() {
        val s = AddedSound("a.mp3", "Tune", 60_000, fromMs = 20_000); assertEquals(20_000L, s.at(3_000, 3_000)); assertEquals(21_000L, s.at(4_000, 3_000)); assertNull(s.at(2_000, 3_000)); assertNull(s.at(90_000, 3_000)); assertEquals(0L, VideoEdit(track = s).floorMs)
    }

    @Test
    fun aDraftRemembersThatTheyBelongTogether() {
        val edit = songEdit(AddedSound("c.wav", "Harmattan", 34_500), 740, 32_000, 33_100, 43).let { it.copy(track = it.track!!.copy(lateMs = -40)) }
        assertEquals(edit, VideoEdit.decode(edit.encode()))
        val old = VideoEdit.decode("""{"track":{"file":"a","length":9000,"from":500}}""").track!!; assertNull(old.anchorMs); assertEquals(0L, old.lateMs)
        assertEquals("nobody moves it by a minute", AddedSound.MOST_LATE, VideoEdit.decode("""{"track":{"file":"a","length":9000,"anchor":10,"late":60000}}""").track!!.lateMs)
    }

    @Test
    fun theCopyOfAPartIsAPlainSoundFile() {
        val h = java.nio.ByteBuffer.wrap(AddedSounds.wavHead(44_100, 2, 1_000)).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        assertEquals(1036, h.getInt(4)); assertEquals(2, h.getShort(22).toInt()); assertEquals(44_100, h.getInt(24)); assertEquals(176_400, h.getInt(28)); assertEquals(16, h.getShort(34).toInt()); assertEquals(1_000, h.getInt(40)); assertEquals(44, h.capacity())
    }

    /** Runs a sound of 1, 2, 3… at 1000 samples a second through it, in uneven pieces. */
    private fun placed(earlierMs: Long, lastsMs: Long, samples: Int): List<Int> {
        val p = SoundInPlace(earlierMs * 1000, if (lastsMs < 0) -1 else lastsMs * 1000); p.configure(androidx.media3.common.audio.AudioProcessor.AudioFormat(1000, 1, androidx.media3.common.C.ENCODING_PCM_16BIT)); p.flush()
        val out = ArrayList<Int>(); fun take() { val b = p.output.asShortBuffer(); while (b.hasRemaining()) out += b.get().toInt() }
        var next = 1
        for (n in generateSequence(1) { it % 7 + 2 }) { if (next > samples) break; val m = minOf(n, samples - next + 1); val b = java.nio.ByteBuffer.allocateDirect(m * 2).order(java.nio.ByteOrder.nativeOrder()); repeat(m) { b.putShort(next++.toShort()) }; b.flip(); p.queueInput(b); assertEquals("all of it is taken", 0, b.remaining()); take() }
        p.queueEndOfStream(); take(); return out
    }

    @Test
    fun aSoundIsPutBackInItsPlace() {
        assertEquals((6..40).toList(), placed(5, -1, 40)); assertEquals(List(4) { 0 } + (1..10), placed(-4, -1, 10))
        assertEquals("cut to its length", (4..23).toList(), placed(3, 20, 40)); assertEquals("filled up to its length", (4..10).toList() + List(13) { 0 }, placed(3, 20, 10)); assertEquals(List(2) { 0 } + (1..6), placed(-2, 8, 40)); assertEquals("nothing came at all", List(5) { 0 }, placed(3, 5, 0))
    }

    /** On this phone a jump is heard 140 ms late. After two of them the song is with the picture, and it is then left in peace. */
    @Test
    fun thePreviewLearnsHowLateAJumpIsHeard() {
        val f = SoundFollow(); var heardFrom = 0L; var since = 0L; var jumps = 0; var off = 0L
        for (clock in 0L..20_000L step 50) {
            val want = clock + 500; val at = if (jumps == 0) 0L else heardFrom + (clock - since - 140).coerceAtLeast(0L); off = at - want
            f.jump(want, at, clock)?.let { heardFrom = it; since = clock; jumps++ }
        }
        assertTrue("off by $off", abs(off) <= 25); assertEquals("a start and one correction", 2, jumps)
        f.paused(); val again = f.jump(50_000, 20_500, 30_000)!!; assertEquals("the next start already allows for it", 50_140L, again)
    }

    @Test
    fun thePreviewDoesNotStutterForever() {
        val f = SoundFollow(); val r = java.util.Random(3); var jumps = 0
        for (clock in 0L..60_000L step 50) if (f.jump(clock, clock + r.nextInt(300) - 150, clock) != null) jumps++
        assertTrue("$jumps", jumps <= 4)
    }
}
