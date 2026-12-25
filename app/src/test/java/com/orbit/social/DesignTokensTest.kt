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
    }

    @Test
    fun motionStaysInsideTheBlueprintWindows() {
        assertTrue(OrbitMotion.MICRO_MS in 90..140)
        assertTrue(OrbitMotion.COMPONENT_MS in 160..220)
        assertTrue(OrbitMotion.ROUTE_MS in 220..300)
        assertTrue(OrbitMotion.PRESS_SCALE in 0.97f..0.99f)
    }
}
