package com.devbangs.orbit

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LiveFeedTest {
    /** Recorded from the real server and streaming service by supabase/tests/live-stack. */
    private val real = JSONObject(javaClass.classLoader!!.getResource("live.json")!!.readText())
    private val live = real.getString("live")
    private val key = real.getString("key")
    private fun packet(name: String) = real.getString(name).toByteArray()

    private fun said(id: String, second: Int = 0, body: String = id, shown: Boolean = true) =
        LiveMessage(id, "s", "u", "ama", "viewer", body, "2026-12-28T05:00:%02d.000000+00:00".format(second), shown)
    private fun chat(from: Long, to: Long, vararg m: LiveMessage) = LiveNews(from = from, to = to, chat = m.toList())
    private fun stream(status: String = "live") = LiveLogic.parseStream(JSONObject().put("id", "s").put("status", status))
    private fun doc(poll: String? = null, status: String = "live") = LiveDoc(stream(status), poll?.let { LivePoll(it, "s", "h", "q", listOf("a", "b"), true, "", null) }, listOf(1, 2), emptyList())
    private fun answer(seq: Long = 0, rev: Long = 1, reset: Boolean = false, chat: List<LiveMessage> = emptyList(), doc: LiveDoc? = doc(), me: LiveMe = LiveMe(), every: Long = 25_000) =
        LiveCaughtUp(seq, rev, reset, chat, doc, null, me, "key", every)
    private val arrived = LiveFeedLogic.caughtUp(LiveFeed(), answer(seq = 5, reset = true, chat = listOf(said("a", 1))))

    @Test
    fun aRealAnswerIsReadWhole() {
        val a = LiveFeedLogic.parseAnswer(real.getJSONObject("viewer").toString())
        assertEquals("ama", a.doc!!.stream.hostHandle)
        assertTrue(a.doc!!.stream.live)
        assertEquals("Rice or cassava?", a.doc!!.poll!!.question)
        assertEquals(listOf(0, 1), a.doc!!.counts)
        assertEquals("their own vote", 1, a.me.vote)
        assertEquals("nobody but the host is told who is asking", null, a.asking)
        assertTrue(a.reset && a.seq > 0 && a.chat.any { it.body == "Kushɛ-o 👋🏾 “rice”" && it.authorHandle == "cal" })
        assertEquals(key, a.key)
        val host = LiveFeedLogic.parseAnswer(real.getJSONObject("host").toString())
        assertEquals(listOf("cal"), host.asking!!.map { it.userHandle })
        assertEquals("a host asks more often, to show they are there", 10_000L, host.everyMs)
    }

    @Test
    fun onlyOrbitsOwnPacketsOpen() {
        val body = LiveSeal.open(key, packet("chat"))
        assertNotNull("a real signature", body)
        assertEquals("Kushɛ-o 👋🏾 “rice”", LiveFeedLogic.parseNews(live, body!!)!!.chat.single().body)
        assertEquals("Rice or cassava?", LiveFeedLogic.parseNews(live, LiveSeal.open(key, packet("room"))!!)!!.doc!!.poll!!.question)
        val lie = JSONObject(String(packet("chat"))).apply { put("b", getString("b").replace("cal", "ama")) }
        assertNull("one changed word", LiveSeal.open(key, lie.toString().toByteArray()))
        val borrowed = JSONObject().put("s", JSONObject(String(packet("room"))).getString("s")).put("b", JSONObject(String(packet("chat"))).getString("b"))
        assertNull("another packet's signature", LiveSeal.open(key, borrowed.toString().toByteArray()))
        listOf("", "{}", "not json", """{"s":"","b":"{}"}""", """{"s":"!!","b":"x"}""").forEach { assertNull(it, LiveSeal.open(key, it.toByteArray())) }
        assertNull("no key", LiveSeal.open("", packet("chat")))
        assertNull("a packet from another live", LiveFeedLogic.parseNews("someone-elses", body))
    }

    @Test
    fun chatStaysInOrderHoweverItArrives() {
        val next = chat(5, 6, said("b", 2)); val after = chat(6, 8, said("c", 3), said("d", 4))
        val ids = listOf("a", "b", "c", "d")
        val straight = listOf(next, after).fold(arrived, LiveFeedLogic::heard)
        assertEquals(ids, straight.messages.map { it.id }); assertEquals(8L, straight.seq)
        val overtaken = LiveFeedLogic.heard(arrived, after)
        assertTrue("it waits for the one before", overtaken.behind); assertEquals(listOf("a"), overtaken.messages.map { it.id })
        assertEquals("and then both play", straight.messages, LiveFeedLogic.heard(overtaken, next).messages)
        assertFalse(LiveFeedLogic.heard(overtaken, next).behind)
        assertEquals("the same packet twice changes nothing", straight, LiveFeedLogic.heard(straight, after))
        val repaired = LiveFeedLogic.caughtUp(overtaken, answer(seq = 6, doc = null, chat = listOf(said("b", 2))))
        assertEquals("a lost one is fetched, and what waited follows", ids, repaired.messages.map { it.id }); assertEquals(8L, repaired.seq); assertFalse(repaired.behind)
    }

    @Test
    fun aPacketThatBeatsTheFirstAnswerIsNotLost() {
        val early = LiveFeedLogic.heard(LiveFeed(), chat(5, 6, said("b", 2)))
        assertTrue(early.messages.isEmpty())
        val feed = LiveFeedLogic.caughtUp(early, answer(seq = 5, reset = true, chat = listOf(said("a", 1))))
        assertEquals(listOf("a", "b"), feed.messages.map { it.id }); assertEquals(6L, feed.seq)
    }

    @Test
    fun whatIsTakenDownGoes() {
        val feed = LiveFeedLogic.heard(LiveFeedLogic.heard(arrived, chat(5, 6, said("b", 2))), chat(6, 7, said("a", 1, "", shown = false)))
        assertEquals(listOf("b"), feed.messages.map { it.id })
        assertEquals("even when it was never here", listOf("b"), LiveFeedLogic.heard(feed, chat(7, 8, said("zz", shown = false))).messages.map { it.id })
        assertFalse(LiveLogic.parseMessage(JSONObject("""{"id":"1","state":"removed"}""")).shown)
        assertTrue("a server from before", LiveLogic.parseMessage(JSONObject("""{"id":"1"}""")).shown)
    }

    @Test
    fun theNewestRoomWins() {
        val voted = arrived.copy(rev = 4, doc = doc("p1"), me = LiveMe(vote = 1))
        assertEquals("an older one is ignored", "p1", LiveFeedLogic.heard(voted, LiveNews(rev = 3, doc = doc("p0"))).doc!!.poll!!.id)
        assertEquals("the vote stays with its poll", 1, LiveFeedLogic.heard(voted, LiveNews(rev = 5, doc = doc("p1"))).me.vote)
        assertNull("and not with the next", LiveFeedLogic.heard(voted, LiveNews(rev = 6, doc = doc("p2"))).me.vote)
        assertEquals("a slow answer can't undo a packet", "p1", LiveFeedLogic.caughtUp(voted, answer(rev = 2, doc = doc("old"))).doc!!.poll!!.id)
        val out = LiveFeedLogic.caughtUp(voted, answer(me = LiveMe(banned = true), doc = null))
        assertTrue("someone removed keeps nothing", out.me.banned && out.doc == null && out.messages.isEmpty())
    }

    @Test
    fun theRoomOnScreenFollowsTheFeed() {
        val asking = LiveGuest("g", "s", "u", "cal", "", LiveGuestStatus.Requested, "", "")
        val ui = LiveLogic.reduce(LiveRoomUi(), LiveRoomEvent.Feed(arrived.copy(doc = doc("p"), asking = listOf(asking), me = LiveMe(vote = 0))))
        assertEquals("p", ui.poll!!.id); assertEquals(listOf(1, 2), ui.pollCounts); assertEquals(0, ui.myVote); assertEquals(1, LiveLogic.requestedGuests(ui.guests).size); assertFalse(ui.ended)
        assertTrue(LiveLogic.reduce(ui, LiveRoomEvent.Feed(arrived.copy(doc = doc(status = "ended")))).ended)
        assertTrue(LiveLogic.reduce(ui, LiveRoomEvent.Feed(LiveFeed(refusal = "This live isn't available"))).banned)
        assertNotNull(LiveLogic.endedBecause("quiet", host = true)); assertNull(LiveLogic.endedBecause("host", host = true)); assertNull(LiveLogic.endedBecause(null, host = false))
    }

    // How often a phone asks. Time here is pretend, so an hour takes a moment.

    private class Phone(val scope: TestScope, var connected: Boolean = true, val reply: (LiveAskFrom, Int) -> Answer<LiveCaughtUp>) {
        val asked = mutableListOf<Pair<Long, LiveAskFrom>>()
        val clock get() = scope.testScheduler.currentTime
        val follower = LiveFollower("s", { asked += clock to it; reply(it, asked.size) }, { clock }, { it / 2 })
        val job = scope.backgroundScope.launch { follower.run { LiveSituation(connected) } }
        fun count(ms: Long): Int { val before = asked.size; scope.advanceTimeBy(ms); scope.runCurrent(); return asked.size - before }
    }

    @Test
    fun watchingAsksAlmostNothing() = runTest {
        val phone = Phone(this, reply = { _, _ -> Answer(answer(seq = 5)) }); runCurrent()
        assertNull("arriving asks for everything", phone.asked.single().second.seq)
        val minute = phone.count(3_600_000) / 60.0
        assertTrue("$minute a minute", minute in 2.0..3.0)
        assertEquals("and then only for what is new", 5L, phone.asked.last().second.seq)
        // Before: chat every 1.5 s, and the live, the stage and the poll every 2.5 s, plus being removed every 10 s.
        val before = 60 / 1.5 + 3 * 60 / 2.5 + 60 / 10.0
        assertTrue("at least nine in ten are gone", minute < before / 10)
    }

    @Test
    fun aGapIsClosedWithinSeconds() = runTest {
        val phone = Phone(this, reply = { from, _ -> Answer(answer(seq = if (from.seq == null) 5 else 7)) }); runCurrent()
        phone.count(5_000)
        phone.follower.take(chat(6, 7, said("late"))); assertTrue(phone.follower.feed.value.behind)
        assertEquals("one question", 1, phone.count(2_000)); assertFalse(phone.follower.feed.value.behind)
        phone.count(5_000)
        phone.follower.take(LiveNews(askWithinMs = 1_500)); phone.follower.take(LiveNews(askWithinMs = 1_500))
        assertEquals("told twice, asks once", 1, phone.count(3_000))
        repeat(50) { phone.follower.soon() }
        assertTrue("however many reasons there are", phone.count(5_000) <= 2)
    }

    @Test
    fun aPhoneOnItsOwnAsksMoreAndABrokenServerIsLeftInPeace() = runTest {
        val alone = Phone(this, connected = false, reply = { _, _ -> Answer(answer()) }); runCurrent()
        assertTrue("without the streaming connection", alone.count(60_000) in 13..17)
        alone.connected = true; alone.follower.soon(); alone.count(6_000)
        assertTrue("and calm again once it is back", alone.count(60_000) <= 3)
        val stuck = Phone(this, reply = { _, _ -> Answer(answer(every = 3_000)) }); runCurrent()
        assertTrue("the server sets the pace", stuck.count(60_000) in 18..22)
        val offline = Phone(this, reply = { _, _ -> Answer(null) }); runCurrent()
        assertTrue("no signal", offline.count(60_000) in 4..7); assertTrue(offline.count(600_000) <= 34)
        assertTrue(offline.job.isActive)
        val crash = Phone(this, reply = { _, n -> if (n < 3) error("odd") else Answer(answer(seq = 1)) }); runCurrent(); crash.count(10_000)
        assertEquals("a surprise doesn't end it", 1L, crash.follower.feed.value.seq)
    }

    @Test
    fun itStopsWhenThereIsNothingLeftToFollow() = runTest {
        val over = Phone(this, reply = { _, _ -> Answer(answer(doc = doc(status = "ended"))) }); runCurrent(); assertTrue(over.job.isCompleted)
        val removed = Phone(this, reply = { _, _ -> Answer(answer(me = LiveMe(banned = true))) }); runCurrent(); assertTrue(removed.job.isCompleted)
        val shut = Phone(this, reply = { _, _ -> Answer(null, "This live isn't available") }); runCurrent()
        assertTrue(shut.job.isCompleted); assertEquals("This live isn't available", shut.follower.feed.value.refusal); assertEquals(0, shut.count(600_000))
    }

    @Test
    fun nothingIsBelievedBeforeTheKeyIsKnown() = runTest {
        val phone = Phone(this, reply = { _, n -> Answer(answer(seq = 11).copy(key = key.takeIf { n > 1 })) }); runCurrent()
        phone.count(5_000); phone.follower.heard(packet("chat"))
        assertTrue(phone.follower.feed.value.messages.isEmpty()); assertEquals("it asks instead", 1, phone.count(2_000)); assertEquals(key, phone.follower.feed.value.key)
    }
}
