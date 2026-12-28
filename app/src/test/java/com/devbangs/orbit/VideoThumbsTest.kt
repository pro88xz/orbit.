package com.devbangs.orbit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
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

    @Test
    fun anotherCoverIsAnotherPicture() {
        val url = "https://example.com/a.mp4"
        assertEquals("a video without a cover keeps the picture it already had", url, VideoThumbs.key(url, null))
        assertNotEquals(VideoThumbs.key(url, 0), VideoThumbs.key(url, null)); assertNotEquals(VideoThumbs.key(url, 1200), VideoThumbs.key(url, 1201))
    }

    @Test
    fun aCoverIsCountedFromWhatIsPosted() {
        assertEquals(1500, VideoEdit(startMs = 2000, endMs = 9000, coverMs = 3500).coverInPost(20_000))
        assertNull("nobody chose one", VideoEdit(startMs = 2000).coverInPost(20_000))
        assertNull("trimmed away at the start", VideoEdit(startMs = 4000, coverMs = 3500).coverInPost(20_000))
        assertNull("and at the end", VideoEdit(endMs = 3000, coverMs = 3500).coverInPost(20_000))
        assertNull("length unknown", VideoEdit(coverMs = 3500).coverInPost(0))
    }

    @Test
    fun choosingACoverDoesNotTouchTheVideo() {
        val edit = VideoEdit(coverMs = 4200)
        assertFalse(MakeRules.mustMake(edit, VideoFacts(1080, 1920, 15_000, 20_000_000)))
        assertEquals("so the finished video is not made again", VideoEdit(look = Look.Warm), edit.copy(look = Look.Warm).forFile)
        assertEquals(4200L, VideoEdit.decode(edit.encode()).coverMs); assertNull(VideoEdit.decode(VideoEdit().encode()).coverMs)
        listOf("""{"cover":-5}""", """{"cover":"x"}""", """{"cover":null}""").forEach { assertNull(it, VideoEdit.decode(it).coverMs) }
    }

    @Test
    fun theWindowStaysOnWhatIsKept() {
        assertEquals(500L, coverShown(VideoEdit(), 10_000)); assertEquals(2500L, coverShown(VideoEdit(startMs = 2000), 10_000))
        assertEquals(2000L, coverShown(VideoEdit(startMs = 2000, coverMs = 100), 10_000)); assertEquals(4999L, coverShown(VideoEdit(endMs = 5000, coverMs = 9000), 10_000))
        assertEquals("a very short clip", 299L, coverShown(VideoEdit(), 300))
    }

    @Test
    fun postsWithAndWithoutACoverCanBeRead() {
        fun post(extra: String) = SupabaseApi.parsePost(org.json.JSONObject("""{"author_handle":"ama","video_url":"https://x/a.mp4"$extra}"""))
        assertEquals(0, post(""","cover_ms":0""").coverMs); assertEquals(3200, post(""","cover_ms":3200""").coverMs)
        assertNull(post(""","cover_ms":null""").coverMs); assertNull("before the server knows about covers", post("").coverMs)
    }
}
