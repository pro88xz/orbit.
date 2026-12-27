package com.devbangs.orbit

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfilePayloadTest {
    @Test
    fun patchPathAsksPostgrestForASelectableColumn() {
        val path = orbitProfilePatchPath("11111111-2222-3333-4444-555555555555")
        assertEquals(
            "rest/v1/orbit_profiles?id=eq.11111111-2222-3333-4444-555555555555&select=id",
            path
        )
        assertTrue(path.contains("select="))
        assertFalse(path.contains("nearby_geohash"))
        assertFalse(path.contains("updated_at"))
    }

    @Test
    fun profileReadsSelectOnlyGrantedPublicColumns() {
        val byId = orbitProfileByIdPath("user-1")
        val byName = orbitProfileByUsernamePath("maya")
        listOf(byId, byName).forEach { path ->
            assertTrue(path.startsWith("rest/v1/orbit_profiles?"))
            assertTrue(path.contains("select=$ORBIT_PROFILE_SELECT"))
            assertFalse(path.contains("nearby_"))
            assertFalse(path.contains("updated_at"))
        }
    }

    @Test
    fun blankLinkIsJsonNullRatherThanAnEmptyString() {
        val payload = profileDetailsPayload("Maya", "Hello", "   ")
        assertTrue(payload.isNull("link"))
        assertEquals(JSONObject.NULL, payload.get("link"))
        assertFalse(payload.toString().contains("\"link\":\"\""))
    }

    @Test
    fun blankNameAndBioAreJsonNull() {
        val payload = profileDetailsPayload("  ", "", "example.com")
        assertTrue(payload.isNull("display_name"))
        assertTrue(payload.isNull("bio"))
        assertEquals("https://example.com", payload.getString("link"))
    }

    @Test
    fun detailsAreTrimmedAndClampedToTheCheckConstraint() {
        val payload = profileDetailsPayload(
            "  " + "n".repeat(40),
            "b".repeat(180),
            "https://example.com/" + "p".repeat(120)
        )
        assertEquals(30, payload.getString("display_name").length)
        assertEquals(150, payload.getString("bio").length)
        assertEquals(100, payload.getString("link").length)
        assertTrue(payload.getString("link").startsWith("https://"))
    }

    @Test
    fun bareHostsGetHttpsAndInvalidLinksAreRejected() {
        assertEquals("https://orbit.app", normalizedProfileLink("orbit.app"))
        assertEquals("https://orbit.app/me", normalizedProfileLink(" https://orbit.app/me "))
        assertTrue(profileLinkLooksValid(""))
        assertTrue(profileLinkLooksValid("https://orbit.app"))
        assertTrue(profileLinkLooksValid("HTTP://Orbit.App"))
        assertFalse(profileLinkLooksValid("javascript:alert(1)"))
        assertFalse(profileLinkLooksValid("https://nodot"))
        assertFalse(profileLinkLooksValid("https://example.com/" + "x".repeat(90)))
    }
}
