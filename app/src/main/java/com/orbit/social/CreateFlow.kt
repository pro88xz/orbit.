package com.orbit.social

import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.CloseFullscreen
import androidx.compose.material.icons.outlined.FaceRetouchingNatural
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.PhotoFilter
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.Portrait
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.filled.Add
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import android.Manifest
import androidx.camera.core.FocusMeteringAction
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import android.content.ContentValues
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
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
import androidx.compose.material.icons.outlined.FlashOff
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material.icons.outlined.FlipCameraAndroid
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
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Range
import androidx.compose.foundation.Image
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val CfMuted = Color.White.copy(alpha = 0.60f)
private val CfError = Color(0xFFFF6B6B)
private val CfChip = Color.Black

private const val TAB_CAMERA = 0
private const val TAB_TEMPLATES = 1
private const val TAB_LIVE = 2
private val createTabs = listOf("Camera", "Templates", "Live")

private fun soon(context: Context, what: String) {
    Notice.show("$what is coming soon")
}

private fun closeCreate(state: OrbitState) {
    state.pickedVideo = null
    state.textOpen = false
    state.createTab = TAB_CAMERA
    state.createOpen = false
}

/**
 * The Create hub: Camera, Templates and Live, plus the Text composer. Camera, gallery, recording,
 * photo, flash and flip are live. Everything marked "coming soon" is a placeholder awaiting wiring.
 */
@Composable
internal fun CreateFlow(state: OrbitState) {
    val picked = state.pickedVideo
    // Back steps out one level at a time; leaving the New video screen also cancels an upload.
    BackHandler {
        when {
            picked != null -> state.pickedVideo = null
            state.textOpen -> state.textOpen = false
            state.createTab != TAB_CAMERA -> state.createTab = TAB_CAMERA
            else -> closeCreate(state)
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when {
            picked != null -> Box(Modifier.statusBarsPadding()) { PostVideoScreen(state, picked) }
            state.textOpen -> Box(Modifier.statusBarsPadding()) { TextMomentScreen(state) }
            state.createTab == TAB_TEMPLATES -> Box(Modifier.statusBarsPadding()) { TemplatesScreen(state) }
            else -> CameraScreen(state)
        }
    }
}

@Composable
private fun ChooseVideoScreen(state: OrbitState, onAllowCamera: (() -> Unit)? = null) {
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) state.pickedVideo = uri
    }
    val choose = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).height(46.dp)) {
            Icon(
                Icons.Outlined.Close, "Close", tint = Color.White,
                modifier = Modifier.align(Alignment.CenterStart).size(34.dp).noRippleClickable { closeCreate(state) }
            )
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(Modifier.size(200.dp).noRippleClickable { choose() }, contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val r = size.minDimension / 2
                    drawCircle(Color.White.copy(alpha = 0.14f), r - 2.dp.toPx(), style = Stroke(2.dp.toPx()))
                    drawCircle(OrbitAccent.copy(alpha = .55f), r * .66f, style = Stroke(2.dp.toPx()))
                    drawCircle(OrbitAccent, 7.dp.toPx(), Offset(center.x + r * .66f * .7f, center.y - r * .66f * .7f))
                }
                Icon(Icons.Outlined.Image, "Choose a video", tint = OrbitAccent, modifier = Modifier.size(44.dp))
            }
            Spacer(Modifier.height(28.dp))
            Text("Share something original", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(
                "Pick a video from your phone. Videos that carry another app's watermark are blocked.",
                color = CfMuted, fontSize = 14.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.padding(top = 8.dp)
            )
            Spacer(Modifier.height(24.dp))
            Button(
                onClick = { choose() },
                colors = ButtonDefaults.buttonColors(containerColor = OrbitAccent, contentColor = OrbitOnAccent),
                shape = RoundedCornerShape(12.dp)
            ) { Text("Choose a video", fontWeight = FontWeight.Bold) }
            if (onAllowCamera != null) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "Allow camera to record in Orbit", color = OrbitAccent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.noRippleClickable { onAllowCamera() }.padding(10.dp)
                )
            }
        }
    }
}

internal fun deviceHandle(context: Context): String {
    val prefs = context.getSharedPreferences("orbit", Context.MODE_PRIVATE)
    return prefs.getString("handle", null)
        ?: "creator${(1000..9999).random()}".also { prefs.edit().putString("handle", it).apply() }
}

private data class VideoInfo(val durationMs: Long, val sizeBytes: Long, val width: Int = 0, val height: Int = 0)

private fun formatDuration(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(total / 60, total % 60)
}

private val suggestedTags = listOf("#orbit", "#discover", "#community", "#funny", "#music", "#learn")

