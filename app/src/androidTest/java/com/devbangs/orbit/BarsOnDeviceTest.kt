package com.devbangs.orbit

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Whether the phone's own clock and buttons can be seen on Orbit, on a real Android in light mode. SystemBarsTest checks
 * every screen, but only a device draws the bars. Pictures go to the app's external cache.
 */
@RunWith(AndroidJUnit4::class)
class BarsOnDeviceTest {
    private val tools = InstrumentationRegistry.getInstrumentation()
    private val app = tools.targetContext

    private fun size(name: String) = app.resources.getIdentifier(name, "dimen", "android").takeIf { it > 0 }?.let(app.resources::getDimensionPixelSize) ?: 0

    /** The difference between the darkest and the brightest there. Something that can be seen makes one. */
    private fun contrast(b: Bitmap, from: Int, to: Int): Float {
        var low = 1f; var high = 0f
        for (y in from until to step 2) for (x in 0 until b.width step 2) { val l = android.graphics.Color.luminance(b.getPixel(x, y)); if (l < low) low = l; if (l > high) high = l }
        return (high + 0.05f) / (low + 0.05f)
    }

    @Test
    fun theyCanBeSeenInLightMode() {
        val prefs = app.getSharedPreferences("orbit", Context.MODE_PRIVATE)
        prefs.edit().clear().putString("auth_email", "a@b.c").putString("auth_uid", "me").putString("auth_access", "x").putString("handle", "ama.k").putString("profile_name", "Ama")
            .putBoolean("onboarded", true).putBoolean("has_name", true).commit()
        ThemeMode.save(app, ThemeMode.Light)
        tools.uiAutomation.executeShellCommand("input keyevent KEYCODE_WAKEUP").close(); tools.uiAutomation.executeShellCommand("wm dismiss-keyguard").close()
        val activity = tools.startActivitySync(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) as MainActivity
        SystemClock.sleep(15_000)
        val clip = Uri.fromFile(File(app.cacheDir, "nothing.mp4")); val problems = ArrayList<String>()
        fun scene(name: String, set: OrbitState.() -> Unit) {
            tools.runOnMainSync { val s = activity.state!!; s.dropPicked(); s.createOpen = false; s.writingPost = false; s.captionsOpen = false; s.settingsOpen = false; s.publicProfileHandle = null; s.commentsFor = null; s.set() }
            SystemClock.sleep(6_000)
            val b = tools.uiAutomation.takeScreenshot().copy(Bitmap.Config.ARGB_8888, false)
            File(app.externalCacheDir, "bars-$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            // Three buttons are faint on purpose on some phones. Invisible ones measure 1.0 to 1.3.
            val buttons = contrast(b, b.height - size("navigation_bar_height") + 4, b.height - 4); val clock = contrast(b, 4, size("status_bar_height") - 4)
            if (buttons < 3f) problems += "$name: the buttons can't be seen ($buttons)"
            if (clock < 3f) problems += "$name: the clock can't be seen ($clock)"
        }
        scene("home") { tab = 0 }
        scene("editor") { tab = 3; createOpen = true; startEditing(clip) }
        scene("captions") { createOpen = true; startEditing(clip); editing = false; captionsOpen = true }
        scene("words") { createOpen = true; writingPost = true }
        scene("posting") { createOpen = true; startEditing(clip); editing = false }
        scene("profile") { tab = 3 }
        scene("settings") { tab = 3; settingsOpen = true }
        tools.runOnMainSync { activity.finish() }
        prefs.edit().clear().commit()
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }
}
