package com.devbangs.orbit

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.opengl.GLES20
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import kotlin.math.abs
import kotlin.math.sqrt

/** Measures how grainy a video is, to decide whether to clean it and how hard. */
internal object VideoGrain {
    /** Below this, a video is clean enough that touching it would only cost detail. */
    const val WORTH_IT = 1.6f

    /**
     * Strength of the grain in one picture, in steps of brightness out of 255. It looks at the plainest fifth of the
     * picture, because there anything that isn't smooth is grain. Pictures are ARGB, row by row.
     */
    fun of(w: Int, h: Int, p: IntArray): Float {
        val size = 16
        val found = ArrayList<Float>()
        val light = IntArray(w * h) { val c = p[it]; ((c shr 16 and 255) * 77 + (c shr 8 and 255) * 150 + (c and 255) * 29) shr 8 }
        for (top in 1..h - size - 1 step size * 2) for (left in 1..w - size - 1 step size * 2) {
            var sum = 0.0; var mean = 0
            for (y in top until top + size) for (x in left until left + size) {
                val i = y * w + x
                // The pixel against those round it, which leaves out slow changes such as shadows.
                val d = light[i] - (light[i - 1] + light[i + 1] + light[i - w] + light[i + w]) / 4.0
                sum += d * d; mean += light[i]
            }
            // Black and white hide their grain.
            if (mean / (size * size) in 20..235) found += sqrt(sum / (size * size)).toFloat()
        }
        if (found.size < 10) return 0f
        found.sort()
        return found[found.size / 5]
    }

    /** The typical grain of a video, from three moments. Never call it on the main thread. */
    fun of(context: Context, video: Uri, durationMs: Long): Float {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(context, video)
            listOf(0.2, 0.5, 0.8).mapNotNull { at -> r.getFrameAtTime((durationMs * 1000 * at).toLong(), MediaMetadataRetriever.OPTION_CLOSEST) }
                .map { f -> of(f.width, f.height, IntArray(f.width * f.height).also { f.getPixels(it, 0, f.width, 0, 0, f.width, f.height) }).also { _ -> f.recycle() } }
                .sorted().let { if (it.isEmpty()) 0f else it[it.size / 2] }
        } catch (_: Exception) {
            0f
        } finally {
            runCatching { r.release() }
        }
    }

    /** Whether Orbit's own camera filmed this. Videos made elsewhere are posted as their maker left them. */
    fun filmedHere(context: Context, video: Uri): Boolean = runCatching {
        context.contentResolver.query(video, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { it.moveToFirst() && it.getString(0).orEmpty().startsWith("orbit_") }
    }.getOrNull() == true

    /** Whether a cleaned video still looks like the one it came from. A phone's graphics can go wrong without saying so. */
    fun looksRight(context: Context, before: Uri, after: Uri, startMs: Long, keptMs: Long, middleMs: Long = keptMs / 2): Boolean {
        fun light(video: Uri, ms: Long): Double? {
            val r = MediaMetadataRetriever()
            return try {
                r.setDataSource(context, video)
                val f = r.getFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST) ?: return null
                val s = Bitmap.createScaledBitmap(f, 16, 16, true)
                (0 until 256).sumOf { i -> s.getPixel(i % 16, i / 16).let { (it shr 16 and 255) + (it shr 8 and 255) + (it and 255) } / 768.0 }
            } catch (_: Exception) {
                null
            } finally {
                runCatching { r.release() }
            }
        }
        val was = light(before, startMs + keptMs / 2) ?: return false
        val now = light(after, middleMs) ?: return false
        return abs(was - now) < 40
    }
}

