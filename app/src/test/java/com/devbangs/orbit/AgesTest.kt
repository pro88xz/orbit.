package com.devbangs.orbit

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

private enum class LegalDoc(val title: String, val path: String) { Terms("Terms", "../docs/legal/terms.md"), Rules("Community rules", "../docs/legal/rules.md"), Privacy("Privacy", "../docs/legal/privacy.md") }
private enum class LegalKind { Title, Heading, Point, Words }
private data class LegalLine(val text: String, val kind: LegalKind)

/** The three things these files use: headings, points and plain paragraphs. */
private fun lines(text: String): List<LegalLine> = text.trim().split(Regex("\\n\\s*\\n")).flatMap { block ->
    val rows = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
    when {
        rows.firstOrNull()?.startsWith("#") == true -> rows.map { LegalLine(it.trimStart('#').trim(), if (it.startsWith("##")) LegalKind.Heading else LegalKind.Title) }
        rows.firstOrNull()?.startsWith("- ") == true -> rows.map { LegalLine(it.removePrefix("- "), LegalKind.Point) }
        else -> listOf(LegalLine(rows.joinToString(" "), LegalKind.Words))
    }
}.filter { it.text.isNotEmpty() }

class AgesTest {
    private val today = Birthday(2026, 12, 28)
    private fun file(path: String) = listOf(path, "app/$path").map(::File).first { it.isFile }.readText()

    /** The same days the server's own test uses, so the two never disagree on a birthday. */
    @Test
    fun aBirthdayCountsFromTheDayItself() {
        assertEquals(12, Birthday(2013, 6, 10).ageOn(Birthday(2026, 6, 9))); assertEquals(13, Birthday(2013, 6, 10).ageOn(Birthday(2026, 6, 10)))
        assertEquals(17, Birthday(2008, 6, 10).ageOn(Birthday(2026, 6, 9))); assertEquals(18, Birthday(2008, 6, 10).ageOn(Birthday(2026, 6, 10)))
        assertEquals(17, Birthday(2008, 2, 29).ageOn(Birthday(2026, 2, 28))); assertEquals(18, Birthday(2008, 2, 29).ageOn(Birthday(2026, 3, 1)))
    }

    @Test
    fun onlyDaysThatExist() {
        assertNotNull(Birthday.of(2008, 2, 29, today)); assertNull(Birthday.of(2009, 2, 29, today)); assertNull(Birthday.of(1900, 2, 29, today))
        assertNull(Birthday.of(2000, 4, 31, today)); assertNull(Birthday.of(2000, 13, 1, today)); assertNull(Birthday.of(2000, 0, 1, today)); assertNull(Birthday.of(2000, 1, 0, today))
        assertNull("tomorrow", Birthday.of(2026, 12, 29, today)); assertNotNull("today", Birthday.of(2026, 12, 28, today)); assertNull("too long ago", Birthday.of(1890, 1, 1, today))
        assertNull(birthdayFrom("", "", "")); assertNull(birthdayFrom("3", "5", "10")); assertEquals(Birthday(2010, 5, 3), birthdayFrom("3", "05", "2010"))
        assertEquals("2010-05-03", Birthday(2010, 5, 3).iso); assertEquals("3 May 2010", Birthday(2010, 5, 3).words); assertEquals(Birthday(2010, 5, 3), Birthday.parse("2010-05-03"))
        listOf(null, "", "null", "2010-05", "x-y-z", "2010-02-30").forEach { assertNull("$it", Birthday.parse(it)) }
    }

    /** Given before there was an account, on a phone two people may share. */
    @Test
    fun aWaitingDateOnlyGoesToTheAccountItWasGivenFor() {
        assertEquals(Birthday(2010, 5, 3), Ages.waitingFor("ama@example.com|2010-05-03", "Ama@Example.com "))
        assertNull(Ages.waitingFor("ama@example.com|2010-05-03", "ben@example.com")); assertNull(Ages.waitingFor("ama@example.com|2010-05-03", null)); assertNull(Ages.waitingFor(null, "ama@example.com")); assertNull(Ages.waitingFor("broken", "broken"))
    }

