package com.devbangs.orbit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.media.ExifInterface
import android.net.Uri
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import kotlin.math.roundToInt

/**
 * One photo in a post. [file] is Orbit's own copy. [zoom] 1 just covers the screen, less shows more of a wide photo with
 * Void around it. [cx] and [cy] are the point of the photo in the middle of the screen, as shares of the photo.
 */
internal data class Photo(
    val file: String, val width: Int, val height: Int, val ms: Int = PhotoPost.USUAL_MS,
    val zoom: Float = 1f, val cx: Float = 0.5f, val cy: Float = 0.5f,
    /** Taken with Orbit's camera, so it can't be anybody else's. */
    val taken: Boolean = false, val id: String = UUID.randomUUID().toString()
) {
    /** The zoom at which the whole photo can be seen. */
    val whole: Float get() {
        val covers = maxOf(PhotoPost.W / width, PhotoPost.H / height); val fits = minOf(PhotoPost.W / width, PhotoPost.H / height)
        return fits / covers
    }

    /** Where the photo lies on a screen of [w] by [h]. */
    fun place(w: Float, h: Float): RectF {
        val s = maxOf(w / width, h / height) * zoom
        val left = w / 2 - cx * width * s; val top = h / 2 - cy * height * s
        return RectF(left, top, left + width * s, top + height * s)
    }

    /** The nearest place where no more is empty than has to be: a side that is too short stays in the middle. */
    fun settled(): Photo {
        val z = zoom.coerceIn(whole, MOST); val s = maxOf(PhotoPost.W / width, PhotoPost.H / height) * z
        fun middle(c: Float, side: Int, room: Float) = (room / (side * s) / 2).let { half -> if (half >= 0.5f) 0.5f else c.coerceIn(half, 1 - half) }
        return copy(zoom = z, cx = middle(cx, width, PhotoPost.W), cy = middle(cy, height, PhotoPost.H))
    }

    companion object {
        const val MOST = 5f

        /** Upright photos fill the screen. A wide one would lose most of itself, so it starts out whole. */
        fun fresh(file: String, width: Int, height: Int): Photo = Photo(file, width, height).let { if (width <= height * 0.8f) it else it.copy(zoom = it.whole) }
    }
}

/** Photos shown one after another as a video. The editor treats that video like any other. */
internal data class PhotoPost(val photos: List<Photo>, val moving: Boolean = true) {
    val totalMs: Long get() = photos.sumOf { it.ms.toLong() }
    fun startOf(i: Int): Long = photos.take(i).sumOf { it.ms.toLong() }
    fun indexAt(ms: Long): Int {
        var end = 0L
        photos.forEachIndexed { i, p -> end += p.ms; if (ms < end) return i }
        return photos.lastIndex
    }

    fun moved(from: Int, to: Int): PhotoPost = if (from == to || from !in photos.indices) this else copy(photos = photos.toMutableList().apply { add(to.coerceIn(0, photos.lastIndex), removeAt(from)) })
    fun with(photo: Photo): PhotoPost = copy(photos = photos.map { if (it.id == photo.id) photo else it })

    fun encode(): String = JSONObject().put("moving", moving).put("photos", JSONArray().also { all ->
        photos.forEach { all.put(JSONObject().put("file", it.file).put("w", it.width).put("h", it.height).put("ms", it.ms).put("zoom", it.zoom.toDouble()).put("cx", it.cx.toDouble()).put("cy", it.cy.toDouble()).put("taken", it.taken)) }
    }).toString()

    companion object {
        const val W = 1080f
        const val H = 1920f
        const val MOST = 10
        const val USUAL_MS = 3000
        val LENGTHS = 1..10

        fun decode(raw: String?): PhotoPost? = runCatching {
            val o = JSONObject(raw!!); val all = o.getJSONArray("photos")
            PhotoPost(List(all.length()) { i -> all.getJSONObject(i).run {
                Photo(getString("file").also { require('/' !in it) }, getInt("w").also { require(it > 0) }, getInt("h").also { require(it > 0) }, getInt("ms").coerceIn(LENGTHS.first * 1000, LENGTHS.last * 1000), getDouble("zoom").toFloat(), getDouble("cx").toFloat(), getDouble("cy").toFloat(), optBoolean("taken")).settled()
            } }, o.optBoolean("moving", true)).takeIf { it.photos.isNotEmpty() }
        }.getOrNull()
    }
}

/** Draws the photos. The preview and the finished video both go through here, so they can't disagree. */
internal object PhotoPainter {
    const val FADE_MS = 300L
    private const val DRIFT = 0.07f
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    /** How much larger photo [i] is drawn at [part] of its time. One comes closer and the next moves away. */
    fun drift(i: Int, part: Float): Float = 1f + DRIFT * (if (i % 2 == 0) part else 1f - part).coerceIn(0f, 1f)

    /** How much of the next photo is there already. Zero until the last moments, and for the last one. */
    fun next(post: PhotoPost, i: Int, ms: Long): Float {
        if (i >= post.photos.lastIndex) return 0f
        val left = post.startOf(i) + post.photos[i].ms - ms
        return if (left >= FADE_MS) 0f else 1f - left.toFloat() / FADE_MS
    }

