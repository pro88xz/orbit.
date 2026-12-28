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
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Watches a real live on the services running on this computer. It only runs from there:
 *   gradle assembleDebug assembleDebugAndroidTest -Porbit.emulator -Porbit.server=http://10.0.2.2:8900, install both, then
 *   LIVE_HOST=10.0.2.2 ADB=adb supabase/tests/live-stack/run.sh device.mjs
 */
@RunWith(AndroidJUnit4::class)
class LiveOnDeviceTest {
    private val tools = InstrumentationRegistry.getInstrumentation()
    private val app = tools.targetContext
    private val given: Bundle = InstrumentationRegistry.getArguments()

    private fun all(node: AccessibilityNodeInfo?): List<AccessibilityNodeInfo> = if (node == null) emptyList() else listOf(node) + (0 until node.childCount).flatMap { all(node.getChild(it)) }
    private fun words() = all(tools.uiAutomation.rootInActiveWindow).mapNotNull { (it.text ?: it.contentDescription)?.toString() }
    private fun see(what: String) = all(tools.uiAutomation.rootInActiveWindow).firstOrNull { it.text?.toString() == what || it.contentDescription?.toString() == what }
    private fun shot(name: String) = tools.uiAutomation.takeScreenshot()?.let { b -> File(app.cacheDir, "$name.png").outputStream().use { b.copy(Bitmap.Config.ARGB_8888, false).compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun until(what: String, seconds: Int = 180, ok: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + seconds * 1000
        while (!ok()) {
            // A software device is slow enough for Android to complain about itself.
            if (words().any { it.endsWith("isn't responding") }) see("Wait")?.let(::tap)
            if (SystemClock.uptimeMillis() > end) { shot("live-stuck"); fail("waited for $what, but saw ${words()}") }; SystemClock.sleep(250) }
    }
    private fun tap(node: AccessibilityNodeInfo) {
        val r = Rect().also { node.getBoundsInScreen(it) }; val down = SystemClock.uptimeMillis()
        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { a ->
            tools.uiAutomation.injectInputEvent(MotionEvent.obtain(down, SystemClock.uptimeMillis(), a, r.exactCenterX(), r.exactCenterY(), 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }, true); SystemClock.sleep(60)
        }
    }

    @Test
    fun watchesALive() {
        val live = given.getString("live"); assumeTrue("only with the local services", live != null)
        app.getSharedPreferences("orbit", Context.MODE_PRIVATE).edit().putString("auth_access", given.getString("token")).putString("auth_uid", given.getString("user"))
            .putString("auth_email", "viewer").putString("auth_refresh", "none").putString("handle", "viewer").commit()
        tools.uiAutomation.executeShellCommand("input keyevent KEYCODE_WAKEUP").close(); tools.uiAutomation.executeShellCommand("wm dismiss-keyguard").close()
        val stream = runBlocking { LiveRepository.fetchStream(app, live!!) }; assertNotNull("the live can be read", stream)
        val activity = tools.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        SystemClock.sleep(8_000)
        tools.runOnMainSync {
            activity.setContent { OrbitTheme(true) { LiveRoomScreen(stream!!, listOf(stream), asHost = false, following = emptySet(), onFollow = { _, _ -> }, onOpenProfile = {}, onClose = {}, onNeedSignIn = {}) } }
        }
        until("the room") { see("@ama") != null }
        until("a comment that came by itself") { see("hello from ben") != null }; shot("live-comment")
        val box = all(tools.uiAutomation.rootInActiveWindow).first { it.isEditable }
        box.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "hello from Android") })
        until("the words in the box") { all(tools.uiAutomation.rootInActiveWindow).any { it.isEditable && it.text?.toString() == "hello from Android" } }
        tap(see("Send")!!); until("it in the chat") { all(tools.uiAutomation.rootInActiveWindow).any { !it.isEditable && it.text?.toString() == "hello from Android" } }
        until("the poll") { see("Cassava") != null }; tap(see("Cassava")!!); until("the vote to count") { see("100%") != null }; shot("live-poll")
        until("another comment") { see("take this down") != null }
        until("it to go when ben is removed") { see("take this down") == null && see("hello from ben") == null }
        until("the last words") { see("goodbye") != null }; shot("live-later")
        until("the end") { see("Live ended") != null }; shot("live-ended")
        tools.runOnMainSync { activity.finish() }
    }
}
