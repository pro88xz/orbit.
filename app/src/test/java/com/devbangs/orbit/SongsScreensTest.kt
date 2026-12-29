package com.devbangs.orbit

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Taps through the song list and the part, the way a person would. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h774dp-port-xhdpi")
class SongsScreensTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private var words by mutableStateOf(""); private var shelf by mutableStateOf(SongShelf.All); private var song by mutableStateOf<Song?>(null)
    private var allowed by mutableStateOf(true); private var stuck by mutableStateOf(false); private var busy by mutableStateOf(false); private var all by mutableStateOf<List<Song>?>(Sample.songs)
    private val did = ArrayList<String>()

    private fun list() {
        rule.setContent { Themed(true) { SongsPage(allowed, stuck, all, words, shelf, song, song != null, { 12_000 }, busy, { words = it }, { shelf = it }, { did += "allow" }, { song = it; did += "listen" }, { did += "seek" }, { did += "use ${it.title}" }, { did += "file" }, { did += "close" }) } }
        rule.waitForIdle()
    }
    private fun many(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().size

    @Test
    fun nothingIsChosenBeforeItIsHeard() {
        list(); assertEquals(0, many("Use it"))
        rule.onNodeWithText("Copper Wire").performClick(); rule.waitForIdle(); assertEquals("a tap on a song plays it", listOf("listen"), did)
        rule.onNodeWithText("Use it").performClick(); assertEquals(listOf("listen", "use Copper Wire"), did); assertEquals("where it is and how long it is", 1, many("00:12 of 02:47"))
    }

    @Test
    fun searchingAndClearing() {
        list(); rule.onNodeWithContentDescription("Search songs and artists").performTextInput("quist"); rule.waitForIdle()
        assertEquals(1, many("Copper Wire")); assertEquals(0, many("Harmattan"))
        rule.onNodeWithContentDescription("Clear the search").performClick(); rule.waitForIdle(); assertEquals("", words); assertEquals(1, many("Harmattan"))
        rule.onNodeWithContentDescription("Search songs and artists").performTextInput("zzz"); rule.waitForIdle(); assertEquals(1, many("Nothing called \u201Czzz\u201D")); assertEquals("a file can still be picked", 1, many("Pick a file instead"))
    }

    @Test
    fun askingAndBeingRefused() {
        allowed = false; all = null; list(); rule.onNodeWithText("Show my music").performClick(); rule.onNodeWithText("Pick one file instead").performClick(); assertEquals(listOf("allow", "file"), did)
        stuck = true; rule.waitForIdle(); assertEquals("Android has stopped asking, so its settings are the way", 1, many("Open phone settings")); assertEquals(0, many("Show my music"))
    }

    @Test
    fun recordingsShowOnlyWhenThereAreSome() {
        list(); rule.onNodeWithText("Recordings").performClick(); rule.waitForIdle(); assertEquals(1, many("Voice 004")); assertEquals(0, many("Copper Wire"))
        shelf = SongShelf.All; all = Sample.songs.filter { !it.recording }; rule.waitForIdle(); assertEquals(0, many("Recordings"))
    }

    @Test
    fun whileItIsBeingAddedThereIsNoSecondOne() {
        song = Sample.songs[0]; busy = true; list(); rule.onNodeWithContentDescription("Back").performClick(); assertEquals("no way out half way", emptyList<String>(), did)
        rule.onNodeWithContentDescription("Pause").assertIsNotEnabled()
    }

    @Test
    fun thePartIsMovedAndUsed() {
        var from = -1L; var used = 0; var shape by mutableStateOf<SoundShape?>(null); var sound by mutableStateOf(AddedSound("a", "Harmattan", 214_000, 0.5f, 10_000))
        rule.setContent { Themed(true) { PartPage(sound, 18_000, shape, true, { 3_000 }, { m -> Box(m) }, { from = it; sound = sound.copy(fromMs = it) }, {}, { used++ }, {}) } }; rule.waitForIdle()
        rule.onNodeWithText("Strongest part").assertIsNotEnabled(); assertEquals(1, many("00:10 to 00:28"))
        shape = Sample.shape(214_000); rule.waitForIdle(); rule.onNodeWithText("Strongest part").performClick(); rule.waitForIdle(); assertTrue("$from", from in 39_000..82_000)
        rule.onNodeWithContentDescription("Where the part starts").performSemanticsAction(SemanticsActions.SetProgress) { it(999_999f) }; rule.waitForIdle(); assertEquals("never past the end", 196_000L, from)
        rule.onNodeWithContentDescription("Where the part starts").performSemanticsAction(SemanticsActions.SetProgress) { it(20_000f) }; rule.waitForIdle()
        rule.onNodeWithContentDescription("Where the part starts").performTouchInput { swipeLeft() }; rule.waitForIdle(); assertTrue("pulling the song left goes further into it: $from", from in 30_000..45_000)
        rule.onNodeWithText("Use it").performClick(); assertEquals(1, used)
    }

    @Test
    fun aPartOfAnyLength() {
        var part by mutableStateOf(SongPart(20_000, 30_000, 214_000)); var shape by mutableStateOf<SoundShape?>(null); var settled = 0; val did = ArrayList<String>()
        rule.setContent { Themed(true) { SongPartPage("Harmattan", part, shape, true, { 21_000 }, false, { p, done -> part = p; if (done) settled++ }, { did += "play" }, { did += "use" }, { did += "other" }, { did += "back" }) } }; rule.waitForIdle()
        val near = { rule.onNodeWithContentDescription("Where the part starts") }
        val all = { rule.onNodeWithContentDescription("How long the part is") }
        rule.onNodeWithText("60s").performClick(); rule.waitForIdle(); assertEquals(SongPart(20_000, 60_000, 214_000), part)
        rule.onNodeWithText("3 min").performClick(); rule.waitForIdle(); assertEquals("as much as the camera takes", SongPart(20_000, 180_000, 214_000), part)
        rule.onNodeWithText("30s").performClick(); rule.waitForIdle(); settled = 0
        // Pulling the right end of the frame in the whole song: from half a minute to well over a minute in one go.
        val per = { w: Float -> w / 214_000 }
        all().performTouchInput { val m = 10.dp.toPx(); val x = m + 50_000 * per(width - 2 * m); down(Offset(x, centerY)); repeat(10) { moveBy(Offset(12.dp.toPx(), 0f)) }; up() }; rule.waitForIdle()
        assertEquals("the start stays where it is", 20_000L, part.fromMs); assertTrue("$part", part.forMs in 90_000..115_000); assertEquals("heard once, when the finger lifts", 1, settled)
        val wide = part
        near().performTouchInput { down(Offset(width * 0.16f, centerY)); repeat(8) { moveBy(Offset(8.dp.toPx(), 0f)) }; up() }; rule.waitForIdle()
        assertEquals("now the end stays", wide.toMs, part.toMs); assertTrue("$part", part.fromMs > wide.fromMs + 5_000)
        val was = part; near().performTouchInput { down(center); repeat(8) { moveBy(Offset(-8.dp.toPx(), 0f)) }; up() }; rule.waitForIdle()
        assertEquals("the same length, further on", was.forMs, part.forMs); assertTrue("$part", part.fromMs > was.fromMs)
        shape = Sample.shape(214_000); rule.waitForIdle(); rule.onNodeWithText("Strongest part").performClick(); rule.waitForIdle(); assertTrue("the loud minute: $part", part.fromMs in 39_000..41_000 && part.toMs in 99_000..101_000)
        rule.onNodeWithText("Use it").performClick(); rule.onNodeWithText("Another song").performClick(); rule.onNodeWithContentDescription("Pause").performClick(); assertEquals(listOf("use", "other", "play"), did)
    }
}
