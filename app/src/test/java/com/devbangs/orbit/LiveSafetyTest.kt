package com.devbangs.orbit

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveSafetyTest {
    /** Recorded from the real server and streaming service by supabase/tests/live-stack. */
    private val real = JSONObject(javaClass.classLoader!!.getResource("live.json")!!.readText())
    private val live = real.getString("live")
    private val now = 1_000_000L

    private fun desk(vararg held: String) = LiveDesk(held.map { LiveHeld(it, "u", "ben", "x", "w") }, held.size)
    private fun answer(rev: Long, desk: LiveDesk?, me: LiveMe = LiveMe()) = LiveCaughtUp(0, rev, false, emptyList(), null, null, me, "key", 25_000, desk)

    @Test
    fun theHostsPacketSaysWhatWaitsAndWhy() {
        val body = LiveSeal.open(real.getString("key"), real.getString("desk").toByteArray())!!
        val news = LiveFeedLogic.parseNews(live, body)!!
        val held = news.desk!!.held.single()
        assertEquals("dee", held.handle); assertEquals("r0tten egg", held.body); assertEquals("rotten", held.word); assertEquals(1, news.desk!!.heldCount)
        assertNull("it isn't mistaken for the room", news.doc); assertNull(news.from); assertTrue(news.rev > 0)
        assertEquals(listOf("ben"), news.desk!!.mods.map { it.handle })
        assertEquals("@ama made @ben a moderator", LiveSafetyLogic.deed(news.desk!!.log.first()))
    }

    @Test
    fun whoeverWroteAHeldCommentStillSeesIt() {
        val a = LiveFeedLogic.parseAnswer(real.getJSONObject("quiet").toString(), now)
        val mine = a.chat.single { it.held }
        assertEquals("r0tten egg", mine.body); assertTrue(mine.held && mine.shown)
        assertNull("but not the desk", a.desk); assertFalse(a.me.mod)
        assertTrue("and for how long they are muted", a.me.mutedUntil!! - now in 280_000L..300_000L)
        assertFalse(a.doc!!.stream.commentsOn)
        val feed = LiveFeedLogic.caughtUp(LiveFeed(), a)
        val through = mine.copy(held = false)
        assertTrue("let through, it loses its mark", LiveFeedLogic.mix(feed.messages, listOf(through)).none { it.held })
        assertTrue("turned down, it goes", LiveFeedLogic.mix(feed.messages, listOf(mine.copy(shown = false, held = false))).none { it.id == mine.id })
    }

    @Test
    fun aModeratorGetsTheDeskAndTheRecord() {
        val a = LiveFeedLogic.parseAnswer(real.getJSONObject("mod").toString(), now)
        assertTrue(a.me.mod); assertNull("who asks to come on stage is for the host", a.asking)
        assertEquals("dee", a.desk!!.muted.single().handle); assertTrue(a.desk!!.mutedUntil(a.desk!!.muted.single().userId, now)!! > now)
        assertEquals(listOf("@ben turned comments off", "@ben muted @dee for 5 minutes", "@ama made @ben a moderator"), a.desk!!.log.map(LiveSafetyLogic::deed))
    }

    @Test
    fun anOlderDeskNeverReplacesANewerOne() {
        val feed = LiveFeedLogic.caughtUp(LiveFeed(), answer(5, desk("a", "b")))
        val newer = LiveFeedLogic.heard(feed, LiveNews(rev = 6, desk = desk("b")))
        assertEquals(listOf("b"), newer.desk!!.held.map { it.id })
        assertEquals("an answer that was on its way", newer.desk, LiveFeedLogic.caughtUp(newer, answer(5, desk("a", "b"))).desk)
        assertEquals("a late packet", newer.desk, LiveFeedLogic.heard(newer, LiveNews(rev = 5, desk = desk("a", "b"))).desk)
        val out = LiveFeedLogic.caughtUp(newer, answer(5, null))
        assertNull("someone who stops moderating keeps nothing", out.desk)
        assertEquals("and can start again", desk("c"), LiveFeedLogic.caughtUp(out, answer(4, desk("c"))).desk)
        assertEquals("one answered here goes at once", 1, desk("a", "b").without("a").heldCount); assertEquals(desk("a"), desk("a").without("z"))
    }

    @Test
    fun silenceIsAlwaysExplained() {
        fun say(me: LiveMe = LiveMe(), power: LivePower = LivePower.None, on: Boolean = true) = LiveSafetyLogic.silence(me, power, on, now)
        assertNull(say()); assertEquals("Comments are off", say(on = false)); assertNull(say(power = LivePower.Mod, on = false)); assertNull(say(power = LivePower.Host, on = false))
        assertEquals("You can comment in 4:32", say(LiveMe(mutedUntil = now + 272_000))); assertEquals("You can comment in 1:00:01", say(LiveMe(mutedUntil = now + 3_600_500)))
        assertNull("it ends by itself", say(LiveMe(mutedUntil = now))); assertEquals("a moderator can be muted too", "You can't comment in this live", say(LiveMe(mutedUntil = LiveSafetyLogic.WHOLE_LIVE), LivePower.Mod))
        assertEquals(LiveSafetyLogic.WHOLE_LIVE, LiveSafetyLogic.until(-1, now))
    }

    @Test
    fun buttonsOnlyShowForWhatTheServerAllows() {
        val d = LiveDesk(mods = listOf(LivePerson("mod2", "x")))
        fun can(p: LivePower, who: String) = LiveSafetyLogic.canActOn(p, who, "me", "host", d)
        assertFalse(can(LivePower.None, "u")); assertTrue(can(LivePower.Mod, "u")); assertFalse(can(LivePower.Mod, "host")); assertFalse(can(LivePower.Mod, "mod2")); assertFalse(can(LivePower.Mod, "me"))
        assertTrue(can(LivePower.Host, "mod2")); assertFalse(can(LivePower.Host, "me"))
    }

    @Test
    fun theRecordReadsLikeASentence() {
        fun line(what: String, amount: Int? = null, who: String = "ben", by: String = "ama", words: String = "") = LiveSafetyLogic.deed(LiveDeed(1, by, what, who, words, amount, ""))
        assertEquals("@ama took down @ben's comment: \u201Cbuy this\u201D", line("took_down", words = "buy this"))
        assertEquals("@ama muted @ben for the rest of the live", line("mute")); assertEquals("@ama muted @ben for 1 minute", line("mute", 1))
        assertEquals("@ama turned slow mode off", line("slow", 0)); assertEquals("@ama set slow mode to 10 seconds", line("slow", 10))
        assertEquals("@ben stopped moderating", line("mod_off", by = "ben")); assertEquals("@ama took @ben off the moderators", line("mod_off"))
        assertEquals("Someone who left Orbit removed @ben", line("remove", by = "")); assertEquals("a new kind doesn't break an older app", "@ama changed something", line("later"))
    }

    @Test
    fun reportsAndDecisionsAboutALiveAreInWords() {
        assertEquals("comment", TrustWords.thing("live_comment")); assertEquals("Live ended", TrustWords.action("live", "remove")); assertEquals("Comment removed", TrustWords.action("live_comment", "remove"))
        assertEquals("Video removed", TrustWords.action("video", "remove"))
        assertTrue(LiveLogic.endedBecause("orbit", host = true)!!.contains("appeal")); assertEquals("Orbit ended this live.", LiveLogic.endedBecause("orbit", host = false))
        assertEquals(LiveRules(listOf("rotten"), listOf(LivePerson("1", "cal"))), LiveSafetyLogic.parseRules("""{"words":["rotten"],"mods":[{"user_id":"1","handle":"cal"}]}"""))
    }
}
