package com.devbangs.orbit

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Passing a live on, and coming in through a link. The pictures go to app/build/screens. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h774dp-port-xhdpi")
class LiveShareTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val friends = listOf("lulu.sings", "aunty.bee", "kofi.kicks").map { SocialPerson("id-$it", it, it, "") }

    private fun open(content: @Composable () -> Unit) {
        Net.pretend(false)
        rule.setContent { Themed(true) { LiveText { Box(Modifier.fillMaxSize().background(OrbitVoid)) { content() } } } }
        rule.waitForIdle()
    }

    private fun picture(name: String) = File("build/screens").apply { mkdirs() }.resolve("share-$name.png").outputStream().use { rule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }

    @Test
    fun onlyOurOwnAddressesCount() {
        assertEquals("https://mebs.app/nalipo/live/ama.k", LiveLink.of("Ama.K")); assertEquals("ama.k", LiveLink.host(LiveLink.of("ama.k"))); assertEquals("a link with something behind it", "ama.k", LiveLink.host("https://mebs.app/nalipo/live/ama.k?from=chat#now"))
        for (no in listOf(
            null, "", "nonsense", "http://mebs.app/nalipo/live/ama.k", "https://mebs.app.evil.example/nalipo/live/ama.k", "https://evil.example/nalipo/live/ama.k", "https://mebs.app@evil.example/nalipo/live/ama.k", "https://evil@mebs.app/nalipo/live/ama.k",
            "https://mebs.app:444/nalipo/live/ama.k", "https://mebs.app/nalipo/live/", "https://mebs.app/nalipo/live/a/b", "https://mebs.app/nalipo/live/a%2Fb", "https://mebs.app/nalipo/live/a%20b", "https://mebs.app/orbit/privacy", "https://mebs.app/orbit/live/ama.k", "orbit://live/ama.k", "https://mebs.app/nalipo/live/${"a".repeat(41)}"
        )) assertNull("$no", LiveLink.host(no))
    }

    @Test
    fun aLinkInAMessage() {
        assertEquals("ama.k", LiveLink.inWords(LiveLink.words("Rice from start to finish", "ama.k"))); assertEquals("a full stop ends the sentence", "ama.k", LiveLink.inWords("Come: https://mebs.app/nalipo/live/ama.k. Now!"))
        assertNull(LiveLink.inWords("https://mebs.app.evil.example/nalipo/live/ama.k")); assertNull(LiveLink.inWords("https://mebs.app/nalipo/live/ama.k/more")); assertNull(LiveLink.inWords("see mebs.app/orbit"))
        assertEquals("ama is live\nhttps://mebs.app/nalipo/live/ama", LiveLink.words("", "ama"))
    }

    @Test
    fun androidHandsTheLinkToOrbit() {
        val c = rule.activity; fun opens(link: String) = c.packageManager.queryIntentActivities(Intent(Intent.ACTION_VIEW, Uri.parse(link)).addCategory(Intent.CATEGORY_BROWSABLE).setPackage(c.packageName), 0).map { it.activityInfo.name.substringAfterLast('.') }
        assertEquals(listOf("MainActivity"), opens(LiveLink.of("ama.k"))); assertEquals("the legal pages stay in the browser", emptyList<String>(), opens("https://mebs.app/orbit/privacy"))
    }

    @Test
    fun whatIsSaidAfterSending() {
        assertEquals("Sent", LiveLink.sentWords(1, 1, null)); assertEquals("Sent to 3 friends", LiveLink.sentWords(3, 3, null)); assertEquals("Sent to 2 of 3. They don't take messages", LiveLink.sentWords(2, 3, "They don't take messages"))
        assertEquals("Couldn't send that. Check your connection.", LiveLink.sentWords(0, 2, null))
    }

    @Test
    fun theThreeWays() {
        var copied = 0; var out = 0; var sent = emptyList<String>()
        open { LiveShareSheet("mamaj.pots", LiveAudience.Public, friends, { copied++ }, { out++ }, { sent = it.map { f -> f.username } }, {}) }
        rule.onNodeWithText("mebs.app/nalipo/live/mamaj.pots").assertExists(); picture("sheet"); rule.onNodeWithText("Copy link").performClick(); rule.onNodeWithText("Other apps").performClick(); assertEquals(1 to 1, copied to out)
        rule.onNodeWithText("Send to friends").performClick(); rule.waitForIdle(); rule.onNodeWithText("Pick who to send it to").performClick(); assertTrue(sent.isEmpty())
        rule.onNodeWithText("lulu.sings").performClick(); rule.onNodeWithText("kofi.kicks").performClick(); rule.waitForIdle(); picture("friends"); rule.onNodeWithText("Send to 2").performClick(); assertEquals(listOf("lulu.sings", "kofi.kicks"), sent)
    }

    @Test
    fun aLiveForSomeSaysThatTheLinkIsNoWayIn() {
        open { LiveShareSheet("mamaj.pots", LiveAudience.of("followers"), emptyList(), {}, {}, {}, {}) }
        rule.onNodeWithText("This live is for followers. Nobody else gets in with the link.").assertExists(); assertEquals("nobody to send it to", 0, rule.onAllNodesWithText("Send to friends").fetchSemanticsNodes().size)
    }

    @Test
    fun anEmptyLiveIsRemindedToInvitePeople() {
        fun pick(viewers: Int, elapsed: Long = 30_000, used: Set<LiveNextKind> = emptySet(), waiting: Int = 0) = LiveNextLogic.pick(LiveMoment(100_000, elapsed, viewers, waiting = waiting, used = used))
        assertEquals("Nobody is here yet. Invite people", pick(0)?.text); assertEquals("Bring more people in", pick(5)?.text); assertNull("enough people", pick(8)); assertNull("give them a moment", pick(0, elapsed = 5_000)); assertNull("once", pick(0, used = setOf(LiveNextKind.Share)))
        assertEquals("whoever is here comes first", LiveNextKind.Held, pick(3, waiting = 1)?.kind)
    }
}
