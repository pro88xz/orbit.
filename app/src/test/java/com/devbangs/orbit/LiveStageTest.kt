package com.devbangs.orbit

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The stage, without a screen. live.json holds real answers from the real server; see supabase/tests/live-stack. */
class LiveStageTest {
    private val seen = JSONObject(File(if (File("src/test").isDirectory) "src/test/resources/live.json" else "app/src/test/resources/live.json").readText())
    private fun guest(id: String, status: LiveGuestStatus) = LiveGuest(id, "s", "u$id", "name$id", "", status, "", "")

    @Test
    fun everyoneHasAPlaceAndNobodyStandsOnSomebodyElse() {
        for (layout in LiveLayout.entries) for (n in 1..5) {
            val spots = LiveStageLogic.places(layout, n)
            assertEquals("$layout $n", if (layout == LiveLayout.Full) 1 else n, spots.size)
            for (s in spots) assertTrue("$layout $n $s", s.left >= 0f && s.top >= 0f && s.right <= 1.0001f && s.bottom <= 1.0001f && s.right - s.left > 0.2f && s.bottom - s.top > 0.15f)
            for (a in spots) for (b in spots) if (a !== b) {
                val apart = a.right <= b.left + 0.0001f || b.right <= a.left + 0.0001f || a.bottom <= b.top + 0.0001f || b.bottom <= a.top + 0.0001f
                assertTrue("$layout $n: $a and $b", apart)
            }
        }
    }

    @Test
    fun theLayoutsLookLikeThePrototype() {
        assertEquals(listOf(LiveSpot(0f, 0f, 1f, 1f)), LiveStageLogic.places(LiveLayout.Spotlight, 1))
        // Spotlight: the host over half the screen, the guests in one row, and room left for the comments.
        val spotlight = LiveStageLogic.places(LiveLayout.Spotlight, 4)
        assertEquals(1f, spotlight[0].right, 0f); assertTrue(spotlight[0].bottom in 0.50f..0.53f)
        assertTrue(spotlight.drop(1).all { it.top == spotlight[0].bottom && it.bottom in 0.69f..0.71f })
        // Side by side: two next to each other for the whole height, and the first two stay larger when more come.
        assertEquals(listOf(LiveSpot(0f, 0f, 0.5f, 1f), LiveSpot(0.5f, 0f, 1f, 1f)), LiveStageLogic.places(LiveLayout.Side, 2))
        assertEquals(0.6f, LiveStageLogic.places(LiveLayout.Side, 4)[0].bottom, 0.001f)
        // Grid: everyone the same. The third of three takes the row they are alone in.
        assertEquals(LiveSpot(0f, 0.5f, 1f, 1f), LiveStageLogic.places(LiveLayout.Grid, 3)[2])
        assertEquals(LiveSpot(0.5f, 0.5f, 1f, 1f), LiveStageLogic.places(LiveLayout.Grid, 4)[3])
    }

    @Test
    fun namesStayClearOfTheComments() {
        for (layout in LiveLayout.entries) for (n in 2..5) for (s in LiveStageLogic.places(layout, n)) {
            val (at, above) = LiveStageLogic.name(s)
            assertTrue("$layout $n $s $at", at >= s.top - 0.0001f && at <= s.bottom + 0.0001f && at <= 0.61f)
            if (above) assertTrue("clear of a long chat", at <= 0.53f)
            if (above) assertTrue(at - s.top > 0.15f)
        }
    }

    @Test
    fun anUnknownLayoutIsTheFirstOne() {
        assertEquals(LiveLayout.Side, LiveLayout.parse("side"))
        assertEquals(LiveLayout.Spotlight, LiveLayout.parse("round")); assertEquals(LiveLayout.Spotlight, LiveLayout.parse(null)); assertEquals(LiveLayout.Spotlight, LiveLayout.parse(""))
    }

