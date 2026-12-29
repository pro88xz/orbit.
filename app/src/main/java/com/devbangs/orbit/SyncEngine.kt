package com.devbangs.orbit

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.ln1p
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sqrt

/**
 * Orbit's sync engine. It listens to a song, watches a video, and bends the video's time a little, so that its cuts and
 * sudden moves land on the beat. Nothing here knows an answer beforehand: it only gets sound and pictures.
 *
 * Times are in seconds here, and in milliseconds everywhere else.
 */
internal object SongBeat {
    /** Beats don't need more. */
    const val RATE = 11_025
    private const val HOP = 128
    private const val FPS = RATE.toDouble() / HOP

    class Beats(val bpm: Double, val times: DoubleArray)

    /** The beats of a song in one channel at [RATE], or null when there is nothing to tap a foot to. */
    fun listen(x: FloatArray): Beats? {
        if (x.size < RATE * 3) return null
        val (o, drum) = onsets(x) ?: return null
        val bpm = tempo(o); val times = walk(o, drum, bpm)
        return if (times.size < 4) null else Beats(bpm, times)
    }

    /** How suddenly the sound gets louder, low and high tones apart, so a kick counts and a held note doesn't. */
    private fun onsets(x: FloatArray): Pair<FloatArray, FloatArray>? {
        val n = x.size / HOP
        val low = FloatArray(n); val mid = FloatArray(n); val high = FloatArray(n); val boom = FloatArray(n); val snap = FloatArray(n)
        var l = 0f; var m = 0f
        for (f in 0 until n) {
            var a = 0f; var b = 0f; var c = 0f
            for (i in f * HOP until (f + 1) * HOP) { l += 0.08f * (x[i] - l); m += 0.55f * (x[i] - m); a += l * l; b += (m - l) * (m - l); c += (x[i] - m) * (x[i] - m) }
            low[f] = ln1p(900 * a / HOP); mid[f] = ln1p(900 * b / HOP); high[f] = ln1p(900 * c / HOP); boom[f] = sqrt(a / HOP); snap[f] = sqrt(c / HOP)
        }
        val o = FloatArray(n); val drum = FloatArray(n)
        for (f in 2 until n) {
            // The drum and the clap, by how loud they really are. A clap sits on the beat in nearly all music people dance
            // to, while the kick likes to come early or late, so the clap has the bigger say.
            drum[f] = max(0f, boom[f] - boom[f - 2]) + 9 * max(0f, snap[f] - snap[f - 2])
            o[f] = 1.6f * max(0f, low[f] - low[f - 2]) + max(0f, mid[f] - mid[f - 2]) + 0.7f * max(0f, high[f] - high[f - 2])
        }
        // Judged against its surroundings, so a quiet verse has beats too.
        val w = (FPS * 0.8).roundToInt(); val out = FloatArray(n); var sum = 0f
        for (f in 0 until n + w) { if (f < n) sum += o[f]; if (f - 2 * w >= 0) sum -= o[f - 2 * w]; val at = f - w; if (at >= 0) out[at] = max(0f, o[at] - sum / (2 * w)) }
        val sd = sqrt(out.sumOf { (it * it).toDouble() } / n).toFloat()
        if (sd < 1e-3f) return null
        for (f in 0 until n) out[f] /= sd
        return out to drum
    }

    /** The tempo at which the song looks most like itself a beat, two, four and eight beats later. */
    private fun tempo(o: FloatArray): Double {
        fun at(lag: Double): Double { val a = lag.toInt(); val t = (lag - a).toFloat(); var s = 0.0; var i = 0; while (i + a + 1 < o.size) { s += o[i] * ((1 - t) * o[i + a] + t * o[i + a + 1]); i++ }; return if (o.size > a) s / (o.size - a) else 0.0 }
        fun rate(b: Double): Double { val lag = 60 * FPS / b; return (0.7 * at(lag) + 0.5 * at(2 * lag) + 1.3 * at(4 * lag) + 0.8 * at(8 * lag)) * exp(-0.5 * (log2(b / 115) / 0.75).pow(2)) }
        val rough = (66..180).maxByOrNull { rate(it.toDouble()) }!!.toDouble()
        return (0..30).map { rough - 1.5 + it * 0.1 }.maxByOrNull(::rate)!!
    }