@Composable
private fun TagChip(label: String, onClick: () -> Unit) {
    Text(
        label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(18.dp)).background(CfChip)
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(18.dp))
            .noRippleClickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    )
}

/**
 * "New video": the chosen video plays live (looping) so you see exactly what people will see, with a
 * caption and quick hashtags. Share uploads it and puts it at the top of the feed.
 */
@Composable
private fun PostVideoScreen(state: OrbitState, uri: Uri) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var caption by remember { mutableStateOf("") }
    var progress by remember { mutableStateOf<Float?>(null) } // null = not uploading
    var error by remember { mutableStateOf<String?>(null) }
    var muted by remember { mutableStateOf(true) }
    val uploading = progress != null
    val handle = remember { deviceHandle(context) }

    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { picked ->
        if (picked != null && progress == null) state.pickedVideo = picked
    }
    val info by produceState<VideoInfo?>(null, uri) {
        value = withContext(Dispatchers.IO) {
            val size = context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L
            } ?: -1L
            val meta = runCatching {
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(context, uri)
                    Triple(
                        r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L,
                        r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0,
                        r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                    )
                } finally { r.release() }
            }.getOrDefault(Triple(0L, 0, 0))
            VideoInfo(meta.first, size, meta.second, meta.third)
        }
    }
    val tooBig = (info?.sizeBytes ?: -1L) > SupabaseApi.MAX_VIDEO_BYTES

    // Orbit is for original videos: scan before anything is uploaded for another app's watermark.
    val scan by produceState<WatermarkCheck.Result?>(null, uri) {
        value = try {
            WatermarkCheck.scan(context, uri)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // If the scan itself cannot run on this phone, don't lock people out of posting.
            WatermarkCheck.Result.Clear
        }
    }
    val quality by produceState<String?>(null, uri) {
        value = try {
            QualityCheck.problem(context, uri)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ""
        }
    }
    val scanning = scan == null || quality == null
    val blockedBrand = (scan as? WatermarkCheck.Result.Blocked)?.brand
    val canPost = !tooBig && scan is WatermarkCheck.Result.Clear && quality == ""

    // Live preview: the real file, looping, silent until tapped. Paused when the app goes to the background.
    val player = remember(uri) {
        ExoPlayer.Builder(context.applicationContext).build().apply {
            setMediaItem(MediaItem.fromUri(uri))
            repeatMode = Player.REPEAT_MODE_ONE
            volume = 0f
            playWhenReady = true
            prepare()
        }
    }
    DisposableEffect(player) {
        val lifecycle = (context as? ComponentActivity)?.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) player.pause()
            else if (event == Lifecycle.Event.ON_START) player.play()
        }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer); player.release() }
    }
    LaunchedEffect(muted, player) { player.volume = if (muted) 0f else 1f }

    fun addTag(tag: String) {
        if (uploading) return
        if (tag == "@") { caption = (caption + "@").take(2200); return }
        if (caption.split(" ", "\n").contains(tag)) return
        val gap = if (caption.isEmpty() || caption.endsWith(" ") || caption.endsWith("\n")) "" else " "
        caption = (caption + gap + tag + " ").take(2200)
    }

    fun publish() {
        if (uploading || !canPost) return
        if (Auth.email(context) == null) {
            error = "Sign in to share a video."
            return
        }
        error = null
        progress = 0f
        scope.launch {
            try {
                val privacy = SupabaseApi.loadPrivacy(context)
                val hash = if (privacy?.nearbyOptIn == true) coarseGeohash(context) else null
                val meta = info ?: withContext(Dispatchers.IO) {
                    val r = MediaMetadataRetriever()
                    try {
                        r.setDataSource(context, uri)
                        VideoInfo(
                            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L,
                            -1L,
                            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0,
                            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                        )
                    } finally { r.release() }
                }
                val post = SupabaseApi.publishVideo(
                    context = context,
                    resolver = context.contentResolver,
                    uri = uri,
                    caption = caption.trim(),
                    width = meta.width,
                    height = meta.height,
                    durationMs = meta.durationMs,
                    watermarkClear = scan is WatermarkCheck.Result.Clear,
                    qualityOk = quality == "",
                    geohash = hash,
                    region = null
                ) { progress = it }
                state.posts = listOf(post) + state.posts.filter { it.key != post.key }
                state.yourOrbitPosts = listOf(post) + state.yourOrbitPosts.filter { it.key != post.key }
                Notice.show("Your video is live")
                state.tab = 0
                state.feed = 0
                closeCreate(state)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = (e as? UploadException)?.message ?: "Couldn't upload. Check your connection and try again."
                progress = null
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).height(46.dp)) {
            Icon(
                Icons.Outlined.Close, "Back", tint = Color.White,
                modifier = Modifier.align(Alignment.CenterStart).size(34.dp).noRippleClickable { state.pickedVideo = null }
            )
            Text("New video", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Center))
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Box(
                    Modifier.width(168.dp).aspectRatio(9f / 16f).clip(RoundedCornerShape(18.dp))
                        .background(Color.Black)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { muted = !muted }
                ) {
                    VideoPlayer(player, Modifier.fillMaxSize())
                    Box(
                        Modifier.align(Alignment.BottomStart).padding(10.dp).size(34.dp).clip(CircleShape)
                            .background(Color.Black.copy(alpha = .55f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                            if (muted) "Sound off" else "Sound on",
                            tint = Color.White, modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text("Creating as", color = CfMuted, fontSize = 13.sp)
                    Text(handle, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(14.dp))
                    info?.let { i ->
                        val parts = buildList {
                            if (i.durationMs > 0) add(formatDuration(i.durationMs))
                            if (i.sizeBytes > 0) add("%.1f MB".format(i.sizeBytes / 1_048_576.0))
                        }
                        if (parts.isNotEmpty()) Text(parts.joinToString("  ·  "), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("Tap the video to turn sound on or off.", color = CfMuted, fontSize = 13.sp)
                    Spacer(Modifier.height(16.dp))
                    Text(
                        "Change video", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(RoundedCornerShape(18.dp)).border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(18.dp))
                            .noRippleClickable(enabled = !uploading) {
                                pickVideo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                            }
                            .padding(horizontal = 16.dp, vertical = 9.dp)
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
            OutlinedTextField(
                value = caption,
                onValueChange = { if (!uploading) caption = it.take(2200) },
                placeholder = { Text("Say something about your video…", color = CfMuted) },
                minLines = 3,
                maxLines = 6,
                enabled = !uploading,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    disabledTextColor = CfMuted,
                    focusedBorderColor = OrbitAccent,
                    unfocusedBorderColor = Color.White.copy(alpha = 0.14f),
                    cursorColor = OrbitAccent
                )
            )
            Text(
                "${caption.length}/2200", color = CfMuted, fontSize = 12.sp,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End
            )
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TagChip("@ mention") { addTag("@") }
                suggestedTags.forEach { tag -> TagChip(tag) { addTag(tag) } }
            }
            Spacer(Modifier.height(18.dp))
            Text(
                "Public: anyone can watch it as soon as you share it. Only share original videos: ones with another app's watermark, like TikTok's, aren't allowed.",
                color = CfMuted, fontSize = 13.sp
            )
            if (scanning) {
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OrbitLoader(diameter = 26.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Checking your video…", color = CfMuted, fontSize = 14.sp)
                }
            }
            blockedBrand?.let { brand ->
                Spacer(Modifier.height(12.dp))
                Text(
                    "This video has a $brand watermark, so it can't be shared on Orbit. Share your original version without the logo, or pick a different video.",
                    color = CfError, fontSize = 14.sp, fontWeight = FontWeight.SemiBold
                )
            }
            quality?.takeIf { it.isNotEmpty() }?.let {
                Spacer(Modifier.height(12.dp))
                Text(it, color = CfError, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            if (tooBig) {
                Spacer(Modifier.height(12.dp))
                Text(
                    "This video is ${(info?.sizeBytes ?: 0) / 1_048_576} MB. Orbit accepts videos up to 50 MB, so pick a shorter one.",
                    color = CfError, fontSize = 14.sp, fontWeight = FontWeight.SemiBold
                )
            }
            error?.let {
                Spacer(Modifier.height(12.dp))
                Text(it, color = CfError, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(16.dp))
        }
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            progress?.let { p ->
                LinearProgressIndicator(
                    progress = { p },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                    color = OrbitAccent,
                    trackColor = Color.White.copy(alpha = 0.14f)
                )
                Spacer(Modifier.height(10.dp))
            }
            Button(
                onClick = { publish() },
                enabled = !uploading && canPost,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = OrbitAccent, contentColor = OrbitOnAccent, disabledContainerColor = Color.Black, disabledContentColor = CfMuted
                ),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(
                    when {
                        progress == null && scanning -> "Checking video…"
                        progress == null && (blockedBrand != null || !quality.isNullOrEmpty()) -> "Can't share this video"
                        progress == null -> if (error != null) "Try again" else "Share"
                        progress!! < 1f -> "Uploading ${(progress!! * 100).toInt()}%"
                        else -> "Going live…"
                    },
                    fontSize = 17.sp, fontWeight = FontWeight.Bold
                )
            }
        }
    }
}


// ───────────────────────────── Camera ─────────────────────────────

/**
 * limitMs == 0 is a photo, -1 opens the Text composer, and 10m is a placeholder (uploads are capped
 * at 50 MB, so a 10-minute clip can't be shared yet). Bitrates keep a full-length clip under the cap.
 */
private data class CaptureMode(val label: String, val limitMs: Long, val bitrate: Int)

private val captureModes = listOf(
    CaptureMode("15s", 15_000L, 2_500_000),
    CaptureMode("60s", 60_000L, 2_200_000),
    CaptureMode("3m", 180_000L, 1_800_000),
    CaptureMode("Photo", 0L, 0)
)

private fun hasPermission(context: Context, permission: String) =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

private data class RecordedClip(val uri: Uri, val durationMs: Long)

/** Asks for camera access; until it's granted, the gallery picker is still available. */
@Composable
private fun CameraScreen(state: OrbitState) {
    val context = LocalContext.current
    var cameraGranted by remember { mutableStateOf(hasPermission(context, Manifest.permission.CAMERA)) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        cameraGranted = hasPermission(context, Manifest.permission.CAMERA)
    }
    val ask = { permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) }
    LaunchedEffect(Unit) { if (!cameraGranted) ask() }
    if (cameraGranted) CameraCapture(state) else Box(Modifier.statusBarsPadding()) { ChooseVideoScreen(state, onAllowCamera = { ask() }) }
}

@Composable
private fun CameraCapture(state: OrbitState) {
    val context = LocalContext.current
    val owner = context as? ComponentActivity
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) state.pickedVideo = uri
    }
    var modeIndex by remember { mutableIntStateOf(1) }
    val mode = captureModes[modeIndex]
    val isPhoto = mode.limitMs == 0L
    var lens by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var flashOn by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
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
    var exposureIndex by remember { mutableIntStateOf(0) }
    var photoTick by remember { mutableIntStateOf(0) }
    var exposureRange by remember { mutableStateOf(0..0) }
    var showBrightness by remember { mutableStateOf(false) }
    var focusPoint by remember { mutableStateOf<Offset?>(null) }
    val holder = remember { arrayOfNulls<Recording>(1) }
    val countdownJob = remember { arrayOfNulls<Job>(1) }
    // False once the screen is gone, so a late "recording finished" doesn't open the New video screen.
    val alive = remember { booleanArrayOf(true) }

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            // TextureView-based, so the rounded corners clip the preview.
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    val imageCapture = remember { ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build() }
    val videoCapture = remember(modeIndex) {
        val recorder = Recorder.Builder()
            .setQualitySelector(QualitySelector.from(Quality.HD, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)))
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
    DisposableEffect(lens, isPhoto, videoCapture) {
        var provider: ProcessCameraProvider? = null
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (owner != null) {
                val p = future.get()
                provider = p
                val preview = Preview.Builder().setTargetFrameRate(Range(15, 30)).build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                val selector = CameraSelector.Builder().requireLensFacing(lens).build()
                runCatching {
                    p.unbindAll()
                    camera = if (isPhoto) p.bindToLifecycle(owner, selector, preview, imageCapture)
                    else p.bindToLifecycle(owner, selector, preview, videoCapture)
                }.onFailure {
                    Notice.show("Couldn't start the camera")
                }
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose { provider?.unbindAll() }
    }
    // A fresh camera binding starts at 1x and default brightness; read what this lens supports.
    LaunchedEffect(camera) {
        val info = camera?.cameraInfo
        val zs = info?.zoomState?.value
        zoomRange = (zs?.minZoomRatio ?: 1f)..(zs?.maxZoomRatio ?: 1f)
        zoomRatio = zs?.zoomRatio ?: 1f
        val ex = info?.exposureState
        exposureRange = if (ex != null && ex.isExposureCompensationSupported) {
            ex.exposureCompensationRange.lower..ex.exposureCompensationRange.upper
        } else 0..0
        // Start about +0.8 EV brighter: CameraX previews run darker than the stock camera in dim rooms.
        val step = ex?.exposureCompensationStep?.toFloat() ?: 0f
        val lift = if (exposureRange.endInclusive > 0 && step > 0f) (0.8f / step + 0.5f).toInt().coerceIn(0, exposureRange.endInclusive) else 0
        exposureIndex = lift
        if (lift != 0) camera?.cameraControl?.setExposureCompensationIndex(lift)
        showBrightness = false
    }
    LaunchedEffect(flashOn, camera, isPhoto) {
        imageCapture.flashMode = if (flashOn) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
        // Video uses the torch; photos use the flash.
        camera?.cameraControl?.enableTorch(flashOn && !isPhoto)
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
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, stamp())
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/Orbit")
        }
        val options = ImageCapture.OutputFileOptions.Builder(
            context.contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values
        ).build()
        imageCapture.takePicture(options, ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                photoTick++
                Notice.show("Photo saved to your gallery (Pictures/Orbit)")
            }
            override fun onError(exception: ImageCaptureException) {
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
                state.pickedVideo = merged
            }
        }
    }

    fun startRecording() {
        val remaining = (mode.limitMs - clipsRef[0].sumOf { it.durationMs }).coerceAtLeast(0L)
        if (remaining < 400L) {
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
                    val ok = !event.hasError() || event.error == VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED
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

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView({ previewView }, Modifier.fillMaxSize())
        // Tap to focus, pinch to zoom.
        Box(
            Modifier.fillMaxSize()
                .pointerInput(Unit) { detectTapGestures(onTap = { focusAt(it) }) }
                .pointerInput(Unit) { detectTransformGestures { _, _, zoom, _ -> if (zoom != 1f) setZoom(zoomRatio * zoom) } }
        )
        if (gridOn) Canvas(Modifier.fillMaxSize()) {
            val line = Color.White.copy(alpha = .35f)
            for (i in 1..2) {
                drawLine(line, Offset(size.width * i / 3f, 0f), Offset(size.width * i / 3f, size.height), 1.dp.toPx())
                drawLine(line, Offset(0f, size.height * i / 3f), Offset(size.width, size.height * i / 3f), 1.dp.toPx())
            }
        }
        focusPoint?.let { p ->
            Canvas(Modifier.fillMaxSize()) {
                val half = 36.dp.toPx(); val len = 14.dp.toPx(); val w = 1.5.dp.toPx(); val c = Color.White
                for (sx in listOf(-1f, 1f)) for (sy in listOf(-1f, 1f)) {
                    val corner = Offset(p.x + sx * half, p.y + sy * half)
                    drawLine(c, corner, Offset(corner.x - sx * len, corner.y), w)
                    drawLine(c, corner, Offset(corner.x, corner.y - sy * len), w)
                }
                drawCircle(c, 11.dp.toPx(), p, style = Stroke(w))
                drawCircle(c, 2.dp.toPx(), p)
            }
        }
        // Shade the top (logo, buttons) and fade the bottom into black for the controls.
        Box(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().height(180.dp)
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .45f), Color.Transparent)))
        )
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(330.dp)
                .background(Brush.verticalGradient(0f to Color.Transparent, .55f to Color.Black.copy(alpha = .7f), 1f to Color.Black.copy(alpha = .92f)))
        )
        if (countdown > 0) Text(
            "$countdown", color = Color.White, fontSize = 96.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.Center)
        )
        val fraction = if (mode.limitMs > 0) (sessionMs.toFloat() / mode.limitMs).coerceIn(0f, 1f) else 0f
        if (!inSession) Box(
            Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 8.dp).height(44.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                Modifier.height(40.dp).clip(RoundedCornerShape(20.dp)).background(Color.Black.copy(alpha = .35f))
                    .border(1.dp, Color.White.copy(alpha = .2f), RoundedCornerShape(20.dp))
                    .noRippleClickable { soon(context, "Add sound") }.padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Ph.MusicNotesFill, null, tint = Color.White, modifier = Modifier.size(19.dp))
                Spacer(Modifier.width(8.dp))
                Text("Add sound", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, softWrap = false)
            }
        }
        // Header: close / flash / more at rest. While a recording is in progress, only the timer and flash stay.
        Row(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding().padding(start = 12.dp, end = 12.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (inSession) {
                Spacer(Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(Color(0xFFFF3B30)))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        formatDuration(sessionMs) + " / " + formatDuration(mode.limitMs),
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                }
                Spacer(Modifier.weight(1f))
            } else {
                BareIcon(Icons.Outlined.Close, "Close") { closeCreate(state) }
                Spacer(Modifier.weight(1f))
            }
            BareIcon(
                if (flashOn) Icons.Outlined.FlashOn else Icons.Outlined.FlashOff,
                if (flashOn) "Flash on" else "Flash off",
                highlight = flashOn
            ) { flashOn = !flashOn }
            if (!inSession) {
                Spacer(Modifier.width(6.dp))
                Box {
                    BareIcon(Icons.Outlined.MoreHoriz, "More") { menuOpen = true }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, modifier = Modifier.background(Color.Black)) {
                        listOf<Pair<String, () -> Unit>>(
                            "Soundtrack" to { soon(context, "Soundtrack") },
                            "Layout" to { soon(context, "Layouts") },
                            "Zoom" to { soon(context, "Zoom") },
                            "Retouch" to { soon(context, "Retouch") },
                            "Templates" to { state.createTab = TAB_TEMPLATES },
                            "Text" to { state.textOpen = true },
                            "Live" to { soon(context, "Live") },
                            "Close" to { closeCreate(state) }
                        ).forEach { (label, action) ->
                            DropdownMenuItem(text = { Text(label, color = Color.White) }, onClick = { menuOpen = false; action() })
                        }
                    }
                }
            }
        }
        // Right rail: flip, timer, grid, looks.
        if (!inSession) {
            Column(
                Modifier.align(Alignment.CenterEnd).padding(end = 12.dp, bottom = 40.dp)
                    .clip(RoundedCornerShape(22.dp)).background(Color.Black.copy(alpha = .3f))
                    .border(1.dp, Color.White.copy(alpha = .12f), RoundedCornerShape(22.dp))
                    .padding(horizontal = 3.dp, vertical = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                RailItem(Icons.Outlined.Timer, if (timerSeconds > 0) "${timerSeconds}s" else "Timer", timerSeconds > 0) {
                    timerSeconds = when (timerSeconds) { 0 -> 3; 3 -> 10; else -> 0 }
                }
                Box(Modifier.width(26.dp).height(1.dp).background(Color.White.copy(alpha = .16f)))
                RailItem(Icons.Outlined.GridView, "Grid", gridOn) { gridOn = !gridOn }
                Box(Modifier.width(26.dp).height(1.dp).background(Color.White.copy(alpha = .16f)))
                RailItem(Icons.Outlined.AutoAwesome, "Looks", false) { soon(context, "Looks") }
            }
        }
        // Bottom: lengths, gallery / shutter / flip, then Create - Saved - Drafts.
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(bottom = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (!inSession) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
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
                                m.label, color = if (selected) Color.White else Color.White.copy(alpha = .6f),
                                fontSize = 17.sp, fontWeight = FontWeight.Bold, softWrap = false
                            )
                            Spacer(Modifier.height(4.dp))
                            Box(Modifier.size(5.dp).clip(CircleShape).background(if (selected) Color.White else Color.Transparent))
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
                            background = Color.Black.copy(alpha = .45f),
                            border = Color.White.copy(alpha = .28f),
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                discardLastClip()
                            }
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.Backspace, "Delete last clip", tint = Color.White, modifier = Modifier.size(22.dp))
                        }
                    } else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        GalleryThumb(photoTick) {
                            pickVideo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                        }
                        Spacer(Modifier.height(4.dp))
                        Text("Upload", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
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
                            background = Color.White,
                            border = Color.Transparent,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                completeRecording()
                            }
                        ) {
                            Icon(Icons.Filled.Check, "Finish recording", tint = Color.Black, modifier = Modifier.size(26.dp))
                        }
                    } else CameraButton(Icons.Outlined.Cameraswitch, "Flip camera", 56.dp) { flip() }
                }
            }
            if (!inSession) {
                Spacer(Modifier.height(12.dp))
                CameraTabs(state, Modifier.fillMaxWidth())
            }
        }
    }
}

