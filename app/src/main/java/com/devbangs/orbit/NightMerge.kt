package com.devbangs.orbit

import java.util.stream.IntStream
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Turns several quick photos of a dim scene into one clean one. Grain is different in every shot and the scene is
 * not, so lining the shots up and averaging them removes grain and keeps detail. Anything that moved is taken from
 * one shot only, so it doesn't leave a ghost.
 *
 * Pictures are ARGB pixels, row by row. Nothing here touches Android, so NightMergeTest can measure it.
 */
internal object NightMerge {
    private const val TILE = 64
    private const val FULL = 8

    private class Grey(val w: Int, val h: Int, val v: ByteArray) {
        fun at(x: Int, y: Int): Int = v[y * w + x].toInt() and 0xFF
    }

    /** How far each part of a shot has to move to sit on top of the reference shot. */
    private class Shift(val across: Int, val down: Int, val dx: IntArray, val dy: IntArray)

    private inline fun rows(count: Int, crossinline work: (Int) -> Unit) {
        IntStream.range(0, count).parallel().forEach { work(it) }
    }

    /**
     * [frame] gives the pixels of shot 0 until [count]. It is asked for some more than once, so only two shots need
     * to be in memory at a time.
     */
    fun merge(w: Int, h: Int, count: Int, frame: (Int) -> IntArray): IntArray {
        require(count > 0)
        // Hands shake. The sharpest shot leads and the others follow it.
        val lead = if (count == 1) 0 else (0 until count).maxByOrNull { sharpness(grey(w, h, frame(it))) }!!
        val base = frame(lead)
        if (count == 1) return base.copyOf()
        val basePyramid = pyramid(grey(w, h, base))
        val baseSoft = soften(basePyramid[0])
        val baseTint = soften(tint(w, h, base))
        val r = ShortArray(w * h); val g = ShortArray(w * h); val b = ShortArray(w * h)
        val weight = ByteArray(w * h)
        rows(h) { y ->
            for (i in y * w until (y + 1) * w) {
                val p = base[i]
                r[i] = ((p shr 16 and 255) * FULL).toShort()
                g[i] = ((p shr 8 and 255) * FULL).toShort()
                b[i] = ((p and 255) * FULL).toShort()
                weight[i] = FULL.toByte()
            }
        }
        for (n in 0 until count) {
            if (n == lead) continue
            val shot = frame(n)
            val shotPyramid = pyramid(grey(w, h, shot))
            val shift = align(basePyramid, shotPyramid)
            val shotSoft = soften(shotPyramid[0])
            val shotTint = soften(tint(w, h, shot))
            val trust = trust(baseSoft, shotSoft, shift)
            val trustTint = trust(baseTint, shotTint, shift)
            rows(h) { y ->
                eachMoved(w, h, y, shift) { x, sx, sy ->
                    val i = y * w + x
                    val t = minOf(trust[abs(baseSoft.at(x, y) - shotSoft.at(sx, sy))], trustTint[abs(baseTint.at(x, y) - shotTint.at(sx, sy))])
                    if (t > 0) {
                        val p = shot[sy * w + sx]
                        r[i] = (r[i] + (p shr 16 and 255) * t).toShort()
                        g[i] = (g[i] + (p shr 8 and 255) * t).toShort()
                        b[i] = (b[i] + (p and 255) * t).toShort()
                        weight[i] = (weight[i] + t).toByte()
                    }
                }
            }
        }
        val out = IntArray(w * h)
        rows(h) { y ->
            for (i in y * w until (y + 1) * w) {
                val k = weight[i].toInt()
                val half = k / 2
                out[i] = (255 shl 24) or ((r[i] + half) / k shl 16) or ((g[i] + half) / k shl 8) or ((b[i] + half) / k)
            }
        }
        return out
    }

