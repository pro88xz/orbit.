package com.devbangs.orbit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class VideoThumbsTest {
    @Test
    fun hashesUrlsToStableFileNames() {
        val a = VideoThumbs.sha256("https://example.com/a.mp4")
        val b = VideoThumbs.sha256("https://example.com/a.mp4")
        val c = VideoThumbs.sha256("https://example.com/b.mp4")
        assertEquals(64, a.length)
        assertEquals(a, b)
        assertNotEquals(a, c)
    }
}
