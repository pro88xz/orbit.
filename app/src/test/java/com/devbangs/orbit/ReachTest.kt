package com.devbangs.orbit

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ReachTest {
    private fun post(i: Int, likes: Int = 0, launch: String? = null) = FeedPost("h$i", "", "", "", "0", "0", videoUrl = "v$i", id = "$i", likeCount = likes, launchId = launch)
    private val posts = (0..19).map { post(it) }

    @Test
    fun discoverHasNoEnd() {
        var list = posts
        var at = 0
        val seen = mutableListOf<String?>()
        repeat(200) {
            seen += list[at].id
            if (list.size - 1 - at < 6) FeedRound.next(list, list[at].key)?.let { next -> val key = list[at].key; list = next; at = list.indexOfFirst { it.key == key } }
            assertTrue("stopped after ${seen.size}", at < list.size - 1)
            at++
        }
        assertEquals("nothing is lost and nothing is there twice", posts.map { it.id }.toSet(), list.map { it.id }.toSet())
        assertEquals(20, list.size)
        seen.withIndex().groupBy({ it.value }, { it.index }).values.forEach { turns -> turns.zipWithNext { a, b -> assertTrue("came back after ${b - a}", b - a >= 10) } }
    }

    @Test
    fun theOneOnScreenAndTheOnesJustWatchedStayInPlace() {
        val next = FeedRound.next(posts, "v15")!!
        assertEquals((5..19).map { "$it" }, next.take(15).map { it.id })
        assertTrue(next.drop(15).all { it.reason == "again" })
    }

    @Test
    fun whatPeopleAnsweredToComesBackFirstAndPromotedVideosDoNot() {
        val list = listOf(post(0), post(1, likes = 9), post(2, launch = "l")) + (3..15).map { post(it) }
        assertEquals(listOf("1", "0"), FeedRound.next(list, "v13", most = 3)!!.takeLast(2).map { it.id })
        assertFalse(FeedRound.next(list, "v13", most = 3)!!.any { it.launchId != null })
        assertFalse("nor one that is out and came by itself", FeedRound.next(list.map { if (it.id == "1") it.copy(reason = "launch") else it }, "v13", most = 3)!!.drop(list.size - 3).any { it.id == "1" })
    }

    @Test
    fun aNearlyEmptyLastPageDoesNotEndTheFeed() {
        val state = OrbitState().apply { posts = this@ReachTest.posts; discover.at = "v17"; discover.more = false }
        Discover.comeRound(state)
        assertTrue("${state.posts.map { it.id }}", state.posts.size - 1 - state.posts.indexOfFirst { it.key == "v17" } >= 6)
        assertTrue("and then the server is asked for news", state.discover.more)
        val now = state.posts; Discover.comeRound(state); assertEquals("once is enough", now, state.posts)
    }

    @Test
    fun aHandfulOfVideosDoesNotSpin() {
        assertNull(FeedRound.next(posts.take(3), "v2"))
        assertNull("nothing far enough back yet", FeedRound.next(posts, "v8"))
        assertNull(FeedRound.next(posts, null))
    }

    @Test
    fun everyReasonTheServerGivesHasWordsOfItsOwn() {
        val sql = listOf("supabase/schema.sql", "../supabase/schema.sql").map { File(it) }.first { it.exists() }.readText().substringAfter("function public.reach_count").substringBefore("insert into public.post_reach")
        val given = Regex("then '([a-z]+)'|else '([a-z]+)'|\\('([a-z]+)',").findAll(sql.substringAfter("reason := case")).map { m -> m.groupValues.drop(1).first { it.isNotEmpty() } }.toSet()
        assertEquals(setOf("early", "unwanted", "left", "quiet", "talk", "share", "watch", "save", "like"), given)
        assertEquals(given.size, given.map { VideoReport("growing", why = it).reason() }.toSet().size)
    }

    @Test
    fun aReportIsReadAndSaysWhatComesNext() {
        val r = VideoReport.from(JSONObject("""{"state":"growing","step":2,"why":"talk","viewers":99,"next":100,"talked":4,"shared":1,"saved":0,"liked":3,"watched":null}"""))
        assertEquals("1 more person until it can go further", r.ahead()); assertNull(r.watched)
        assertNull(VideoReport("slowed", next = 20, viewers = 30).ahead())
        assertEquals("This video isn't public", VideoReport.from(JSONObject("""{"state":"closed"}""")).headline())
    }

    @Test
    fun watchingFromBeforeSomebodyWasToldIsNeverAddedUp() {
        val before = Gravity.Seen("a", 100); val after = Gravity.Seen("a", 100, total = true)
        assertFalse(Gravity.add(listOf(before), after).single().total)
        assertTrue(Gravity.decode(Gravity.encode(listOf(after))).single().total)
        assertFalse(Gravity.decode("""[{"id":"a","ms":5,"share":false}]""").single().total)
    }
}
