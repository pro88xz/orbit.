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
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SpeedChangingAudioProcessor
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.Crop
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.OverlaySettings
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbMatrix
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.effect.TextureOverlay
import androidx.media3.effect.VideoCompositorSettings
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
import kotlin.math.roundToInt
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
        val layout = StaticLayout.Builder.obtain(item.shown, 0, item.shown.length, paint, room)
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

    /** Draws what is there at [atMs], or everything when no moment is given. With [asks], a template's empty places show faintly. */
    fun draw(canvas: Canvas, w: Float, h: Float, items: List<TextItem>, atMs: Long? = null, asks: Boolean = false) = items.forEach { item ->
        val empty = item.text.isBlank()
        val there = (if (atMs == null) 1f else item.there(atMs)) * (if (!empty) 1f else if (asks) 0.6f else 0f)
        if (there <= 0f) return@forEach
        if (there >= 1f) place(item, w, h).draw(canvas)
        else {
            canvas.saveLayerAlpha(0f, 0f, w, h, (there * 255).roundToInt())
            place(item, w, h).draw(canvas)
            canvas.restore()
        }
    }
}

/** Turns a video and its changes into one finished file, on this phone. */
@OptIn(UnstableApi::class)
internal object VideoMaker {
    private fun folder(context: Context) = File(context.cacheDir, "made").apply { mkdirs() }

    suspend fun newFile(context: Context, ending: String): File = withContext(Dispatchers.IO) { File(folder(context), "${UUID.randomUUID()}.$ending") }

    /** Left over from a run that was cut short. */
    fun clear(context: Context) { folder(context).listFiles()?.forEach { it.delete() } }

    /** [mark] is the name that goes under the Orbit mark on a copy someone saves. [grain] above nothing cleans that much of it out. */
    suspend fun make(context: Context, source: Uri, edit: VideoEdit, mark: String? = null, grain: Float = 0f, onProgress: (Float) -> Unit): File {
        val facts = withContext(Dispatchers.IO) { videoFacts(context, source) }
        require(facts.width > 0 && facts.durationMs > 0) { "This video can't be read." }
        val track = edit.heard?.takeIf { it.volume > 0f }?.let { it to withContext(Dispatchers.IO) { AddedSounds.file(context, it) } }
        require(track == null || withContext(Dispatchers.IO) { track.second.isFile }) { "The added sound is gone." }
        return twice(onProgress) { most, hdrMode ->
            val plan = MakeRules.plan(facts, edit.postMs(facts.durationMs), most)
            val badge = mark?.let { withContext(Dispatchers.Default) { OrbitMark.picture(context, it, plan.width, plan.height) } }
            export(context, plan, composition(source, edit, facts, plan, hdrMode, track, badge, grain, if (track == null && edit.voiceVolume >= 1f) 0L else heldBack(context, source, edit, track?.second)), onProgress)
        }
    }

