package com.devbangs.orbit

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Finding a live by what it is about or who hosts it. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h774dp-port-xhdpi")
class LiveSearchTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private fun live(host: String, title: String, topic: String, watching: Int) =
        LiveLogic.parseStream(JSONObject().put("id", host).put("host_id", "h-$host").put("host_handle", host).put("title", title).put("topic", topic).put("room_name", "r").put("status", "live").put("viewer_count", watching))

    @Test
    fun wordsAreMatchedInAnyOrderAndPlace() {
        assertTrue(LiveLogic.matches("rice start", "Rice from start to finish", "ama.k", "IRL")); assertTrue(LiveLogic.matches("AMA rice", "Rice from start to finish", "ama.k", "IRL")); assertTrue("the kind counts too", LiveLogic.matches("gaming", "Road to the final", "tunde", "Gaming"))
        assertFalse(LiveLogic.matches("rice beans", "Rice from start to finish", "ama.k", "IRL")); assertTrue(LiveLogic.matches("", "anything", "a", "b"))
    }

    @Test
    fun whatIsTypedCantChangeTheQuestion() {
        assertEquals("rice", LiveLogic.searchWords("  rice*%,)(  ")); assertEquals("a b", LiveLogic.searchWords("a   b")); assertEquals("xstatus.eq.ended", LiveLogic.searchWords("x),(status.eq.ended")); assertEquals(40, LiveLogic.searchWords("a".repeat(90)).length)
        assertEquals("names and other alphabets stay", "Zoë's رز", LiveLogic.searchWords("Zoë's رز"))
    }

    @Test
    fun searchingTheList() {
        Net.pretend(false); var typed by mutableStateOf<String?>(null); var opened = ""
        val lives = listOf(live("mamaj.pots", "Jollof from start to finish", "IRL", 128), live("zed.keys", "Beat making, send me a sound", "Music", 64)); val soon = listOf(LiveDate("d", "h", "lulu.sings", "Harmonies, sing with me", "Music", "public", System.currentTimeMillis() + 90_000_000))
        rule.setContent { Themed(true) { LiveText { Box(Modifier.fillMaxSize().background(OrbitVoid)) { LiveListPage(lives, false, false, true, true, {}, {}, { opened = it.hostHandle }, {}, {}, soon, typed = typed, onTyped = { typed = it }) } } } }
        rule.onNodeWithText("2 live now").assertExists(); rule.onNodeWithContentDescription("Search lives").performClick(); rule.waitForIdle(); assertEquals("", typed); assertEquals("nothing typed shows everything", 1, rule.onAllNodesWithText("Jollof from start to finish").fetchSemanticsNodes().size)
        rule.onNode(hasSetTextAction()).performTextReplacement("beat"); rule.waitForIdle(); assertEquals(0, rule.onAllNodesWithText("Jollof from start to finish").fetchSemanticsNodes().size)
        File("build/screens").apply { mkdirs() }.resolve("search-list.png").outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
        rule.onNodeWithText("Beat making, send me a sound").performClick(); assertEquals("zed.keys", opened)
        rule.onNode(hasSetTextAction()).performTextReplacement("sing"); rule.waitForIdle(); rule.onNodeWithText("No live like that right now. This is coming up.").assertExists(); rule.onNodeWithText("Harmonies, sing with me").assertExists()
        rule.onNode(hasSetTextAction()).performTextReplacement("football"); rule.waitForIdle(); rule.onNodeWithText("No live like that").assertExists()
        rule.onNodeWithContentDescription("Stop searching").performClick(); rule.waitForIdle(); assertEquals(null, typed); rule.onNodeWithText("2 live now").assertExists()
    }
}
