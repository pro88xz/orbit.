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
    fun emptyFeedUsesOrbitFallbacksAndRefreshRotates() {
        val first = searchSuggestions(emptyList(), seed = 0, limit = 3)
        val next = searchSuggestions(emptyList(), seed = 1, limit = 3)
        assertEquals(orbitSearchFallbacks.take(3), first)
        assertEquals(orbitSearchFallbacks[1], next.first())
    }
}
