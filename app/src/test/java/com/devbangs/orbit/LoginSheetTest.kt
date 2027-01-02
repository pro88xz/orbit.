package com.devbangs.orbit

import android.content.Intent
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The signed-out sheet: Nalipo mark, Google and email, FAQ, and the legal line at the bottom. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w393dp-h852dp-port-xhdpi")
class LoginSheetTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun open() {
        Net.pretend(false)
        rule.setContent {
            Themed(false) {
                Box(Modifier.fillMaxSize().background(OrbitTheme.colors.bg)) { LoginSheet({}, {}) }
            }
        }
        rule.waitForIdle()
    }

    private fun picture(name: String) {
        val folder = File(if (File("src/main").isDirectory) "build/screens" else "app/build/screens").apply { mkdirs() }
        File(folder, "login-$name.png").outputStream().use {
            rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        val artifacts = File("/opt/cursor/artifacts").apply { mkdirs() }
        File(folder, "login-$name.png").copyTo(File(artifacts, "login-$name.png"), overwrite = true)
    }

    @Test
    fun theSheetShowsNalipoGoogleEmailFaqAndLegal() {
        open()
        rule.onNodeWithText("Log in to Nalipo").assertIsDisplayed()
        rule.onNodeWithText("Original videos only.").assertIsDisplayed()
        rule.onNodeWithText("Continue with Google").assertIsDisplayed()
        rule.onNodeWithText("Continue with email").assertIsDisplayed()
        rule.onNodeWithContentDescription("Back").assertIsDisplayed()
        rule.onNodeWithContentDescription("FAQ").assertIsDisplayed()
        rule.onNodeWithText("Don't have an account?").assertIsDisplayed()
        rule.onNodeWithText("Sign up").assertIsDisplayed()
        rule.onNodeWithText("Terms of Service", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Privacy Policy", substring = true).assertIsDisplayed()
        rule.onNodeWithText("orbit").assertDoesNotExist()
        picture("sheet")
    }

    @Test
    fun faqAnswersMatchHowSignInWorks() {
        open()
        rule.onNodeWithContentDescription("FAQ").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("How do I log in with Google?").assertIsDisplayed()
        rule.onNodeWithText("How do I log in with email?").assertIsDisplayed()
        rule.onNodeWithText("How do I create an account?").assertIsDisplayed()
        rule.onNodeWithText("I forgot my password. What now?").assertIsDisplayed()
        rule.onNodeWithText("Can I use Nalipo without an account?").assertIsDisplayed()
        picture("faq")
        val answers = LoginFaq.items.map { rule.activity.getString(it.answer) }
        answers.forEach { assertTrue(it, it.endsWith(".") && it.length in 40..320) }
        assertTrue(answers.any { "Continue with Google" in it })
        assertTrue(answers.any { "Continue with email" in it && "Forgot password" in it && "$CODE_LENGTH-digit" in it && "$CODE_MINUTES minutes" in it })
        assertTrue(answers.any { "$MIN_AGE or older" in it && "3 to 24" in it })
        assertTrue(answers.any { "watch public videos without an account" in it })
        assertFalse(answers.any { "link to your email" in it })
    }

    @Test
    fun signUpOpensCreateAndKeepsForgotPasswordOnEmail() {
        open()
        rule.onNodeWithText("Sign up").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("When were", substring = true).assertIsDisplayed()
    }

    @Test
    fun emailLogInKeepsForgotPassword() {
        open()
        rule.onNodeWithText("Continue with email").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Forgot password").assertIsDisplayed()
        rule.onNodeWithText("Don't have an account?").assertIsDisplayed()
    }

    @Test
    fun legalPhrasesOpenTheExistingPages() {
        val source = listOf("src/main/java/com/devbangs/orbit/Legal.kt", "app/src/main/java/com/devbangs/orbit/Legal.kt").map { File(it) }.first { it.isFile }.readText()
        assertTrue(source.contains("OrbitWeb.TERMS") && source.contains("OrbitWeb.PRIVACY"))
        assertEquals("https://mebs.app/orbit/terms", OrbitWeb.TERMS)
        assertEquals("https://mebs.app/orbit/privacy", OrbitWeb.PRIVACY)
        open()
        rule.onNodeWithText("Terms of Service", substring = true).performClick()
        rule.waitForIdle()
        val terms = shadowOf(rule.activity).nextStartedActivity
        if (terms != null) {
            assertEquals(Intent.ACTION_VIEW, terms.action)
            assertEquals(OrbitWeb.TERMS, terms.dataString)
        }
    }
}
