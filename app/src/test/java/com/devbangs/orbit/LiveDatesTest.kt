package com.devbangs.orbit

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import java.io.File
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Lives that are planned: the times, the list, the sheet and the alerts. The pictures go to app/build/screens. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h774dp-port-xhdpi")
class LiveDatesTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val freetown = TimeZone.getTimeZone("Africa/Freetown")
    private fun at(text: String) = LiveLogic.parseTimeMs(text)
    // A Tuesday.
    private val now = at("2026-12-29T10:40:00Z")
    private fun said(ms: Long, zone: TimeZone = freetown) = LiveDateLogic.label(ms, now, zone, true)
    private fun date(host: String, title: String, at: Long, mine: Boolean = false, reminded: Boolean = false, asked: Int? = null) = LiveDate("d-$host", "h-$host", host, title, "Music", "public", at, mine, reminded, asked)

    private fun open(content: @Composable () -> Unit) {
        TimeZone.setDefault(freetown); Net.pretend(false)
        android.provider.Settings.System.putString(rule.activity.contentResolver, android.provider.Settings.System.TIME_12_24, "24")
        rule.setContent { Themed(true) { LiveText { Box(Modifier.fillMaxSize().background(OrbitVoid)) { content() } } } }
        rule.waitForIdle()
    }

    private fun picture(name: String) {
        rule.waitForIdle()
        File("build/screens").apply { mkdirs() }.resolve("dates-$name.png").outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun timesReadTheWayPeopleSayThem() {
        assertEquals("Today, 20:00", said(at("2026-12-29T20:00:00Z"))); assertEquals("Tomorrow, 18:30", said(at("2026-12-30T18:30:00Z")))
        assertEquals("Saturday, 16:00", said(at("2027-01-02T16:00:00Z"))); assertEquals("a week away needs its date", "Tue 5 Jan, 16:00", said(at("2027-01-05T16:00:00Z")))
        assertEquals("a late host", "Starting any moment", said(now - 60_000))
        assertEquals("8:00 PM", LiveDateLogic.time(at("2026-12-29T20:00:00Z"), freetown, false))
        assertEquals("everyone reads their own time", "Tomorrow, 01:30", said(at("2026-12-29T20:00:00Z"), TimeZone.getTimeZone("Asia/Kolkata")))
    }

    @Test
    fun threeGoodTimesAndEveryOther() {
        assertEquals(listOf("Today, 20:00", "Tomorrow, 18:00", "Saturday, 16:00"), LiveDateLogic.suggestions(now, freetown).map(::said))
        val late = at("2026-12-29T21:00:00Z")
        assertEquals("this evening is over", listOf("Tomorrow, 18:00", "Saturday, 16:00", "Sunday, 16:00"), LiveDateLogic.suggestions(late, freetown).map { LiveDateLogic.label(it, late, freetown, true) })
        val friday = at("2027-01-01T09:00:00Z")
        assertEquals("tomorrow is already the weekend", listOf("Today, 20:00", "Tomorrow, 18:00", "Sunday, 16:00"), LiveDateLogic.suggestions(friday, freetown).map { LiveDateLogic.label(it, friday, freetown, true) })
        val days = LiveDateLogic.days(now, freetown); assertEquals(14, days.size)
        assertEquals("nothing that is over or too soon", "11:00", LiveDateLogic.time(LiveDateLogic.times(days[0], now, freetown).first(), freetown, true)); assertEquals(48, LiveDateLogic.times(days[1], now, freetown).size)
        assertEquals("just before midnight there is no today left", 13, LiveDateLogic.days(at("2026-12-29T23:40:00Z"), freetown).size)
        assertEquals("another day keeps the time", "Tomorrow, 20:00", said(LiveDateLogic.moved(at("2026-12-29T20:00:00Z"), days[1], now, freetown)))
        assertEquals("unless it is over there", "Today, 11:00", said(LiveDateLogic.moved(at("2026-12-30T08:00:00Z"), days[0], now, freetown)))
        // The clocks go forward here on 28 March 2027, and one hour of that day doesn't exist.
        val berlin = TimeZone.getTimeZone("Europe/Berlin"); val spring = at("2027-03-27T09:00:00Z"); val day = LiveDateLogic.days(spring, berlin)[1]
        val names = LiveDateLogic.times(day, spring, berlin).map { LiveDateLogic.time(it, berlin, true) }; assertEquals("no time twice", names.size, names.toSet().size)
    }

    @Test
    fun anAnswerThatIsntOneIsNotAnEmptyList() {
        val d = LiveDateLogic.parse("""[{"id":"a","host_id":"h","host_handle":"lulu.sings","title":"Harmonies","topic":"Music","visibility":"public","starts_at":"2026-12-29T20:00:00+00:00","mine":true,"reminded":false,"asked":3}]""")!!.single()
        assertEquals(at("2026-12-29T20:00:00Z"), d.at); assertEquals(3, d.asked); assertTrue(d.mine)
        // And real answers from the real server.
        val seen = org.json.JSONObject(File("src/test/resources/live.json").readText()); val soon = LiveDateLogic.parse(seen.getJSONArray("soon").toString())!!.single(); val plan = LiveDateLogic.parse(seen.getJSONArray("plan").toString())!!.single()
        assertTrue(soon.reminded && !soon.mine && soon.at > 0 && soon.title == "Rice, part 2"); assertNull("only the host is told how many", soon.asked); assertTrue(plan.mine); assertEquals(1, plan.asked)
        assertEquals(emptyList<LiveDate>(), LiveDateLogic.parse("[]")); assertNull(LiveDateLogic.parse("")); assertNull(LiveDateLogic.parse("<html>"))
    }

    @Test
    fun orbitAlsoSaysSoWhileItIsOpen() {
        val c = rule.activity; val d = date("Lulu.Sings", "Harmonies", at("2026-12-29T20:00:00Z"), reminded = true)
        LiveReminded.keep(c, listOf(d, date("circuit.ada", "Radio", d.at)), now)
        assertFalse("hours before is another live", LiveReminded.due(c, "lulu.sings", now)); assertTrue(LiveReminded.due(c, "lulu.sings", d.at - 60_000)); assertFalse("never asked", LiveReminded.due(c, "circuit.ada", d.at))
        LiveReminded.keep(c, listOf(d.copy(at = d.at + 3_600_000)), now); assertFalse("the host moved it", LiveReminded.due(c, "lulu.sings", d.at - 60_000))
        LiveReminded.keep(c, emptyList(), now); assertFalse("no longer planned", LiveReminded.due(c, "lulu.sings", d.at + 7_200_000))
        LiveReminded.keep(c, listOf(d), now); LiveReminded.keep(c, emptyList(), d.at + 1); assertTrue("it started, and the list no longer has it", LiveReminded.due(c, "lulu.sings", d.at + 1)); LiveReminded.told(c, "lulu.sings"); assertFalse("once", LiveReminded.due(c, "lulu.sings", d.at + 1))
    }

    @Test
    fun aHostsAlertAboutTheirOwnPlan() {
        val me = "11111111-1111-1111-1111-111111111111"; val a = Alert.of { mapOf("kind" to "plan", "to" to me, "actor" to "ama.k")[it] }!!
        assertEquals(AlertKind.Plan, a.kind); assertEquals("Your live starts soon", Alerts.headline(a)); assertEquals(a, Alert.of { a.toMap()[it] })
    }

    @Test
    fun startingSoonUnderTheLives() {
        val acted = ArrayList<String>(); val opened = ArrayList<String>()
        val soon = listOf(date("ama.k", "Rice from start to finish", at("2026-12-29T20:00:00Z"), mine = true, asked = 2), date("lulu.sings", "Harmonies, sing with me", at("2026-12-29T20:30:00Z")), date("circuit.ada", "Fixing a radio, live", at("2026-12-30T18:30:00Z"), reminded = true))
        open { LiveListPage(emptyList(), false, false, true, true, {}, {}, {}, {}, {}, soon, false, { opened += it.host }, { acted += it.host }, now) }
        rule.onNodeWithText("Nobody is live right now. This is coming up.").assertExists(); rule.onNodeWithText("lulu.sings, Today, 20:30").assertExists(); rule.onNodeWithText("2 people want to be told").assertExists()
        picture("list")
        rule.onNodeWithText("Remind me").performClick(); rule.onNodeWithText("Reminder on").performClick(); rule.onNodeWithText("Cancel").performClick(); assertEquals(listOf("lulu.sings", "circuit.ada", "ama.k"), acted)
        rule.onNodeWithText("Harmonies, sing with me").performClick(); assertEquals(listOf("lulu.sings"), opened)
        rule.onNodeWithText("Gaming").performClick(); rule.waitForIdle(); assertEquals("the kinds filter these too", 0, rule.onAllNodesWithText("Starting soon").fetchSemanticsNodes().size)
    }

    @Test
    fun planningOne() {
        var set: Long? = null; var title = ""
        open { var t by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }; LiveDateSheet(null, t, false, { t = it; title = it }, { set = it }, {}, {}, now) }
        rule.onNodeWithText("Add a title first").performScrollTo().performClick(); assertNull("not without a title", set)
        rule.onNodeWithText("What is it about?").performScrollTo(); rule.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextReplacement("Harmonies"); assertEquals("Harmonies", title)
        picture("sheet")
        rule.onNodeWithText("Tomorrow, 18:00").performScrollTo().performClick(); rule.onNodeWithText("Schedule for Tomorrow, 18:00").performScrollTo().performClick(); assertEquals(at("2026-12-30T18:00:00Z"), set)
        rule.onNodeWithText("Thu 31").performScrollTo().performClick(); rule.onNodeWithText("17:30").performScrollTo().performClick(); rule.waitForIdle(); picture("sheet-other")
        rule.onNodeWithText("Schedule for Thursday, 17:30").performScrollTo().performClick(); assertEquals(at("2026-12-31T17:30:00Z"), set)
    }

    @Test
    fun changingOne() {
        var dropped = false
        open { LiveDateSheet(date("ama.k", "Rice", at("2026-12-29T20:00:00Z"), mine = true, asked = 2), "Rice", false, {}, {}, { dropped = true }, {}, now) }
        rule.onNodeWithText("Planned for Today, 20:00. 2 people want to be told.").assertExists(); rule.onNodeWithText("Save").assertExists(); picture("sheet-change"); rule.onNodeWithText("Tomorrow, 18:00").performScrollTo().performClick(); rule.onNodeWithText("Change to Tomorrow, 18:00").assertExists()
        rule.onNodeWithText("Cancel this schedule").performScrollTo().performClick(); assertTrue(dropped)
    }

    /** One plan each, so saving without knowing about the one there is would replace it unseen. */
    @Test
    fun withoutAConnectionThereIsNothingToSave() {
        rule.activity.getSharedPreferences("orbit", Context.MODE_PRIVATE).edit().putString("auth_uid", "me").putString("auth_access", "x").commit()
        open { val scope = androidx.compose.runtime.rememberCoroutineScope(); val dates = androidx.compose.runtime.remember { LiveDates(rule.activity, scope) }; LivePlanner(dates, LiveStudioDraft(title = "Rice"), {}, {}) }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Couldn't load your plan").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(0, rule.onAllNodesWithText("Another time").fetchSemanticsNodes().size)
    }
}
