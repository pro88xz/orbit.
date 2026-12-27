package com.devbangs.orbit

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Spots acoustic feedback: a phone playing a live close to the phone that is hosting it. The host's mic
 * hears the speaker, sends it round again, and one high note grows until it hurts.
 *
 * Echo cancellation cannot fix that. It only removes sound the *same* phone is playing. So the listening
 * phone watches what it is about to play for a loud sound with nearly all its energy at one high pitch.
 * Speech and music spread their energy over many pitches.
 */
internal class HowlDetector(private val holdMs: Int = HOLD_VOICE_MS) {
    private val window = FloatArray(SIZE)
    private val re = FloatArray(SIZE)
    private val im = FloatArray(SIZE)
    private var filled = 0
    private var score = 0f

    /** Loudness of the last analysed window, in dB below full scale. */
    var levelDb = SILENCE_DB
        private set

    /** Feeds mono samples (-1..1). True on the window where a howl is confirmed. */
    fun push(samples: FloatArray, count: Int, sampleRate: Int): Boolean {
        if (sampleRate <= 0) return false
        var hit = false
        for (i in 0 until min(count, samples.size)) {
            window[filled++] = samples[i]
            if (filled == SIZE) {
                filled = 0
                if (analyse(sampleRate)) hit = true
            }
        }
        return hit
    }

    private fun analyse(sampleRate: Int): Boolean {
        var sum = 0.0
        for (i in 0 until SIZE) {
            val v = window[i]
            sum += v * v
            re[i] = v * HANN[i]
            im[i] = 0f
        }
        val power = sum / SIZE
        levelDb = if (power <= 1e-12) SILENCE_DB else (10 * log10(power)).toFloat()
        val windowMs = SIZE * 1000f / sampleRate
        score = if (levelDb > MIN_LEVEL_DB && tonality(sampleRate) > MIN_TONALITY) score + windowMs
        // Feedback over a network arrives in pulses, so a short gap must not wipe the evidence.
        else max(0f, score - windowMs * 0.4f)
        if (score < holdMs) return false
        score = 0f
        return true
    }

    /** Share of the energy that sits at the strongest pitch above [MIN_HZ]. */
    private fun tonality(sampleRate: Int): Float {
        fft(re, im)
        val hz = sampleRate.toFloat() / SIZE
        val low = (100 / hz).toInt().coerceAtLeast(1)
        val high = min(SIZE / 2 - 1, (12_000 / hz).toInt())
        val from = (MIN_HZ / hz).toInt()
        var total = 0f
        var peak = 0f
        var at = -1
        for (k in low..high) {
            val p = re[k] * re[k] + im[k] * im[k]
            total += p
            if (k >= from && p > peak) { peak = p; at = k }
        }
        if (at < 0 || total <= 0f) return 0f
        var band = 0f
        for (k in max(low, at - 3)..min(high, at + 3)) band += re[k] * re[k] + im[k] * im[k]
        return band / total
    }

    companion object {
        const val HOLD_VOICE_MS = 260
        /** Held notes are normal in a music live, so it takes longer to call one a howl. */
        const val HOLD_MUSIC_MS = 1100
        const val SILENCE_DB = -120f
        private const val SIZE = 2048
        private const val MIN_HZ = 600f
        private const val MIN_LEVEL_DB = -36f
        private const val MIN_TONALITY = 0.72f
        private val HANN = FloatArray(SIZE) { (0.5 - 0.5 * cos(2 * PI * it / (SIZE - 1))).toFloat() }

        /** In-place radix-2 FFT. */
        private fun fft(re: FloatArray, im: FloatArray) {
            val n = re.size
            var j = 0
            for (i in 1 until n) {
                var bit = n shr 1
                while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
                j = j or bit
                if (i < j) {
                    var t = re[i]; re[i] = re[j]; re[j] = t
                    t = im[i]; im[i] = im[j]; im[j] = t
                }
            }
            var len = 2
            while (len <= n) {
                val angle = -2 * PI / len
                val stepRe = cos(angle).toFloat()
                val stepIm = sin(angle).toFloat()
                var start = 0
                while (start < n) {
                    var wr = 1f
                    var wi = 0f
                    for (k in start until start + len / 2) {
                        val o = k + len / 2
                        val xr = re[o] * wr - im[o] * wi
                        val xi = re[o] * wi + im[o] * wr
                        re[o] = re[k] - xr; im[o] = im[k] - xi
                        re[k] += xr; im[k] += xi
                        val next = wr * stepRe - wi * stepIm
                        wi = wr * stepIm + wi * stepRe
                        wr = next
                    }
                    start += len
                }
                len = len shl 1
            }
        }
    }
}

/**
 * Turns the speaker down the moment a howl starts, which breaks the loop, then brings the sound back
 * gently. If it howls again straight away the phones are still too close, so it comes back quieter.
 */
internal class HowlGuard(holdMs: Int = HowlDetector.HOLD_VOICE_MS) {
    private val detector = HowlDetector(holdMs)
    private var clockMs = 0f
    private var cutUntilMs = 0f
    private var ceiling = 1f
    private var strikes = 0

    /** What to multiply the speaker volume by, 0..1. */
    var gain = 1f
        private set

    /** True for a while after a howl, so the screen can say what to do about it. */
    val tripped: Boolean get() = strikes > 0

    fun process(samples: FloatArray, count: Int, sampleRate: Int): Float {
        if (sampleRate <= 0 || count <= 0) return gain
        val stepMs = count * 1000f / sampleRate
        clockMs += stepMs
        if (detector.push(samples, count, sampleRate)) {
            strikes++
            ceiling = CEILINGS[min(strikes, CEILINGS.size) - 1]
            cutUntilMs = clockMs + CUT_MS
            gain = 0f
            return gain
        }
        if (clockMs < cutUntilMs) return gain
        ceiling = min(1f, ceiling + stepMs / RECOVER_MS)
        gain = min(ceiling, gain + stepMs / RAMP_MS)
        if (ceiling >= 1f) strikes = 0
        return gain
    }

    private companion object {
        val CEILINGS = floatArrayOf(0.5f, 0.25f, 0.12f)
        const val CUT_MS = 700f
        const val RAMP_MS = 1600f
        const val RECOVER_MS = 30_000f
    }
}