/** One button on the right rail: the icon with its label under it, inside the shared capsule. Brighter when it's switched on. */
@Composable
private fun RailItem(icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.width(38.dp).padding(vertical = 7.dp)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, label, tint = if (active) OrbitAccent else Color.White, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(2.dp))
        Text(
            label, color = if (active) OrbitAccent else Color.White, fontSize = 10.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, maxLines = 1, softWrap = false
        )
    }
}

/** A header icon with no background disc. */
@Composable
private fun BareIcon(icon: ImageVector, description: String, highlight: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).background(if (highlight) Color.White.copy(alpha = .25f) else Color.Transparent)
            .noRippleClickable(onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Icon(icon, description, tint = Color.White, modifier = Modifier.size(26.dp)) }
}

/** Create - Live - Drafts. Create is this camera; the other two are placeholders. */
@Composable
private fun CameraTabs(state: OrbitState, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(36.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
        listOf("Create", "Live", "Drafts").forEachIndexed { i, label ->
            val selected = i == 0
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                    if (i == 0) state.createTab = TAB_CAMERA else soon(context, label)
                }
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (label == "Live") {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(Color(0xFFFF2D55)))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        label, color = if (selected) Color.White else Color.White.copy(alpha = .5f),
                        fontSize = 17.sp, fontWeight = FontWeight.Bold, softWrap = false
                    )
                }
                Spacer(Modifier.height(4.dp))
                Box(Modifier.size(5.dp).clip(CircleShape).background(if (selected) Color.White else Color.Transparent))
            }
        }
    }
}

