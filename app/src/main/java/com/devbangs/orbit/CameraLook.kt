package com.devbangs.orbit

import kotlin.math.atan2
import kotlin.math.hypot

/** The first pack of camera looks. [None] leaves the picture as the lens saw it. */
internal enum class CameraLook(
    val id: String,
    val needsFace: Boolean,
    val needsPerson: Boolean,
) {
    None("none", needsFace = false, needsPerson = false),
    Warm("warm", needsFace = false, needsPerson = false),
    Mono("mono", needsFace = false, needsPerson = false),
    Smooth("smooth", needsFace = true, needsPerson = false),
    BlurBg("blur", needsFace = false, needsPerson = true),
    Shades("shades", needsFace = true, needsPerson = false);

    companion object {
        val pack: List<CameraLook> = entries.toList()
        fun fromId(id: String): CameraLook = entries.firstOrNull { it.id == id } ?: None
    }
}

/** Which look is on. Changing it never restarts the camera, so a take can switch looks mid-clip. */
internal class CameraLookPick(start: CameraLook = CameraLook.None) {
    var current: CameraLook = start
        private set

    fun select(look: CameraLook) {
        current = look
    }

    fun swipe(steps: Int) {
        if (steps == 0) return
        val i = CameraLook.pack.indexOf(current).coerceAtLeast(0)
        val n = CameraLook.pack.size
        current = CameraLook.pack[((i + steps) % n + n) % n]
    }
}

/** Eyes in 0..1 picture space, used to sit the sunglasses on a face. */
internal data class FaceAnchor(
    val leftX: Float,
    val leftY: Float,
    val rightX: Float,
    val rightY: Float,
) {
    val midX: Float get() = (leftX + rightX) * 0.5f
    val midY: Float get() = (leftY + rightY) * 0.5f
    val span: Float get() = hypot((rightX - leftX).toDouble(), (rightY - leftY).toDouble()).toFloat()
    val angleDeg: Float get() = Math.toDegrees(atan2((rightY - leftY).toDouble(), (rightX - leftX).toDouble())).toFloat()
}

internal object CameraLookMath {
    /** Outer corners of the eyes in MediaPipe's 478-point face. */
    const val LEFT_EYE = 33
    const val RIGHT_EYE = 263
    const val FOREHEAD = 10
    const val CHIN = 152

    fun sunglasses(landmarks: List<Pair<Float, Float>>): FaceAnchor? {
        if (landmarks.size <= RIGHT_EYE) return null
        val left = landmarks[LEFT_EYE]
        val right = landmarks[RIGHT_EYE]
        val anchor = FaceAnchor(left.first, left.second, right.first, right.second)
        return anchor.takeIf { it.span > 0.02f }
    }

    /** Face oval from forehead, chin and the two eye corners, padded so hair and jaw stay covered. */
    fun faceOval(landmarks: List<Pair<Float, Float>>): FloatArray? {
        if (landmarks.size <= CHIN) return null
        val eye = sunglasses(landmarks) ?: return null
        val top = landmarks[FOREHEAD]
        val chin = landmarks[CHIN]
        val cx = (eye.midX + top.first + chin.first) / 3f
        val cy = (eye.midY + top.second + chin.second) / 3f
        val rx = (eye.span * 1.15f).coerceAtLeast(0.08f)
        val ry = (hypot((chin.first - top.first).toDouble(), (chin.second - top.second).toDouble()).toFloat() * 0.62f).coerceAtLeast(0.10f)
        return floatArrayOf(cx, cy, rx, ry)
    }

    /** Smaller copies when a frame is late, so tracking never holds the camera. */
    fun trackSide(costMs: Long): Int = when {
        costMs > 36L -> 128
        costMs > 24L -> 160
        else -> 192
    }

    fun segmentEvery(costMs: Long): Int = if (costMs > 28L) 3 else 2

    /** Cheap skin test in YCbCr, used when a face oval is missing. */
    fun skin(r: Int, g: Int, b: Int): Boolean {
        val y = (77 * r + 150 * g + 29 * b) shr 8
        val cb = 128 + ((-43 * r - 85 * g + 128 * b) shr 8)
        val cr = 128 + ((128 * r - 107 * g - 21 * b) shr 8)
        return y in 40..230 && cb in 77..135 && cr in 133..180
    }

    fun rotate(x: Float, y: Float, degrees: Int): Pair<Float, Float> = when ((degrees % 360 + 360) % 360) {
        90 -> y to (1f - x)
        180 -> (1f - x) to (1f - y)
        270 -> (1f - y) to x
        else -> x to y
    }

    fun unrotate(x: Float, y: Float, degrees: Int): Pair<Float, Float> = rotate(x, y, (360 - ((degrees % 360 + 360) % 360)) % 360)
}
