package com.devbangs.orbit

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Signed-out Profile, and the same placeholder on Friends and Inbox. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w393dp-h852dp-port-xhdpi")
class SignedOutScreenTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun open(title: String, line: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onLogin: () -> Unit = {}) {
        Net.pretend(false)
        rule.setContent {
            Themed(false) {
                Box(Modifier.fillMaxSize().background(OrbitTheme.colors.bg)) { SignedOutScreen(title, line, icon, onLogin) }
            }
        }
        rule.waitForIdle()
    }

    private fun picture(name: String) {
        val folder = File(if (File("src/main").isDirectory) "build/screens" else "app/build/screens").apply { mkdirs() }
        File(folder, "$name.png").outputStream().use {
            rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        File("/opt/cursor/artifacts").apply { mkdirs() }
        File(folder, "$name.png").copyTo(File("/opt/cursor/artifacts", "$name.png"), overwrite = true)
    }

    @Test
    fun profileShowsTheNewPlaceholderAndCopy() {
        var opened = false
        open("Profile", "Log in to see your profile and videos.", Ph.UserBold) { opened = true }
        rule.onNodeWithText("Profile").assertIsDisplayed()
        rule.onNodeWithText("Your profile lives here").assertIsDisplayed()
        rule.onNodeWithText("Log in to post videos, follow creators and keep your likes in one place.").assertIsDisplayed()
        rule.onNodeWithText("Log in or sign up").assertIsDisplayed()
        rule.onNodeWithContentDescription("Profile photo").assertIsDisplayed()
        rule.onNodeWithText("Log in to see your profile and videos").assertDoesNotExist()
        picture("signed-out-profile")
        rule.onNodeWithText("Log in or sign up").performClick()
        assertTrue(opened)
    }

    @Test
    fun friendsShareTheSamePlaceholder() {
        open("Friends", "Connect with friends to view their posts", Ph.UsersBold)
        rule.onNodeWithText("Connect with friends to view their posts").assertIsDisplayed()
        rule.onNodeWithContentDescription("Friends").assertIsDisplayed()
        rule.onNodeWithText("Invite friends").assertIsDisplayed()
        picture("signed-out-friends")
    }

    @Test
    fun inboxSharesTheSamePlaceholder() {
        open("Inbox", "Log in to see your messages and activity.", Ph.EnvelopeSimpleBold)
        rule.onNodeWithText("Log in to see your messages and activity").assertIsDisplayed()
        rule.onNodeWithContentDescription("Inbox").assertIsDisplayed()
        picture("signed-out-inbox")
    }
}
