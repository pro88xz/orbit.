package com.devbangs.orbit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsCatalogTest {
    @Test
    fun groupsMatchTheSettingsLayout() {
        assertEquals(
            listOf("You", "Privacy", "Orbit on this phone", "Help and rules", "Login"),
            SettingsCatalog.groups
        )
    }

    @Test
    fun searchFindsRowsAndSubItemsAndReturnsEmptyForUnknownQueries() {
        assertTrue(SettingsCatalog.search("location").any { it.destination == "privacy" })
        assertTrue(SettingsCatalog.search("password").any { it.destination == "account" })
        assertTrue(SettingsCatalog.search("dark mode").any { it.destination == "look" })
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

    private val source = listOf("src/main/java/com/devbangs/orbit", "app/src/main/java/com/devbangs/orbit").map { java.io.File(it) }.first { it.isDirectory }
    private fun code(name: String) = java.io.File(source, name).readText()

    /** People opened page after page to find one switch in each. */
    @Test
    fun noPageHoldsOneSwitch() {
        val pages = code("Settings.kt").substringAfter("when (page) {\n                \"account\" -> AccountPage").substringBefore("/** For settings kept on the account")
        SettingsCatalog.entries.filter { it.id in SettingsCatalog.topLevelIds }.map { it.destination }.filter { it !in listOf("edit_profile", "share_profile", "promote", "standing", "blocked", "review", "guidelines", "child_safety", "privacy_policy", "terms", "logout", "signin", "account") }
            .forEach { assertTrue("$it has no page", "\"$it\" ->" in pages) }
        // Search finds every switch there is, and opens the page it is on.
        val shown = code("SettingsPages.kt")
        listOf("Private account", "Nearby", "Autoplay", "Captions", "Data Saver", "Reduce motion", "Text size", "Comments", "Messages").forEach { name ->
            assertTrue("$name is on a page", "\"$name\"" in shown); assertTrue("$name can be found", SettingsCatalog.search(name).any { it.title == name && it.destination in listOf("privacy", "watching", "look") })
        }
        // Everything says what it does.
        assertTrue(shown.count { it == '\n' } > 200); assertFalse("a switch without a word about it", Regex("SwitchRow\\(\"[^\"]+\", null").containsMatchIn(shown))
    }

    @Test
    fun helpAnswersAndLeadsSomewhereReal() {
        val all = HelpCentre.parts.flatMap { it.second }
        assertTrue(all.size >= 15); assertEquals("asked once", all.size, all.map { it.ask }.distinct().size)
        all.forEach { assertTrue(it.ask, it.answer.length in 40..320 && it.answer.endsWith(".")); assertFalse(it.answer, '\u2014' in it.answer) }
        val pages = listOf("account", "privacy", "blocked", "standing", "notifications", "watching", "storage")
        all.mapNotNull { it.go }.forEach { (page, label) -> assertTrue("$page from $label", page in pages || page in listOf(OrbitWeb.GUIDELINES, OrbitWeb.CHILD_SAFETY)) }
        assertTrue("help names the reason as Report does", all.any { ReportReason.MinorSafety.label in it.answer })
        assertEquals("Staying safe", HelpCentre.find("report")[0].first); assertTrue(HelpCentre.find("zzzz").isEmpty()); assertEquals(HelpCentre.parts, HelpCentre.find(" "))
        // The words of buttons it sends people to have to be on those buttons.
        listOf("Remove from public" to "FeedExtras.kt", "Make public again" to "FeedExtras.kt", "Delete video" to "FeedExtras.kt", "Why this video" to "FeedExtras.kt", "Not interested" to "FeedExtras.kt", "Forgot password" to "LoginSheet.kt", "Drafts" to "CreateFlow.kt")
            .forEach { (words, file) -> assertTrue("help says $words", all.any { words in it.answer }); assertTrue("$file has $words", "\"$words\"" in code(file)) }
        // And its numbers have to be the app's.
        assertTrue("MIN_SIDE = 470" in code("QualityCheck.kt")); listOf("15_000L", "60_000L", "180_000L").forEach { assertTrue(it, "CaptureMode(" in code("CreateFlow.kt") && it in code("CreateFlow.kt")) }
    }

    /** Google Play is given these addresses, so the app has to open the same ones. */
    @Test
    fun privacyTermsAndDeletionOpenTheWebPages() {
        assertEquals("https://mebs.app/nalipo/privacy", OrbitWeb.PRIVACY); assertEquals("https://mebs.app/nalipo/terms", OrbitWeb.TERMS); assertEquals("https://mebs.app/nalipo/privacy#account-deletion", OrbitWeb.DELETION)
        assertEquals("https://mebs.app/nalipo/guidelines", OrbitWeb.GUIDELINES); assertEquals("https://mebs.app/nalipo/guidelines#child-safety", OrbitWeb.CHILD_SAFETY); assertEquals("https://mebs.app/nalipo/live/", OrbitWeb.LIVE)
        assertEquals(setOf("privacy_policy", "terms", "deletion", "guidelines", "child_safety"), SettingsCatalog.onTheWeb)
        source.listFiles()!!.filter { it.name != "OrbitWeb.kt" }.forEach { assertFalse("${it.name} has an address of its own", "mebs.app" in it.readText()) }
        assertTrue("signing up links to all three", code("Legal.kt").let { "OrbitWeb.TERMS" in it && "OrbitWeb.PRIVACY" in it && "OrbitWeb.GUIDELINES" in it }); assertTrue("so does deleting", "OrbitWeb.DELETION" in code("TrustUi.kt"))
    }
}
