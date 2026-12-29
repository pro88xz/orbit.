package com.devbangs.orbit

import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A video goes all the way: sent off by its maker, looked at by a reviewer, met by somebody in Discover, and counted.
 * Against the real rules on this computer. Run it like AgesOnDeviceTest, with one of the test videos. An emulator can't play
 * every video, and one that doesn't play is never counted:
 *   VIDEO=$PWD/app/src/androidTest/assets/page_green.mp4 ADB=adb supabase/tests/live-stack/run.sh promote.mjs
 * With FROM=feed the video is already out, and only meeting it and its results are tried.
 */
@RunWith(AndroidJUnit4::class)
class PromoteOnDeviceTest : HandsOn("promote") {
    private fun you() { until("the tabs") { see("Inbox") != null && see("You") != null }; SystemClock.sleep(800); press(screen().last { (it.text ?: it.contentDescription)?.toString() == "You" }) }
    private fun swipeUp() { val m = app.resources.displayMetrics; tools.uiAutomation.executeShellCommand("input swipe ${m.widthPixels / 2} ${m.heightPixels * 3 / 4} ${m.widthPixels / 2} ${m.heightPixels / 4} 260").close(); SystemClock.sleep(1_800) }

    @Test
    fun aVideoGoesFurther() {
        val mak = given("mak"); val fan = given("fan"); val rev = given("rev"); assumeTrue("only with the local services", mak != null && fan != null && rev != null)
        wake()
        if (InstrumentationRegistry.getArguments().getString("from") != "feed") sendIt(mak!!, fan!!, rev!!)
        meetIt(mak!!, fan!!)
        close(); prefs.edit().clear().commit()
    }

    private fun sendIt(mak: Pair<String, String>, fan: Pair<String, String>, rev: Pair<String, String>) {
        // Somebody has to have been there, or there is nobody to count.
        open(fan, "fan"); until("Discover", 240) { see("Ordinary") != null }; SystemClock.sleep(6_000); assertTrue("nothing is promoted yet", see("Promoted") == null)

        open(mak, "mak"); you(); tap("Take it further"); until("the videos") { see("Which one goes further?") != null }; shot("1-deck")
        press(screen().last { it.text?.toString() == "Take it further" }); until("who it can reach") { see("could see it") != null }; shot("2-aim")
        assertTrue("the one person who came is counted: ${words()}", see("person could see it") != null)
        tap("Sierra Leone"); tap("Just watch"); tap("See your profile"); until("the last choice") { see("Follow you") != null }; shot("3-country")
        tap("See how it looks"); until("the preview") { see("Hold to launch") != null }; SystemClock.sleep(1_500); shot("4-look")
        press(see("Hold to launch")!!); SystemClock.sleep(1_500); assertTrue("a tap doesn't send it", see("Hold to launch") != null && see("On its way") == null)
        SystemClock.sleep(3_000); press(see("Hold to launch")!!, 3_000); until("it to be sent") { see("On its way") != null }; SystemClock.sleep(2_500); shot("5-sent")
        tap("See how it's going"); until("that it waits") { see("Being checked") != null }; shot("6-check")

        open(rev, "rev"); you(); tap("Settings"); until("Settings") { see("Account standing") != null }; repeat(6) { if (see("Review reports") == null) swipeUp() }; tap("Review reports"); tap("Promote 1"); until("the video that waits") { see("Wants to promote a video") != null }; shot("7-review")
        tap("Promote it"); until("nothing to wait") { see("No videos waiting") != null }
    }

    private fun meetIt(mak: Pair<String, String>, fan: Pair<String, String>) {
        open(fan, "fan"); until("Discover", 240) { see("Ordinary") != null }
        var turns = 0
        while (see("Promoted by mak") == null && turns < 12) { swipeUp(); turns++ }
        shot("8-feed"); assertTrue("it came after $turns, and never first: ${words()}", see("Promoted by mak") != null && turns >= 3)
        SystemClock.sleep(6_000); press(screen().first { it.text?.toString() == "Follow" }); until("the button to go") { screen().none { it.text?.toString() == "Follow" } }; SystemClock.sleep(3_000)

        open(mak, "mak"); you(); until("what came of it") { see("+1 new follower") != null }; shot("9-card")
        tap("+1 new follower"); until("the results") { see("Day by day") != null }; assertTrue(see("Day 1 of 3") != null); shot("10-results")
        assertEquals(1 to 1, Launches.mine!!.single().let { it.people to it.follows })
    }
}
