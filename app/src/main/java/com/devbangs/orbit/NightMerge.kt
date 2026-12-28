package com.devbangs.orbit

import java.util.stream.IntStream
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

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

    /**
     * A merged picture, and how strong the grain left in it is: known from how the shots differ, so detail can't be
     * mistaken for it. [thin] says, for each 16 by 16 part, how much grainier it is than the rest, because fewer shots
     * reached it: the edges, and whatever moved.
     */
    class Merged(val pixels: IntArray, val grain: Float?, val thin: FloatArray? = null)

    /** One shot. Handed out a few rows at a time, so a full size one never has to be copied whole. */
    interface Shot : AutoCloseable {
        fun rows(top: Int, count: Int, into: IntArray)
        override fun close() = Unit
    }

    private const val BAND = 32
    private const val PART = 16

    private class Grey(val w: Int, val h: Int, val v: ByteArray) {
        fun at(x: Int, y: Int): Int = v[y * w + x].toInt() and 0xFF
    }

    /** How far each part of a shot has to move to sit on top of the reference shot. */
    private class Shift(val across: Int, val down: Int, val dx: IntArray, val dy: IntArray)

    private inline fun rows(count: Int, crossinline work: (Int) -> Unit) {
        IntStream.range(0, count).parallel().forEach { work(it) }
    }

    /**
     * Merges [count] shots onto shot [lead], which should be the sharpest. [open] is asked for one shot at a time and
     * each is closed before the next.
     */
    fun merge(w: Int, h: Int, count: Int, lead: Int = 0, open: (Int) -> Shot): Merged {
        require(count > 0)
        if (count == 1) return Merged(IntArray(w * h).also { all -> open(lead).use { it.rows(0, h, all) } }, null)
        val r = ShortArray(w * h); val g = ShortArray(w * h); val b = ShortArray(w * h)
        val weight = ByteArray(w * h)
        val base = ByteArray(w * h); val tint = ByteArray(w * h)
        open(lead).use { shot ->
            bands(h) { top, rows ->
                val p = IntArray(w * rows)
                shot.rows(top, rows, p)
                for (k in p.indices) {
                    val i = top * w + k; val c = p[k]
                    val cr = c shr 16 and 255; val cg = c shr 8 and 255; val cb = c and 255
                    r[i] = (cr * FULL).toShort(); g[i] = (cg * FULL).toShort(); b[i] = (cb * FULL).toShort()
                    weight[i] = FULL.toByte()
                    base[i] = (cr * 77 + cg * 150 + cb * 29 shr 8).toByte()
                    tint[i] = (128 + (cr - cb) / 2).toByte()
                }
            }
        }
        val basePyramid = pyramid(Grey(w, h, base))
        val baseSoft = soften(basePyramid[0])
        val baseTint = soften(Grey(w, h, tint))
        val shotGrey = ByteArray(w * h)
        var grain = 0.0
        for (n in 0 until count) {
            if (n == lead) continue
            open(n).use { shot ->
                bands(h) { top, rows ->
                    val p = IntArray(w * rows)
                    shot.rows(top, rows, p)
                    for (k in p.indices) {
                        val i = top * w + k; val c = p[k]
                        val cr = c shr 16 and 255; val cb = c and 255
                        shotGrey[i] = (cr * 77 + (c shr 8 and 255) * 150 + cb * 29 shr 8).toByte()
                        tint[i] = (128 + (cr - cb) / 2).toByte()
                    }
                }
                val shotPyramid = pyramid(Grey(w, h, shotGrey))
                val shift = align(basePyramid, shotPyramid)
                val shotSoft = soften(shotPyramid[0])
                val shotTint = soften(Grey(w, h, tint))
                val apart = apart(baseSoft, shotSoft, shift)
                grain += apart / (count - 1)
                val trust = trust(apart)
                val trustTint = trust(apart(baseTint, shotTint, shift))
                bands(h) { top, rows ->
                    // The rows of the other shot this band can reach, wherever its tiles moved to.
                    val near = maxOf(0, top / TILE - 1) * shift.across until minOf(shift.down, (top + rows) / TILE + 2) * shift.across
                    val from = (top + near.minOf { shift.dy[it] }).coerceIn(0, h)
                    val to = (top + rows + near.maxOf { shift.dy[it] }).coerceIn(from, h)
                    val p = IntArray(w * (to - from))
                    if (p.isNotEmpty()) shot.rows(from, to - from, p)
                    for (y in top until top + rows) eachMoved(w, h, y, shift) { x, sx, sy ->
                        val i = y * w + x
                        val t = minOf(trust[abs(baseSoft.at(x, y) - shotSoft.at(sx, sy))], trustTint[abs(baseTint.at(x, y) - shotTint.at(sx, sy))])
                        if (t > 0) {
                            val c = p[(sy - from) * w + sx]
                            r[i] = (r[i] + (c shr 16 and 255) * t).toShort()
                            g[i] = (g[i] + (c shr 8 and 255) * t).toShort()
                            b[i] = (b[i] + (c and 255) * t).toShort()
                            weight[i] = (weight[i] + t).toByte()
                        }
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
        // Two grainy shots differ by more than either one's grain, and merging has already averaged most of it away.
        val across = (w + PART - 1) / PART; val down = (h + PART - 1) / PART
        val thin = FloatArray(across * down)
        rows(down) { py ->
            for (px in 0 until across) {
                var sum = 0; var n = 0
                for (y in py * PART until minOf(h, (py + 1) * PART) step 3) for (x in px * PART until minOf(w, (px + 1) * PART) step 3) { sum += weight[y * w + x]; n++ }
                thin[py * across + px] = sqrt(count * FULL.toFloat() * n / sum).coerceIn(1f, 2.5f)
            }
        }
        return Merged(out, (grain / sqrt(2.0) / sqrt(count.toDouble())).toFloat(), thin)
    }

    private inline fun bands(h: Int, crossinline work: (top: Int, rows: Int) -> Unit) =
        rows((h + BAND - 1) / BAND) { n -> work(n * BAND, minOf(BAND, h - n * BAND)) }

    /** How far two shots differ where nothing moved, which is their grain. */
    private fun apart(base: Grey, shot: Grey, shift: Shift): Double {
        val seen = LongArray(256)
        for (y in 2 until base.h step 5) eachMoved(base.w, base.h, y, shift) { x, sx, sy ->
            if (x % 5 == 0) seen[abs(base.at(x, y) - shot.at(sx, sy))]++
        }
        return (quantile(seen, 0.5) / 0.6745).coerceAtMost(6.0)
    }

    /** How much to believe a pixel, by how much it differs from the leading shot. More than the [grain] explains means something moved. */
    private fun trust(grain: Double): IntArray {
        val g = grain.coerceAtLeast(1.0)
        return IntArray(256) { d -> (FULL * (5 * g - d) / (3 * g)).roundToInt().coerceIn(0, FULL) }
    }

    /** Where every pixel of row [y] sits in the other shot, sliding smoothly from tile to tile. */
    private inline fun eachMoved(w: Int, h: Int, y: Int, s: Shift, use: (x: Int, sx: Int, sy: Int) -> Unit) {
        val fy = ((y - TILE / 2f) / TILE).coerceIn(0f, s.down - 1f)
        val top = fy.toInt().coerceAtMost(s.down - 1)
        val low = (top + 1).coerceAtMost(s.down - 1)
        val ky = fy - top
        var start = 0
        while (start < w) {
            val end = minOf(w, start + 8)
            val fx = ((start + 3.5f - TILE / 2f) / TILE).coerceIn(0f, s.across - 1f)
            val left = fx.toInt().coerceAtMost(s.across - 1)
            val right = (left + 1).coerceAtMost(s.across - 1)
            val kx = fx - left
            val mx = between(s.dx, s.across, left, right, top, low, kx, ky)
            val sy = y + between(s.dy, s.across, left, right, top, low, kx, ky)
            if (sy in 0 until h) for (x in maxOf(start, -mx) until minOf(end, w - mx)) use(x, x + mx, sy)
            start = end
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

    /** Edge strength, to find the shot that shook least. Give it small copies, where grain counts for little and shake still shows. */
    fun sharpness(w: Int, h: Int, p: IntArray): Double {
        val s = Grey(w, h, ByteArray(w * h) { lightOf(p[it]).roundToInt().toByte() })
        var sum = 0.0
        for (y in 1 until s.h - 1 step 2) for (x in 1 until s.w - 1 step 2) {
            val d = (4 * s.at(x, y) - s.at(x - 1, y) - s.at(x + 1, y) - s.at(x, y - 1) - s.at(x, y + 1)).toDouble()
            sum += d * d
        }
        return sum
    }

    // ─────────────── Cleaning one picture ───────────────

    private const val FINE = 16 // sixteenths of a brightness step
    private const val OUTLINE = 15f * FINE
    private val SPREAD = intArrayOf(1, 4, 6, 4, 1)

    /** How much of the grain measured between shots shows up as fine, medium and coarse detail. */
    private val SHARE = floatArrayOf(2.0f, 1.0f, 0.5f, 0.3f, 0.2f)

    /**
     * Takes the grain that is left out of [p], in place, and makes real edges a little crisper. The picture is split
     * into fine, medium and coarse detail. In each, detail no stronger than the grain is turned down and detail
     * clearly stronger is kept, so plain walls go smooth and edges stay. [grain] is what merging measured. Without
     * it, grain is guessed from the picture, which costs some fine texture.
     */
    fun clean(w: Int, h: Int, p: IntArray, grain: Float? = null, thin: FloatArray? = null) {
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
        for (plane in listOf(blue, red)) dropSpecks(cw, ch, plane)
        if (grain != null) dropSpecks(w, h, light)
        // In near black only the grain of colour is seen, so it fades. The darkest skin is well above this.
        rows(ch) { y ->
            for (x in 0 until cw) {
                val l = light[minOf(h - 1, 2 * y) * w + minOf(w - 1, 2 * x)].toFloat() / FINE
                val keep = 0.4f + 0.6f * ((l - 6) / 18).coerceIn(0f, 1f)
                blue[y * cw + x] = (blue[y * cw + x] * keep).roundToInt().toShort()
                red[y * cw + x] = (red[y * cw + x] * keep).roundToInt().toShort()
            }
        }
        smooth(w, h, light, levels = 4, strength = 1.3f, leave = 0.32f, crisp = if (grain == null) floatArrayOf(0.35f, 0.25f, 0f, 0f) else floatArrayOf(0.9f, 1.7f, 0.2f, 0f), known = grain, thin = thin, part = PART)
        val none = FloatArray(5)
        smooth(cw, ch, blue, levels = 5, strength = 2.1f, leave = 0f, crisp = none, thin = thin, part = PART / 2)
        smooth(cw, ch, red, levels = 5, strength = 2.1f, leave = 0f, crisp = none, thin = thin, part = PART / 2)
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

    /**
     * Takes some of the lamp's colour out of a dim photo, in place. Pale walls and paper show what colour the light is,
     * so only light, nearly grey areas are asked, and there have to be plenty of them. Skin is too colourful to count.
     * It goes part of the way and no further than a few percent: a warm room should still feel warm.
     */
    fun neutral(p: IntArray) {
        val seen = LongArray(256)
        for (i in p.indices step 7) seen[lightOf(p[i]).roundToInt().coerceIn(0, 255)]++
        val from = quantile(seen, 0.6)
        var r = 0L; var g = 0L; var b = 0L; var n = 0; var all = 0
        for (i in p.indices step 7) {
            val c = p[i]
            if (lightOf(c) < from) continue
            all++
            val cr = c shr 16 and 255; val cg = c shr 8 and 255; val cb = c and 255
            val most = maxOf(cr, cg, cb)
            if (most > 250 || most - minOf(cr, cg, cb) > most * 0.22f) continue
            r += cr; g += cg; b += cb; n++
        }
        if (all == 0 || n < all * 0.25) return
        val grey = (r + g + b) / 3f
        fun fix(c: Long) = (1 + (grey / maxOf(1L, c) - 1) * 0.3f).coerceIn(0.92f, 1.08f)
        val kr = fix(r) - 1; val kg = fix(g) - 1; val kb = fix(b) - 1
        // Shadows are lit by what bounces round the room, not by the lamp, and turn blue if they are corrected too.
        val much = FloatArray(256) { ((it - 50) / 100f).coerceIn(0f, 1f) }
        val row = 4096
        rows((p.size + row - 1) / row) { y ->
            for (i in y * row until minOf(p.size, (y + 1) * row)) {
                val c = p[i]
                val k = much[lightOf(c).roundToInt().coerceIn(0, 255)]
                if (k > 0f) p[i] = (255 shl 24) or (byte((c shr 16 and 255) * (1 + kr * k)) shl 16) or (byte((c shr 8 and 255) * (1 + kg * k)) shl 8) or byte((c and 255) * (1 + kb * k))
            }
        }
    }

    /** How bright the lighter parts of a dim scene end up, from 0 to 1. Matched to a phone's own camera in the same room. */
    private const val LIFT_TO = 0.64f
    private const val MOST_LIFT = 1.6f

    /** How much more the shadows of a dim scene come up than its walls. */
    private const val SHADOWS = 0.27f
    private const val KEEP_COLOUR = 0.85f

    /**
     * Brings a dim photo up to a normal brightness, in place, now that there is no grain to bring up with it. Blacks
     * stay black, so it doesn't turn to fog, and nothing burns out. Colours keep nearly all of their strength, and a
     * photo that is bright enough already isn't touched.
     */
    fun brighten(p: IntArray) {
        val seen = LongArray(256)
        for (i in p.indices step 7) seen[lightOf(p[i]).roundToInt().coerceIn(0, 255)]++
        val light = (quantile(seen, 0.85) / 255).toFloat().coerceIn(0.02f, 0.98f)
        val lift = (LIFT_TO * (1 - light) / (light * (1 - LIFT_TO))).coerceIn(1f, MOST_LIFT)
        // A scene with bright walls has its shadows on purpose.
        val shadows = SHADOWS * ((0.82f - light) / 0.12f).coerceIn(0f, 1f)
        if (lift <= 1.03f && shadows <= 0.03f) return
        // Dark places are lifted less. How dark a place is comes from its light, not from each colour on its own:
        // that would leave the blue behind and turn dark skin red.
        val gain = FloatArray(256) { n ->
            val v = n / 255f
            fun rise(from: Float, to: Float): Float { val t = ((v - from) / (to - from)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }
            // Black stays black, dark things come up most, and light ones hardly at all.
            1 + (lift - 1) * rise(0f, 0.3f) + shadows * rise(0.02f, 0.14f) * (1 - rise(0.35f, 0.7f))
        }
        fun curve(c: Int, g: Float): Int { val v = c / 255f; return byte(255 * v * g / (1 + (g - 1) * v)) }
        val chunk = 65_536
        rows((p.size + chunk - 1) / chunk) { c ->
            for (i in c * chunk until minOf(p.size, (c + 1) * chunk)) {
                val v = p[i]
                val l = lightOf(v)
                val g = gain[l.roundToInt().coerceIn(0, 255)]
                if (g == 1f) continue
                val r = v shr 16 and 255; val gr = v shr 8 and 255; val b = v and 255
                // Lifting each colour alone fades it, as red cloth washed too often. Lifting them together keeps it.
                val together = minOf(curve(l.roundToInt(), g) / maxOf(l, 1f), 255f / maxOf(r, gr, b, 1))
                fun both(c: Int) = byte(curve(c, g) * (1 - KEEP_COLOUR) + c * together * KEEP_COLOUR)
                p[i] = (255 shl 24) or (both(r) shl 16) or (both(gr) shl 8) or both(b)
            }
        }
    }

    private fun byte(v: Float) = v.roundToInt().coerceIn(0, 255)
    private fun lightOf(c: Int) = 0.299f * (c shr 16 and 255) + 0.587f * (c shr 8 and 255) + 0.114f * (c and 255)

    /** Cameras have a few stuck pixels that always show one colour. One that stands out from everything round it is brought back in line. */
    private fun dropSpecks(w: Int, h: Int, v: ShortArray) {
        val was = v.copyOf()
        rows(h) { y ->
            for (x in 0 until w) {
                val i = y * w + x
                var least = Short.MAX_VALUE; var most = Short.MIN_VALUE
                for (ny in maxOf(0, y - 1)..minOf(h - 1, y + 1)) for (nx in maxOf(0, x - 1)..minOf(w - 1, x + 1)) if (ny != y || nx != x) {
                    val near = was[ny * w + nx]
                    if (near < least) least = near
                    if (near > most) most = near
                }
                v[i] = was[i].coerceIn(least, most)
            }
        }
    }

    private fun smooth(w: Int, h: Int, v: ShortArray, levels: Int, strength: Float, leave: Float, crisp: FloatArray, known: Float? = null, thin: FloatArray? = null, part: Int = PART) {
        val across = (w + part - 1) / part

        val sum = IntArray(w * h)
        var now = v
        for (level in 0 until levels) {
            val gap = 1 shl level
            if (gap * 4 >= minOf(w, h)) break
            val coarse = blur(w, h, now, gap)
            val was = now
            fun detail(x: Int, y: Int): Int { val i = y * w + x; return was[i] - coarse[i] }
            // Most of a picture is plain, so its weaker detail is mostly grain. Capped, so a busy one isn't mistaken for a grainy one.
            val seen = LongArray(1024)
            for (y in 0 until h step 3) for (x in y % 5 until w step 5) seen[abs(detail(x, y)).coerceAtMost(1023)]++
            val most = if (known != null) known * SHARE[level] * FINE.toDouble() else 7.0 * FINE / gap.coerceAtMost(2)
            val grain = (quantile(seen, 0.35) / 0.4538).coerceAtMost(most).toFloat()
            val limit = (grain * strength).let { it * it }
            val extra = crisp[level]
            rows(h) { y ->
                val up = maxOf(0, y - gap); val dn = minOf(h - 1, y + gap)
                for (x in 0 until w) {
                    val l = maxOf(0, x - gap); val r = minOf(w - 1, x + gap)
                    fun sq(a: Int, b: Int): Float { val d = detail(a, b).toFloat(); return d * d }
                    val here = detail(x, y)
                    val power = (sq(l, up) + sq(x, up) + sq(r, up) + sq(l, y) + here.toFloat() * here + sq(r, y) + sq(l, dn) + sq(x, dn) + sq(r, dn) +
                        sq(maxOf(0, x - 2 * gap), y) + sq(minOf(w - 1, x + 2 * gap), y) + sq(x, maxOf(0, y - 2 * gap)) + sq(x, minOf(h - 1, y + 2 * gap))) / 13
                    // Where fewer shots were merged, more of what looks like detail is grain.
                    val most = if (thin == null) limit else thin[y / part * across + x / part].let { limit * it * it }
                    val real = if (power <= most) 0f else (power - most) / power
                    // Only what is surely an edge is made crisper, or leftover grain would turn into specks.
                    val gain = maxOf(leave, real) + extra * real * real * real * real
                    // A little more edge is crisp, a lot is an outline.
                    val more = (here * (gain - 1)).coerceIn(-OUTLINE, OUTLINE)
                    sum[y * w + x] += (if (gain > 1) here + more else here * gain).roundToInt()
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
