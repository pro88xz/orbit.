package com.devbangs.orbit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyStoreTest {
    @Test
    fun screenPhasesCoverTheRequiredStates() {
        val phases = ScreenPhase.entries.map { it.name }
        assertTrue("Loading" in phases)
        assertTrue("Empty" in phases)
        assertTrue("Error" in phases)
        assertTrue("Offline" in phases)
        assertTrue("PermissionDenied" in phases)
        assertEquals(6, phases.size)
    }

    @Test
    fun safetyActionsStayReversibleByName() {
        assertEquals(listOf("Report", "Block", "Mute"), SafetyAction.entries.map { it.name })
        assertFalse(SafetyAction.Report.name.isBlank())
    }
}