    @Test
    fun theServersAnswerIsRead() {
        val a = TrustApi.parseAge(JSONObject("""{"born":"2013-05-03","age_group":"child","wanted":null,"closes_at":"2027-01-11T10:00:00+00:00","ask_again_at":null}"""))
        assertEquals(MyAge(Birthday(2013, 5, 3), "child", null, "2027-01-11T10:00:00+00:00"), a); assertEquals("11 January", dayWords(a.closesAt!!))
        // Nobody to ask, no rows, and a refusal are three different things.
        assertNull(TrustApi.rows(0 to "", TrustApi::parseAge)); assertNull(TrustApi.rows(404 to "{}", TrustApi::parseAge)); assertEquals(0, TrustApi.rows(200 to "[]", TrustApi::parseAge)!!.size)
    }

    /** What the pages promise has to be what the code does. */
    @Test
    fun thePagesSayWhatTheCodeDoes() {
        // What the web pages have to say, kept in the project so that it is checked against the code.
        val pages = LegalDoc.entries.associateWith { lines(file(it.path)) }
        pages.forEach { (doc, lines) ->
            assertEquals(doc.title, lines.first().text); assertEquals(LegalKind.Title, lines.first().kind); assertTrue("${doc.name} has parts", lines.count { it.kind == LegalKind.Heading } >= 6)
            lines.forEach { l -> assertFalse("left over marks in: ${l.text}", Regex("[*_`\\[\\]]|TODO").containsMatchIn(l.text)); assertFalse(l.text, "\u2014" in l.text) }
        }
        val schema = listOf("supabase/schema.sql", "../supabase/schema.sql").map(::File).first { it.isFile }.readText()
        assertTrue("< $MIN_AGE then 'child'" in schema); assertTrue("< $GROWN_UP then 'teen'" in schema); assertTrue("told_at + interval '14 days'" in schema)
        fun text(d: LegalDoc) = pages.getValue(d).joinToString("\n") { it.text }
        listOf(LegalDoc.Terms, LegalDoc.Privacy).forEach { assertTrue("deleted after 14 days" in text(it)); assertTrue("you can't be on camera in a live, and Nearby stays off" in text(it)) }
        // One way to reach a person, the same on every page.
        assertEquals(1, LegalDoc.entries.map { d -> Regex("[\\w.-]+@[\\w.-]+\\w").findAll(text(d)).map { it.value }.toList().also { assertTrue("${d.name} has no address", it.isNotEmpty()) } }.flatten().distinct().size)
        assertTrue("never longer than 30 days" in text(LegalDoc.Privacy) && "deleted_at > now() - interval '30 days'" in schema)
        assertTrue("up to a day" in text(LegalDoc.Privacy) && "max-age=86400" in file("src/main/java/com/devbangs/orbit/SupabaseApi.kt"))
        listOf(LegalDoc.Terms, LegalDoc.Privacy).forEach { assertTrue("who runs Orbit", "MEBS Software" in text(it)) }
        assertTrue("13 or older" in text(LegalDoc.Terms)); assertTrue("aged 13 and over" in text(LegalDoc.Rules))
        // Everything a person can report has a rule to go with it.
        val rule = mapOf(
            ReportReason.MinorSafety to "Young people come first", ReportReason.SelfHarm to "Self-harm and suicide", ReportReason.Violence to "Violence and threats", ReportReason.Sexual to "Nudity and sexual content",
            ReportReason.Harassment to "Bullying, hate and harassment", ReportReason.Scam to "Scams and spam", ReportReason.NotOriginal to "Your own videos only", ReportReason.UnlabelledAi to "Made with AI", ReportReason.Other to "What happens"
        )
        ReportReason.entries.forEach { r -> assertTrue("${r.label} has no rule", pages.getValue(LegalDoc.Rules).any { it.kind == LegalKind.Heading && it.text == rule[r] }) }
        // Named on the page, because the app really uses them. And no advert or tracking tool has crept in.
        val build = file("build.gradle.kts")
        listOf("livekit" to "LiveKit", "firebase-messaging" to "delivers alerts", "mlkit" to "Google tool").forEach { (lib, words) -> assertTrue(lib in build && words in text(LegalDoc.Privacy)) }
        assertFalse(Regex("analytics|play-services-ads|crashlytics|appsflyer|adjust|facebook").containsMatchIn(build.lines().filter { "implementation(" in it }.joinToString("\n")))
    }
}
