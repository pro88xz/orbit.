package com.devbangs.orbit

import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.layout.statusBarsPadding
import android.content.Intent
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import android.Manifest
import androidx.camera.core.FocusMeteringAction
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import android.content.ContentValues
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Range
import androidx.camera.extensions.ExtensionsManager
import androidx.compose.foundation.Image
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val CfMuted = OrbitBone.copy(alpha = 0.60f)
private val CfChip = OrbitVoid

/** Words straight on the camera's picture. The shadow keeps them readable without darkening it. */
private val OverPicture = TextStyle(shadow = Shadow(OrbitVoid.copy(alpha = .9f), Offset(0f, 1f), 14f))

internal fun closeCreate(state: OrbitState) {
    state.dropPicked()
    state.draftsOpen = false
    state.createOpen = false
}

/** Open the Live discovery hub from Create. Going live needs an account. */
internal fun openCreateLive(state: OrbitState, context: Context) {
    if (Auth.email(context) == null) state.promptSignIn("Sign in to go live")
    else {
        state.createOpen = false
        state.liveDiscoveryOpen = true
    }
}

/**
 * Create: the camera, drafts, and the screen that posts a video. Live opens its own hub.
 */
@Composable
internal fun CreateFlow(state: OrbitState) {
    val picked = state.pickedVideo
    // Back steps out one level at a time; leaving the New video screen also cancels an upload.
    BackHandler {
        when {
            picked != null -> state.backFromPost()
            state.draftsOpen -> state.draftsOpen = false
            else -> closeCreate(state)
        }
    }
    val videoContext = LocalContext.current
    LaunchedEffect(picked) { if (picked != null && state.words == null && state.layout == null) rememberLastVideo(videoContext, picked) }
    Box(Modifier.fillMaxSize().background(if (picked != null && !state.editing && !state.writingPost && !state.captionsOpen && !state.layoutOpen) OrbitTheme.colors.bg else OrbitVoid)) {
        when {
            state.writingPost -> TextPostScreen(state)
            state.layoutOpen -> LayoutScreen(state)
            picked != null && state.editing -> EditorScreen(
                picked, state.edit, still = state.words != null, onChange = { state.edit = it }, onNext = { state.editing = false },
                onClose = {
                    // A draft goes back to how it was saved, and a text post to its words alone. A new video goes back to the camera.
                    val draft = state.openDraft
                    if (draft == null && state.layout != null) { state.edit = VideoEdit(); state.layoutOpen = true }
                    else if (draft == null && state.words == null) state.dropPicked() else { state.edit = draft?.edit ?: VideoEdit(); state.editing = false }
                }
            )
            picked != null && state.captionsOpen -> CaptionsScreen(
                picked, state.edit, state.edit.captions,
                onDone = { lines, _ -> state.edit = state.edit.copy(captions = lines); state.captionsOpen = false; true }, onClose = { state.captionsOpen = false }
            )
            picked != null -> PostVideoScreen(state, picked)
            state.draftsOpen -> Box(Modifier.statusBarsPadding()) {
                DraftsScreen(
                    onOpen = { draft -> state.openDraft(draft, Uri.fromFile(Drafts.file(videoContext, draft))) },
                    onClose = { state.draftsOpen = false }
                )
            }
            else -> CameraScreen(state)
        }
    }
}

internal fun deviceHandle(context: Context): String {
    val prefs = context.getSharedPreferences("orbit", Context.MODE_PRIVATE)
    return prefs.getString("handle", null)
        ?: OrbitNames.random().also { prefs.edit().putString("handle", it).apply() }
}

private fun formatDuration(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(total / 60, total % 60)
}

// ───────────────────────────── Camera ─────────────────────────────

/**
 * limitMs == 0 is a photo. Uploads are capped at 50 MB, so each mode spends that budget on quality:
 * short clips get 1080p at a high bitrate, the 60 second mode 1080p at a lower one, and the 3 minute
 * mode stays at 720p because 1080p would be starved of bits at that length. bitrate x length (plus
 * audio) stays under [CAMERA_BYTE_BUDGET], and the recorder also stops itself if a clip runs over.
 */
private data class CaptureMode(val label: String, val limitMs: Long, val bitrate: Int, val fullHd: Boolean = false)

