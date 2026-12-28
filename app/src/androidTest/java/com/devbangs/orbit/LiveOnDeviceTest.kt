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

    // Refreshed, because Android hands out its own copy of the screen, and that one falls behind text that counts down.
    private fun all(node: AccessibilityNodeInfo?): List<AccessibilityNodeInfo> = if (node == null || !node.refresh()) emptyList() else listOf(node) + (0 until node.childCount).flatMap { all(node.getChild(it)) }
    private fun words() = all(tools.uiAutomation.rootInActiveWindow).mapNotNull { (it.text ?: it.contentDescription)?.toString() }
    private fun see(what: String) = all(tools.uiAutomation.rootInActiveWindow).firstOrNull { it.text?.toString() == what || it.contentDescription?.toString() == what }
    /** A comment: the name and the words are one line. */
    private fun said(what: String) = all(tools.uiAutomation.rootInActiveWindow).firstOrNull { !it.isEditable && it.text?.toString()?.endsWith("  $what") == true }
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

    private fun say(text: String, button: String = "Send") {
        // The last of each is the one on top, when a panel is open.
        val box = all(tools.uiAutomation.rootInActiveWindow).last { it.isEditable }
        box.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) })
        until("the words in the box") { all(tools.uiAutomation.rootInActiveWindow).any { it.isEditable && it.text?.toString() == text } }
        tap(all(tools.uiAutomation.rootInActiveWindow).last { (it.text ?: it.contentDescription)?.toString() == button })
    }

    /** Orbit stopped while this phone was hosting. The live is still on, and so is what was on it. */
    @Test
    fun goesBackIn() {
        val live = given.getString("hosting"); assumeTrue("only with the local services", live != null)
        app.getSharedPreferences("orbit", Context.MODE_PRIVATE).edit().putString("auth_access", given.getString("token")).putString("auth_uid", given.getString("user"))
            .putString("auth_email", "hana").putString("auth_refresh", "none").putString("handle", "hana").putBoolean("onboarded", true).putBoolean("has_name", true).commit()
        LiveHosting.mark(app, live!!); LiveHosting.keep(app, live, LiveToolState(rev = 5, card = "Back in a minute"))
        LiveSetup.save(app, LiveStudioDraft(cameraOn = false, plan = LivePlan("What is everyone cooking?", "Rice or cassava?", listOf("Rice", "Cassava"))))
        SystemClock.sleep(1_000)
        tools.uiAutomation.executeShellCommand("input keyevent KEYCODE_WAKEUP").close(); tools.uiAutomation.executeShellCommand("wm dismiss-keyguard").close()
        val activity = tools.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        until("the way back in") { see("You're still live") != null }; shot("host-left"); tap(see("Go back in")!!)
        fun no() = all(tools.uiAutomation.rootInActiveWindow).firstOrNull { it.text?.toString()?.lowercase() in listOf("deny", "don't allow", "don\u2019t allow") }
        until("the question about the microphone") { no() != null }; tap(no()!!)
        until("their live, with what was on it") { see("End live") != null && see("Back in a minute") != null }
        until("the first suggestion") { see("Your first question is ready") != null }; shot("host-first"); tap(see("Show")!!)
        until("their question on the screen") { see("What is everyone cooking?") != null && see("Done") != null }; tap(see("Done")!!)
        until("a question from someone watching") { see("1 question waiting") != null }; shot("host-next"); tap(see("Answer top")!!)
        until("it on the screen") { see("How long does the rice take?") != null && see("Asked by ben") != null }; shot("host-answer"); tap(see("Done")!!)
        until("the poll") { see("Your poll is ready") != null }; tap(see("Start")!!); until("it running") { see("End poll") != null }; shot("host-poll")
        tap(see("Tools")!!); until("the toolbox") { see("Comment safety") != null }; shot("host-tools"); tap(see("Close")!!); until("it to close") { see("Comment safety") == null }
        tap(see("End live")!!); until("being asked") { see("Keep going") != null }; shot("host-end")
        tap(all(tools.uiAutomation.rootInActiveWindow).last { it.text?.toString() == "End live" }); until("the end") { see("Nice work") != null && see("What you answered") != null }; shot("host-done")
        tools.runOnMainSync { activity.finish() }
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
            activity.setContent { OrbitTheme(true) { LiveRoomScreen(stream!!, listOf(stream), asHost = false, following = emptySet(), onFollow = { _, _ -> }, onOpenProfile = {}, onClose = {}, onNeedSignIn = {}, onReport = {}, onBlock = {}) } }
        }
        until("the room") { see("ama") != null }
        until("a comment that came by itself") { said("hello from ben") != null }; shot("live-comment")
        say("hello from Android"); until("it in the chat") { said("hello from Android") != null }
        until("the poll") { see("Cassava") != null }; tap(see("Cassava")!!); until("the vote to count") { see("100%") != null }; shot("live-poll")
        val waits = "Only you can see this. The host checks it first."
        say("r0tten show"); until("their own words, waiting") { see(waits) != null }; shot("live-held")
        until("the host to let them through") { see(waits) == null && said("r0tten show") != null }
        until("a moderator's button") { see("Safety") != null }; tap(see("Safety")!!); until("the panel") { see("Comment safety") != null && see("Who did what") != null }; shot("live-safety")
        tap(see("Close")!!); until("the room again") { see("Who did what") == null && said("hello from ben") != null }
        tap(said("hello from ben")!!); until("what can be done about it") { see("5 min") != null && see("Report comment") != null }; shot("live-person"); tap(see("5 min")!!)
        until("their own mute") { words().any { it.startsWith("You can comment in ") } && see("Safety") == null }; shot("live-muted")
        // Someone muted can't ask either, so this waits for the host to lift it.
        until("being allowed again") { see("Say something") != null }
        tap(see("Ask")!!); until("the questions") { see("Nothing yet. Be the first.") != null }
        shot("live-ask"); say("Which pot is that?", "Ask"); until("their place in line") { see("Nothing yet. Be the first.") == null && see("Your question is next") != null }; shot("live-next")
        until("a vote for another to move it") { see("Your question is 2nd in line") != null }; shot("live-place")
        until("their turn") { see("Answering you now") != null && see("Which pot is that?") != null }; shot("live-turn")
        until("another comment") { said("take this down") != null }; shot("live-heard")
        until("it to go when ben is removed") { said("take this down") == null && said("hello from ben") == null }; shot("live-gone")
        until("the last words") { said("goodbye") != null }; shot("live-later")
        until("the end") { see("That's the end") != null }; shot("live-ended")
        tools.runOnMainSync { activity.finish() }
    }
}
