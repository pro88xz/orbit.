package com.devbangs.orbit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveModelsTest {
    @Test
    fun pollTalliesCountEachOption() {
        val votes = listOf(
            LivePollVote("p", "a", 0),
            LivePollVote("p", "b", 1),
            LivePollVote("p", "c", 1),
            LivePollVote("p", "d", 3)
        )
        val counts = LiveLogic.pollTallies(3, votes)
        assertEquals(1, counts[0])
        assertEquals(2, counts[1])
        assertEquals(0, counts[2])
    }

    @Test
    fun pollPercentsSumToOneHundred() {
        val percents = LiveLogic.pollPercents(intArrayOf(1, 1, 1))
        assertEquals(100, percents.sum())
        assertEquals(0, LiveLogic.pollPercents(intArrayOf(0, 0)).sum())
    }

    @Test
    fun slowModeBlocksUntilCooldownEnds() {
        assertEquals(0L, LiveLogic.slowModeRemainingMs(0, 1_000L, 1_100L))
        assertEquals(2_000L, LiveLogic.slowModeRemainingMs(3, 1_000L, 2_000L))
        assertEquals(0L, LiveLogic.slowModeRemainingMs(3, 1_000L, 4_000L))
        assertFalse(LiveLogic.canSendChat(3, 1_000L, 2_000L, "hello", banned = false))
        assertTrue(LiveLogic.canSendChat(3, 1_000L, 4_000L, "hello", banned = false))
        assertFalse(LiveLogic.canSendChat(0, 0L, 1L, "hello", banned = true))
        assertFalse(LiveLogic.canSendChat(0, 0L, 1L, "   ", banned = false))
    }

    @Test
    fun roomReducerTogglesCleanViewAndTracksSlowModeSend() {
        var state = LiveRoomUi()
        state = LiveLogic.reduce(state, LiveRoomEvent.Clean(true))
        assertTrue(state.cleanView)
        state = LiveLogic.reduce(state, LiveRoomEvent.Clean(false))
        assertFalse(state.cleanView)
        state = LiveLogic.reduce(state, LiveRoomEvent.Sent(50L))
        assertEquals(50L, state.lastSentAtMs)
        state = LiveLogic.reduce(state, LiveRoomEvent.Link(LiveLinkState.LocalPreview, true))
        assertTrue(state.localPreview)
        assertEquals(LiveLinkState.LocalPreview, state.link)
    }

    @Test
    fun stageLayoutMatchesSpeakerCount() {
        assertEquals(1 to 1, LiveLogic.stageLayout(1))
        assertEquals(1 to 2, LiveLogic.stageLayout(2))
        assertEquals(2 to 2, LiveLogic.stageLayout(3))
        assertEquals(2 to 2, LiveLogic.stageLayout(4))
    }

    @Test
    fun validPollRequiresTwoToFourDistinctOptions() {
        assertTrue(LiveLogic.validPoll("Ship it?", listOf("Yes", "No")))
        assertFalse(LiveLogic.validPoll("", listOf("Yes", "No")))
        assertFalse(LiveLogic.validPoll("Q", listOf("Only")))
        assertFalse(LiveLogic.validPoll("Q", listOf("A", "A")))
        assertTrue(LiveLogic.validPoll("Q", listOf("A", "B", "C", "D")))
    }

    @Test
    fun tokenParserReadsConfiguredAndFallbackShapes() {
        val live = LiveLogic.parseToken(
            """{"configured":true,"url":"wss://live.example","token":"jwt","room_name":"orbit-1","role":"host"}"""
        )
        assertTrue(live.configured)
        assertEquals("wss://live.example", live.url)
        assertEquals(LiveRole.Host, live.role)
        val fallback = LiveLogic.parseToken(
            """{"configured":false,"room_name":"orbit-1","role":"viewer","missing":["LIVEKIT_URL"]}"""
        )
        assertFalse(fallback.configured)
        assertEquals(listOf("LIVEKIT_URL"), fallback.missing)
    }

    @Test
    fun elapsedLabelFormatsMinutesAndHours() {
        val start = "2026-12-26T03:00:00Z"
        val startMs = LiveLogic.parseTimeMs(start)
        assertEquals("0:05", LiveLogic.elapsedLabel(start, startMs + 5_000))
        assertEquals("1:01:01", LiveLogic.elapsedLabel(start, startMs + 3_661_000))
    }

    @Test
    fun parseTimeMsReadsUtcAndOffsetTimestampsWithoutJavaTime() {
        val utc = LiveLogic.parseTimeMs("2026-12-26T03:00:00Z")
        assertTrue(utc > 0L)
        assertEquals(utc, LiveLogic.parseTimeMs("2026-12-26T03:00:00.000Z"))
        assertEquals(utc, LiveLogic.parseTimeMs("2026-12-26 03:00:00+00"))
        assertEquals(utc, LiveLogic.parseTimeMs("2026-12-26T03:00:00+00:00"))
        assertEquals(0L, LiveLogic.parseTimeMs(""))
        assertEquals(0L, LiveLogic.parseTimeMs("not-a-time"))
    }

    @Test
    fun utcNowIsoIsApi24SafeAndParseable() {
        val stamp = LiveLogic.utcNowIso()
        assertTrue(stamp.endsWith("Z"))
        assertTrue(LiveLogic.parseTimeMs(stamp) > 0L)
    }

    @Test
    fun mergeMessagesKeepsBlankIdsDistinct() {
        val a = LiveMessage("", "s", "u1", "a", "viewer", "one", "2026-12-26T03:00:00Z")
        val b = LiveMessage("", "s", "u2", "b", "viewer", "two", "2026-12-26T03:00:01Z")
        val merged = LiveLogic.mergeMessages(listOf(a), listOf(b))
        assertEquals(2, merged.size)
        val keyed = LiveLogic.mergeMessages(emptyList(), listOf(a.copy(id = "m1"), a.copy(id = "m1", body = "updated")))
        assertEquals(1, keyed.size)
        assertEquals("updated", keyed.single().body)
    }
}
