package com.devbangs.orbit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipLayoutTest {
    @Test
    fun everyArrangementFillsTheScreenOnce() = ScreenSplit.entries.forEach { split ->
        for (x in 0 until 60) for (y in 0 until 60) {
            val px = (x + 0.5f) / 60; val py = (y + 0.5f) / 60
            assertEquals("${split.label} at $px $py", 1, split.cells.count { px >= it.x && px < it.x + it.w && py >= it.y && py < it.y + it.h })
        }
    }

    @Test
    fun aFineLineKeepsClipsApartAndTheEdgesStayFull() = ScreenSplit.entries.forEach { split ->
        split.cells.zip(split.cells.map { it.inset }).forEach { (a, b) ->
            assertEquals(a.x == 0f, b.x == 0f); assertEquals(a.y == 0f, b.y == 0f)
            if (a.x + a.w > 0.999f) assertEquals(1f, b.x + b.w, 0.0001f) else assertEquals(a.x + a.w - 2f / 1080, b.x + b.w, 0.0001f)
            if (a.y + a.h > 0.999f) assertEquals(1f, b.y + b.h, 0.0001f) else assertEquals(a.y + a.h - 2f / 1920, b.y + b.h, 0.0001f)
        }
    }

    @Test
    fun aClipFillsItsPlaceAndIsNeverStretched() {
        for (video in listOf(9f / 16, 16f / 9, 1f, 3f / 4)) for (cell in listOf(9f / 8, 9f / 32, 27f / 16, 9f / 16)) for (pan in listOf(0f, 0.3f, 0.5f, 1f, 4f, -2f)) {
            val f = ClipLayout.frame(video, cell, pan, pan)
            assertTrue("$f", f.left >= -0.0001f && f.top >= -0.0001f && f.right <= 1.0001f && f.bottom <= 1.0001f)
            assertEquals("same shape as its place", cell, video * (f.right - f.left) / (f.bottom - f.top), 0.001f)
            assertTrue("as much of it as fits", f.right - f.left > 0.999f || f.bottom - f.top > 0.999f)
        }
        assertEquals("to one end", 0f, ClipLayout.frame(16f / 9, 1f, 0f, 0.5f).left, 0f); assertEquals("and the other", 1f, ClipLayout.frame(16f / 9, 1f, 1f, 0.5f).right, 0.0001f)
    }

    private fun clip(name: String, ms: Long, sound: Boolean = false) = LaidClip(name, VideoFacts(1080, 1920, ms, 1), sound)

    @Test
    fun clipsGoIntoTheEmptyPlacesAndOneIsHeard() {
        val two = ClipLayout().filled(listOf(clip("a", 9000), clip("b", 4000), clip("c", 8000)))
        assertEquals(listOf("a", "b"), two.clips.map { it?.uri }); assertEquals("only the first is heard", listOf(true, false), two.clips.map { it?.sound })
        assertTrue(two.full); assertEquals("as long as the shortest", 4000L, two.lengthMs)
        val changed = two.filled(listOf(clip("d", 6000)), at = 0)
        assertEquals(listOf("d", "b"), changed.clips.map { it?.uri }); assertTrue("the new one keeps the place's sound", changed.clips[0]!!.sound)
        assertEquals(6000L, two.filled(listOf(clip("d", 6000)), at = 1).lengthMs)
    }

    @Test
    fun changingTheArrangementKeepsWhatFits() {
        val two = ClipLayout().filled(listOf(clip("a", 9000), clip("b", 4000)))
        val three = two.arranged(ScreenSplit.OneAndTwo)
        assertFalse("a place is empty", three.full); assertEquals(listOf("a", "b", null), three.clips.map { it?.uri })
        assertEquals("sideways keeps both", two.clips, two.arranged(ScreenSplit.Beside).clips)
        val full = three.filled(listOf(clip("c", 1500)))
        assertTrue(full.full); assertEquals(1500L, full.lengthMs)
        assertEquals(listOf("a", "b"), full.arranged(ScreenSplit.Stacked).clips.map { it?.uri })
        assertEquals(0L, ClipLayout().lengthMs)
        assertEquals("never past ten minutes", 600_000L, ClipLayout().filled(listOf(clip("a", 900_000), clip("b", 900_000))).lengthMs)
    }

    @Test
    fun quietEverywhereStaysQuietWhenAClipIsChanged() {
        val quiet = ClipLayout().filled(listOf(clip("a", 9000), clip("b", 4000))).changed(0) { it.copy(sound = false) }
        assertFalse(quiet.filled(listOf(clip("d", 6000)), at = 0).clips[0]!!.sound)
        assertEquals(quiet, quiet.changed(7) { it.copy(sound = true) })
    }
}
