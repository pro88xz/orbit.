package com.devbangs.orbit

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PromoteFormTest {
    private fun room(people: List<Int>, here: List<Int>? = null, blocked: String? = null, busy: Int = 0) = LaunchRoom(blocked, here?.let { "SL" }, people, here, busy, null)
    private val one = room(List(7) { (it + 1) * 10 }, List(7) { it + 1 }); private val two = room(List(7) { (it + 1) * 4 }, List(7) { (it + 1) * 2 })

    @Test
    fun theNumberIsWhatTheServerCounted() {
        assertEquals(30, PromoteForm.people(listOf(one), 3, true)); assertEquals(3, PromoteForm.people(listOf(one), 3, false))
        assertEquals("never more than both can count on", 12, PromoteForm.people(listOf(one, two), 3, true)); assertEquals(0, PromoteForm.people(emptyList(), 3, true))
        assertEquals("people could see each of them", PromoteForm.counted(12, 3, 2)); assertEquals("person could see it", PromoteForm.counted(1, 3, 1)); assertTrue(PromoteForm.counted(0, 2, 2).startsWith("Nobody new came"))
    }

    @Test
    fun noMoreThanTheServerTakes() {
        assertEquals(listOf("a", "b"), PromoteForm.toggle(listOf("a"), "b", 2)); assertEquals("the first gives way", listOf("b", "c"), PromoteForm.toggle(listOf("a", "b"), "c", 2))
        assertEquals(listOf("b"), PromoteForm.toggle(listOf("a", "b"), "a", 2)); assertEquals(listOf("b"), PromoteForm.toggle(listOf("a"), "b", 1)); assertEquals(0, PromoteForm.free(3)); assertEquals(1, PromoteForm.free(1))
        val sql = listOf("supabase/schema.sql", "../supabase/schema.sql").map(::File).first { it.isFile }.readText().substringAfter("function public.launch_start")
        assertTrue("the server's own limit", sql.contains("state in ('check', 'run')) >= ${PromoteForm.TOGETHER} then")); assertTrue(sql.contains("not between 1 and 7"))
    }

    @Test
    fun whatStopsItIsSaid() {
        assertNull(PromoteForm.stop(listOf(one, two))); assertEquals("Promote is for people 18 and over.", PromoteForm.stop(listOf(one, room(List(7) { 0 }, blocked = "age"))))
        assertTrue(PromoteForm.stop(listOf(room(List(7) { 5 }, busy = 2)))!!.startsWith("Two of your videos"))
    }

    /** Nothing is charged and nothing is guessed, so no page may speak of money, or of a choice nobody gets. */
    @Test
    fun nothingHereIsMadeUp() {
        val source = listOf("PromoteHome.kt", "PromoteForm.kt").joinToString("\n") { n -> listOf("src", "app/src").map { File("$it/main/java/com/devbangs/orbit/$n") }.first { it.isFile }.readText() }
        for (word in listOf("\"Pay", "usd(", "balance", "budget", "estimate", "delay(", "Gender", "interests")) assertFalse("$word is back in Promote", source.contains(word, ignoreCase = true))
    }
}