    /** How much to believe a pixel, by how much it differs from the leading shot. More than the grain explains means something moved. */
    private fun trust(base: Grey, shot: Grey, shift: Shift): IntArray {
        val seen = LongArray(256)
        for (y in 2 until base.h step 5) eachMoved(base.w, base.h, y, shift) { x, sx, sy ->
            if (x % 5 == 0) seen[abs(base.at(x, y) - shot.at(sx, sy))]++
        }
        val grain = (quantile(seen, 0.5) / 0.6745).coerceIn(1.0, 6.0)
        return IntArray(256) { d -> (FULL * (5 * grain - d) / (3 * grain)).roundToInt().coerceIn(0, FULL) }
    }

    /** Where every pixel of row [y] sits in the other shot, sliding smoothly from tile to tile. */
    private inline fun eachMoved(w: Int, h: Int, y: Int, s: Shift, use: (x: Int, sx: Int, sy: Int) -> Unit) {
        val fy = ((y - TILE / 2f) / TILE).coerceIn(0f, s.down - 1f)
        val top = fy.toInt().coerceAtMost(s.down - 1)
        val low = (top + 1).coerceAtMost(s.down - 1)
        val ky = fy - top
        for (x in 0 until w) {
            val fx = ((x - TILE / 2f) / TILE).coerceIn(0f, s.across - 1f)
            val left = fx.toInt().coerceAtMost(s.across - 1)
            val right = (left + 1).coerceAtMost(s.across - 1)
            val kx = fx - left
            val sx = x + between(s.dx, s.across, left, right, top, low, kx, ky)
            val sy = y + between(s.dy, s.across, left, right, top, low, kx, ky)
            if (sx in 0 until w && sy in 0 until h) use(x, sx, sy)
        }
    }

    private fun between(v: IntArray, across: Int, left: Int, right: Int, top: Int, low: Int, kx: Float, ky: Float): Int {
        val a = v[top * across + left] * (1 - kx) + v[top * across + right] * kx
        val b = v[low * across + left] * (1 - kx) + v[low * across + right] * kx
        return Math.round(a * (1 - ky) + b * ky)
    }

    /** Finds the overall movement on tiny copies first, then lets each tile settle on its own on bigger ones. */
    private fun align(base: List<Grey>, shot: List<Grey>): Shift {
        var gx = 0; var gy = 0
        for (level in base.lastIndex downTo minOf(2, base.lastIndex)) {
            if (level != base.lastIndex) { gx *= 2; gy *= 2 }
            val reach = if (level == base.lastIndex) 6 else 2
            val b = base[level]
            val m = maxOf(8, minOf(b.w, b.h) / 8)
            val (x, y) = best(b, shot[level], m, m, b.w - m, b.h - m, gx, gy, reach, 1, 0.0)
            gx = x; gy = y
        }
        val across = (base[0].w + TILE - 1) / TILE
        val down = (base[0].h + TILE - 1) / TILE
        val dx = IntArray(across * down); val dy = IntArray(across * down)
        rows(across * down) { t ->
            val level = minOf(2, base.lastIndex)
            var x = gx; var y = gy
            for (l in level downTo 0) {
                if (l != level) { x *= 2; y *= 2 }
                val size = TILE shr l
                val left = t % across * size; val top = t / across * size
                // Looks a little past the tile, so plain walls still find something to hold on to.
                val pad = size / 4
                val found = best(
                    base[l], shot[l], left - pad, top - pad, left + size + pad, top + size + pad,
                    x, y, if (l == level) 3 else 1, if (l == 0) 2 else 1, 0.12
                )
                x = found.first; y = found.second
            }
            dx[t] = x; dy[t] = y
        }
        return Shift(across, down, dx, dy)
    }

