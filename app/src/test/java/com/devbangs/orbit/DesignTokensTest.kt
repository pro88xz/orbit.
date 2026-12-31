package com.devbangs.orbit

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
        assertEquals(androidx.compose.ui.graphics.Color(0xFFFF2D55), OrbitHeartRed)
        assertEquals(OrbitVoid, OrbitTokens.Void)
        assertEquals(OrbitBone, OrbitTokens.Bone)
        assertEquals(OrbitSignal, OrbitTokens.Signal)
        assertEquals(OrbitHeartRed, OrbitTokens.Heart)
    }

    @Test
    fun navigationStaysFrozen() {
        assertEquals(listOf("Home", "Friends", "Create", "Inbox", "You"), OrbitNav.bottomTabs)
        assertEquals(listOf("Your Orbit", "Nearby", "Discover"), OrbitNav.homeFilters)
        assertEquals(48, OrbitNav.BAR_CONTENT_DP)
        assertEquals(22, OrbitNav.ICON_DP)
        assertEquals(11, OrbitNav.LABEL_SP)
        assertEquals(16, OrbitNav.LABEL_LINE_DP)
        assertEquals(2, OrbitNav.ICON_LABEL_GAP_DP)
        assertEquals(43, OrbitNav.CREATE_RING_DP)
        assertEquals(2, OrbitNav.CREATE_RING_STROKE_DP)
        assertEquals(3, OrbitNav.CREATE_RING_GAP_DP)
        assertEquals(33, OrbitNav.CREATE_DISC_DP)
        assertEquals(16, OrbitNav.CREATE_PLUS_DP)
        assertEquals(-38f, OrbitNav.CREATE_SATELLITE_DEG)
        assertEquals(4.5f, OrbitNav.CREATE_SATELLITE_HALO_DP)
        assertEquals(3f, OrbitNav.CREATE_SATELLITE_DOT_DP)
        assertTrue(OrbitNav.CREATE_RING_DP in 42..44)
        assertTrue(OrbitNav.CREATE_CANVAS_DP > OrbitNav.CREATE_RING_DP)
        assertEquals(OrbitNav.CREATE_RING_DP, OrbitNav.CREATE_LIGHT_BADGE_DP)
        assertTrue(OrbitNav.CREATE_LIGHT_RING_RADIUS_RATIO in 0.80f..0.84f)
        assertEquals(true, OrbitNav.VISIBLE_LABELS)
        assertEquals(false, OrbitNav.CREATE_VISIBLE_LABEL)
        assertEquals("Create", OrbitNav.CREATE_CONTENT_DESCRIPTION)
        OrbitNav.bottomTabs.forEach { label -> assertTrue(label.isNotBlank()) }
    }

    @Test
    fun darkCreateButtonKeepsSignalRingBoneDiscAndVoidPlus() {
        val spec = orbitCreateButtonSpec(dark = true)
        assertEquals(true, spec.dark)
        assertEquals(null, spec.badge)
        assertEquals(OrbitSignal, spec.ring)
        assertEquals(OrbitBone, spec.disc)
        assertEquals(OrbitVoid, spec.plus)
        assertEquals(OrbitSignal, spec.satellite)
        assertEquals(OrbitVoid, spec.halo)
    }

    @Test
    fun lightCreateButtonUsesVoidBadgeSignalRingAndBonePlus() {
        val spec = orbitCreateButtonSpec(dark = false)
        assertEquals(false, spec.dark)
        assertEquals(OrbitVoid, spec.badge)
        assertEquals(OrbitVoid, spec.halo)
        assertEquals(OrbitSignal, spec.ring)
        assertEquals(OrbitSignal, spec.satellite)
        assertEquals(OrbitBone, spec.plus)
        assertEquals(null, spec.disc)
        val badgeDiameter = OrbitNav.CREATE_LIGHT_BADGE_DP.toFloat()
        val ringRadius = orbitCreateLightRingRadius(badgeDiameter)
        assertEquals(badgeDiameter / 2f * OrbitNav.CREATE_LIGHT_RING_RADIUS_RATIO, ringRadius, 0.0001f)
        assertTrue(ringRadius < badgeDiameter / 2f)
        val (dx, dy) = orbitCreateSatelliteOffset(ringRadius)
        assertTrue(dx > 0f)
        assertTrue(dy < 0f)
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
    fun likeAndSaveTintsFollowBrandStates() {
        assertEquals(OrbitBone, orbitLikeIconTint(liked = false))
        assertEquals(OrbitHeartRed, orbitLikeIconTint(liked = true))
        assertEquals(OrbitBone, orbitSaveIconTint(saved = false))
        assertEquals(OrbitSignal, orbitSaveIconTint(saved = true))
    }

    @Test
    fun createSatelliteSitsOnTheRingAtMinusThirtyEightDegrees() {
        val radius = 20.5f
        val (dx, dy) = orbitCreateSatelliteOffset(radius)
        val expectedX = (kotlin.math.cos(Math.toRadians(-38.0)) * radius).toFloat()
        val expectedY = (kotlin.math.sin(Math.toRadians(-38.0)) * radius).toFloat()
        assertEquals(expectedX, dx, 0.0001f)
        assertEquals(expectedY, dy, 0.0001f)
        assertTrue(dx > 0f)
        assertTrue(dy < 0f)
    }

    @Test
    fun motionStaysInsideTheBlueprintWindows() {
        assertTrue(OrbitMotion.MICRO_MS in 90..140)
        assertTrue(OrbitMotion.COMPONENT_MS in 160..220)
        assertTrue(OrbitMotion.ROUTE_MS in 220..300)
        assertTrue(OrbitMotion.PRESS_SCALE in 0.97f..0.99f)
    }
}
