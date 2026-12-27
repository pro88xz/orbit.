package com.devbangs.orbit

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SoundAndWordsTest {
    private val tune = AddedSound("a1.m4a", "Highlife \"demo\"", 20_000, 0.4f, 3_000)

    @Test
    fun anAddedSoundSurvivesBeingSaved() {
        val edit = VideoEdit(sound = true, voice = 0.25f, track = tune)
        val back = VideoEdit.decode(edit.encode())
        assertEquals(0.25f, back.voice, 0.001f)
        assertEquals(tune.copy(volume = 0f), back.track!!.copy(volume = 0f)); assertEquals(0.4f, back.track!!.volume, 0.001f)
        // A draft from before sounds, and one somebody tampered with.
        assertEquals(VideoEdit(sound = false), VideoEdit.decode("""{"sound":false}"""))
        listOf("""{"track":{"file":"../prefs.xml","length":9}}""", """{"track":{"file":"","length":9}}""", """{"track":{"file":"a"}}""", """{"track":7}""").forEach { assertNull(it, VideoEdit.decode(it).track) }
        assertEquals(9L, VideoEdit.decode("""{"track":{"file":"a","length":9,"from":500}}""").track!!.fromMs)
    }

    @Test
    fun changingTheSoundMeansANewFile() {
        val clip = VideoFacts(1080, 1920, 15_000, 20_000_000)
        listOf(VideoEdit(track = tune), VideoEdit(voice = 0.5f), VideoEdit(sound = false)).forEach { assertTrue("$it", MakeRules.mustMake(it, clip)) }
        assertFalse(MakeRules.mustMake(VideoEdit(), clip))
        assertEquals("off is off, whatever the slider says", 0f, VideoEdit(sound = false, voice = 0.8f).voiceVolume, 0f)
    }

    @Test
    fun theAddedSoundStaysInStepWithTheVideo() {
        assertEquals(3_000L, tune.at(2_000, 2_000)); assertEquals(8_500L, tune.at(7_500, 2_000))
        assertNull("before the kept part", tune.at(1_000, 2_000))
        assertNull("it plays once and then stops", tune.at(19_100, 2_000))
    }

    @Test
    fun everyKindOfSoundBecomesStereo() {
        assertArrayEquals(floatArrayOf(0.5f, 0f, 0f, 0.5f), VideoMaker.stereo(2, 0.5f), 0f)
        for (channels in 2..8) {
            val m = VideoMaker.stereo(channels, 1f)
            assertEquals(channels * 2, m.size)
            assertEquals("left and right get the same", m.filterIndexed { i, _ -> i % 2 == 0 }.sum(), m.filterIndexed { i, _ -> i % 2 == 1 }.sum(), 0.001f)
        }
    }

    @Test
    fun aSmallVideoIsNotBlownUp() {
        val small = VideoFacts(720, 1280, 60_000, 9_000_000)
        assertTrue(MakeRules.plan(small, 60_000).bitrate <= 2_400_000)
        val rich = VideoFacts(720, 1280, 20_000, 40_000_000)
        assertTrue("a detailed one keeps its detail", MakeRules.plan(rich, 20_000).bitrate > 4_000_000)
        assertTrue("unknown weight changes nothing", MakeRules.plan(small.copy(bytes = -1), 60_000).bitrate > 4_000_000)
    }

    @Test
    fun aTextPostLastsAsLongAsItTakesToRead() {
        assertEquals(5, TextPost("Hi").seconds)
        assertEquals(20, TextPost("a".repeat(280)).seconds)
        assertTrue(TextPost("a".repeat(100)).seconds in 9..11)
    }

    @Test
    fun aDraftRemembersItsWords() {
        val said = TextPost("We open at 7.\nCome hungry \uD83C\uDF5B", TextCard.Light)
        val draft = Draft("a", "a.mp4", "", "public", 1, "", VideoEdit(track = tune.copy(volume = 1f)), said)
        assertEquals(draft, Drafts.decode(Drafts.encode(listOf(draft))).single())
        assertNull("a video has no words", Drafts.decode(Drafts.encode(listOf(draft.copy(words = null)))).single().words)
        assertNull(TextPost.decode("{\"text\":\"  \"}"))
    }

    @Test
    fun otherPeoplesVideosAlwaysCarryTheirName() {
        assertTrue(SavedCopies.wearsMark(mine = false))
        assertEquals(Comfort.MarkMyCopies.on, SavedCopies.wearsMark(mine = true))
    }
}
