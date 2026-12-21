package com.orbit.social

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CloseFullscreen
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.FaceRetouchingNatural
import androidx.compose.material.icons.outlined.FlashOff
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PhotoFilter
import androidx.compose.material.icons.outlined.Portrait
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val CfMuted = Color(0xFF8E8E93)
private val CfViolet = Color(0xFF8B6CFF)
private val CfRed = Color(0xFFFF3B5C)
private val CfChip = Color(0xFF1F1F1F)

private val captureModes = listOf("10m", "60s", "15s", "PHOTO", "TEXT")
private const val MODE_PHOTO = 3
private const val MODE_TEXT = 4
private val createTabs = listOf("CAMERA", "CREATE", "LIVE")
private const val TAB_CAMERA = 0
private const val TAB_CREATE = 1
private const val TAB_LIVE = 2

private fun soon(context: android.content.Context, what: String) {
    Toast.makeText(context, "$what is coming soon", Toast.LENGTH_SHORT).show()
}

private fun closeCreate(state: OrbitState) {
    state.createTab = TAB_CAMERA
    state.textOpen = false
    state.pickedVideo = null
    state.createOpen = false
}

/** Entry point for the Create flow: the camera, the Create (templates) screen and the New post screen. */
@Composable
internal fun CreateFlow(state: OrbitState) {
    val picked = state.pickedVideo
    // Back from the New post screen returns to the camera; leaving it also cancels an upload in progress.
    BackHandler { if (picked != null) state.pickedVideo = null else closeCreate(state) }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when {
            picked != null -> PostVideoScreen(state, picked)
            state.createTab == TAB_CREATE -> TemplatesScreen(state)
            else -> CameraScreen(state)
        }
    }
}

private fun deviceHandle(context: Context): String {
    val prefs = context.getSharedPreferences("orbit", Context.MODE_PRIVATE)
    return prefs.getString("handle", null)
        ?: "creator${(1000..9999).random()}".also { prefs.edit().putString("handle", it).apply() }
}

private data class VideoInfo(val durationMs: Long, val sizeBytes: Long)

private fun formatDuration(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(total / 60, total % 60)
}

private val suggestedTags = listOf("#orbit", "#discover", "#community", "#funny", "#music", "#learn")

@Composable
private fun TagChip(label: String, onClick: () -> Unit) {
    Text(
        label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(18.dp)).background(CfChip).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    )
}

/**
 * "New post": the chosen video plays live (looping) so you see exactly what people will see, with a
 * caption and quick hashtags. Post uploads it and puts it at the top of the feed.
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
            val duration = runCatching {
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(context, uri)
                    r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                } finally { r.release() }
            }.getOrDefault(0L)
            VideoInfo(duration, size)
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
    val scanning = scan == null
    val blockedBrand = (scan as? WatermarkCheck.Result.Blocked)?.brand
    val canPost = !tooBig && scan is WatermarkCheck.Result.Clear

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
        error = null
        progress = 0f
        scope.launch {
            try {
                val post = SupabaseApi.publishVideo(context.contentResolver, uri, caption.trim(), handle) { progress = it }
                state.posts = listOf(post) + state.posts.filter { it.key != post.key }
                Toast.makeText(context, "Your video is live", Toast.LENGTH_SHORT).show()
                state.tab = 0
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
                modifier = Modifier.align(Alignment.CenterStart).size(34.dp).clickable { state.pickedVideo = null }
            )
            Text("New post", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Center))
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Box(
                    Modifier.width(168.dp).aspectRatio(9f / 16f).clip(RoundedCornerShape(18.dp))
                        .background(Color(0xFF111114))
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
                    Text("Posting as", color = CfMuted, fontSize = 13.sp)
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
                        modifier = Modifier.clip(RoundedCornerShape(18.dp)).border(1.dp, Color(0xFF48484A), RoundedCornerShape(18.dp))
                            .clickable(enabled = !uploading) {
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
                    focusedBorderColor = CfViolet,
                    unfocusedBorderColor = Color(0xFF48484A),
                    cursorColor = CfViolet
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
                "Public: anyone can watch it as soon as you post. Only post original videos: ones with another app's watermark, like TikTok's, aren't allowed.",
                color = CfMuted, fontSize = 13.sp
            )
            if (scanning) {
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = CfViolet, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("Checking your video…", color = CfMuted, fontSize = 14.sp)
                }
            }
            blockedBrand?.let { brand ->
                Spacer(Modifier.height(12.dp))
                Text(
                    "This video has a $brand watermark, so it can't be posted on Orbit. Post your original version without the logo, or pick a different video.",
                    color = CfRed, fontSize = 14.sp, fontWeight = FontWeight.SemiBold
                )
            }
            if (tooBig) {
                Spacer(Modifier.height(12.dp))
                Text(
                    "This video is ${(info?.sizeBytes ?: 0) / 1_048_576} MB. Orbit accepts videos up to 50 MB, so pick a shorter one.",
                    color = CfRed, fontSize = 14.sp, fontWeight = FontWeight.SemiBold
                )
            }
            error?.let {
                Spacer(Modifier.height(12.dp))
                Text(it, color = CfRed, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(16.dp))
        }
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            progress?.let { p ->
                LinearProgressIndicator(
                    progress = { p },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                    color = CfViolet,
                    trackColor = Color(0xFF2B2B2D)
                )
                Spacer(Modifier.height(10.dp))
            }
            Button(
                onClick = { publish() },
                enabled = !uploading && canPost,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = CfRed, disabledContainerColor = Color(0xFF2B2B2D), disabledContentColor = CfMuted
                ),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(
                    when {
                        progress == null && scanning -> "Checking video…"
                        progress == null && blockedBrand != null -> "Can't post this video"
                        progress == null -> if (error != null) "Try again" else "Post"
                        progress!! < 1f -> "Uploading ${(progress!! * 100).toInt()}%"
                        else -> "Going live…"
                    },
                    fontSize = 17.sp, fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

/**
 * A row where the selected item is always centred on screen; the items before it run off to the
 * left and the items after it run off to the right.
 */
