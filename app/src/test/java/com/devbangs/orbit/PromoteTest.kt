package com.devbangs.orbit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Insets
import android.view.WindowInsets
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import androidx.compose.ui.semantics.SemanticsActions
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Promote: that it only says what was counted, marks what it should, and fits every phone. The pictures are in build/screens. */
@RunWith(RobolectricTestRunner::class)
class PromoteTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val app: Context get() = ApplicationProvider.getApplicationContext()
    private lateinit var view: androidx.compose.ui.platform.ComposeView
    private val dp get() = app.resources.displayMetrics.density
    private val video = Sample.posts[0].copy(description = "Track day")

    private fun step(times: Int = 6) = repeat(times) { rule.mainClock.advanceTimeBy(160); org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(8) }

    private fun open(size: String = "w360dp-h780dp-port", scale: Float = 1f, page: @Composable () -> Unit) {
        app.getSharedPreferences("orbit", Context.MODE_PRIVATE).edit().putString("auth_email", "a@b.c").putString("auth_uid", "me").putString("handle", "ama.k").commit()
        // Read once here first. Two threads reading the first picture at the same moment stops the test's own drawing engine.
        Sample.pictures(app); Kept.picture(app, "${video.videoUrl}#first"); Net.pretend(false)
        RuntimeEnvironment.setQualifiers("+$size-xhdpi"); RuntimeEnvironment.setFontScale(scale)
        rule.activityRule.scenario.recreate()
        rule.activityRule.scenario.onActivity { a ->
            view = androidx.compose.ui.platform.ComposeView(a); a.setContentView(view)
            view.setContent { CompositionLocalProvider(LocalOrbitWindow provides rememberOrbitWindow(), LocalCommentStage provides remember { CommentStage() }) { Themed(true) { Box(Modifier.fillMaxSize()) { page() } } } }
        }
        rule.mainClock.autoAdvance = false; step(3)
        rule.runOnUiThread {
            view.dispatchApplyWindowInsets(WindowInsets.Builder().setInsets(WindowInsets.Type.statusBars(), Insets.of(0, (36 * dp).toInt(), 0, 0)).setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, (24 * dp).toInt()))
                .setVisible(WindowInsets.Type.statusBars(), true).setVisible(WindowInsets.Type.navigationBars(), true).build())
        }
        step(10)
    }

    private fun picture(name: String): Bitmap = rule.onRoot().captureToImage().asAndroidBitmap().also { p ->
        File("build/screens").apply { mkdirs() }.resolve("promote-$name.png").outputStream().use { p.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun room(vararg people: Int, here: List<Int>? = people.map { it * 2 / 3 }) = LaunchRoom(null, "SL", people.toList(), here, 0, null)
    private val some = room(11, 19, 26, 31, 35, 38, 41)
    private fun run(day: Int = 4) = Launch(
        "l1", LaunchState.Run, LaunchGoal.Follows, null, 5, day, video, people = 34, visits = 9, follows = 6, likes = 11,
        byDay = listOf(12, 9, 8, 5).take(day), ownByDay = listOf(3, 1, 0, 2).take(day), places = listOf("SL" to 21, "NG" to 7, null to 6)
    )

    @Composable private fun Aim(room: LaunchRoom?, plan: LaunchPlan = LaunchPlan(), failed: Boolean = false, onPull: (Float) -> Unit = {}, onPlan: (LaunchPlan) -> Unit = {}) =
        AimView(video, rememberThumb(video.videoUrl!!), rememberTint(video), room, failed, plan, { if (plan.everywhere) 1f else 0f }, {}, {}, onPlan, onPull, {}, {})
    @Composable private fun Results(l: Launch) = ResultsView(l, rememberThumb(l.post.videoUrl!!), rememberTint(l.post), {}, {}, {})

    @Test
    fun theScreens() {
        open { Aim(some) }; picture("aim-everywhere")
        open { Aim(some, LaunchPlan(5, false, LaunchGoal.Follows)) }; picture("aim-country")
        open { Aim(room(2, 3, 3, 3, 3, 3, 3, here = null)) }; picture("aim-no-country")
        open { Aim(room(0, 0, 0, 0, 0, 0, 0)) }; picture("aim-nobody")
        open { Aim(room(1_900, 3_800, 5_700, 7_600, 9_500, 11_400, 13_240), LaunchPlan(7)) }; picture("aim-many")
        open { Aim(some.copy(blocked = "private")) }; picture("aim-private")
        open { Aim(null) }; picture("aim-loading")
        open { LookView(video, LaunchPlan(3, false, LaunchGoal.Follows), "SL", false, {}, {}) }; picture("look")
        open { Results(run()) }; picture("results")
        open { Results(run(1).copy(state = LaunchState.Check, day = 0, people = 0, byDay = emptyList(), ownByDay = emptyList(), places = emptyList())) }; picture("results-check")
        open { Results(run().copy(state = LaunchState.Refused, day = 0, people = 0, byDay = emptyList(), ownByDay = emptyList(), places = emptyList(), why = "not_original", note = "It carries another app's mark.")) }; picture("results-refused")
        Launches.show(listOf(run().copy(post = Sample.posts[4]), run().copy(id = "l2", state = LaunchState.Done, post = Sample.posts[9])))
        fun shell(at: PromoteAt?): @Composable () -> Unit = { val s = remember { OrbitState().apply { yourOrbitPosts = Sample.posts; yourOrbitReady = true; tab = 3; loadState = 2; if (at != null) promoting = listOf(at) } }; OrbitShell(s, true, true) { OrbitScreen(s, it, true) } }
        open(page = shell(PromoteAt.Deck)); picture("deck")
        open(page = shell(PromoteAt.Past)); picture("past")
        open(page = shell(PromoteAt.Sent("l1"))); step(12); picture("sent")
        open(page = shell(null)); picture("profile-out")
        Launches.show(emptyList()); open(page = shell(null)); picture("profile")
    }

    /** The page to send from: what the server counted is what is shown, and what was chosen is what is sent. */
    @Test
    fun homeSendsExactlyWhatWasChosen() {
        Launches.show(emptyList()); val sent = ArrayList<Pair<FeedPost, LaunchPlan>>(); var answer: LaunchRoom? = some; val asked = ArrayList<FeedPost>()
        val home: @Composable (Boolean) -> Unit = { dark -> val s = remember { OrbitState().apply { yourOrbitPosts = Sample.posts; yourOrbitReady = true } }; Themed(dark) { PromoteHome(s, 0, {}, count = { asked += it; answer }, start = { p, l -> sent += p to l; Answer("l9", null) }) {} } }
        fun button(words: String) = rule.onAllNodes(androidx.compose.ui.test.hasText(words) and androidx.compose.ui.test.hasClickAction()).fetchSemanticsNodes().first()
        fun tap(words: String) {
            // Brought into the middle of its list first. The bar at the bottom lies over nothing, so it stays where it is.
            val n = button(words); val list = generateSequence(n.parent) { it.parent }.firstOrNull { it.config.getOrElseNullable(SemanticsActions.ScrollBy) { null } != null }
            if (list != null) { val by = n.boundsInRoot.center.y - list.boundsInRoot.center.y; rule.runOnUiThread { list.config[SemanticsActions.ScrollBy].action?.invoke(0f, by + (n.positionInRoot.y - n.boundsInRoot.top)) }; step(12) }
            val at = button(words).boundsInRoot.center; rule.onRoot().performTouchInput { down(at); up() }; step(6)
        }
        fun says(words: String) = rule.onAllNodes(androidx.compose.ui.test.hasText(words, substring = true)).fetchSemanticsNodes().isNotEmpty()
        open { home(false) }; picture("home"); assertTrue("three days, everywhere", says("26")); assertTrue(says("people could see it")); assertEquals("only the one chosen is asked about", 1, asked.size)
        tap("Followers"); tap("Sierra Leone"); picture("home-country"); assertTrue("17 in the country", says("17")); tap("Send for review")
        assertEquals(listOf(asked[0].id to LaunchPlan(3, false, LaunchGoal.Follows)), sent.map { it.first.id to it.second }); assertTrue(says("Sent for review")); picture("home-sent")
        open { home(true) }; picture("home-dark")
        answer = some.copy(blocked = "private"); open { home(false) }; picture("home-private"); assertTrue(says("Your account is private")); sent.clear(); tap("Send for review"); assertTrue("it can't be sent", sent.isEmpty())
        answer = null; open { home(false) }; picture("home-offline"); assertTrue(says("Couldn't count")); tap("Send for review"); assertTrue(sent.isEmpty()); answer = some; tap("Try again"); assertTrue("and counted again", says("26"))
        for ((name, size) in listOf("small" to "w320dp-h569dp-port", "side" to "w780dp-h360dp-land", "tablet" to "w1280dp-h800dp-land")) { open(size) { home(false) }; picture("home-$name") }
        open(scale = 2f) { home(false) }; picture("home-large-letters")
        Launches.show(listOf(run().copy(post = Sample.posts[4]), run().copy(id = "l2", state = LaunchState.Done, post = Sample.posts[9])))
        open { Themed(false) { PromoteHome(remember { OrbitState().apply { yourOrbitPosts = Sample.posts; yourOrbitReady = true } }, 1, {}) {} } }; picture("home-dashboard"); assertTrue("68 people", says("68")); tap("Mine"); picture("home-mine")
    }

    @Test
    fun everySize() {
        for ((name, size) in listOf("small" to "w320dp-h569dp-port", "tall" to "w412dp-h915dp-port", "side" to "w780dp-h360dp-land", "fold" to "w673dp-h841dp-port", "tablet" to "w1280dp-h800dp-land")) {
            open(size) { Aim(some, LaunchPlan(5, true, LaunchGoal.Visits)) }; picture("aim-$name")
            assertTrue("$name: the button is there", rule.onAllNodes(hasText("See how it looks")).fetchSemanticsNodes().isNotEmpty())
            open(size) { LookView(video, LaunchPlan(3, true, LaunchGoal.Follows), "SL", false, {}, {}) }; picture("look-$name")
            open(size) { Results(run()) }; picture("results-$name")
        }
        open(scale = 2f) { Aim(some, LaunchPlan(5, true, LaunchGoal.Visits)) }; picture("aim-large-letters")
        open(scale = 2f) { LookView(video, LaunchPlan(3, true, LaunchGoal.Follows), "SL", false, {}, {}) }; picture("look-large-letters")
        open(scale = 2f) { Results(run()) }; picture("results-large-letters")
    }

    // What it does

    private fun contrast(a: Color, b: Color): Float { val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending(); return (hi + 0.05f) / (lo + 0.05f) }

    @Test
    fun wordsCanBeReadWhateverTheVideoLooksLike() {
        for (h in 0 until 360 step 15) for (s in listOf(0f, 0.5f, 1f)) for (v in listOf(0.1f, 0.6f, 1f)) {
            val video = Bitmap.createBitmap(36, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.HSVToColor(floatArrayOf(h.toFloat(), s, v))) }
            val t = VideoTint.of(video)
            for (behind in listOf(t.deep, t.glow)) {
                assertTrue("words on $h $s $v", contrast(OrbitBone, behind) >= 4.5f)
                val soft = OrbitBone.copy(alpha = OrbitAlpha.soft).compositeOver(behind)
                assertTrue("small words on $h $s $v: ${contrast(soft, behind)}", contrast(soft, behind) >= 4.5f)
            }
        }
        assertEquals("a grey video leaves the page grey", 0f, VideoTint.of(Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF808080.toInt()) }).glow.let { maxOf(it.red, it.green, it.blue) - minOf(it.red, it.green, it.blue) }, 0.02f)
    }

    private fun plain(n: Int) = (0 until n).map { video.copy(videoUrl = "https://v/$it", id = "v$it", reason = "latest") }
    private fun launched(vararg names: String) = names.map { video.copy(videoUrl = "https://l/$it", id = it, launchId = "launch-$it") }
    private fun List<FeedPost>.spots() = indices.filter { this[it].launchId != null }

    @Test
    fun launchedVideosKeepTheirDistance() {
        assertEquals("never first, and ten apart", listOf(4, 14), LaunchMix.place(plain(30), 0, launched("a", "b")).spots())
        assertEquals("never the very next one", listOf(9), LaunchMix.place(plain(30), 7, launched("a")).spots())
        assertEquals("ten after the last one, also when that was seen", listOf(4, 14), LaunchMix.place(LaunchMix.place(plain(30), 0, launched("a")), 6, launched("b")).spots())
        assertEquals("never among too few", emptyList<Int>(), LaunchMix.place(plain(3), 0, launched("a")).spots())
        // Discover holds twenty ahead, and Orbit is small: the launched one is nearly always among them already.
        fun with(place: Int) = plain(20).toMutableList().also { it.add(place, launched("a").single().copy(launchId = null)) }
        LaunchMix.place(with(15), 0, launched("a")).let { l -> assertEquals("it comes up from further down", listOf(4), l.spots()); assertEquals("and isn't there twice", 1, l.count { it.id == "a" }); assertEquals(21, l.size) }
        LaunchMix.place(with(3), 0, launched("a")).let { l -> assertEquals("one that comes sooner by itself is left alone", emptyList<Int>(), l.spots()); assertEquals(3, l.indexOfFirst { it.id == "a" }) }
        LaunchMix.place(with(5), 6, launched("a")).let { l -> assertEquals("nor is one they have just seen brought back", emptyList<Int>(), l.spots()) }
        val twice = LaunchMix.place(plain(30), 0, launched("a", "a")); assertEquals("the same one once", 1, twice.spots().size)
        assertEquals("nobody else's place is lost", plain(30).map { it.key }, twice.filter { it.launchId == null }.map { it.key })
        // The list on the phone comes first and the fresh one long after it, just as long and without the launched one.
        val kept = LaunchMix.place(with(15), 0, launched("a")); val fresh = with(15)
        assertEquals(kept.size, fresh.size); assertFalse(LaunchMix.moment(kept, 0, 1).wants)
        assertTrue("losing it is noticed", LaunchMix.moment(fresh, 0, 1).let { it.wants && it != LaunchMix.moment(kept, 0, 1) })
        assertEquals("nothing new, nothing to ask", LaunchMix.moment(fresh, 1, 1), LaunchMix.moment(fresh, 2, 1)); assertTrue(LaunchMix.moment(fresh, 1, 1) != LaunchMix.moment(fresh, 6, 1))
        assertTrue(LaunchMix.wants(plain(30), 0)); assertFalse("one is waiting further down", LaunchMix.wants(twice, 2)); assertTrue("it has been seen", LaunchMix.wants(twice, 5)); assertFalse(LaunchMix.wants(plain(3), 0))
    }

    @Test
    fun aLaunchedVideoAlwaysSaysSo() {
        for (reason in listOf(null, "launch", "follow", "topic", "yours", "more", "latest", "again")) assertTrue("on the video itself, with $reason", Why.worthSaying(video.copy(launchId = "x", reason = reason)))
        for (reason in listOf(null, "launch", "follow", "topic", "yours", "more")) assertEquals("Promoted by ${video.handle}", Why.words(video.copy(launchId = "x", reason = reason, topic = "music")))
        assertTrue("a choice made since can't take the mark away", DiscoverMix.arrange(launched("a") + plain(4), DiscoverChoices()).single { it.id == "a" }.let { it.launchId != null && Why.words(it).startsWith("Promoted") })
        assertFalse(Why.words(video).contains("Promoted"))
        // The list is refreshed while it is on the screen, and its maker fixes the caption.
        val shown = LaunchMix.place(plain(8), 0, launched("a")); val fresh = shown.map { it.copy(launchId = null, launchGoal = LaunchGoal.Views, reason = "topic", viewCount = 9) }
        FeedOrder.merge(shown.map { it.copy(launchGoal = LaunchGoal.Follows) }, fresh, shown[5].key).let { l -> assertEquals(listOf(4), l.spots()); assertEquals(LaunchGoal.Follows, l[4].launchGoal); assertEquals("and what is new is taken", 9, l[4].viewCount) }
        val s = OrbitState().apply { posts = shown; replacePost(shown[4].copy(launchId = null, description = "New words")) }
        assertTrue(s.posts[4].let { it.launchId != null && it.description == "New words" })
    }

    @Test
    fun whatTheServerSaysIsRead() {
        // As the real server answers.
        val l = Launch.from(JSONObject("""{"launch":{"id":"695e","day":2,"why":null,"days":3,"goal":"visits","note":"","likes":1,"reach":"country","state":"run","by_day":[4,1],"people":5,"places":[{"c":"SL","n":4},{"c":null,"n":1}],"visits":2,"country":"SL","ends_at":"2026-12-30T22:11:31+00:00","follows":1,"ended_at":null,"starts_at":"2026-12-28T22:11:31+00:00","created_at":"2026-12-28T22:11:31+00:00","own_by_day":[0,7]},"post":{"id":"p","author_handle":"annie","caption":"Track day","video_url":"https://x/a.mp4","view_count":12}}"""))
        assertEquals(listOf(LaunchState.Run, LaunchGoal.Visits, "SL", 3, 2, 5, 2), listOf(l.state, l.goal, l.country, l.days, l.day, l.people, l.gained))
        assertEquals(listOf(4, 1) to listOf(0, 7), l.byDay to l.ownByDay); assertEquals(listOf("SL" to 4, null to 1), l.places); assertEquals("Day 2 of 3", LaunchWords.state(l)); assertEquals("Sierra Leone", LaunchWords.place("SL"))
        val r = LaunchRoom.from(JSONObject("""{"on": null, "busy": 1, "here": [1, 1, 1, 1, 1, 1, 2], "people": [1, 1, 3, 3, 3, 3, 4], "blocked": null, "country": "SL"}"""))
        assertEquals(listOf(3, 1, 2, 4), listOf(r.count(3, true), r.count(3, false), r.count(7, false), r.count(7, true))); assertNull(r.blocked); assertNull(r.on)
        LaunchRoom.from(JSONObject("""{"on": null, "busy": 0, "here": null, "people": [0,0,0,0,0,0,0], "blocked": "private", "country": null}""")).let { assertNull(it.here); assertNull(it.country); assertTrue(LaunchWords.blocked(it.blocked)!!.contains("private")) }
        // A reviewer's list has no state, because everything in it waits.
        assertEquals(LaunchState.Check, Launch.from(JSONObject("""{"launch":{"id":"1","goal":"views","reach":"all","country":null,"days":1,"reports":2,"past_actions":0,"created_at":""},"post":{"author_handle":"a","video_url":"u"}}""")).also { assertEquals(2, it.reports); assertNull(it.country) }.state)
    }

    @Test
    fun itNeverPromisesPeopleWhoArentThere() {
        assertEquals("person could see it", LaunchWords.reach(1, 3)); assertEquals("people could see it", LaunchWords.reach(12, 3))
        assertTrue(LaunchWords.reach(0, 1).contains("in the last 1 day."))
        // Every dot is somebody the server counted, and with more people than dots the page says how many each one is.
        for ((here, away) in listOf(0 to 0, 3 to 0, 0 to 4, 20 to 11, 180 to 120)) MapPeople(here, away).let { p -> assertEquals("$here and $away", here to away, MapPeople.dots(p, true).let { d -> d.count { it.near } to d.count { !it.near } }); assertEquals(1, p.each) }
        MapPeople(8_000, 5_240).let { p -> assertEquals(45, p.each); assertTrue(MapPeople.dots(p, true).size in 290..302) }
        assertEquals("they stand still while the days change", MapPeople.dots(MapPeople(9, 5), true).map { it.angle }, MapPeople.dots(MapPeople(9, 5), true).map { it.angle })
        assertEquals("only what everybody can see can be sent", listOf("a"), sendable(listOf(video.copy(id = "a"), video.copy(id = "b", visibility = "friends"), video.copy(id = "c", removedByOrbit = true), video.copy(id = "d", status = "draft"), video.copy(id = null))).map { it.id })
        assertFalse("after a no there is nothing to press again", LaunchWords.canGoAgain(run().copy(state = LaunchState.Refused))); assertTrue(LaunchWords.canGoAgain(run().copy(state = LaunchState.Done)))
        ReportReason.entries.forEach { assertFalse("said to the maker, not about them", LaunchWords.refused(it.id).contains("their")) }
    }

    @Test
    fun holdingLaunchesAndATapDoesNot() {
        var sent = 0
        open { LookView(video, LaunchPlan(), null, false, {}, { sent++ }) }
        val button = rule.onNode(hasContentDescription("Hold to launch"))
        button.performTouchInput { down(center) }; rule.mainClock.advanceTimeBy(HOLD_MS / 2L); button.performTouchInput { up() }; step(3); assertEquals("half way is not enough", 0, sent)
        button.performTouchInput { down(center) }; repeat(12) { rule.mainClock.advanceTimeBy(100) }; assertEquals(1, sent); button.performTouchInput { up() }; step(3); assertEquals("once", 1, sent)
        // Somebody who listens to the screen can't hold. For them it is one press.
        rule.runOnUiThread { button.fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action!!.invoke() }; assertEquals(2, sent)
    }

    @Test
    fun theDaysAndTheDistanceFollowTheFinger() {
        val plans = ArrayList<LaunchPlan>(); val pulls = ArrayList<Float>()
        open { var p by remember { mutableStateOf(LaunchPlan()) }; Aim(some, p, onPull = { pulls += it }) { p = it; plans += it } }
        val ruler = rule.onNode(hasContentDescription("How long it is out", substring = true))
        ruler.performTouchInput { down(Offset(width * 0.4f, centerY)); moveTo(Offset(width * 0.6f, centerY)); moveTo(Offset(width * 0.98f, centerY)); up() }; step(3); assertEquals(7, plans.last().days)
        ruler.performTouchInput { down(Offset(width * 0.05f, centerY)); up() }; step(3); assertEquals("a tap goes there", 1, plans.last().days)
        rule.runOnUiThread { ruler.fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsActions.SetProgress].action!!.invoke(4f) }; step(2); assertEquals(4, plans.last().days)
        rule.onNode(hasText("Sierra Leone")).performClick(); step(3); assertFalse(plans.last().everywhere)
        rule.onNode(hasText("Just watch")).performClick(); step(2); assertEquals(LaunchGoal.Visits, plans.last().goal)
        val map = rule.onNode(hasContentDescription("people, Sierra Leone", substring = true))
        map.performTouchInput { down(Offset(width * 0.6f, height * 0.4f)); repeat(8) { moveBy(Offset(width * 0.04f, -height * 0.03f)) }; up() }; step(2)
        assertTrue("outwards is further: ${pulls.sum()}", pulls.sum() > 0.5f); pulls.clear()
        map.performTouchInput { down(Offset(width * 0.95f, height * 0.5f)); repeat(8) { moveBy(Offset(-width * 0.05f, 0f)) }; up() }; step(2); assertTrue("inwards is nearer: ${pulls.sum()}", pulls.sum() < -0.5f)
    }

    @Test
    fun theFeedMarksItAndItsButtonWorks() {
        lateinit var s: OrbitState
        val list = Sample.posts.take(1).map { it.copy(launchId = "l", launchGoal = LaunchGoal.Follows, reason = "launch") } + Sample.posts.drop(1).take(3)
        for ((name, size) in listOf("feed" to "w360dp-h780dp-port", "feed-side" to "w780dp-h360dp-land")) {
            open(size) { s = remember { OrbitState() }; FeedPager(s, list, discover = true) }; picture(name)
            assertEquals("$name: it says so, whole", 1, rule.onAllNodes(hasText("Promoted", substring = true)).fetchSemanticsNodes().size)
        }
        rule.onNode(hasText("Follow")).performClick(); step(3)
        assertEquals(listOf(list[0].handle), s.following.toList()); assertTrue("then it is gone", rule.onAllNodes(hasText("Follow")).fetchSemanticsNodes().isEmpty())
        open { FeedPager(remember { OrbitState() }, list.map { it.copy(launchGoal = LaunchGoal.Visits) }, discover = true) }; assertTrue(rule.onAllNodes(hasText("See profile")).fetchSemanticsNodes().isNotEmpty())
        open { FeedPager(remember { OrbitState() }, list.drop(1), discover = true) }; assertTrue(rule.onAllNodes(hasText("Promoted", substring = true)).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun aReviewerDecidesWithAReason() {
        val said = ArrayList<Triple<Boolean, ReportReason, String>>()
        open { ReviewPage(2, emptyList(), emptyList(), false, {}, {}, {}, {}, {}, { _, _, _, _, _ -> }, { _, _, _ -> }, {}, listOf(run().copy(state = LaunchState.Check, reports = 2))) { _, ok, rule, note -> said += Triple(ok, rule, note) } }; picture("review")
        rule.onNode(hasText("Promote it")).performClick(); assertTrue(said.single().first)
        rule.onNode(hasText("Don't")).performClick(); step(3); picture("review-no")
        rule.onNode(hasText("Don't promote it")).performClick(); step(2); assertEquals("not without a word why", 1, said.size)
    }

    @Test
    fun backGoesThroughThePagesAndClosesOnce() {
        val s = OrbitState().apply { tab = 3; promote(PromoteAt.Deck, PromoteAt.Aim(video)) }
        assertEquals(listOf("promote", "tab:3"), s.openRoutes().map { it.key }); assertTrue(goesBack(Route.Promote, Route.Tab(3)))
        s.frameOf(Route.Promote, signedIn = true, themedDark = false).let { assertFalse(it.dark); assertFalse(it.bar || it.top || it.bottom) }
        s.go(2); assertEquals("another place closes it", listOf("tab:2"), s.openRoutes().map { it.key })
    }

    /** The first person who looked for it had an account the server took for under 18. The card was simply not there, and nothing said why. */
    @Test
    fun whereItIsClosedSomethingSaysSo() {
        val prefs = app.getSharedPreferences("orbit", Context.MODE_PRIVATE)
        fun shell(edit: OrbitState.() -> Unit): @Composable () -> Unit = { val s = remember { OrbitState().apply { yourOrbitPosts = Sample.posts; yourOrbitReady = true; tab = 3; loadState = 2; edit() } }; OrbitShell(s, true, true) { OrbitScreen(s, it, true) } }
        fun shows(words: String) = rule.onAllNodes(hasText(words, substring = true)).fetchSemanticsNodes().isNotEmpty()
        Launches.show(emptyList())
        try {
            prefs.edit().putString("age_group", "teen").commit(); Ages.load(app); assertTrue(Ages.limited)
            open(page = shell {}); assertFalse("not offered on the profile", shows("Promote"))
            open(page = shell { settingsOpen = true }); picture("settings-closed"); assertTrue("but Settings has it, and says for whom", shows("Promote a video") && shows("18 and over"))
            rule.onNode(hasText("Promote a video")).performClick(); step(6); picture("settings-why"); assertTrue("and why, on the page where a wrong date is corrected", shows("Promote is closed") && shows("Correct it"))
            prefs.edit().putString("age_group", "adult").commit(); Ages.load(app); assertFalse(Ages.limited)
            open(page = shell {}); assertTrue(shows("Promote"))
            open(page = shell { settingsOpen = true }); assertFalse(shows("18 and over")); rule.onNode(hasText("Promote a video")).performClick(); step(8); assertTrue("it opens", shows("Choose your goal"))
        } finally { prefs.edit().remove("age_group").commit(); Ages.load(app) }
        assertTrue(TEEN_LIMITS.any { "Promote" in it })
    }

    /** Discover comes to a launched video by itself as well. There it had no mark at all, and that is how it was found. */
    @Test
    fun itSaysPromotedAlsoWhenDiscoverCameToItByItself() {
        val itself = Sample.posts[1].copy(reason = "launch", launchId = null, launchGoal = LaunchGoal.Follows)
        assertTrue(itself.promoted && Why.worthSaying(itself)); assertEquals("Promoted by ${itself.handle}", Why.words(itself))
        assertEquals("choices made since don't take it off", "launch", DiscoverMix.arrange(listOf(itself.copy(topic = "music")), DiscoverChoices().with(Choice.topic(Topic.Music, Level.More))).single().reason)
        open { FeedPager(remember { OrbitState() }, listOf(itself) + Sample.posts.drop(2).take(3), discover = true) }; picture("feed-itself")
        assertEquals(1, rule.onAllNodes(hasText("Promoted by", substring = true)).fetchSemanticsNodes().size)
        assertTrue("it wasn't brought here by the launch, so it asks for nothing", rule.onAllNodes(hasText("Follow")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun yourOwnVideoSaysWhereItsLaunchStands() {
        val mine = Sample.posts.take(2).mapIndexed { i, p -> p.copy(id = "own$i", handle = "ama.k") }
        lateinit var s: OrbitState
        try {
            Launches.show(listOf(run().copy(post = mine[0])))
            open { s = remember { OrbitState().apply { tab = 3; profilePlayerPosts = mine } }; OrbitShell(s, true, true) { OrbitScreen(s, it, true) } }; picture("own-video")
            rule.onNode(hasText("You're promoting this. Day 4 of 5")).performClick(); step(8)
            assertTrue("it opens what came of it", s.promoting.isNotEmpty() && s.profilePlayerPosts.isEmpty())
            Launches.show(listOf(run().copy(post = mine[0], state = LaunchState.Check))); open { FeedPager(remember { OrbitState() }, mine) }; assertEquals(1, rule.onAllNodes(hasText("Promote: being checked")).fetchSemanticsNodes().size)
            Launches.show(listOf(run().copy(post = mine[0], state = LaunchState.Done))); open { FeedPager(remember { OrbitState() }, mine) }; assertTrue("nothing once it is over", rule.onAllNodes(hasText("romot", substring = true)).fetchSemanticsNodes().isEmpty())
        } finally { Launches.show(emptyList()) }
    }
}
