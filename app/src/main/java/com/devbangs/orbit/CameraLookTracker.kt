package com.devbangs.orbit

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.ByteBufferExtractor
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.google.mediapipe.tasks.vision.imagesegmenter.ImageSegmenter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Face landmarks and a person mask, kept off the camera thread so a late model never drops a frame. */
internal class CameraLookTracker(context: Context) {
    private val app = context.applicationContext
    private val worker = Executors.newSingleThreadExecutor()
    private val busy = AtomicBoolean(false)
    private var faces: FaceLandmarker? = null
    private var people: ImageSegmenter? = null
    private var lastFaceMs = 0L
    private var lastPersonMs = 0L
    @Volatile var face: List<Pair<Float, Float>>? = null
        private set
    @Volatile var shades: FaceAnchor? = null
        private set
    @Volatile var oval: FloatArray? = null
        private set
    @Volatile var mask: ByteBuffer? = null
        private set
    @Volatile var maskW = 0
        private set
    @Volatile var maskH = 0
        private set
    @Volatile var lastCostMs = 0L
        private set
    private var frames = 0

    fun prepare() {
        worker.execute {
            faces = runCatching {
                FaceLandmarker.createFromOptions(
                    app,
                    FaceLandmarker.FaceLandmarkerOptions.builder()
                        .setBaseOptions(BaseOptions.builder().setModelAssetPath("face_landmarker.task").build())
                        .setRunningMode(RunningMode.VIDEO)
                        .setNumFaces(1)
                        .build()
                )
            }.getOrNull()
            people = runCatching {
                ImageSegmenter.createFromOptions(
                    app,
                    ImageSegmenter.ImageSegmenterOptions.builder()
                        .setBaseOptions(BaseOptions.builder().setModelAssetPath("selfie_segmenter.tflite").build())
                        .setRunningMode(RunningMode.VIDEO)
                        .setOutputCategoryMask(false)
                        .setOutputConfidenceMasks(true)
                        .build()
                )
            }.getOrNull()
        }
    }

    fun submit(bitmap: Bitmap, look: CameraLook, rotationDegrees: Int) {
        if (!look.needsFace && !look.needsPerson) {
            bitmap.recycle()
            return
        }
        frames++
        if (look.needsPerson && frames % CameraLookMath.segmentEvery(lastCostMs) != 0 && face != null) {
            bitmap.recycle()
            return
        }
        if (!busy.compareAndSet(false, true)) {
            bitmap.recycle()
            return
        }
        worker.execute {
            val began = SystemClock.uptimeMillis()
            try {
                val upright = rotate(bitmap, rotationDegrees)
                val image = BitmapImageBuilder(upright).build()
                if (look.needsFace) {
                    val stamp = nextStamp(lastFaceMs).also { lastFaceMs = it }
                    val result = faces?.detectForVideo(image, stamp)
                    val raw = result?.faceLandmarks()?.firstOrNull()?.map { it.x() to it.y() }
                    val mapped = raw?.map { CameraLookMath.unrotate(it.first, it.second, rotationDegrees) }
                    face = mapped
                    shades = mapped?.let { CameraLookMath.sunglasses(it) }
                    oval = mapped?.let { CameraLookMath.faceOval(it) }
                }
                if (look.needsPerson) {
                    val stamp = nextStamp(lastPersonMs).also { lastPersonMs = it }
                    val result = people?.segmentForVideo(image, stamp)
                    val masks = result?.confidenceMasks()?.orElse(null).orEmpty()
                    // Selfie models put the person in the last confidence mask when there are two.
                    val confidence = if (masks.size > 1) masks.last() else masks.firstOrNull()
                    if (confidence != null) {
                        mask = personMask(confidence)
                        maskW = confidence.width
                        maskH = confidence.height
                    }
                }
                if (upright !== bitmap) upright.recycle()
            } catch (_: Exception) {
                // A missed frame keeps the last mask or face, which is better than a hitch.
            } finally {
                bitmap.recycle()
                lastCostMs = SystemClock.uptimeMillis() - began
                busy.set(false)
            }
        }
    }

    fun release() {
        worker.execute {
            runCatching { faces?.close() }
            runCatching { people?.close() }
            faces = null
            people = null
        }
        worker.shutdown()
    }

    private fun nextStamp(last: Long): Long {
        val now = SystemClock.uptimeMillis()
        return if (now <= last) last + 1 else now
    }

    private fun personMask(image: MPImage): ByteBuffer {
        val src = ByteBufferExtractor.extract(image).duplicate().order(ByteOrder.nativeOrder())
        src.rewind()
        val format = image.containedImageProperties.firstOrNull()?.imageFormat
        val out = ByteBuffer.allocateDirect(image.width * image.height)
        if (format == MPImage.IMAGE_FORMAT_VEC32F1) {
            val floats = src.asFloatBuffer()
            while (floats.hasRemaining() && out.hasRemaining()) {
                out.put((floats.get().coerceIn(0f, 1f) * 255f).toInt().toByte())
            }
        } else {
            val n = minOf(src.remaining(), out.capacity())
            val bytes = ByteArray(n)
            src.get(bytes)
            out.put(bytes)
        }
        out.rewind()
        return out
    }

    private fun rotate(bitmap: Bitmap, degrees: Int): Bitmap {
        val turn = (degrees % 360 + 360) % 360
        if (turn == 0) return bitmap
        val matrix = android.graphics.Matrix().apply { postRotate(turn.toFloat()) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }
}