/** Newest photo or video on the phone as a small thumbnail (Android 10+). Without media access it only sees Orbit's own captures. */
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
    val mediaPerms = if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
        else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    var access by remember { mutableIntStateOf(0) }
    val askMedia = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { access++ }
    // Ask once, so the thumbnail can show your latest photo like other camera apps; denying just keeps Orbit's own captures.
    LaunchedEffect(Unit) {
        val prefs = context.getSharedPreferences("orbit", Context.MODE_PRIVATE)
        if (!mediaPerms.all { hasPermission(context, it) } && !prefs.getBoolean("askedMedia", false)) {
            prefs.edit().putBoolean("askedMedia", true).apply()
            askMedia.launch(mediaPerms)
        }
    }
    LaunchedEffect(refresh, access) { thumb = withContext(Dispatchers.IO) { latestOrbitThumb(context) } }
    val bmp = thumb
    if (bmp == null) {
        CameraButton(Icons.Outlined.Image, "Gallery", 50.dp, onClick)
    } else {
        Image(
            bmp.asImageBitmap(), "Gallery",
            Modifier.size(50.dp).clip(RoundedCornerShape(13.dp))
                .border(1.5.dp, Color.White, RoundedCornerShape(13.dp))
                .noRippleClickable(onClick = onClick),
            contentScale = ContentScale.Crop
        )
    }
}