/** Takes grain out of a video as it is being made. [grain] comes from [VideoGrain]. See [VideoCleanShaders] for how. */
@OptIn(UnstableApi::class)
internal class VideoClean(private val grain: Float) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram = Cleaner((grain * PER_STEP / 255f).coerceIn(0.008f, 0.05f))

    companion object {
        /** From grain as measured to how far apart two frames may be and still be the same thing. Tuned on a grainy, shaky film made from a real room. */
        const val PER_STEP = 2.0f
    }

    private class Cleaner(private val grain: Float) : BaseGlShaderProgram(/* useHighPrecisionColorComponents= */ false, /* texturePoolCapacity= */ 1) {
        private class Layer(val w: Int, val h: Int) {
            val texture = GlUtil.createTexture(w, h, false)
            val frame = GlUtil.createFboForTexture(texture)
            fun delete() { GlUtil.deleteFbo(frame); GlUtil.deleteTexture(texture) }
        }

        private val programs = HashMap<String, GlProgram>()
        private var layers = emptyList<Layer>()
        private var size = floatArrayOf(0f, 0f)
        private var count = 0

        override fun configure(inputWidth: Int, inputHeight: Int): Size {
            try {
                layers.forEach { it.delete() }
                fun part(of: Int) = Layer((inputWidth + of - 1) / of, (inputHeight + of - 1) / of)
                layers = listOf(Layer(inputWidth, inputHeight), Layer(inputWidth, inputHeight), part(4), part(4), part(16), part(16), part(64), part(16), part(16), part(16))
            } catch (e: GlUtil.GlException) {
                throw VideoFrameProcessingException(e)
            }
            size = floatArrayOf(inputWidth.toFloat(), inputHeight.toFloat())
            count = 0
            return Size(inputWidth, inputHeight)
        }

        override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
            try {
                val target = IntArray(1)
                GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, target, 0)
                val clean = layers[count % 2]; val before = layers[(count + 1) % 2]
                val (now4, before4, now16, before16) = layers.subList(2, 6)
                val (far, near, exact, half) = layers.subList(6, 10)
                if (count > 0) {
                    run(VideoCleanShaders.SHRINK, now4, "uPicture" to inputTexId) { setFloatUniform("uStep", 4f) }
                    run(VideoCleanShaders.SHRINK, now16, "uPicture" to now4.texture) { setFloatUniform("uStep", 16f) }
                    run(VideoCleanShaders.SHRINK, before4, "uPicture" to before.texture) { setFloatUniform("uStep", 4f) }
                    run(VideoCleanShaders.SHRINK, before16, "uPicture" to before4.texture) { setFloatUniform("uStep", 16f) }
                    run(VideoCleanShaders.FIND, far, "uNow" to now16.texture, "uBefore" to before16.texture)
                    settle(near, now4.texture, before4.texture, far, step = 4f, spread = 4f)
                    settle(exact, inputTexId, before.texture, near, step = 1f, spread = 2f)
                    settle(half, inputTexId, before.texture, exact, step = 0.5f, spread = 2f)
                }
                run(VideoCleanShaders.BLEND, clean, "uNow" to inputTexId, "uBefore" to before.texture, "uMoves" to half.texture) {
                    setFloatsUniform("uGrid", floatArrayOf(half.w.toFloat(), half.h.toFloat()))
                    setFloatUniform("uGrain", grain)
                    setFloatUniform("uFirst", if (count == 0) 1f else 0f)
                    setFloatUniform("uSeed", count * 7.3f % 31f)
                }
                run(VideoCleanShaders.FINISH, target[0], size[0].toInt(), size[1].toInt(), "uClean" to clean.texture) { setFloatUniform("uGrain", grain) }
                count++
            } catch (e: GlUtil.GlException) {
                throw VideoFrameProcessingException(e, presentationTimeUs)
            }
        }

        private fun settle(to: Layer, now: Int, before: Int, moves: Layer, step: Float, spread: Float) =
            run(VideoCleanShaders.SETTLE, to, "uNow" to now, "uBefore" to before, "uMoves" to moves.texture) {
                setFloatsUniform("uGrid", floatArrayOf(moves.w.toFloat(), moves.h.toFloat()))
                setFloatUniform("uStep", step)
                setFloatUniform("uSpread", spread)
            }

        private fun run(shader: String, to: Layer, vararg pictures: Pair<String, Int>, set: GlProgram.() -> Unit = {}) =
            run(shader, to.frame, to.w, to.h, *pictures, set = set)

        private fun run(shader: String, frame: Int, w: Int, h: Int, vararg pictures: Pair<String, Int>, set: GlProgram.() -> Unit = {}) {
            GlUtil.focusFramebufferUsingCurrentContext(frame, w, h)
            val program = programs.getOrPut(shader) {
                GlProgram(VideoCleanShaders.VERTEX, shader).apply {
                    setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
                }
            }
            program.use()
            pictures.forEachIndexed { unit, (name, texture) -> program.setSamplerTexIdUniform(name, texture, unit) }
            program.setFloatsUniform("uSize", size)
            program.set()
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GlUtil.checkGlError()
        }

        override fun flush() {
            count = 0
            super.flush()
        }

        override fun release() {
            super.release()
            try {
                layers.forEach { it.delete() }
                programs.values.forEach { it.delete() }
            } catch (e: GlUtil.GlException) {
                throw VideoFrameProcessingException(e)
            }
        }
    }
}
