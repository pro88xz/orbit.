package com.devbangs.orbit

import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityWindowInfo
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Brings up the phone's own keyboard on the pages where something is typed and then sent. Both have to stay above it. */
@RunWith(AndroidJUnit4::class)
class KeyboardOnDeviceTest : HandsOn("keys") {
    private fun shell(what: String) = tools.uiAutomation.executeShellCommand(what).close()

    private fun page(name: String, first: String?, title: String, button: String, content: @Composable () -> Unit) {
        val a = tools.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        tools.runOnMainSync { a.enableEdgeToEdge(); a.setContent { CompositionLocalProvider(LocalOrbitWindow provides rememberOrbitWindow(), LocalCommentStage provides CommentStage()) { Themed(true) { content() } } } }
        if (first != null) tap(first)
        until(title) { see(title) != null && screen().any { it.isEditable } }; SystemClock.sleep(1500)
        var clock = 0
        tools.runOnMainSync { clock = a.window.decorView.rootWindowInsets.getInsets(android.view.WindowInsets.Type.statusBars()).top }
        val head = Rect().also { see(title)!!.getBoundsInScreen(it) }; shot("$name-page")
        press(screen().last { it.isEditable })
        fun keyboard() = Rect().also { r -> tools.uiAutomation.windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }?.getBoundsInScreen(r) }
        until("the keyboard", 40) { !keyboard().isEmpty }; SystemClock.sleep(4000); shot("$name-typing")
        val field = Rect().also { r -> screen().last { it.isEditable }.getBoundsInScreen(r) }; val send = Rect().also { r -> see(button)?.getBoundsInScreen(r) }; val keys = keyboard()
        Log.i("Keys", "$name: clock ends $clock, title $head, field $field, $button $send, keyboard $keys")
        tools.runOnMainSync { a.finish() }; SystemClock.sleep(1000)
        assertTrue("$name: the title starts at ${head.top}, the clock ends at $clock", head.top >= clock)
        assertTrue("$name: the field $field is behind the keyboard $keys", field.height() > 40 && field.bottom <= keys.top)
        assertTrue("$name: $button $send is behind the keyboard $keys", send.height() > 20 && send.bottom <= keys.top)
    }

    @Test
    fun whatIsTypedAndSentStaysAboveTheKeyboard() {
        wake(); shell("settings put secure show_ime_with_hard_keyboard 1")
        tools.uiAutomation.serviceInfo = tools.uiAutomation.serviceInfo.apply { flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS }
        prefs.edit().clear().putBoolean("onboarded", true).putString("handle", "orbit_930d0d68f3").commit()
        page("fix", "I entered the wrong date", "Correct your date of birth", "Send") { ClosedAccountScreen(MyAge(null, "child"), {}, {}) }
        page("delete", "Delete it now", "This removes everything", "Delete my account") { ClosedAccountScreen(MyAge(null, "child"), {}, {}) }
    }
}
