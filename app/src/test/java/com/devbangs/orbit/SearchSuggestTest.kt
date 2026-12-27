package com.devbangs.orbit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchSuggestTest {
    @Test
    fun suggestionsPreferLiveHashtagsAndHandles() {
        val posts = listOf(
            FeedPost("maya", "", "", "Night walk #blender", "0", "0"),
            FeedPost("leo", "", "", "Studio lights #discover", "0", "0")
        )
        val rows = searchSuggestions(posts, seed = 0)
        assertTrue(rows.any { it.equals("#blender", true) })
        assertTrue(rows.any { it.equals("maya", true) })
    }

    @Test
    fun nothingIsMadeUpWhenThereIsNothingToSuggest() {
        assertEquals(emptyList<String>(), searchSuggestions(emptyList(), seed = 0))
        val posts = listOf(FeedPost("maya", "", "", "#one #two", "0", "0"))
        assertEquals(listOf("#one", "#two", "maya"), searchSuggestions(posts, seed = 0))
        assertEquals("#two", searchSuggestions(posts, seed = 1).first())
    }
}