@Composable
private fun CenteredSelector(
    count: Int,
    selected: Int,
    spacing: Dp,
    modifier: Modifier = Modifier,
    item: @Composable (index: Int, isSelected: Boolean) -> Unit
) {
    Row(modifier.fillMaxWidth().clipToBounds(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).wrapContentWidth(Alignment.End, unbounded = true),
            verticalAlignment = Alignment.CenterVertically
        ) {
            for (i in 0 until selected) { item(i, false); Spacer(Modifier.width(spacing)) }
        }
        item(selected, true)
        Row(
            Modifier.weight(1f).wrapContentWidth(Alignment.Start, unbounded = true),
            verticalAlignment = Alignment.CenterVertically
        ) {
            for (i in selected + 1 until count) { Spacer(Modifier.width(spacing)); item(i, false) }
        }
    }
}

@Composable
private fun CreateModeTabs(state: OrbitState, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    CenteredSelector(createTabs.size, state.createTab, 34.dp, modifier) { i, isSelected ->
        Text(
            createTabs[i],
            color = if (isSelected) Color.White else CfMuted,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            softWrap = false,
            modifier = Modifier.clickable(
                interactionSource = remember { MutableInteractionSource() }, indication = null
            ) { if (i == TAB_LIVE) soon(context, "Live") else state.createTab = i }
        )
    }
}

// ───────────────────────────── Camera ─────────────────────────────

