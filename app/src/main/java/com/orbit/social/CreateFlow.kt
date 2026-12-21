package com.orbit.social

import android.Manifest
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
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
private val CfError = Color(0xFFFF6B6B)
private val CfChip = Color(0xFF1F1F1F)

private fun closeCreate(state: OrbitState) {
    state.pickedVideo = null
    state.createOpen = false
}

/**
 * Entry point for posting: choose a video, then the New video screen. Orbit is video-only for now,
 * so there is no camera, effects or template maze in front of it.
 */
@Composable
internal fun CreateFlow(state: OrbitState) {
    val picked = state.pickedVideo
    // Back from the New video screen returns to the picker; leaving it also cancels an upload in progress.
    BackHandler { if (picked != null) state.pickedVideo = null else closeCreate(state) }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (picked != null) PostVideoScreen(state, picked) else ChooseVideoScreen(state)
    }
}

@Composable
private fun ChooseVideoScreen(state: OrbitState) {
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) state.pickedVideo = uri
    }
    val choose = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).height(46.dp)) {
            Icon(
                Icons.Outlined.Close, "Close", tint = Color.White,
                modifier = Modifier.align(Alignment.CenterStart).size(34.dp).clickable { closeCreate(state) }
            )
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(Modifier.size(200.dp).clickable { choose() }, contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val r = size.minDimension / 2
                    drawCircle(Color(0xFF2E2F38), r - 2.dp.toPx(), style = Stroke(2.dp.toPx()))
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
        }
    }
}

internal fun deviceHandle(context: Context): String {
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
                state.feed = 1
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
                    focusedBorderColor = OrbitAccent,
                    unfocusedBorderColor = Color(0xFF48484A),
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
                    CircularProgressIndicator(color = OrbitAccent, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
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
                    trackColor = Color(0xFF2B2B2D)
                )
                Spacer(Modifier.height(10.dp))
            }
            Button(
                onClick = { publish() },
                enabled = !uploading && canPost,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = OrbitAccent, contentColor = OrbitOnAccent, disabledContainerColor = Color(0xFF2B2B2D), disabledContentColor = CfMuted
                ),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(
                    when {
                        progress == null && scanning -> "Checking video…"
                        progress == null && blockedBrand != null -> "Can't share this video"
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
