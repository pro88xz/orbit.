package com.devbangs.orbit

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrustTest {
    private fun file(path: String) = listOf(path, "../$path", "app/$path").map { java.io.File(it) }.first { it.isFile }.readText()
    private fun source(name: String) = file("src/main/java/com/devbangs/orbit/$name")

    @Test
    fun signInOnlyGoesToOrbitsPrivateFolder() {
        val base = BuildConfig.SUPABASE_URL
        assertTrue(MediaAccess.isPrivate("$base/storage/v1/object/authenticated/private_videos/uploads/a/b.mp4"))
        listOf(
            null, "", "$base/storage/v1/object/public/videos/uploads/a/b.mp4",
            "https://evil.example/storage/v1/object/authenticated/private_videos/a.mp4",
            "$base.evil.example/storage/v1/object/authenticated/private_videos/a.mp4",
            "https://evil.example/?u=$base/storage/v1/object/authenticated/private_videos/a.mp4"
        ).forEach { assertFalse("$it", MediaAccess.isPrivate(it)) }
    }

    @Test
    fun everyPlayerReadsThroughTheSignedSource() {
        listOf("VideoPlayer.kt", "VideoThumbs.kt", "HeroVideo.kt").forEach {
            assertTrue(it, source(it).contains("MediaAccess.source("))
            assertFalse(it, source(it).contains("DefaultHttpDataSource"))
        }
    }

    @Test
    fun theLastChoiceAboutSomeoneIsTheOneSent() {
        var q = SafetySync.enqueue(emptySet(), "Kai", true)
        assertEquals(setOf("+kai"), q)
        q = SafetySync.enqueue(q, "kai", false)
        assertEquals(setOf("-kai"), q)
        assertEquals(setOf("-kai", "+zuri"), SafetySync.enqueue(q, "zuri", true))
    }

    @Test
    fun peopleOnlySeeSentencesWrittenForPeople() {
        assertNull(TrustApi.problem(204 to ""))
        assertEquals("You cannot report yourself", TrustApi.problem(400 to """{"code":"P0001","message":"You cannot report yourself"}"""))
        assertFalse(TrustApi.problem(500 to """{"code":"42P01","message":"relation public.reports does not exist"}""")!!.contains("relation"))
        assertTrue(TrustApi.problem(0 to "")!!.contains("Try again"))
    }

    @Test
    fun anErrorIsNeverReadAsAnEmptyList() {
        assertNull(TrustApi.rows(401 to "[]") { it })
        assertNull(TrustApi.rows(200 to """{"message":"no"}""") { it })
        assertEquals(0, TrustApi.rows(200 to "[]") { it }!!.size)
    }

    @Test
    fun reviewsAndDecisionsAreParsed() {
        val item = TrustApi.rows(200 to """[{"target_kind":"video","target_id":"1","subject":null,"snapshot":"hi","video_url":null,"reasons":["scam","new_one"],"details":["a"],"reports":2,"first_at":"2026-12-27T10:00:00Z","past_actions":1}]""", TrustApi::parseReview)!!.single()
        assertEquals("deleted", item.subject)
        assertEquals(listOf(ReportReason.Scam, ReportReason.Other), item.reasons)
        assertNull(item.videoUrl)
        val p = TrustApi.parsePenalty(org.json.JSONObject("""{"id":"1","target_kind":"comment","action":"remove","rule":"harassment","note":"n","snapshot":"s","until_at":null,"created_at":"x","appeal":null,"appeal_status":null,"appeal_note":""}"""))
        assertEquals("Comment removed", TrustWords.action(p.kind, p.action))
        assertNull(TrustWords.appeal(p))
        assertTrue(TrustWords.appeal(p.copy(appealStatus = "upheld", appealNote = "Same words again."))!!.endsWith("Same words again."))
    }

    @Test
    fun appAndServerAgreeOnTheReasons() {
        val sql = file("supabase/schema.sql")
        val allowed = Regex("'([a-z_]+)'").findAll(sql.substringAfter("reason       text not null check (reason in (").substringBefore("))")).map { it.groupValues[1] }.toSet()
        assertEquals(ReportReason.entries.map { it.id }.toSet(), allowed)
    }

    /** Each of these once emptied someone's account from a new phone, by syncing before loading. */
    @Test
    fun nothingIsTakenOffTheServerBeforeItsListWasRead() {
        val main = source("MainActivity.kt")
        listOf("orbitReady" to "setOrbit(context, h, remote[h]", "likesReady" to "setLike(context, u, false)", "savesReady" to "setSave(context, u, false)", "followingReady" to "setFollow(context, h, false)")
            .forEach { (flag, removal) ->
                val sync = main.substringBefore(removal).substringAfterLast("snapshotFlow {")
                assertTrue(flag, sync.contains("state.$flag") && sync.contains("if (!ready || "))
            }
    }

    @Test
    fun newsFromOrbitIsNotMistakenForAPerson() {
        fun n(kind: String, body: String) = OrbitNotice(kind, kind, body, "someone", null, null, "2026-12-27T10:00:00Z", true)
        val rows = InboxLogic.activity(listOf(n("penalty", "Your video was removed."), n("follow_request", "asked to follow you"), n("follow_accepted", "")), emptyList())
        assertEquals(listOf("penalty", "follow_accepted"), rows.map { it.kind })
        assertTrue(rows.first().fromOrbit)
        assertEquals("accepted your follow request", InboxLogic.phrase(rows.last()))
    }

    @Test
    fun aRefusalIsToldApartFromABadConnection() {
        val slow = 400 to """{"code":"P0001","details":null,"hint":null,"message":"You are commenting too fast. Try again in 5 minutes."}"""
        assertEquals("You are commenting too fast. Try again in 5 minutes.", TrustApi.refusal(slow))
        listOf(0 to "", 204 to "", 401 to """{"message":"JWT expired"}""", 500 to """{"code":"42P01","message":"relation"}""").forEach { assertNull("$it", TrustApi.refusal(it)) }
    }

    @Test
    fun nobodyLooksFollowedWhenTheServerRefused() = runBlocking {
        val sent = mutableListOf<String>()
        val limit: suspend (String) -> Answer<Unit> = { sent += it; if (sent.size > 2) Answer(null, "Too fast.") else Answer(Unit) }
        assertEquals("Too fast." to setOf("c", "d"), followInTurn(listOf("a", "b", "c", "d"), limit))
        assertEquals("it stops asking", listOf("a", "b", "c"), sent)
        // Without a connection they stay, and are sent again later.
        assertNull(followInTurn(listOf("a", "b")) { Answer(null) })
        assertNull(followInTurn(emptyList(), limit))
    }

    /** The app has to say what the server says, or a limit looks like a fault. */
    @Test
    fun everyLimitedActionShowsTheReason() {
        mapOf("Comments.kt" to 1, "Inbox.kt" to 2, "PublicProfile.kt" to 2).forEach { (name, times) ->
            assertEquals(name, times, Regex("Notice\\.show\\(\\w+\\.refusal \\?: ").findAll(source(name)).count())
        }
        assertTrue(source("MainActivity.kt").substringAfter("followInTurn(").substringBefore("for (h in remote - following)").contains("state.following.removeAll(left)"))
    }
}
