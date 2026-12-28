package com.devbangs.orbit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Weak signal and none at all: what is kept, what is fetched first, and what must never be guessed. */
class OfflineTest {
    private fun post(n: Int) = FeedPost("h$n", "", "", "", "0", "0", videoUrl = "https://v/$n")
    private val source = { name: String -> listOf("src/main/java/com/devbangs/orbit/$name", "app/src/main/java/com/devbangs/orbit/$name").map { File(it) }.first { it.isFile }.readText() }

    @Test
    fun aPlayerIsNeverTakenFromAPageThatCanBeSeen() {
        val held = listOf(0 to "a", 1 to "b", 2 to "c")
        assertEquals("the one that already has it", 1, SlotPlan.pick("b", 1, held, 0..1))
        assertEquals("half way from 1 to 2, page 0 is out of sight", 0, SlotPlan.pick("d", 3, held, 1..2))
        assertNull("two players, both on screen", SlotPlan.pick("d", 3, held.drop(1), 1..2))
        assertEquals("an empty one first", 1, SlotPlan.pick("d", 3, listOf(1 to "b", -1 to null, 2 to "c"), 1..2))
        assertEquals("the furthest away", 0, SlotPlan.pick("z", 9, listOf(2 to "a", 7 to "b", 8 to "c"), 8..9))
    }

    @Test
    fun aWeakLinkIsNotSharedAndNobodyPaysForWhatTheyMayNotWatch() {
        val urls = (0..9).map { "https://v/$it" }; val room = 2L shl 30
        assertTrue(AheadPlan.plan(urls, 0, true, Signal.None, false, room).isEmpty())
        assertTrue("a nearly full phone", AheadPlan.plan(urls, 0, true, Signal.Good, false, 100).isEmpty())
        AheadPlan.plan(urls, 0, true, Signal.Weak, false, room).let { assertEquals(listOf(urls[1], urls[2]), it.map { i -> i.url }); assertTrue(it.all { i -> i.bytes != null }) }
        assertTrue("mobile data only gets openings", AheadPlan.plan(urls, 0, true, Signal.Good, true, room).all { it.bytes != null })
        assertEquals("on Wi-Fi the next five are kept whole", 5, AheadPlan.plan(urls, 0, true, Signal.Good, false, room).count { it.bytes == null })
        assertTrue("not before the one on screen is safe", AheadPlan.plan(urls, 0, false, Signal.Good, false, room).all { it.bytes != null })
        assertTrue(AheadPlan.plan(urls, 9, true, Signal.Good, false, room).isEmpty())
    }

    @Test
    fun theFeedKeepsItsPlace() {
        val old = (0..4).map(::post); val fresh = listOf(post(9), post(8), post(0), post(1).copy(likeCount = 7), post(3))
        assertEquals(fresh, FeedOrder.merge(old, fresh, null))
        val merged = FeedOrder.merge(old, fresh, post(1).key)
        assertEquals(listOf("h0", "h1", "h9", "h8", "h3"), merged.map { it.handle })
        assertEquals("with its new count", 7, merged[1].likeCount)
        // Somebody made video 0 private, so it has another address. Video 1 was deleted, but it is playing.
        val moved = post(0).copy(id = "id0", videoUrl = "https://private/0")
        assertEquals(listOf("https://private/0", "https://v/1", "https://v/9"), FeedOrder.merge(listOf(post(0).copy(id = "id0"), post(1)), listOf(post(9), moved), post(1).key).map { it.videoUrl })
        assertEquals("Discover sends some and not all, so missing is not deleted", listOf("h0", "h1", "h9"), FeedOrder.merge(listOf(post(0), post(1), post(2)), listOf(post(9)), post(1).key).map { it.handle })
        val why = FeedOrder.merge(listOf(post(0).copy(reason = "liked")), listOf(post(0).copy(reason = "again", likeCount = 4)), post(0).key).single()
        assertEquals("liked" to 4, why.reason to why.likeCount)
        assertEquals(listOf("h2", "h0", "h1"), FeedOrder.playableFirst(listOf(post(0), post(1), post(2))) { it.endsWith("/2") }.map { it.handle })
    }

    @Test
    fun likesMadeWithoutASignalAreNotLost() {
        assertEquals("liked b, unliked a, and c arrived from another phone", setOf("b", "c"), Pending.merge(setOf("b"), setOf("a"), setOf("a", "c")))
        assertEquals("nothing known about before", setOf("a"), Pending.merge(setOf("b"), null, setOf("a")))
        assertEquals(setOf("a"), Pending.merge(setOf("a"), setOf("a"), setOf("a")))
    }

    @Test
    fun theConnectionIsJudgedByWhatItDid() {
        assertEquals(Signal.None, Net.judge(false, 50_000, 9_000)); assertEquals(Signal.Weak, Net.judge(true, 50_000, 300)); assertEquals(Signal.Good, Net.judge(true, 200, 9_000))
        assertEquals(Signal.Weak, Net.judge(true, 200, 0)); assertEquals("not saying is not the same as slow", Signal.Good, Net.judge(true, 0, 0))
        assertEquals(PhoneTier.Entry, PhoneTier.judge(false, 2_900_000_000, 256)); assertEquals(PhoneTier.Entry, PhoneTier.judge(true, 8_000_000_000, 512)); assertEquals(PhoneTier.High, PhoneTier.judge(false, 8_000_000_000, 512))
        assertEquals(1, Kept.sample(500, 300)); assertEquals(4, Kept.sample(2048, 400)); assertEquals(1, Kept.sample(100, 0))
    }

    @Test
    fun whatIsComparedAndSentBackIsNeverReadFromThePhone() {
        val api = source("SupabaseApi.kt")
        for (name in listOf("remoteFollowing", "remoteLikes", "remoteSaves", "remoteOrbit", "loadPrivacy", "updatePrivacy", "usernameAvailable", "unreadCounts")) {
            val body = api.substringAfter("suspend fun $name(").substringBefore("\n    }")
            assertFalse("$name must ask the server", body.contains("shown(") || body.contains("shownRpc(") || body.contains("Kept."))
        }
        assertTrue("signing out takes it all off the phone", source("Auth.kt").substringAfter("fun signOut(").substringBefore("\n    }").contains("Kept.forget("))
        for (name in listOf("fetchMutualFriends", "fetchFriendsFeed")) assertFalse("$name: failing is not the same as having none", api.substringAfter("suspend fun $name(").substringBefore("\n    }").contains("emptyList()"))
    }

    @Test
    fun oldFilesGoFirst() {
        val dir = File.createTempFile("kept", "").apply { delete(); mkdirs() }
        repeat(10) { File(dir, "f$it").apply { writeBytes(ByteArray(100)); setLastModified(1_000_000L * (it + 1)) } }
        Kept.trim(dir, 1000); assertEquals(10, dir.listFiles()!!.size)
        Kept.trim(dir, 900); assertEquals(setOf("f3", "f4", "f5", "f6", "f7", "f8", "f9"), dir.list()!!.toSet())
        dir.deleteRecursively()
    }
}
