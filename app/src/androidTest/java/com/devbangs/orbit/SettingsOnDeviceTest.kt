package com.devbangs.orbit

import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Opens every page of Settings on a real Android, clears the storage with files in it, and follows the links to the web. Needs no server. */
@RunWith(AndroidJUnit4::class)
class SettingsOnDeviceTest : HandsOn("settings") {
    private fun back() { tools.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK); SystemClock.sleep(600) }
    /** Asks the list itself to scroll. A swipe on a slow device can arrive as a tap. */
    private fun down(until: String) {
        var tries = 0
        while (see(until) == null && tries++ < 8) { screen().lastOrNull { it.isScrollable }?.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD); SystemClock.sleep(900) }
    }

    @Test
    fun everyPageOpens() {
        wake(); SystemClock.sleep(1_000)
        prefs.edit().clear().putBoolean("onboarded", true).putBoolean("has_name", true).putString("auth_uid", "me").putString("auth_access", "x").putString("auth_email", "ama@example.test").putString("auth_refresh", "none").putString("handle", "ama.k").commit()
        File(app.cacheDir, "thumbs").apply { mkdirs() }.resolve("a.jpg").writeBytes(ByteArray(3_000_000)); File(app.filesDir, "drafts").apply { mkdirs() }.resolve("mine.bin").writeBytes(ByteArray(2_000_000))
        val activity = tools.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        tools.runOnMainSync { val state = OrbitState().apply { settingsOpen = true }
            // Inside the app's own frame, which keeps rows clear of the phone's bars.
            activity.setContent { CompositionLocalProvider(LocalOrbitWindow provides rememberOrbitWindow(), LocalCommentStage provides CommentStage()) { Themed(true) { OrbitShell(state, signedIn = true, themedDark = true) { if (it == Route.Settings) SettingsScreen(state) } } } } }
        until("Settings") { see("Account standing") != null }; shot("home")
        fun page(row: String, says: String) { down(row); tap(row); until(row) { see(says) != null }; SystemClock.sleep(500); shot(row.lowercase().replace(" ", "-")); back(); until("the list again") { see("Settings and privacy") != null || see("Search settings") != null } }
        page("Account", "How deleting works")
        page("Blocked and muted", "Nobody. To mute someone"); page("Permissions", "What Orbit never asks for"); page("Watching", "Data Saver"); page("Look and feel", "Like my phone")
        down("Storage"); tap("Storage"); until("what is kept") { see("Clear ") != null }; shot("storage"); tap("Clear "); until("it to be gone") { File(app.cacheDir, "thumbs/a.jpg").exists().not() && see("Clear 0 B") != null }
        assertTrue("a draft is never cleared", File(app.filesDir, "drafts/mine.bin").exists()); back()
        page("Help Centre", "Why can't I post this video?")
        // The links leave the app. They are caught here, because this phone may have no browser.
        val web = tools.addMonitor(IntentFilter(Intent.ACTION_VIEW).apply { addDataScheme("https") }, Instrumentation.ActivityResult(0, null), true)
        down("Privacy policy"); tap("Privacy policy"); until("the privacy page") { web.hits == 1 }; down("Terms"); tap("Terms"); until("the terms") { web.hits == 2 }
        assertEquals(2, web.hits); tools.runOnMainSync { activity.finish() }
        prefs.edit().clear().commit(); app.getSharedPreferences("orbit", Context.MODE_PRIVATE)
    }
}
