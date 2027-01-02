package com.devbangs.orbit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Insets
import android.view.WindowInsets
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** The word at the top of Home and the menu under it, touched the way people touch them. The pictures are in build/screens. */
@RunWith(RobolectricTestRunner::class)
class HomeHeaderTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val app: Context get() = ApplicationProvider.getApplicationContext()
    private lateinit var view: androidx.compose.ui.platform.ComposeView
    private lateinit var state: OrbitState
    private val dp get() = app.resources.displayMetrics.density

    /**
     * A phone tells the screen that something changed. In a long run that part belongs to an earlier test and is gone, and a page
     * with nothing moving on it, like Nearby while it is off, is then never drawn again. So it is told here.
     */
    private fun step(times: Int = 4) = repeat(times) { Snapshot.sendApplyNotifications(); rule.mainClock.advanceTimeBy(160); org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(6) }

    private fun open(size: String = "w360dp-h780dp-port", scale: Float = 1f, live: Boolean = false, feed: Int = FEED_DISCOVER) {
        app.getSharedPreferences("orbit", Context.MODE_PRIVATE).edit().putString("auth_email", "a@b.c").putString("auth_uid", "me").putString("handle", "ama.k").commit()
        // Read once here first. Two threads reading the first picture at the same moment stops the test's own drawing engine.
        Sample.pictures(app); Sample.posts.forEach { Kept.picture(app, "${it.videoUrl}#first") }; Net.pretend(false)
        RuntimeEnvironment.setQualifiers("+$size-xhdpi"); RuntimeEnvironment.setFontScale(scale)
        rule.activityRule.scenario.recreate()
        state = OrbitState().apply { posts = Sample.posts; yourOrbitPosts = Sample.posts; yourOrbitReady = true; loadState = 2; this.feed = feed }
        rule.activityRule.scenario.onActivity { a ->
            view = androidx.compose.ui.platform.ComposeView(a); a.setContentView(view)
            view.setContent {
                CompositionLocalProvider(LocalOrbitWindow provides rememberOrbitWindow(), LocalCommentStage provides remember { CommentStage() }) {
                    Themed(true) { Box(Modifier.fillMaxSize()) { OrbitShell(state, true, true) { OrbitScreen(state, it, true) } } }
                }
            }
        }
        rule.mainClock.autoAdvance = false; step(3)
        rule.runOnUiThread {
            view.dispatchApplyWindowInsets(WindowInsets.Builder().setInsets(WindowInsets.Type.statusBars(), Insets.of(0, (36 * dp).toInt(), 0, 0)).setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, (24 * dp).toInt())).build())
            if (live) { state.livesReachable = true; state.liveCatalog = listOf(someone) }
        }
        step(8)
    }

    private val someone = Sample.live("zainab.k")
    private val theWord = SemanticsMatcher.expectValue(SemanticsProperties.Role, androidx.compose.ui.semantics.Role.DropdownList)
    private fun nodes(m: SemanticsMatcher) = rule.onAllNodes(m).fetchSemanticsNodes()
    private fun line(words: String) = hasText(words) and hasClickAction() and SemanticsMatcher("in the menu") { it.config.getOrElseNullable(SemanticsProperties.Role) { null } != androidx.compose.ui.semantics.Role.DropdownList }
    private val isOpen get() = nodes(line("Nearby")).isNotEmpty()
    private fun at(m: SemanticsMatcher): Rect = nodes(m).single().boundsInRoot
    private fun word() = nodes(theWord).single().config[SemanticsProperties.Text].joinToString { it.text }
    private fun tap(spot: Offset) { rule.onRoot().performTouchInput { down(spot); up() }; step() }
    private fun picture(name: String) = rule.onRoot().captureToImage().asAndroidBitmap().also { p -> File("build/screens").apply { mkdirs() }.resolve("header-$name.png").outputStream().use { p.compress(Bitmap.CompressFormat.PNG, 100, it) } }

    @Test
    fun aTapOpensTheMenuAndALineChangesTheFeed() {
        open(); picture("closed"); assertEquals("Discover", word()); assertFalse(isOpen)
        assertEquals("the word stands on the page's margin", 20f, at(theWord).left / dp + 12f, 1f)
        tap(at(theWord).center); picture("open"); assertTrue(isOpen)
        assertEquals("one line is chosen", listOf("Discover"), nodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, androidx.compose.ui.semantics.Role.RadioButton)).filter { it.config[SemanticsProperties.Selected] }.map { it.config[SemanticsProperties.Text].single().text })
        // A card just below the word, and everything in it starts on the word's own edge.
        assertEquals("a line is as far in as the word is, less its own margin", at(theWord).left / dp + 8f, at(line("Nearby")).left / dp, 0.6f)
        assertEquals("the first line is as far below the word as the card stands off and is padded", 12f, (at(line("Your Orbit")).top - at(theWord).bottom) / dp, 1f)
        for (l in OrbitNav.homeFilters + "Tune Discover") assertTrue("$l is large enough to press", at(line(l)).height / dp >= 47.9f)
        tap(at(line("Nearby")).center); assertEquals(FEED_NEARBY, state.feed); assertEquals("Nearby", word()); assertFalse(isOpen); picture("nearby")
        tap(at(theWord).center); picture("nearby-open"); tap(at(line("Tune Discover")).center)
        assertTrue("from any feed", state.discover.tuning); assertEquals("and the feed stays", FEED_NEARBY, state.feed)
    }

    @Test
    fun pressSlideAndLetGoIsOneMovement() {
        open()
        val from = at(theWord).center
        rule.onRoot().performTouchInput { down(from) }; Snapshot.sendApplyNotifications(); repeat(4) { rule.mainClock.advanceTimeByFrame() }; picture("opening"); step(2); assertTrue("it opens under the finger", isOpen)
        val to = at(line("Your Orbit")).center
        rule.onRoot().performTouchInput { moveTo(Offset(to.x, to.y - 8f)); moveTo(to) }; step(1); picture("sliding"); assertEquals("nothing yet", FEED_DISCOVER, state.feed)
        rule.onRoot().performTouchInput { up() }; step(); assertEquals(FEED_ORBIT, state.feed); assertFalse(isOpen)
        // Let go beside the menu, and when Android takes the finger for its own gesture: nothing is chosen.
        rule.onRoot().performTouchInput { down(at(theWord).center); moveBy(Offset(40f, 60f)); moveTo(Offset(300 * dp, 600 * dp)); up() }; step(); assertFalse(isOpen); assertEquals(FEED_ORBIT, state.feed)
        rule.onRoot().performTouchInput { down(at(theWord).center) }; step(2); val there = at(line("Discover")).center
        rule.onRoot().performTouchInput { moveTo(there); cancel() }; step(); assertEquals("taken away is not let go", FEED_ORBIT, state.feed)
    }

    @Test
    fun itClosesWithoutTouchingTheVideo() {
        open()
        tap(at(theWord).center); assertTrue(isOpen); tap(Offset(180 * dp, 560 * dp)); assertFalse("a touch beside it", isOpen); assertEquals(FEED_DISCOVER, state.feed)
        tap(at(theWord).center); tap(at(theWord).center); assertFalse("the word again", isOpen)
        tap(at(theWord).center); rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; step(); assertFalse("back", isOpen); assertFalse("and only the menu", rule.activity.isFinishing)
        val key = state.discover.at
        tap(at(theWord).center); rule.onRoot().performTouchInput { down(Offset(180 * dp, 600 * dp)); moveBy(Offset(0f, -200 * dp)); moveBy(Offset(0f, -200 * dp)); up() }; step(8); assertFalse(isOpen); assertEquals("a swipe beside it leaves the video", key, state.discover.at)
        rule.onNode(theWord).performSemanticsAction(SemanticsActions.OnClick); step(); assertTrue("with a key or a screen reader", isOpen)
        rule.onNode(line("Discover")).performSemanticsAction(SemanticsActions.OnClick); step(); assertFalse(isOpen)
    }

    @Test
    fun everythingFitsOnEveryPhone() {
        for ((size, scale) in listOf("w320dp-h568dp-port" to 1f, "w320dp-h568dp-port" to 2f, "w360dp-h780dp-port" to 1.5f, "w393dp-h852dp-port" to 1f, "w852dp-h393dp-land" to 1f, "w673dp-h841dp-port" to 1f, "w1280dp-h800dp-land" to 1f)) {
            open(size, scale, live = true, feed = FEED_ORBIT)
            val name = "${size.substringBefore("dp")}-$scale"; val w = at(theWord); val live = at(SemanticsMatcher("live") { it.config.getOrElseNullable(SemanticsActions.OnClick) { null }?.label == "Who is live" }); val search = nodes(hasContentDescription("Search")).first().boundsInRoot
            assertTrue("$name: the word, LIVE, search", w.right <= live.left + 1 && live.right <= search.left + 1 && search.right <= app.resources.displayMetrics.widthPixels)
            assertTrue("$name: LIVE is whole: ${live.width / dp}", live.width / dp >= if (scale == 2f) 57f else 47.9f)
            tap(w.center); picture("fits-$name"); assertTrue(isOpen)
            for (l in OrbitNav.homeFilters) at(line(l)).let { assertTrue("$name: $l", it.right <= app.resources.displayMetrics.widthPixels && it.width > 100 * dp) }
        }
    }

    /** It showed a check on everybody you follow, on every video. */
    @Test
    fun followIsOnlyThereWhileThereIsSomebodyToFollow() {
        val who = Sample.posts[0].handle
        // The next video is there already, under the screen. Only what can be seen counts, and the photo is the one on the right.
        fun seen(label: String) = nodes(SemanticsMatcher(label) { it.config.getOrElseNullable(SemanticsActions.OnClick) { null }?.label == label }).map { it.boundsInRoot }.filter { it.height > 1f && it.left > 180 * dp && it.bottom < 720 * dp }
        fun plus() = seen("Follow $who")
        open(); assertTrue("nobody knows yet, so it isn't shown", plus().isEmpty()); picture("follow-unknown")
        rule.runOnUiThread { state.followingReady = true }; step(); picture("follow"); val photo = seen("Open $who").single()
        plus().single().let { assertTrue("large enough to press", it.width / dp >= 43.9f && it.height / dp >= 43.9f); tap(it.center) }
        assertEquals(listOf(who), state.following.toList()); assertTrue("it is gone", plus().isEmpty()); picture("follow-done")
        assertEquals("the photo stays where it was", photo, seen("Open $who").single())
        rule.runOnUiThread { state.following.clear(); state.requested = setOf(who.lowercase()) }; step(); assertTrue("somebody you have asked", plus().isEmpty())
        rule.runOnUiThread { state.requested = emptySet() }; step(); assertEquals("and it comes back after unfollowing", 1, plus().size)
    }

    /** The letters stopped growing and the line they stand on didn't, so with large text half of every name was gone. */
    @Test
    fun theBarKeepsItsNamesWithLargeText() {
        val names = OrbitNav.bottomTabs - "Create"
        fun lines(): List<Rect> = names.map { name ->
            val n = rule.onAllNodes(hasText(name), useUnmergedTree = true).fetchSemanticsNodes().maxBy { it.positionInRoot.y }
            // As it was laid out, and as much of it as can be seen.
            assertEquals("$name is whole", n.size.height.toFloat(), n.boundsInRoot.height, 0.6f); assertEquals("$name is whole", n.size.width.toFloat(), n.boundsInRoot.width, 0.6f)
            n.boundsInRoot
        }
        for (size in listOf("w320dp-h568dp-port", "w360dp-h780dp-port", "w673dp-h841dp-port", "w852dp-h393dp-land")) {
            open(size); val normal = lines()
            for (scale in listOf(0.85f, 1.15f, 1.3f, 1.5f, 1.8f, 2f)) {
                open(size, scale); if (size.startsWith("w3")) picture("bar-${size.substringBefore("dp")}-$scale")
                lines().zip(normal).forEachIndexed { i, (now, was) -> assertEquals("${names[i]} at $scale in $size stands where it always does", was.center.y, now.center.y, 0.6f) }
                lines().zipWithNext().forEach { (a, b) -> assertTrue("names don't meet at $scale in $size", a.right <= b.left || a.bottom <= b.top + 1) }
            }
        }
    }
}
