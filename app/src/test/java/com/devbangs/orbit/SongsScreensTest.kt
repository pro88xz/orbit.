package com.devbangs.orbit

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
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
        song = Sample.songs[0]; busy = true; list(); assertEquals("no way out half way", 0, rule.onAllNodesWithContentDescription("Back").fetchSemanticsNodes().size)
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
}
