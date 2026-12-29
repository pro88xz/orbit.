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

    class Kind(val mime: String, val rate: Int)

    /** What kind of sound there is, or null when there is none. */
    fun format(open: (MediaExtractor) -> Unit): Kind? {
        val x = MediaExtractor()
        return try {
            open(x)
            (0 until x.trackCount).map { x.getTrackFormat(it) }.firstOrNull { it.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/") }?.let { Kind(it.getString(MediaFormat.KEY_MIME)!!, it.getInteger(MediaFormat.KEY_SAMPLE_RATE)) }
        } catch (_: Exception) { null } finally { x.release() }
    }

    /** Sound is stored in pieces. This is how long after [atUs] the next whole one begins. */
    fun nextPiece(open: (MediaExtractor) -> Unit, atUs: Long): Long {
        val x = MediaExtractor()
        return try {
            open(x)
            val track = (0 until x.trackCount).firstOrNull { x.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/") } ?: return 0L
            x.selectTrack(track); x.seekTo(atUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            while (x.sampleTime in 0 until atUs) if (!x.advance()) return 0L
            (x.sampleTime - atUs).coerceAtLeast(0L)
        } catch (_: Exception) { 0L } finally { x.release() }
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
    const val LISTEN_MS = 12_000L
    /** How far beyond pure chance a match has to stand. A wrong song reaches 5 or 6, the right one 40 and more. */
    private const val SURE = 8.0
    /** Echoes can be louder than the sound itself, with a speaker across the room. They never come first. */
    private const val FIRST = 0.5
    private const val ECHO_MS = 60

    /**
     * How many milliseconds into [heard] the start of [song] is, looking [within] either side of [around]. Null when the
     * song can't be made out, as with headphones on.
     *
     * Every pitch counts the same, however a small speaker and a room have changed how loud it is. Only when it was heard matters.
     */
    fun find(heard: FloatArray, song: FloatArray, around: Double, within: Double): Double? = match(heard, song, around, within)?.takeIf { it.strength >= SURE }?.ms

    class Match(val ms: Double, val strength: Double)

    /** The best match there is, and how many times chance it is. */
    fun match(heard: FloatArray, song: FloatArray, around: Double, within: Double, rate: Int = RATE): Match? {
        if (heard.size < rate / 2 || song.size < rate / 2) return null
        // In a recording with nothing in it, the tiny errors of the sums themselves would be all there is to compare.
        if (quiet(heard) || quiet(song)) return null
        var n = 1; while (n < heard.size + song.size) n *= 2
        val ar = DoubleArray(n) { if (it < heard.size) heard[it].toDouble() else 0.0 }; val ai = DoubleArray(n)
        // Both are real, so the second rides along in the other half and one pass does for two.
        for (i in song.indices) ai[i] = song[i].toDouble()
        fft(ar, ai, false)
        val lo = (n * 250L / rate).toInt(); val hi = (n * 3_600L / rate).toInt()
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
        val from = ((around - within) * rate / 1000).toInt(); val to = ((around + within) * rate / 1000).toInt()
        fun v(lag: Int) = cr[Math.floorMod(lag, n)]
        var best = 0.0; var at = 0
        for (lag in from..to) if (v(lag) > best) { best = v(lag); at = lag }
        // The first clear arrival shortly before the loudest one is the sound itself.
        val clear = maxOf(best * FIRST, chance * SURE * 0.8)
        for (lag in maxOf(from, at - ECHO_MS * rate / 1000) until at) if (v(lag) >= clear && v(lag) >= v(lag - 1) && v(lag) >= v(lag + 1)) { at = lag; break }
        return if (chance <= 0.0 || best <= 0.0) null else Match(at * 1000.0 / rate, best / chance)
    }

    private fun quiet(s: FloatArray): Boolean { var sum = 0.0; for (v in s) sum += v * v; return sqrt(sum / s.size) < 1e-5 }

    /** The song starts with the picture at [ms]. The video's own sound comes [micLateMs] after its picture. */
    class Heard(val ms: Double, val micLateMs: Double)

    /** Where in the video [clip] the song's [songFromMs] is heard. [guess] is what the clocks say, and the answer when the microphone didn't hear it. */
    suspend fun measure(context: Context, clip: Uri, song: File, songFromMs: Long, guess: Double): Heard {
        val late = SoundIn.format { it.setDataSource(context, clip, null) }?.takeIf { it.mime == MediaFormat.MIMETYPE_AUDIO_AAC }?.let { EncoderDelay.samples(context) * 1000.0 / it.rate } ?: 0.0
        val all = SoundIn.mono({ it.setDataSource(context, clip, null) }, 0L, LISTEN_MS, RATE) ?: return Heard(guess, late)
        val heard = all.copyOf(all.indexOfLast { it != 0f } + 1)
        // Only as much of the song as the recording can hold. The rest would match nothing and drown the answer.
        val holds = (heard.size * 1000L / RATE - guess - late + 300).toLong().coerceIn(500L, LISTEN_MS)
        val played = SoundIn.mono({ it.setDataSource(song.path) }, songFromMs, holds, RATE) ?: return Heard(guess, late)
        // The microphone's sound was held back by the encoder on its way into the file. The picture was not.
        return Heard(withContext(Dispatchers.Default) { find(heard, played, guess + late, 700.0) }?.let { it - late } ?: guess, late)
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

/**
 * Android's sound encoder holds everything back a little: 2048 samples on most phones, a twentieth of a second. In a
 * video that puts every sound behind its picture, and twice over once a recording has been edited. Nobody writes down how
 * much it is on which phone, so each phone is asked once, with a second of noise.
 */
internal object EncoderDelay {
    private const val USUAL = 2048
    private const val RATE = 44_100
    @Volatile private var known = -1

    suspend fun samples(context: Context): Int {
        if (known >= 0) return known
        val prefs = context.getSharedPreferences("orbit_sound", Context.MODE_PRIVATE)
        // An update of the phone can bring another encoder.
        if (prefs.getString("phone", null) == Build.FINGERPRINT) return prefs.getInt("held_back", USUAL).also { known = it }
        val found = withContext(Dispatchers.Default) { runCatching { measure() }.getOrNull() }
        known = found ?: USUAL
        if (found != null) prefs.edit().putString("phone", Build.FINGERPRINT).putInt("held_back", found).apply()
        return known
    }

    private fun measure(): Int? {
        val r = java.util.Random(7); var soft = 0f
        val noise = FloatArray(RATE) { soft += 0.35f * (r.nextGaussian().toFloat() * 0.3f - soft); soft.coerceIn(-0.9f, 0.9f) }
        val bytes = ByteArray(noise.size * 2); for (i in noise.indices) { val v = (noise[i] * 32767).toInt(); bytes[2 * i] = v.toByte(); bytes[2 * i + 1] = (v shr 8).toByte() }
        val wanted = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 1).apply { setInteger(MediaFormat.KEY_BIT_RATE, 128_000); setInteger(MediaFormat.KEY_AAC_PROFILE, android.media.MediaCodecInfo.CodecProfileLevel.AACObjectLC) }
        val pieces = ArrayList<Pair<Long, ByteArray>>(); var made: MediaFormat? = null; var sent = 0
        run(MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC), wanted, true, { b ->
            val n = minOf(b.remaining(), 2048, bytes.size - sent); val at = sent / 2 * 1_000_000L / RATE; b.put(bytes, sent, n); sent += n; if (n == 0) null else n to at
        }, { made = it }) { b, at -> pieces += at to ByteArray(b.remaining()).also(b::get) }
        var next = 0; val out = FloatArray(RATE * 3 / 2); var n = 0; var first = Long.MIN_VALUE
        run(MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_AAC), made ?: return null, false, { b -> pieces.getOrNull(next++)?.let { (at, p) -> b.put(p); p.size to at } }, {}) { b, at ->
            if (first == Long.MIN_VALUE) first = at
            val s = b.order(ByteOrder.nativeOrder()).asShortBuffer(); while (s.hasRemaining()) { val v = s.get() / 32768f; if (n < out.size) out[n++] = v }
        }
        val m = SongSync.match(out, noise, 100.0, 200.0, RATE)?.takeIf { it.strength > 20 } ?: return null
        return Math.round(m.ms * RATE / 1000 + first * RATE / 1e6).toInt().takeIf { it in 0..8_192 }
    }

    /** Runs everything [give] has through a codec. [give] fills a buffer and says how much and for when, or null at the end. */
    private fun run(codec: MediaCodec, format: MediaFormat, encodes: Boolean, give: (java.nio.ByteBuffer) -> Pair<Int, Long>?, onFormat: (MediaFormat) -> Unit, take: (java.nio.ByteBuffer, Long) -> Unit) {
        try {
            codec.configure(format, null, null, if (encodes) MediaCodec.CONFIGURE_FLAG_ENCODE else 0); codec.start()
            val info = MediaCodec.BufferInfo(); var fed = false; val until = android.os.SystemClock.uptimeMillis() + 20_000
            while (true) {
                check(android.os.SystemClock.uptimeMillis() < until) { "The encoder is stuck." }
                if (!fed) codec.dequeueInputBuffer(5_000).takeIf { it >= 0 }?.let { i ->
                    val part = give(codec.getInputBuffer(i)!!.apply { clear() })
                    if (part == null) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true } else codec.queueInputBuffer(i, 0, part.first, part.second, 0)
                }
                val o = codec.dequeueOutputBuffer(info, 5_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) onFormat(codec.outputFormat)
                else if (o >= 0) {
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) codec.getOutputBuffer(o)!!.let { b -> b.position(info.offset); b.limit(info.offset + info.size); take(b, info.presentationTimeUs) }
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        } finally {
            runCatching { codec.stop() }; codec.release()
        }
    }
}