@Composable
private fun CameraScreen(state: OrbitState) {
    val context = LocalContext.current
    val owner = context as? ComponentActivity
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) permissionLauncher.launch(Manifest.permission.CAMERA) }
    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) state.pickedVideo = uri
    }

    var lens by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var flashOn by remember { mutableStateOf(false) }
    var railExpanded by remember { mutableStateOf(true) }
    val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    val imageCapture = remember { ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build() }

    LaunchedEffect(flashOn) {
        imageCapture.flashMode = if (flashOn) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
    }
    DisposableEffect(granted, lens) {
        var provider: ProcessCameraProvider? = null
        if (granted && owner != null) {
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener({
                val p = future.get()
                provider = p
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                val selector = CameraSelector.Builder().requireLensFacing(lens).build()
                runCatching {
                    p.unbindAll()
                    p.bindToLifecycle(owner, selector, preview, imageCapture)
                }
            }, ContextCompat.getMainExecutor(context))
        }
        onDispose { provider?.unbindAll() }
    }

    fun takePhoto() {
        val name = "orbit_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/Orbit")
        }
        val options = ImageCapture.OutputFileOptions.Builder(
            context.contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values
        ).build()
        imageCapture.takePicture(options, ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                Toast.makeText(context, "Photo saved to Pictures/Orbit", Toast.LENGTH_SHORT).show()
            }
            override fun onError(exception: ImageCaptureException) {
                Toast.makeText(context, "Couldn't take the photo", Toast.LENGTH_SHORT).show()
            }
        })
    }

    Box(Modifier.fillMaxSize()) {
        if (granted) {
            AndroidView({ previewView }, Modifier.fillMaxSize())
        } else {
            Column(
                Modifier.align(Alignment.Center).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Orbit needs camera access to take photos and videos.", color = CfMuted, fontSize = 15.sp)
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                    colors = ButtonDefaults.buttonColors(containerColor = CfViolet),
                    shape = RoundedCornerShape(12.dp)
                ) { Text("Allow camera") }
            }
        }

        // Top bar: close + add sound.
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).height(46.dp)) {
            Icon(
                Icons.Outlined.Close, "Close", tint = Color.White,
                modifier = Modifier.align(Alignment.CenterStart).size(34.dp).clickable { closeCreate(state) }
            )
            Row(
                Modifier.align(Alignment.Center).height(46.dp).clip(RoundedCornerShape(23.dp))
                    .background(CfChip).clickable { soon(context, "Sounds") }.padding(horizontal = 24.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.MusicNote, null, tint = Color.White, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Text("Add sound", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Right rail.
        Column(
            Modifier.align(Alignment.TopEnd).padding(top = 84.dp, end = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            RailIcon(Icons.Outlined.Cameraswitch, "Flip camera") {
                lens = if (lens == CameraSelector.LENS_FACING_BACK) CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
            }
            RailIcon(if (flashOn) Icons.Outlined.FlashOn else Icons.Outlined.FlashOff, "Flash") { flashOn = !flashOn }
            if (railExpanded) {
                Box(Modifier.width(30.dp).height(1.dp).background(Color.White.copy(alpha = .35f)))
                RailIcon(Icons.Outlined.Timer, "Timer") { soon(context, "Timer") }
                RailIcon(Icons.Outlined.Dashboard, "Layout") { soon(context, "Layouts") }
                RailIcon(Icons.Outlined.CloseFullscreen, "Zoom") { soon(context, "Zoom") }
                RailIcon(Icons.Outlined.FaceRetouchingNatural, "Retouch") { soon(context, "Retouch") }
            }
            RailIcon(if (railExpanded) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowUp, "Toggle tools") {
                railExpanded = !railExpanded
            }
        }

        // Bottom controls.
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 10.dp)) {
            CenteredSelector(captureModes.size, state.captureMode, 30.dp) { i, isSelected ->
                val tap = Modifier.clickable(
                    interactionSource = remember { MutableInteractionSource() }, indication = null
                ) { if (i == MODE_TEXT) state.textOpen = true else state.captureMode = i }
                if (isSelected) {
                    Text(
                        captureModes[i], color = Color.Black, fontSize = 18.sp, fontWeight = FontWeight.Bold, softWrap = false,
                        modifier = tap.clip(RoundedCornerShape(24.dp)).background(Color.White)
                            .padding(horizontal = 22.dp, vertical = 9.dp)
                    )
                } else {
                    Text(captureModes[i], color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, softWrap = false, modifier = tap)
                }
            }
            Spacer(Modifier.height(16.dp))
            Box(Modifier.fillMaxWidth().height(84.dp)) {
                val isPhoto = state.captureMode == MODE_PHOTO
                Box(
                    Modifier.align(Alignment.Center).size(80.dp).clip(CircleShape)
                        .border(4.dp, Color.White, CircleShape)
                        .clickable {
                            if (!granted) permissionLauncher.launch(Manifest.permission.CAMERA)
                            else if (isPhoto) takePhoto()
                            else soon(context, "Video recording")
                        }
                        .padding(6.dp)
                ) {
                    Box(Modifier.fillMaxSize().clip(CircleShape).background(if (isPhoto) Color.White else CfRed))
                }
                Row(
                    Modifier.align(Alignment.CenterEnd).padding(end = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    EffectChip(listOf(Color(0xFFFF8A5B), Color(0xFFB65CFF))) { soon(context, "Effects") }
                    EffectChip(listOf(Color(0xFF4CC8C2), Color(0xFF2B2F4A))) { soon(context, "Effects") }
                }
            }
            Spacer(Modifier.height(16.dp))
            Box(Modifier.fillMaxWidth().height(56.dp)) {
                Box(
                    Modifier.align(Alignment.CenterStart).padding(start = 20.dp).size(52.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Brush.linearGradient(listOf(CfViolet, Color(0xFF4CC8C2))))
                        .border(2.dp, Color.White, RoundedCornerShape(10.dp))
                        .clickable { pickVideo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) },
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Outlined.Image, "Gallery", tint = Color.White, modifier = Modifier.size(26.dp)) }
                CreateModeTabs(state, Modifier.align(Alignment.Center))
            }
        }
    }
}

@Composable
private fun RailIcon(icon: ImageVector, description: String, onClick: () -> Unit) {
    Box(Modifier.size(34.dp).clickable(
        interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick
    ), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = Color.Black.copy(alpha = .35f), modifier = Modifier.size(30.dp).padding(top = 1.dp))
        Icon(icon, description, tint = Color.White, modifier = Modifier.size(30.dp))
    }
}

@Composable
private fun EffectChip(colors: List<Color>, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(Brush.linearGradient(colors)).clickable { onClick() },
        contentAlignment = Alignment.Center
    ) { Icon(Icons.Outlined.AutoAwesome, "Effect", tint = Color.White, modifier = Modifier.size(22.dp)) }
}