    @Test
    fun theStageButtonFollowsWhereYouStand() {
        assertEquals(LiveStageDoor.Check, LiveStageLogic.door(LiveRole.Viewer, null))
        assertEquals(LiveStageDoor.Check, LiveStageLogic.door(LiveRole.Viewer, LiveGuestStatus.Invited))
        assertEquals(LiveStageDoor.Check, LiveStageLogic.door(LiveRole.Viewer, LiveGuestStatus.Removed))
        assertEquals(LiveStageDoor.Waiting, LiveStageLogic.door(LiveRole.Viewer, LiveGuestStatus.Requested))
        assertEquals(LiveStageDoor.Next, LiveStageLogic.door(LiveRole.Viewer, LiveGuestStatus.Approved))
        assertEquals(LiveStageDoor.Stage, LiveStageLogic.door(LiveRole.Cohost, LiveGuestStatus.Approved))
    }

    @Test
    fun itSaysWhatOthersWillGet() {
        assertEquals("130 people will see and hear you.", LiveStageLogic.audience(130, camera = true, mic = true))
        assertEquals("130 people will hear you.", LiveStageLogic.audience(130, camera = false, mic = true))
        assertEquals("Everyone watching will see you.", LiveStageLogic.audience(1, camera = true, mic = false))
        assertTrue(LiveStageLogic.audience(130, camera = false, mic = false).contains("nobody sees or hears you"))
    }

    @Test
    fun theHostHearsWhoAnsweredAndNothingElse() {
        val invited = listOf(guest("1", LiveGuestStatus.Invited), guest("2", LiveGuestStatus.Invited), guest("3", LiveGuestStatus.Invited), guest("4", LiveGuestStatus.Requested), guest("5", LiveGuestStatus.Invited))
        val after = listOf(guest("1", LiveGuestStatus.Approved), guest("3", LiveGuestStatus.Invited))
        assertEquals(listOf("name1 said yes", "name5 said not now"), LiveStageLogic.answers(invited, after, takenBack = setOf("u2")))
        assertEquals(emptyList<String>(), LiveStageLogic.answers(after, after, emptySet()))
    }

    @Test
    fun invitationsHoldAPlace() {
        assertEquals(2, LiveStageLogic.taken(listOf(guest("1", LiveGuestStatus.Invited), guest("2", LiveGuestStatus.Approved), guest("3", LiveGuestStatus.Requested))))
    }

    @Test
    fun whatTheServerReallySays() {
        val invited = LiveFeedLogic.parseAnswer(seen.getJSONObject("invited").toString())
        assertEquals(LiveGuestStatus.Invited, invited.me.seat); assertFalse(invited.me.seatId.isNullOrBlank())
        assertEquals(LiveLayout.Grid, invited.doc!!.stream.layout)
        val cal = invited.doc!!.stage.single()
        assertEquals(LiveGuestStatus.Approved, cal.status); assertEquals("cal", cal.userHandle)
        // What cal wrote is for the host, and only until cal is let in.
        assertEquals("", cal.about); assertTrue(invited.asking.isNullOrEmpty())
        val asked = LiveFeedLogic.parseAnswer(seen.getJSONObject("asked").toString()).asking!!.single()
        assertEquals("my aunt's recipe", asked.about); assertEquals(LiveGuestStatus.Requested, asked.status)
        val host = LiveFeedLogic.parseAnswer(seen.getJSONObject("stage").toString()).asking!!.single()
        assertEquals(LiveGuestStatus.Invited, host.status); assertEquals(seen.getString("ben"), host.userId)
        // dee only said something that was held back, so nobody points dee out. cal is on stage already.
        val could = TrustApi.rows(200 to seen.getJSONArray("could").toString(), LiveStageApi::parseInvitee)!!.single()
        assertEquals(LiveInvitee(seen.getString("ben"), "ben", friend = false, no = false), could)
    }

    @Test
    fun aGuestSendsLessThanTheHost() {
        // Everyone watching receives all four, so together they stay near one host.
        val guest = LivePictureSize.GUEST.first(); val host = LivePictureSize.HOST.first()
        assertTrue(guest.bitrate * LiveStageLogic.GUESTS < host.bitrate * 1.1)
        assertTrue("a smaller picture goes along for small tiles", guest.also.isNotEmpty())
    }
}
