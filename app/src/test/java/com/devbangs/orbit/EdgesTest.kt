package com.devbangs.orbit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Insets
import android.graphics.Paint
import android.view.WindowInsets
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * A phone is not an empty rectangle. It has a clock at the top, buttons at the bottom and a keyboard that covers half of
 * it. Every page is drawn here with all three, because two of them once put their title under the clock and hid the
 * field somebody was typing in, and no picture without a clock could show it.
 */
@RunWith(RobolectricTestRunner::class)
class EdgesTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val app: Context get() = ApplicationProvider.getApplicationContext()
    private val wrong = ArrayList<String>()
    private lateinit var view: androidx.compose.ui.platform.ComposeView
    private var first = true

    private val dp get() = app.resources.displayMetrics.density
    private val clock get() = (36 * dp).toInt()
    private val buttons get() = (48 * dp).toInt()
    private val keyboard get() = (330 * dp).toInt()

    private fun step(times: Int = 6) = repeat(times) { rule.mainClock.advanceTimeBy(160); org.robolectric.shadows.ShadowLooper.idleMainLooper(); Thread.sleep(8) }

    private fun bars(typing: Boolean) {
        rule.runOnUiThread {
            val b = WindowInsets.Builder().setInsets(WindowInsets.Type.statusBars(), Insets.of(0, clock, 0, 0)).setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, buttons))
                .setVisible(WindowInsets.Type.statusBars(), true).setVisible(WindowInsets.Type.navigationBars(), true)
            if (typing) b.setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, keyboard)).setVisible(WindowInsets.Type.ime(), true)
            view.dispatchApplyWindowInsets(b.build())
        }
        step()
    }

    private fun open(page: @Composable () -> Unit) = open(false, page)
    private fun open(mouse: Boolean, page: @Composable () -> Unit) {
        app.getSharedPreferences("orbit", Context.MODE_PRIVATE).edit()
            .putString("auth_email", "a@b.c").putString("auth_uid", "me").putString("auth_access", "x").putString("handle", "ama.k").putBoolean("has_name", true).putBoolean("onboarded", true).commit()
        if (first) { Sample.pictures(app); Sample.lastTime(app) }
        Net.pretend(false)
        RuntimeEnvironment.setQualifiers("+w360dp-h780dp-port-xhdpi")
        rule.activityRule.scenario.recreate()
        rule.activityRule.scenario.onActivity { a ->
            view = androidx.compose.ui.platform.ComposeView(a)
            a.setContentView(view)
            view.setContent {
                CompositionLocalProvider(LocalOrbitWindow provides rememberOrbitWindow().copy(mouse = mouse), LocalCommentStage provides remember { CommentStage() }) { Themed(true) { Box(Modifier.fillMaxSize()) { page() } } }
            }
        }
        first = false
        rule.mainClock.autoAdvance = false
        step(); bars(typing = false)
    }

    private fun nodes(what: SemanticsMatcher) = rule.onAllNodes(what, useUnmergedTree = true).fetchSemanticsNodes().filter { it.boundsInRoot.width > 0 && it.boundsInRoot.height > 0 }
    private fun SemanticsNode.says() = (config.getOrNull(SemanticsProperties.Text)?.joinToString() ?: config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString() ?: "something").take(40)
    /** Somebody can bring it clear by scrolling. Videos that are swiped through one by one never are: the words on one stay where they are. */
    private fun SemanticsNode.scrolls(): Boolean = generateSequence(this) { it.parent }.any { it.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null && it.config.getOrNull(SemanticsActions.PageDown) == null && it.config.getOrNull(SemanticsActions.PageUp) == null }
    private val words = SemanticsMatcher("words or a button") { it.config.getOrNull(SemanticsProperties.Text) != null || it.config.getOrNull(SemanticsActions.OnClick) != null && it.config.getOrNull(SemanticsProperties.ContentDescription) != null }

    private val chat = SemanticsMatcher("the field of a chat") { n -> n.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it.startsWith("Message kofi") } == true }

    private fun look(name: String, typing: Boolean = false) {
        val high = rule.onRoot().fetchSemanticsNode().size.height
        for (n in nodes(words)) {
            if (n.boundsInRoot.top < clock - 1) wrong += "$name: \"${n.says()}\" is under the clock"
            if (!typing && !n.scrolls() && n.boundsInRoot.bottom > high - buttons + 1 && n.boundsInRoot.height < high / 3) wrong += "$name: \"${n.says()}\" is under the phone's buttons"
        }
        // Two things to tap never lie on each other. A photo and the small mark on it may touch.
        val taps = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)).fetchSemanticsNodes().filter { it.boundsInRoot.let { b -> b.width > 0 && b.height > 0 && b.height < high / 3 } }
        for ((i, a) in taps.withIndex()) for (b in taps.drop(i + 1)) {
            if (generateSequence(a.parent) { it.parent }.any { it.id == b.id } || generateSequence(b.parent) { it.parent }.any { it.id == a.id }) continue
            val sizes = listOf(a, b).map { it.boundsInRoot.width * it.boundsInRoot.height }
            // A photo on a cover, or a mark on a photo: something small that is meant to be on something large.
            if (sizes.max() > sizes.min() * 4) continue
            val both = a.boundsInRoot.intersect(b.boundsInRoot); if (both.width <= 0 || both.height <= 0) continue
            if (both.width * both.height > 0.4f * minOf(a.boundsInRoot.let { it.width * it.height }, b.boundsInRoot.let { it.width * it.height })) wrong += "$name: \"${a.says()}\" lies on \"${b.says()}\""
        }
        val picture = rule.onRoot().captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, true)
        Canvas(picture).apply {
            val grey = Paint().apply { color = 0xFFB9B9BE.toInt(); textSize = 15 * dp; isAntiAlias = true }
            drawText("18:49", 20 * dp, 25 * dp, grey); drawRoundRect(picture.width - 44 * dp, 13 * dp, picture.width - 20 * dp, 26 * dp, 6 * dp, 6 * dp, grey)
            if (typing) drawRect(0f, (picture.height - keyboard).toFloat(), picture.width.toFloat(), picture.height.toFloat(), Paint().apply { color = 0xFFE3E3E6.toInt() })
        }
        File("build/screens").apply { mkdirs() }.resolve("edge-${name.replace(' ', '-')}${if (typing) "-typing" else ""}.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Types in the last field of the page. It has to stay above the keyboard, and so does [then], the button that comes after it. */
    private fun type(name: String, then: String? = null) {
        val fields = rule.onAllNodes(hasSetTextAction()); val last = fields.fetchSemanticsNodes().lastIndex; if (last < 0) { wrong += "$name: there is nothing to type in"; return }; val field = fields[last]
        field.performClick(); step(2)
        if (field.fetchSemanticsNode().config.getOrNull(SemanticsProperties.Focused) != true) wrong += "$name: tapping the field doesn't start typing"
        bars(typing = true); step(10)
        val top = rule.onRoot().fetchSemanticsNode().size.height - keyboard
        // Here a page only has to have room to scroll in. That it scrolls by itself is for a real keyboard to show: KeyboardOnDeviceTest.
        fun reach(n: SemanticsNode) {
            val list = generateSequence(n) { it.parent }.firstOrNull { it.config.getOrNull(SemanticsActions.ScrollBy) != null } ?: return
            val by = n.positionInWindow.y + n.size.height - (top - 12 * dp)
            if (by > 0) { rule.runOnUiThread { list.config[SemanticsActions.ScrollBy].action?.invoke(0f, by) }; step(8) }
        }
        reach(field.fetchSemanticsNode()); if (then != null) rule.onAllNodes(hasText(then)).fetchSemanticsNodes().firstOrNull()?.let(::reach)
        val at = field.fetchSemanticsNode().boundsInWindow
        if (at.height < 12 * dp || at.bottom > top + 1) wrong += "$name: the keyboard covers the field, which ends at ${(at.bottom / dp).toInt()} with the keyboard at ${(top / dp).toInt()}"
        if (then != null && nodes(hasText(then)).none { it.boundsInRoot.bottom <= top + 1 && it.boundsInRoot.height > 8 * dp }) wrong += "$name: the keyboard covers \"$then\""
        look(name, typing = true)
    }

    private fun shell(edit: OrbitState.() -> Unit): @Composable () -> Unit = {
        val s = remember { OrbitState().apply { posts = Sample.posts; yourOrbitPosts = Sample.posts; friends = Sample.people; friendsPosts = Sample.posts; yourOrbitReady = true; friendsReady = true; loadState = 2; edit() } }
        OrbitShell(s, signedIn = true, themedDark = true) { OrbitScreen(s, it, true) }
    }

    private fun settle() = assertTrue(wrong.distinct().joinToString("\n"), wrong.isEmpty())

    @Test
    fun tabsAndWhatOpensFromThem() {
        for ((i, n) in listOf("home", "friends", "inbox", "you").withIndex()) { open(shell { tab = i }); look(n) }
        open(shell { publicProfileHandle = "kofi.films" }); look("someone")
        open(shell { profilePlayerPosts = Sample.posts }); look("player")
        open(shell { followingListOpen = true }); look("following")
        open(shell { searchOpen = true }); look("search"); type("search")
        open(shell { tab = 3; editingProfile = true }); look("edit profile"); type("edit profile")
        Launches.show(listOf(Launch("l", LaunchState.Run, LaunchGoal.Views, null, 3, 2, Sample.posts[1], people = 9, byDay = listOf(5, 4), ownByDay = listOf(1, 2)), Launch("m", LaunchState.Done, LaunchGoal.Views, null, 3, 3, Sample.posts[2], people = 4, byDay = listOf(3, 1, 0))))
        for ((n, at) in listOf("deck" to PromoteAt.Deck, "past" to PromoteAt.Past, "results" to PromoteAt.Results("l"), "sent" to PromoteAt.Sent("l"), "look" to PromoteAt.Look(Sample.posts[0]))) { open(shell { promoting = listOf(at) }); step(12); look("promote $n") }
        Launches.show(null)
        open(shell { tab = 2; pendingChatHandle = "kofi.films" }); run { var n = 0; while (nodes(chat).isEmpty() && n++ < 60) { step(2); Thread.sleep(30) } }; bars(typing = false); look("chat"); if (nodes(chat).isEmpty()) wrong += "chat: it never opened"; type("chat")
        settle()
    }

    @Test
    fun everyPageOfSettings() {
        for (p in listOf<String?>(null) + SettingsCatalog.entries.map { it.destination }.distinct() + listOf("standing", "review", "birthday", "fix_birthday", "delete", "blocked", "permissions", "help")) {
            open(shell { settingsOpen = true; settingsPage = p }); look("settings ${p ?: "main"}")
            if (p == "fix_birthday") type("settings fix_birthday", "Send")
            if (p == "delete") type("settings delete", "Delete my account")
        }
        settle()
    }

    @Test
    fun pagesBeforeTheFrame() {
        open { AgeSteps({ null }, null, null, "Log out") {} }; look("age"); type("age", "Continue")
        open { TeenPage {} }; look("teen")
        open { ClosedAccountScreen(MyAge(null, "child"), {}, {}) }; look("closed")
        rule.onNode(hasText("I entered the wrong date")).performClick(); step(); bars(typing = false); look("closed fix"); type("closed fix", "Send")
        open { ClosedAccountScreen(MyAge(null, "child"), {}, {}) }
        rule.onNode(hasText("Delete it now")).performClick(); step(); bars(typing = false); look("closed delete"); type("closed delete", "Delete my account")
        settle()
    }

    /** Many phones say they have a mouse when nobody has seen one. Every icon then has a label around it, and has to stay where it was. */
    @Test
    fun aMouseMovesNothing() {
        // Whole buttons: the name of an icon and what takes its tap are two pieces.
        fun places() = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)).fetchSemanticsNodes().filter { it.boundsInRoot.width > 0 }.map { it.says() to it.boundsInRoot }.sortedBy { it.toString() }
        for ((name, page) in listOf(
            "home" to shell { tab = 0 }, "friends" to shell { tab = 1 }, "inbox" to shell { tab = 2 }, "you" to shell { tab = 3 }, "player" to shell { profilePlayerPosts = Sample.posts },
            "settings" to shell { settingsOpen = true }, "search" to shell { searchOpen = true }, "following" to shell { followingListOpen = true }
        )) {
            open(mouse = false, page); step(6); val without = places()
            open(mouse = true, page); step(6); look("$name with a mouse"); val with = places()
            if (without.isEmpty()) wrong += "$name: nothing to tap was found"
            for ((what, at) in without) if (with.none { it.first == what && kotlin.math.abs(it.second.left - at.left) < 2 * dp && kotlin.math.abs(it.second.top - at.top) < 2 * dp }) wrong += "$name: \"$what\" moves from $at to ${with.filter { it.first == what }.map { it.second }}"
        }
        settle()
    }

    /** The real top line over videos nobody would choose for a picture of the design. */
    @Test
    fun theTopLineOverAnyVideo() {
        val scenes = mapOf<String, (Canvas, Paint, Float, Float) -> Unit>(
            "curtain" to { v, p, w, h -> v.drawColor(0xFF17120F.toInt()); p.color = 0xFFBE9862.toInt(); v.drawPath(android.graphics.Path().apply { moveTo(w * .27f, 0f); lineTo(w * .61f, 0f); lineTo(w * .60f, h * .3f); lineTo(w * .2f, h * .3f); close() }, p) },
            "white" to { v, _, _, _ -> v.drawColor(0xFFF6F5F2.toInt()) },
            "night" to { v, _, _, _ -> v.drawColor(0xFF101318.toInt()) },
            "sky" to { v, p, _, h -> p.shader = android.graphics.LinearGradient(0f, 0f, 0f, h, 0xFF8EC5F0.toInt(), 0xFFF3E3C8.toInt(), android.graphics.Shader.TileMode.CLAMP); v.drawPaint(p) }
        )
        for ((name, paint) in scenes) {
            val post = Sample.posts[0].copy(videoUrl = "https://example.test/$name.mp4")
            Kept.keepPicture(app, "${post.videoUrl}#first", Bitmap.createBitmap(540, 960, Bitmap.Config.ARGB_8888).also { paint(Canvas(it), Paint().apply { isAntiAlias = true }, 540f, 960f) })
            open(shell { tab = 0; posts = listOf(post) }); step(10); look("top $name")
        }
        settle()
    }

    @Test
    fun signedOutAndDrafts() {
        for (t in listOf("Friends", "Inbox", "Profile")) { open { SignedOutScreen(t, "Log in to see it.", Ph.UserBold) {} }; look("signed out $t") }
        open { Box(Modifier.statusBarsPadding()) { DraftsPage(emptyList(), {}, {}, {}) } }; look("drafts")
        settle()
    }
}
