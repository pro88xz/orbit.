package com.devbangs.orbit

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class CaptionsTest {
    private fun line(s: Long, e: Long, t: String = "a") = CaptionLine(s, e, t)

    @Test
    fun whateverIsTypedTheLinesStayInOrderAndNoneIsLost() = repeat(400) { round ->
        val r = Random(round)
        val messy = List(r.nextInt(1, 30)) { line(r.nextLong(0, 20_000), r.nextLong(0, 25_000), "w$it") }
        val tidy = Captions.tidy(messy)
        assertEquals("every line is still there", messy.map { it.text }.toSet(), tidy.map { it.text }.toSet())
        assertEquals(messy.size, tidy.size)
        tidy.forEach { assertTrue("$it can be seen", it.endMs - it.startMs >= 400) }
        tidy.zipWithNext { a, b -> assertTrue("$a then $b", a.endMs <= b.startMs) }
        assertEquals("tidying twice changes nothing", tidy, Captions.tidy(tidy))
    }

    /** The same rules as clean_captions in the schema, so nothing people wrote is refused when they post. */
    @Test
    fun whatIsSentIsWhatTheServerTakes() = repeat(400) { round ->
        val r = Random(round)
        val start = r.nextLong(0, 5_000); val kept = r.nextLong(500, 20_000)
        val sent = Captions.posted(List(r.nextInt(0, 30)) { line(r.nextLong(0, 26_000), r.nextLong(0, 30_000), "w$it") }, start, kept)
        var before = 0L
        sent.forEach { assertTrue("$it", it.startMs >= before && it.endMs > it.startMs && it.endMs <= kept && it.text.length in 1..120); before = it.endMs }
    }

    @Test
    fun trimmingMovesTheLinesWithTheVideo() {
        val lines = listOf(line(500, 1500, "gone"), line(1800, 2600, "cut in"), line(4000, 5000, "kept"), line(8900, 9900, "a flash"), line(11_000, 12_000, "gone too"))
        // The last one would show for a tenth of a second, so it goes.
        assertEquals(listOf(line(0, 600, "cut in"), line(2000, 3000, "kept")), Captions.posted(lines, 2000, 7000))
        assertEquals("nothing to change when nothing was cut", lines, Captions.posted(lines, 0, 20_000))
    }

    @Test
    fun oneLineShowsAtATime() {
        val lines = listOf(line(0, 900, "a"), line(900, 2000, "b"), line(3000, 4000, "c"))
        assertEquals("a", Captions.at(lines, 0)?.text); assertEquals("b", Captions.at(lines, 900)?.text); assertNull(Captions.at(lines, 2000)); assertEquals("c", Captions.at(lines, 3999)?.text); assertNull(Captions.at(lines, 4000))
        assertEquals("We open at seven", Captions.words("  We  open\nat   seven "))
        assertEquals(120, Captions.words("a".repeat(500)).length)
        assertTrue(Captions.reading("Hi") >= 1200 && Captions.reading("a".repeat(120)) <= 6000)
        assertFalse(Captions.fits(List(401) { line(it * 1000L, it * 1000L + 500) })); assertFalse(Captions.fits(List(100) { line(it * 1000L, it * 1000L + 500, "a".repeat(101)) }))
    }

    @Test
    fun captionsSurviveDraftsAndPosts() {
        val lines = listOf(line(0, 900, "We \"open\" at 7 \uD83C\uDF5B"), line(1200, 2600, "Come hungry"))
        assertEquals(lines, VideoEdit.decode(VideoEdit(captions = lines).encode()).captions)
        assertEquals(emptyList<CaptionLine>(), VideoEdit.decode("{}").captions)
        assertEquals("written beside the video, never into it", VideoEdit(), VideoEdit(captions = lines, coverMs = 5).forFile)
        assertTrue(VideoEdit(captions = lines).untouched); assertFalse("but worth asking about before leaving", VideoEdit(captions = lines).blank); assertFalse(VideoEdit(coverMs = 5).blank)
        fun post(captions: Any?) = SupabaseApi.parsePost(JSONObject().put("author_handle", "ama").put("video_url", "https://x/a.mp4").put("captions", captions))
        assertEquals(lines, post(Captions.toJson(lines)).captions)
        listOf(null, JSONObject.NULL, "text", JSONArray("[1,{},{\"s\":5,\"e\":2,\"t\":\"x\"},{\"s\":1,\"e\":2,\"t\":\" \"}]")).forEach { assertEquals("$it", emptyList<CaptionLine>(), post(it).captions) }
    }
}
