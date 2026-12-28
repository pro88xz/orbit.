package com.devbangs.orbit

import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The menu on a video, against the real rules on this computer. Run it like AgesOnDeviceTest, with
 *   ADB=adb supabase/tests/live-stack/run.sh delete.mjs
 */
@RunWith(AndroidJUnit4::class)
class DeleteOnDeviceTest : HandsOn("delete") {
    private fun hold() { val m = app.resources.displayMetrics; press(m.widthPixels * 0.45f, m.heightPixels * 0.4f, 1200) }
    private fun menu(on: String) { until("the video $on") { see(on) != null }; SystemClock.sleep(1500); hold(); until("the menu") { see("Not interested") != null || see("Delete video") != null } }

    @Test
    fun theMenuAsksAndThenDoesIt() {
        val mak = given("mak"); val fan = given("fan"); assumeTrue("only with the local services", mak != null && fan != null)
        wake()
        open(mak!!, "mak")
        menu("second video"); shot("menu")
        assertTrue("nobody messages themselves", see("Message mak") == null && see("Mute") == null)
        tap("Delete video"); until("the question") { see("Delete this video?") != null }; shot("ask")
        tap("Keep it"); until("the video, still there") { see("Delete this video?") == null && see("second video") != null }
        menu("second video"); tap("Delete video"); until("the question") { see("Delete this video?") != null }; press(screen().first { it.text?.toString() == "Delete" })
        until("the next video") { see("first video") != null && see("second video") == null }; shot("after")

        // Mute and Block used to close the menu together with their own question.
        open(fan!!, "fan")
        menu("first video"); assertTrue("not theirs to delete", see("Delete video") == null)
        tap("Mute"); until("the question about muting") { words().any { it.startsWith("Mute") && it.contains("mak") } }; shot("mute")
        press(screen().last { it.text?.toString() == "Mute" }); until("it to go") { see("first video") == null }
        assertTrue(SafetyStore.isMuted(app, "mak"))
        close(); prefs.edit().clear().commit()
    }
}
