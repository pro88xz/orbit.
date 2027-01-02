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
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Watches a real live on the services running on this computer. It only runs from there:
 *   gradle assembleDebug assembleDebugAndroidTest -Porbit.emulator -Porbit.server=http://10.0.2.2:8900, install both, then
 *   LIVE_HOST=10.0.2.2 ADB=adb supabase/tests/live-stack/run.sh device.mjs   (or host.mjs, stage.mjs or watch.mjs)
 */
@RunWith(AndroidJUnit4::class)
class LiveOnDeviceTest {
    private val tools = InstrumentationRegistry.getInstrumentation()
    private val app = tools.targetContext
    private val given: Bundle = InstrumentationRegistry.getArguments()

    // Refreshed, because Android's copy of the screen can be older than the screen: a tap lands where a button used to be, and text that
    // counts down reads as it was.
    private fun all(node: AccessibilityNodeInfo?): List<AccessibilityNodeInfo> = if (node == null || !node.refresh()) emptyList() else listOf(node) + (0 until node.childCount).flatMap { all(node.getChild(it)) }
    private fun screen(): List<AccessibilityNodeInfo> {
        if (android.os.Build.VERSION.SDK_INT >= 34) tools.uiAutomation.clearCache()
        return all(tools.uiAutomation.rootInActiveWindow)
    }
    private fun words() = screen().mapNotNull { (it.text ?: it.contentDescription)?.toString() }
    private fun see(what: String) = screen().firstOrNull { it.text?.toString() == what || it.contentDescription?.toString() == what }
    /** A comment: the name and the words are one line. */
    private fun said(what: String) = screen().firstOrNull { !it.isEditable && it.text?.toString()?.endsWith("  $what") == true }
    private fun shot(name: String) = tools.uiAutomation.takeScreenshot()?.let { b -> File(app.externalCacheDir, "$name.png").outputStream().use { b.copy(Bitmap.Config.ARGB_8888, false).compress(Bitmap.CompressFormat.PNG, 100, it) } }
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
        val box = screen().last { it.isEditable }
        box.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) })
        until("the words in the box") { screen().any { it.isEditable && it.text?.toString() == text } }
        tap(screen().last { (it.text ?: it.contentDescription)?.toString() == button })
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
        fun no() = screen().firstOrNull { it.text?.toString()?.lowercase() in listOf("deny", "don't allow", "don\u2019t allow") }
        until("the question about the microphone") { no() != null }; tap(no()!!)
        until("their live, with what was on it") { see("End live") != null && see("Back in a minute") != null }
        until("the first suggestion") { see("Your first question is ready") != null }; shot("host-first"); tap(see("Show")!!)
        until("their question on the screen") { see("What is everyone cooking?") != null && see("Done") != null }; tap(see("Done")!!)
        until("someone asking to come up") { see("ben wants to join you") != null }; tap(see("Review")!!); until("the stage") { see("Salt and patience") != null && see("Side by side") != null }; shot("host-stage")
        tap(see("Side by side")!!); tap(see("Let in")!!); until("them on it") { see("On stage") != null && see("Asking to join") == null }; tap(see("Close")!!)
        until("their name in the picture") { screen().any { it.contentDescription?.toString()?.startsWith("ben, on stage") == true } && see("On stage") == null }; SystemClock.sleep(5_000); shot("host-side")
        until("a question from someone watching") { see("1 question waiting") != null }; shot("host-next"); tap(see("Answer top")!!)
        until("it on the screen") { see("How long does the rice take?") != null && see("Asked by ben") != null }; shot("host-answer"); tap(see("Done")!!)
        // Someone on stage isn't watching, and a poll is only worth suggesting to more than one.
        tap(see("Stage")!!); until("who is on it") { see("Remove") != null }; shot("host-on"); tap(see("Remove")!!); until("them off it") { see("On stage") == null && see("Remove") == null }; tap(see("Close")!!)
        until("the poll") { see("Your poll is ready") != null }; tap(see("Start")!!); until("it running") { see("End poll") != null }; shot("host-poll")
        tap(see("Tools")!!); until("the toolbox") { see("Comment safety") != null }; shot("host-tools"); tap(see("Close")!!); until("it to close") { see("Comment safety") == null }
        tap(see("End live")!!); until("being asked") { see("Keep going") != null }; shot("host-end")
        tap(screen().last { it.text?.toString() == "End live" }); until("the end") { see("Nice work") != null && see("What you answered") != null }; shot("host-done")
        tools.runOnMainSync { activity.finish() }
    }

    /** Opens a live as someone watching. */
    private fun watch(): MainActivity {
        val live = given.getString("live"); assumeTrue("only with the local services", live != null)
        app.getSharedPreferences("orbit", Context.MODE_PRIVATE).edit().putString("auth_access", given.getString("token")).putString("auth_uid", given.getString("user"))
            .putString("auth_email", "viewer").putString("auth_refresh", "none").putString("handle", "viewer").putBoolean("onboarded", true).putBoolean("has_name", true).commit()
        tools.uiAutomation.executeShellCommand("input keyevent KEYCODE_WAKEUP").close(); tools.uiAutomation.executeShellCommand("wm dismiss-keyguard").close()
        val stream = runBlocking { LiveRepository.fetchStream(app, live!!) }; assertNotNull("the live can be read", stream)
        // The way the launcher opens Orbit, so that opening it again comes back to this one.
        val activity = tools.startActivitySync(app.packageManager.getLaunchIntentForPackage(app.packageName)!!.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)) as MainActivity
        until("the app itself") { see("Home") != null && see("Inbox") != null }
        tools.runOnMainSync { activity.state!!.liveRoom = stream }
        return activity
    }

    @Test
    fun watchesALive() {
        val activity = watch()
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

    /** Someone else's stage: the host's layouts, an invitation, a look at yourself, going on, leaving, and asking. */
    @Test
    fun goesOnStage() {
        val activity = watch()
        val width = app.resources.displayMetrics.widthPixels; val height = app.resources.displayMetrics.heightPixels
        // Each person's place says who stands there.
        fun place(name: String) = screen().firstOrNull { it.contentDescription?.toString()?.startsWith("$name, ") == true }
        fun at(name: String) = Rect().also { r -> place(name)?.getBoundsInScreen(r) }
        until("the guest below the host") { at("ben").let { it.top > height * 0.45 && it.left < width / 2 } }; SystemClock.sleep(6_000); shot("stage-spotlight")
        until("the two side by side") { at("ben").let { it.left >= width / 2 } }; SystemClock.sleep(3_000); shot("stage-side")
        until("only the host") { place("ben") == null }; SystemClock.sleep(2_000); shot("stage-full")
        until("both again") { place("ben") != null }; say("hello from Android")
        until("the invitation") { see("ama invited you on stage") != null }; SystemClock.sleep(2_000)
        assertNull("nothing opens by itself", see("Mic on")); shot("stage-invited"); tap(see("Get ready")!!)
        until("a look at themselves") { see("Mic on") != null && see("Camera on") != null }; SystemClock.sleep(8_000); shot("stage-check")
        // Live sound and picture are more than a software device can work through. A real phone has to try those.
        tap(see("Mic on")!!); until("the microphone off") { see("Mic off") != null }; tap(see("Camera on")!!); until("the camera off") { see("Camera off") != null }; shot("stage-silent")
        tap(screen().last { it.text?.toString() == "Go on stage" }); until("the stage") { see("Leave stage") != null && see("Unmute") != null && place("viewer") != null && place("ben") != null }; SystemClock.sleep(8_000); shot("stage-on")
        tap(see("Stage")!!); until("who is up here") { see("You're on stage") != null && see("Host") != null }; shot("stage-who"); tap(see("Close")!!); until("the room") { see("Host") == null }
        tap(see("Leave stage")!!); until("being off it") { see("Leave stage") == null && see("View") != null }; SystemClock.sleep(3_000); shot("stage-off")
        tap(see("Stage")!!); until("asking") { see("Ask to join") != null }; say("My aunt's recipe", "Ask to join")
        until("waiting") { see("You asked to join the stage") != null }; shot("stage-waiting")
        until("being let in") { see("You're next") != null && see("Join now") != null }; shot("stage-next"); tap(see("Not now")!!)
        until("the end") { see("That's the end") != null }
        tools.runOnMainSync { activity.finish() }
    }

    /** Watching somebody's way: less data, quiet feedback, sound only behind a locked screen, and Android's small window. The script presses the phone's own buttons. */
    @Test
    fun watchesTheirWay() {
        app.getSharedPreferences("orbit_live", Context.MODE_PRIVATE).edit().clear().commit()
        val activity = watch()
        until("the buttons") { see("React") != null && see("View") != null }; SystemClock.sleep(6_000); shot("watch-full")
        fun view(what: String) {
            tap(see("View")!!); until("the choices") { see("Watch your way") != null }
            until(what) { see(what) != null }; see(what)!!.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id); SystemClock.sleep(1_500); shot("watch-view"); tap(see(what)!!)
        }
        // Android calls a button that stays down checked.
        fun down() = screen().any { (it.isChecked || it.isSelected) && all(it).any { t -> t.text?.toString() == "Slower" } }
        until("the word for less data") { said("lighter now") != null }; view("Light"); SystemClock.sleep(1_000); tap(see("Close")!!); until("the room") { see("Watch your way") == null }; SystemClock.sleep(3_000); shot("watch-light")
        until("the word for quiet") { said("tell me quietly") != null }; tap(see("React")!!); until("the four") { see("Slower") != null }; tap(see("Slower")!!)
        until("it to be pressed") { down() }; shot("watch-react")
        until("the host's answer") { !down() }; shot("watch-heard")
        until("the word for sound") { said("just listen") != null }; view("Listen"); until("no picture") { see("Show the picture") != null }; SystemClock.sleep(2_000); shot("watch-listen")
        until("the phone unlocked again") { said("welcome back") != null }; tap(see("Show the picture")!!); until("the picture") { see("Show the picture") == null }; SystemClock.sleep(3_000)
        view("Small window"); SystemClock.sleep(8_000); shot("watch-small")
        until("Orbit in full again", 240) { said("in full again") != null }; shot("watch-back")
        until("the end", 240) { see("That's the end") != null }
        tools.runOnMainSync { activity.finish() }
    }

    /** Asks to be told about somebody's planned live, then plans, changes and calls off one of their own. */
    @Test
    fun plansALive() {
        val activity = watch()
        until("the live") { see("React") != null }
        tools.runOnMainSync { activity.state!!.liveRoom = null; activity.state!!.liveDiscoveryOpen = true }
        until("what is coming") { see("Starting soon") != null && see("Remind me") != null }; shot("plans-list"); tap(see("Remind me")!!)
        until("the reminder") { see("Reminder on") != null }; shot("plans-reminded")
        until("the word to go on") { see("Rice, part 3") != null }
        tap(see("Go LIVE")!!); until("the setup") { see("Schedule") != null }; tap(see("Schedule")!!); until("the times") { see("Another time") != null }
        val words = android.os.Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "Planned on Android") }
        until("the title to go in") { screen().filter { it.isEditable }.any { it.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, words) } }
        val first = screen().mapNotNull { it.text?.toString() }.first { it.startsWith("Tomorrow, ") }
        tap(see(first)!!); SystemClock.sleep(1_500); shot("plans-sheet"); val save = "Schedule for $first"
        see(save)!!.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id); SystemClock.sleep(1_000); tap(see(save)!!)
        until("the sheet to close") { see("Another time") == null }; SystemClock.sleep(1_500); shot("plans-setup")
        tap(see("Schedule")!!); until("what is planned") { screen().any { it.text?.toString()?.startsWith("Planned for Tomorrow") == true } }; shot("plans-change")
        until("the word to call it off", 240) { screen().any { it.text?.toString()?.contains("1 person wants to be told") == true } || run { tap(see("Close")!!); SystemClock.sleep(3_000); tap(see("Schedule")!!); SystemClock.sleep(3_000); false } }
        see("Cancel this schedule")!!.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id); SystemClock.sleep(1_000); tap(see("Cancel this schedule")!!)
        until("a second look") { see("Cancel this live?") != null }; shot("plans-cancel"); tap(see("Cancel it")!!); until("it to be gone") { see("Another time") == null }
        tools.runOnMainSync { activity.finish() }
    }
}
