package com.devbangs.orbit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsCatalogTest {
    @Test
    fun groupsMatchTheSettingsLayout() {
        assertEquals(
            listOf("Account", "Visibility", "Interactions", "Content & display", "Cache & mobile", "Support & about", "Login"),
            SettingsCatalog.groups
        )
    }

    @Test
    fun searchFindsRowsAndSubItemsAndReturnsEmptyForUnknownQueries() {
        assertTrue(SettingsCatalog.search("location").any { it.destination == "location" })
        assertTrue(SettingsCatalog.search("password").any { it.destination == "account" })
        assertTrue(SettingsCatalog.search("dark mode").any { it.destination == "display" })
        assertTrue(SettingsCatalog.search("cache").any { it.destination == "storage" })
        assertTrue(SettingsCatalog.search("delete account").any { it.id == "delete" })
        assertTrue(SettingsCatalog.search("zzzz-no-setting").isEmpty())
        assertEquals(SettingsCatalog.topLevelIds, SettingsCatalog.search("  ").map { it.id }.toSet())
    }

    @Test
    fun everyEntryBelongsToANamedGroup() {
        SettingsCatalog.entries.forEach { entry ->
            assertTrue(entry.group in SettingsCatalog.groups)
            assertTrue(entry.title.isNotBlank())
            assertTrue(entry.keywords.isNotBlank())
            assertTrue(entry.destination.isNotBlank())
        }
        assertFalse(SettingsCatalog.topLevelIds.contains("password"))
    }
}