    /** Walks through the song a beat at a time, preferring steady steps but following the drummer. */
    private fun walk(o: FloatArray, drum: FloatArray, bpm: Double): DoubleArray {
        val p = 60 * FPS / bpm; val n = o.size; val score = DoubleArray(n); val from = IntArray(n) { -1 }
        for (i in 0 until n) {
            var best = 0.0; var k = -1
            var j = max(0, (i - 1.6 * p).roundToInt())
            while (j <= i - 0.6 * p) { val s = score[j] - 160 * ln((i - j) / p).pow(2); if (s > best) { best = s; k = j }; j++ }
            score[i] = o[i] + (if (k >= 0) best else 0.0); from[i] = k
        }
        var end = n - 1; for (i in max(0, (n - 1.5 * p).toInt()) until n) if (score[i] > score[end]) end = i
        val out = ArrayList<Double>(); var i = end; while (i >= 0) { out += i / FPS; i = from[i] }
        out.reverse()
        // Many songs put the melody between the beats. If the drum is there too seldom, this walked on the wrong foot.
        fun hits(shift: Double) = out.sumOf { t -> val c = ((t + shift) * FPS).roundToInt(); (c - 3..c + 3).maxOf { if (it in drum.indices) drum[it] else 0f }.toDouble() }
        if (hits(30 / bpm) > 1.02 * hits(0.0)) for (k in out.indices) out[k] += 30 / bpm
        while (out.isNotEmpty() && out[0] - 60 / bpm > 0.02) out.add(0, out[0] - 60 / bpm)
        return out.toDoubleArray()
    }
}

/** Something in a video that wants a beat: a [cut], or a sudden change of pace. [strength] goes up to 1. */
internal data class Moment(val t: Double, val cut: Boolean, val strength: Double)

/** Watches small grey pictures go by, one after the other, and says where something happened. */
internal class VideoEye(private val size: Int) {
    private val times = ArrayList<Double>(); private val moves = ArrayList<Float>(); private val wholes = ArrayList<Float>()
    private var last: ByteArray? = null; private var lastCount = IntArray(BINS)

    fun see(t: Double, picture: ByteArray) {
        require(picture.size == size)
        val count = IntArray(BINS); for (v in picture) count[(v.toInt() and 255) shr 4]++
        val before = last
        if (before == null) { moves += 0f; wholes += 0f } else {
            var s = 0L; for (k in 0 until size) s += abs((picture[k].toInt() and 255) - (before[k].toInt() and 255))
            var d = 0; for (k in 0 until BINS) d += abs(count[k] - lastCount[k])
            moves += s.toFloat() / size; wholes += d.toFloat() / size
        }
        times += t; last = picture.copyOf(); lastCount = count
    }

    /** A cut changes the whole picture at once. A hit is a sudden change of pace inside one. */
    fun moments(): List<Moment> {
        val n = times.size; if (n < 8) return emptyList()
        val move = moves.toFloatArray(); val middle = max(0.05f, move.sorted()[n / 2])
        val found = ArrayList<Moment>()
        // The new picture is there from its own time on, and that is when the eye sees the cut.
        for (i in 2 until n - 1) if (wholes[i] > 0.35f && move[i] > 4 * middle && (found.isEmpty() || times[i] - found.last().t >= 0.3)) found += Moment(times[i], true, 1.0)
        // A cut between two pictures with the same light and dark still changes nearly every spot, for one picture only.
        for (i in 2 until n - 2) if (move[i] > 18 && move[i] > 5 * middle && move[i] > 3.5f * max(move[i - 1], move[i + 1]) && found.all { abs(it.t - times[i]) >= 0.3 }) found += Moment(times[i], true, 1.0)
        val cuts = found.map { it.t }
        val hits = ArrayList<Moment>()
        for (i in 2 until n - 2) {
            val jump = move[i] - 0.5f * (move[i - 2] + move[min(n - 1, i + 3)])
            if (move[i] >= move[i - 1] && move[i] > move[i + 1] && jump > 0.35f * middle && jump > 0.4f && cuts.none { abs(it - times[i]) < 0.22 }) hits += Moment((times[i - 1] + times[i]) / 2, false, jump.toDouble())
        }
        hits.sortByDescending { it.strength }
        val top = hits.getOrNull(min(2, hits.size - 1))?.strength ?: 1.0
        for (h in hits) if (h.strength > 0.18 * top && found.all { abs(it.t - h.t) > 0.3 }) found += h.copy(strength = min(1.0, h.strength / top))
        return found.sortedBy { it.t }
    }

    companion object { private const val BINS = 16; /** Upright, like most videos. */ const val WIDE = 40; const val HIGH = 71 }
}

/**
 * How a video's time runs once it is synced. Each point says that [shown] milliseconds into the finished video, the original
 * is at [source], both counted from where the video starts. In between it runs a little faster or slower than it was filmed.
 */
internal data class Bend(val points: List<Point>, /** Where in the song it starts. */ val songFromMs: Long) {
    data class Point(val shown: Long, val source: Long)

    val lengthMs: Long get() = points.last().shown

