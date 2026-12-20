package com.orbit.social

import android.graphics.Bitmap
import android.graphics.Color as AColor
import android.media.MediaMetadataRetriever
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Samples a frame of a video and turns it into a rich, dark-enough backdrop colour. */
object VideoColors {
    private val cache = HashMap<String, Color>()

    suspend fun backdrop(url: String): Color? {
        cache[url]?.let { return it }
        val result = withContext(Dispatchers.IO) { sample(url) }
        if (result != null) cache[url] = result
        return result
    }

    private fun sample(url: String): Color? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(url, HashMap())
            val frame = retriever.getFrameAtTime(1_500_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(0)
                ?: return null
            val small = Bitmap.createScaledBitmap(frame, 24, 24, true)
            var r = 0f; var g = 0f; var b = 0f; var total = 0f
            val hsv = FloatArray(3)
            for (x in 0 until small.width) for (y in 0 until small.height) {
                val p = small.getPixel(x, y)
                AColor.colorToHSV(p, hsv)
                if (hsv[2] < 0.12f) continue            // ignore black bars
                val w = 0.3f + hsv[1]                   // favour colourful pixels
                r += AColor.red(p) * w; g += AColor.green(p) * w; b += AColor.blue(p) * w
                total += w
            }
            if (total <= 0f) return null
            AColor.colorToHSV(
                AColor.rgb((r / total).toInt().coerceIn(0, 255), (g / total).toInt().coerceIn(0, 255), (b / total).toInt().coerceIn(0, 255)),
                hsv
            )
            hsv[1] = (hsv[1] * 1.25f).coerceIn(0.25f, 0.75f)   // richer
            hsv[2] = hsv[2].coerceIn(0.38f, 0.62f)             // keep white text readable
            Color(AColor.HSVToColor(hsv))
        } catch (e: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }
}
