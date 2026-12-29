package com.devbangs.orbit

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Draws every watching screen of the LIVE viewer prototype, to put next to it, and uses them. The pictures go to app/build/screens. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h774dp-port-xhdpi")
class LiveWatchScreensTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private var closed = 0
    private val doors = LiveDoors({ _, _ -> }, {}, { closed++ }, {}, {}, {})

    private fun open(content: @Composable () -> Unit) {
        Net.pretend(false)
        rule.setContent { Themed(true) { Box(Modifier.fillMaxSize().background(OrbitVoid)) { content() } } }
        rule.waitForIdle()
    }

    private fun picture(name: String) {
        rule.waitForIdle()
        val folder = File(if (File("src/main").isDirectory) "build/screens" else "app/build/screens").apply { mkdirs() }
        File(folder, "watch-$name.png").outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun live(host: Boolean = false, change: LiveRoom.() -> Unit = {}): LiveRoom {
        rule.activity.getSharedPreferences("orbit", Context.MODE_PRIVATE).edit().putString("auth_email", "a@b.c").putString("auth_uid", "me").putString("auth_access", "x").putString("handle", "ama.k").commit()
        val stream = LiveLogic.parseStream(org.json.JSONObject().put("id", "s").put("host_id", if (host) "me" else "host").put("host_handle", if (host) "ama.k" else "mamaj.pots").put("room_name", "r").put("viewer_count", 130))
        return LiveRoom(rule.activity, CoroutineScope(Dispatchers.Main), stream, host, LiveStudioDraft()).apply(change)
    }

    @Test
    fun theFourQuietButtons() {
        var pressed: LiveNudge? = null
        open { Column(Modifier.fillMaxSize(), verticalArrangement = androidx.compose.foundation.layout.Arrangement.Bottom) { LiveNudgeRow(setOf(LiveNudge.Slower), { pressed = it }); LiveCommandDock(false, false, true, true, false, listening = true, reacting = true, pendingGuests = 0, waitingAsks = 0, asksLabel = "Ask", held = 2, ask = LiveTool.entries.first { it != LiveTool.Requests }, guests = true, onFlip = {}, onMic = {}, onCamera = {}, onTorch = {}, onReact = {}, onView = {}, onTools = {}, onStage = {}, onAsk = {}, onSafety = {}, onMore = {}) } }
        rule.onNodeWithText("Say it again").performClick(); assertEquals(LiveNudge.Again, pressed)
        listOf("Ask", "React", "View", "Safety", "Stage", "More").forEach { rule.onNodeWithText(it).assertExists() }
        picture("react")
    }

    @Test
    fun watchYourWay() {
        var way: LiveWatchMode? = null; var chosen = LiveChoices(); var sound = true; var floated = false
        open { LiveViewSheet(LiveWatchMode.Full, chosen, sound, canFloat = true, metered = true, { way = it }, { floated = true }, { chosen = it }, { sound = it }, {}) }
        picture("view")
        rule.onNodeWithText("Listen").performClick(); assertEquals(LiveWatchMode.Listen, way); rule.onNodeWithText("Small window").performClick(); assertTrue(floated)
        rule.onNodeWithText("Sound").performScrollTo().performClick(); assertFalse(sound)
        rule.onNodeWithText("Light").performScrollTo().performClick(); assertEquals(LiveData.Light, chosen.data)
        rule.onNodeWithText("Best picture for your signal, up to 840 MB an hour on mobile data").assertExists()
        rule.onNodeWithText("Friends").performScrollTo().performClick(); assertEquals(LiveFrom.Friends, chosen.from); rule.onNodeWithText("Large").performScrollTo().performClick(); assertEquals(LiveTextSize.Large, chosen.size)
        picture("view-more")
    }

    @Test
    fun aPhoneWithoutASmallWindowIsntOfferedOne() {
        open { LiveViewSheet(LiveWatchMode.Listen, LiveChoices(), true, canFloat = false, metered = false, {}, {}, {}, {}, {}) }
        assertEquals(0, rule.onAllNodesWithText("Small window").fetchSemanticsNodes().size); assertEquals(0, rule.onAllNodesWithText("Small window when I leave Orbit").fetchSemanticsNodes().size)
        picture("view-listen")
    }

    @Test
    fun listening() {
        var back = false
        open { Box(Modifier.fillMaxSize().padding(top = 110.dp, bottom = 300.dp), contentAlignment = Alignment.Center) { LiveListenPage("mamaj.pots", true, 364.dp, { back = true }) } }
        picture("listen"); rule.onNodeWithText("Show the picture").performClick(); assertTrue(back)
    }

    @Test
    fun whatTheHostIsTold() {
        var heard: LiveNudge? = null; val all = mapOf(LiveNudge.Again to 5, LiveNudge.Slower to 0, LiveNudge.Closer to 8, LiveNudge.Loving to 21)
        open { Column(Modifier.padding(12.dp)) { LiveToldBar(all, { heard = it }, {}) }; LiveToldSheet(all, { heard = it }, {}) }
        rule.onNodeWithText("5 people want you to say it again").assertExists(); rule.onNodeWithText("1\u20132").assertExists()
        picture("told"); rule.onNodeWithText("I heard: say it again").performClick(); assertEquals(LiveNudge.Again, heard)
    }

    @Test
    fun nothingToTellTakesNoRoom() { open { LiveToldBar(emptyMap(), {}, {}) }; assertEquals(0, rule.onAllNodesWithText("OK").fetchSemanticsNodes().size) }

    // The room itself.

    @Test
    fun askingForThePictureBackChangesTheChoiceToo() {
        val room = live { choose(choices.copy(data = LiveData.SoundOnly)) }
        assertEquals(LiveWatchMode.Listen, room.mode)
        room.show(LiveWatchMode.Full); assertEquals(LiveWatchMode.Full, room.mode); assertEquals("or the next live would hide it again", LiveData.Auto, LiveChoices.read(rule.activity).data)
        room.show(LiveWatchMode.Clean); assertEquals(LiveWatchMode.Clean, room.mode); room.show(LiveWatchMode.Listen); assertFalse("no clean page with nothing on it", room.ui.cleanView)
        room.choose(LiveChoices(LiveData.Light, LiveFrom.Friends, LiveTextSize.Large, leaveSmall = true)); assertEquals("kept for the next live", room.choices, LiveChoices.read(rule.activity)); assertEquals(LiveWatchMode.Full, room.mode)
    }

    @Test
    fun choosingAPictureWhileListeningBringsItBack() {
        val room = live { show(LiveWatchMode.Listen); panel = LivePanel.View }
        open { room.WatchPanels(doors) }
        rule.onNodeWithText("Auto").performScrollTo().performClick(); rule.waitForIdle()
        assertEquals("Auto was the choice all along", LiveWatchMode.Full, room.mode); assertEquals(LivePanel.None, room.panel)
        rule.runOnUiThread { room.show(LiveWatchMode.Listen); room.panel = LivePanel.View }; rule.waitForIdle()
        rule.onNodeWithText("Light").performScrollTo().performClick(); rule.waitForIdle()
        assertEquals(LiveWatchMode.Full, room.mode); assertEquals(LiveData.Light, LiveChoices.read(rule.activity).data)
    }

    @Test
    fun theHostsAnswerReachesWhoeverAsked() {
        val room = live()
        fun news(heard: String?, at: String, mine: Set<LiveNudge> = emptySet()) = LiveFeed(doc = LiveDoc(room.stream.copy(heard = LiveNudge.parse(heard), heardAt = at), null, emptyList(), emptyList()), me = LiveMe(nudged = mine))
        room.watchNews(news("again", "t0", setOf(LiveNudge.Slower)))
        assertEquals("pressed before Orbit was opened again", setOf(LiveNudge.Slower), room.nudged)
        room.watchNews(news("again", "t0")); assertEquals("an old answer isn't news", setOf(LiveNudge.Slower), room.nudged)
        room.watchNews(news("closer", "t1")); assertEquals("about something else", setOf(LiveNudge.Slower), room.nudged)
        room.watchNews(news("slower", "t2")); assertEquals(emptySet<LiveNudge>(), room.nudged)
        room.pressedAt = mapOf(LiveNudge.Loving to System.currentTimeMillis() - LiveWatchLogic.NUDGE_MS - 1); room.look(); assertEquals("two minutes are over", emptySet<LiveNudge>(), room.nudged)
    }

    @Test
    fun leavingWithAQuestionInLineIsAskedOnce() {
        val room = live { feed = LiveFeed(me = LiveMe(asks = listOf(LiveMyAsk("q", "Can I use brown rice?", "waiting")))) }
        open { room.WatchPanels(doors) }
        rule.runOnUiThread { room.leave(doors) }; rule.waitForIdle(); assertEquals(LivePanel.Going, room.panel); assertEquals(0, closed)
        rule.onNodeWithText("Your question, \u201cCan I use brown rice?\u201d, hasn't been answered yet.").assertExists(); picture("leave")
        rule.onNodeWithText("Leave").performClick(); rule.waitForIdle(); assertEquals(1, closed)
        val free = live(); free.leave(doors); assertEquals("nothing waiting, nothing asked", 2, closed)
    }

    @Test
    fun listeningGoesOnBehindALockedScreenAndCanBeStopped() {
        val room = live(); var float: LiveFloat? = null
        open { room.YourWay(true, emptySet(), emptySet(), { float = it }, doors) }
        assertEquals("a small window can be opened", false, float?.auto); assertNull(shadowOf(rule.activity.application).nextStartedService)
        rule.runOnUiThread { room.show(LiveWatchMode.Listen) }; rule.waitForIdle()
        assertEquals("mamaj.pots", shadowOf(rule.activity.application).nextStartedService.getStringExtra("listen")); assertTrue(room.engine.soundOnly); assertNull("there is no picture to float", float)
        // Stop, on the notice.
        val service = org.robolectric.Robolectric.buildService(LiveService::class.java, android.content.Intent("com.devbangs.orbit.STOP_LISTENING")).create(); service.startCommand(0, 1)
        rule.waitForIdle(); assertEquals(1, closed)
    }

    @Test
    fun leavingOrbitSilencesTheLiveAndThenLetsItGo() {
        val room = live(); rule.mainClock.autoAdvance = true
        open { room.YourWay(true, emptySet(), emptySet(), {}, doors) }
        rule.runOnUiThread { room.onScreen = false }; rule.mainClock.advanceTimeBy(5_000); rule.waitForIdle(); assertFalse("a look at another app doesn't cost the connection", room.away)
        rule.mainClock.advanceTimeBy(LiveWatchLogic.AWAY_MS); rule.waitForIdle(); org.robolectric.shadows.ShadowLooper.idleMainLooper(LiveWatchLogic.AWAY_MS, java.util.concurrent.TimeUnit.MILLISECONDS); rule.waitForIdle()
        assertTrue(room.away)
        rule.runOnUiThread { room.onScreen = true }; rule.waitForIdle(); assertFalse("and back", room.away)
    }
}