    fun shownAt(source: Long): Long = follow(source, { it.source }, { it.shown })
    fun sourceAt(shown: Long): Long = follow(shown, { it.shown }, { it.source })
    /** How fast the original runs at this point of it. 1 is as it was filmed. */
    fun speedAt(source: Long): Double { val i = part(source) { it.source }; return (points[i].source - points[i - 1].source).toDouble() / (points[i].shown - points[i - 1].shown) }
    /** The most it is ever bent, as a share of its speed. */
    val most: Double get() = (1 until points.size).maxOf { abs((points[it].source - points[it - 1].source).toDouble() / (points[it].shown - points[it - 1].shown) - 1) }

    private inline fun part(x: Long, from: (Point) -> Long): Int { var i = 1; while (i < points.size - 1 && x >= from(points[i])) i++; return i }
    private inline fun follow(x: Long, from: (Point) -> Long, to: (Point) -> Long): Long {
        val i = part(x, from); val a = points[i - 1]; val b = points[i]
        return to(a) + ((x - from(a)).toDouble() * (to(b) - to(a)) / (from(b) - from(a))).roundToLong()
    }
}

internal object SyncMatch {
    /** Heard as being together. */
    const val TOGETHER_MS = 50L

    /**
     * Gives moments a beat each, in order. Between two of them the video runs a little faster or slower, never more than
     * [most]. A moment that would need more is left alone. [start] is where the song would start, [length] how long the
     * video is, and [earliest] how early the song can start at all.
     */
    fun bend(moments: List<Moment>, song: SongBeat.Beats, start: Double, length: Double, most: Double, earliest: Double = 0.0): Bend {
        class State(val v: Double, val t: Double, val score: Double, val back: State?)
        class Tick(val t: Double, val w: Double)
        val beat = 60 / song.bpm; val grid = ArrayList<Tick>()
        song.times.forEachIndexed { i, b -> grid += Tick(b, 1.0); grid += Tick((b + (song.times.getOrNull(i + 1) ?: (b + beat))) / 2, 0.45) }
        var win: State? = null; var off = 0.0
        // The song may start up to half a beat earlier or later, which nobody hears and which saves a lot of bending.
        for (step in -8 until 8) {
            val shift = step * 0.0625 * beat; if (start + shift < earliest) continue
            val g = grid.map { Tick(it.t - start - shift, it.w) }.filter { it.t > 0.15 && it.t < length * 1.3 }
            var states: List<State> = listOf(State(0.0, 0.0, 0.0, null))
            for (e in moments) {
                val options = ArrayList<State>()
                for (s in states) for (b in g) {
                    if (b.t <= s.t + 0.12) continue
                    val speed = (e.t - s.v) / (b.t - s.t); if (speed > 1 + most) continue; if (speed < 1 / (1 + most)) break
                    val pull = abs(ln(speed))
                    options += State(e.t, b.t, s.score + b.w * (if (e.cut) 1.5 else 0.6 + 0.6 * e.strength) - 2.2 * pull - 1.2 * pull * (e.t - s.v), s)
                }
                options.sortByDescending { it.score }
                val seen = HashSet<Int>(); val next = ArrayList(states)
                for (o in options) { if (seen.size >= 6) break; if (seen.add((o.t * 50).roundToInt())) next += o }
                states = if (next.size > 60) next.sortedByDescending { it.score }.take(60).sortedWith(compareBy({ it.v }, { it.t })) else next
            }
            val top = states.maxByOrNull { it.score }!!
            if (win == null || top.score > win.score) { win = top; off = shift }
        }
        val pairs = generateSequence(win) { it.back }.map { it.t to it.v }.toList().reversed().toMutableList().ifEmpty { mutableListOf(0.0 to 0.0) }
        val (t, v) = pairs.last(); if (length - v > 0.001) pairs += (t + (length - v)) to length
        return Bend(pairs.map { Bend.Point((it.first * 1000).roundToLong(), (it.second * 1000).roundToLong()) }, ((start + off) * 1000).roundToLong())
    }

    /** Which moments are on a beat, or on the half between two, when the video runs like this. All in milliseconds. */
    fun together(moments: List<Long>, beats: List<Long>, bend: Bend): List<Boolean> {
        val ticks = LongArray((beats.size * 2 - 1).coerceAtLeast(0)) { if (it % 2 == 0) beats[it / 2] else (beats[it / 2] + beats[it / 2 + 1]) / 2 }
        return moments.map { m -> val at = bend.shownAt(m) + bend.songFromMs; ticks.any { abs(it - at) < TOGETHER_MS } }
    }

    /** The video as it was filmed, with the song from [songFromMs]. */
    fun untouched(songFromMs: Long, lengthMs: Long) = Bend(listOf(Bend.Point(0, 0), Bend.Point(lengthMs, lengthMs)), songFromMs)
}