private val captureModes = listOf(
    CaptureMode("15s", 15_000L, 16_000_000, fullHd = true),   // ~31 MB at full length
    CaptureMode("60s", 60_000L, 5_500_000, fullHd = true),    // ~42 MB at full length
    CaptureMode("3m", 180_000L, 1_800_000),                   // ~43 MB at full length, 720p
    CaptureMode("Photo", 0L, 0)
)

/** 46 MiB: leaves about 4 MiB under the 50 MiB upload cap for stitching clips and the container. */
private const val CAMERA_BYTE_BUDGET = 46L * 1024 * 1024

private fun clipBytes(context: Context, uri: android.net.Uri): Long =
    runCatching { context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } }
        .getOrNull()?.takeIf { it > 0 } ?: 0L

private fun hasPermission(context: Context, permission: String) =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

/** Before Android 10, putting a video in the gallery needs its own permission. */
internal fun canSaveToGallery(context: Context): Boolean = Build.VERSION.SDK_INT >= 29 || hasPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE)

/** Recording saves into the gallery as it goes, so it needs both. */
private fun canFilm(context: Context): Boolean = hasPermission(context, Manifest.permission.CAMERA) && canSaveToGallery(context)

/** Finishes a photo even if its maker leaves the camera while it is being put together. */
private val PhotoWork = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

private data class RecordedClip(val uri: Uri, val durationMs: Long)

/** Asks for camera access; until it's granted, the gallery picker is still available. */
@Composable
private fun CameraScreen(state: OrbitState) {
    val context = LocalContext.current
    var cameraGranted by remember { mutableStateOf(canFilm(context)) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        cameraGranted = canFilm(context)
    }
    var asked by remember { mutableStateOf(false) }
    val ask = {
        asked = true
        val saving = if (Build.VERSION.SDK_INT < 29) arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE) else emptyArray()
        permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO) + saving)
    }
    when {
        cameraGranted -> CameraCapture(state)
        asked -> Column(Modifier.fillMaxSize().statusBarsPadding().background(OrbitVoid)) {
            Icon(
                Ph.XBold, "Close", tint = OrbitBone,
                modifier = Modifier.padding(16.dp).size(28.dp).noRippleClickable { closeCreate(state) }
            )
            PermissionState(
                title = "Camera and microphone are off",
                body = "Orbit needs the camera to record and the microphone for sound. You can still import a video you already made.",
                action = "Try camera again",
                onAction = { ask() },
                secondary = "Open system settings",
                onSecondary = {
                    context.startActivity(
                        Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                            .setData(android.net.Uri.fromParts("package", context.packageName, null))
                    )
                },
                ink = OrbitBone,
                mute = CfMuted
            )
            val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
                if (uri != null) state.startEditing(uri)
            }
            Text(
                "Import a video", color = OrbitBone, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.CenterHorizontally).noRippleClickable {
                    pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                }.padding(12.dp)
            )
        }
        else -> ChooseVideoScreen(state, onAllowCamera = { ask() })
    }
}

