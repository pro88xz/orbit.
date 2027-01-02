package com.devbangs.orbit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.geometry.Offset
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

/** Looks for a face or a person in small copies of the camera's picture. */
internal interface LookFinder {
    /** False while it is still busy with the last copy, so none is made for nothing. */
    val free: Boolean
    val found: Found?
    val costMs: Long
    /** Takes [small] over. Turned clockwise by [turn] it stands upright. */
    fun submit(small: Bitmap, look: CameraLook, turn: Int)
    fun release()
}

/** Away from the camera's own thread, so a slow answer never holds up a picture. */
internal class CameraLookTracker(context: Context) : LookFinder {
    private val app = context.applicationContext
    private val worker = Executors.newSingleThreadExecutor()
    private val busy = AtomicBoolean(false)
    private var lastStamp = 0L
    // One is drawn, one may be waiting, and one is written.
    private val masks = arrayOfNulls<ByteBuffer>(3)
    private var turnOf = 0
    override val free get() = !busy.get()
    @Volatile override var found: Found? = null
        private set
    @Volatile override var costMs = 0L
        private set

    // Loaded with the first look that needs them. Most people open the camera without one, and these are large.
    private val faceModel = lazy {
        runCatching {
            FaceLandmarker.createFromOptions(
            app,
            FaceLandmarker.FaceLandmarkerOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath("face_landmarker.task").build())
                .setRunningMode(RunningMode.VIDEO)
                .setNumFaces(1)
                .build()
        )
        }.onFailure { Log.w("Looks", "The face model didn't start", it) }.getOrNull()
    }
    private val personModel = lazy {
        runCatching {
            ImageSegmenter.createFromOptions(
            app,
            ImageSegmenter.ImageSegmenterOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath("selfie_segmenter.tflite").build())
                .setRunningMode(RunningMode.VIDEO)
                .setOutputCategoryMask(false)
                .setOutputConfidenceMasks(true)
                .build()
        )
        }.onFailure { Log.w("Looks", "The person model didn't start", it) }.getOrNull()
    }

    override fun submit(small: Bitmap, look: CameraLook, turn: Int) {
        if (!busy.compareAndSet(false, true)) return small.recycle()
        worker.execute {
            val began = SystemClock.uptimeMillis()
            try {
                val upright = if (turn == 0) small else Bitmap.createBitmap(small, 0, 0, small.width, small.height, Matrix().apply { postRotate(turn.toFloat()) }, true)
                val image = BitmapImageBuilder(upright).build()
                // The models insist on a time that only ever goes up.
                lastStamp = maxOf(lastStamp + 1, began)
                if (look.needsFace) faceModel.value?.let { model ->
                    val points = model.detectForVideo(image, lastStamp).faceLandmarks().firstOrNull()?.map { Offset(it.x(), it.y()) }
                    found = Found(look, points?.let { CameraLookMath.spot(it, turn) }, null, 0, 0)
                }
                if (look.needsPerson) personModel.value?.let { model ->
                    // With two masks the person is in the last one.
                    model.segmentForVideo(image, lastStamp).confidenceMasks().orElse(null)?.lastOrNull()?.let { found = person(it, look, turn) }
                }
                if (upright !== small) upright.recycle()
            } catch (_: Exception) {
                // What was found last stays. That is better than a picture that jumps.
            } finally {
                small.recycle()
                costMs = SystemClock.uptimeMillis() - began
                busy.set(false)
            }
        }
    }

    private fun person(seen: MPImage, look: CameraLook, turn: Int): Found {
        val numbers = FloatArray(seen.width * seen.height)
        ByteBufferExtractor.extract(seen, MPImage.IMAGE_FORMAT_VEC32F1).order(ByteOrder.nativeOrder()).apply { rewind() }.asFloatBuffer().get(numbers)
        turnOf = (turnOf + 1) % masks.size
        val into = masks[turnOf]?.takeIf { it.capacity() == numbers.size } ?: ByteBuffer.allocateDirect(numbers.size).also { masks[turnOf] = it }
        val (w, h) = CameraLookMath.mask(numbers, seen.width, seen.height, turn, into)
        return Found(look, null, into, w, h)
    }

    override fun release() {
        worker.execute {
            if (faceModel.isInitialized()) runCatching { faceModel.value?.close() }
            if (personModel.isInitialized()) runCatching { personModel.value?.close() }
        }
        worker.shutdown()
    }
}
