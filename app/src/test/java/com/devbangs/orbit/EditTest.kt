package com.devbangs.orbit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditTest {
    private fun near(a: Triple<Float, Float, Float>, b: Triple<Float, Float, Float>) =
        listOf(a.first - b.first, a.second - b.second, a.third - b.third).forEach { assertEquals(0f, it, 0.002f) }

    @Test
    fun nothingChangesNothing() {
        near(Triple(0.2f, 0.5f, 0.9f), Tint.NONE.apply(0.2f, 0.5f, 0.9f))
        Look.entries.forEach { look -> near(Triple(0.2f, 0.5f, 0.9f), look.tint.at(0f).apply(0.2f, 0.5f, 0.9f)) }
    }

    @Test
    fun oneChangeAfterAnotherIsTheSameAsBothAtOnce() {
        val a = Tint.colour(1.25f); val b = Tint.contrast(1.16f)
        val first = a.rows.let { Tint(it) }.apply(0.4f, 0.5f, 0.45f)
        near(b.apply(first.first, first.second, first.third), (a then b).apply(0.4f, 0.5f, 0.45f))
    }

    /** The preview and the finished video read the numbers in different shapes. They have to mean the same. */
    @Test
    fun screenAndVideoGetTheSameNumbers() = Look.entries.forEach { look ->
        val s = look.tint.forScreen(); val v = look.tint.forVideo()
        val (r, g, b) = Triple(0.3f, 0.6f, 0.45f)
        for (row in 0..2) {
            val onScreen = s[row * 5] * r + s[row * 5 + 1] * g + s[row * 5 + 2] * b + s[row * 5 + 4] / 255f
            val inVideo = v[row] * r + v[4 + row] * g + v[8 + row] * b + v[12 + row]
            assertEquals(look.label, onScreen, inVideo, 0.0005f)
        }
        assertEquals(1f, v[15]); assertEquals(1f, s[18])
    }

    /** A look may change the mood. It may not lighten or darken people: skin of every depth keeps close to its own brightness. */
    @Test
    fun looksRespectEverySkinTone() {
        val skins = listOf(Triple(0.98f, 0.86f, 0.77f), Triple(0.78f, 0.57f, 0.42f), Triple(0.55f, 0.35f, 0.24f), Triple(0.36f, 0.22f, 0.15f), Triple(0.23f, 0.15f, 0.11f))
        fun light(c: Triple<Float, Float, Float>) = 0.213f * c.first + 0.715f * c.second + 0.072f * c.third
        Look.entries.filter { it != Look.Bright }.forEach { look ->
            skins.forEach { skin ->
                val after = light(look.tint.apply(skin.first, skin.second, skin.third))
                assertEquals("${look.label} on $skin", light(skin), after, 0.085f)
            }
            val order = skins.map { light(look.tint.apply(it.first, it.second, it.third)) }
            assertEquals("${look.label} keeps people apart", order.sortedDescending(), order)
        }
    }

    @Test
    fun editsSurviveBeingSaved() {
        val edit = VideoEdit(
            Look.Dusk, 0.4f, listOf(TextItem("1", "Line \"one\"\n\uD83D\uDD25 two", TextCard.Light, 0.25f, 0.6f, 0.1f, -12f), TextItem("2", "b")), 1200, 8400, sound = false
        )
        val back = VideoEdit.decode(edit.encode())
        assertEquals(edit.copy(texts = emptyList(), strength = 0f), back.copy(texts = emptyList(), strength = 0f))
        assertEquals(0.4f, back.strength, 0.001f)
        assertEquals(edit.texts.map { it.id to it.text }, back.texts.map { it.id to it.text })
        assertEquals(-12f, back.texts[0].turn, 0.001f); assertEquals(TextCard.Light, back.texts[0].card)
        listOf(null, "", "nonsense", "{\"look\":\"gone\",\"strength\":\"x\",\"texts\":5}").forEach { assertTrue("$it", VideoEdit.decode(it).untouched) }
        assertEquals(1, VideoEdit.decode("""{"texts":[{"text":"  "},{"text":"ok","size":99,"x":-4}]}""").texts.size)
        val draft = Draft("a", "a.mp4", "c", "public", 1, "", edit.copy(strength = 1f))
        assertEquals(Look.Dusk, Drafts.decode(Drafts.encode(listOf(draft))).single().edit.look)
    }

    @Test
    fun anUntouchedVideoIsPostedExactlyAsItIs() {
        val clip = VideoFacts(1080, 1920, 15_000, 20_000_000)
        assertFalse(MakeRules.mustMake(VideoEdit(), clip))
        assertFalse("a look at no strength is no look", MakeRules.mustMake(VideoEdit(look = Look.Warm, strength = 0f), clip))
        listOf(VideoEdit(look = Look.Warm), VideoEdit(sound = false), VideoEdit(endMs = 4000), VideoEdit(startMs = 1), VideoEdit(texts = listOf(TextItem("1", "a")))).forEach { assertTrue("$it", MakeRules.mustMake(it, clip)) }
        assertTrue("too heavy for Orbit", MakeRules.mustMake(VideoEdit(), clip.copy(bytes = 90_000_000)))
        assertTrue("too long for Orbit", MakeRules.mustMake(VideoEdit(), clip.copy(durationMs = 900_000)))
    }

    @Test
    fun everyLengthFitsUnderOrbitsLimit() {
        for (seconds in listOf(1, 5, 15, 30, 60, 90, 180, 300, 600)) for ((w, h) in listOf(1080 to 1920, 2160 to 3840, 720 to 1280, 1920 to 1080, 1080 to 1080, 480 to 854)) {
            val plan = MakeRules.plan(VideoFacts(w, h, seconds * 1000L, 1), seconds * 1000L)
            val bytes = (plan.bitrate + 160_000L) * seconds / 8
            assertTrue("$seconds s at ${w}x$h makes $bytes", bytes < SupabaseApi.MAX_VIDEO_BYTES)
            assertTrue("never larger", plan.width <= w && plan.height <= h && minOf(plan.width, plan.height) <= 1080)
            assertTrue("still Orbit's 480p", minOf(plan.width, plan.height) >= minOf(470, minOf(w, h)))
            assertEquals("whole pixels in pairs", 0, plan.width % 2 + plan.height % 2)
            assertEquals("same shape", w.toFloat() / h, plan.width.toFloat() / plan.height, 0.01f)
        }
        assertEquals(1080, MakeRules.plan(VideoFacts(1080, 1920, 30_000, 1), 30_000).width)
        assertEquals(720, MakeRules.plan(VideoFacts(1080, 1920, 30_000, 1), 30_000, most = 720).width)
    }

    @Test
    fun trimmingKeepsBothEndsHonest() {
        assertEquals(0L to 5000L, trimTo(-900, 5000, 10_000, true))
        assertEquals(4000L to 5000L, trimTo(9000, 5000, 10_000, true))
        assertEquals(2000L to 3000L, trimTo(2000, 100, 10_000, false))
        assertEquals(2000L to 10_000L, trimTo(2000, 99_000, 10_000, false))
        assertEquals("a clip shorter than a second is kept whole", 0L to 700L, trimTo(300, 700, 700, true))
        assertEquals("never past ten minutes", 0L to 600_000L, trimTo(0, 900_000, 900_000, true))
        assertEquals(300_000L to 900_000L, trimTo(0, 900_000, 900_000, false))
        assertEquals(3000L, VideoEdit(startMs = 2000, endMs = 5000).keptMs(60_000)); assertEquals(58_000L, VideoEdit(startMs = 2000).keptMs(60_000))
    }

    @Test
    fun wordsStayOnThePicture() {
        var t = TextItem("1", "a")
        repeat(50) { t = t.moved(0.3f, -0.3f, 1.4f, 50f) }
        assertEquals(0.95f, t.x, 0.001f); assertEquals(0.04f, t.y, 0.001f); assertEquals(TextItem.MAX_SIZE, t.size, 0.001f); assertTrue(t.turn in -180f..180f)
        assertEquals(-170f, TextItem.turnBy(170f, 20f), 0.01f)
        assertFalse(FeedCover.hides(0.7f, 0.5f)); assertTrue(FeedCover.hides(0.5f, 0.9f)); assertTrue(FeedCover.hides(0.9f, 0.6f)); assertFalse(FeedCover.hides(0.9f, 0.2f))
    }
}
