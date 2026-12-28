package com.devbangs.orbit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TemplatesTest {
    private val length = 20_000L

    @Test
    fun everyTemplateIsReadyToUse() = Template.entries.forEach { t ->
        assertTrue("${t.label} has its own id", Template.entries.count { it.id == t.id } == 1)
        t.slots.forEach { s ->
            assertTrue("${t.label}: either words or a suggestion", s.words.isBlank() != s.ask.isBlank())
            assertTrue("${t.label}: a place in time", s.from >= 0f && s.to <= 1f && s.to - s.from >= 0.15f)
            assertTrue("${t.label}: below the feed's tabs and above its buttons", s.y in 0.16f..0.36f)
        }
        // Words that are there together sit apart.
        for (a in t.slots) for (b in t.slots) if (a !== b && a.from < b.to && b.from < a.to) assertTrue("${t.label}: ${a.words}${a.ask} over ${b.words}${b.ask}", kotlin.math.abs(a.y - b.y) >= 0.08f)
        assertTrue("${t.label} opens with something", t.slots.minOf { it.from } == 0f)
    }

    @Test
    fun suggestionsNeverReachTheVideo() {
        val edit = VideoEdit().with(Template.Story, length)
        assertEquals(3, edit.texts.size); assertEquals("nobody wrote anything", 0, edit.said.size)
        assertEquals(emptyList<TextItem>(), edit.forFile.texts)
        val some = edit.copy(texts = edit.texts.mapIndexed { i, t -> if (i == 0) t.copy(text = "My first shop") else t })
        assertEquals(listOf("My first shop"), some.forFile.texts.map { it.text })
        assertEquals("ready words do", listOf("Before", "After"), VideoEdit().with(Template.Before, length).forFile.texts.map { it.text })
        assertTrue("a suggestion alone is no reason to make the video again", VideoEdit(texts = listOf(TextItem("template-story-0", "", ask = "Name your story"))).untouched)
        assertFalse(VideoEdit(texts = listOf(TextItem("template-story-0", "", ask = "Name your story"))).blank)
    }

    @Test
    fun tryingAnotherTemplateCostsNoTypingAndNoOwnWords() {
        val mine = TextItem("own", "Filmed in Bo")
        var edit = VideoEdit(texts = listOf(mine)).with(Template.Story, length)
        edit = edit.copy(texts = edit.texts.map { if (it.ask == "Name your story") it.copy(text = "My first shop") else it })
        val steps = edit.with(Template.Steps, length)
        assertEquals(Template.Steps, steps.template); assertEquals(Look.Bright, steps.look)
        assertEquals("My first shop", steps.texts.first { it.ask == "What you're making" }.text)
        assertTrue(mine in steps.texts)
        val none = steps.with(null, length)
        assertEquals(listOf(mine), none.texts); assertEquals(Look.Original, none.look); assertNull(none.template)
        val chosen = steps.copy(look = Look.Mono, strength = 0.4f)
        assertEquals("a look somebody chose stays", Look.Mono to 0.4f, chosen.with(Template.MyDay, length).let { it.look to it.strength })
        assertEquals(Look.Mono, chosen.with(null, length).look)
    }

    @Test
    fun wordsComeAndGoAtTheirTimes() {
        val t = TextItem("1", "a", fromMs = 1000, toMs = 3000)
        assertEquals(0f, t.there(999), 0f); assertTrue(t.there(1000) in 0.001f..0.1f); assertEquals(1f, t.there(2000), 0f); assertTrue(t.there(2990) < 0.1f); assertEquals(0f, t.there(3000), 0f)
        assertEquals("no times means always", 1f, TextItem("1", "a").there(0), 0f)
        assertEquals("to the end means to the end", 1f, TextItem("1", "a", fromMs = 1000).there(999_999), 0f)
        // At every moment of every template something is there, or it is a pause on purpose.
        listOf(Template.Steps, Template.Before, Template.TopThree, Template.MyDay, Template.ForSale).forEach { template ->
            val items = template.items(0, length)
            for (ms in 0 until length step 100) assertTrue("${template.label} at $ms", items.any { ms >= it.fromMs && (it.toMs == 0L || ms < it.toMs) })
        }
    }

    @Test
    fun trimmingSpreadsATemplateAndLeavesOwnTimesAlone() {
        val own = TextItem("own", "here", fromMs = 6000, toMs = 9000)
        val before = VideoEdit(texts = listOf(own)).with(Template.Before, length)
        assertEquals(10_000L, before.texts.first { it.text == "After" }.fromMs)
        val after = before.copy(startMs = 4000, endMs = 12_000).retimed(before, length)
        assertEquals("half of what is kept", 8000L, after.texts.first { it.text == "After" }.fromMs); assertEquals(8000L, after.texts.first { it.text == "Before" }.toMs)
        assertEquals("to the end stays to the end", 0L, after.texts.first { it.text == "After" }.toMs)
        assertEquals(own, after.texts.first { it.id == "own" })
        // Dragging a handle is many small steps. The words must not creep.
        var edit = before
        for (s in 1..400) edit = edit.copy(startMs = s * 10L).retimed(edit, length)
        for (s in 399 downTo 0) edit = edit.copy(startMs = s * 10L).retimed(edit, length)
        assertEquals(10_000.0, edit.texts.first { it.text == "After" }.fromMs.toDouble(), 60.0)
        assertEquals("the same template put on after the trim", after.texts.filter { it.id != "own" }, VideoEdit(startMs = 4000, endMs = 12_000).with(Template.Before, length).texts)
    }

    @Test
    fun timesSetByHandStayApartAndInside() {
        assertEquals(0L to 0L, shownFor(2000, 12_000, 2000, 12_000, movedStart = true))
        assertEquals(4500L to 5000L, shownFor(4900, 5000, 2000, 12_000, movedStart = true)); assertEquals(5000L to 5500L, shownFor(5000, 5100, 2000, 12_000, movedStart = false))
        assertEquals(3000L to 0L, shownFor(3000, 11_990, 2000, 12_000, movedStart = false))
    }

    @Test
    fun timesAndSuggestionsSurviveDrafts() {
        val edit = VideoEdit(startMs = 1000, endMs = 9000).with(Template.ForSale, length)
        val back = VideoEdit.decode(edit.encode())
        assertEquals(edit.texts.map { listOf(it.id, it.text, it.ask, it.fromMs, it.toMs) }, back.texts.map { listOf(it.id, it.text, it.ask, it.fromMs, it.toMs) })
        assertEquals(Template.ForSale, back.template)
        assertEquals("words from an older draft show the whole time", false, VideoEdit.decode("""{"texts":[{"id":"1","text":"a"}]}""").texts.single().timed)
    }
}
