package com.devbangs.orbit

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Goes through the age step the way people do, typing and tapping, against the real rules on this computer:
 *   gradle assembleDebug assembleDebugAndroidTest -Porbit.emulator -Porbit.server=http://10.0.2.2:8900, install both, then
 *   ADB=adb supabase/tests/live-stack/run.sh ages.mjs
 */
@RunWith(AndroidJUnit4::class)
class AgesOnDeviceTest {
    private val tools = InstrumentationRegistry.getInstrumentation()
    private val app = tools.targetContext
    private val prefs = app.getSharedPreferences("orbit", Context.MODE_PRIVATE)
    private var activity: MainActivity? = null

    private fun all(node: AccessibilityNodeInfo?): List<AccessibilityNodeInfo> = if (node == null) emptyList() else listOf(node) + (0 until node.childCount).flatMap { all(node.getChild(it)) }
    private fun screen(): List<AccessibilityNodeInfo> {
        // Android's copy of the screen can be older than the screen. A tap by it once pressed the button that had moved there.
        if (android.os.Build.VERSION.SDK_INT >= 34) tools.uiAutomation.clearCache()
        return all(tools.uiAutomation.rootInActiveWindow)
    }
    private fun words() = screen().mapNotNull { (it.text ?: it.contentDescription)?.toString() }
    private fun see(what: String) = screen().firstOrNull { (it.text ?: it.contentDescription)?.toString()?.contains(what) == true }
    private fun shot(name: String) = tools.uiAutomation.takeScreenshot()?.let { b -> File(app.cacheDir, "age-$name.png").outputStream().use { b.copy(Bitmap.Config.ARGB_8888, false).compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun until(what: String, seconds: Int = 60, ok: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + seconds * 1000
        while (!ok()) {
            if (words().any { it.endsWith("isn't responding") }) see("Wait")?.let(::press)
            if (SystemClock.uptimeMillis() > end) { shot("stuck"); fail("waited for $what, but saw ${words()}") }; SystemClock.sleep(200)
        }
    }
    private fun press(node: AccessibilityNodeInfo) {
        val r = Rect().also { node.getBoundsInScreen(it) }; val down = SystemClock.uptimeMillis()
        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { a ->
            tools.uiAutomation.injectInputEvent(MotionEvent.obtain(down, SystemClock.uptimeMillis(), a, r.exactCenterX(), r.exactCenterY(), 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }, true); SystemClock.sleep(60)
        }
    }
    private fun tap(what: String) { until(what) { see(what) != null }; SystemClock.sleep(400); press(see(what)!!) }
    private fun type(vararg said: String) {
        said.forEachIndexed { i, text ->
            screen().filter { it.isEditable }[i].performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) })
            until("$text in box $i") { screen().filter { it.isEditable }.getOrNull(i)?.text?.toString()?.contains(text) == true }
        }
    }
    private fun open(who: Pair<String, String>, name: String) {
        close()
        prefs.edit().clear().putBoolean("onboarded", true).putBoolean("has_name", true).putString("auth_uid", who.first).putString("auth_access", who.second).putString("auth_email", name).putString("auth_refresh", "none").putString("handle", name).commit()
        start()
    }
    private fun start() { activity = tools.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity }
    private fun close() { activity?.let { a -> tools.runOnMainSync { a.finish() }; SystemClock.sleep(800) }; activity = null }

    @Test
    fun twoPeopleAreAsked() {
        fun given(name: String) = InstrumentationRegistry.getArguments().getString(name)?.split(",")?.let { it[0] to it[1] }
        val teen = given("teen"); val kid = given("kid"); assumeTrue("only with the local services", teen != null && kid != null)
        tools.uiAutomation.executeShellCommand("input keyevent KEYCODE_WAKEUP").close(); tools.uiAutomation.executeShellCommand("wm dismiss-keyguard").close()
        val year = Birthday.today().year

        open(teen!!, "teen")
        until("the question") { see("When were") != null }
        assertTrue("nothing of the app shows behind it", see("Discover") == null)
        type("31", "2", "2010"); tap("Continue"); until("what is wrong") { see("doesn't look right") != null }; shot("wrong")
        type("1", "1", "${year - 16}"); tap("Continue"); until("what was understood") { see("You're 16.") != null }; shot("sure")
        // The rules open on top, and going back leads to the same place.
        tools.runOnMainSync { Legal.open = LegalDoc.Rules }; until("the rules") { see("Young people come first") != null }; shot("rules")
        tools.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK); until("the question again") { see("You're 16.") != null && see("Young people come first") == null }
        tap("Yes, that's right"); until("what changes") { see("Only friends can message you") != null }; shot("teen")
        tap("Got it"); until("the feed") { see("Discover") != null }; assertEquals("teen", Ages.mine?.group)
        // Asked once. Opening Orbit again goes straight in.
        close(); start(); until("the feed at once") { see("Discover") != null }; assertTrue(see("When were") == null)

        open(kid!!, "kid")
        until("the question") { see("When were") != null }; type("1", "1", "${year - 12}"); tap("Continue"); tap("Yes, that's right")
        until("the closed account") { see("This account") != null }; until("the day it goes") { see("deleted for good on") != null }; shot("closed")
        tap("I entered the wrong date"); until("the form") { see("What went wrong?") != null }
        type("1", "5", "${year - 20}", "I typed the wrong year"); shot("fix"); tap("Send"); until("that a person looks") { see("A person is looking at it") != null }; shot("waiting")
        // The page looks again by itself every minute. When a person says yes, it opens.
        until("the reviewer's yes", 150) { see("Discover") != null }; assertEquals("adult", Ages.mine?.group); shot("open")
        close(); prefs.edit().clear().commit()
    }
}