    /** The move near ([x0], [y0]) that makes this part match best. [stay] is how much better a different move has to be, so grain alone moves nothing. */
    private fun best(
        base: Grey, shot: Grey, l: Int, t: Int, r: Int, b: Int, x0: Int, y0: Int, reach: Int, step: Int, stay: Double
    ): Pair<Int, Int> {
        val left = l.coerceIn(0, base.w); val right = r.coerceIn(0, base.w)
        val top = t.coerceIn(0, base.h); val bottom = b.coerceIn(0, base.h)
        fun cost(mx: Int, my: Int): Double {
            var sum = 0L; var n = 0
            var y = top
            while (y < bottom) {
                val sy = y + my
                if (sy in 0 until shot.h) {
                    var x = left
                    while (x < right) {
                        val sx = x + mx
                        if (sx in 0 until shot.w) {
                            sum += abs(base.at(x, y) - shot.at(sx, sy))
                            n++
                        }
                        x += step
                    }
                }
                y += step
            }
            return if (n == 0) Double.MAX_VALUE else sum.toDouble() / n
        }
        var bx = x0; var by = y0
        var least = cost(x0, y0)
        if (least == Double.MAX_VALUE) return x0 to y0
        least *= 1 - stay
        for (my in y0 - reach..y0 + reach) for (mx in x0 - reach..x0 + reach) {
            val c = cost(mx, my)
            if (c < least) { least = c; bx = mx; by = my }
        }
        return bx to by
    }

    private fun grey(w: Int, h: Int, p: IntArray): Grey {
        val v = ByteArray(w * h)
        rows(h) { y ->
            for (i in y * w until (y + 1) * w) {
                val c = p[i]
                v[i] = ((c shr 16 and 255) * 77 + (c shr 8 and 255) * 150 + (c and 255) * 29 shr 8).toByte()
            }
        }
        return Grey(w, h, v)
    }

    /** Red against blue, so a red shirt isn't mistaken for a grey wall that is just as bright. */
    private fun tint(w: Int, h: Int, p: IntArray): Grey {
        val v = ByteArray(w * h)
        rows(h) { y -> for (i in y * w until (y + 1) * w) v[i] = (128 + ((p[i] shr 16 and 255) - (p[i] and 255)) / 2).toByte() }
        return Grey(w, h, v)
    }

    private fun pyramid(full: Grey): List<Grey> {
        val all = mutableListOf(full)
        while (all.size < 5 && minOf(all.last().w, all.last().h) >= 128) {
            val s = all.last()
            val w = s.w / 2; val h = s.h / 2
            val v = ByteArray(w * h)
            rows(h) { y ->
                for (x in 0 until w) v[y * w + x] =
                    (s.at(2 * x, 2 * y) + s.at(2 * x + 1, 2 * y) + s.at(2 * x, 2 * y + 1) + s.at(2 * x + 1, 2 * y + 1) + 2 shr 2).toByte()
            }
            all += Grey(w, h, v)
        }
        return all
    }

    /** Each pixel averaged with its neighbours, to compare shots by what is in them and not by their grain. */
    private fun soften(s: Grey): Grey {
        val v = ByteArray(s.w * s.h)
        rows(s.h) { y ->
            val up = maxOf(0, y - 1); val dn = minOf(s.h - 1, y + 1)
            for (x in 0 until s.w) {
                val l = maxOf(0, x - 1); val r = minOf(s.w - 1, x + 1)
                val sum = s.at(l, up) + s.at(x, up) + s.at(r, up) + s.at(l, y) + s.at(x, y) + s.at(r, y) + s.at(l, dn) + s.at(x, dn) + s.at(r, dn)
                v[y * s.w + x] = ((sum + 4) / 9).toByte()
            }
        }
        return Grey(s.w, s.h, v)
    }

    /** Edge strength on a half size copy, where grain counts for little and shake still shows. */
    private fun sharpness(full: Grey): Double {
        val s = pyramid(full).let { it.getOrElse(1) { _ -> it[0] } }
        var sum = 0.0
        for (y in 1 until s.h - 1 step 2) for (x in 1 until s.w - 1 step 2) {
            val d = (4 * s.at(x, y) - s.at(x - 1, y) - s.at(x + 1, y) - s.at(x, y - 1) - s.at(x, y + 1)).toDouble()
            sum += d * d
        }
        return sum
    }

    // ─────────────── Cleaning one picture ───────────────

    private const val FINE = 16 // sixteenths of a brightness step
    private val SPREAD = intArrayOf(1, 4, 6, 4, 1)

