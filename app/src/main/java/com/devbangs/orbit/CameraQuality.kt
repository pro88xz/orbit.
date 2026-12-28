package com.devbangs.orbit

import android.app.ActivityManager
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Range
import android.util.Rational
import android.view.Surface
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.ViewPort
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Decides whether a scene is dim from how hard the camera is working: its light sensitivity times how long each
 * frame is held open. It takes several frames in a row to change its mind, so the camera doesn't flicker between the two.
 */
internal class SceneLight {
    var dim by mutableStateOf(false)
        private set
    private var streak = 0

    /** How much one step of extra light is worth, so asking for more of it isn't mistaken for a darker room. */
    @Volatile var step = 0f

    /** [effort] is ISO times milliseconds. A sunny street is under 100, a bright room about 3,000, a dim one over 20,000. */
    fun saw(effort: Double) {
        val other = if (dim) effort < BRIGHT else effort > DIM
        streak = if (other) streak + 1 else 0
        if (streak >= FRAMES) {
            streak = 0
            dim = !dim
        }
    }

    fun reset() {
        streak = 0
        dim = false
    }

    companion object {
        const val DIM = 20_000.0
        const val BRIGHT = 8_000.0
        const val FRAMES = 8
    }
}

internal object CameraQuality {
    /** Shots merged into one photo in dim light. More help less and less, and take longer to hold still for. */
    private const val SHOTS = 6
    /** Stops of extra light for a dim scene, measured against a phone's own camera in the same room. */
    private const val DIM_LIFT = 1.4f
    private const val PATIENCE_MS = 3_000L
    private const val MERGED_SIDE = 1440
    private const val NIGHT_SIDE = 2160

