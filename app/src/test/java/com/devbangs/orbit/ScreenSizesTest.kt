package com.devbangs.orbit

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * Draws Orbit's real screens at the sizes people own, from a cheap small phone to a desktop window. Each picture goes
 * to app/build/screens to be looked at, and each screen has to keep the rules that can be measured.
 */
@RunWith(RobolectricTestRunner::class)
class ScreenSizesTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private val app: Context get() = ApplicationProvider.getApplicationContext()
    private val sizes = listOf(
        "small" to "w320dp-h568dp-port-hdpi", "phone" to "w393dp-h852dp-port-xhdpi", "sideways" to "w852dp-h393dp-land-xhdpi",
        "folded" to "w673dp-h841dp-port-hdpi", "tablet" to "w1280dp-h800dp-land-mdpi"
    )

    private fun state(tab: Int) = OrbitState().apply {
        posts = Sample.posts; yourOrbitPosts = Sample.posts; friends = Sample.people; friendsPosts = Sample.posts
        yourOrbitReady = true; friendsReady = true; loadState = 2; this.tab = tab; unread = 3
    }

    private fun signIn() {
        app.getSharedPreferences("orbit", Context.MODE_PRIVATE).edit()
            .putString("auth_email", "a@b.c").putString("auth_uid", "me").putString("auth_access", "x").putString("handle", "ama.k").putBoolean("has_name", true).putBoolean("onboarded", true)
            .putString("profile_name", "Ama Koroma").putString("profile_bio", "Short films from Freetown. New one every Friday.").putString("profile_link", "https://ama.example")
            .putString("profile_cover", "https://example.test/cover.jpg").putInt("stat_followers", 12400).putInt("stat_likes", 88200).commit()
        Sample.pictures(app)
        Sample.lastTime(app)
        // Nothing here may reach the real server. It also proves that every screen comes up with no connection at all.
        Net.pretend(false)
    }

    private fun draw(name: String, dark: Boolean = true, only: List<String> = sizes.map { it.first }, screen: @Composable () -> Unit) {
        signIn()
        var first = true
        for ((size, words) in sizes.filter { it.first in only }) {
            RuntimeEnvironment.setQualifiers("+$words")
            rule.activityRule.scenario.recreate()
            rule.activityRule.scenario.onActivity { a ->
                a.setContentView(androidx.compose.ui.platform.ComposeView(a).apply {
                    setContent {
                        CompositionLocalProvider(LocalOrbitWindow provides rememberOrbitWindow(), LocalCommentStage provides remember { CommentStage() }) {
                            Themed(dark) { Box(Modifier.fillMaxSize().background(OrbitTheme.colors.bg)) { screen() } }
                        }
                    }
                })
            }
            first = false
            rule.mainClock.autoAdvance = false
            fun step() { rule.mainClock.advanceTimeBy(300); org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(40) }
            repeat(8) { step() }
            // A page that is still loading has nothing on it to measure.
            fun loading() = rule.onAllNodes(SemanticsMatcher("loading") { n -> n.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it in setOf("Loading profile", "Loading inbox", "Loading comments") } == true }).fetchSemanticsNodes().isNotEmpty()
            var waited = 0
            while (loading() && waited++ < 100) step()
            if (loading()) report += "$name at $size never finished loading"
            repeat(4) { step() }
            val picture = rule.onRoot().captureToImage().asAndroidBitmap()
            val dir = File("build/screens").apply { mkdirs() }
            File(dir, "$name-$size-${if (dark) "dark" else "light"}.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
            rules("$name at $size")
        }
    }

    /** Everything that takes a tap is at least 44 by 44 and says what it is. */
    private fun rules(where: String) {
        val density = app.resources.displayMetrics.density
        // A hashtag inside a sentence is as tall as the sentence, like a link anywhere. Its words are read with the caption.
        val taps = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)).fetchSemanticsNodes().filter { it.config.getOrNull(SemanticsProperties.LinkTestMarker) == null }
        val silent = taps.filter { n -> n.config.getOrNull(SemanticsProperties.ContentDescription).isNullOrEmpty() && n.config.getOrNull(SemanticsProperties.Text).isNullOrEmpty() && n.config.getOrNull(SemanticsProperties.EditableText) == null && n.config[SemanticsActions.OnClick].label.isNullOrBlank() }
        report += taps.filter { it.boundsInRoot.width > 0 && it.boundsInRoot.height > 0 }.mapNotNull { n ->
            val w = n.size.width / density; val h = n.size.height / density
            if (w < 43.5f || h < 43.5f) "$where: ${n.config.getOrNull(SemanticsProperties.Text) ?: n.config.getOrNull(SemanticsProperties.ContentDescription) ?: n.config[SemanticsActions.OnClick].label} is ${w.toInt()} by ${h.toInt()}" else null
        } + silent.map { "$where: something at ${it.boundsInRoot} says nothing" }
    }

    private val report = ArrayList<String>()

    @Test fun home() { draw("home") { val s = remember { state(0) }; OrbitShell(s, true, true) { HomeScreen(s) } }; settle() }
    @Test fun reach() {
        val grown = VideoReport("growing", 2, "talk", 64, 100, 12, 5, 7, 31, 78); val slow = VideoReport("slowed", 1, "left", 23, 20, 0, 0, 1, 2, 18)
        for ((name, report) in listOf("reach-growing" to grown, "reach-slowed" to slow)) draw(name, only = listOf("small", "phone")) { androidx.compose.foundation.layout.Column(Modifier.background(OrbitVoid).padding(OrbitSpace.gutter)) { ReachBody(report, false) {} } }
        settle()
    }

    @Test fun photos() {
        draw("photos-create", only = listOf("small", "phone")) { ChooseVideoScreen(remember { state(0) }, onAllowCamera = {}) }
        draw("photos-waiting", only = listOf("small", "phone")) {
            Box(Modifier.fillMaxSize().background(OrbitVoid)) { Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                CameraShutterRow(remember { CameraLookPick() }, CameraLook.None, offers = false, isPhoto = true, recording = false, started = true, progress = 0f, busy = false, {}, {}, {}, {}) {}
            } }
        }
        val four = Sample.photos(app)
        draw("photos-all", only = listOf("small", "phone")) { PhotosPage(four, null, null, VideoEdit(), false, {}, {}, {}, {}, {}, {}) }
        draw("photos-one", only = listOf("small", "phone")) { PhotosPage(four, four.photos[1].id, null, VideoEdit(), false, {}, {}, {}, {}, {}, {}) }
        draw("photos-making", only = listOf("phone")) { PhotosPage(four, null, 0.4f, VideoEdit(look = Look.Warm, texts = listOf(TextItem("1", "Lumley beach"))), false, {}, {}, {}, {}, {}, {}) }
        settle()
    }

    /** One video nobody has reacted to, and one by somebody you follow who is live now. */
    @Test fun feed() {
        val quiet = Sample.posts[1].copy(description = "Late session at the keyboard.\n#STEM #tech", likes = "0", comments = "0", likeCount = 0, topic = "tech", reason = "topic")
        draw("feed-quiet", only = listOf("small", "phone")) { val s = remember { state(0).apply { feed = 2; posts = listOf(quiet) + Sample.posts.drop(2) } }; OrbitShell(s, true, true) { HomeScreen(s) } }
        draw("feed-live") { val s = remember { state(0).apply { feed = 2; posts = listOf(quiet.copy(likeCount = 1240, comments = "84", saveCount = 206, shareCount = 31, reason = "follow")) + Sample.posts.drop(2); likedPosts.add(quiet.key); savedPosts.add(quiet.key); liveCatalog = listOf(Sample.live(quiet.handle)) } }; OrbitShell(s, true, true) { HomeScreen(s) } }
        settle()
    }
    @Test fun profile() { draw("profile") { val s = remember { state(3) }; OrbitShell(s, true, true) { ProfileScreen(s) } }; draw("profile", dark = false, only = listOf("phone")) { val s = remember { state(3) }; OrbitShell(s, true, false) { ProfileScreen(s) } }; settle() }
    @Test fun someoneElse() {
        for (dark in listOf(true, false)) draw("other", dark, if (dark) sizes.map { it.first } else listOf("phone")) { val s = remember { state(0).apply { publicProfileHandle = "kofi.films" } }; OrbitShell(s, true, dark) { PublicProfileScreen(s, "kofi.films") } }
        // The same bar once you follow them, and with the largest letters.
        draw("other-followed", only = listOf("small", "phone")) { val s = remember { state(0).apply { publicProfileHandle = "kofi.films"; following.add("kofi.films") } }; OrbitShell(s, true, true) { PublicProfileScreen(s, "kofi.films") } }
        draw("other-large", only = listOf("small", "phone")) {
            val at = androidx.compose.ui.platform.LocalDensity.current
            CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(at.density, 1.5f)) { val s = remember { state(0).apply { publicProfileHandle = "kofi.films" } }; OrbitShell(s, true, true) { PublicProfileScreen(s, "kofi.films") } }
        }
        settle()
    }
    /** With a photo just chosen. Edit profile says that it can be changed. */
    @Test fun editProfile() {
        val face = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888).apply { android.graphics.Canvas(this).drawPaint(android.graphics.Paint().apply { shader = android.graphics.LinearGradient(0f, 0f, 512f, 512f, 0xFF24483F.toInt(), 0xFFE0B98A.toInt(), android.graphics.Shader.TileMode.CLAMP) }) }
        HeldPictures.hold("https://example.test/me", face)
        fun mine() { app.getSharedPreferences("orbit", Context.MODE_PRIVATE).edit().putString("profile_avatar", "https://example.test/me").commit() }
        draw("mine", dark = false, only = listOf("phone")) { val s = remember { mine(); state(3) }; OrbitShell(s, true, false) { ProfileScreen(s) } }
        draw("mine-edit", dark = false, only = listOf("small", "phone")) { val s = remember { mine(); state(3).apply { editingProfile = true } }; OrbitShell(s, true, false) { ProfileScreen(s) } }
        settle()
    }
    @Test fun newAccount() { draw("new", dark = false, only = listOf("phone")) { val s = remember { app.getSharedPreferences("orbit", Context.MODE_PRIVATE).edit().remove("profile_cover").remove("profile_bio").remove("profile_link").commit(); state(3).apply { yourOrbitPosts = emptyList(); posts = emptyList(); friendsPosts = emptyList() } }; OrbitShell(s, true, false) { ProfileScreen(s) } }; settle() }
    @Test fun chat() { draw("chat", only = listOf("phone", "tablet")) { val s = remember { state(2).apply { pendingChatHandle = "kofi.films" } }; OrbitShell(s, true, true) { InboxScreen(s) } }; settle() }
    @Test fun inbox() { draw("inbox") { val s = remember { state(2) }; OrbitShell(s, true, true) { InboxScreen(s) } }; draw("inbox", dark = false, only = listOf("phone")) { val s = remember { state(2) }; OrbitShell(s, true, false) { InboxScreen(s) } }; settle() }
    @Test fun comments() {
        val all = mutableStateListOf<OrbitComment>().apply { addAll(Sample.comments()) }
        draw("comments") { val s = remember { state(0).apply { comments[posts[0].key] = all; commentsFor = posts[0] } }; OrbitShell(s, true, true) { HomeScreen(s) } }
        draw("comments", dark = false, only = listOf("phone")) { val s = remember { state(0).apply { comments[posts[0].key] = all; commentsFor = posts[0] } }; OrbitShell(s, true, false) { HomeScreen(s) } }
        settle()
    }
    /** Watching a live your own way, on a small phone, sideways, folded and on a tablet. */
    @Test fun watching() {
        val told = mapOf(LiveNudge.Again to 5, LiveNudge.Slower to 0, LiveNudge.Loving to 21)
        draw("watch-view") { LiveText { LiveViewSheet(LiveWatchMode.Full, LiveChoices(), true, canFloat = true, metered = true, {}, {}, {}, {}, {}) } }
        draw("watch-told") { LiveText { androidx.compose.foundation.layout.Column { LiveToldBar(told, {}, {}); LiveNudgeRow(setOf(LiveNudge.Slower), {}) }; LiveToldSheet(told, {}, {}) } }
        val soon = LiveDate("d", "h", "a.rather.long.name", "Harmonies, sing with me and bring your own song this time", "Music", "followers", System.currentTimeMillis() + 90_000_000)
        draw("live-soon") { LiveText { LiveListPage(emptyList(), false, false, true, true, {}, {}, {}, {}, {}, listOf(soon.copy(mine = true, asked = 12), soon.copy(id = "e"))) } }
        draw("live-friends") { LiveText { LiveTogetherSheet(LiveFriends(listOf(LivePerson("1", "a.rather.long.name"), LivePerson("2", "lulu.sings"))), true, false, {}, {}, {}) } }
        draw("live-dock") { LiveText { androidx.compose.foundation.layout.Column { LiveCommandDock(false, false, true, true, false, true, false, 0, 0, "Ask", null, LiveTool.Questions, true, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, friends = LiveDockFriends(true, 12) {}) } } }
        draw("live-share") { LiveText { LiveShareSheet("a.rather.long.name", LiveAudience.of("followers"), Sample.people, {}, {}, {}, {}) } }
        draw("live-schedule") { LiveText { LiveDateSheet(soon, "Harmonies", false, {}, {}, {}, {}) } }
        draw("watch-leave") { LiveText { LiveBeforeYouGo("Can I use brown rice instead of the long one?", true, {}, {}, {}) } }
        draw("watch-listen") { LiveText { androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) { LiveListenPage("mamaj.pots", true, maxHeight, {}) } } }
        settle()
    }
    @Test fun parts() { for (dark in listOf(true, false)) draw("parts", dark, listOf("phone")) { BlueprintSheet() }; settle() }
    @Test fun machine() { for (dark in listOf(true, false)) draw("machine", dark, listOf("phone")) { MachineSheet() } }

    @Test fun songs() {
        draw("songs") { SongsPage(true, false, Sample.songs, "", SongShelf.All, Sample.songs[2], true, { 83_000 }, false, {}, {}, {}, {}, {}, {}, {}, {}) }
        draw("songs-artists", only = listOf("phone")) { SongsPage(true, false, Sample.songs, "", SongShelf.Artists, null, false, { 0 }, false, {}, {}, {}, {}, {}, {}, {}, {}) }
        draw("songs-ask") { SongsPage(false, false, null, "", SongShelf.All, null, false, { 0 }, false, {}, {}, {}, {}, {}, {}, {}, {}) }
        draw("songs-none", only = listOf("small", "phone")) { SongsPage(true, false, emptyList(), "", SongShelf.All, null, false, { 0 }, false, {}, {}, {}, {}, {}, {}, {}, {}) }
        settle()
    }
    @Test fun choosingThePart() {
        draw("part") { PartPage(AddedSound("a", "Palm Wine Sunday", 214_000, 0.5f, 61_000), 18_000, Sample.shape(214_000), true, { 7_000 }, { m -> Box(m.aspectRatio(9f / 16f).background(OrbitBone.copy(alpha = OrbitAlpha.edge))) }, {}, {}, {}, {}) }
        draw("part-reading", only = listOf("phone")) { PartPage(AddedSound("a", "Palm Wine Sunday", 214_000), 18_000, null, false, { 0 }, { m -> Box(m.aspectRatio(16f / 9f).background(OrbitBone.copy(alpha = OrbitAlpha.edge))) }, {}, {}, {}, {}) }
        settle()
    }

    @Test fun choosingAnyLength() {
        val shape = Sample.shape(214_000)
        draw("song-part") { SongPartPage("Palm Wine Sunday", SoundShape.best(shape.levels, 214_000), shape, true, { 47_000 }, false, { _, _ -> }, {}, {}, {}, {}) }
        draw("song-part-long", only = listOf("phone")) { SongPartPage("Night Bus Home (the long version from the album nobody bought)", SongPart(20_000, 180_000, 214_000), shape, false, { 0 }, false, { _, _ -> }, {}, {}, {}, {}) }
        draw("song-part-reading", only = listOf("phone")) { SongPartPage("Copper Wire", SongPart(0, 30_000, 170_000), null, true, { 4_000 }, true, { _, _ -> }, {}, {}, {}, {}) }
        val song = SongToRecord(AddedSound("a", "Palm Wine Sunday", 214_000), SongPart(40_000, 60_000, 214_000), AddedSound("b", "", 62_500))
        draw("song-pill", only = listOf("small", "phone")) { Column(Modifier.padding(OrbitSpace.xl), verticalArrangement = Arrangement.spacedBy(OrbitSpace.md)) { SongPill(null, {}, {}); SongPill(song, {}, {}); SongPill(song.copy(whole = song.whole.copy(name = Sample.songs[2].title)), {}, {}) } }
        settle()
    }

    @Test fun syncing() {
        val moments = listOf(0.9 to true, 2.1 to false, 3.3 to true, 4.2 to true, 5.9 to false, 7.4 to true, 8.8 to true, 10.1 to false, 11.6 to true, 13.0 to true, 14.4 to false, 16.2 to true).map { (t, cut) -> Moment(t, cut, 0.8) }
        val beats = SongBeat.Beats(104.0, DoubleArray(40) { 0.31 + it * 60 / 104.0 }); val ticks = beats.times.map { Math.round(it * 1000) }
        val natural = SyncMatch.bend(moments, beats, 0.5, 18.0, 0.10); val tight = SyncMatch.bend(moments, beats, 0.5, 18.0, 0.25); val frames = List(8) { Sample.still(it) }
        draw("sync-tell") { SyncTell({}, {}) }
        draw("sync-watch", only = listOf("phone")) { SyncWork(SyncNews(0, 0.46f, 18_000), frames) {} }
        draw("sync-listen", only = listOf("phone")) { SyncWork(SyncNews(1, 1f, 18_000, moments), frames) {} }
        draw("sync-match") { SyncWork(SyncNews(2, 1f, 18_000, moments, 104.0, ticks, tight), frames) {} }
        val cut = AddedSound("c.wav", "Palm Wine Sunday", 25_000, fromMs = 500); val track = AddedSound("a.mp3", "Palm Wine Sunday", 214_000, 0.5f, 40_000); val facts = VideoFacts(1080, 1920, 18_000, 9_000_000)
        fun synced(mode: SyncMode) = VideoEdit(track = track, sync = Synced(mode, cut, natural, tight, 104.0, moments.map { Math.round(it.t * 1000) }, moments.map { it.cut }, ticks, "a.mp3", 40_000, 0, 0))
        for ((name, edit) in listOf("sync-tight" to synced(SyncMode.Tight), "sync-original" to synced(SyncMode.Original), "sync-before" to VideoEdit(track = track))) draw(name) {
            EditorPage(edit, facts, frames, EditTool.Sound, 6_000, true, null, false, false, { m -> Box(m.aspectRatio(9f / 16f).background(OrbitBone.copy(alpha = OrbitAlpha.edge))) }, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {})
        }
        settle()
    }

    @Test fun aSongInTheEditor() {
        val cut = AddedSound("c.wav", "Palm Wine Sunday", 62_500); val facts = VideoFacts(1080, 1920, 61_000, 9_000_000)
        val tied = songEdit(cut, 700, 60_000, 61_000, 43); val loose = VideoEdit(track = AddedSound("a.mp3", "Palm Wine Sunday", 214_000, 0.5f, 40_000))
        for ((name, edit) in listOf("editor-tied" to tied, "editor-loose" to loose)) draw(name, only = listOf("small", "phone")) {
            EditorPage(edit, facts, emptyList(), EditTool.Sound, 9_000, true, null, false, false, { m -> Box(m.aspectRatio(9f / 16f).background(OrbitBone.copy(alpha = OrbitAlpha.edge))) }, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {})
        }
        settle()
    }

    private fun settle() = assertTrue(report.distinct().joinToString("\n"), report.isEmpty())
}