@Composable
private fun CameraCapture(state: OrbitState) {
    val context = LocalContext.current
    val owner = context as? ComponentActivity
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) state.startEditing(uri)
    }
    var modeIndex by remember { mutableIntStateOf(1) }
    val mode = captureModes[modeIndex]
    val isPhoto = mode.limitMs == 0L
    var lens by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var flashOn by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf(false) }
    var elapsedMs by remember { mutableLongStateOf(0L) }
    var clips by remember { mutableStateOf(listOf<RecordedClip>()) }
    var finishing by remember { mutableStateOf(false) }
    val clipsRef = remember { arrayOf(listOf<RecordedClip>()) }
    val finishAfterStop = remember { booleanArrayOf(false) }
    val discardAfterStop = remember { booleanArrayOf(false) }
    fun setClips(next: List<RecordedClip>) {
        clipsRef[0] = next
        clips = next
    }
    val clipsMs = clips.sumOf { it.durationMs }
    val sessionMs = clipsMs + if (recording) elapsedMs else 0L
    val inSession = recording || clips.isNotEmpty() || finishing
    var camera by remember { mutableStateOf<Camera?>(null) }
    // Tools: timer, grid, zoom, brightness, tap-to-focus.
    var timerSeconds by remember { mutableIntStateOf(0) }
    var countdown by remember { mutableIntStateOf(0) }
    var gridOn by remember { mutableStateOf(false) }
    var zoomRatio by remember { mutableFloatStateOf(1f) }
    var zoomRange by remember { mutableStateOf(1f..1f) }
    var photoTick by remember { mutableIntStateOf(0) }
    val light = remember { SceneLight() }
    // The phone's own night mode for this lens, once we know it has one.
    var nightMode by remember(lens) { mutableStateOf<ExtensionsManager?>(null) }
    // What the camera is doing for a dim photo: nothing, taking the shots, or putting them together.
    var photoStep by remember { mutableStateOf<String?>(null) }
    var focusPoint by remember { mutableStateOf<Offset?>(null) }
    val holder = remember { arrayOfNulls<Recording>(1) }
    val countdownJob = remember { arrayOfNulls<Job>(1) }
    // False once the screen is gone, so a late "recording finished" doesn't open the New video screen.
    val alive = remember { booleanArrayOf(true) }

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            // TextureView-based, so controls and shading draw over it properly.
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    val imageCapture = remember { ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).setJpegQuality(95).build() }
    val videoCapture = remember(modeIndex) {
        val recorder = Recorder.Builder()
            .setQualitySelector(
                if (mode.fullHd) QualitySelector.fromOrderedList(
                    listOf(Quality.FHD, Quality.HD, Quality.SD), FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)
                ) else QualitySelector.from(Quality.HD, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD))
            )
            .apply { if (mode.bitrate > 0) setTargetVideoEncodingBitRate(mode.bitrate) }
            .build()
        VideoCapture.Builder(recorder).setTargetFrameRate(Range(15, 30)).build()
    }

    DisposableEffect(Unit) {
        onDispose {
            alive[0] = false
            countdownJob[0]?.cancel()
            holder[0]?.stop()
            clipsRef[0].forEach { deleteCapturedClip(context, it.uri) }
        }
    }
    // Stays as it is while a photo is being taken, because changing it restarts the camera.
    val nightOn = remember { booleanArrayOf(false) }
    if (photoStep == null || !isPhoto || nightMode == null) nightOn[0] = isPhoto && !flashOn && light.dim && nightMode != null
    val useNight = nightOn[0]
    LaunchedEffect(lens) { light.reset() }
    DisposableEffect(lens, isPhoto, videoCapture, useNight) {
        var provider: ProcessCameraProvider? = null
        var gone = false
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (owner != null && !gone) {
                val p = runCatching { future.get() }.getOrNull()
                provider = p
                val output = if (isPhoto) imageCapture else videoCapture
                runCatching { camera = CameraQuality.bind(p!!, owner, lens, previewView, output, light, nightMode.takeIf { useNight }) }.onFailure {
                    // A night mode that won't start is dropped, which starts the camera again without it.
                    if (useNight) nightMode = null else Notice.show("Couldn't start the camera")
                }
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            gone = true
            provider?.unbindAll()
        }
    }
    LaunchedEffect(lens, isPhoto) {
        if (isPhoto) nightMode = CameraQuality.nightMode(context, lens)
    }
    // A fresh camera binding starts at 1x and default brightness; read what this lens supports.
    LaunchedEffect(camera) {
        val info = camera?.cameraInfo
        val zs = info?.zoomState?.value
        zoomRange = (zs?.minZoomRatio ?: 1f)..(zs?.maxZoomRatio ?: 1f)
        zoomRatio = zs?.zoomRatio ?: 1f
    }
    // Not while recording: the picture would jump.
    LaunchedEffect(camera, light.dim, recording) {
        if (!recording) camera?.let { CameraQuality.setBrightness(it, light) }
    }
    LaunchedEffect(flashOn, camera, isPhoto) {
        imageCapture.flashMode = if (flashOn) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
        // Video uses the torch; photos use the flash.
        camera?.cameraControl?.enableTorch(flashOn && !isPhoto)
        if (!isPhoto) camera?.let { CameraQuality.setLowLightBoost(it, !flashOn) }
    }
    LaunchedEffect(focusPoint) {
        if (focusPoint != null) {
            delay(900)
            focusPoint = null
        }
    }

    fun stamp() = "orbit_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    fun setZoom(ratio: Float) {
        val v = ratio.coerceIn(zoomRange.start, zoomRange.endInclusive)
        zoomRatio = v
        camera?.cameraControl?.setZoomRatio(v)
    }

    fun focusAt(offset: Offset) {
        val cam = camera ?: return
        val point = previewView.meteringPointFactory.createPoint(offset.x, offset.y)
        val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
            .setAutoCancelDuration(3, TimeUnit.SECONDS)
            .build()
        cam.cameraControl.startFocusAndMetering(action)
        focusPoint = offset
    }

    fun takePhoto() {
        if (photoStep != null) return
        // Dim: one shot if the phone's night mode is doing the work, or several for Orbit to put together.
        if (light.dim && !flashOn && CameraQuality.canMerge(context)) {
            val night = useNight
            val app = context.applicationContext
            photoStep = "Hold still"
            PhotoWork.launch {
                val saved = try {
                    val shots = CameraQuality.takeShots(app, imageCapture, night)
                    photoStep = "Finishing your photo"
                    CameraQuality.finish(app, shots, stamp(), night) != null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    false
                } finally {
                    photoStep = null
                }
                if (saved) photoTick++
                Notice.show(if (saved) "Photo saved to your gallery (Pictures/Orbit)" else "Couldn't take the photo")
            }
            return
        }
        val options = ImageCapture.OutputFileOptions.Builder(
            context.contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, CameraQuality.photoValues(stamp())
        ).build()
        photoStep = if (useNight) "Hold still" else ""
        imageCapture.takePicture(options, ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                photoStep = null
                photoTick++
                Notice.show("Photo saved to your gallery (Pictures/Orbit)")
            }
            override fun onError(exception: ImageCaptureException) {
                photoStep = null
                Notice.show("Couldn't take the photo")
            }
        })
    }

    fun finishSession() {
        val ready = clipsRef[0]
        if (ready.isEmpty() || finishing) return
        finishing = true
        scope.launch {
            val merged = withContext(Dispatchers.IO) { mergeRecordedClips(context, ready.map { it.uri }) }
            finishing = false
            if (!alive[0]) return@launch
            if (merged == null) Notice.show("Couldn't finish that recording")
            else {
                if (ready.size > 1) ready.forEach { deleteCapturedClip(context, it.uri) }
                setClips(emptyList())
                state.startEditing(merged)
            }
        }
    }

    fun startRecording() {
        val remaining = (mode.limitMs - clipsRef[0].sumOf { it.durationMs }).coerceAtLeast(0L)
        // Clips are stitched into one upload, so the size budget is shared across every clip so far.
        val remainingBytes = CAMERA_BYTE_BUDGET - clipsRef[0].sumOf { clipBytes(context, it.uri) }
        if (remaining < 400L || remainingBytes < 1_500_000L) {
            Notice.show("That's the full length for this mode")
            return
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, stamp())
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/Orbit")
        }
        val output = MediaStoreOutputOptions.Builder(context.contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .setContentValues(values)
            .setDurationLimitMillis(remaining)
            .setFileSizeLimit(remainingBytes)
            .build()
        var pending = videoCapture.output.prepareRecording(context, output)
        if (hasPermission(context, Manifest.permission.RECORD_AUDIO)) {
            pending = pending.withAudioEnabled()
        } else {
            Notice.show("Recording without sound: microphone access is off")
        }
        recording = true
        elapsedMs = 0L
        holder[0] = pending.start(ContextCompat.getMainExecutor(context)) { event ->
            when (event) {
                is VideoRecordEvent.Status -> elapsedMs = event.recordingStats.recordedDurationNanos / 1_000_000
                is VideoRecordEvent.Finalize -> {
                    val recorded = elapsedMs
                    holder[0] = null
                    recording = false
                    elapsedMs = 0L
                    // Hitting the length limit ends the clip normally; the file is fine.
                    val ok = !event.hasError() ||
                        event.error == VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED ||
                        event.error == VideoRecordEvent.Finalize.ERROR_FILE_SIZE_LIMIT_REACHED
                    if (!alive[0]) return@start
                    val uri = event.outputResults.outputUri
                    if (!ok) {
                        Notice.show("Couldn't save that video")
                        return@start
                    }
                    if (discardAfterStop[0]) {
                        discardAfterStop[0] = false
                        deleteCapturedClip(context, uri)
                        return@start
                    }
                    val duration = recorded.takeIf { it > 0 } ?: clipDurationMs(context, uri)
                    setClips(clipsRef[0] + RecordedClip(uri, duration.coerceAtLeast(1L)))
                    if (finishAfterStop[0]) {
                        finishAfterStop[0] = false
                        finishSession()
                    }
                }
                else -> Unit
            }
        }
    }

    fun capture() { if (isPhoto) takePhoto() else startRecording() }

    fun discardLastClip() {
        if (finishing) return
        if (recording) {
            discardAfterStop[0] = true
            holder[0]?.stop()
            return
        }
        val current = clipsRef[0]
        if (current.isEmpty()) return
        val last = current.last()
        deleteCapturedClip(context, last.uri)
        setClips(current.dropLast(1))
    }

    fun completeRecording() {
        if (finishing) return
        if (recording) {
            finishAfterStop[0] = true
            holder[0]?.stop()
            return
        }
        finishSession()
    }

    // Shutter: stop if recording, cancel if counting down, otherwise count down (if a timer is set) and capture.
    fun onShutter() {
        when {
            finishing -> Unit
            recording -> holder[0]?.stop()
            countdown > 0 -> { countdownJob[0]?.cancel(); countdown = 0 }
            timerSeconds == 0 -> capture()
            else -> countdownJob[0] = scope.launch {
                for (s in timerSeconds downTo 1) {
                    countdown = s
                    delay(1000)
                }
                countdown = 0
                capture()
            }
        }
    }

    fun flip() {
        lens = if (lens == CameraSelector.LENS_FACING_BACK) CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
    }

    Box(Modifier.fillMaxSize().background(OrbitVoid)) {
        AndroidView({ previewView }, Modifier.fillMaxSize())
        // Tap to focus, pinch to zoom.
        Box(
            Modifier.fillMaxSize()
                .pointerInput(Unit) { detectTapGestures(onTap = { focusAt(it) }) }
                .pointerInput(Unit) { detectTransformGestures { _, _, zoom, _ -> if (zoom != 1f) setZoom(zoomRatio * zoom) } }
        )
        if (gridOn) Canvas(Modifier.fillMaxSize()) {
            val line = OrbitBone.copy(alpha = .35f)
            for (i in 1..2) {
                drawLine(line, Offset(size.width * i / 3f, 0f), Offset(size.width * i / 3f, size.height), 1.dp.toPx())
                drawLine(line, Offset(0f, size.height * i / 3f), Offset(size.width, size.height * i / 3f), 1.dp.toPx())
            }
        }
        focusPoint?.let { p ->
            Canvas(Modifier.fillMaxSize()) {
                val half = 36.dp.toPx(); val len = 14.dp.toPx(); val w = 1.5.dp.toPx(); val c = OrbitBone
                for (sx in listOf(-1f, 1f)) for (sy in listOf(-1f, 1f)) {
                    val corner = Offset(p.x + sx * half, p.y + sy * half)
                    drawLine(c, corner, Offset(corner.x - sx * len, corner.y), w)
                    drawLine(c, corner, Offset(corner.x, corner.y - sy * len), w)
                }
                drawCircle(c, 11.dp.toPx(), p, style = Stroke(w))
                drawCircle(c, 2.dp.toPx(), p)
            }
        }
        // Only a breath of shade, so the picture looks as bright as it is. The words carry their own shadow.
        Box(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().height(88.dp)
                .background(Brush.verticalGradient(listOf(OrbitVoid.copy(alpha = .25f), Color.Transparent)))
        )
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(200.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, OrbitVoid.copy(alpha = .35f))))
        )
        if (countdown > 0) Text(
            "$countdown", color = OrbitBone, fontSize = 96.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.Center)
        )
        photoStep?.takeIf { it.isNotEmpty() && isPhoto }?.let {
            Text(
                it, color = OrbitBone, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.Center).clip(CircleShape).background(OrbitVoid.copy(alpha = .72f)).padding(horizontal = 18.dp, vertical = 10.dp)
            )
        }
        val fraction = if (mode.limitMs > 0) (sessionMs.toFloat() / mode.limitMs).coerceIn(0f, 1f) else 0f
        // Header: close and flash at rest. While a recording is in progress, only the timer and flash stay.
        Row(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding().padding(start = 12.dp, end = 12.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (inSession) {
                Spacer(Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(OrbitSignal))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        formatDuration(sessionMs) + " / " + formatDuration(mode.limitMs),
                        color = OrbitBone,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = OverPicture.copy(fontFeatureSettings = "tnum")
                    )
                }
                Spacer(Modifier.weight(1f))
            } else {
                BareIcon(Ph.XBold, "Close") { closeCreate(state) }
                Spacer(Modifier.weight(1f))
            }
            BareIcon(
                if (flashOn) Ph.LightningFill else Ph.LightningSlashBold,
                if (flashOn) "Flash on" else "Flash off",
                highlight = flashOn
            ) { flashOn = !flashOn }
        }
        // Right rail: timer, grid, zoom.
        if (!inSession) {
            Column(
                Modifier.align(Alignment.CenterEnd).padding(end = 12.dp, bottom = 40.dp)
                    .clip(RoundedCornerShape(22.dp)).background(OrbitVoid.copy(alpha = .4f))
                    .border(1.dp, OrbitBone.copy(alpha = .12f), RoundedCornerShape(22.dp))
                    .padding(horizontal = 3.dp, vertical = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                RailItem(Ph.TimerBold, if (timerSeconds > 0) "${timerSeconds}s" else "Timer", timerSeconds > 0) {
                    timerSeconds = when (timerSeconds) { 0 -> 3; 3 -> 10; else -> 0 }
                }
                Box(Modifier.width(26.dp).height(1.dp).background(OrbitBone.copy(alpha = .16f)))
                RailItem(Ph.GridNineBold, "Grid", gridOn) { gridOn = !gridOn }
                Box(Modifier.width(26.dp).height(1.dp).background(OrbitBone.copy(alpha = .16f)))
                RailItem(Ph.MagnifyingGlassPlusBold, zoomLabel(zoomRatio), zoomRatio > 1.05f || zoomRatio < 0.95f) {
                    setZoom(nextZoom(zoomRatio, zoomRange))
                }
            }
        }
        // Bottom: lengths, gallery / shutter / flip, then Create - Saved - Drafts.
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (!inSession) {
                Row(
                    Modifier.clip(CircleShape).background(OrbitVoid.copy(alpha = .4f)).padding(horizontal = 6.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    captureModes.forEachIndexed { i, m ->
                        val selected = i == modeIndex
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.clip(RoundedCornerShape(16.dp))
                                .noRippleClickable {
                                    modeIndex = i
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                .padding(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Text(
                                m.label, color = if (selected) OrbitBone else OrbitBone.copy(alpha = .8f),
                                fontSize = 17.sp, fontWeight = FontWeight.Bold, softWrap = false, style = OverPicture
                            )
                            Spacer(Modifier.height(4.dp))
                            Box(Modifier.size(5.dp).clip(CircleShape).background(if (selected) OrbitBone else Color.Transparent))
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 28.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.width(88.dp), contentAlignment = Alignment.CenterStart) {
                    if (inSession) {
                        SessionSideButton(
                            background = OrbitVoid.copy(alpha = .45f),
                            border = OrbitBone.copy(alpha = .28f),
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                discardLastClip()
                            }
                        ) {
                            Icon(Ph.BackspaceBold, "Delete last clip", tint = OrbitBone, modifier = Modifier.size(22.dp))
                        }
                    } else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        GalleryThumb(photoTick) {
                            pickVideo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                        }
                        Spacer(Modifier.height(4.dp))
                        Text("Upload", color = OrbitBone, fontSize = 12.sp, fontWeight = FontWeight.Medium, style = OverPicture)
                    }
                }
                ShutterRing(
                    isPhoto = isPhoto,
                    recording = recording,
                    paused = inSession && !recording,
                    progress = fraction
                ) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onShutter()
                }
                Box(Modifier.width(88.dp), contentAlignment = Alignment.CenterEnd) {
                    if (inSession) {
                        SessionSideButton(
                            background = OrbitBone,
                            border = Color.Transparent,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                completeRecording()
                            }
                        ) {
                            Icon(Ph.CheckBold, "Finish recording", tint = OrbitVoid, modifier = Modifier.size(26.dp))
                        }
                    } else CameraButton(Ph.CameraRotateBold, "Flip camera", 56.dp) { flip() }
                }
            }
            if (!inSession) {
                Spacer(Modifier.height(12.dp))
                CameraTabs(state, Modifier.fillMaxWidth())
            }
        }
    }
}

