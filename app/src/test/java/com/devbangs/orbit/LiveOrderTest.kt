package com.devbangs.orbit

import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Which live a swipe leads to, and why. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h774dp-port-xhdpi")
class LiveOrderTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private fun live(host: String, topic: String, watching: Int) =
        LiveLogic.parseStream(JSONObject().put("id", host).put("host_id", "h-$host").put("host_handle", host).put("topic", topic).put("room_name", "r").put("status", "live").put("viewer_count", watching))
    private val opened = live("start", "Music", 5)
    private val all = listOf(live("busy", "IRL", 900), live("Zed.Keys", "Tech", 3), live("sings", "music", 40), live("plays", "Gaming", 70), live("quiet", "General", 2))
    private fun order(t: LiveTaste, from: LiveStream = opened) = LiveOrder.next(all, t, from).map { it.hostHandle }

    @Test
    fun whoYouFollowThenWhatYouChoseThenWhatIsLikeThisOne() {
        assertEquals("nothing chosen", listOf("sings", "busy", "plays", "Zed.Keys", "quiet"), order(LiveTaste()))
        assertEquals(listOf("Zed.Keys", "plays", "sings", "busy", "quiet"), order(LiveTaste(setOf("zed.keys"), DiscoverChoices(mapOf("Gaming".topicId() to Level.More)))))
        assertEquals("less of it comes last", "sings", order(LiveTaste(choices = DiscoverChoices(mapOf("Music".topicId() to Level.Less)))).last())
        assertEquals("General is not a taste", "busy", order(LiveTaste(), live("start", "General", 1)).first())
    }

    @Test
    fun neverMeansNever() {
        val t = LiveTaste(setOf("sings"), DiscoverChoices(mapOf("Music".topicId() to Level.Never), creators = setOf("zed.keys")))
        assertEquals("also when you follow them", listOf("busy", "plays", "quiet"), order(t))
    }

    @Test
    fun everyoneIsToldWhy() {
        val t = LiveTaste(setOf("zed.keys"), DiscoverChoices(mapOf("Gaming".topicId() to Level.More)))
        assertEquals(listOf("900 people are watching", "You follow Zed.Keys", "More music, like the one you opened", "You asked for more Gaming", "Also live now"), all.map { LiveOrder.why(it, t, opened) })
    }

    @Test
    fun moreSaysWhyAndGoesOn() {
        var went = false; val t = LiveTaste(setOf("zed.keys"))
        rule.setContent { Themed(true) { LiveText { LiveAboutSheet(all[2], "5 minutes", {}, {}, {}, {}, {}, LiveUpNext(all[1], LiveOrder.why(all[1], t, opened)) { went = true }, LiveOrder.why(all[2], t, opened)) } } }
        rule.onNodeWithText("Why you're seeing this").assertExists(); rule.onNodeWithText("More music, like the one you opened").assertExists(); rule.onNodeWithText("You follow Zed.Keys. A swipe up does the same.").assertExists()
        java.io.File("build/screens").apply { mkdirs() }.resolve("next-more.png").outputStream().use { b -> rule.onRoot().captureToImage().asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, b) }
        rule.onNodeWithText("Next live: Zed.Keys").performClick(); assertEquals(true, went)
    }

    private fun String.topicId() = Topic.entries.first { it.label == this }.id
}
