package com.devbangs.orbit

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Orbit's quality bar, checked on the phone before upload: at least 480p, and not blurred all the way
 * through. Best effort only: a modified app could skip it.
 */
internal object QualityCheck {
    /** Shorter side in pixels. A little under 480, because many phone exports are 478. */
    private const val MIN_SIDE = 470

    /** Edge strength below which a frame has no crisp detail. Deliberately lenient; tune on real videos. */
    private const val MIN_SHARPNESS = 25.0

    /** Why this video is refused, or "" if it passes. */
    suspend fun problem(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(context, uri)
            fun meta(key: Int) = r.extractMetadata(key)?.toLongOrNull() ?: 0L
            val side = minOf(meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH), meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT))
            if (side in 1 until MIN_SIDE) return@withContext "This video is ${side}p. Orbit needs 480p or higher."
            val duration = meta(MediaMetadataRetriever.METADATA_KEY_DURATION)
            // Judge by the sharpest of several moments, so one dark or moving shot never blocks a video.
            var best: Double? = null
            for (i in 1..9) {
                ensureActive()
                val frame = r.getFrameAtTime(duration * i * 100, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: continue
                best = maxOf(best ?: 0.0, sharpness(frame))
            }
            if (best != null && best < MIN_SHARPNESS) "This video is too blurry for Orbit. Pick a sharper one." else ""
        } finally {
            r.release()
        }
    }

    /** Variance of the Laplacian on a grey copy scaled to 480 on the short side. */
    private fun sharpness(source: Bitmap): Double {
        val k = minOf(1f, 480f / minOf(source.width, source.height))
        val b = Bitmap.createScaledBitmap(source, (source.width * k).toInt().coerceAtLeast(3), (source.height * k).toInt().coerceAtLeast(3), true)
        val w = b.width
        val h = b.height
        val p = IntArray(w * h)
        b.getPixels(p, 0, w, 0, 0, w, h)
        for (i in p.indices) {
            val c = p[i]
            p[i] = ((c shr 16 and 255) * 30 + (c shr 8 and 255) * 59 + (c and 255) * 11) / 100
        }
        var sum = 0.0
        var squares = 0.0
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            val v = (4 * p[i] - p[i - 1] - p[i + 1] - p[i - w] - p[i + w]).toDouble()
            sum += v
            squares += v * v
        }
        val n = (w - 2) * (h - 2)
        return squares / n - (sum / n) * (sum / n)
    }
}