/** The stops a tap goes through: the widest this lens has, then 1x, 2x and 5x where it can. */
internal fun nextZoom(now: Float, range: ClosedFloatingPointRange<Float>): Float {
    val stops = (listOf(range.start) + listOf(1f, 2f, 5f)).filter { it in range }.distinct().sorted()
    return stops.firstOrNull { it > now + 0.05f } ?: stops.firstOrNull() ?: 1f
}

internal fun zoomLabel(ratio: Float): String {
    val tenths = Math.round(ratio * 10)
    return if (tenths % 10 == 0) "${tenths / 10}x" else "${tenths / 10}.${tenths % 10}x"
}

/** One button on the right rail: the icon with its label under it, inside the shared capsule. Brighter when it's switched on. */
@Composable
private fun RailItem(icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.width(38.dp).padding(vertical = 7.dp)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, label, tint = if (active) OrbitAccent else OrbitBone, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(2.dp))
        Text(
            label, color = if (active) OrbitAccent else OrbitBone, fontSize = 11.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, maxLines = 1, softWrap = false
        )
    }
}

/** A header icon on the same faint disc as the other camera buttons, so it reads on a white wall. */
@Composable
private fun BareIcon(icon: ImageVector, description: String, highlight: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).background(if (highlight) OrbitBone.copy(alpha = .25f) else OrbitVoid.copy(alpha = .4f))
            .noRippleClickable(onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Icon(icon, description, tint = OrbitBone, modifier = Modifier.size(26.dp)) }
}

