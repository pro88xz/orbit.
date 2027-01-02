package com.devbangs.orbit

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Watching a live with friends. live.json holds real answers from the real server, and the pictures go to app/build/screens. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h774dp-port-xhdpi")
class LiveTogetherTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val seen = JSONObject(File("src/test/resources/live.json").readText())
    private fun note(id: String, who: String, body: String) = LiveMessage(id, "s", "u-$who", who, "viewer", body, "")
    private val lulu = LivePerson("u-lulu", "lulu.sings")

    private fun open(content: @Composable () -> Unit) {
        Net.pretend(false)
        rule.setContent { Themed(true) { LiveText { Box(Modifier.fillMaxSize().background(OrbitVoid)) { content() } } } }
        rule.waitForIdle()
    }

    private fun picture(name: String) = File("build/screens").apply { mkdirs() }.resolve("friends-$name.png").outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }

    @Test
    fun aRealAnswerHasFriendsOnlyForWhoeverOpenedIt() {
        val mine = LiveFeedLogic.parseAnswer(seen.getJSONObject("friends").toString()); assertEquals(listOf("fay"), mine.friends!!.here.map { it.handle }); assertEquals(listOf("You came!"), mine.friends.notes.map { it.body })
        val other = LiveFeedLogic.parseAnswer(seen.getJSONObject("without").toString()); assertNull(other.friends)
        val feed = LiveFeedLogic.caughtUp(LiveFeed(), mine); assertEquals(1, feed.friends!!.notes.size); assertNull("closed on the server is closed here", LiveFeedLogic.caughtUp(feed, mine.copy(friends = null)).friends)
        assertTrue("and never mixed into everyone's chat", feed.messages.none { it.body == "You came!" })
    }

    @Test
    fun whatIsNewAndWhatWasSentTwice() {
        val f = LiveFriends(listOf(lulu), listOf(note("a", "lulu", "Hi"), note("b", "me", "Hello")))
        assertEquals("my own words aren't news", 1, LiveTogetherLogic.news(f, "u-me", emptySet())); assertEquals(0, LiveTogetherLogic.news(f, "u-me", setOf("a"))); assertEquals(0, LiveTogetherLogic.news(null, "u-me", emptySet()))
        assertEquals(3, LiveTogetherLogic.with(f, note("c", "me", "Yes"))!!.notes.size); assertEquals(2, LiveTogetherLogic.with(f, note("b", "me", "Hello"))!!.notes.size); assertNull("nothing opens it by accident", LiveTogetherLogic.with(null, note("c", "me", "x")))
    }

    @Test
    fun nobodyIsShownBeforeTheyTurnItOn() {
        var on: Boolean? = null
        open { LiveTogetherSheet(null, false, false, { on = it }, {}, {}) }
        rule.onNodeWithText("Until then nobody sees that you're watching").assertExists(); assertEquals(0, rule.onAllNodesWithText("Chat with friends only").fetchSemanticsNodes().size); picture("off")
        rule.onNodeWithText("Show me to friends here").performClick(); assertEquals(true, on)
    }

    @Test
    fun friendsHereAndTheChatWithThem() {
        var only: Boolean? = null
        open { LiveTogetherSheet(LiveFriends(listOf(lulu, LivePerson("u-b", "aunty.bee"))), false, false, {}, { only = it }, {}) }
        picture("on"); assertEquals(2, rule.onAllNodesWithText("Watching now", useUnmergedTree = true).fetchSemanticsNodes().size); rule.onNodeWithText("Chat with friends only").performClick(); assertEquals(true, only)
    }

    @Test
    fun withNobodyThereYet() { open { LiveTogetherSheet(LiveFriends(), false, false, {}, {}, {}) }; rule.onNodeWithText("No friends here yet. They show up once they turn this on in this live.").assertExists(); assertEquals(0, rule.onAllNodesWithText("Chat with friends only").fetchSemanticsNodes().size) }

    /** Words for friends must never end up in the box that goes to everybody. */
    @Test
    fun theTwoChatsNeverShareABox() {
        rule.activity.getSharedPreferences("orbit", Context.MODE_PRIVATE).edit().putString("auth_uid", "u-me").putString("auth_access", "x").commit()
        val stream = LiveLogic.parseStream(JSONObject().put("id", "s").put("host_id", "h").put("host_handle", "mamaj.pots").put("room_name", "r").put("status", "live"))
        val room = LiveRoom(rule.activity, CoroutineScope(Dispatchers.Main), stream, false, LiveStudioDraft())
        room.friendsOnly = true; room.friendDraft = "only for you"; assertEquals("", room.draft)
        room.friendsOnly = false; assertEquals("closing it leaves everyone's box empty", "", room.draft); assertEquals("only for you", room.friendDraft)
        room.draft = "hello all"; room.friendsOnly = true; room.sayToFriends(); assertEquals("and sending to friends doesn't touch it", "hello all", room.draft); assertEquals("", room.friendDraft)
    }

    @Test
    fun whatAFriendWroteCanBeReportedButNotModerated() {
        var reported = false
        open { LivePersonSheet(note("a", "lulu.sings", "Something bad"), mine = false, power = LivePower.None, canAct = false, isMod = false, mutedUntil = null, now = 0, onPin = {}, onTakeDown = {}, onMute = {}, onUnmute = {}, onRemove = {}, onModerator = {}, onProfile = {}, onReport = { reported = true }, onBlock = {}, onClose = {}, about = LiveAbout.Friend) }
        assertEquals(0, rule.onAllNodesWithText("Take down comment").fetchSemanticsNodes().size); rule.onNodeWithText("Report comment").performClick(); assertTrue(reported)
    }

    @Test
    fun theButtonSaysWhenFriendsWrote() {
        var opened = false
        open { Column { LiveCommandDock(false, false, true, true, false, listening = true, reacting = false, pendingGuests = 0, waitingAsks = 0, asksLabel = "Ask", held = null, ask = LiveTool.entries.first { it != LiveTool.Requests }, guests = true, onFlip = {}, onMic = {}, onCamera = {}, onTorch = {}, onReact = {}, onView = {}, onTools = {}, onStage = {}, onAsk = {}, onSafety = {}, onMore = {}, friends = LiveDockFriends(false, 3) { opened = true }) } }
        listOf("Ask", "React", "View", "Friends", "Stage", "More", "3").forEach { rule.onNodeWithText(it).assertExists() }; picture("dock"); rule.onNodeWithText("Friends").performClick(); assertFalse(!opened)
    }
}