// ───────────────────────────── Create (templates) ─────────────────────────────

private data class Template(val name: String, val meta: String, val height: Int, val top: Color, val bottom: Color)

private val templates = listOf(
    Template("Golden hour", "854K videos • 1 clip", 250, Color(0xFFFFB36B), Color(0xFF8B3A62)),
    Template("Glow up", "99K videos • 24 clips", 210, Color(0xFF6FC3FF), Color(0xFF3B4BA8)),
    Template("Beat drop", "412K videos • 6 clips", 230, Color(0xFFB65CFF), Color(0xFF2B1B5A)),
    Template("Slow motion", "230K videos • 3 clips", 200, Color(0xFF4CC8C2), Color(0xFF16405A)),
    Template("Day in my life", "68K videos • 18 clips", 240, Color(0xFFFF8A5B), Color(0xFFB0243F)),
    Template("Sunset loop", "120K videos • 12 clips", 190, Color(0xFFFFD36B), Color(0xFFE0568C)),
    Template("Mirror mix", "301K videos • 4 clips", 220, Color(0xFF8B6CFF), Color(0xFF1B1D3A)),
    Template("City lights", "77K videos • 9 clips", 260, Color(0xFF5B8CFF), Color(0xFF12122B))
)
private val templateTabs = listOf("For You", "Viral Song", "Trendy", "AI", "Monthly Recap")

@Composable
private fun TemplatesScreen(state: OrbitState) {
    val context = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    val list = remember(tab) { templates.shuffled(java.util.Random(tab.toLong())) }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).height(46.dp)) {
            Icon(
                Icons.Outlined.Close, "Close", tint = Color.White,
                modifier = Modifier.align(Alignment.CenterStart).size(34.dp).clickable { closeCreate(state) }
            )
            Text("CREATE", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Center))
        }
        Row(Modifier.fillMaxWidth().padding(top = 14.dp)) {
            listOf(
                Icons.Outlined.PhotoFilter to "Photo editor",
                Icons.Outlined.Movie to "AutoCut",
                Icons.Outlined.ClosedCaption to "Captions",
                Icons.Outlined.Portrait to "Cutout"
            ).forEach { (icon, label) ->
                Column(
                    Modifier.weight(1f).clickable(
                        interactionSource = remember { MutableInteractionSource() }, indication = null
                    ) { soon(context, label) },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(icon, label, tint = Color.White, modifier = Modifier.size(34.dp))
                    Spacer(Modifier.height(8.dp))
                    Text(label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, softWrap = false)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 22.dp).height(86.dp)) {
            Column(
                Modifier.weight(3.2f).fillMaxSize().clip(RoundedCornerShape(14.dp))
                    .background(Brush.horizontalGradient(listOf(Color(0xFFFBEEE9), Color(0xFFE6FAFF))))
                    .clickable { state.createTab = TAB_CAMERA; state.captureMode = 1 },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(Modifier.size(34.dp).clip(CircleShape).background(Color.Black), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Add, null, tint = Color.White, modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.height(6.dp))
                Text("New video", color = Color.Black, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(12.dp))
            Column(
                Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF2B2B2D))
                    .border(BorderStroke(1.dp, Color(0xFF48484A)), RoundedCornerShape(14.dp))
                    .clickable { soon(context, "Drafts") },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(Icons.Outlined.Folder, null, tint = Color.White, modifier = Modifier.size(30.dp))
                Spacer(Modifier.height(4.dp))
                Text("Drafts", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 24.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Templates", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Box(
                Modifier.size(50.dp).clip(CircleShape).background(Color(0xFF2B2B2D)).clickable { soon(context, "Template search") },
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Outlined.Search, "Search templates", tint = Color.White, modifier = Modifier.size(26.dp)) }
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(30.dp)
        ) {
            templateTabs.forEachIndexed { i, label ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() }, indication = null
                    ) { tab = i }
                ) {
                    Text(
                        label, fontSize = 20.sp, fontWeight = FontWeight.Bold, softWrap = false,
                        color = if (tab == i) Color.White else CfMuted
                    )
                    Spacer(Modifier.height(6.dp))
                    Box(
                        Modifier.width(30.dp).height(3.dp).clip(RoundedCornerShape(2.dp))
                            .background(if (tab == i) Color.White else Color.Transparent)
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
                Column(Modifier.clickable { soon(context, "Templates") }) {
                    Box(
                        Modifier.fillMaxWidth().height(t.height.dp).clip(RoundedCornerShape(16.dp))
                            .background(Brush.verticalGradient(listOf(t.top, t.bottom)))
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(t.name, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text(t.meta, color = CfMuted, fontSize = 14.sp, maxLines = 1)
                }
            }
        }
        CreateModeTabs(state, Modifier.padding(vertical = 14.dp))
    }
}