/** Create - Layout - Text - Live - Drafts. Create is this camera, Layout puts clips on one screen, Text is a post made of words, Live opens its hub, Drafts opens what was saved for later. */
@Composable
private fun CameraTabs(state: OrbitState, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Row(modifier, horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        listOf("Create", "Layout", "Text", "Live", "Drafts").forEach { label ->
            val selected = label == "Create"
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                    when (label) {
                        "Layout" -> state.layoutOpen = true
                        "Text" -> state.writingPost = true
                        "Live" -> openCreateLive(state, context)
                        "Drafts" -> state.draftsOpen = true
                        else -> Unit
                    }
                }
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (label == "Live") {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(OrbitSignal))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        label, color = if (selected) OrbitBone else OrbitBone.copy(alpha = .8f),
                        fontSize = 17.sp, fontWeight = FontWeight.Bold, softWrap = false, style = OverPicture
                    )
                }
                Spacer(Modifier.height(4.dp))
                Box(Modifier.size(5.dp).clip(CircleShape).background(if (selected) OrbitBone else Color.Transparent))
            }
        }
    }
}

/**
 * The last thing recorded here, as a small thumbnail (Android 10+). Orbit has no access to anyone's gallery and asks
 * for none: Android's own picker hands over the one video somebody chooses.
 */
