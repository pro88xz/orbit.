package com.devbangs.orbit

import androidx.compose.ui.geometry.Offset
import java.nio.ByteBuffer
import kotlin.math.abs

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

/** Where the camera's picture is: whether its sides are swapped, and how far it still has to turn clockwise to stand upright. */
internal data class Standing(val swapped: Boolean, val turn: Int)

/** A face in the picture as it was seen: 0 to 1 from the left and from the top. */
internal data class FaceSpot(val leftEye: Offset, val rightEye: Offset, val forehead: Offset, val chin: Offset)

/** A face in real pixels, so a tilted one stays in proportion. [right] points from eye to eye and is one long. */
internal data class FaceShape(val eyes: Offset, val span: Float, val right: Offset, val middle: Offset, val across: Float, val along: Float)

/** What was found for one look. The mask is ready to be drawn: its first row is the lowest one. */
internal class Found(val look: CameraLook, val face: FaceSpot?, val mask: ByteBuffer?, val maskW: Int, val maskH: Int)

internal object CameraLookMath {
    /** Outer corners of the eyes, the top of the forehead and the chin in MediaPipe's 478-point face. */
    const val LEFT_EYE = 33
    const val RIGHT_EYE = 263
    const val FOREHEAD = 10
    const val CHIN = 152

    /**
     * [matrix] is the SurfaceTexture's. It already turns the picture the way the lens is built into the phone, and mirrors it
     * for the front camera. [asked] is how far CameraX wants the untouched picture turned. What is left between the two is
     * how the phone is held. Turning it the whole way again would lay every face on its side.
     */
    fun standing(matrix: FloatArray, asked: Int): Standing {
        val mirrored = matrix[4] * matrix[1] - matrix[0] * matrix[5] < 0f
        val sign = if (mirrored) -1f else 1f
        val x = matrix[0] * sign; val y = matrix[1] * sign
        val done = if (abs(x) >= abs(y)) (if (x >= 0f) 0 else 180) else if (y < 0f) 90 else 270
        val left = if (mirrored) done - asked else asked - done
        return Standing(abs(y) > abs(x), (left % 360 + 360) % 360)
    }

    /** A spot in a picture that was turned clockwise by [turn], as a spot in the picture before. */
    fun turnBack(x: Float, y: Float, turn: Int): Offset = when (turn) {
        90 -> Offset(y, 1f - x)
        180 -> Offset(1f - x, 1f - y)
        270 -> Offset(1f - y, x)
        else -> Offset(x, y)
    }

    /** Null when the eyes are so close together that it can't be a face worth dressing. */
    fun spot(points: List<Offset>, turn: Int): FaceSpot? {
        if (points.size <= RIGHT_EYE) return null
        fun at(i: Int) = turnBack(points[i].x, points[i].y, turn)
        return FaceSpot(at(LEFT_EYE), at(RIGHT_EYE), at(FOREHEAD), at(CHIN)).takeIf { (it.rightEye - it.leftEye).getDistance() > 0.02f }
    }

    fun shape(face: FaceSpot, width: Int, height: Int): FaceShape {
        fun real(o: Offset) = Offset(o.x * width, o.y * height)
        val left = real(face.leftEye); val right = real(face.rightEye); val top = real(face.forehead); val chin = real(face.chin)
        val span = (right - left).getDistance().coerceAtLeast(1f)
        return FaceShape((left + right) / 2f, span, (right - left) / span, (top + chin) / 2f, span * 0.95f, ((chin - top).getDistance() * 0.56f).coerceAtLeast(span * 0.8f))
    }

    /** The four corners of the glasses, in pixels from the top left: upper left, upper right, lower left, lower right. */
    fun glasses(face: FaceShape): List<Offset> {
        val w = face.span * GLASSES_WIDE / 2f; val h = face.span * GLASSES_WIDE * GLASSES_SHAPE / 2f
        val down = Offset(-face.right.y, face.right.x)
        return listOf(-1f to -1f, 1f to -1f, -1f to 1f, 1f to 1f).map { (x, y) -> face.eyes + face.right * (x * w) + down * (y * h) }
    }

    const val GLASSES_WIDE = 1.85f
    const val GLASSES_SHAPE = 220f / 512f

    /** The person found in a turned picture, put back the way the picture came and with its lowest row first, as the graphics want it. */
    fun mask(seen: FloatArray, width: Int, height: Int, turn: Int, out: ByteBuffer): Pair<Int, Int> {
        val swap = turn == 90 || turn == 270
        val w = if (swap) height else width; val h = if (swap) width else height
        out.clear()
        for (row in h - 1 downTo 0) for (x in 0 until w) {
            val at = when (turn) { 90 -> x * width + (width - 1 - row); 180 -> (height - 1 - row) * width + (width - 1 - x); 270 -> (height - 1 - x) * width + row; else -> row * width + x }
            out.put((seen[at].coerceIn(0f, 1f) * 255f).toInt().toByte())
        }
        out.rewind()
        return w to h
    }

    /** The longest side of the small copy that is searched. Smaller on a phone that takes long over it. */
    fun trackSide(costMs: Long): Int = when {
        costMs > 60L -> 160
        costMs > 36L -> 208
        else -> 256
    }
}
