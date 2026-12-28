package com.devbangs.orbit

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The top of Home: one gap for the whole line, and only as much shade as the video under it needs. */
@RunWith(RobolectricTestRunner::class)
class HeaderTest {
    private val words = listOf(70f, 49f, 60f); private val small = listOf(61f, 43f, 52f)
    private fun fit(phone: Float, large: Float = 1f) = HeaderLine.fit(phone - 40f, words.map { it * large }, small.map { it * large }, 42f, 36f, 24f)

    @Test
    fun everyGapInTheLineIsTheSame() {
        for (phone in listOf(360f, 375f)) fit(phone).let { assertTrue("$phone: $it", kotlin.math.abs(it.between - it.outside) < 4f && !it.small && it.mark) }
        for (phone in 320..599) for (large in listOf(1f, 1.15f, 1.3f, 1.5f, 2f)) fit(phone.toFloat(), large).let { l ->
            val w = (if (l.small) small else words).sum() * large; val mark = if (!l.mark) 0f else if (l.small) 36f else 42f
            if (l.between >= 14f) assertEquals("$phone at $large fills the line exactly", phone - 40f, mark + w + 24f + l.between * 2 + l.outside * (if (l.mark) 2 else 1), 0.1f)
            assertTrue("$phone at $large: $l", l.outside >= 0f && l.between in 0f..24f)
        }
        assertTrue("small phones keep the wordmark", fit(320f).mark)
        assertFalse("very large letters come before the wordmark", fit(360f, 2f).mark)
    }

    private fun video(w: Int, h: Int, paint: (Canvas, Paint) -> Unit) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { paint(Canvas(it), Paint()) }
    private fun head(b: Bitmap) = Shade.light(b, 360f, 700f, 0f, 92f)

    @Test
    fun aVideoIsOnlyAsDarkAsItsWordsNeed() {
        fun plain(c: Int) = Shade.over(head(video(90, 160) { v, _ -> v.drawColor(c) }))
        assertEquals("a dark video is left alone", Shade.LEAST, plain(Color.rgb(20, 20, 24)), 0.001f)
        assertEquals("a white one gets the most", Shade.MOST, plain(Color.WHITE), 0.01f)
        // The curtain in the picture that started this lost 63 of every 100 parts of its light behind the tabs.
        assertTrue("a sunlit curtain keeps its colour: ${plain(Color.rgb(190, 152, 98))}", plain(Color.rgb(190, 152, 98)) < 0.22f)
        for (grey in 0..255) assertTrue(grey / 255f * (1 - plain(Color.rgb(grey, grey, grey))) <= Shade.READS + 0.01f)
        assertEquals("nobody knows yet", Shade.UNKNOWN, Shade.over(null), 0f); assertNull(Shade.light(video(9, 16) { _, _ -> }, 0f, 0f, 0f, 0f))
    }

    @Test
    fun aBrightCornerCountsAndABrightFloorDoesNot() {
        val window = video(90, 160) { v, p -> v.drawColor(Color.BLACK); p.color = Color.WHITE; v.drawRect(60f, 0f, 90f, 40f, p) }
        assertTrue("a word can stand on the window", Shade.over(head(window)) > 0.4f)
        val floor = video(90, 160) { v, p -> v.drawColor(Color.BLACK); p.color = Color.WHITE; v.drawRect(0f, 80f, 90f, 160f, p) }
        assertEquals(Shade.LEAST, Shade.over(head(floor)), 0.001f)
        val wide = video(160, 90) { v, _ -> v.drawColor(Color.WHITE) }
        assertEquals("a wide video has nothing but Void behind the words", Shade.LEAST, Shade.over(head(wide)), 0.001f)
    }

    @Test
    fun theShadeEndsWithoutAnEdge() {
        assertEquals(1f, Shade.fades(0f), 0f); assertEquals(0f, Shade.fades(1f), 0f)
        for (i in 0 until 100) assertTrue(Shade.fades(i / 100f) >= Shade.fades((i + 1) / 100f))
        assertTrue("slow at the start and at the end", Shade.fades(0.05f) > 0.99f && Shade.fades(0.95f) < 0.01f)
    }
}