private fun latestOrbitThumb(context: Context): android.graphics.Bitmap? {
    if (Build.VERSION.SDK_INT < 29) return null
    return runCatching {
        val cr = context.contentResolver
        var bestUri: Uri? = null
        var bestTime = -1L
        for (base in listOf(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)) {
            cr.query(
                base, arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DATE_ADDED),
                null, null,
                "${MediaStore.MediaColumns.DATE_ADDED} DESC"
            )?.use { c ->
                if (c.moveToFirst() && c.getLong(1) > bestTime) {
                    bestTime = c.getLong(1)
                    bestUri = android.content.ContentUris.withAppendedId(base, c.getLong(0))
                }
            }
        }
        bestUri?.let { cr.loadThumbnail(it, android.util.Size(200, 200), null) }
    }.getOrNull()
}

/** Bottom-left of the camera: your latest capture in a rounded frame, or the gallery icon until you have one. */
@Composable
private fun GalleryThumb(refresh: Int, onClick: () -> Unit) {
    val context = LocalContext.current
    var thumb by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(refresh) { thumb = withContext(Dispatchers.IO) { latestOrbitThumb(context) } }
    val bmp = thumb
    if (bmp == null) {
        CameraButton(Ph.ImageBold, "Gallery", 50.dp, onClick)
    } else {
        Image(
            bmp.asImageBitmap(), "Gallery",
            Modifier.size(50.dp).clip(RoundedCornerShape(13.dp))
                .border(1.5.dp, OrbitBone, RoundedCornerShape(13.dp))
                .noRippleClickable(onClick = onClick),
            contentScale = ContentScale.Crop
        )
    }
}

