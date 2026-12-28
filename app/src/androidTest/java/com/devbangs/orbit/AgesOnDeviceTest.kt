package com.devbangs.orbit

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Goes through the age step the way people do, typing and tapping, against the real rules on this computer:
 *   gradle assembleDebug assembleDebugAndroidTest -Porbit.emulator -Porbit.server=http://10.0.2.2:8900, install both, then
 *   ADB=adb supabase/tests/live-stack/run.sh ages.mjs
 */
@RunWith(AndroidJUnit4::class)
class AgesOnDeviceTest : HandsOn("age") {
    @Test
    fun twoPeopleAreAsked() {
        val teen = given("teen"); val kid = given("kid"); assumeTrue("only with the local services", teen != null && kid != null)
        wake()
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
