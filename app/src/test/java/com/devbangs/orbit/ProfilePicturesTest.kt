package com.devbangs.orbit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ProfilePicturesTest {
    @get:Rule val rule = createComposeRule()
    private val app: Context get() = ApplicationProvider.getApplicationContext()
    private fun plain(colour: Int) = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(colour) }
    private var away = false
    private val asked = ArrayList<Pair<String, CompletableDeferred<String?>>>()
    private fun pictures() = ProfilePictures({ _, _, t -> CompletableDeferred<String?>().also { asked += t to it }.await() }, { away })
    private fun settle(until: () -> Boolean) { val end = System.currentTimeMillis() + 8000; while (!until() && System.currentTimeMillis() < end) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50)); Thread.sleep(5) }; assertTrue("never settled", until()) }
    private fun left(account: String) = File(app.noBackupFilesDir, "pictures-waiting/${VideoThumbs.sha256(account)}").list().orEmpty().toList()

    @Test
    fun aChosenPhotoShowsAtOnceAndIsSavedBehindIt() {
        val p = pictures(); p.choose(app, "u1", "ama", "avatar", plain(Color.RED))
        val here = p.shown("avatar", "https://x/old"); assertTrue(here.startsWith("here:")); assertEquals(Color.RED, HeldPictures.of(here)!!.getPixel(5, 5))
        assertEquals("everywhere in the app", here, Avatars.url("ama")); assertEquals("the cover is left alone", "https://x/c", p.shown("cover", "https://x/c"))
        settle { asked.size == 1 }; assertEquals(ProfilePictures.Step.Saving, p.step)
        asked[0].second.complete("https://x/new?v=2"); settle { p.step == null }
        assertEquals("an old answer doesn't bring the old photo back", "https://x/new?v=2", p.shown("avatar", "https://x/old"))
        assertEquals("nothing to download", Color.RED, HeldPictures.of("https://x/new?v=2")!!.getPixel(5, 5)); assertNull(HeldPictures.of(here))
        assertEquals("https://x/new?v=2", Avatars.url("ama")); settle { left("u1").isEmpty() }
        p.heard(System.currentTimeMillis() - 60_000); assertEquals("https://x/new?v=2", p.shown("avatar", "https://x/old"))
        p.heard(System.currentTimeMillis() + 60_000); assertEquals("later the server's word counts", "https://x/third", p.shown("avatar", "https://x/third"))
    }

    @Test
    fun withoutAConnectionItWaitsAlsoAfterOrbitWasClosed() = runBlocking {
        away = true; val p = pictures(); p.choose(app, "u2", "ben", "cover", plain(Color.BLUE))
        settle { p.step == ProfilePictures.Step.Waiting }; assertTrue(asked.isEmpty()); assertEquals(listOf("cover.jpg"), left("u2"))
        val again = pictures(); again.resume(app, "u2", "ben")
        assertTrue(Color.blue(HeldPictures.of(again.shown("cover", ""))!!.getPixel(5, 5)) > 200); assertEquals(ProfilePictures.Step.Waiting, again.step)
        away = false; again.resume(app, "u2", "ben"); settle { asked.size == 1 }; again.resume(app, "u2", "ben"); assertEquals("sent once", 1, asked.size)
        asked[0].second.complete("https://x/c?v=1"); settle { again.step == null && left("u2").isEmpty() }; assertEquals("https://x/c?v=1", again.shown("cover", ""))
    }

    @Test
    fun theLastOneChosenWins() {
        val p = pictures(); p.choose(app, "u3", "cal", "avatar", plain(Color.RED)); settle { asked.size == 1 }
        p.choose(app, "u3", "cal", "avatar", plain(Color.GREEN)); settle { asked.size == 2 }
        asked[1].second.complete("https://x/green"); settle { p.step == null }
        asked[0].second.complete("https://x/red"); shadowOf(Looper.getMainLooper()).idle(); assertEquals("https://x/green", p.shown("avatar", ""))
    }

    @Test
    fun whatCannotBeSavedIsTakenBackAndSaid() {
        val p = pictures(); p.choose(app, "u4", "dee", "avatar", plain(Color.RED))
        repeat(3) { n -> settle { asked.size == n + 1 }; asked[n].second.complete(null) }
        settle { p.step == null }; assertEquals("the one people really see", "https://x/old", p.shown("avatar", "https://x/old")); settle { left("u4").isEmpty() }; assertEquals("", Avatars.url("dee"))
    }

    @Test
    fun nobodySeesWhatSomebodyElseChose() = runBlocking {
        away = true; val p = pictures(); p.choose(app, "u5", "eli", "avatar", plain(Color.RED)); settle { left("u5").isNotEmpty() }
        p.resume(app, "u6", "fay"); assertEquals("", p.shown("avatar", "")); assertNull(p.step)
        p.resume(app, "u5", "eli"); assertTrue("it still waits for the one who chose it", p.shown("avatar", "").startsWith("here:"))
    }

    /** The mistake people saw: a new address, and the old picture stayed. */
    @Test
    fun aNewVersionReplacesThePictureAndNobodyWearsAnothersFace() {
        var url by mutableStateOf("")
        rule.setContent { Box(Modifier.size(60.dp)) { if (url.isNotBlank()) RemotePicture(url, Modifier.size(60.dp).testTag("picture")) } }
        fun seen(): Int? { rule.waitForIdle(); return if (rule.onAllNodesWithTag("picture").fetchSemanticsNodes().isEmpty()) null else rule.onNodeWithTag("picture").captureToImage().toPixelMap()[20, 20].toArgb() }
        repeat(15) { n ->
            HeldPictures.hold("https://p/$n/avatar?v=1", plain(Color.RED)); HeldPictures.hold("https://p/$n/avatar?v=2", plain(Color.GREEN))
            url = "https://p/$n/avatar?v=1"; assertEquals(Color.RED, seen())
            url = "https://p/$n/avatar?v=2"; assertEquals("the new one", Color.GREEN, seen())
            url = "https://p/$n/avatar?v=3"; assertEquals("it stays while the next one loads", Color.GREEN, seen())
            url = "https://p/somebody/$n?v=1"; assertNull("but never on somebody else", seen())
        }
    }
}
