package com.devbangs.orbit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale
import java.util.TimeZone

class InboxTest {
    private val utc = TimeZone.getTimeZone("UTC")
    private val now = LiveLogic.parseTimeMs("2026-12-27T16:30:00Z")
    private fun notice(id: String, kind: String, who: String, at: String, post: String? = null, body: String = "") =
        OrbitNotice(id, kind, body, who, post, null, at, false)

    @Test
    fun daysFollowTheCalendarAndNotTheClock() {
        assertEquals(1, InboxLogic.daysAgo(LiveLogic.parseTimeMs("2026-12-26T23:59:00Z"), now, utc))
        assertEquals(0, InboxLogic.daysAgo(LiveLogic.parseTimeMs("2026-12-27T00:01:00Z"), now, utc))
        // The night the clocks go forward is only 23 hours long.
        val ny = TimeZone.getTimeZone("America/New_York")
        assertEquals(1, InboxLogic.daysAgo(LiveLogic.parseTimeMs("2026-03-08T06:00:00Z"), LiveLogic.parseTimeMs("2026-03-09T05:00:00Z"), ny))
    }

    @Test
    fun activityIsGroupedByDayNewestFirst() {
        val rows = InboxLogic.activity(
            listOf(notice("a", "like", "kai", "2026-12-26T21:14:00Z", "p1"), notice("b", "comment", "zuri", "2026-12-27T15:48:00.123456+00:00", "p1", "Nice"), notice("m", "message", "kai", "2026-12-27T16:00:00Z")),
            listOf(notice("f", "follow", "nova", "2026-12-27T16:02:00Z"), notice("g", "follow", "old", "2026-11-01T10:00:00Z"))
        )
        val sections = InboxLogic.sections(rows, now, utc)
        assertEquals(listOf("Today", "Yesterday", "Earlier"), sections.map { it.title })
        assertEquals(listOf("f", "b"), sections[0].notices.map { it.id })
    }

    @Test
    fun likingTwiceShowsOnceButEveryCommentShows() {
        val rows = InboxLogic.activity(
            listOf(
                notice("1", "like", "kai", "2026-12-27T16:15:00Z", "p1"), notice("2", "like", "kai", "2026-12-27T16:14:00Z", "p1"), notice("3", "like", "kai", "2026-12-27T16:13:00Z", "p2"),
                notice("4", "comment", "kai", "2026-12-27T16:12:00Z", "p1", "a"), notice("5", "comment", "kai", "2026-12-27T16:11:00Z", "p1", "b"), notice("6", "follow", "Kai", "2026-12-27T10:00:00Z")
            ),
            listOf(notice("follow-kai", "follow", "kai", "2026-12-27T10:00:00Z"))
        )
        assertEquals(listOf("1", "3", "4", "5", "6"), rows.map { it.id })
    }

    @Test
    fun timesReadNaturally() {
        fun thread(at: String) = InboxLogic.threadTime(at, now, utc, Locale.US)
        assertEquals("now", thread("2026-12-27T16:29:30Z"))
        assertEquals("8m", thread("2026-12-27T16:22:00Z"))
        assertEquals("09:05", thread("2026-12-27T09:05:00Z"))
        assertEquals("Yesterday", thread("2026-12-26T09:05:00Z"))
        assertEquals("Thu", thread("2026-12-24T09:05:00Z"))
        assertEquals("1 Nov", thread("2026-11-01T09:05:00Z"))
        assertEquals("", thread(""))
        assertEquals("16:15", InboxLogic.noticeTime("2026-12-27T16:15:00Z", now, utc, Locale.US))
        assertEquals("21:14", InboxLogic.noticeTime("2026-12-26T21:14:00Z", now, utc, Locale.US))
    }

    @Test
    fun rowsSayWhatHappened() {
        assertEquals("liked your video", InboxLogic.phrase(notice("1", "like", "k", "", body = "liked your video")))
        assertEquals("commented: Nice house \uD83D\uDD25", InboxLogic.phrase(notice("1", "comment", "k", "", body = "Nice\nhouse \uD83D\uDD25")))
        assertEquals("followed you", InboxLogic.phrase(notice("1", "follow", "k", "")))
        assertEquals("added you to their orbit", InboxLogic.phrase(notice("1", "orbit", "k", "", body = "added you to their orbit")))
    }

    @Test
    fun searchFindsPeopleAndWords() {
        val threads = listOf(ConversationPreview("1", "a", "nova", "see you", "", false), ConversationPreview("2", "b", "kai", "Hello Nova", "", false), ConversationPreview("3", "c", "zuri", "ok", "", false))
        assertEquals(listOf("1", "2"), InboxLogic.search(threads, " @nova").map { it.id })
        assertEquals(3, InboxLogic.search(threads, "  ").size)
    }

    @Test
    fun anotherAccountNeverSeesTheLastOnesInbox() {
        InboxCache.keep("one", listOf(notice("1", "like", "k", "")), emptyList())
        InboxCache.keep("one", null, null)
        assertEquals(1, InboxCache.notices!!.size)
        InboxCache.open("two")
        assertNull(InboxCache.notices)
        assertNull(InboxCache.threads)
    }
}
