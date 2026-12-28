package com.devbangs.orbit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoutesTest {
    @Test
    fun theTopScreenIsTheOneShownAndClosingUncoversTheNext() {
        val s = OrbitState().apply { tab = 3; settingsOpen = true; publicProfileHandle = "ama"; profilePlayerPosts = listOf(FeedPost("ama", "", "", "", "0", "0", videoUrl = "https://v")) }
        assertEquals(listOf("player", "profile:ama", "settings", "tab:3"), s.openRoutes().map { it.key })
        s.close(s.openRoutes().first()); assertEquals("profile:ama", s.openRoutes().first().key)
        s.close(s.openRoutes().first()); s.close(s.openRoutes().first()); assertEquals("tab:3", s.openRoutes().single().key)
        s.searchOpen = true; s.go(2); assertEquals(listOf("tab:2"), s.openRoutes().map { it.key })
    }

    @Test
    fun backLooksLikeBack() {
        val tab = Route.Tab(0); val profile = Route.Profile("a"); val player = Route.Player(emptyList())
        assertFalse(goesBack(tab, profile)); assertTrue(goesBack(profile, tab)); assertFalse(goesBack(profile, player)); assertTrue(goesBack(player, profile)); assertFalse("tabs are side by side", goesBack(Route.Tab(3), tab))
        assertEquals("a name in capitals is the same person", Route.Profile("AMA"), Route.Profile("ama"))
    }

    @Test
    fun eachScreenAsksForItsOwnSpace() {
        val s = OrbitState()
        s.frameOf(Route.Tab(0), signedIn = true, themedDark = false).let { assertTrue(it.bar && it.dark); assertFalse(it.top) }
        s.frameOf(Route.Tab(2), signedIn = true, themedDark = false).let { assertTrue(it.bar && it.top); assertFalse(it.dark) }
        s.inboxChatOpen = true; s.frameOf(Route.Tab(2), true, false).let { assertFalse(it.bar); assertTrue("the field stays above the keyboard", it.bottom) }
        s.frameOf(Route.Tab(0), true, false).let { assertTrue("an open chat doesn't hide Home's bar", it.bar) }
        assertTrue(s.frameOf(Route.Player(emptyList()), true, false).dark)
    }

    @Test
    fun theVideoAndTheCommentsMoveAsOne() {
        val stage = CommentStage().apply { space = 1000f }
        fun open(to: Float) { stage.movement = androidx.compose.animation.core.Animatable(to) }
        assertEquals(Triple(1f, 0f, 0f), stage.place(900f, 1800f, 2000f, 80f))
        open(1f)
        val (scale, _, y) = stage.place(900f, 1800f, 2000f, 80f)
        assertEquals("it ends exactly where the comments begin", 1000f, y + 1800f * scale, 0.5f)
        var last = 1f
        for (i in 0..100) { open(i / 100f); val now = stage.place(900f, 1800f, 2000f, 80f).first; assertTrue("no jump at $i", last - now in -0.0001f..0.02f); last = now }
        open(0.5f); assertEquals("buttons are gone by half way", 0f, stage.chrome, 0f)
        stage.beside = true; assertEquals(-250f, stage.place(900f, 1800f, 2000f, 80f).second, 0.01f)
    }

    @Test
    fun likesOfOneVideoAreToldOnce() {
        fun n(id: String, kind: String, who: String, post: String?) = OrbitNotice(id, kind, "", who, post, null, "2026-12-28T10:00:00Z", id == "2")
        val groups = InboxLogic.together(listOf(n("1", "like", "ama", "p"), n("2", "like", "ben", "p"), n("3", "comment", "ama", "p"), n("4", "like", "cy", "p"), n("5", "like", "dee", "q")))
        assertEquals(listOf("ama and 2 others", "ama", "dee"), groups.map { it.who }); assertTrue("one new one makes it new", groups[0].unread)
        assertTrue(NoticeFilter.Likes.keeps(n("1", "save", "a", "p")) && !NoticeFilter.Likes.keeps(n("1", "comment", "a", "p")) && NoticeFilter.All.keeps(n("1", "penalty", "a", null)))
    }
}