    /**
     * Starts the camera with the preview and the [output] covering the same area. A photo is exactly what fills the
     * screen. A video is always 9 by 16: a taller screen trims its sides here just as the feed does when it plays.
     */
    fun bind(
        provider: ProcessCameraProvider, owner: LifecycleOwner, lens: Int, view: PreviewView, output: UseCase,
        light: SceneLight, night: ExtensionsManager?
    ): Camera {
        val plain = CameraSelector.Builder().requireLensFacing(lens).build()
        val selector = night?.getExtensionEnabledCameraSelector(plain, ExtensionMode.NIGHT) ?: plain
        val steady = output !is ImageCapture && runCatching {
            Preview.getPreviewCapabilities(provider.getCameraInfo(plain)).isStabilizationSupported
        }.getOrDefault(false)
        fun start(steady: Boolean): Camera {
            provider.unbindAll()
            val shape = if (output is ImageCapture && view.width > 0 && view.height > 0) Rational(view.width, view.height) else Rational(9, 16)
            val group = UseCaseGroup.Builder()
                .setViewPort(ViewPort.Builder(shape, view.display?.rotation ?: Surface.ROTATION_0).build())
                .addUseCase(preview(light, steady, plainSession = night == null).also { it.setSurfaceProvider(view.surfaceProvider) })
                .addUseCase(output)
                .build()
            return provider.bindToLifecycle(owner, selector, group)
        }
        // Steadying the preview steadies the video by the same amount, so the two still match.
        return if (steady) runCatching { start(true) }.getOrElse { start(false) } else start(false)
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun preview(light: SceneLight, steady: Boolean, plainSession: Boolean): Preview {
        val builder = Preview.Builder()
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy(AspectRatio.RATIO_16_9, AspectRatioStrategy.FALLBACK_RULE_AUTO)).build()
            )
        // The phone's own night mode sets its own pace.
        if (plainSession) builder.setTargetFrameRate(Range(15, 30))
        if (steady) builder.setPreviewStabilizationEnabled(true)
        Camera2Interop.Extender(builder).setSessionCaptureCallback(object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
                val lift = (result.get(CaptureResult.CONTROL_AE_EXPOSURE_COMPENSATION) ?: 0) * light.step
                effort(result)?.let { light.saw(it / 2.0.pow(lift.toDouble())) }
            }
        })
        return builder.build()
    }

    private fun effort(result: TotalCaptureResult): Double? {
        val iso = result.get(CaptureResult.SENSOR_SENSITIVITY)
        val open = result.get(CaptureResult.SENSOR_EXPOSURE_TIME)
        if (iso != null && open != null) {
            val boost = result.get(CaptureResult.CONTROL_POST_RAW_SENSITIVITY_BOOST) ?: 100
            return iso * (boost / 100.0) * (open / 1_000_000.0)
        }
        // Simpler cameras don't say, but they do say when they would like a flash.
        return when (result.get(CaptureResult.CONTROL_AE_STATE)) {
            CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED -> SceneLight.DIM * 2
            CaptureResult.CONTROL_AE_STATE_CONVERGED -> 0.0
            else -> null
        }
    }

    /** The maker's own night mode, on phones that share it with other apps. Null on the rest. */
    suspend fun nightMode(context: Context, lens: Int): ExtensionsManager? = try {
        val provider = ready(context, ProcessCameraProvider.getInstance(context))
        ready(context, ExtensionsManager.getInstanceAsync(context, provider))
            .takeIf { it.isExtensionAvailable(CameraSelector.Builder().requireLensFacing(lens).build(), ExtensionMode.NIGHT) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private suspend fun <T> ready(context: Context, future: ListenableFuture<T>): T = suspendCancellableCoroutine { wait ->
        future.addListener({
            if (wait.isActive) runCatching { future.get() }.fold({ wait.resume(it) }, { wait.resumeWithException(it) })
        }, ContextCompat.getMainExecutor(context))
    }

    /** Dim scenes get a little more light. Bright ones are left alone, so skies and faces don't wash out. */
    fun setBrightness(camera: Camera, light: SceneLight) {
        val exposure = camera.cameraInfo.exposureState
        if (!exposure.isExposureCompensationSupported) return
        val step = exposure.exposureCompensationStep.toFloat()
        light.step = step
        val index = if (light.dim && step > 0f) (DIM_LIFT / step).roundToInt().coerceIn(0, maxOf(0, exposure.exposureCompensationRange.upper)) else 0
        if (index != exposure.exposureCompensationIndex) camera.cameraControl.setExposureCompensationIndex(index)
    }

    /** Some cameras can brighten video in the dark by themselves. It can't be on with the light. */
    fun setLowLightBoost(camera: Camera, on: Boolean) {
        if (camera.cameraInfo.isLowLightBoostSupported) camera.cameraControl.enableLowLightBoostAsync(on)
    }

    /**
     * Phones smooth each shot to hide its grain, and fine texture goes with it. Merging removes grain by itself, so
     * for those shots the phone is asked to leave the picture alone.
     */
    @OptIn(ExperimentalCamera2Interop::class)
    private suspend fun askForPlainShots(context: Context, camera: Camera, on: Boolean) {
        try {
            val options = CaptureRequestOptions.Builder()
            if (on) {
                val info = Camera2CameraInfo.from(camera.cameraInfo)
                val smoothing = info.getCameraCharacteristic(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES) ?: IntArray(0)
                val edges = info.getCameraCharacteristic(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES) ?: IntArray(0)
                listOf(CameraMetadata.NOISE_REDUCTION_MODE_MINIMAL, CameraMetadata.NOISE_REDUCTION_MODE_FAST).firstOrNull { it in smoothing }
                    ?.let { options.setCaptureRequestOption(CaptureRequest.NOISE_REDUCTION_MODE, it) }
                // The phone's own sharpening would draw outlines round the grain.
                if (CameraMetadata.EDGE_MODE_OFF in edges) options.setCaptureRequestOption(CaptureRequest.EDGE_MODE, CameraMetadata.EDGE_MODE_OFF)
            }
            ready(context, Camera2CameraControl.from(camera.cameraControl).setCaptureRequestOptions(options.build()))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Then the shots come as the phone likes them, which still works.
        }
    }

    /** Merging holds several pictures at once, which small phones don't have room for. */
    fun canMerge(context: Context): Boolean {
        val memory = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
        return !memory.isLowRamDevice && memory.memoryClass >= 192
    }

    /** Takes several photos quickly, or one in the phone's own [night] mode. Keeps the ones it got if the camera stops partway. */
    suspend fun takeShots(context: Context, camera: Camera?, capture: ImageCapture, night: Boolean): List<Bitmap> {
        if (night || camera == null) return shots(context, capture, if (night) 1 else SHOTS, if (night) NIGHT_SIDE else MERGED_SIDE)
        askForPlainShots(context, camera, true)
        try {
            return shots(context, capture, SHOTS, MERGED_SIDE)
        } finally {
            withContext(NonCancellable) { askForPlainShots(context, camera, false) }
        }
    }

    private suspend fun shots(context: Context, capture: ImageCapture, wanted: Int, side: Int): List<Bitmap> {
        val shots = mutableListOf<Bitmap>()
        val started = System.nanoTime()
        while (shots.size < wanted) {
            if (shots.size >= 3 && (System.nanoTime() - started) / 1_000_000 > PATIENCE_MS) break
            try {
                val image = shoot(context, capture)
                val shot = withContext(Dispatchers.Default) { image.use { upright(it, side) } }
                // The first shot sets the size. One that differs can't be lined up with it.
                if (shots.isEmpty() || (shot.width == shots[0].width && shot.height == shots[0].height)) shots += shot
                else break
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (shots.isEmpty()) throw e
                break
            } catch (e: OutOfMemoryError) {
                if (shots.isEmpty()) throw IllegalStateException("No room for a photo", e)
                break
            }
        }
        return shots
    }

    private suspend fun shoot(context: Context, capture: ImageCapture): ImageProxy = suspendCancellableCoroutine { wait ->
        capture.takePicture(ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                if (wait.isActive) wait.resume(image) else image.close()
            }
            override fun onError(exception: ImageCaptureException) {
                if (wait.isActive) wait.resumeWithException(exception)
            }
        })
    }

    /** The part of a shot the preview showed, the right way up, with a short side of [side] at most. */
    internal fun upright(image: ImageProxy, side: Int): Bitmap {
        val full = image.toBitmap()
        val keep = image.cropRect
        val turn = image.imageInfo.rotationDegrees
        val shortSide = minOf(keep.width(), keep.height())
        val k = minOf(1f, side.toFloat() / shortSide)
        val sideways = turn % 180 != 0
        val w = ((if (sideways) keep.height() else keep.width()) * k).roundToInt()
        val h = ((if (sideways) keep.width() else keep.height()) * k).roundToInt()
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val move = Matrix().apply {
            postTranslate(-keep.exactCenterX(), -keep.exactCenterY())
            postRotate(turn.toFloat())
            postScale(k, k)
            postTranslate(w / 2f, h / 2f)
        }
        Canvas(out).drawBitmap(full, move, Paint(Paint.FILTER_BITMAP_FLAG))
        full.recycle()
        return out
    }

    /** Merges the shots, cleans what is left, brightens and saves it. The phone's [night] mode has done its own cleaning. Falls back to one plain shot if the phone runs out of room. */
    suspend fun finish(context: Context, shots: List<Bitmap>, name: String, night: Boolean): Uri? {
        val done = withContext(Dispatchers.Default) {
            val w = shots[0].width; val h = shots[0].height
            try {
                val merged = NightMerge.merge(w, h, shots.size) { n -> IntArray(w * h).also { shots[n].getPixels(it, 0, w, 0, 0, w, h) } }
                val pixels = merged.pixels
                if (!night) NightMerge.clean(w, h, pixels, merged.grain)
                NightMerge.neutral(pixels)
                NightMerge.brighten(pixels)
                Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
            } catch (e: OutOfMemoryError) {
                shots[0]
            }
        }
        return withContext(Dispatchers.IO) { save(context, done, name) }
    }

    fun photoValues(name: String) = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
        if (Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/Orbit")
    }

    private fun save(context: Context, photo: Bitmap, name: String): Uri? {
        val files = context.contentResolver
        val values = photoValues(name).apply { if (Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.IS_PENDING, 1) }
        val uri = runCatching { files.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) }.getOrNull() ?: return null
        val written = runCatching {
            files.openOutputStream(uri)?.use { photo.compress(Bitmap.CompressFormat.JPEG, 95, it) } == true
        }.getOrDefault(false)
        if (!written) {
            runCatching { files.delete(uri, null, null) }
            return null
        }
        if (Build.VERSION.SDK_INT >= 29) files.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        return uri
    }
}
