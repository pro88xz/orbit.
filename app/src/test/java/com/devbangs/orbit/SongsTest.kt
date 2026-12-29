package com.devbangs.orbit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SongsTest {
    private fun song(id: Long, title: String, artist: String = "", added: Long = id, recording: Boolean = false) = Song(id, title, artist, "", id, 180_000, added, recording)
    private val all = listOf(song(1, "Palm Wine Sunday", "Kofi Lané"), song(2, "ábel", "Zed"), song(3, "Night Bus", "Mara Quist"), song(4, "Voice 004", recording = true), song(5, "Night Drive", "kofi lane"), song(6, "No tags at all"))
    private fun ids(shelf: SongShelf, words: String = "") = Songs.pick(all, shelf, words).map { it.id }

    @Test
    fun eachShelfHasItsOwnOrder() {
        assertEquals("by title, and accents don't push it to the end", listOf(2L, 3L, 5L, 6L, 1L), ids(SongShelf.All)); assertEquals(listOf(6L, 5L, 3L, 2L, 1L), ids(SongShelf.Newest))
        assertEquals("nobody's songs come last", listOf(5L, 1L, 3L, 2L, 6L), ids(SongShelf.Artists)); assertEquals(listOf(4L), ids(SongShelf.Recordings))
    }

    @Test
    fun searchingForgives() {
        assertEquals("capitals and accents don't matter", listOf(5L, 1L), ids(SongShelf.All, "KOFI")); assertEquals("every word counts, in any order", listOf(5L), ids(SongShelf.All, " lane  night "))
        assertEquals("a recording is found from the first shelf too", listOf(4L), ids(SongShelf.All, "voice")); assertEquals(emptyList<Long>(), ids(SongShelf.All, "nothing like it"))
    }

    @Test
    fun missingTagsStillReadLikeSomething() {
        assertEquals("my own song", Songs.titleOf(null, "my_own__song.mp3")); assertEquals("my own song", Songs.titleOf("  ", "my_own_song.mp3")); assertEquals("Real", Songs.titleOf(" Real ", "x.mp3")); assertEquals("Untitled", Songs.titleOf(null, null))
        assertEquals("", Songs.nameOf("<unknown>")); assertEquals("", Songs.nameOf(null)); assertEquals("Mara", Songs.nameOf(" Mara "))
    }

    /** Quiet for 30 seconds, then the drums, a breath at 60, and a last loud piece that is a little quieter. */
    @Test
    fun theStrongestPartStartsWhereItLiftsOff() {
        val levels = FloatArray(100 * 20) { val s = it / 20; when { s < 30 -> 0.25f; s < 60 -> 0.9f; s < 70 -> 0.2f; else -> 0.8f } }
        val at = SoundShape.strongest(levels, 100_000, 15_000); assertTrue("$at", abs(at - 30_000) <= 200)
        assertEquals("nothing to choose", 0L, SoundShape.strongest(levels, 100_000, 100_000)); assertEquals(0L, SoundShape.strongest(FloatArray(0), 0, 10_000)); assertEquals("a flat song starts at its start", 0L, SoundShape.strongest(FloatArray(2000) { 0.5f }, 100_000, 15_000))
        assertTrue("it never runs past the end", SoundShape.strongest(FloatArray(2000) { it / 2000f }, 100_000, 15_000) <= 85_000)
    }

    @Test
    fun aPictureOfASoundNeverReadsOutsideIt() {
        val s = SoundShape(FloatArray(20) { it / 20f }, 1_000, true)
        assertEquals(0.95f, s.peak(900.0, 5_000.0), 0.001f); assertEquals(0f, s.peak(-500.0, 0.0), 0.001f); assertEquals(0f, SoundShape(FloatArray(0), 1_000, false).peak(0.0, 100.0), 0f)
    }
}
