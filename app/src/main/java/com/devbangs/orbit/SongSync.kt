package com.devbangs.orbit

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/** Decodes any sound the phone can play, from a file or from inside a video. */
internal object SoundIn {
    /** A stretch of sound. [samples] holds [channels] values for every one of [frames], and the first is heard at [atUs]. */
    class Block(val samples: FloatArray, val frames: Int, val channels: Int, val rate: Int, val atUs: Long) {
        fun mono(i: Int): Float { var sum = 0f; for (c in 0 until channels) sum += samples[i * channels + c]; return sum / channels }
    }

    /** Hands over the sound piece by piece until [each] says false. Gives its length, or null when there is no sound to read. */
    suspend fun read(open: (MediaExtractor) -> Unit, fromMs: Long = 0L, each: (Block, Long) -> Boolean): Long? = withContext(Dispatchers.Default) {
        val x = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            open(x)
            val track = (0 until x.trackCount).firstOrNull { x.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/") } ?: return@withContext null
            x.selectTrack(track)
            val format = x.getTrackFormat(track)
            val lengthMs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) / 1000 else return@withContext null
            if (fromMs > 0) x.seekTo(fromMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val c = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!).also { codec = it }
            c.configure(format, null, null, 0); c.start()
            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE); var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT); var float = false
            var room = FloatArray(0)
            val info = MediaCodec.BufferInfo(); var fed = false; var over = false
            while (!over) {
                ensureActive()
                if (!fed) {
                    val i = c.dequeueInputBuffer(5_000)
                    if (i >= 0) {
                        val n = x.readSampleData(c.getInputBuffer(i)!!, 0)
                        if (n < 0) { c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true } else { c.queueInputBuffer(i, 0, n, x.sampleTime, 0); x.advance() }
                    }
                }
                val o = c.dequeueOutputBuffer(info, 5_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = c.outputFormat; rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE); channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    float = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                } else if (o >= 0) {
                    val b = c.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder()); b.position(info.offset); b.limit(info.offset + info.size)
                    val n = info.size / if (float) 4 else 2
                    if (room.size < n) room = FloatArray(n)
                    if (float) b.asFloatBuffer().get(room, 0, n) else { val s = b.asShortBuffer(); for (i in 0 until n) room[i] = s.get() / 32768f }
                    c.releaseOutputBuffer(o, false)
                    over = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    if (n >= channels && !each(Block(room, n / channels, channels, rate, info.presentationTimeUs), lengthMs)) over = true
                }
            }
            lengthMs
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } finally {
            runCatching { codec?.stop() }; runCatching { codec?.release() }; x.release()
        }
    }

    /** [forMs] of a sound in one channel at [rate]. The first value is what is heard at exactly [fromMs]. */
    suspend fun mono(open: (MediaExtractor) -> Unit, fromMs: Long, forMs: Long, rate: Int): FloatArray? {
        val out = FloatArray((forMs * rate / 1000).toInt()); val counts = IntArray(out.size)
        read(open, fromMs) { b, _ ->
            val first = (b.atUs - fromMs * 1000) * rate / 1e6; val step = rate.toDouble() / b.rate
            // Averaging what falls together keeps the high notes from folding back as noise.
            for (i in 0 until b.frames) { val k = kotlin.math.floor(first + i * step).toInt(); if (k in out.indices) { out[k] += b.mono(i); counts[k]++ } }
            b.atUs < (fromMs + forMs) * 1000
        } ?: return null
        for (i in out.indices) if (counts[i] > 1) out[i] /= counts[i].toFloat()
        return out
    }
}

/**
 * The clapperboard. While someone records to a song the microphone hears it too, so the recording itself says when each
 * moment of the song was heard. The clean song is then put exactly there. How late the camera started, or how long the
 * speaker took, no longer matters.
 */
internal object SongSync {
    const val RATE = 8_000
    /** How much is listened to. More would only take longer. */
    const val LISTEN_MS = 8_000L
    /** How far beyond pure chance a match has to stand. A wrong song reaches 5 or 6, the right one 40 and more. */
    private const val SURE = 12.0

    /**
     * How many milliseconds into [heard] the start of [song] is, looking [within] either side of [around]. Null when the
     * song can't be made out, as with headphones on.
     *
     * Every pitch counts the same, however a small speaker and a room have changed how loud it is. Only when it was heard matters.
     */
    fun find(heard: FloatArray, song: FloatArray, around: Double, within: Double): Double? = match(heard, song, around, within)?.takeIf { it.strength >= SURE }?.ms

    class Match(val ms: Double, val strength: Double)

