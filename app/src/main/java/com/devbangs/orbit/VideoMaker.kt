package com.devbangs.orbit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbMatrix
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

/** Reads a video's size as it is seen, its length and its weight. Never call it on the main thread. */
internal fun videoFacts(context: Context, uri: Uri): VideoFacts {
    val r = MediaMetadataRetriever()
    return try {
        r.setDataSource(context, uri)
        fun number(key: Int) = r.extractMetadata(key)?.toLongOrNull() ?: 0L
        val w = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH).toInt()
        val h = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT).toInt()
        val onItsSide = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION).toInt() % 180 != 0
        VideoFacts(if (onItsSide) h else w, if (onItsSide) w else h, number(MediaMetadataRetriever.METADATA_KEY_DURATION), videoSize(context.contentResolver, uri))
    } catch (_: Exception) {
        VideoFacts(0, 0, 0L, -1L)
    } finally {
        runCatching { r.release() }
    }
}

/** Draws the words. The editor, the small preview and the finished video all go through here, so they can't disagree. */
internal object TextPainter {
    private const val WIDEST = 0.86f

    class Placed(val item: TextItem, private val layout: StaticLayout, val width: Float, val height: Float, private val pad: Float, private val em: Float, val cx: Float, val cy: Float) {
        /** Whether a finger there means this text, with room for the finger. */
        fun holds(px: Float, py: Float, slack: Float): Boolean {
            val a = Math.toRadians(-item.turn.toDouble())
            val dx = px - cx; val dy = py - cy
            val x = (dx * cos(a) - dy * sin(a)).toFloat(); val y = (dx * sin(a) + dy * cos(a)).toFloat()
            return abs(x) <= width / 2 + slack && abs(y) <= height / 2 + slack
        }

        fun draw(canvas: Canvas) {
            canvas.save()
            canvas.translate(cx, cy)
            canvas.rotate(item.turn)
            canvas.translate(-width / 2, -height / 2)
            if (item.card != TextCard.Plain) {
                val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = (if (item.card == TextCard.Dark) OrbitVoid else OrbitBone).toArgb() }
                canvas.drawRoundRect(RectF(0f, 0f, width, height), em * 0.32f, em * 0.32f, fill)
            }
            canvas.translate(pad - (layout.width - (width - 2 * pad)) / 2, pad * 0.55f)
            layout.draw(canvas)
            canvas.restore()
        }
    }

    fun place(item: TextItem, w: Float, h: Float): Placed {
        val em = item.size * w
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = em
            typeface = Typeface.DEFAULT_BOLD
            color = (if (item.card == TextCard.Light) OrbitVoid else OrbitBone).toArgb()
            if (item.card == TextCard.Plain) setShadowLayer(em * 0.16f, 0f, em * 0.03f, OrbitVoid.copy(alpha = 0.6f).toArgb())
        }
        val room = ceil(w * WIDEST).toInt().coerceAtLeast(1)
        val layout = StaticLayout.Builder.obtain(item.text, 0, item.text.length, paint, room)
            .setAlignment(Layout.Alignment.ALIGN_CENTER).setIncludePad(false).setLineSpacing(0f, 1.08f).build()
        var line = 0f
        for (i in 0 until layout.lineCount) line = maxOf(line, layout.getLineWidth(i))
        val pad = if (item.card == TextCard.Plain) 0f else em * 0.42f
        return Placed(item, layout, line + 2 * pad, layout.height + pad * 1.1f, pad, em, item.x * w, item.y * h)
    }

    /** Whether the feed's own name, caption or buttons would sit on part of these words. */
    fun covered(item: TextItem, aspect: Float): Boolean {
        val h = 1000f / aspect
        val it = place(item, 1000f, h)
        val a = Math.toRadians(item.turn.toDouble())
        val halfW = (abs(cos(a)) * it.width + abs(sin(a)) * it.height).toFloat() / 2
        val halfH = (abs(sin(a)) * it.width + abs(cos(a)) * it.height).toFloat() / 2
        return FeedCover.hides((it.cx + halfW) / 1000f, (it.cy + halfH) / h)
    }

    fun draw(canvas: Canvas, w: Float, h: Float, items: List<TextItem>) = items.forEach { place(it, w, h).draw(canvas) }
}

/** Turns a video and its changes into one finished file, on this phone. */
@OptIn(UnstableApi::class)
internal object VideoMaker {
    private fun folder(context: Context) = File(context.cacheDir, "made").apply { mkdirs() }

    /** Left over from a run that was cut short. */
    fun clear(context: Context) { folder(context).listFiles()?.forEach { it.delete() } }

