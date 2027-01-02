package com.devbangs.orbit

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveHostingTest {
    /** Recorded from the real server and streaming service by supabase/tests/live-stack. */
    private val real = JSONObject(javaClass.classLoader!!.getResource("live.json")!!.readText())
    private val salt = real.getString("salt")
    private val pot = real.getString("pot")
    private fun answer(name: String) = LiveFeedLogic.parseAnswer(real.getJSONObject(name).toString())
    private val hush = LiveFeedLogic.parseNews(real.getString("live"), LiveSeal.open(real.getString("key"), real.getString("hush").toByteArray())!!)!!
    private fun ask(id: String, votes: Int = 0, hush: Boolean = false) = LiveAsk(id, "u$id", if (hush) "" else "h$id", if (hush) "" else "Question $id", votes, hush = hush)

    @Test
    fun theLineArrivesWithEverybodysPlace() {
        val line = answer("line").doc!!.line!!
        assertEquals(listOf("Which pot?", "How long does the rice take?", "Salt first?"), line.top.map { it.text })
        assertEquals(1, line.top.first().votes); assertEquals(listOf(1, 3, 0), listOf(pot, salt, "nowhere").map(line::place))
        assertTrue(answer("line").doc!!.stream.asksOpen!!); assertTrue(answer("line").doc!!.stream.cover.endsWith(".jpg"))
        assertEquals("cal finds their own again", listOf(pot), answer("line").me.asks.map { it.id }); assertEquals("ben's vote", setOf(pot), answer("blocked").me.asked)
        assertNull("an older host's app", answer("viewer").doc!!.stream.asksOpen); assertNull(answer("viewer").doc!!.line)
    }

    /** Two people in the room blocked each other, so one question went out to everyone without its words. */
    @Test
    fun wordsThatWereLeftOutAreAskedForOnce() {
        assertFalse("not in the packet at all", "Salt" in real.getString("hush"))
        // This phone had seen the first two before the third was asked.
        val before = answer("line").doc!!.let { d -> d.copy(line = d.line!!.copy(top = d.line!!.top.filter { it.id != salt })) }
        val start = LiveFeed(doc = before, rev = 1, seq = 0)
        val heard = LiveFeedLogic.heard(start, hush)
        assertEquals("it knows there is one", setOf(salt), heard.doc!!.line!!.unsaid); assertEquals("and where it is", 3, heard.doc!!.line!!.place(salt)); assertTrue(heard.doc!!.line!!.top.none { it.hush })
        val told = LiveFeedLogic.caughtUp(heard, answer("line"))
        assertTrue(told.doc!!.line!!.top.any { it.text == "Salt first?" }); assertTrue(told.withheld.isEmpty())
        val again = LiveFeedLogic.heard(told, hush.copy(rev = told.rev + 1))
        assertTrue("the words are remembered", again.doc!!.line!!.unsaid.isEmpty() && again.doc!!.line!!.top.any { it.text == "Salt first?" })
        val refused = LiveFeedLogic.caughtUp(heard, answer("blocked"))
        assertEquals("the one who blocked them is never told", setOf(salt), refused.withheld); assertTrue(refused.doc!!.line!!.top.none { it.text == "Salt first?" })
        assertTrue("and doesn't ask again", LiveFeedLogic.heard(refused, hush.copy(rev = refused.rev + 1)).doc!!.line!!.unsaid.isEmpty())
    }

    @Test
    fun aTapShowsBeforeTheServersOwnNews() {
        val line = LiveLine(on = ask("a"), top = listOf(ask("b"), ask("c")), order = listOf("b", "c"))
        val next = line.after("b", "show"); assertEquals("b", next.on!!.id); assertEquals(listOf("c"), next.top.map { it.id }); assertEquals(1, next.place("c"))
        assertNull(line.after("a", "done").on); assertEquals("a", line.after("b", "done").on!!.id); assertEquals(listOf("b"), line.after("c", "drop").order); assertEquals(line, line.after("z", "show"))
    }

    @Test
    fun aPlaceInLineReadsWell() {
        assertEquals(listOf("1st", "2nd", "3rd", "4th", "11th", "12th", "13th", "21st", "22nd", "33rd", "111th"), listOf(1, 2, 3, 4, 11, 12, 13, 21, 22, 33, 111).map(LiveQuestionLogic::ordinal))
        val line = LiveLine(on = ask("on"), top = listOf(ask("a"), ask("b")), order = listOf("a", "b"))
        fun mine(vararg q: Pair<String, String>) = LiveQuestionLogic.mine(q.map { LiveMyAsk(it.first, "", it.second) }, line)
        assertNull(mine()); assertEquals("Your question is next", mine("b" to "waiting", "a" to "waiting")); assertEquals("Your question is 2nd in line", mine("b" to "waiting"))
        assertEquals("Your question is on screen", mine("b" to "waiting", "on" to "on")); assertEquals("The host checks your question first", mine("h" to "held"))
        assertTrue(LiveQuestionLogic.said(LiveAsked("x", "waiting", true))!!.contains("vote")); assertNull(LiveQuestionLogic.said(LiveAsked("x", "waiting", false)))
    }

    @Test
    fun onlyTheServersQuestionsCountWhenItKeepsThem() {
        val tools = LiveToolState(card = "Rice", asksOpen = false, asks = listOf(ask("old")))
        assertEquals("an older host's own", tools, LiveQuestionLogic.merge(tools, null, null))
        val served = LiveQuestionLogic.merge(tools, true, LiveLine(on = ask("a"), top = listOf(ask("b"))))
        assertEquals("Rice", served.card); assertTrue(served.asksOpen); assertEquals(listOf("b"), served.asks.map { it.id }); assertEquals("a", served.answering!!.id)
        LIVE_TOPICS.forEach { t -> assertTrue("$t takes questions", LiveToolLogic.asksTool(t) in LiveToolLogic.toolsFor(t)) }
        assertEquals("Someone watching", LiveAsk("x", "", "", "?").by)
    }

    @Test
    fun aReturningHostFindsEverythingAsItWas() {
        val d = LiveStudioDraft("Rice today", "Music", "followers", allowGuests = false, slowModeSeconds = 10, frontCamera = false, torch = true, micOn = false, cameraOn = false, cover = "u/live-1.jpg", plan = LivePlan("What's cooking?", "Rice?", listOf("Yes", "No")), rules = "Be kind", commentsOn = false, tellFollowers = false)
        assertEquals("all but the title, the light and a muted microphone", d.copy(title = "", torch = false, micOn = true), LiveSetup.decode(LiveSetup.encode(d)))
        assertNull(LiveSetup.decode("broken")); assertEquals("a type that is gone", "General", LiveSetup.decode("""{"topic":"Chess","visibility":"all","slow":900}""")!!.topic)
        assertEquals("a group that is gone", "public", LiveSetup.decode("""{"visibility":"all"}""")!!.visibility)
        LiveAudience.entries.forEach { a -> assertEquals("who can watch is never loosened", a.id, LiveSetup.decode(LiveSetup.encode(d.copy(visibility = a.id)))!!.visibility) }
        assertTrue(LivePlan().empty); assertFalse(LivePlan(pollQuestion = "Rice?", pollOptions = listOf("Yes", "yes ".trim(), "No")).empty); assertFalse(LivePlan(pollQuestion = "Rice?", pollOptions = listOf("Yes", "Yes")).hasPoll)
    }

    @Test
    fun whatWasOnTheLiveSurvivesARestart() {
        val written = 1_000_000L
        val tools = LiveToolState(rev = 9, card = "Back soon", timer = LiveTimer("Break", written + 90_000))
        val kept = JSONObject().put("id", "s1").put("at", written).put("tools", LiveToolLogic.encodeTools(tools, written)).toString()
        assertEquals("Back soon", LiveHosting.unpack(kept, "s1")!!.card); assertEquals("the timer ran on meanwhile", 30_000L, LiveHosting.unpack(kept, "s1")!!.timer!!.leftMs(written + 60_000))
        assertNull("another live", LiveHosting.unpack(kept, "s2")); assertNull(LiveHosting.unpack("broken", "s1"))
    }

    @Test
    fun thereIsNeverMoreThanOneSuggestionAndPeopleComeFirst() {
        val plan = LivePlan("What's cooking?", "Rice?", listOf("Yes", "No"))
        val guest = LiveGuest("g", "s", "u", "zed.keys", "", LiveGuestStatus.Requested, "", "")
        val busy = LiveMoment(now = 1_000_000, elapsedMs = 600_000, viewers = 5, waiting = 2, asking = listOf(guest), top = ask("a", 4), line = 4, plan = plan)
        fun next(m: LiveMoment) = LiveNextLogic.pick(m)?.kind
        fun says(m: LiveMoment) = LiveNextLogic.pick(m)!!.let { "${it.text} [${it.button}]" }
        assertEquals("zed.keys wants to join you [Review]", says(busy)); assertEquals("2 people want to join you [Review]", says(busy.copy(asking = listOf(guest, guest))))
        assertEquals("2 comments held back [Check]", says(busy.copy(asking = emptyList())))
        val quiet = busy.copy(waiting = 0, asking = emptyList())
        assertEquals("4 questions waiting [Answer top]", says(quiet)); assertEquals("a", LiveNextLogic.pick(quiet)!!.id)
        assertNull("one at a time", next(quiet.copy(answering = true)))
        assertEquals("Your first question is ready [Show]", says(quiet.copy(top = null))); assertEquals("Your poll is ready [Start]", says(quiet.copy(top = null, used = setOf(LiveNextKind.FirstQuestion))))
        assertEquals("nobody is there to answer, so bring somebody", LiveNextKind.Share, next(quiet.copy(top = null, viewers = 0))); assertNull("give people time to arrive", next(quiet.copy(top = null, elapsedMs = 5_000)))
        assertNull("a running poll has the floor", next(busy.copy(pollRunning = true))); assertNull(next(quiet.copy(top = null, plan = LivePlan(), used = setOf(LiveNextKind.Share))))
        val hidden = busy.copy(hiddenUntil = mapOf(LiveNextKind.Stage to busy.now + 1))
        assertEquals("Not now hides that one", LiveNextKind.Held, next(hidden)); assertEquals("for a while", LiveNextKind.Stage, next(hidden.copy(now = busy.now + 1)))
    }

    @Test
    fun settingUpSaysWhatIsMissingAndNeverGuesses() {
        val d = LiveStudioDraft(); val none = LiveRules(); val all = LiveRules(listOf("scam"), listOf(LivePerson("1", "lulu")))
        assertNull("the server hasn't answered yet", LiveSetupLogic.ready(d, null))
        assertEquals(LiveReady(0, 4, "Add a title so people know why to join."), LiveSetupLogic.ready(d, none))
        assertEquals(LiveReady(3, 4, "Add a cover so people notice you."), LiveSetupLogic.ready(d.copy(title = "Ask me anything"), all))
        assertEquals(LiveReady(4, 4, "You're set."), LiveSetupLogic.ready(d.copy(title = "Ask me anything", cover = "u/live-1.jpg"), all))
    }

    @Test
    fun theEndTellsTheHostWhatItCameTo() {
        val s = LiveQuestionsApi.parseStory("""{"answered":[{"id":"1","body":"Which pot?","handle":"ben","at":76},{"id":"2","body":"Salt?","at":130,"mine":true}],"left":3,"followers":2}""")
        assertEquals(listOf(76_000L, 130_000L), s.answered.map { it.atMs }); assertEquals("", s.answered[1].handle); assertTrue(s.answered[1].mine); assertEquals(3, s.left); assertEquals(2, s.followers)
        assertNull("a viewer isn't told", LiveQuestionsApi.parseStory("""{"answered":[]}""").left)
        assertEquals("You answered 2 questions with 8 people watching at once.", LiveLogic.endWords(2, 8, 5)); assertEquals("1 person is with you.", LiveLogic.endWords(0, 4, 1)); assertEquals("You can keep it open while people arrive.", LiveLogic.endWords(0, 0, 0))
    }

    @Test
    fun aCoverKeepsTheMiddle() {
        assertEquals(listOf(0, 0, 900, 1200), LiveCover.middle(900, 1200)); assertEquals(listOf(500, 0, 600, 800), LiveCover.middle(1600, 800)); assertEquals(listOf(0, 400, 600, 800), LiveCover.middle(600, 1600))
        listOf(1 to 1, 3 to 4000, 4000 to 3, 1079 to 1441).forEach { (w, h) -> val (l, t, cw, ch) = LiveCover.middle(w, h); assertTrue("$w x $h", l >= 0 && t >= 0 && cw >= 1 && ch >= 1 && l + cw <= w && t + ch <= h) }
        assertEquals("", LiveCover.url("")); assertTrue(LiveCover.url("a/live-1.jpg").endsWith("/storage/v1/object/public/profiles/a/live-1.jpg"))
    }
}
