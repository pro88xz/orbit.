package com.devbangs.orbit

import android.content.Context
import android.graphics.ImageFormat
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal enum class SyncMode(val id: String, val label: String, val most: Double) {
    Original("original", "Original", 0.0),
    /** Nobody notices the video was bent, not even somebody talking in it. */
    Natural("natural", "Natural", 0.10),
    /** Nearly everything lands on the beat. */
    Tight("tight", "Tight", 0.25);

    companion object { fun of(id: String?): SyncMode = entries.firstOrNull { it.id == id } ?: Original }
}

/**
 * A video matched to its song. [song] is an exact copy of the part that plays. All of it belongs to one part of one song
 * under one cut of the video, so it steps aside when any of those change, and is there again when they are changed back.
 */
internal data class Synced(
    val mode: SyncMode, val song: AddedSound, val natural: Bend, val tight: Bend, val bpm: Double,
    /** What was found in the video, counted from where it starts, and which of them are cuts. */
    val moments: List<Long>, val cuts: List<Boolean>,
    /** The beats, counted from the start of [song]. */
    val beats: List<Long>,
    val file: String, val fromMs: Long, val startMs: Long, val endMs: Long
) {
    val bend: Bend? get() = when (mode) { SyncMode.Original -> null; SyncMode.Natural -> natural; SyncMode.Tight -> tight }
    fun fits(edit: VideoEdit): Boolean = edit.track?.let { it.file == file && it.fromMs == fromMs && it.anchorMs == null } == true && edit.startMs == startMs && edit.endMs == endMs
    fun lengthAsFilmed(): Long = natural.points.last().source
    fun together(bend: Bend?): List<Boolean> = SyncMatch.together(moments, beats, bend ?: SyncMatch.untouched(AddedSounds.LEAD_MS, lengthAsFilmed()))

    fun toJson(): JSONObject = JSONObject().put("mode", mode.id).put("song", song.toJson()).put("natural", natural.toJson()).put("tight", tight.toJson()).put("bpm", bpm)
        .put("moments", JSONArray(moments)).put("cuts", JSONArray(cuts)).put("beats", JSONArray(beats)).put("file", file).put("from", fromMs).put("start", startMs).put("end", endMs)

    companion object {
        /** Null when anything about it is damaged. Then the video simply runs as it was filmed. */
        fun fromJson(o: JSONObject?): Synced? = runCatching {
            o ?: return null
            fun longs(name: String) = o.getJSONArray(name).let { a -> List(a.length()) { a.getLong(it) } }
            val cuts = o.getJSONArray("cuts").let { a -> List(a.length()) { a.getBoolean(it) } }
            Synced(
                SyncMode.of(o.optString("mode")), AddedSound.fromJson(o.optJSONObject("song"))!!, bend(o.getJSONObject("natural"))!!, bend(o.getJSONObject("tight"))!!, o.optDouble("bpm", 0.0),
                longs("moments"), cuts, longs("beats"), o.getString("file"), o.getLong("from"), o.getLong("start"), o.getLong("end")
            ).takeIf { it.moments.size == it.cuts.size }
        }.getOrNull()

        private fun Bend.toJson() = JSONObject().put("from", songFromMs).put("points", JSONArray(points.flatMap { listOf(it.shown, it.source) }))
        private fun bend(o: JSONObject): Bend? {
            val a = o.getJSONArray("points"); val points = List(a.length() / 2) { Bend.Point(a.getLong(2 * it), a.getLong(2 * it + 1)) }
            // Time that stands still or runs backwards would hang whatever plays it.
            val runs = points.size >= 2 && points.first() == Bend.Point(0, 0) && points.zipWithNext().all { (x, y) -> y.shown > x.shown && y.source > x.source && (y.source - x.source).toDouble() / (y.shown - x.shown) in 0.5..2.0 }
            return if (runs) Bend(points, o.getLong("from").coerceAtLeast(0L)) else null
        }
    }
}

