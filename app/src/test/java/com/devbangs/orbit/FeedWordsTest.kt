package com.devbangs.orbit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedWordsTest {
    private fun found(caption: String) = FeedWords.links(caption).map { it.word }

    @Test
    fun hashtagsAndNamesInACaptionOpen() {
        assertEquals(listOf("#STEM", "#tech"), found("Late session at the keyboard.\n#STEM #tech"))
        assertEquals(listOf("@ama.k", "#Freetown"), found("With @ama.k. (#Freetown)"))
        assertEquals(listOf("#été"), found("#été!"))
        FeedWords.links("a #b c").single().let { assertEquals("#b", "a #b c".substring(it.from, it.to)) }
    }

    @Test
    fun addressesAndLooseSignsStayPlain() {
        assertEquals(emptyList<String>(), found("Write to me@example.com, see page.com/#top, 100% # @ done"))
    }

    @Test
    fun noZeroIsEverShown() {
        assertEquals("Like", FeedWords.count(0, "Like"))
        assertEquals("1", FeedWords.count(1, "Like"))
        assertEquals("1.2k", FeedWords.count(1240, "Like"))
    }

    @Test
    fun sharesComeFromTheServerAndOnlyChangeTheirOwnVideo() {
        assertEquals(31, SupabaseApi.parsePost(org.json.JSONObject("""{"author_handle":"ama","video_url":"v","share_count":31}""")).shareCount)
        assertEquals("an older server", 0, SupabaseApi.parsePost(org.json.JSONObject("""{"author_handle":"ama","video_url":"v"}""")).shareCount)
        fun post(id: String) = FeedPost("ama", "", "", "", "0", "0", id = id)
        val state = OrbitState().apply { posts = listOf(post("a"), post("b")); setShares("b", 4) }
        assertEquals(listOf(0, 4), state.posts.map { it.shareCount })
    }

    @Test
    fun aLongerHashtagIsNotTheSameOne() {
        assertTrue(FeedWords.hasTag("#Art", "#art"))
        assertFalse(FeedWords.hasTag("#artist", "#art"))
    }

    @Test
    fun onlyAReasonThatSaysSomethingStandsOnTheVideo() {
        fun post(reason: String?) = FeedPost("ama", "", "", "", "0", "0", reason = reason)
        listOf("again", "follow", "creator", "talk", "keep", "watch", "more", "less", "new").forEach { assertTrue(it, Why.worthSaying(post(it))) }
        listOf("topic", "latest", "opened", "yours", null).forEach { assertFalse("$it", Why.worthSaying(post(it))) }
    }
}