/** Camera - Templates - Live. The selected tab is white with a small dot under it. */
@Composable
private fun CreateTabs(state: OrbitState, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(30.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        createTabs.forEachIndexed { i, label ->
            val selected = state.createTab == i
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                    if (i == TAB_LIVE) soon(context, "Live") else state.createTab = i
                }
            ) {
                Text(
                    label, color = if (selected) OrbitAccent else Color.White.copy(alpha = .6f),
                    fontSize = 15.sp, fontWeight = FontWeight.Bold, softWrap = false
                )
                Spacer(Modifier.height(4.dp))
                Box(Modifier.size(5.dp).clip(CircleShape).background(if (selected) OrbitAccent else Color.Transparent))
            }
        }
    }
}

// ───────────────────────────── Templates (placeholders) ─────────────────────────────

private data class Template(val name: String, val height: Int, val top: Color, val bottom: Color)

private val templates = listOf(
    Template("Golden hour", 250, Color(0xFFFFB36B), Color(0xFF9A3B2E)),
    Template("Glow up", 210, Color(0xFF6FC3FF), Color(0xFF2E5E9A)),
    Template("Beat drop", 230, Color(0xFF7BE0A0), Color(0xFF14503A)),
    Template("Slow motion", 200, Color(0xFF4CC8C2), Color(0xFF16405A)),
    Template("Day in my life", 240, Color(0xFFFF8A5B), Color(0xFFB0243F)),
    Template("Sunset loop", 190, Color(0xFFFFD36B), Color(0xFFE0568C)),
    Template("Mirror mix", 220, Color(0xFFE0E0E8), Color(0xFF1F2430)),
    Template("City lights", 260, Color(0xFF5B8CFF), Color(0xFF0F1B2E))
)
private val templateTabs = listOf("For You", "Songs", "Trending", "AI", "Recaps")
private val editTools = listOf(
    Icons.Outlined.PhotoFilter to "Photo editor",
    Icons.Outlined.Movie to "Auto edit",
    Icons.Outlined.ClosedCaption to "Captions",
    Icons.Outlined.Portrait to "Cutout"
)

