package com.devbangs.orbit

import android.app.ActivityManager
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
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
import androidx.camera.core.resolutionselector.ResolutionStrategy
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
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.stream.IntStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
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
    private const val SHOTS = 5
    /** Stops of extra light for a dim scene, measured against a phone's own camera in the same room. */
    private const val DIM_LIFT = 0.7f
    private const val DIM_LIFT_PHOTO = 0.35f
    private const val PATIENCE_MS = 3_000L
    private const val FULL_SIDE = 2160
    private const val SMALL_SIDE = 1440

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
                .addUseCase(preview(light, steady, if (night != null) null else if (output is ImageCapture) pace(provider, plain) else Range(15, 30), photo = output is ImageCapture).also { it.setSurfaceProvider(view.surfaceProvider) })
                .addUseCase(output)
                .build()
            return provider.bindToLifecycle(owner, selector, group)
        }
        // Steadying the preview steadies the video by the same amount, so the two still match.
        return if (steady) runCatching { start(true) }.getOrElse { start(false) } else start(false)
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun preview(light: SceneLight, steady: Boolean, pace: Range<Int>?, photo: Boolean): Preview {
        val builder = Preview.Builder()
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy(AspectRatio.RATIO_16_9, AspectRatioStrategy.FALLBACK_RULE_AUTO)).build()
            )
        // The phone's own night mode sets its own pace. Never setTargetFrameRate for photos: CameraX then picks a photo
        // size that can keep up with 30 frames a second, which on many phones is 1.5 megapixels instead of 12.
        if (pace != null) {
            if (photo) Camera2Interop.Extender(builder).setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, pace)
            else builder.setTargetFrameRate(pace)
        }
        if (steady) builder.setPreviewStabilizationEnabled(true)
        Camera2Interop.Extender(builder).setSessionCaptureCallback(object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
                val lift = (result.get(CaptureResult.CONTROL_AE_EXPOSURE_COMPENSATION) ?: 0) * light.step
                effort(result)?.let { light.saw(it / 2.0.pow(lift.toDouble())) }
            }
        })
        return builder.build()
    }

    /** A preview speed this camera has that may slow down in the dark, which lets in more light. */
    @OptIn(ExperimentalCamera2Interop::class)
    private fun pace(provider: ProcessCameraProvider, selector: CameraSelector): Range<Int>? = runCatching {
        Camera2CameraInfo.from(provider.getCameraInfo(selector)).getCameraCharacteristic(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
            ?.filter { it.upper == 30 && it.lower >= 10 }?.minByOrNull { abs(it.lower - 15) }
    }.getOrNull()

    /** What this phone's camera offers, for the file names of a test build. */
    @Volatile private var offered = ""
    @Volatile private var given = ""

    /** Photos at the largest size the camera offers other apps, up to about 16 megapixels: more would only be shrunk again. */
    fun photoCapture(): ImageCapture = ImageCapture.Builder()
        .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
        .setJpegQuality(95)
        .setResolutionSelector(
            ResolutionSelector.Builder().setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
                // Many phones keep their full size photos on a second list, because they can't take them 20 times a
                // second. A Galaxy A17 offers 2.5 megapixels without this.
                .setAllowedResolutionMode(ResolutionSelector.PREFER_HIGHER_RESOLUTION_OVER_CAPTURE_RATE)
                .setResolutionFilter { sizes, _ ->
                    val bySize = sizes.sortedByDescending { it.width.toLong() * it.height }
                    offered = bySize.firstOrNull()?.let { "${it.width}x${it.height}" } ?: "none"
                    val fits = bySize.filter { it.width.toLong() * it.height <= 17_000_000L }
                    fits + (bySize - fits.toSet())
                }.build()
        )
        .build()

    /** Test builds only: what the camera said, so a photo's details can answer what a screenshot can't. */
    @OptIn(ExperimentalCamera2Interop::class)
    fun facts(camera: Camera?, night: Boolean, capture: ImageCapture): String = runCatching {
        val info = Camera2CameraInfo.from(camera!!.cameraInfo)
        val map = info.getCameraCharacteristic(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val jpeg = map?.getOutputSizes(ImageFormat.JPEG)?.maxByOrNull { it.width.toLong() * it.height }
        val slow = map?.getHighResolutionOutputSizes(ImageFormat.JPEG)?.maxByOrNull { it.width.toLong() * it.height }
        val abilities = info.getCameraCharacteristic(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
        val raw = CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW in abilities
        val level = info.getCameraCharacteristic(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)
        val chosen = capture.resolutionInfo?.resolution
        "_t6_${Build.MODEL}_jpeg${jpeg?.width}x${jpeg?.height}_large${slow?.width}x${slow?.height}_offered${offered}_chose${chosen?.width}x${chosen?.height}_got${given}_level${level}_raw${if (raw) 1 else 0}_night${if (night) 1 else 0}"
            .replace(Regex("[^A-Za-z0-9_-]"), "")
    }.getOrDefault("_t6_nofacts")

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
    fun setBrightness(camera: Camera, light: SceneLight, photo: Boolean) {
        val exposure = camera.cameraInfo.exposureState
        if (!exposure.isExposureCompensationSupported) return
        val step = exposure.exposureCompensationStep.toFloat()
        light.step = step
        val index = if (light.dim && step > 0f) ((if (photo) DIM_LIFT_PHOTO else DIM_LIFT) / step).roundToInt().coerceIn(0, maxOf(0, exposure.exposureCompensationRange.upper)) else 0
        if (index != exposure.exposureCompensationIndex) camera.cameraControl.setExposureCompensationIndex(index)
    }

    /** Some cameras can brighten video in the dark by themselves. It can't be on with the light. */
    fun setLowLightBoost(camera: Camera, on: Boolean) {
        if (camera.cameraInfo.isLowLightBoostSupported) camera.cameraControl.enableLowLightBoostAsync(on)
    }

    /**
     * Phones smooth each shot to hide its grain, and fine texture goes with it. Merging removes grain by itself, so
     * for those shots the phone is asked to go easy. Asking for less than FAST brought coloured blotches on a real phone.
     */
    @OptIn(ExperimentalCamera2Interop::class)
    private suspend fun askForPlainShots(context: Context, camera: Camera, on: Boolean) {
        try {
            val options = CaptureRequestOptions.Builder()
            if (on) {
                val info = Camera2CameraInfo.from(camera.cameraInfo)
                val smoothing = info.getCameraCharacteristic(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES) ?: IntArray(0)
                val edges = info.getCameraCharacteristic(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES) ?: IntArray(0)
                if (CameraMetadata.NOISE_REDUCTION_MODE_FAST in smoothing) options.setCaptureRequestOption(CaptureRequest.NOISE_REDUCTION_MODE, CameraMetadata.NOISE_REDUCTION_MODE_FAST)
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

    private fun roomForFullSize(context: Context): Boolean =
        (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.let { it.memoryClass >= 256 } == true

    /** A photo as the camera packed it, with which part to keep and which way is up. Small enough to hold several. */
    internal class Shot(val packed: ByteArray, val keep: Rect, val turn: Int)

    /** Takes several photos quickly, or one in the phone's own [night] mode. Keeps the ones it got if the camera stops partway. */
    suspend fun takeShots(context: Context, camera: Camera?, capture: ImageCapture, night: Boolean): List<Shot> {
        if (night || camera == null) return shots(context, capture, if (night) 1 else SHOTS)
        askForPlainShots(context, camera, true)
        try {
            return shots(context, capture, SHOTS)
        } finally {
            withContext(NonCancellable) { askForPlainShots(context, camera, false) }
        }
    }

    private suspend fun shots(context: Context, capture: ImageCapture, wanted: Int): List<Shot> {
        val shots = mutableListOf<Shot>()
        val started = System.nanoTime()
        while (shots.size < wanted) {
            if (shots.size >= 3 && (System.nanoTime() - started) / 1_000_000 > PATIENCE_MS) break
            try {
                shots += shoot(context, capture).use { image ->
                    val bytes = image.planes[0].buffer
                    given = "${image.width}x${image.height}"
                    Shot(ByteArray(bytes.remaining()).also { bytes.get(it) }, Rect(image.cropRect), image.imageInfo.rotationDegrees)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (shots.isEmpty()) throw e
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

    /** The part of a shot the preview showed, the right way up, with a short side of [side] at most. [small] divides the size, for a quick look. */
    internal fun upright(shot: Shot, side: Int, small: Int = 1): Bitmap {
        val full = requireNotNull(BitmapFactory.decodeByteArray(shot.packed, 0, shot.packed.size, BitmapFactory.Options().apply { inSampleSize = small }))
        val across = shot.keep.width().toFloat() / small; val down = shot.keep.height().toFloat() / small
        val k = minOf(1f, side.toFloat() / small / minOf(across, down))
        val sideways = shot.turn % 180 != 0
        val w = ((if (sideways) down else across) * k).roundToInt()
        val h = ((if (sideways) across else down) * k).roundToInt()
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val move = Matrix().apply {
            postTranslate(-shot.keep.exactCenterX() / small, -shot.keep.exactCenterY() / small)
            postRotate(shot.turn.toFloat())
            postScale(k, k)
            postTranslate(w / 2f, h / 2f)
        }
        Canvas(out).drawBitmap(full, move, Paint(Paint.FILTER_BITMAP_FLAG))
        full.recycle()
        return out
    }

    private class Opened(val picture: Bitmap) : NightMerge.Shot {
        override fun rows(top: Int, count: Int, into: IntArray) = picture.getPixels(into, 0, picture.width, 0, top, picture.width, count)
        override fun close() = picture.recycle()
    }

    /** Merges the shots, cleans what is left, brightens and saves it. The phone's [night] mode has done its own cleaning. Tries full size first, and smaller if the phone runs out of room. */
    suspend fun finish(context: Context, shots: List<Shot>, name: String, night: Boolean): Uri? {
        val done = withContext(Dispatchers.Default) {
            val sides = if (roomForFullSize(context)) listOf(FULL_SIDE, SMALL_SIDE) else listOf(SMALL_SIDE)
            sides.firstNotNullOfOrNull { side ->
                try {
                    develop(shots, side, night)
                } catch (e: OutOfMemoryError) {
                    null
                }
            } ?: upright(shots[0], SMALL_SIDE)
        }
        return withContext(Dispatchers.IO) { save(context, done, name) }
    }

    internal fun develop(shots: List<Shot>, side: Int, night: Boolean): Bitmap {
        // Hands shake. The sharpest shot leads and the others follow it.
        val sharp = DoubleArray(shots.size)
        if (shots.size > 1) IntStream.range(0, shots.size).parallel().forEach { n ->
            val look = upright(shots[n], side, small = 4)
            val p = IntArray(look.width * look.height).also { look.getPixels(it, 0, look.width, 0, 0, look.width, look.height) }
            sharp[n] = NightMerge.sharpness(look.width, look.height, p)
            look.recycle()
        }
        val lead = shots.indices.maxByOrNull { sharp[it] }!!
        val first = upright(shots[lead], side)
        val w = first.width; val h = first.height
        // Shots of another size can't be lined up. They all come from one camera, so there shouldn't be any.
        val same = shots.indices.filter { it == lead || (shots[it].keep == shots[lead].keep && shots[it].turn == shots[lead].turn) }
        // The next shot is opened while this one is being merged, which saves most of the time opening takes.
        val opener = Executors.newSingleThreadExecutor()
        val others = same.filter { it != lead }
        fun openLater(n: Int?): Future<Bitmap>? = n?.let { opener.submit(Callable { upright(shots[it], side) }) }
        var next: Future<Bitmap>? = openLater(others.firstOrNull())
        var firstWaiting: Bitmap? = first
        val merged = try {
            NightMerge.merge(w, h, same.size, same.indexOf(lead)) { n ->
                if (same[n] == lead) Opened(firstWaiting!!).also { firstWaiting = null }
                else {
                    val ready = try { next!!.get() } catch (e: ExecutionException) { throw e.cause ?: e }
                    next = openLater(others.getOrNull(others.indexOf(same[n]) + 1))
                    Opened(ready)
                }
            }
        } finally {
            opener.shutdown()
        }
        if (!night) NightMerge.clean(w, h, merged.pixels, merged.grain, merged.thin)
        NightMerge.neutral(merged.pixels)
        NightMerge.brighten(merged.pixels)
        return Bitmap.createBitmap(merged.pixels, w, h, Bitmap.Config.ARGB_8888)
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