    suspend fun make(context: Context, source: Uri, edit: VideoEdit, onProgress: (Float) -> Unit): File {
        val facts = withContext(Dispatchers.IO) { videoFacts(context, source) }
        require(facts.width > 0 && facts.durationMs > 0) { "This video can't be read." }
        // Some phones refuse full size. A slightly smaller video is better than none.
        return try {
            attempt(context, source, edit, facts, MakeRules.plan(facts, edit.keptMs(facts.durationMs)), Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL, onProgress)
        } catch (e: CancellationException) {
            throw e
        } catch (e: ExportException) {
            onProgress(0f)
            // Some also film in HDR but can only turn it into normal colours the other way.
            val hdr = if (Build.VERSION.SDK_INT >= 31) Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_MEDIACODEC else Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL
            attempt(context, source, edit, facts, MakeRules.plan(facts, edit.keptMs(facts.durationMs), most = 720), hdr, onProgress)
        }
    }

    private suspend fun attempt(context: Context, source: Uri, edit: VideoEdit, facts: VideoFacts, plan: MakePlan, hdrMode: Int, onProgress: (Float) -> Unit): File {
        val out = File(folder(context), "${UUID.randomUUID()}.mp4")
        var done = false
        try {
            withContext(Dispatchers.Main) {
                val holder = ProgressHolder()
                val transformer = Transformer.Builder(context.applicationContext)
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    // A warm or busy phone can pause for a while. That is slow, not stuck.
                    .setMaxDelayBetweenMuxerSamplesMs(45_000)
                    .setEncoderFactory(
                        DefaultEncoderFactory.Builder(context.applicationContext)
                            .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(plan.bitrate).build()).build()
                    ).build()
                val watch = launch {
                    while (true) {
                        delay(150)
                        if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress / 100f)
                    }
                }
                try {
                    suspendCancellableCoroutine { cont ->
                        transformer.addListener(object : Transformer.Listener {
                            override fun onCompleted(composition: Composition, exportResult: ExportResult) { if (cont.isActive) cont.resume(Unit) }
                            override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                                if (cont.isActive) cont.resumeWithException(exportException)
                            }
                        })
                        transformer.start(composition(source, edit, facts, plan, hdrMode), out.absolutePath)
                    }
                } finally {
                    watch.cancel()
                    // Does nothing once it has finished. Stops the work when someone leaves.
                    runCatching { transformer.cancel() }
                }
            }
            onProgress(1f)
            done = true
            return out
        } finally {
            if (!done) out.delete()
        }
    }

    private fun composition(source: Uri, edit: VideoEdit, facts: VideoFacts, plan: MakePlan, hdrMode: Int): Composition {
        val item = MediaItem.Builder().setUri(source)
        val end = when {
            edit.endMs in 1 until facts.durationMs -> edit.endMs
            facts.durationMs - edit.startMs > MakeRules.LONGEST_MS -> edit.startMs + MakeRules.LONGEST_MS
            else -> 0L
        }
        if (edit.startMs > 0L || end > 0L) {
            item.setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder().setStartPositionMs(edit.startMs).apply { if (end > 0L) setEndPositionMs(end) }.build()
            )
        }
        val effects = ArrayList<Effect>()
        if (edit.tint !== Tint.NONE) {
            val numbers = edit.tint.forVideo()
            effects += RgbMatrix { _, _ -> numbers }
        }
        effects += Presentation.createForWidthAndHeight(plan.width, plan.height, Presentation.LAYOUT_SCALE_TO_FIT)
        if (edit.texts.isNotEmpty()) {
            val words = Bitmap.createBitmap(plan.width, plan.height, Bitmap.Config.ARGB_8888)
            TextPainter.draw(Canvas(words), plan.width.toFloat(), plan.height.toFloat(), edit.texts)
            effects += OverlayEffect(ImmutableList.of<TextureOverlay>(BitmapOverlay.createStaticBitmapOverlay(words)))
        }
        val edited = EditedMediaItem.Builder(item.build()).setRemoveAudio(!edit.sound).setEffects(Effects(emptyList(), effects)).build()
        return Composition.Builder(EditedMediaItemSequence.Builder(edited).build())
            // Newer phones film in HDR. Everyone else would see it washed out.
            .setHdrMode(hdrMode)
            .build()
    }
}

/**
 * The finished video, made in the background while its caption is being written. When nothing was changed and the
 * original fits, the original is the finished video.
 */
internal class MadeVideo(private val scope: CoroutineScope, private val context: Context, private val source: Uri, private val edit: VideoEdit) {
    var progress by mutableStateOf<Float?>(null)
        private set
    var failed by mutableStateOf(false)
        private set
    /** Only ever the file made here, never the original. */
    private var made: File? = null
    private var work: Deferred<Uri?> = begin()

    private fun begin(): Deferred<Uri?> {
        failed = false
        return scope.async {
            val facts = withContext(Dispatchers.IO) { videoFacts(context, source) }
            if (!MakeRules.mustMake(edit, facts)) return@async source
            progress = 0f
            made = try {
                VideoMaker.make(context, source, edit) { progress = it }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            progress = null
            failed = made == null
            made?.let(Uri::fromFile)
        }
    }

    /** Waits for it. Null means it couldn't be made; asking again tries again. */
    suspend fun ready(): Uri? {
        if (failed) work = begin()
        return work.await()
    }

    fun discard() {
        work.cancel()
        val mine = made ?: return
        scope.launch(Dispatchers.IO) { mine.delete() }
    }
}
