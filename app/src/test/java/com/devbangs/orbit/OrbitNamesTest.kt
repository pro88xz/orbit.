package com.devbangs.orbit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OrbitNamesTest {
    @Test
    fun everyNameIsShortPlainAndAllowed() {
        for (a in OrbitNames.first) for (b in OrbitNames.last) {
            val name = a + b
            assertTrue(name, name.matches(Regex("[a-z]{6,14}")))
            assertNull(name, usernameFormatError(name + "9999"))
            assertFalse(name, OrbitNames.isMachineMade(name))
        }
    }

    @Test
    fun oldAutomaticNamesAreRecognised() {
        assertTrue(OrbitNames.isMachineMade("orbit_2caaf39fc1"))
        assertTrue(OrbitNames.isMachineMade("creator4821"))
        assertFalse(OrbitNames.isMachineMade("orbit_queen"))
        assertFalse(OrbitNames.isMachineMade("creatorjay"))
    }

    @Test
    fun theServerUsesTheSameWords() {
        val sql = listOf("supabase/schema.sql", "../supabase/schema.sql").map { java.io.File(it) }.first { it.isFile }.readText()
            .substringAfter("function public.generate_unique_username()").substringBefore("begin")
        fun words(name: String) = Regex("'([a-z]+)'").findAll(sql.substringAfter("$name constant").substringBefore("];")).map { it.groupValues[1] }.toList()
        assertEquals(OrbitNames.first, words("first_words"))
        assertEquals(OrbitNames.last, words("last_words"))
    }

    @Test
    fun friendsYouTalkToComeFirst() {
        fun person(n: String) = SocialPerson(n, n, "", "")
        val threads = listOf(ConversationPreview("1", "z", "Zuri", "", "", false), ConversationPreview("2", "k", "kai", "", "", false))
        assertEquals(listOf("zuri", "kai", "ada", "nova"), InboxLogic.friendsFirst(listOf(person("ada"), person("kai"), person("nova"), person("zuri"), person("ada")), threads).map { it.username })
    }
}
