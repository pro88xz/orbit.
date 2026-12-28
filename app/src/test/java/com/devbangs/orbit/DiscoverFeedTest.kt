package com.devbangs.orbit

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Discover's choices change the list under somebody's finger. The video they are watching must not move because of it. */
@RunWith(RobolectricTestRunner::class)
class DiscoverFeedTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val app: android.content.Context get() = ApplicationProvider.getApplicationContext()
    // Without an address, so nothing here starts a player.
    private fun post(i: Int) = FeedPost("h$i", "", "", "", "0", "0", id = "id$i", topic = if (i % 2 == 0) "music" else "news", reason = "latest")
    private val state = OrbitState().apply { posts = (0..7).map(::post); loadState = 2; feed = 2 }

    @Before fun alone() { Net.pretend(false); Discover.forget(app); Discover.open(app) }
    @After fun clean() = Discover.forget(app)

    private fun step() { rule.mainClock.advanceTimeBy(100); org.robolectric.shadows.ShadowLooper.idleMainLooper() }
    /** In steps, because a list is laid out between two frames and not during one. [there] can take a few more on a busy computer, and never arriving is what fails. */
    private fun settle(there: () -> Boolean = { true }) { repeat(8) { step() }; var more = 0; while (!there() && more++ < 60) { step(); Thread.sleep(5) }; if (more > 0) println("DiscoverFeedTest: $more more steps"); repeat(2) { step() } }
    private fun at() = state.discover.at?.removePrefix("h")?.substringBefore('|')
    private fun show() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            CompositionLocalProvider(LocalOrbitWindow provides rememberOrbitWindow(), LocalCommentStage provides CommentStage()) {
                OrbitTheme(true) { Box { FeedPager(state, state.posts, discover = true); Notice.Host() } }
            }
        }
        settle()
    }

    @Test
    fun aChoiceAndItsUndoLeadBackToTheSameVideo() {
        show(); assertEquals("0", at())
        rule.runOnUiThread { state.startKey = post(3).key }; settle { at() == "3" }; assertEquals("asked for by name", "3", at()); assertNull(state.startKey)

        // Two videos before this one go, and this one stays on screen.
        rule.runOnUiThread { Discover.choose(app, state, null, Choice.video("id0", true), Choice.video("id2", true)) }; settle()
        assertEquals(listOf("id1", "id3"), state.posts.take(2).map { it.id }); assertEquals("3", at())

        // The one on screen goes, so the next one takes its place. Undo brings it back, and them to it.
        rule.runOnUiThread { Discover.choose(app, state, "Hidden", Choice.video("id3", true)) }; settle { at() == "4" }; assertEquals("4", at())
        rule.onNodeWithText("Undo").performClick(); settle { at() == "3" }
        assertEquals("id3", state.posts[1].id); assertEquals("back on the video it was about", "3", at())
    }

    @Test
    fun theReasonIsOnlySaidWhenItMeansSomething() {
        state.posts = listOf(post(1).copy(aiMade = true, reason = "follow")); show()
        rule.onNodeWithText("You follow h1").assertExists(); rule.onNodeWithText("AI-made").assertExists()
        rule.runOnUiThread { state.posts = listOf(post(1).copy(reason = "topic")) }; settle()
        rule.onNodeWithText("Recent in News").assertDoesNotExist()
    }

    @Test
    fun aVideoNobodyHasReactedToShowsNoZero() {
        state.posts = listOf(post(1).copy(viewCount = 2, views = "2")); show()
        listOf("Like", "Comment", "Share", "Save").forEach { rule.onNodeWithText(it).assertExists() }
        rule.onNodeWithText("0").assertDoesNotExist(); rule.onNodeWithText("2 views").assertDoesNotExist()
    }

    @Test
    fun aHashtagOpensItsVideosAndNotTheCaption() {
        state.posts = listOf(post(1).copy(description = "#tech")); show()
        rule.onNode(androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.LinkTestMarker), useUnmergedTree = true).performClick(); settle { state.searchOpen }
        assertEquals(true, state.searchOpen); assertEquals("#tech", state.searchText)
    }

    @Test
    fun thePhotoOfSomebodyLiveLeadsToTheirLive() {
        val live = Sample.live("h1"); state.posts = listOf(post(1)); state.liveCatalog = listOf(live); show()
        rule.onNodeWithText("LIVE").performClick(); settle { state.liveRoom != null }
        assertEquals(live, state.liveRoom); assertEquals("as somebody watching", false, state.liveAsHost)
        rule.runOnUiThread { state.liveRoom = null; state.livesReachable = false }; settle()
        rule.onNodeWithText("LIVE").assertDoesNotExist()
    }

    @Test
    fun newVideosArriveAfterTheOneOnScreen() {
        show(); rule.runOnUiThread { state.startKey = post(2).key }; settle { at() == "2" }
        rule.runOnUiThread { state.posts = FeedOrder.merge(state.posts, listOf(post(20), post(1), post(21)), state.discover.at) }; settle()
        assertEquals("2", at()); assertEquals(listOf("id0", "id1", "id2", "id20", "id21"), state.posts.map { it.id })
    }

    @Test
    fun whatWasChosenHoldsWithoutAConnection() = runBlocking {
        fun row(i: Int) = """{"reason":"latest","post":{"id":"id$i","author_handle":"h$i","video_url":"https://example.test/$i.mp4","status":"published","topic":"${post(i).topic}"}}"""
        Kept.keepAnswer(app, Session.userId(app), "discover_feed", "[${row(0)},${row(1)},${row(2)}]")
        val kept = SupabaseApi.keptPosts(app)
        assertEquals(listOf("id0", "id1", "id2"), kept.map { it.id }); assertEquals("latest", kept[0].reason)
        Discover.choose(app, state, null, Choice.topic(Topic.Music, Level.Never))
        assertEquals("music is off, also in what was kept", listOf("id1"), kept.filter(Discover.choices::allows).map { it.id })
        assertNull("no answer is not the same as deleted", SupabaseApi.stillThere(app, listOf("id1")))
    }
}