/** The same bend, the way the video maker asks for it. */
@OptIn(UnstableApi::class)
internal class BendSpeeds(private val bend: Bend) : SpeedProvider {
    private val changes = LongArray(bend.points.size - 2) { bend.points[it + 1].source * 1000 }
    private val speeds = FloatArray(bend.points.size - 1) { val a = bend.points[it]; val b = bend.points[it + 1]; ((b.source - a.source).toDouble() / (b.shown - a.shown)).toFloat() }
    override fun getSpeed(timeUs: Long): Float = speeds[changes.count { it <= timeUs }]
    override fun getNextSpeedChangeTimeUs(timeUs: Long): Long = changes.firstOrNull { it > timeUs } ?: C.TIME_UNSET
}

/**
 * Keeps a synced video with its song while someone watches. The song runs on without a stumble, and the video is hurried or
 * held back a little until the two agree.
 */
internal object BendFollow {
    /** [ahead] is how far the video is past where it should be, in milliseconds of the original. */
    fun speed(bend: Bend, source: Long, ahead: Long): Float = (bend.speedAt((source + 60).coerceIn(0L, bend.points.last().source - 1)) * (1 - ahead / 450.0)).coerceIn(0.6, 1.6).toFloat()
    /** Too far apart to be caught up with. */
    fun lost(ahead: Long): Boolean = ahead > 420 || ahead < -420
}

/** Looks through a part of a video, picture by picture, without showing it. */
internal object VideoWatch {
    /** What happens between [startMs] and [endMs], counted from [startMs]. Null when this phone can't read the video. */
    suspend fun look(open: (MediaExtractor) -> Unit, startMs: Long, endMs: Long, onProgress: (Float) -> Unit): List<Moment>? = withContext(Dispatchers.Default) {
        val x = MediaExtractor(); var codec: MediaCodec? = null
        try {
            open(x)
            val track = (0 until x.trackCount).firstOrNull { x.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("video/") } ?: return@withContext null
            x.selectTrack(track); val format = x.getTrackFormat(track); x.seekTo(startMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            val c = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!).also { codec = it }; c.configure(format, null, null, 0); c.start()
            val eye = VideoEye(VideoEye.WIDE * VideoEye.HIGH); val picture = ByteArray(VideoEye.WIDE * VideoEye.HIGH)
            val info = MediaCodec.BufferInfo(); var fed = false; var over = false; var seen = -1L; var count = 0
            while (!over) {
                ensureActive()
                if (!fed) c.dequeueInputBuffer(5_000).takeIf { it >= 0 }?.let { i ->
                    val n = x.readSampleData(c.getInputBuffer(i)!!, 0)
                    // Pictures can be stored out of order, so a little past the end is read as well.
                    if (n < 0 || x.sampleTime > endMs * 1000 + 500_000) { c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true } else { c.queueInputBuffer(i, 0, n, x.sampleTime, 0); x.advance() }
                }
                val o = c.dequeueOutputBuffer(info, 5_000)
                if (o >= 0) {
                    val at = info.presentationTimeUs - startMs * 1000
                    // Thirty pictures a second tell all there is to tell. More would only make every step look small.
                    if (info.size > 0 && at >= 0 && at < (endMs - startMs) * 1000 && (seen < 0 || at - seen >= 31_000)) {
                        c.getOutputImage(o)?.use { shrink(it, picture); eye.see(at / 1e6, picture); seen = at; count++ }
                        if (count % 8 == 0) onProgress((at / 1000f / (endMs - startMs)).coerceIn(0f, 1f))
                    }
                    over = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0 || at >= (endMs - startMs) * 1000
                    c.releaseOutputBuffer(o, false)
                }
            }
            if (count < 8) null else eye.moments()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } finally {
            runCatching { codec?.stop() }; runCatching { codec?.release() }; x.release()
        }
    }

