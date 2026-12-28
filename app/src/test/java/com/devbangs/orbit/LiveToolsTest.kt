package com.devbangs.orbit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveToolsTest {
    private fun LiveToolState.on(a: LiveToolAction, now: Long = 1_000L) = LiveToolLogic.reduce(this, a, now)
    private fun ask(id: String, user: String = "u$id", text: String = "Question $id") = LiveAsk(id, user, user, text)

    @Test
    fun everyLiveTypeHasItsOwnTools() {
        LIVE_TOPICS.forEach { assertTrue(it, LiveToolLogic.toolsFor(it).size >= 5 && LiveToolLogic.pitch(it).isNotBlank()) }
        assertEquals(LiveTool.Screen, LiveToolLogic.toolsFor("Gaming").first())
        assertTrue(LiveTool.Score in LiveToolLogic.toolsFor("Gaming"))
        assertEquals(LiveTool.Questions, LiveToolLogic.toolsFor("Q&A").first())
        assertEquals(LiveTool.Requests, LiveToolLogic.asksTool("Music"))
        assertEquals("every live takes questions", LiveTool.Questions, LiveToolLogic.asksTool("Gaming"))
        assertEquals(LIVE_TOPICS.size, LIVE_TOPICS.map { LiveToolLogic.toolsFor(it) }.toSet().size)
    }

    @Test
    fun hostStateSurvivesTheTripToAViewer() {
        var s = LiveToolState(asksOpen = true)
        s = s.on(LiveToolAction.Card("Round \"two\"\nnow"))
            .on(LiveToolAction.Goal(LiveGoal("New map", LiveGoalKind.Sparks, 500, start = 40)))
            .on(LiveToolAction.Score(LiveScore(3, 1)))
            .on(LiveToolAction.Song(LiveSong("Song", "Artist")))
            .on(LiveToolAction.Progress(LiveProgress("Sketch", 2, 5)))
            .on(LiveToolAction.Ask(ask("a"))).on(LiveToolAction.Ask(ask("b")))
            .on(LiveToolAction.Answer("a"))
        val seen = (LiveToolLogic.decode(LiveToolLogic.encodeTools(s, 5_000L), 9_000L) as LiveSignal.Tools).state
        assertEquals("Round \"two\" now", seen.card)
        assertEquals(s, seen)
    }

    @Test
    fun timerRunsOnTheViewersOwnClock() {
        val host = LiveToolState().on(LiveToolAction.StartTimer("Soon", 60_000L), now = 1_000_000L)
        // The viewer's phone thinks it is a completely different time.
        val viewer = (LiveToolLogic.decode(LiveToolLogic.encodeTools(host, 1_010_000L), 77L) as LiveSignal.Tools).state
        assertEquals(50_000L, viewer.timer!!.leftMs(77L))
        assertEquals(0L, viewer.timer!!.leftMs(77L + 60_000L))
        assertEquals("0:50", LiveToolLogic.timerLabel(50_000L))
        assertEquals("0:50", LiveToolLogic.timerLabel(49_001L))
    }

    @Test
    fun timerPausesAndCarriesOn() {
        var s = LiveToolState().on(LiveToolAction.StartTimer("", 60_000L), now = 0L)
        s = s.on(LiveToolAction.ToggleTimer, now = 20_000L)
        assertEquals(40_000L, s.timer!!.leftMs(500_000L))
        s = s.on(LiveToolAction.ToggleTimer, now = 500_000L)
        assertEquals(30_000L, s.timer!!.leftMs(510_000L))
    }

    @Test
    fun questionsAreLimitedAndVotedOnce() {
        val closed = LiveToolState()
        assertEquals(closed, closed.on(LiveToolAction.Ask(ask("x"))))
        var s = LiveToolState(asksOpen = true)
        repeat(5) { s = s.on(LiveToolAction.Ask(ask("same$it", "one"))) }
        assertEquals(LiveToolLogic.MAX_ASKS_EACH, s.asks.size)
        s = s.on(LiveToolAction.Ask(ask("dup", "two", "QUESTION same0")))
        assertEquals(LiveToolLogic.MAX_ASKS_EACH, s.asks.size)
        repeat(40) { s = s.on(LiveToolAction.Ask(ask("n$it"))) }
        assertEquals(LiveToolLogic.MAX_ASKS, s.asks.size)
        s = s.on(LiveToolAction.Vote("n3", "v")).on(LiveToolAction.Vote("n3", "v")).on(LiveToolAction.Vote("n3", "un3"))
        assertEquals("n3", s.asks.first().id)
        assertEquals(1, s.asks.first().votes)
    }

    @Test
    fun goalsCountFromWhereTheyStarted() {
        val sparks = LiveGoal("", LiveGoalKind.Sparks, 100, start = 250)
        assertEquals(0, LiveToolLogic.goalValue(sparks, 250, 9))
        assertEquals(30, LiveToolLogic.goalValue(sparks, 280, 9))
        assertEquals(9, LiveToolLogic.goalValue(sparks.copy(kind = LiveGoalKind.Viewers), 280, 9))
        var s = LiveToolState().on(LiveToolAction.Goal(LiveGoal("Push-ups", LiveGoalKind.Count, 10)))
        s = s.on(LiveToolAction.GoalCount(1)).on(LiveToolAction.GoalCount(-5))
        assertEquals(0, s.goal!!.count)
    }

    @Test
    fun oldNewsNeverReplacesNewNews() {
        val first = LiveToolState().on(LiveToolAction.Card("one"), 10L)
        val second = first.on(LiveToolAction.Card("two"), 10L)
        assertTrue(second.rev > first.rev)
        assertEquals("two", LiveToolLogic.accept(second, first).card)
        assertEquals("two", LiveToolLogic.accept(first, second).card)
        assertEquals("an action that changes nothing is not sent again", second, second.on(LiveToolAction.Card("two"), 99L))
    }

    @Test
    fun brokenOrHostileMessagesAreHarmless() {
        listOf("", "{", "[]", "null", "{\"t\":\"nope\"}", "{\"t\":\"ask\",\"id\":\"\",\"text\":\"hi\"}", "{\"t\":\"ask\",\"id\":\"1\",\"text\":\"  \"}")
            .forEach { assertNull(it, LiveToolLogic.decode(it, 0L)) }
        assertEquals(LiveSignal.Sparks(LiveToolLogic.MAX_SPARKS), LiveToolLogic.decode("""{"t":"spark","n":999999}""", 0L))
        val s = (LiveToolLogic.decode("""{"t":"tools","rev":1,"goal":{"kind":"??","target":-4},"progress":{"done":900,"total":0},"card":"${"x".repeat(500)}","asks":[1,null,{"id":"q"}]}""", 0L) as LiveSignal.Tools).state
        assertEquals(1, s.goal!!.target)
        assertEquals(LiveProgress("", 1, 1), s.progress)
        assertEquals(80, s.card.length)
        assertTrue(s.asks.isEmpty())
    }

    @Test
    fun theFullestStateFitsInOneMessage() {
        var s = LiveToolState(asksOpen = true)
        repeat(LiveToolLogic.MAX_ASKS) { s = s.on(LiveToolAction.Ask(LiveAsk("0f8fad5b-d9cb-469f-a165-70867728950$it", "0f8fad5b-d9cb-469f-a165-7086772895$it", "h".repeat(30), "$it" + "é".repeat(138)))) }
        assertEquals(LiveToolLogic.MAX_ASKS, s.asks.size)
        assertTrue(LiveToolLogic.encodeTools(s, 0L).toByteArray().size < 15_000)
    }

    @Test
    fun reconnectsForAWhileThenStops() {
        val waits = generateSequence(0) { it + 1 }.map { LiveLogic.reconnectDelayMs(it) }.takeWhile { it != null }.map { it!! }.toList()
        assertEquals(waits.sorted(), waits)
        assertTrue(waits.first() <= 1_000L)
        assertTrue(waits.sum() in 60_000L..180_000L)
        assertNull(LiveLogic.finalDropMessage("SIGNAL_CLOSE"))
        assertNull(LiveLogic.finalDropMessage("SERVER_SHUTDOWN"))
        assertNotNull(LiveLogic.finalDropMessage("DUPLICATE_IDENTITY"))
        assertNotNull(LiveLogic.finalDropMessage("ROOM_DELETED"))
    }

    @Test
    fun beingOfflineIsNotTheSameAsLiveNotBeingSetUp() {
        val offline = LiveLogic.tokenReply(0, "", LiveRole.Viewer)
        assertNull(offline.token)
        assertTrue(offline.retry)
        assertTrue(LiveLogic.tokenReply(401, """{"message":"Sign in again."}""", LiveRole.Host).retry)
        assertTrue(LiveLogic.tokenReply(503, "", LiveRole.Host).retry)
        val refused = LiveLogic.tokenReply(403, """{"error":"The host has not approved this seat."}""", LiveRole.Cohost)
        assertFalse(refused.retry)
        assertEquals("The host has not approved this seat", refused.error)
        assertNull(LiveLogic.tokenReply(404, """{"error":"Live room not found."}""", LiveRole.Viewer).token)
        assertTrue(LiveLogic.keysMissing(LiveLogic.tokenReply(404, "Requested function was not found", LiveRole.Host).token))
        assertTrue(LiveLogic.tokenReply(200, """{"configured":true,"url":"wss://x","token":"t","role":"host"}""", LiveRole.Host).token!!.configured)
    }

    @Test
    fun refreshingNeverMovesTheLiveBeingWatched() {
        fun live(id: String, status: String = "live") = LiveLogic.parseStream(org.json.JSONObject().put("id", id).put("status", status))
        val open = LiveLogic.extendRooms(listOf(live("b")), listOf(live("a"), live("b")))
        assertEquals(listOf("b", "a"), open.map { it.id })
        assertEquals(listOf("b", "a", "new"), LiveLogic.extendRooms(open, listOf(live("new"), live("old", "ended"))).map { it.id })
    }

    @Test
    fun chatKeepsTheNewestMessages() {
        fun msg(i: Int) = LiveMessage("$i", "s", "u", "h", "viewer", "$i", "2026-01-01T00:%02d:%02dZ".format(i / 60, i % 60))
        val merged = LiveLogic.mergeMessages((0 until 200).map(::msg), (300 downTo 201).map(::msg))
        assertEquals(LiveLogic.MAX_MESSAGES, merged.size)
        assertEquals("300", merged.last().id)
    }

    @Test
    fun onlyPeopleOffStageCountAsWatching() {
        assertEquals(2, LiveLogic.audience(setOf("a", "b", "guest"), setOf("guest", "gone")))
    }

    @Test
    fun seatButtonFollowsWhereYouStand() {
        assertEquals(LiveSeatButton.Join, LiveSeatButton.of(LiveRole.Viewer, null))
        assertEquals(LiveSeatButton.Cancel, LiveSeatButton.of(LiveRole.Viewer, LiveGuestStatus.Requested))
        assertEquals(LiveSeatButton.Leave, LiveSeatButton.of(LiveRole.Cohost, LiveGuestStatus.Approved))
        assertEquals(LiveSeatButton.Join, LiveSeatButton.of(LiveRole.Viewer, LiveGuestStatus.Removed))
    }
}