/** The Create hub. Only "New video" works; the editing tools, drafts, search and templates are placeholders. */
@Composable
private fun TemplatesScreen(state: OrbitState) {
    val context = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    val list = remember(tab) { templates.shuffled(java.util.Random(tab.toLong())) }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).height(46.dp)) {
            Icon(
                Icons.Outlined.Close, "Close", tint = Color.White,
                modifier = Modifier.align(Alignment.CenterStart).size(34.dp).noRippleClickable { closeCreate(state) }
            )
            Text("Create", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Center))
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp)) {
            editTools.forEach { (icon, label) ->
                Column(
                    Modifier.weight(1f).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { soon(context, label) },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        Modifier.size(56.dp).clip(CircleShape).border(1.5.dp, OrbitAccent.copy(alpha = .7f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) { Icon(icon, label, tint = OrbitAccent, modifier = Modifier.size(26.dp)) }
                    Spacer(Modifier.height(8.dp))
                    Text(label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium, softWrap = false)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 22.dp).height(86.dp)) {
            Column(
                Modifier.weight(3.2f).fillMaxSize().clip(RoundedCornerShape(18.dp)).background(OrbitAccent)
                    .noRippleClickable { state.createTab = TAB_CAMERA },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(Modifier.size(32.dp).border(2.5.dp, OrbitOnAccent, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Add, null, tint = OrbitOnAccent, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.height(6.dp))
                Text("New video", color = OrbitOnAccent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(12.dp))
            Column(
                Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(18.dp)).background(CfChip)
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(18.dp))
                    .noRippleClickable { soon(context, "Drafts") },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(Icons.Outlined.Folder, null, tint = Color.White, modifier = Modifier.size(28.dp))
                Spacer(Modifier.height(4.dp))
                Text("Drafts", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 22.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Templates", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(Color.Black)
                    .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape)
                    .noRippleClickable { soon(context, "Template search") },
                contentAlignment = Alignment.Center
            ) { Icon(Ph.MagnifyingGlassBold, "Search templates", tint = Color.White, modifier = Modifier.size(24.dp)) }
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(26.dp)
        ) {
            templateTabs.forEachIndexed { i, label ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { tab = i }
                ) {
                    Text(
                        label, fontSize = 17.sp, fontWeight = FontWeight.Bold, softWrap = false,
                        color = if (tab == i) OrbitAccent else CfMuted
                    )
                    Spacer(Modifier.height(6.dp))
                    Box(
                        Modifier.width(26.dp).height(3.dp).clip(RoundedCornerShape(2.dp))
                            .background(if (tab == i) OrbitAccent else Color.Transparent)
                    )
                }
            }
        }
        LazyVerticalStaggeredGrid(
            columns = StaggeredGridCells.Fixed(2),
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalItemSpacing = 14.dp
        ) {
            items(list) { t ->
                Column(Modifier.noRippleClickable { soon(context, "Templates") }) {
                    Box(
                        Modifier.fillMaxWidth().height(t.height.dp).clip(RoundedCornerShape(20.dp))
                            .background(Brush.verticalGradient(listOf(t.top, t.bottom)))
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(t.name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text("Coming soon", color = CfMuted, fontSize = 13.sp, maxLines = 1)
                }
            }
        }
        CreateTabs(state, Modifier.fillMaxWidth().padding(vertical = 12.dp))
    }
}

/** The Text mode composer. A placeholder: it takes your words but nothing is posted yet. */
@Composable
private fun TextMomentScreen(state: OrbitState) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Text", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text(
                "Close", color = OrbitAccent, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.noRippleClickable { state.textOpen = false }
            )
        }
        Spacer(Modifier.height(24.dp))
        Text("Share a thought or moment.", color = CfMuted, fontSize = 14.sp)
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = state.draft, onValueChange = { state.draft = it },
            modifier = Modifier.fillMaxWidth().weight(1f), shape = RoundedCornerShape(12.dp),
            placeholder = { Text("What's on your mind?", color = CfMuted) },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = OrbitAccent, cursorColor = OrbitAccent,
                focusedTextColor = Color.White, unfocusedTextColor = Color.White
            )
        )
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Image, null, tint = OrbitAccent)
            Text("  Add photo or video", color = CfMuted, fontSize = 14.sp)
            Spacer(Modifier.weight(1f))
            Button(
                onClick = { soon(context, "Text posts") },
                enabled = state.draft.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = OrbitAccent, contentColor = OrbitOnAccent),
                shape = RoundedCornerShape(12.dp)
            ) { Text("Share", fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable
private fun CameraButton(icon: ImageVector, description: String, size: androidx.compose.ui.unit.Dp = 42.dp, onClick: () -> Unit) {
    Box(
        Modifier.size(size).clip(CircleShape).background(Color.Black.copy(alpha = .4f))
            .noRippleClickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, description, tint = Color.White, modifier = Modifier.size(size * .5f))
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
            if (session) {
                drawArc(
                    Color.White.copy(alpha = 0.14f), startAngle = 0f, sweepAngle = 360f, useCenter = false,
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
                        Color.Black.copy(alpha = .45f),
                        Offset(center.x + tickInner * c, center.y + tickInner * s),
                        Offset(center.x + tickOuter * c, center.y + tickOuter * s),
                        strokeWidth = 1.4.dp.toPx()
                    )
                }
                if (p > 0f) {
                    drawArc(
                        Color.White, startAngle = -90f, sweepAngle = 360f * p, useCenter = false,
                        topLeft = topLeft, size = arcSize, style = Stroke(stroke, cap = StrokeCap.Round)
                    )
                }
                val a = Math.toRadians(-90.0 + 360.0 * p)
                drawCircle(
                    Color.White, radius = 7.dp.toPx(),
                    center = Offset(center.x + ringR * Math.cos(a).toFloat(), center.y + ringR * Math.sin(a).toFloat())
                )
            } else {
                drawArc(
                    Color.White, startAngle = 0f, sweepAngle = 360f, useCenter = false,
                    topLeft = topLeft, size = arcSize, style = Stroke(stroke)
                )
            }
        }
        if (inner > 0.dp) {
            Box(Modifier.size(inner).clip(RoundedCornerShape(corner)).background(Color.White))
        }
    }
}
