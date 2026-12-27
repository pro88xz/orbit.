package com.devbangs.orbit

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Orbit only accepts original videos. This reads the text in frames spread across a video, on the
 * phone, before anything is uploaded, and refuses videos that carry another app's watermark.
 *
 * It is a best-effort check: it catches the normal "save video" watermark and end card, not a
 * watermark that has been cropped or blurred out, and a modified app could skip it.
 */
object WatermarkCheck {
    sealed interface Result {
        object Clear : Result
        data class Blocked(val brand: String) : Result
    }

    /** Brand name as people see it -> the letters to look for once text is lower-cased and stripped. */
    private val brands = listOf("TikTok" to "tiktok")

    /** Where in the video to look. The watermark hops between corners and an end card appears at the very end. */
    private val sampleAt = listOf(0.02f, 0.12f, 0.25f, 0.38f, 0.50f, 0.62f, 0.75f, 0.88f, 0.97f)

    suspend fun scan(context: Context, uri: Uri): Result = withContext(Dispatchers.Default) {
        nameOf(context, uri)?.let { name -> matchBrand(name)?.let { return@withContext Result.Blocked(it) } }

        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val retriever = MediaMetadataRetriever()
        try {
            withContext(Dispatchers.IO) { retriever.setDataSource(context, uri) }
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val timesUs: List<Long> =
                if (durationMs <= 0) listOf(0L)
                else sampleAt.map { (durationMs * it).toLong() * 1000 } + (maxOf(0L, durationMs - 300) * 1000)
            for (t in timesUs.distinct()) {
                ensureActive()
                val frame = withContext(Dispatchers.IO) {
                    retriever.getFrameAtTime(t, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                } ?: continue
                val text = recognize(recognizer, shrink(frame, 1280))
                matchBrand(text)?.let { return@withContext Result.Blocked(it) }
            }
            Result.Clear
        } finally {
            retriever.release()
            recognizer.close()
        }
    }

    private fun nameOf(context: Context, uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null
        }

    private fun shrink(src: Bitmap, maxSide: Int): Bitmap {
        val longest = maxOf(src.width, src.height)
        if (longest <= maxSide) return src
        val k = maxSide.toFloat() / longest
        return Bitmap.createScaledBitmap(src, (src.width * k).toInt().coerceAtLeast(1), (src.height * k).toInt().coerceAtLeast(1), true)
    }

    private suspend fun recognize(recognizer: TextRecognizer, bitmap: Bitmap): String =
        suspendCancellableCoroutine { cont ->
            recognizer.process(InputImage.fromBitmap(bitmap, 0))
                .addOnSuccessListener { cont.resume(it.text) }
                .addOnFailureListener { cont.resumeWithException(it) }
        }

    /** The brand named in [text], tolerating one misread letter ("TikTck"), or null. */
    internal fun matchBrand(text: String): String? {
        val flat = text.lowercase().filter { it.isLetterOrDigit() }
        for ((display, key) in brands) {
            if (flat.contains(key)) return display
            if (flat.length >= key.length) {
                for (i in 0..flat.length - key.length) {
                    if (editDistanceAtMostOne(flat, i, key)) return display
                }
            }
        }
        return null
    }

    /** True when flat[start, start + key.length) differs from [key] by at most one substituted letter. */
    private fun editDistanceAtMostOne(flat: String, start: Int, key: String): Boolean {
        var diff = 0
        for (j in key.indices) {
            if (flat[start + j] != key[j] && ++diff > 1) return false
        }
        return true
    }
}
