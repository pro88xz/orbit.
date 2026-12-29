package com.devbangs.orbit

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Watching a live your own way, without a screen. live.json holds real answers from the real server. */
class LiveWatchTest {
    private val seen = JSONObject(File(if (File("src/test").isDirectory) "src/test/resources/live.json" else "app/src/test/resources/live.json").readText())
    private fun said(who: String, id: String = "u-$who") = LiveMessage("m-$who", "s", id, who, "viewer", "hi", "")

    @Test
    fun theHostGetsTotalsAndAPhoneItsOwn() {
        val cal = LiveFeedLogic.parseAnswer(seen.getJSONObject("nudged").toString())
        assertEquals(setOf(LiveNudge.Closer, LiveNudge.Slower), cal.me.nudged); assertNull("a viewer isn't told the totals", cal.nudges)
        val host = LiveFeedLogic.parseAnswer(seen.getJSONObject("nudges").toString())
        assertEquals(mapOf(LiveNudge.Slower to 3, LiveNudge.Closer to 0), host.nudges)
        val after = LiveFeedLogic.parseAnswer(seen.getJSONObject("heard").toString())
        assertEquals(LiveNudge.Slower, after.doc!!.stream.heard); assertTrue(after.doc.stream.heardAt.isNotBlank()); assertEquals(setOf(LiveNudge.Closer), after.me.nudged)
        // What the host has goes away with the next answer that doesn't have it.
        val feed = LiveFeedLogic.caughtUp(LiveFeedLogic.caughtUp(LiveFeed(), host), host.copy(nudges = emptyMap()))
        assertEquals(emptyMap<LiveNudge, Int>(), feed.nudges)
    }

    @Test
    fun whatNeedsDoingComesBeforePraise() {
        assertEquals(LiveNudge.Closer, LiveWatchLogic.first(mapOf(LiveNudge.Loving to 40, LiveNudge.Closer to 0)))
        assertEquals(LiveNudge.Loving, LiveWatchLogic.first(mapOf(LiveNudge.Loving to 4))); assertNull(LiveWatchLogic.first(emptyMap()))
        assertEquals("7 people want you to say it again", LiveWatchLogic.told(LiveNudge.Again, 7))
        assertEquals("one or two are never counted out loud", "Someone watching wants you to go slower", LiveWatchLogic.told(LiveNudge.Slower, 0))
        assertEquals("ama is slowing down", LiveWatchLogic.answered(LiveNudge.Slower, "ama")); assertNull(LiveWatchLogic.answered(LiveNudge.Loving, "ama"))
        for (n in LiveNudge.entries) for (c in listOf(0, 3, 200)) assertFalse("$n $c", LiveWatchLogic.told(n, c).contains("0 ") && c == 0)
    }

    @Test
    fun aSmallerPictureIsAskedFor() {
        assertNull("on Wi-Fi as large as it is drawn", LiveWatchLogic.cap(LiveData.Auto, metered = false, saving = false))
        assertEquals("720p at most where people pay for it", 1280, LiveWatchLogic.cap(LiveData.Auto, metered = true, saving = false))
        assertEquals("Data Saver in Settings counts here too", 640, LiveWatchLogic.cap(LiveData.Auto, metered = true, saving = true))
        assertEquals(640, LiveWatchLogic.cap(LiveData.Light, metered = false, saving = false))
        assertEquals(1080 to 2400, LiveSight.within(1080, 2400, null)); assertEquals(288 to 640, LiveSight.within(1080, 2400, 640)); assertEquals("a small one isn't made larger", 200 to 300, LiveSight.within(200, 300, 640))
    }

    @Test
    fun theFiguresAreTheOnesTheHostReallySends() {
        // If the host's sizes change, what people are told about their data has to change with them.
        val host = LivePictureSize.HOST.first()
        assertEquals(3_000_000, host.bitrate); assertEquals(listOf(720, 360), host.also.map { it.capture.height })
        assertEquals("1.4 GB", LiveWatchLogic.perHour(null)); assertEquals("840 MB", LiveWatchLogic.perHour(1280)); assertEquals("240 MB", LiveWatchLogic.perHour(640)); assertEquals("30 MB", LiveWatchLogic.soundPerHour())
    }

    @Test
    fun whoseCommentsAreShown() {
        fun sees(from: LiveFrom, m: LiveMessage, hidden: Set<String> = emptySet()) = LiveWatchLogic.heard(m, from, "me", "host", setOf("zed.keys"), setOf("lulu.sings"), hidden)
        val stranger = said("Spice.Route"); val followed = said("Zed.Keys"); val friend = said("lulu.sings"); val host = said("mamaj.pots", "host"); val mine = said("ama.k", "me")
        assertEquals(listOf(true, true, true, true, true), listOf(stranger, followed, friend, host, mine).map { sees(LiveFrom.Everyone, it) })
        assertEquals(listOf(false, true, true, true, true), listOf(stranger, followed, friend, host, mine).map { sees(LiveFrom.Followed, it) })
        assertEquals(listOf(false, false, true, true, true), listOf(stranger, followed, friend, host, mine).map { sees(LiveFrom.Friends, it) })
        assertEquals(listOf(false, false, false, false, false), listOf(stranger, followed, friend, host, mine).map { sees(LiveFrom.Off, it) })
        assertFalse("hidden is hidden, friend or not", sees(LiveFrom.Everyone, friend, setOf("lulu.sings"))); assertTrue("nobody can hide the host by accident", sees(LiveFrom.Everyone, host, setOf("mamaj.pots")))
    }

    @Test
    fun aLiveNobodyCanSeeOrStopDoesntGoOn() {
        assertFalse("leaving Orbit", LiveWatchLogic.staysOn(onScreen = false, onStage = false, mode = LiveWatchMode.Full))
        assertTrue("listening with the phone locked", LiveWatchLogic.staysOn(onScreen = false, onStage = false, mode = LiveWatchMode.Listen))
        assertTrue("a guest who looks something up", LiveWatchLogic.staysOn(onScreen = false, onStage = true, mode = LiveWatchMode.Full))
    }
}