    /** Turns one picture into a video of [seconds], for words posted on their own. */
    suspend fun still(context: Context, seconds: Int, draw: (Canvas, Float, Float) -> Unit, onProgress: (Float) -> Unit): File = twice(onProgress) { most, hdrMode ->
        val plan = if (most >= 1080) MakePlan(1080, 1920, 2_500_000) else MakePlan(720, 1280, 1_500_000)
        val picture = newFile(context, "png")
        try {
            withContext(Dispatchers.IO) {
                val b = Bitmap.createBitmap(plan.width, plan.height, Bitmap.Config.ARGB_8888)
                draw(Canvas(b), plan.width.toFloat(), plan.height.toFloat())
                picture.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            val item = MediaItem.Builder().setUri(Uri.fromFile(picture)).setMimeType(MimeTypes.IMAGE_PNG).setImageDurationMs(seconds * 1000L).build()
            // Nothing moves, so half the usual frames look the same and take half the time.
            val edited = EditedMediaItem.Builder(item).setFrameRate(15)
                .setEffects(Effects(emptyList(), listOf(Presentation.createForWidthAndHeight(plan.width, plan.height, Presentation.LAYOUT_SCALE_TO_FIT)))).build()
            export(context, plan, Composition.Builder(EditedMediaItemSequence.Builder(edited).build()).setHdrMode(hdrMode).build(), onProgress)
        } finally {
            picture.delete()
        }
    }

    /** Turns photos into a video, each for its own time. Sound, words and looks are added to it like to any other. */
    suspend fun photos(context: Context, post: PhotoPost, onProgress: (Float) -> Unit): File = twice(onProgress) { most, hdrMode ->
        val plan = MakeRules.photoPlan(post.totalMs, most)
        val ground = newFile(context, "png")
        try {
            withContext(Dispatchers.IO) {
                val b = Bitmap.createBitmap(plan.width / 8, plan.height / 8, Bitmap.Config.ARGB_8888).apply { eraseColor(OrbitVoid.toArgb()) }
                ground.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            val item = MediaItem.Builder().setUri(Uri.fromFile(ground)).setMimeType(MimeTypes.IMAGE_PNG).setImageDurationMs(post.totalMs).build()
            val edited = EditedMediaItem.Builder(item).setFrameRate(if (post.moving) 30 else 15).setEffects(
                Effects(emptyList(), listOf(Presentation.createForWidthAndHeight(plan.width, plan.height, Presentation.LAYOUT_SCALE_TO_FIT), OverlayEffect(ImmutableList.of<TextureOverlay>(PhotosOver(context, plan, post)))))
            ).build()
            export(context, plan, Composition.Builder(EditedMediaItemSequence.Builder(edited).build()).setHdrMode(hdrMode).build(), onProgress)
        } finally {
            ground.delete()
        }
    }

    /** Every frame, drawn as the preview draws it. A photo at rest is drawn once. */
    private class PhotosOver(context: Context, private val plan: MakePlan, private val post: PhotoPost) : BitmapOverlay() {
        private val picture = Bitmap.createBitmap(plan.width, plan.height, Bitmap.Config.ARGB_8888)
        private val canvas = Canvas(picture)
        private val reader = PhotoReader(context, plan.height)
        private var drawn: Pair<Int, Int>? = null

        override fun getBitmap(presentationTimeUs: Long): Bitmap {
            val ms = (presentationTimeUs / 1000).coerceIn(0L, post.totalMs - 1); val i = post.indexAt(ms)
            val now = i to if (post.moving) ms.toInt() else (PhotoPainter.next(post, i, ms) * 1000).toInt()
            if (now != drawn) {
                PhotoPainter.draw(canvas, plan.width.toFloat(), plan.height.toFloat(), post, ms) { requireNotNull(reader.get(it)) { "A photo is gone." } }
                drawn = now
            }
            return picture
        }
    }

    /** Puts two or three clips on one screen, all playing from their start, for as long as the shortest one lasts. */
    suspend fun together(context: Context, layout: ClipLayout, onProgress: (Float) -> Unit): File = twice(onProgress) { most, hdrMode ->
        require(layout.full && layout.lengthMs > 0) { "Every place needs a clip." }
        val length = layout.lengthMs
        val plan = MakeRules.plan(VideoFacts(1080, 1920, length, -1), length, most)
        // Whole, even pixels: some phones can't write odd ones.
        fun even(v: Float, all: Int) = (v * all / 2).roundToInt() * 2
        val places = layout.split.cells.map { it.inset }
        val heldBackUs = layout.clips.firstOrNull { it?.sound == true }?.let { heldBack(context, Uri.parse(it.uri), VideoEdit(), null) } ?: 0L
        val sequences = places.zip(layout.clips.filterNotNull()).map { (cell, one) ->
            val w = even(cell.w, plan.width); val h = even(cell.h, plan.height)
            val part = ClipLayout.frame(one.facts.aspect, w.toFloat() / h, one.panX, one.panY)
            val item = MediaItem.Builder().setUri(Uri.parse(one.uri)).setClippingConfiguration(clip(0L, length)).build()
            EditedMediaItemSequence.Builder(
                EditedMediaItem.Builder(item).setRemoveAudio(!one.sound).setEffects(
                    Effects(
                        listOf(SoundInPlace(heldBackUs), loudness(1f)),
                        listOf(
                            Crop(part.left * 2 - 1, part.right * 2 - 1, 1 - part.bottom * 2, 1 - part.top * 2),
                            Presentation.createForWidthAndHeight(w, h, Presentation.LAYOUT_STRETCH_TO_FIT)
                        )
                    )
                ).build()
            ).build()
        }
        val settings = object : VideoCompositorSettings {
            override fun getOutputSize(inputSizes: List<Size>) = Size(plan.width, plan.height)
            override fun getOverlaySettings(inputId: Int, presentationTimeUs: Long): OverlaySettings {
                val cell = places[inputId]
                return OverlaySettings.Builder().setBackgroundFrameAnchor((cell.x + cell.w / 2) * 2 - 1, 1 - (cell.y + cell.h / 2) * 2).build()
            }
        }
        export(context, plan, Composition.Builder(sequences).setVideoCompositorSettings(settings).setHdrMode(hdrMode).build(), onProgress)
    }

    /**
     * Joins takes recorded to one song. Each gives up the moment before the song could be heard, to the exact picture, so
     * the song runs on from one take to the next without a jump.
     */
    suspend fun joined(context: Context, takes: List<SongTake>, bitrate: Int, onProgress: (Float) -> Unit): File = twice(onProgress) { most, hdrMode ->
        val facts = withContext(Dispatchers.IO) { videoFacts(context, takes.first().uri) }
        val plan = MakeRules.plan(facts, takes.sumOf { it.keepMs }, most).let { it.copy(bitrate = maxOf(it.bitrate, bitrate)) }
        val heldBackUs = heldBack(context, takes.first().uri, VideoEdit(), null)
        val items = takes.mapIndexed { i, t ->
            // The first take's sound is put at the right moment as a whole. After that, sound only follows sound, so every
            // take has to start exactly and last exactly, or the ones behind it would slip.
            val gap = withContext(Dispatchers.IO) { SoundIn.nextPiece({ it.setDataSource(context, t.uri, null) }, t.skipMs * 1000) }; val early = if (i == 0) gap else 0L
            val place = SoundInPlace(heldBackUs + t.micLateMs * 1000 + early - gap, t.keepMs * 1000 - early)
            EditedMediaItem.Builder(MediaItem.Builder().setUri(t.uri).setClippingConfiguration(clip(t.skipMs, t.skipMs + t.keepMs)).build())
                .setEffects(Effects(listOf(place, loudness(1f)), listOf(Presentation.createForWidthAndHeight(plan.width, plan.height, Presentation.LAYOUT_SCALE_TO_FIT)))).build()
        }
        export(context, plan, Composition.Builder(EditedMediaItemSequence.Builder(items).build()).setHdrMode(hdrMode).build(), onProgress)
    }

    /** Some phones refuse full size. A slightly smaller video is better than none. */
    private suspend fun twice(onProgress: (Float) -> Unit, attempt: suspend (most: Int, hdrMode: Int) -> File): File = try {
        attempt(1080, Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
    } catch (e: ExportException) {
        onProgress(0f)
        // Some also film in HDR but can only turn it into normal colours the other way.
        attempt(720, if (Build.VERSION.SDK_INT >= 31) Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_MEDIACODEC else Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
    }

    private suspend fun export(context: Context, plan: MakePlan, composition: Composition, onProgress: (Float) -> Unit): File {
        val out = newFile(context, "mp4")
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
                        transformer.start(composition, out.absolutePath)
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

    private fun composition(source: Uri, edit: VideoEdit, facts: VideoFacts, plan: MakePlan, hdrMode: Int, track: Pair<AddedSound, File>?, badge: Bitmap?, grain: Float, heldBackUs: Long): Composition {
        val item = MediaItem.Builder().setUri(source)
        val end = when {
            edit.endMs in 1 until facts.durationMs -> edit.endMs
            facts.durationMs - edit.startMs > MakeRules.LONGEST_MS -> edit.startMs + MakeRules.LONGEST_MS
            else -> 0L
        }
        if (edit.startMs > 0L || end > 0L) item.setClippingConfiguration(clip(edit.startMs, end))
        val effects = ArrayList<Effect>()
        // First, while the picture is as it was filmed.
        if (grain > 0f) effects += VideoClean(grain)
        if (edit.tint !== Tint.NONE) {
            val numbers = edit.tint.forVideo()
            effects += RgbMatrix { _, _ -> numbers }
        }
        effects += Presentation.createForWidthAndHeight(plan.width, plan.height, Presentation.LAYOUT_SCALE_TO_FIT)
        if (edit.said.isNotEmpty() || badge != null) effects += OverlayEffect(ImmutableList.of<TextureOverlay>(WordsOver(plan, edit.said, edit.startMs, badge)))
        val own = edit.voiceVolume; val speeds = edit.bend?.let(::BendSpeeds)
        // Last, so that words and looks still go by the time of the original.
        if (speeds != null) effects += SpeedChangeEffect(speeds)
        val video = EditedMediaItem.Builder(item.build()).setRemoveAudio(own <= 0f)
            .setEffects(Effects(if (track != null || own < 1f) listOfNotNull(SoundInPlace(heldBackUs + (track?.first?.micLateMs ?: 0L) * 1000), speeds?.let(::SpeedChangingAudioProcessor), loudness(own)) else emptyList(), effects)).build()
        val sequences = arrayListOf(EditedMediaItemSequence.Builder(video).build())
        track?.takeIf { (sound, _) -> sound.startIn(edit.startMs) < sound.lengthMs }?.let { (sound, file) ->
            val kept = edit.bend?.lengthMs ?: ((if (end > 0L) end else facts.durationMs) - edit.startMs); val first = sound.startIn(edit.startMs)
            val added = MediaItem.Builder().setUri(Uri.fromFile(file)).setClippingConfiguration(clip(first, minOf(sound.lengthMs, first + kept + (heldBackUs + 999) / 1000))).build()
            // Music files often carry their cover as a picture. Only the sound is wanted.
            sequences += EditedMediaItemSequence.Builder(EditedMediaItem.Builder(added).setRemoveVideo(true).setEffects(Effects(listOf(SoundInPlace(heldBackUs), loudness(sound.volume)), emptyList())).build()).build()
        }
        return Composition.Builder(sequences)
            // Newer phones film in HDR. Everyone else would see it washed out.
            .setHdrMode(hdrMode)
            .build()
    }

    /** The words and the mark over every frame. One picture, drawn again only when something on it comes, goes or fades. */
    private class WordsOver(private val plan: MakePlan, private val items: List<TextItem>, private val startMs: Long, private val badge: Bitmap?) : BitmapOverlay() {
        private val picture = Bitmap.createBitmap(plan.width, plan.height, Bitmap.Config.ARGB_8888)
        private val canvas = Canvas(picture)
        private var drawn: List<Int>? = null

        override fun getBitmap(presentationTimeUs: Long): Bitmap {
            // The finished video starts at 0. The words are timed from the start of the original.
            val ms = startMs + presentationTimeUs / 1000
            val now = items.map { ceil(it.there(ms) * 8).toInt() }
            if (now != drawn) {
                picture.eraseColor(0)
                TextPainter.draw(canvas, plan.width.toFloat(), plan.height.toFloat(), items, ms)
                badge?.let { OrbitMark.stamp(canvas, it, plan.width, plan.height) }
                drawn = now
            }
            return picture
        }
    }

    /** How far the finished file's sound would fall behind its picture. The sounds are put together at the rate of the first one there is. */
    private suspend fun heldBack(context: Context, source: Uri, edit: VideoEdit, song: File?): Long {
        val rate = withContext(Dispatchers.IO) {
            (if (edit.voiceVolume > 0f) SoundIn.format { it.setDataSource(context, source, null) } else null)?.rate ?: song?.let { f -> SoundIn.format { it.setDataSource(f.path) } }?.rate
        } ?: return 0L
        return EncoderDelay.samples(context) * 1_000_000L / rate
    }

    private fun clip(startMs: Long, endMs: Long) =
        MediaItem.ClippingConfiguration.Builder().setStartPositionMs(startMs).apply { if (endMs > 0L) setEndPositionMs(endMs) }.build()

    /** Sets how loud a sound is, and makes everything stereo so two sounds can always be put together. */
    private fun loudness(volume: Float): AudioProcessor = ChannelMixingAudioProcessor().apply {
        putChannelMixingMatrix(ChannelMixingMatrix(1, 2, floatArrayOf(volume, volume)))
        for (channels in 2..8) putChannelMixingMatrix(ChannelMixingMatrix(channels, 2, stereo(channels, volume)))
    }

    /** Front left and right stay where they are. Anything beyond those is shared quietly between both sides. */
    internal fun stereo(channels: Int, volume: Float): FloatArray = FloatArray(channels * 2) { i ->
        val from = i / 2; val to = i % 2
        when { from < 2 -> if (from == to) volume else 0f; else -> volume * 0.35f }
    }
}

/**
 * The finished video, made in the background while its caption is being written. When nothing was changed and the
 * original fits, the original is the finished video, unless Orbit filmed it in the dark and it came out grainy.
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
            val must = MakeRules.mustMake(edit, facts)
            val kept = edit.keptMs(facts.durationMs)
            val grain = withContext(Dispatchers.IO) {
                if (kept in 1..MakeRules.CLEAN_UP_TO_MS && VideoGrain.filmedHere(context, source)) VideoGrain.of(context, source, facts.durationMs) else 0f
            }
            if (grain >= VideoGrain.WORTH_IT) {
                progress = 0f
                made = cleaned(grain, kept)
                progress = null
                if (made != null) return@async made?.let(Uri::fromFile)
            }
            if (!must) return@async source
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

    /** Null if this phone can't clean it, or cleaned it wrong. Then it is made without. */
    private suspend fun cleaned(grain: Float, keptMs: Long): File? = try {
        val file = VideoMaker.make(context, source, edit, grain = grain) { progress = it }
        file.takeIf { withContext(Dispatchers.IO) { VideoGrain.looksRight(context, source, Uri.fromFile(it), edit.startMs, keptMs, edit.inPost(edit.startMs + keptMs / 2)) } }
            .also { if (it == null) file.delete() }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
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

/**
 * Moves a sound [earlierUs] forward by leaving out its beginning, or back by starting with silence when that is below zero.
 * With [lastsUs] it also ends exactly then, cut short or filled up with silence.
 */
@OptIn(UnstableApi::class)
internal class SoundInPlace(private val earlierUs: Long, private val lastsUs: Long = -1L) : androidx.media3.common.audio.BaseAudioProcessor() {
    private var skip = 0L; private var silence = 0L; private var left = Long.MAX_VALUE

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat = if (earlierUs == 0L && lastsUs < 0) AudioProcessor.AudioFormat.NOT_SET else inputAudioFormat

    override fun onFlush() {
        fun bytes(us: Long) = Math.round(us * inputAudioFormat.sampleRate / 1e6) * inputAudioFormat.bytesPerFrame
        skip = bytes(earlierUs.coerceAtLeast(0L)); silence = bytes((-earlierUs).coerceAtLeast(0L)); left = if (lastsUs >= 0) bytes(lastsUs) else Long.MAX_VALUE
    }

    override fun queueInput(inputBuffer: java.nio.ByteBuffer) {
        val gone = minOf(skip, inputBuffer.remaining().toLong()).toInt(); inputBuffer.position(inputBuffer.position() + gone); skip -= gone
        val before = minOf(silence, left).toInt(); val sound = minOf(inputBuffer.remaining().toLong(), left - before).toInt()
        if (before + sound > 0) {
            val out = replaceOutputBuffer(before + sound); repeat(before) { out.put(0) }
            val end = inputBuffer.limit(); inputBuffer.limit(inputBuffer.position() + sound); out.put(inputBuffer); inputBuffer.limit(end); out.flip()
            silence -= before; left -= before + sound
        }
        inputBuffer.position(inputBuffer.limit())
    }

    override fun onQueueEndOfStream() {
        if (lastsUs < 0 || left <= 0) return
        val out = replaceOutputBuffer(left.toInt()); repeat(left.toInt()) { out.put(0) }; out.flip(); left = 0
    }
}
