package com.devbangs.orbit

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.TextPaint
import android.text.TextUtils
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.math.ceil
import kotlin.math.roundToInt

/** The old wordmark, still drawn into saved videos: how wide it is for its height. */
private const val ORBIT_WORDMARK_ASPECT = 2.11063f

/** The wordmark and the maker's name, on copies people save. It stays in one corner and never moves about. */
internal object OrbitMark {
    /** Shares of the shorter side. */
    private const val HEIGHT = 0.062f
    private const val NAME = 0.034f
    private const val EDGE = 0.045f

    fun picture(context: Context, handle: String, w: Int, h: Int): Bitmap {
        val side = minOf(w, h).toFloat()
        val markH = side * HEIGHT
        val markW = markH * ORBIT_WORDMARK_ASPECT
        val blur = side * 0.012f
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = side * NAME; typeface = Typeface.DEFAULT_BOLD; color = OrbitBone.toArgb() }
        val name = TextUtils.ellipsize("@$handle", paint, side * 0.6f, TextUtils.TruncateAt.END).toString()
        val line = paint.fontMetrics
        val gap = side * 0.012f
        val pad = blur * 2
        val art = Bitmap.createBitmap(ceil(maxOf(markW, paint.measureText(name)) + pad * 2).toInt(), ceil(markH + gap + line.descent - line.ascent + pad * 2).toInt(), Bitmap.Config.ARGB_8888)
        Canvas(art).apply {
            val word = checkNotNull(ContextCompat.getDrawable(context, R.drawable.ic_orbit_wordmark))
            word.setBounds(pad.roundToInt(), pad.roundToInt(), (pad + markW).roundToInt(), (pad + markH).roundToInt())
            word.draw(this)
            drawText(name, pad, pad + markH + gap - line.ascent, paint)
        }
        // Two shadows in the same shape, one tight and one soft, so it can be read on a white wall as well as at night.
        val out = Bitmap.createBitmap(art.width, art.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        listOf(blur to 0.55f, blur * 0.3f to 0.9f).forEach { (soft, dark) ->
            val at = IntArray(2)
            val shade = art.extractAlpha(Paint().apply { maskFilter = BlurMaskFilter(soft, BlurMaskFilter.Blur.NORMAL) }, at)
            canvas.drawBitmap(shade, at[0].toFloat(), at[1].toFloat(), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = OrbitVoid.copy(alpha = dark).toArgb() })
        }
        canvas.drawBitmap(art, 0f, 0f, null)
        return out
    }

    fun stamp(canvas: Canvas, picture: Bitmap, w: Int, h: Int) {
        val side = minOf(w, h).toFloat()
        val pad = side * 0.024f
        canvas.drawBitmap(picture, side * EDGE - pad, h - side * EDGE + pad - picture.height, Paint(Paint.FILTER_BITMAP_FLAG))
    }
}

/** Saves a video from Orbit to this phone's gallery, one at a time, and shows how far it is. */
internal object SavedCopies {
    private var progress by mutableStateOf<Float?>(null)
    private var work: Job? = null

    /** Someone else's video always says whose it is. On your own, the switch in Settings decides. */
    fun wearsMark(mine: Boolean): Boolean = !mine || Comfort.MarkMyCopies.on

    fun save(context: Context, scope: CoroutineScope, url: String, handle: String, mine: Boolean) {
        if (progress != null) {
            Notice.show("Still saving the last video")
            return
        }
        val app = context.applicationContext
        val marked = wearsMark(mine)
        progress = 0f
        work = scope.launch {
            var original: File? = null
            var finished: File? = null
            try {
                val got = withContext(Dispatchers.IO) { fetch(app, url) { progress = it * if (marked) 0.3f else 0.95f } }
                original = got
                val copy = if (!marked) got else VideoMaker.make(app, Uri.fromFile(got), VideoEdit(), mark = handle) { progress = 0.3f + it * 0.65f }.also { finished = it }
                val inGallery = withContext(Dispatchers.IO) { keep(app, copy) }
                Notice.show(if (inGallery) "Saved to your gallery" else "Saved in Orbit's folder on this phone")
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                Notice.show("Couldn't save this video. Check your connection and your phone's space.")
            } catch (_: Exception) {
                Notice.show("Couldn't save this video on this phone")
            } finally {
                original?.delete()
                finished?.delete()
                progress = null
            }
        }
    }

    /** Reads it the way the feed does, so a video that was just watched mostly comes off the phone. */
    @OptIn(UnstableApi::class)
    private suspend fun fetch(context: Context, url: String, onProgress: (Float) -> Unit): File {
        val target = VideoMaker.newFile(context, "mp4")
        val source = heroSourceFactory(context).createDataSource()
        var done = false
        try {
            val length = source.open(DataSpec(Uri.parse(url)))
            target.outputStream().use { out ->
                val part = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    kotlin.coroutines.coroutineContext.ensureActive()
                    val n = source.read(part, 0, part.size)
                    if (n == C.RESULT_END_OF_INPUT) break
                    out.write(part, 0, n)
                    total += n
                    if (length > 0) onProgress((total.toFloat() / length).coerceIn(0f, 1f))
                }
                if (total == 0L || (length > 0 && total < length)) throw IOException("The video stopped early")
            }
            done = true
            return target
        } finally {
            runCatching { source.close() }
            if (!done) target.delete()
        }
    }

    /** True when it went to the gallery. Before Android 10 that needs access to storage, and without it Orbit uses its own folder. */
    private fun keep(context: Context, video: File): Boolean {
        val name = "orbit_${System.currentTimeMillis()}"
        if (!canSaveToGallery(context)) {
            val folder = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: throw IOException("No storage")
            video.copyTo(File(folder, "$name.mp4"))
            return false
        }
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/Orbit")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }
        val place = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: throw IOException("No storage")
        try {
            (resolver.openOutputStream(place) ?: throw IOException("No storage")).use { out -> video.inputStream().use { it.copyTo(out) } }
            if (Build.VERSION.SDK_INT >= 29) resolver.update(place, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            runCatching { resolver.delete(place, null, null) }
            throw e
        }
        return true
    }

    @Composable
    fun Host() {
        val now = progress ?: return
        Box(Modifier.fillMaxSize().navigationBarsPadding().padding(bottom = 176.dp), contentAlignment = Alignment.BottomCenter) { SavingPill(now) { work?.cancel() } }
    }
}

@Composable
internal fun SavingPill(progress: Float, onStop: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(OrbitRadius.pill)).background(OrbitVoid.copy(alpha = OrbitAlpha.cover)).border(1.dp, OrbitBone.copy(alpha = OrbitAlpha.line), RoundedCornerShape(OrbitRadius.pill)).padding(start = OrbitSpace.lg),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("Saving video ${(progress * 100).toInt()}%", color = OrbitBone, fontSize = OrbitType.label, fontWeight = FontWeight.SemiBold, style = OrbitType.tabular)
        Box(Modifier.size(OrbitSpace.touch).noRippleClickable(role = Role.Button, onClick = onStop), contentAlignment = Alignment.Center) {
            Icon(Ph.XBold, "Stop saving", tint = OrbitBone, modifier = Modifier.size(16.dp))
        }
    }
}
