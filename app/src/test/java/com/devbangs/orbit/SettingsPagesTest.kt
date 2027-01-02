package com.devbangs.orbit

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Opens every page of Settings. Each goes to app/build/screens as a picture, and none of them may be nearly empty. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w393dp-h852dp-port-xhdpi")
class SettingsPagesTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private fun signIn() = rule.activity.getSharedPreferences("orbit", Context.MODE_PRIVATE).edit()
        .putString("auth_email", "ama@example.test").putString("auth_uid", "me").putString("auth_access", "x").putString("handle", "ama.k").putString("auth_provider", "google").commit()

    private fun open(content: @Composable () -> Unit) {
        Net.pretend(false)
        rule.setContent { Themed(true) { Box(Modifier.fillMaxSize().background(OrbitTheme.colors.bg)) { content() } } }
        rule.waitForIdle()
    }

    private fun words() = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true).fetchSemanticsNodes().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }

    private fun picture(name: String) {
        val v = rule.activity.window.decorView; val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(android.graphics.Canvas(b)) }
        val folder = File(if (File("src/main").isDirectory) "build/screens" else "app/build/screens").apply { mkdirs() }
        File(folder, "settings-$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun full(name: String, page: @Composable () -> Unit) {
        open { Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) { page() } }
        picture(name)
        val seen = words()
        assertTrue("$name says only $seen", seen.size >= 8 && seen.sumOf { it.length } >= 200)
    }

    @Test fun account() = full("account") { AccountPage("ama@example.test", "ama.k", "Google", {}, {}, {}, {}, {}) }
    @Test fun privacy() = full("privacy") { PrivacyPage(PrivacySettings(whoCanComment = "friends"), false, 2, {}, {}, {}) }
    @Test fun privacyUnder18() { full("privacy-teen") { PrivacyPage(PrivacySettings(whoCanMessage = "friends"), true, 0, {}, {}, {}) }; assertEquals("messages can't be opened to everyone", 2, words().count { it == "Everyone" }) }
    @Test fun permissions() = full("permissions") { PermissionsPage() }
    @Test fun notifications() = full("notifications") { PhoneAlerts(PrivacySettings()) {}; InboxCountPart() }
    @Test fun watching() = full("watching") { WatchingPage {} }
    @Test fun look() = full("look") { LookPage(ThemeMode.Dark) {} }
    @Test fun storage() = full("storage") { StorageParts(KeptHere(214_000_000, 18_400_000, 3_100_000, 42_000_000, 9_800_000_000), false) {} }
    @Test fun help() = full("help") { HelpPage {} }
    @Test fun blocked() = full("blocked") { BlockedParts(listOf("loudguy"), emptyList(), {}, {}) }
    @Test fun birthday() { open { Column { BirthdayPage(MyAge(Birthday(2010, 5, 3), "teen", null, null)) {} } }; picture("birthday") }
    @Test fun birthdayOfAGrownUp() = full("birthday-adult") { BirthdayPage(MyAge(Birthday(1998, 5, 3), "adult", null, null)) {} }
    @Test fun standing() { open { StandingPage(emptyList(), false, {}, {}, { _, _ -> }, {}) }; picture("standing"); assertTrue(words().size >= 9) }
    @Test fun signedOut() { open { Column { AccountPage(null, "", null, {}, {}, {}, {}, {}) } }; picture("signed-out"); rule.onNodeWithText("Log in").assertIsDisplayed() }

    @Test
    fun anAnswerOpensAndLeadsOn() {
        var went = ""
        open { Column(Modifier.verticalScroll(rememberScrollState())) { HelpPage { went = it } } }
        rule.onNodeWithText("Where are my drafts?").performClick(); rule.onNodeWithText("See storage").performScrollTo().performClick()
        assertEquals("storage", went)
    }

    @Test
    fun backReturnsToThePageBefore() {
        signIn(); open { SettingsScreen(OrbitState()) }; picture("home")
        rule.onNodeWithText("Help Centre").performScrollTo().performClick(); rule.onNodeWithText("Where are my drafts?").performClick(); rule.onNodeWithText("See storage").performScrollTo().performClick()
        rule.onNodeWithText("Storage").assertIsDisplayed()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle(); rule.onNodeWithText("Help Centre").assertIsDisplayed()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle(); rule.onNodeWithText("Account standing").assertIsDisplayed()
    }

    @Test
    fun theLegalRowsOpenTheWeb() {
        signIn(); open { SettingsScreen(OrbitState()) }
        fun tap(row: String): Intent { rule.onNodeWithText(row).performScrollTo().performClick(); rule.waitForIdle(); return shadowOf(rule.activity.application).nextStartedActivity }
        tap("Privacy policy").let { assertEquals(Intent.ACTION_VIEW, it.action); assertEquals("https://mebs.app/nalipo/privacy", it.dataString) }
        assertEquals("https://mebs.app/nalipo/terms", tap("Terms").dataString); assertEquals("https://mebs.app/nalipo/guidelines", tap("Community guidelines").dataString); assertEquals("https://mebs.app/nalipo/guidelines#child-safety", tap("Child safety").dataString)
        rule.onNodeWithText("Account").performScrollTo().performClick()
        assertEquals("https://mebs.app/nalipo/privacy#account-deletion", tap("How deleting works").dataString)
        rule.onNodeWithText("Delete account").performScrollTo().performClick()
        assertEquals("and from the page that deletes", "https://mebs.app/nalipo/privacy#account-deletion", tap("How deleting works").dataString)
    }

    @Test
    fun aLetterSaysWhichOrbitItIs() {
        open { Column(Modifier.verticalScroll(rememberScrollState())) { HelpPage {} } }
        rule.onNodeWithText("Write to us").performScrollTo().performClick()
        val sent = shadowOf(rule.activity.application).nextStartedActivity
        assertEquals(Intent.ACTION_SENDTO, sent.action); assertTrue(sent.dataString!!.startsWith("mailto:mebssoftware9@gmail.com?subject=Help%20with%20Orbit&body=")); assertTrue("Orbit%20${BuildConfig.VERSION_NAME}" in sent.dataString!!)
    }

    /** Someone who reports a child in danger can read what Orbit does about it. Nobody else is sent away from their report. */
    @Test
    fun reportingAChildInDangerLinksToChildSafety() {
        var reason by mutableStateOf<ReportReason?>(ReportReason.MinorSafety)
        open { ReportSteps(ReportTarget("video", "1", "ama"), reason, "", false, false, false, { reason = it }, {}, {}, {}, {}) }; picture("report-child")
        rule.onNodeWithText("Send report").assertIsDisplayed(); rule.onNodeWithText("How Orbit protects young people").performClick()
        assertEquals("https://mebs.app/nalipo/guidelines#child-safety", shadowOf(rule.activity.application).nextStartedActivity.dataString)
        rule.runOnUiThread { reason = ReportReason.Scam }; rule.waitForIdle(); rule.onNodeWithText("How Orbit protects young people").assertDoesNotExist()
    }
}
