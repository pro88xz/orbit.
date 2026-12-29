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
import androidx.activity.compose.setContent
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.fail
import java.io.File

/** Uses the whole app the way a person does: reads the screen, taps, holds and types. */
abstract class HandsOn(private val name: String) {
    protected val tools = InstrumentationRegistry.getInstrumentation()
    protected val app: Context = tools.targetContext
    protected val prefs = app.getSharedPreferences("orbit", Context.MODE_PRIVATE)
    private var activity: MainActivity? = null

    private fun all(node: AccessibilityNodeInfo?): List<AccessibilityNodeInfo> = if (node == null || !node.refresh()) emptyList() else listOf(node) + (0 until node.childCount).flatMap { all(node.getChild(it)) }
    // A dialog is a window of its own.
    protected fun screen(): List<AccessibilityNodeInfo> {
        // Android's copy of the screen can be older than the screen. A tap by it once pressed the button that had moved there.
        if (android.os.Build.VERSION.SDK_INT >= 34) tools.uiAutomation.clearCache()
        return all(tools.uiAutomation.rootInActiveWindow)
    }
    protected fun words() = screen().mapNotNull { (it.text ?: it.contentDescription)?.toString() }
    protected fun see(what: String) = screen().firstOrNull { (it.text ?: it.contentDescription)?.toString()?.contains(what) == true }
    protected fun shot(what: String) = tools.uiAutomation.takeScreenshot()?.let { b -> File(app.cacheDir, "$name-$what.png").outputStream().use { b.copy(Bitmap.Config.ARGB_8888, false).compress(Bitmap.CompressFormat.PNG, 100, it) } }

    protected fun until(what: String, seconds: Int = 60, ok: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + seconds * 1000
        while (!ok()) {
            // A software device is slow enough for Android to complain about itself.
            if (words().any { it.endsWith("isn't responding") }) see("Wait")?.let { press(it) }
            if (SystemClock.uptimeMillis() > end) { shot("stuck"); fail("waited for $what, but saw ${words()}") }; SystemClock.sleep(200)
        }
    }
    protected fun press(node: AccessibilityNodeInfo, ms: Long = 60) = Rect().also { node.getBoundsInScreen(it) }.let { press(it.exactCenterX(), it.exactCenterY(), ms) }
    protected fun press(x: Float, y: Float, ms: Long = 60) {
        val down = SystemClock.uptimeMillis()
        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { a ->
            tools.uiAutomation.injectInputEvent(MotionEvent.obtain(down, SystemClock.uptimeMillis(), a, x, y, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }, true); SystemClock.sleep(ms)
        }
    }
    protected fun tap(what: String) { until(what, 120) { see(what) != null }; SystemClock.sleep(400); press(see(what)!!) }
    protected fun type(vararg said: String) {
        said.forEachIndexed { i, text ->
            screen().filter { it.isEditable }[i].performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) })
            // A password shows as dots.
            until("$text in box $i") { screen().filter { it.isEditable }.getOrNull(i)?.text?.toString().orEmpty().let { it.contains(text) || (it.length == text.length && it.all { c -> c == '\u2022' }) } }
        }
    }

    /** The id and sign-in of someone the script on the computer made, or null when there is no script. */
    protected fun given(who: String) = InstrumentationRegistry.getArguments().getString(who)?.split(",")?.let { it[0] to it[1] }
    protected fun wake() { tools.uiAutomation.executeShellCommand("input keyevent KEYCODE_WAKEUP").close(); tools.uiAutomation.executeShellCommand("wm dismiss-keyguard").close() }
    protected fun open(who: Pair<String, String>, name: String) {
        close()
        prefs.edit().clear().putBoolean("onboarded", true).putBoolean("has_name", true).putString("auth_uid", who.first).putString("auth_access", who.second)
            .putString("auth_email", name).putString("auth_refresh", "none").putString("handle", name).commit()
        start()
    }
    /** Not startActivitySync: that waits for the screen to stop moving, and a feed never does. */
    protected fun start() {
        val watch = tools.addMonitor(MainActivity::class.java.name, null, false)
        app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        activity = checkNotNull(watch.waitForActivityWithTimeout(45_000)) { "Orbit didn't open" } as MainActivity
        tools.removeMonitor(watch)
    }
    /** Puts one screen of Orbit in place of the whole app. */
    protected fun show(content: @androidx.compose.runtime.Composable () -> Unit) = tools.runOnMainSync {
        checkNotNull(activity).setContent { OrbitTheme(true) { androidx.compose.material3.MaterialTheme(colorScheme = orbitColorScheme(OrbitTheme.colors)) { content() } } }
    }
    protected fun close() { activity?.let { a -> tools.runOnMainSync { a.finish() }; SystemClock.sleep(800) }; activity = null }
}