    /** Light and dark only, a few spots for every place, so that grain doesn't look like movement. */
    private fun shrink(image: Image, into: ByteArray) {
        val p = image.planes[0]; val b = p.buffer; val crop = image.cropRect; val high = if (image.format == ImageFormat.YCBCR_P010) 1 else 0
        for (gy in 0 until VideoEye.HIGH) for (gx in 0 until VideoEye.WIDE) {
            var sum = 0
            for (k in 0 until 9) {
                val px = crop.left + ((gx + (k % 3 + 0.5) / 3) * crop.width() / VideoEye.WIDE).toInt(); val py = crop.top + ((gy + (k / 3 + 0.5) / 3) * crop.height() / VideoEye.HIGH).toInt()
                sum += b.get(py * p.rowStride + px * p.pixelStride + high).toInt() and 255
            }
            into[gy * VideoEye.WIDE + gx] = (sum / 9).toByte()
        }
    }
}

/** What a sync has found out so far. */
internal data class SyncNews(val step: Int = 0, val share: Float = 0f, val lengthMs: Long = 0L, val moments: List<Moment> = emptyList(), val bpm: Double = 0.0, val beats: List<Long> = emptyList(), val bend: Bend? = null)

internal object Syncing {
    const val LONGEST_MS = 180_000L
    private const val SHORTEST_MS = 3_000L

    sealed interface Done { data class Ready(val synced: Synced) : Done; data class No(val why: String) : Done }

    /** Watches, listens and matches. [news] is told as it goes. */
    suspend fun run(context: Context, uri: Uri, edit: VideoEdit, durationMs: Long, news: (SyncNews) -> Unit): Done {
        val track = edit.track ?: return Done.No("Add a sound first.")
        val kept = edit.keptMs(durationMs)
        if (kept > LONGEST_MS) return Done.No("Sync works on videos up to 3 minutes. Trim it first.")
        if (kept < SHORTEST_MS) return Done.No("This video is too short to sync.")
        var now = SyncNews(lengthMs = kept).also(news)
        val moments = VideoWatch.look({ it.setDataSource(context, uri, null) }, edit.startMs, edit.startMs + kept) { now = now.copy(share = it); news(now) } ?: return Done.No("This phone couldn't look through that video.")
        if (moments.size < 2) return Done.No("Orbit found no cuts or sudden moves to match in this video.")
        now = now.copy(share = 1f, moments = moments).also(news); delay(READ_MS)
        now = now.copy(step = 1).also(news)
        // The video can end up a little longer than it was, and the song has to last.
        val song = AddedSounds.cut(context, track, SongPart(track.fromMs, kept * 5 / 4, track.lengthMs)) ?: return Done.No("Orbit couldn't get that part of the song ready. Your phone may be out of space.")
        val file = AddedSounds.file(context, song); var used = false
        try {
            val sound = SoundIn.mono({ it.setDataSource(file.path) }, 0L, song.lengthMs, SongBeat.RATE) ?: return Done.No("This phone couldn't listen to that song.")
            val beats = withContext(Dispatchers.Default) { SongBeat.listen(sound) } ?: return Done.No("Orbit couldn't find a beat in this part. Try another part or song.")
            val ticks = beats.times.map { Math.round(it * 1000) }
            now = now.copy(bpm = beats.bpm, beats = ticks).also(news); delay(READ_MS)
            fun bend(mode: SyncMode) = SyncMatch.bend(moments, beats, AddedSounds.LEAD_MS / 1000.0, kept / 1000.0, mode.most)
            val (natural, tight) = withContext(Dispatchers.Default) { bend(SyncMode.Natural) to bend(SyncMode.Tight) }
            // Where somebody talks, only the gentle one. People can still choose.
            val mode = if (edit.voiceVolume > 0f) SyncMode.Natural else SyncMode.Tight
            now = now.copy(step = 2, bend = if (mode == SyncMode.Tight) tight else natural).also(news); delay(READ_MS * 2)
            used = true
            return Done.Ready(Synced(mode, song, natural, tight, beats.bpm, moments.map { Math.round(it.t * 1000) }, moments.map { it.cut }, ticks, track.file, track.fromMs, edit.startMs, edit.endMs))
        } finally {
            if (!used) file.delete()
        }
    }

    /** Long enough to read what was found. */
    private const val READ_MS = 700L
}