    /**
     * Takes the grain that is left out of [p], in place, and makes real edges a little crisper. The picture is split
     * into fine, medium and coarse detail. In each, detail no stronger than the grain is turned down and detail
     * clearly stronger is kept, so plain walls go smooth and edges stay.
     */
    fun clean(w: Int, h: Int, p: IntArray) {
        if (w < 32 || h < 32) return
        val light = ShortArray(w * h)
        val cw = (w + 1) / 2; val ch = (h + 1) / 2
        // Colour carries little detail and the ugliest speckle, so it is cleaned at half size and harder.
        val blue = ShortArray(cw * ch); val red = ShortArray(cw * ch)
        rows(h) { y -> for (i in y * w until (y + 1) * w) light[i] = (lightOf(p[i]) * FINE).roundToInt().toShort() }
        rows(ch) { y ->
            for (x in 0 until cw) {
                var cb = 0f; var cr = 0f
                for (oy in 0..1) for (ox in 0..1) {
                    val c = p[minOf(h - 1, 2 * y + oy) * w + minOf(w - 1, 2 * x + ox)]
                    val l = lightOf(c)
                    cb += (c and 255) - l
                    cr += (c shr 16 and 255) - l
                }
                blue[y * cw + x] = (cb * FINE / 4).roundToInt().toShort()
                red[y * cw + x] = (cr * FINE / 4).roundToInt().toShort()
            }
        }
        smooth(w, h, light, levels = 4, strength = 1.45f, leave = 0.18f, crisp = floatArrayOf(0.35f, 0.25f, 0f, 0f))
        val none = FloatArray(4)
        smooth(cw, ch, blue, levels = 3, strength = 1.8f, leave = 0f, crisp = none)
        smooth(cw, ch, red, levels = 3, strength = 1.8f, leave = 0f, crisp = none)
        rows(h) { y ->
            val fy = ((y - 0.5f) / 2).coerceIn(0f, ch - 1f)
            val t = fy.toInt(); val b = minOf(ch - 1, t + 1); val ky = fy - t
            for (x in 0 until w) {
                val fx = ((x - 0.5f) / 2).coerceIn(0f, cw - 1f)
                val l = fx.toInt(); val r = minOf(cw - 1, l + 1); val kx = fx - l
                fun mix(v: ShortArray) =
                    ((v[t * cw + l] * (1 - kx) + v[t * cw + r] * kx) * (1 - ky) + (v[b * cw + l] * (1 - kx) + v[b * cw + r] * kx) * ky) / FINE
                val i = y * w + x
                val lum = light[i].toFloat() / FINE
                val dB = mix(blue); val dR = mix(red)
                val rr = lum + dR; val bb = lum + dB
                val gg = lum - (0.299f * dR + 0.114f * dB) / 0.587f
                p[i] = (255 shl 24) or (byte(rr) shl 16) or (byte(gg) shl 8) or byte(bb)
            }
        }
    }

    /** How bright the lighter parts of a dim scene end up, from 0 to 1. Matched to a phone's own camera in the same room. */
    private const val LIFT_TO = 0.69f
    private const val MOST_LIFT = 2.2f

    /**
     * Brings a dim photo up to a normal brightness, in place, now that there is no grain to bring up with it. Blacks
     * stay black, so it doesn't turn to fog, nothing burns out, and each colour keeps its balance. The whole picture
     * follows one curve. A photo that is bright enough already isn't touched.
     */
    fun brighten(p: IntArray) {
        val seen = LongArray(256)
        for (i in p.indices step 7) seen[lightOf(p[i]).roundToInt().coerceIn(0, 255)]++
        val light = (quantile(seen, 0.85) / 255).toFloat().coerceIn(0.02f, 0.98f)
        val lift = (LIFT_TO * (1 - light) / (light * (1 - LIFT_TO))).coerceAtMost(MOST_LIFT)
        if (lift <= 1.03f) return
        // How much to multiply a pixel by, for each brightness it can have.
        val times = FloatArray(256) { n ->
            val v = n / 255f
            val t = (v / 0.5f).coerceAtMost(1f)
            val g = 1 + (lift - 1) * t * t * (3 - 2 * t)
            g / (1 + (g - 1) * v)
        }
        val chunk = 65_536
        rows((p.size + chunk - 1) / chunk) { c ->
            for (i in c * chunk until minOf(p.size, (c + 1) * chunk)) {
                val r = p[i] shr 16 and 255; val g = p[i] shr 8 and 255; val b = p[i] and 255
                // Never past white: a channel that hit the top would change the colour.
                val k = minOf(times[lightOf(p[i]).roundToInt().coerceIn(0, 255)], 255f / maxOf(r, g, b, 1))
                p[i] = (255 shl 24) or (byte(r * k) shl 16) or (byte(g * k) shl 8) or byte(b * k)
            }
        }
    }