    /** The best match there is, and how many times chance it is. */
    fun match(heard: FloatArray, song: FloatArray, around: Double, within: Double): Match? {
        if (heard.size < RATE / 2 || song.size < RATE / 2) return null
        // In a recording with nothing in it, the tiny errors of the sums themselves would be all there is to compare.
        if (quiet(heard) || quiet(song)) return null
        var n = 1; while (n < heard.size + song.size) n *= 2
        val ar = DoubleArray(n) { if (it < heard.size) heard[it].toDouble() else 0.0 }; val ai = DoubleArray(n)
        // Both are real, so the second rides along in the other half and one pass does for two.
        for (i in song.indices) ai[i] = song[i].toDouble()
        fft(ar, ai, false)
        val lo = (n * 250L / RATE).toInt(); val hi = (n * 3_600L / RATE).toInt()
        val cr = DoubleArray(n); val ci = DoubleArray(n)
        for (k in lo..hi) {
            val m = n - k
            val hr = (ar[k] + ar[m]) / 2; val him = (ai[k] - ai[m]) / 2
            val sr = (ai[k] + ai[m]) / 2; val si = (ar[m] - ar[k]) / 2
            val r = hr * sr + him * si; val i = him * sr - hr * si
            val size = hypot(r, i)
            if (size > 1e-12) { cr[k] = r / size; ci[k] = i / size; cr[m] = cr[k]; ci[m] = -ci[k] }
        }
        fft(cr, ci, true)
        var power = 0.0; for (v in cr) power += v * v
        val chance = sqrt(power / n)
        val from = ((around - within) * RATE / 1000).toInt(); val to = ((around + within) * RATE / 1000).toInt()
        var best = 0.0; var at = 0
        for (lag in from..to) { val v = cr[Math.floorMod(lag, n)]; if (v > best) { best = v; at = lag } }
        return if (chance <= 0.0 || best <= 0.0) null else Match(at * 1000.0 / RATE, best / chance)
    }

    private fun quiet(s: FloatArray): Boolean { var sum = 0.0; for (v in s) sum += v * v; return sqrt(sum / s.size) < 1e-5 }

    /** Where in the video [clip] the song's [songFromMs] is heard. [guess] is what the clocks say, and the answer when the microphone didn't hear it. */
    suspend fun measure(context: Context, clip: Uri, song: File, songFromMs: Long, guess: Double): Double {
        val heard = SoundIn.mono({ it.setDataSource(context, clip, null) }, 0L, LISTEN_MS, RATE) ?: return guess
        val played = SoundIn.mono({ it.setDataSource(song.path) }, songFromMs, LISTEN_MS, RATE) ?: return guess
        return withContext(Dispatchers.Default) { find(heard, played, guess, 700.0) } ?: guess
    }

    private fun fft(re: DoubleArray, im: DoubleArray, back: Boolean) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) { val r = re[i]; re[i] = re[j]; re[j] = r; val m = im[i]; im[i] = im[j]; im[j] = m }
        }
        val cosines = DoubleArray(n / 2) { cos(2 * PI * it / n) }; val sines = DoubleArray(n / 2) { (if (back) 1 else -1) * sin(2 * PI * it / n) }
        var len = 2
        while (len <= n) {
            val half = len / 2; val jump = n / len
            var i = 0
            while (i < n) {
                var w = 0
                for (k in i until i + half) {
                    val c = cosines[w]; val s = sines[w]; w += jump
                    val r = re[k + half] * c - im[k + half] * s; val m = re[k + half] * s + im[k + half] * c
                    re[k + half] = re[k] - r; im[k + half] = im[k] - m; re[k] += r; im[k] += m
                }
                i += len
            }
            len *= 2
        }
        if (back) for (i in 0 until n) { re[i] /= n.toDouble(); im[i] /= n.toDouble() }
    }
}

/**
 * What the clocks know about one recording: when its first picture was taken and when the song's start was heard. Good to
 * about a tenth of a second, which is enough to know where to listen.
 */
internal class SongClock {
    /** When the song was told to play. 0 until the camera has written its first picture. */
    var songAsked = 0L
    private var videoZero = Long.MAX_VALUE
    private val songZeros = ArrayList<Long>()

    /** News of the recording always comes late, never early, so the earliest answer is the best one. */
    fun video(nowNanos: Long, recordedNanos: Long) { if (recordedNanos > 0) videoZero = minOf(videoZero, nowNanos - recordedNanos) }
    fun song(nowNanos: Long, sinceStartMs: Long) { if (sinceStartMs > 250 && songZeros.size < 200) songZeros += nowNanos - sinceStartMs * 1_000_000 }
    /** How far into the video the song started, in milliseconds. */
    fun guess(): Double = if (videoZero == Long.MAX_VALUE || songZeros.isEmpty()) 0.0 else ((songZeros.sorted()[songZeros.size / 2] - videoZero) / 1e6).coerceIn(0.0, 5_000.0)
}
