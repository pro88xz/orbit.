package com.orbit.social

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsCatalogTest {
    @Test
    fun groupsMatchTheBlueprintOrder() {
        assertEquals(
            listOf("Account", "Privacy", "Safety", "Notifications", "Playback", "Accessibility", "Data & Storage", "About"),
            SettingsCatalog.groups
        )
    }

    @Test
    fun searchFindsPrivacyRowsAndReturnsEmptyForUnknownQueries() {
        val privacy = SettingsCatalog.search("location")
        assertTrue(privacy.any { it.id == "location" })
        assertTrue(SettingsCatalog.search("zzzz-no-setting").isEmpty())
        assertEquals(SettingsCatalog.entries, SettingsCatalog.search("  "))
    }

    @Test
    fun everyEntryBelongsToANamedGroup() {
        SettingsCatalog.entries.forEach { entry ->
            assertTrue(entry.group in SettingsCatalog.groups)
            assertTrue(entry.title.isNotBlank())
            assertTrue(entry.description.isNotBlank())
        }
    }
}
