package com.devbangs.orbit

import android.Manifest
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Draws every stage screen of the LIVE prototypes, to put next to them. The pictures go to app/build/screens. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h774dp-port-xhdpi")
class LiveStageScreensTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun guest(name: String, status: LiveGuestStatus, about: String = "") = LiveGuest("seat-$name", "s", name, name, "", status, "", "", about)
    private val names = listOf("orbit.me", "zed.keys", "spice.route", "lulu.sings", "kofi.kicks")
    private fun seats(n: Int) = names.take(n).mapIndexed { i, h -> LiveSeat(h, h, i == 0, i == 3, i == 2, i == 1) }

    private var closed = 0
    private val doors = LiveDoors({ _, _ -> }, {}, { closed++ }, {}, {}, {})

    private fun open(content: @Composable () -> Unit) {
        Net.pretend(false)
        rule.setContent { Themed(true) { Box(Modifier.fillMaxSize().background(OrbitVoid)) { content() } } }
        rule.waitForIdle()
    }

    private fun picture(name: String) {
        rule.waitForIdle()
        val b = rule.onRoot().captureToImage().asAndroidBitmap()
        val folder = File(if (File("src/main").isDirectory) "build/screens" else "app/build/screens").apply { mkdirs() }
        File(folder, "stage-$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun live(role: LiveRole = LiveRole.Viewer, layout: LiveLayout = LiveLayout.Spotlight, change: LiveRoom.() -> Unit = {}): LiveRoom {
        rule.activity.getSharedPreferences("orbit", Context.MODE_PRIVATE).edit().putString("auth_email", "a@b.c").putString("auth_uid", "me").putString("auth_access", "x").putString("handle", "ama.k").commit()
        val host = role == LiveRole.Host
        val stream = LiveLogic.parseStream(org.json.JSONObject().put("id", "s").put("host_id", if (host) "me" else "host").put("host_handle", if (host) "ama.k" else "mamaj.pots").put("room_name", "r").put("viewer_count", 130).put("layout", layout.wire))
        return LiveRoom(rule.activity, CoroutineScope(Dispatchers.Main), stream, host, LiveStudioDraft()).apply { ui = ui.copy(role = role); change() }
    }

    @Test fun spotlight() = stage(LiveLayout.Spotlight)
    @Test fun grid() = stage(LiveLayout.Grid)
    @Test fun sideBySide() = stage(LiveLayout.Side)
    @Test fun full() = stage(LiveLayout.Full)

    /** Two to five people, each time on the same screen, the way a stage fills up. */
    private fun stage(layout: LiveLayout) {
        // Any picture is as good as a camera for seeing who stands where.
        val tints = listOf(0.30f, 0.12f, 0.18f, 0.08f, 0.24f)
        val people = mutableStateOf(seats(2)); var made = 0
        open {
            LiveStage(people.value, layout) { seat, face ->
                remember { made++ }
                Box(Modifier.fillMaxSize().testTag(seat.handle).background(OrbitBone.copy(alpha = tints[names.indexOf(seat.handle)])), contentAlignment = if (face.low) Alignment.TopCenter else Alignment.Center) { LiveVoiceOnly(seat.handle, seat.speaking, face.size, if (face.low) Modifier.padding(top = OrbitSpace.xl) else Modifier) }
            }
        }
        val whole = rule.onRoot().fetchSemanticsNode().size
        for (n in 2..5) {
            rule.runOnUiThread { people.value = seats(n) }; rule.waitForIdle()
            val drawn = if (layout == LiveLayout.Full) 1 else n
            for ((i, spot) in LiveStageLogic.places(layout, n).withIndex()) {
                val at = rule.onNodeWithTag(names[i]).fetchSemanticsNode().boundsInRoot
                assertEquals("$layout $n ${names[i]}", spot.left * whole.width, at.left, 8f); assertEquals(spot.right * whole.width, at.right, 8f)
                assertEquals(spot.top * whole.height, at.top, 8f); assertEquals(spot.bottom * whole.height, at.bottom, 8f)
            }
            assertEquals("a picture that was there stays the same one", drawn, made)
            picture("${layout.wire}-$n")
            if (drawn > 2) rule.onNodeWithContentDescription("spice.route, on stage, muted").assertExists()
        }
    }

    @Test
    fun whatTheHostSees() {
        var set = ""; var picked: LiveLayout? = null; var invited = ""
        open {
            LiveStageSheet(
                LiveLayout.Spotlight, true, listOf(guest("zed.keys", LiveGuestStatus.Requested, "The bass line from yesterday"), guest("spice.route", LiveGuestStatus.Requested), guest("aunty.bee", LiveGuestStatus.Approved)), setOf("aunty.bee"), setOf("aunty.bee", "zed.keys", "spice.route"),
                listOf(LiveInvitee("1", "lulu.sings", true, false), LiveInvitee("2", "kofi.kicks", false, false), LiveInvitee("3", "river.jo", true, true)), false, emptySet(),
                { picked = it }, {}, { g, s -> set += "${g.userHandle}:$s " }, { invited = it.handle }, {}, {}, {}
            )
        }
        picture("host")
        rule.onNodeWithText("1 of 4 guests").assertExists()
        rule.onAllNodesWithText("Let in")[0].performClick(); rule.onAllNodesWithText("No")[1].performClick(); rule.onNodeWithText("Remove").performScrollTo().performClick()
        assertEquals("zed.keys:Approved spice.route:Declined aunty.bee:Removed ", set)
        rule.onNodeWithText("Side by side").performScrollTo().performClick(); assertEquals(LiveLayout.Side, picked)
        assertEquals("nobody is asked twice after a no", 2, rule.onAllNodesWithText("Invite").fetchSemanticsNodes().size - 1)
        rule.onAllNodesWithText("Invite")[1].performScrollTo().performClick(); assertEquals("lulu.sings", invited)
    }

    @Test
    fun aFullStage() {
        open {
            LiveStageSheet(
                LiveLayout.Grid, true, listOf(guest("zed.keys", LiveGuestStatus.Requested)) + listOf("a", "b", "c").map { guest(it, LiveGuestStatus.Approved) } + guest("d", LiveGuestStatus.Invited), setOf("a"), setOf("a", "b", "zed.keys"),
                listOf(LiveInvitee("1", "lulu.sings", true, false)), false, emptySet(), {}, {}, { _, _ -> }, {}, {}, {}, {}
            )
        }
        rule.onNodeWithText("Let in").assertIsNotEnabled(); rule.onNodeWithText("No").assertIsEnabled()
        rule.onNodeWithText("The stage is full. Take someone off it first.").assertExists()
        rule.onNodeWithText("Getting ready").assertExists(); rule.onNodeWithText("Not here right now").assertExists(); rule.onNodeWithText("Invited, not here right now").assertExists()
        picture("host-full")
    }

    @Test
    fun guestsTurnedOff() {
        var on: Boolean? = null
        open { LiveStageSheet(LiveLayout.Spotlight, false, emptyList(), emptySet(), emptySet(), null, false, emptySet(), {}, { on = it }, { _, _ -> }, {}, {}, {}, {}) }
        assertEquals("nothing to invite with while it is off", 0, rule.onAllNodesWithText("Invite").fetchSemanticsNodes().size)
        rule.onNodeWithText("Guests on stage").performClick(); assertEquals(true, on)
        picture("host-off")
    }

    @Test
    fun noSignalIsNotTheSameAsNobody() {
        open { LiveStageSheet(LiveLayout.Spotlight, true, emptyList(), emptySet(), emptySet(), null, true, emptySet(), {}, {}, { _, _ -> }, {}, {}, {}, {}) }
        rule.onNodeWithText("Couldn't check who is watching.").assertExists(); rule.onNodeWithText("Try again").assertExists()
        assertEquals(0, rule.onAllNodesWithText("Friends who are watching, and people who comment, show up here.").fetchSemanticsNodes().size)
    }

    private fun check(invited: Boolean, camera: Boolean = true, mic: Boolean = true, canCamera: Boolean = true, canMic: Boolean = true, onGo: () -> Unit = {}) = open {
        LiveCheckSheet("mamaj.pots", 130, invited, "ama.k", camera, mic, canCamera, canMic, MutableStateFlow(0.7f), "", false, {}, {}, {}, {}, {}, onGo, {}, {}) { m -> Box(m.background(OrbitBone.copy(alpha = 0.3f))) }
    }

    @Test
    fun checkingYourselfBeforeAsking() {
        var went = false; check(false) { went = true }
        rule.onNodeWithText("Check how you look and sound first. Only you can see this.").assertExists()
        rule.onNodeWithText("Ask to join").assertIsEnabled().performClick(); assertTrue(went)
        picture("check")
    }

    @Test
    fun checkingYourselfAfterAnInvitation() {
        check(true, camera = false)
        rule.onNodeWithText("130 people will hear you.").assertExists(); rule.onNodeWithText("Camera off").assertExists(); rule.onNodeWithText("Not now").assertExists()
        picture("invited")
    }

    @Test
    fun withNeitherAllowedThereIsNoWayUp() {
        check(true, canCamera = false, canMic = false)
        rule.onAllNodesWithText("Go on stage")[1].assertIsNotEnabled(); rule.onNodeWithText("Allow camera").assertExists(); rule.onNodeWithText("Allow microphone").assertExists()
        picture("not-allowed")
    }

    @Test fun waiting() { open { LiveWaitingSheet("mamaj.pots", false, {}, {}) }; picture("waiting") }
    @Test fun next() { open { LiveYoureNextSheet("mamaj.pots", 130, true, true, false, {}, {}, {}) }; rule.onNodeWithText("mamaj.pots let you in. 130 people will see and hear you.").assertExists(); picture("next") }

    @Test
    fun onSomebodysStage() {
        var left = false
        open { Column(Modifier.padding(12.dp)) { LiveInvitedBar("mamaj.pots") {}; Box(Modifier.padding(top = 20.dp)) { LiveOnStageControls(true, true, {}, {}, { left = true }) }; Box(Modifier.padding(top = 20.dp)) { LiveOnStageControls(false, false, {}, {}, {}) } } }
        picture("controls"); rule.onAllNodesWithText("Leave stage")[0].performClick(); assertTrue(left)
    }

    // The room itself: what news from the server does to the screen.

    @Test
    fun anInvitationWaitsAndNeverOpensTheCamera() {
        val room = live(); open { Column { room.StageWords(Modifier) }; room.StagePanels(doors) {} }
        rule.runOnUiThread { room.seatNews(LiveGuestStatus.Invited) }; rule.waitForIdle()
        assertEquals("nothing opens by itself", LivePanel.None, room.panel)
        rule.onNodeWithText("mamaj.pots invited you on stage").assertExists()
        rule.onNodeWithText("Get ready").performClick(); rule.waitForIdle()
        assertEquals(LivePanel.Check, room.panel); assertEquals(LiveRole.Viewer, room.ui.role)
        rule.runOnUiThread { room.seatNews(LiveGuestStatus.Declined) }; rule.waitForIdle()
        assertEquals("taken back while looking", LivePanel.None, room.panel)
        assertEquals(0, rule.onAllNodesWithText("mamaj.pots invited you on stage").fetchSemanticsNodes().size)
    }

    @Test
    fun askingWaitingAndBeingNext() {
        val room = live(); open { Column { room.StageWords(Modifier) }; room.StagePanels(doors) {} }
        rule.runOnUiThread { room.seatNews(LiveGuestStatus.Requested) }; rule.waitForIdle()
        rule.onNodeWithText("You asked to join the stage").performClick(); rule.onNodeWithText("Cancel request").assertExists()
        rule.runOnUiThread { room.seatNews(LiveGuestStatus.Approved) }; rule.waitForIdle()
        assertEquals(LivePanel.Next, room.panel); assertEquals("not before they say so", LiveRole.Viewer, room.ui.role)
        rule.onNodeWithText("Join now").performClick(); rule.waitForIdle()
        assertEquals(LiveRole.Cohost, room.ui.role); assertEquals(LivePanel.None, room.panel)
        // An answer that was on its way before the yes doesn't put them off again. Being taken off does.
        rule.runOnUiThread { room.seatNews(LiveGuestStatus.Invited) }; assertEquals(LiveRole.Cohost, room.ui.role)
        rule.runOnUiThread { room.seatNews(LiveGuestStatus.Removed) }; assertEquals(LiveRole.Viewer, room.ui.role)
    }

    @Test
    fun theLookAtYourselfUsesTheCameraOnlyWhileItIsOpen() {
        shadowOf(rule.activity.application).grantPermissions(Manifest.permission.CAMERA)
        val room = live(); var asked = 0; room.panel = LivePanel.Check; rule.runOnUiThread { room.look() }
        open { room.StagePanels(doors) { asked++ } }
        assertEquals("the microphone isn't allowed yet, so Android asks", 1, asked)
        assertTrue(room.engine.state.value.previewActive)
        rule.onNodeWithText("Camera on").performClick(); rule.waitForIdle()
        assertEquals(false, room.engine.state.value.cameraOn); assertEquals(false, room.engine.state.value.previewActive)
        rule.runOnUiThread { room.engine.choose(camera = true) }; assertTrue(room.engine.state.value.previewActive)
        rule.runOnUiThread { room.panel = LivePanel.None }; rule.waitForIdle()
        assertEquals("closed with the panel", false, room.engine.state.value.previewActive); assertEquals("the choice stays", true, room.engine.state.value.cameraOn)
    }

    @Test
    fun leavingTheLiveFromTheStageIsAskedFirst() {
        val room = live(LiveRole.Cohost); var standing = false
        open { room.WayOff { standing = it }; room.StagePanels(doors) {} }
        assertTrue("no swiping away", standing)
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle()
        assertEquals(LivePanel.Leave, room.panel); rule.onNodeWithText("Stay").performClick(); rule.waitForIdle(); assertEquals(0, closed)
        rule.runOnUiThread { room.panel = LivePanel.Leave }; rule.waitForIdle(); rule.onNodeWithText("Leave").performClick(); rule.waitForIdle(); assertEquals(1, closed)
    }

    @Test
    fun onlyPeopleWhoReallyStandThereAreDrawn() {
        val room = live(LiveRole.Host) {
            ui = ui.copy(guests = listOf(guest("zed.keys", LiveGuestStatus.Approved), guest("lulu.sings", LiveGuestStatus.Approved), guest("spice.route", LiveGuestStatus.Requested)))
            engineState = engineState.copy(present = setOf("zed.keys", "lulu.sings", "spice.route"), stage = setOf("zed.keys"), silent = setOf("zed.keys"))
        }
        assertEquals(listOf("ama.k", "zed.keys"), room.seats.map { it.handle }); assertTrue(room.seats[1].micOff)
        assertEquals("nobody but them counts as watching less", 1, room.audience)
        assertEquals(listOf("spice.route"), room.askingNow.map { it.userHandle }); room.engineState = room.engineState.copy(present = emptySet()); assertTrue(room.askingNow.isEmpty())
    }
}
