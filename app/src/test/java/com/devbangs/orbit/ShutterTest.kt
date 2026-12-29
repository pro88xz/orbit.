package com.devbangs.orbit

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Where Signal is and isn't: the camera's button before filming, and the plus beside a host. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h774dp-port-xhdpi")
class ShutterTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    @Test
    fun aVideoWaitsWithTheSameButtonAsAPhoto() {
        rule.setContent {
            Themed(true) {
                Column {
                    Box(Modifier.testTag("video").background(OrbitVoid)) { ShutterRing(isPhoto = false, recording = false, progress = 0f) {} }
                    Box(Modifier.testTag("photo").background(OrbitVoid)) { ShutterRing(isPhoto = true, recording = false, progress = 0f) {} }
                    Box(Modifier.testTag("filming").background(OrbitVoid)) { ShutterRing(isPhoto = false, recording = true, progress = 0.4f) {} }
                }
            }
        }
        rule.waitForIdle()
        fun drawn(tag: String) = rule.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
        assertTrue("before filming they look the same", drawn("video").sameAs(drawn("photo")))
        assertFalse("filming shows how much is used", drawn("filming").sameAs(drawn("photo")))
    }

    @Test
    fun thePlusBesideAHostGoesWhenYouFollow() {
        var following by mutableStateOf(false)
        val stream = LiveLogic.parseStream(JSONObject().put("id", "s").put("host_id", "h").put("host_handle", "mamaj.pots").put("room_name", "r").put("viewer_count", 130))
        rule.setContent { Themed(true) { LiveTopBar(stream, 130, "", LiveQuality.entries.first(), false, following, false, 12, { following = true }, {}, {}, {}) } }
        rule.onNodeWithContentDescription("Follow").performClick(); rule.waitForIdle()
        rule.onNodeWithContentDescription("Follow").assertDoesNotExist(); rule.onNodeWithContentDescription("Following").assertDoesNotExist(); assertEquals(true, following)
    }

    /** On the most common width, following somebody changes one word and nothing else. */
    @Test
    fun followOnAProfileSaysWhatItIsAndTheBarStaysPut() {
        var label by mutableStateOf("Follow")
        rule.setContent { Themed(true) { Box(Modifier.background(OrbitVoid).padding(OrbitSpace.gutter)) { ProfileDock(DockSide(Ph.ChatCircleBold, "Message") {}, DockSide(Ph.ShareNetworkBold, "Share") {}, DockFollow(label, label != "Follow") { label = "Following" }) } } }
        fun words() = listOf("Message", "Share").map { rule.onAllNodesWithText(it).fetchSemanticsNodes().size }
        assertEquals(listOf(1, 1), words()); save("follow")
        rule.onNodeWithText("Follow").performClick(); rule.waitForIdle(); rule.onNodeWithText("Following").assertExists(); assertEquals(listOf(1, 1), words()); save("following")
        rule.runOnUiThread { label = "Requested" }; rule.waitForIdle(); assertEquals(listOf(1, 1), words())
    }

    private fun save(name: String) = java.io.File("build/screens").apply { mkdirs() }.resolve("dock-$name.png").outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
}
