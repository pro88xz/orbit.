package com.devbangs.orbit

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A forgotten password, from the first screen to the feed. Run it like AgesOnDeviceTest, with
 *   ADB=adb supabase/tests/live-stack/run.sh code.mjs
 */
@RunWith(AndroidJUnit4::class)
class CodeOnDeviceTest : HandsOn("code") {
    @Test
    fun aForgottenPassword() {
        assumeTrue("only with the local services", given("ama") != null)
        wake(); prefs.edit().clear().commit(); start()
        tap("I already have an account"); tap("Forgot password"); until("the question") { see("We send you a code") != null }; shot("ask")
        type("ama@example.com"); tap("Send me a code"); until("where to type it") { see("Check your") != null }
        type("111111", "a brand new one"); shot("code"); tap("Save and sign in"); until("that the code is wrong") { see("That code doesn't work") != null }; shot("wrong")
        type("482913"); tap("Save and sign in"); until("the feed") { see("Discover") != null }; shot("in")
        assertEquals("ama@example.com", Auth.email(app)); assertEquals("ama", prefs.getString("handle", null))
        close(); prefs.edit().clear().commit()
    }
}
