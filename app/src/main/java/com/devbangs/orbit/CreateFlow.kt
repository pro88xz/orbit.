package com.devbangs.orbit

import kotlin.math.roundToLong
import android.os.SystemClock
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val CfMuted = OrbitBone.copy(alpha = OrbitAlpha.muted)
private val CfChip = OrbitVoid

/** Words straight on the camera's picture. The shadow keeps them readable without darkening it. */
private val OverPicture = TextStyle(shadow = Shadow(OrbitVoid.copy(alpha = OrbitAlpha.cover), Offset(0f, 1f), 14f))

internal fun closeCreate(state: OrbitState) {
    state.dropPicked()
    state.songToRecord = null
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
    if (picked != null && state.words == null && !state.fromPhotos && state.layout == null && state.openDraft == null) OriginGuard(state, picked)
    LaunchedEffect(picked) { if (picked != null && state.words == null && state.layout == null && state.photos == null) rememberLastVideo(videoContext, picked) }
    Box(Modifier.fillMaxSize().background(if (state.onPostPage) OrbitTheme.colors.bg else OrbitVoid)) {
        when {
            state.writingPost -> TextPostScreen(state)
            state.layoutOpen -> LayoutScreen(state)
            state.arranging -> PhotosScreen(state)
            picked != null && state.editing -> EditorScreen(
                picked, state.edit, still = state.words != null, first = state.firstTool, onPhotos = if (state.photos != null) ({ state.arranging = true }) else null, onChange = { state.edit = it }, onNext = { state.editing = false },
                onClose = {
                    // A draft goes back to how it was saved, and a text post to its words alone. A new video goes back to the camera.
                    val draft = state.openDraft
                    if (draft == null && state.layout != null) { state.edit = VideoEdit(); state.layoutOpen = true }
                    else if (draft == null && state.photos != null) { state.edit = VideoEdit(); state.arranging = true }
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

/** Recorded to a song, a clip starts [skipMs] into its file, where the song is first heard. */
private data class RecordedClip(val uri: Uri, val durationMs: Long, val skipMs: Long = 0L, val micLateMs: Long = 0L)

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
                body = "Orbit needs the camera to record and the microphone for sound. You can still choose photos or a video from your phone.",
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
            val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(PhotoPost.MOST)) { state.fromPhone(context, it) }
            Text(
                "Choose from your phone", color = OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.CenterHorizontally).noRippleClickable {
                    pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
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
        if (uri != null) state.fromPhone(context, listOf(uri))
    }
    val pickPhotos = rememberPhotoPicker(PhotoPost.MOST - state.taken.size) { state.fromPhone(context, it) }
    var modeIndex by remember { mutableIntStateOf(1) }
    // To a song, the part is the length, at the quality of the shortest mode it fits in.
    val song = state.songToRecord
    val mode = song?.part?.forMs?.let { ms -> captureModes.first { it.limitMs >= ms }.copy(limitMs = ms) } ?: captureModes[modeIndex]
    var choosingSong by remember { mutableStateOf(false) }
    val songPlayer = remember(song?.cut?.file) { song?.let { SongPlayer(context, AddedSounds.file(context, it.cut)) } }
    DisposableEffect(songPlayer) { onDispose { songPlayer?.release() } }
    val songClock = remember { arrayOf(SongClock()) }
    // The moment after a take, when Orbit listens to where the song is in it, and joining takes at the end.
    var liningUp by remember { mutableStateOf(false) }
    var joining by remember { mutableStateOf<Int?>(null) }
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
    // Photos taken one after another wait like clips do: leave out the last, or go on.
    val shots = isPhoto && state.taken.isNotEmpty()
    val inSession = recording || clips.isNotEmpty() || finishing || liningUp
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
    val imageCapture = remember { CameraQuality.photoCapture() }
    val videoCapture = remember(mode.bitrate, mode.fullHd) {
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
        if (!recording) camera?.let { CameraQuality.setBrightness(it, light, isPhoto) }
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
        if (state.taken.size >= PhotoPost.MOST) { Notice.show("${PhotoPost.MOST} photos is the most"); return }
        // Dim: one shot if the phone's night mode is doing the work, or several for Orbit to put together.
        if (light.dim && !flashOn && CameraQuality.canMerge(context)) {
            val night = useNight
            val app = context.applicationContext
            photoStep = "Hold still"
            PhotoWork.launch {
                val saved = try {
                    val shots = CameraQuality.takeShots(app, camera, imageCapture, night)
                    photoStep = "Finishing your photo"
                    CameraQuality.finish(app, shots, stamp(), night)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                } finally {
                    photoStep = null
                }
                if (saved == null) Notice.show("Couldn't take the photo") else { photoTick++; keepPhoto(state, app, saved) }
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
                output.savedUri?.let { from -> PhotoWork.launch { keepPhoto(state, context.applicationContext, from) } } ?: Notice.show("Photo saved to your gallery (Pictures/Orbit)")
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
        val to = state.songToRecord
        if (to != null) {
            scope.launch {
                val total = ready.sumOf { it.durationMs }
                val (video, edit) = if (ready.size == 1) ready[0].uri to songEdit(to.cut, ready[0].skipMs, total, withContext(Dispatchers.IO) { clipDurationMs(context, ready[0].uri) }, ready[0].micLateMs)
                else {
                    joining = 0
                    val joined = try {
                        val file = VideoMaker.joined(context.applicationContext, ready.map { SongTake(it.uri, it.skipMs, it.durationMs, it.micLateMs) }, mode.bitrate) { joining = (it * 100).toInt() }
                        withContext(Dispatchers.IO) { keepInGallery(context, file).also { file.delete() } }
                    } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
                    joining = null
                    joined to songEdit(to.cut, 0L, total, total)
                }
                finishing = false
                if (!alive[0]) return@launch
                if (video == null) { Notice.show("Couldn't join your takes. Try again, or remove the last one."); return@launch }
                if (ready.size > 1) ready.forEach { deleteCapturedClip(context, it.uri) }
                setClips(emptyList())
                to.used = true
                state.startEditing(video, recorded = true)
                state.edit = edit
                val prefs = context.getSharedPreferences("orbit", Context.MODE_PRIVATE)
                if (!prefs.getBoolean("knows_own_voice", false)) {
                    prefs.edit().putBoolean("knows_own_voice", true).apply()
                    Notice.show("The clean song is in. To hear yourself too, turn up Video under Sound.")
                }
            }
            return
        }
        scope.launch {
            val merged = withContext(Dispatchers.IO) { mergeRecordedClips(context, ready.map { it.uri }) }
            finishing = false
            if (!alive[0]) return@launch
            if (merged == null) Notice.show("Couldn't finish that recording")
            else {
                if (ready.size > 1) ready.forEach { deleteCapturedClip(context, it.uri) }
                setClips(emptyList())
                state.startEditing(merged, recorded = true)
            }
        }
    }

    fun startRecording() {
        val already = clipsRef[0].sumOf { it.durationMs }
        val remaining = (mode.limitMs - already).coerceAtLeast(0L)
        val to = state.songToRecord
        // Clips are stitched into one upload, so the size budget is shared across every clip so far.
        val remainingBytes = CAMERA_BYTE_BUDGET - clipsRef[0].sumOf { clipBytes(context, it.uri) }
        if (remaining < 400L || remainingBytes < 1_500_000L) {
            Notice.show(if (to != null) "That's the whole part. Tap the tick to finish." else "That's the full length for this mode")
            return
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, stamp())
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/Orbit")
        }
        val output = MediaStoreOutputOptions.Builder(context.contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .setContentValues(values)
            // The camera starts a moment before the song and stops a moment after it.
            .setDurationLimitMillis(remaining + if (to != null) 5_000L else 0L)
            .setFileSizeLimit(remainingBytes)
            .build()
        var pending = videoCapture.output.prepareRecording(context, output)
        if (hasPermission(context, Manifest.permission.RECORD_AUDIO)) {
            pending = pending.withAudioEnabled()
        } else {
            Notice.show("Recording without sound: microphone access is off")
        }
        val clock = SongClock().also { songClock[0] = it }
        if (to != null) {
            songPlayer?.cue(AddedSounds.LEAD_MS + already)
            if (mediaMuted(context)) Notice.show("Turn your phone's volume up to hear the song")
        }
        recording = true
        elapsedMs = 0L
        holder[0] = pending.start(ContextCompat.getMainExecutor(context)) { event ->
            when (event) {
                is VideoRecordEvent.Status -> if (to == null) elapsedMs = event.recordingStats.recordedDurationNanos / 1_000_000 else {
                    // Android says it has started before the first picture is there. The song waits for the picture, or its first beat would be missing.
                    if (event.recordingStats.recordedDurationNanos > 0 && clock.songAsked == 0L) { clock.songAsked = SystemClock.elapsedRealtime(); songPlayer?.play() }
                    clock.video(SystemClock.elapsedRealtimeNanos(), event.recordingStats.recordedDurationNanos)
                }
                is VideoRecordEvent.Finalize -> {
                    val recorded = elapsedMs
                    songPlayer?.pause()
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
                    if (to != null) {
                        liningUp = true
                        scope.launch {
                            var settled = false
                            try {
                            val file = withContext(Dispatchers.IO) { clipDurationMs(context, uri) }
                            val heard = SongSync.measure(context.applicationContext, uri, AddedSounds.file(context, to.cut), AddedSounds.LEAD_MS + already, clock.guess())
                            val skip = heard.ms.roundToLong().coerceAtLeast(0L)
                            val keep = minOf(file - skip, to.part.forMs - already)
                            liningUp = false; settled = true
                            if (keep < 300L) { deleteCapturedClip(context, uri); Notice.show("That take was too short") }
                            else setClips(clipsRef[0] + RecordedClip(uri, keep, skip, heard.micLateMs.roundToLong()))
                            if (finishAfterStop[0]) { finishAfterStop[0] = false; finishSession() }
                            // Someone left in between: the take goes with the others.
                            } finally { if (!settled) deleteCapturedClip(context, uri) }
                        }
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
        if (finishing || liningUp) return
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
        if (recording || liningUp) {
            finishAfterStop[0] = true
            holder[0]?.stop()
            return
        }
        finishSession()
    }

    // The song leads: the time shown is the song's, and the take ends where the part ends or where the song is cut off.
    LaunchedEffect(recording, songPlayer) {
        val player = songPlayer ?: return@LaunchedEffect
        val to = state.songToRecord ?: return@LaunchedEffect
        if (!recording) return@LaunchedEffect
        val already = clipsRef[0].sumOf { it.durationMs }; val left = to.part.forMs - already
        val clock = songClock[0]; val began = SystemClock.elapsedRealtime(); var heard = false
        while (true) {
            val into = player.atMs - AddedSounds.LEAD_MS - already
            if (player.sounding) { heard = true; elapsedMs = into.coerceIn(0L, left); clock.song(SystemClock.elapsedRealtimeNanos(), into) }
            if (heard && (into >= left + 150 || !player.sounding && into >= left - 100)) { completeRecording(); break }
            if (heard && !player.sounding) { holder[0]?.stop(); break }
            val now = SystemClock.elapsedRealtime(); val mute = clock.songAsked > 0 && now - clock.songAsked > 5_000
            if (!heard && (mute || now - began > 45_000)) { discardAfterStop[0] = true; holder[0]?.stop(); Notice.show(if (mute) "The song couldn't start. Try again." else "The camera couldn't start. Try again."); break }
            delay(16)
        }
    }

    // Shutter: stop if recording, cancel if counting down, otherwise count down (if a timer is set) and capture.
    fun onShutter() {
        when {
            finishing || liningUp -> Unit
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
            val line = OrbitBone.copy(alpha = OrbitAlpha.off)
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
            "$countdown", color = OrbitBone, fontSize = OrbitType.countdown, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.Center)
        )
        photoStep?.takeIf { it.isNotEmpty() && isPhoto }?.let {
            Text(
                it, color = OrbitBone, fontSize = OrbitType.name, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.Center).clip(CircleShape).background(OrbitVoid.copy(alpha = OrbitAlpha.panel)).padding(horizontal = 18.dp, vertical = 10.dp)
            )
        }
        val fraction = if (mode.limitMs > 0) (sessionMs.toFloat() / mode.limitMs).coerceIn(0f, 1f) else 0f
        // Header: close and flash at rest. While a recording is in progress, only the timer and flash stay.
        Row(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding().padding(start = 12.dp, end = 12.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (shots) TakenCount(state.taken.size, Modifier.weight(1f)) { closeCreate(state) }
            else if (inSession) {
                Spacer(Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(OrbitSignal))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        formatDuration(sessionMs) + " / " + formatDuration(mode.limitMs),
                        color = OrbitBone,
                        fontSize = OrbitType.name,
                        fontWeight = FontWeight.SemiBold,
                        style = OverPicture.copy(fontFeatureSettings = "tnum")
                    )
                }
                Spacer(Modifier.weight(1f))
            } else {
                BareIcon(Ph.XBold, "Close") { closeCreate(state) }
                Box(Modifier.weight(1f).padding(horizontal = OrbitSpace.xs), contentAlignment = Alignment.Center) {
                    SongPill(song, onOpen = { countdownJob[0]?.cancel(); countdown = 0; choosingSong = true }, onRemove = { song?.forget(context); state.songToRecord = null })
                }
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
                    .clip(RoundedCornerShape(OrbitRadius.sheet)).background(OrbitVoid.copy(alpha = OrbitAlpha.control))
                    .border(1.dp, OrbitBone.copy(alpha = OrbitAlpha.fill), RoundedCornerShape(OrbitRadius.sheet))
                    .padding(horizontal = 3.dp, vertical = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                RailItem(Ph.TimerBold, if (timerSeconds > 0) "${timerSeconds}s" else "Timer", timerSeconds > 0) {
                    timerSeconds = when (timerSeconds) { 0 -> 3; 3 -> 10; else -> 0 }
                }
                Box(Modifier.width(26.dp).height(1.dp).background(OrbitBone.copy(alpha = OrbitAlpha.line)))
                RailItem(Ph.GridNineBold, "Grid", gridOn) { gridOn = !gridOn }
                Box(Modifier.width(26.dp).height(1.dp).background(OrbitBone.copy(alpha = OrbitAlpha.line)))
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
            val busy = when { liningUp -> "Lining up the song"; joining != null -> "Joining your takes $joining%"; else -> null }
            if (busy != null) Text(
                busy, color = OrbitBone, style = OrbitText.label,
                modifier = Modifier.clip(CircleShape).background(OrbitVoid.copy(alpha = OrbitAlpha.control)).padding(horizontal = OrbitSpace.md, vertical = OrbitSpace.xs)
            )
            if (!inSession && song != null) Text(
                "Films while it plays, for ${formatScrubTime(song.part.forMs)}", color = OrbitBone, style = OrbitText.label,
                modifier = Modifier.clip(CircleShape).background(OrbitVoid.copy(alpha = OrbitAlpha.control)).padding(horizontal = OrbitSpace.md, vertical = OrbitSpace.xs)
            )
            if (!inSession && song == null) {
                Row(
                    Modifier.clip(CircleShape).background(OrbitVoid.copy(alpha = OrbitAlpha.control)).padding(horizontal = 6.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    captureModes.forEachIndexed { i, m ->
                        val selected = i == modeIndex
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.clip(RoundedCornerShape(OrbitRadius.input))
                                .noRippleClickable {
                                    modeIndex = i
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                .padding(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Text(
                                m.label, color = if (selected) OrbitBone else OrbitBone.copy(alpha = OrbitAlpha.soft),
                                fontSize = OrbitType.name, fontWeight = FontWeight.Bold, softWrap = false, style = OverPicture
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
                    if (shots) SessionSideButton(OrbitVoid.copy(alpha = OrbitAlpha.control), OrbitBone.copy(alpha = OrbitAlpha.edge), onClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); state.taken = state.taken.dropLast(1) }) {
                        Icon(Ph.BackspaceBold, "Leave out the last photo", tint = OrbitBone, modifier = Modifier.size(22.dp))
                    } else if (inSession) {
                        SessionSideButton(
                            background = OrbitVoid.copy(alpha = OrbitAlpha.control),
                            border = OrbitBone.copy(alpha = OrbitAlpha.edge),
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                discardLastClip()
                            }
                        ) {
                            Icon(Ph.BackspaceBold, "Delete last clip", tint = OrbitBone, modifier = Modifier.size(22.dp))
                        }
                    } else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        GalleryThumb(photoTick) {
                            if (isPhoto) pickPhotos() else pickVideo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                        }
                        Spacer(Modifier.height(4.dp))
                        Text("Upload", color = OrbitBone, fontSize = OrbitType.meta, fontWeight = FontWeight.Medium, style = OverPicture)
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
                    if (shots) SessionSideButton(OrbitBone, Color.Transparent, onClick = { state.arrange(state.taken) }) {
                        Icon(Ph.CheckBold, "Use these photos", tint = OrbitVoid, modifier = Modifier.size(26.dp))
                    } else if (inSession) {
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
                    } else CameraButton(Ph.CameraRotateBold, "Flip camera", OrbitShutter.side) { flip() }
                }
            }
            if (!inSession && !shots) {
                Spacer(Modifier.height(12.dp))
                CameraTabs(state, Modifier.fillMaxWidth())
            }
        }
        if (choosingSong) SongForCamera(song, onReady = {
            song?.forget(context); state.songToRecord = it; choosingSong = false
            // Time to get into place before the music starts. It can be switched off under Timer.
            if (timerSeconds == 0) timerSeconds = 3
        }, onClose = { choosingSong = false })
    }
}

/** A photo that was just taken joins the ones before it. It is in the gallery already, so leaving loses nothing. */
private suspend fun keepPhoto(state: OrbitState, app: Context, from: Uri) {
    val photo = PhotoFiles.take(app, from)
    if (photo == null) Notice.show("Photo saved to your gallery (Pictures/Orbit)")
    else if (state.createOpen && state.pickedVideo == null && !state.arranging) state.taken = (state.taken + photo.copy(taken = true)).take(PhotoPost.MOST)
}

@Composable
private fun TakenCount(n: Int, modifier: Modifier, onClose: () -> Unit) = Row(modifier, verticalAlignment = Alignment.CenterVertically) {
    BareIcon(Ph.XBold, "Close", onClick = onClose)
    Text(
        if (n == 1) "1 photo" else "$n photos", color = OrbitBone, fontSize = OrbitType.name, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
        style = OverPicture.copy(fontFeatureSettings = "tnum"), modifier = Modifier.weight(1f)
    )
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
        Modifier.size(OrbitSpace.touch, 52.dp).padding(vertical = 6.dp)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, label, tint = if (active) OrbitAccent else OrbitBone, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(2.dp))
        Text(
            label, color = if (active) OrbitAccent else OrbitBone, fontSize = OrbitType.micro,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, maxLines = 1, softWrap = false
        )
    }
}

/** A header icon on the same faint disc as the other camera buttons, so it reads on a white wall. */
@Composable
private fun BareIcon(icon: ImageVector, description: String, highlight: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.size(OrbitSpace.touch).clip(CircleShape).background(if (highlight) OrbitBone.copy(alpha = OrbitAlpha.edge) else OrbitVoid.copy(alpha = OrbitAlpha.control))
            .noRippleClickable(onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center
        ) { Icon(icon, description, tint = OrbitBone, modifier = Modifier.size(OrbitIcon.bar)) }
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
                        label, color = if (selected) OrbitBone else OrbitBone.copy(alpha = OrbitAlpha.soft),
                        fontSize = OrbitType.name, fontWeight = FontWeight.Bold, softWrap = false, style = OverPicture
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
        CameraButton(Ph.ImageBold, "Gallery", OrbitShutter.side, onClick)
    } else {
        Image(
            bmp.asImageBitmap(), "Gallery",
            Modifier.size(OrbitShutter.side).clip(RoundedCornerShape(OrbitRadius.input))
                .border(2.dp, OrbitBone, RoundedCornerShape(OrbitRadius.input))
                .noRippleClickable(onClick = onClick),
            contentScale = ContentScale.Crop
        )
    }
}

@Composable
private fun CameraButton(icon: ImageVector, description: String, size: androidx.compose.ui.unit.Dp = OrbitSpace.touch, onClick: () -> Unit) {
    Box(
        Modifier.size(size).clip(CircleShape).background(OrbitVoid.copy(alpha = OrbitAlpha.control))
            .noRippleClickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, description, tint = OrbitBone, modifier = Modifier.size(OrbitShutter.sideIcon))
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
        Modifier.size(OrbitShutter.side).clip(CircleShape).background(background)
            .border(1.dp, border, CircleShape)
            .noRippleClickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { content() }
}
