package com.orbit.social

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DesignTokensTest {
    @Test
    fun lockedBrandColorsMatchTheBlueprint() {
        assertEquals(androidx.compose.ui.graphics.Color(0xFF0B0B0C), OrbitVoid)
        assertEquals(androidx.compose.ui.graphics.Color(0xFFF2EFE9), OrbitBone)
        assertEquals(androidx.compose.ui.graphics.Color(0xFFD9FF3D), OrbitSignal)
        assertEquals(androidx.compose.ui.graphics.Color(0xFF7A9A00), OrbitSignalDark)
        assertEquals(androidx.compose.ui.graphics.Color(0xFFE4572E), OrbitClay)
        assertEquals(OrbitVoid, OrbitTokens.Void)
        assertEquals(OrbitBone, OrbitTokens.Bone)
        assertEquals(OrbitSignal, OrbitTokens.Signal)
    }

    @Test
    fun navigationStaysFrozen() {
        assertEquals(listOf("Home", "Friends", "Create", "Inbox", "You"), OrbitNav.bottomTabs)
        assertEquals(listOf("Your Orbit", "Nearby", "Discover"), OrbitNav.homeFilters)
        assertEquals(42, OrbitNav.BAR_CONTENT_DP)
        assertEquals(24, OrbitNav.ICON_DP)
        assertEquals(32, OrbitNav.CREATE_RING_DP)
        assertEquals(23, OrbitNav.CREATE_DISC_DP)
        assertEquals(false, OrbitNav.VISIBLE_LABELS)
        assertEquals("Create", OrbitNav.CREATE_CONTENT_DESCRIPTION)
        OrbitNav.bottomTabs.forEach { label -> assertTrue(label.isNotBlank()) }
    }

    @Test
    fun scrubberHidesDuringCleanPlayback() {
        assertEquals(false, seekBarVisible(playing = true, dragging = false, stalled = false))
        assertEquals(true, seekBarVisible(playing = false, dragging = false, stalled = false))
        assertEquals(true, seekBarVisible(playing = true, dragging = true, stalled = false))
        assertEquals(true, seekBarVisible(playing = true, dragging = false, stalled = true))
        assertEquals("00:15", formatScrubTime(15_000))
        assertEquals("00:27", formatScrubTime(27_000))
        assertEquals("01:02:03", formatScrubTime(3_723_000))
    }

    @Test
    fun motionStaysInsideTheBlueprintWindows() {
        assertTrue(OrbitMotion.MICRO_MS in 90..140)
        assertTrue(OrbitMotion.COMPONENT_MS in 160..220)
        assertTrue(OrbitMotion.ROUTE_MS in 220..300)
        assertTrue(OrbitMotion.PRESS_SCALE in 0.97f..0.99f)
    }
}