// ───────────────────────────── Templates (placeholders) ─────────────────────────────

@Composable
private fun CameraButton(icon: ImageVector, description: String, size: androidx.compose.ui.unit.Dp = 42.dp, onClick: () -> Unit) {
    Box(
        Modifier.size(size).clip(CircleShape).background(OrbitVoid.copy(alpha = .4f))
            .noRippleClickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, description, tint = OrbitBone, modifier = Modifier.size(size * .5f))
    }
}

@Composable
private fun SessionSideButton(
    background: Color,
    border: Color,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        Modifier.size(52.dp).clip(CircleShape).background(background)
            .border(1.dp, border, CircleShape)
            .noRippleClickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { content() }
}

/** Orbit's shutter: a ring that fills in white as you record, instead of a red record dot. */
@Composable
private fun ShutterRing(
    isPhoto: Boolean,
    recording: Boolean,
    paused: Boolean = false,
    progress: Float,
    onClick: () -> Unit
) {
    val session = recording || paused
    val inner by animateDpAsState(
        when {
            recording -> 30.dp
            paused -> 54.dp
            isPhoto -> 62.dp
            else -> 0.dp
        },
        label = "shutterInner"
    )
    val corner by animateDpAsState(if (recording) 8.dp else 32.dp, label = "shutterCorner")
    val ringSize by animateDpAsState(if (session) 118.dp else 92.dp, label = "shutterSize")
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(if (pressed) .92f else 1f, label = "shutterPress")
    Box(
        Modifier.size(ringSize).graphicsLayer { scaleX = pressScale; scaleY = pressScale }
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = (if (session) 7.dp else 9.dp).toPx()
            val inset = 6.dp.toPx()
            val topLeft = Offset(inset + stroke / 2, inset + stroke / 2)
            val arcSize = Size(size.width - 2 * inset - stroke, size.height - 2 * inset - stroke)
            val p = progress.coerceIn(0f, 1f)
            // A faint disc, so the ring can be found on a white wall.
            drawCircle(OrbitVoid.copy(alpha = .4f), radius = size.minDimension / 2 - inset + 2.dp.toPx())
            if (session) {
                drawArc(
                    OrbitBone.copy(alpha = 0.14f), startAngle = 0f, sweepAngle = 360f, useCenter = false,
                    topLeft = topLeft, size = arcSize, style = Stroke(stroke, cap = StrokeCap.Butt)
                )
                val ringR = arcSize.width / 2f
                val tickOuter = ringR + stroke / 2f
                val tickInner = ringR - stroke / 2f
                repeat(48) { i ->
                    val a = Math.toRadians(-90.0 + i * (360.0 / 48.0))
                    val c = Math.cos(a).toFloat()
                    val s = Math.sin(a).toFloat()
                    drawLine(
                        OrbitVoid.copy(alpha = .45f),
                        Offset(center.x + tickInner * c, center.y + tickInner * s),
                        Offset(center.x + tickOuter * c, center.y + tickOuter * s),
                        strokeWidth = 1.4.dp.toPx()
                    )
                }
                if (p > 0f) {
                    drawArc(
                        OrbitSignal, startAngle = -90f, sweepAngle = 360f * p, useCenter = false,
                        topLeft = topLeft, size = arcSize, style = Stroke(stroke, cap = StrokeCap.Round)
                    )
                }
                val a = Math.toRadians(-90.0 + 360.0 * p)
                drawCircle(
                    OrbitSignal, radius = 7.dp.toPx(),
                    center = Offset(center.x + ringR * Math.cos(a).toFloat(), center.y + ringR * Math.sin(a).toFloat())
                )
            } else {
                drawArc(
                    OrbitBone, startAngle = 0f, sweepAngle = 360f, useCenter = false,
                    topLeft = topLeft, size = arcSize, style = Stroke(stroke)
                )
            }
        }
        if (inner > 0.dp) {
            Box(Modifier.size(inner).clip(RoundedCornerShape(corner)).background(OrbitBone))
        }
    }
}