    fun draw(canvas: Canvas, w: Float, h: Float, post: PhotoPost, ms: Long, picture: (Photo) -> Bitmap?) {
        canvas.drawColor(OrbitVoid.toArgb())
        val i = post.indexAt(ms)
        // The next one starts to move while it fades in, and goes on from there.
        fun part(n: Int): Float { val fade = if (n > 0) FADE_MS else 0L; return (ms - post.startOf(n) + fade).toFloat() / (post.photos[n].ms + fade) }
        one(canvas, w, h, post.photos[i], if (post.moving) drift(i, part(i)) else 1f, 1f, picture)
        val coming = next(post, i, ms)
        if (coming > 0f) one(canvas, w, h, post.photos[i + 1], if (post.moving) drift(i + 1, part(i + 1)) else 1f, coming, picture)
    }

    /** One photo by itself and at rest, for choosing its part. */
    fun still(canvas: Canvas, w: Float, h: Float, photo: Photo, picture: Bitmap?) { canvas.drawColor(OrbitVoid.toArgb()); one(canvas, w, h, photo, 1f, 1f) { picture } }

    private fun one(canvas: Canvas, w: Float, h: Float, photo: Photo, larger: Float, there: Float, picture: (Photo) -> Bitmap?) {
        val b = picture(photo) ?: return
        val whole = there >= 1f
        if (!whole) { canvas.saveLayerAlpha(0f, 0f, w, h, (there * 255).roundToInt()); canvas.drawColor(OrbitVoid.toArgb()) }
        canvas.save()
        canvas.scale(larger, larger, w / 2, h / 2)
        canvas.drawBitmap(b, null, photo.place(w, h), paint)
        canvas.restore()
        if (!whole) canvas.restore()
    }
}

/** Orbit's own copies of the photos in a post. The address a gallery hands out stops working once Orbit is closed. */
internal object PhotoFiles {
    private const val LONGEST = 2560
    private const val SMALLEST = 480
    private fun folder(c: Context) = File(c.filesDir, "photos").apply { mkdirs() }
    fun file(c: Context, photo: Photo) = File(folder(c), photo.file)

    /** Null when it can't be read, or is too small to look like anything on a whole screen. */
    suspend fun take(c: Context, from: Uri): Photo? = withContext(Dispatchers.IO) {
        runCatching {
            val b = upright(c, from, LONGEST) ?: return@runCatching null
            if (minOf(b.width, b.height) < SMALLEST) return@runCatching null
            val name = "${UUID.randomUUID()}.jpg"
            File(folder(c), name).outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 94, it) }
            Photo.fresh(name, b.width, b.height).also { b.recycle() }
        }.getOrNull()
    }

    private fun upright(c: Context, from: Uri, longest: Int): Bitmap? {
        val turn = runCatching { c.contentResolver.openInputStream(from)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) } }.getOrNull() ?: 1
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        c.contentResolver.openInputStream(from)?.use { BitmapFactory.decodeStream(it, null, size) }
        if (size.outWidth <= 0) return null
        val b = c.contentResolver.openInputStream(from)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample(size.outWidth, size.outHeight, longest) }) } ?: return null
        val m = Matrix().apply {
            val s = minOf(1f, longest.toFloat() / maxOf(b.width, b.height)); postScale(s, s)
            when (turn) {
                2 -> postScale(-1f, 1f); 3 -> postRotate(180f); 4 -> postScale(1f, -1f); 5 -> { postRotate(90f); postScale(-1f, 1f) }
                6 -> postRotate(90f); 7 -> { postRotate(-90f); postScale(-1f, 1f) }; 8 -> postRotate(-90f)
            }
        }
        if (m.isIdentity) return b
        return Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true).also { if (it !== b) b.recycle() }
    }

    /** Never smaller than [longest], so nothing is lost before the exact size is made. */
    fun sample(w: Int, h: Int, longest: Int): Int { var s = 1; while (maxOf(w, h) / (s * 2) >= longest) s *= 2; return s }

    /** Read at about the size it is shown. Never on the main thread. */
    fun read(c: Context, photo: Photo, longest: Int): Bitmap? = runCatching {
        BitmapFactory.decodeFile(file(c, photo).path, BitmapFactory.Options().apply { inSampleSize = sample(photo.width, photo.height, longest) })
    }.getOrNull()

    /** Removes photos no draft uses. Runs when Orbit starts, before anyone can be adding one. */
    fun clearUnused(c: Context) {
        val used = Drafts.everyPhoto(c)
        folder(c).listFiles()?.forEach { if (it.name !in used) it.delete() }
    }

    fun deleteAll(c: Context) { folder(c).deleteRecursively() }
}

/** Keeps the few photos being drawn, because ten at full size don't fit in the memory of a small phone. */
internal class PhotoReader(private val context: Context, private val longest: Int) {
    private val held = LinkedHashMap<String, Bitmap>()

    @Synchronized
    fun get(photo: Photo): Bitmap? {
        held.remove(photo.file)?.let { held[photo.file] = it; return it }
        val b = PhotoFiles.read(context, photo, longest) ?: return null
        held[photo.file] = b
        // Dropped, not recycled: the screen may still be drawing it.
        while (held.size > 2) held.remove(held.keys.first())
        return b
    }
}

/** Whether what somebody chose on their phone can go together: photos, or one video. */
internal sealed class Chosen {
    data class Photos(val uris: List<Uri>) : Chosen()
    data class Video(val uri: Uri) : Chosen()
    data class No(val why: String) : Chosen()

    companion object {
        fun of(all: List<Pair<Uri, Boolean>>): Chosen? {
            val (photos, videos) = all.partition { it.second }
            return when {
                all.isEmpty() -> null
                videos.isEmpty() -> Photos(photos.map { it.first }.take(PhotoPost.MOST))
                photos.isEmpty() && videos.size == 1 -> Video(videos[0].first)
                else -> No("Choose photos, or one video. To join videos, use Combine clips.")
            }
        }
    }
}
