package com.devbangs.orbit

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The phone's own clock and buttons are drawn over Orbit. Dark ones vanished on the black editor when the phone was in
 * light mode. So every screen is drawn here, and what is really behind them is held against the colour they are given.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w393dp-h852dp-port-hdpi")
class SystemBarsTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private val clip = Uri.fromFile(File("/nowhere/clip.mp4"))
    private val live get() = LiveLogic.parseStream(org.json.JSONObject().put("id", "s").put("host_id", "h").put("host_handle", "ama").put("room_name", "r"))

    private fun start(signedIn: Boolean) {
        rule.activity.getSharedPreferences("orbit", Context.MODE_PRIVATE).edit().clear().apply {
            if (signedIn) putString("auth_email", "a@b.c").putString("auth_uid", "me").putString("auth_access", "x").putString("profile_name", "Ama").putBoolean("has_name", true)
        }.putString("handle", "ama.k").putBoolean("onboarded", true).commit()
        Net.pretend(false)
    }

    private fun state(tab: Int, change: OrbitState.() -> Unit) = OrbitState().apply {
        posts = Sample.posts; yourOrbitPosts = Sample.posts; friends = Sample.people; friendsPosts = Sample.posts
        yourOrbitReady = true; friendsReady = true; loadState = 2; this.tab = tab; change()
    }

    /** How bright the top and the bottom edge are, from 0 to 1. */
    private fun edges(b: Bitmap): Pair<Float, Float> {
        val high = (24 * rule.activity.resources.displayMetrics.density).toInt()
        fun strip(from: Int): Float {
            var sum = 0f; var n = 0
            for (y in from until from + high step 3) for (x in 0 until b.width step 5) { sum += android.graphics.Color.luminance(b.getPixel(x, y)); n++ }
            return sum / n
        }
        return strip(0) to strip(b.height - high)
    }

    private fun check(name: String, tab: Int = 0, signedIn: Boolean = true, themedDark: Boolean = false, change: OrbitState.() -> Unit = {}) {
        start(signedIn)
        val s = state(tab, change)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CompositionLocalProvider(LocalOrbitWindow provides rememberOrbitWindow(), LocalCommentStage provides remember { CommentStage() }) {
                Themed(themedDark) { Box(Modifier.fillMaxSize().background(OrbitTheme.colors.bg)) { OrbitShell(s, signedIn, themedDark) { OrbitScreen(s, it, signedIn) } } }
            }
        }
        repeat(8) { rule.mainClock.advanceTimeBy(300); org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(30) }
        val picture = rule.onRoot().captureToImage().asAndroidBitmap()
        File(if (File("src/main").isDirectory) "build/screens" else "app/build/screens").apply { mkdirs() }
            .let { File(it, "bars-$name.png").outputStream().use { o -> picture.compress(Bitmap.CompressFormat.PNG, 100, o) } }
        val (top, bottom) = edges(picture)
        val said = s.barShades(signedIn, themedDark, commentsBeside = false, gate = false)
        assertEquals("$name: the clock (it stands on $top)", top < 0.4f, said.top)
        assertEquals("$name: the phone's buttons (they stand on $bottom)", bottom < 0.4f, said.bottom)
    }

    @Test fun home() = check("home")
    @Test fun friends() = check("friends", 1)
    @Test fun inbox() = check("inbox", 2)
    @Test fun you() = check("you", 3)
    @Test fun youSignedOut() = check("you-out", 3, signedIn = false)
    @Test fun friendsSignedOut() = check("friends-out", 1, signedIn = false)
    @Test fun someoneElse() = check("other") { publicProfileHandle = "kofi.films" }
    @Test fun search() = check("search") { searchOpen = true }
    @Test fun settings() = check("settings", 3) { settingsOpen = true }
    @Test fun following() = check("following", 3) { followingListOpen = true }
    @Test fun player() = check("player", 3) { profilePlayerPosts = Sample.posts }
    @Test fun lives() = check("lives") { liveDiscoveryOpen = true }
    @Test fun studio() = check("studio") { liveStudioOpen = true }
    @Test fun room() = check("room", 2) { liveRoom = live }
    @Test fun camera() = check("camera", 3) { createOpen = true }
    @Test fun drafts() = check("drafts", 3) { createOpen = true; draftsOpen = true }
    @Test fun editor() = check("editor", 3) { createOpen = true; startEditing(clip) }
    @Test fun editorInDarkMode() = check("editor-dark", 3, themedDark = true) { createOpen = true; startEditing(clip) }
    @Test fun captions() = check("captions", 3) { createOpen = true; startEditing(clip); editing = false; captionsOpen = true }
    @Test fun posting() = check("posting", 3) { createOpen = true; startEditing(clip); editing = false }
    @Test fun writing() = check("writing", 3) { createOpen = true; writingPost = true }
    @Test fun writingAgain() = check("writing-again", 3) { createOpen = true; startEditing(clip); editing = false; writingPost = true }
    @Test fun layout() = check("layout", 3) { createOpen = true; layoutOpen = true }
    @Test fun captionsLater() = check("captions-later", 3) { captioning = Sample.posts.first() }
    @Test fun comments() = check("comments") { comments[posts[0].key] = mutableStateListOf<OrbitComment>().apply { addAll(Sample.comments()) }; commentsFor = posts[0] }

    @Test
    fun aCoverOnlyDarkensTheTop() {
        val s = state(3) { coverUnderStatus = true }
        assertEquals("light buttons on a light page can't be seen either", BarShades(top = true, bottom = false), s.barShades(true, themedDark = false, commentsBeside = false, gate = false))
        s.publicProfileHandle = "kofi"; assertEquals(BarShades(top = true, bottom = false), s.barShades(true, themedDark = false, commentsBeside = false, gate = false))
        s.publicProfileHandle = null; s.editingProfile = true; assertEquals(BarShades(top = false, bottom = false), s.barShades(true, themedDark = false, commentsBeside = false, gate = false))
    }

    @Test
    fun pagesBeforeTheAppAreAlwaysDark() = assertEquals(BarShades(top = true, bottom = true), state(2) { authOpen = true }.barShades(false, themedDark = false, commentsBeside = false, gate = true))

    @Test
    fun loggingInRaisesALightSheet() = assertTrue(state(0) { authOpen = true }.barShades(false, themedDark = false, commentsBeside = false, gate = false).let { it.top && !it.bottom })
}
