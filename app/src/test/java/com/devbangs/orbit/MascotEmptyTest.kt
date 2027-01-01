package com.devbangs.orbit

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Empty Friends for a new account: M2, the words, and Find creators. The picture is in build/screens. */
@RunWith(RobolectricTestRunner::class)
class MascotEmptyTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val app: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun emptyFriendsShowsTheMascotAndFindCreatorsOpensDiscover() {
        app.getSharedPreferences("orbit", Context.MODE_PRIVATE).edit()
            .putString("auth_email", "a@b.c").putString("auth_uid", "me").putString("handle", "ama.k").commit()
        Net.pretend(false)
        RuntimeEnvironment.setQualifiers("+w393dp-h852dp-port-xhdpi")
        rule.activityRule.scenario.recreate()
        val state = OrbitState().apply {
            friendsReady = true
            friends = emptyList()
            friendsPosts = emptyList()
            tab = 1
        }
        rule.activityRule.scenario.onActivity { a ->
            a.setContentView(androidx.compose.ui.platform.ComposeView(a).apply {
                setContent {
                    CompositionLocalProvider(LocalOrbitWindow provides rememberOrbitWindow(), LocalCommentStage provides remember { CommentStage() }) {
                        Themed(true) {
                            Box(Modifier.fillMaxSize().background(OrbitVoid)) {
                                OrbitShell(state, true, true) { FriendsScreen(state) }
                            }
                        }
                    }
                }
            })
        }
        rule.mainClock.autoAdvance = false
        repeat(8) { rule.mainClock.advanceTimeBy(160); org.robolectric.shadows.ShadowLooper.idleMainLooper() }
        rule.onNodeWithContentDescription(app.getString(R.string.mascot_m2)).assertIsDisplayed()
        rule.onNode(hasText(app.getString(R.string.friends_empty_title))).assertIsDisplayed()
        rule.onNode(hasText(app.getString(R.string.friends_empty_body))).assertIsDisplayed()
        val picture = rule.onRoot().captureToImage().asAndroidBitmap()
        val dir = File("build/screens").apply { mkdirs() }
        File(dir, "friends-empty-mascot.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        File("/opt/cursor/artifacts").mkdirs()
        File("/opt/cursor/artifacts/friends-empty-mascot.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        rule.onNode(hasText(app.getString(R.string.friends_empty_action)) and hasClickAction()).performClick()
        assertEquals(0, state.tab)
        assertEquals(FEED_DISCOVER, state.feed)
    }

    @Test
    fun friendsScreenUsesTheMascotWhenThereAreNoFriends() {
        val src = listOf(File("src/main/java/com/devbangs/orbit/Friends.kt"), File("app/src/main/java/com/devbangs/orbit/Friends.kt")).first { it.isFile }.readText()
        val screen = src.substringAfter("internal fun FriendsScreen").substringBefore("private fun FriendsHeader")
        assertTrue(screen.contains("!state.friendsReady"))
        assertTrue(screen.contains("state.friends.isEmpty()"))
        assertTrue(screen.contains("FriendsEmpty"))
        val empty = src.substringAfter("private fun FriendsEmpty").substringBefore("internal fun PersonRow")
        assertTrue(empty.contains("FriendsMascotEmpty"))
        assertTrue("the Friends title stays", empty.contains("OrbitTopBar(\"Friends\""))
    }
}