    private fun byte(v: Float) = v.roundToInt().coerceIn(0, 255)
    private fun lightOf(c: Int) = 0.299f * (c shr 16 and 255) + 0.587f * (c shr 8 and 255) + 0.114f * (c and 255)

    private fun smooth(w: Int, h: Int, v: ShortArray, levels: Int, strength: Float, leave: Float, crisp: FloatArray) {
        val sum = IntArray(w * h)
        var now = v.copyOf()
        for (level in 0 until levels) {
            val gap = 1 shl level
            if (gap * 4 >= minOf(w, h)) break
            val coarse = blur(w, h, now, gap)
            val was = now
            fun detail(x: Int, y: Int): Int { val i = y * w + x; return was[i] - coarse[i] }
            // Most of a picture is plain, so its weaker detail is mostly grain. Capped, so a busy one isn't mistaken for a grainy one.
            val seen = LongArray(1024)
            for (y in 0 until h step 3) for (x in y % 5 until w step 5) seen[abs(detail(x, y)).coerceAtMost(1023)]++
            val grain = (quantile(seen, 0.35) / 0.4538).coerceAtMost(7.0 * FINE / gap.coerceAtMost(2)).toFloat()
            val limit = (grain * strength).let { it * it }
            val extra = crisp[level]
            rows(h) { y ->
                val up = maxOf(0, y - gap); val dn = minOf(h - 1, y + gap)
                for (x in 0 until w) {
                    val l = maxOf(0, x - gap); val r = minOf(w - 1, x + gap)
                    fun sq(a: Int, b: Int): Float { val d = detail(a, b).toFloat(); return d * d }
                    val here = detail(x, y)
                    val power = (sq(l, up) + sq(x, up) + sq(r, up) + sq(l, y) + here.toFloat() * here + sq(r, y) + sq(l, dn) + sq(x, dn) + sq(r, dn)) / 9
                    val real = if (power <= limit) 0f else (power - limit) / power
                    val gain = maxOf(leave, real) + extra * real * real
                    sum[y * w + x] += (here * gain).roundToInt()
                }
            }
            now = coarse
        }
        val rest = now
        rows(h) { y -> for (i in y * w until (y + 1) * w) v[i] = (sum[i] + rest[i]).toShort() }
    }

    private fun blur(w: Int, h: Int, v: ShortArray, gap: Int): ShortArray {
        val side = ShortArray(w * h); val out = ShortArray(w * h)
        rows(h) { y ->
            for (x in 0 until w) {
                var s = 8
                for (k in -2..2) s += SPREAD[k + 2] * v[y * w + (x + k * gap).coerceIn(0, w - 1)]
                side[y * w + x] = (s shr 4).toShort()
            }
        }
        rows(h) { y ->
            for (x in 0 until w) {
                var s = 8
                for (k in -2..2) s += SPREAD[k + 2] * side[(y + k * gap).coerceIn(0, h - 1) * w + x]
                out[y * w + x] = (s shr 4).toShort()
            }
        }
        return out
    }

    /** The value that [share] of everything counted in [seen] sits below, placed inside its step for a finer answer. */
    private fun quantile(seen: LongArray, share: Double): Double {
        val goal = seen.sum() * share
        var below = 0L
        for (i in seen.indices) {
            if (below + seen[i] >= goal && seen[i] > 0) return if (i == 0) 0.5 * (goal / seen[0]) else i - 0.5 + (goal - below) / seen[i]
            below += seen[i]
        }
        return 0.0
    }
}
