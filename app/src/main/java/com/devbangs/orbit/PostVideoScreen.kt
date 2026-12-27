package com.devbangs.orbit

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private data class PublishVideoInfo(val durationMs: Long, val sizeBytes: Long, val width: Int = 0, val height: Int = 0)

private enum class PostSheet { Cover, Visibility, Share, Original, Drafts }

/**
 * New video: preview, caption, visibility, and Post. Follows Light / Dark with one white or black surface.
 */
@Composable
internal fun PostVideoScreen(state: OrbitState, uri: Uri) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val c = OrbitTheme.colors
    var caption by remember { mutableStateOf("") }
    var progress by remember { mutableStateOf<Float?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var muted by remember { mutableStateOf(true) }
    var visibility by remember { mutableStateOf("public") }
    var shareAfter by remember { mutableStateOf(false) }
    var coverMs by remember { mutableLongStateOf(0L) }
    var sheet by remember { mutableStateOf<PostSheet?>(null) }
    val uploading = progress != null
    val handle = remember { deviceHandle(context) }
    val captionFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { picked ->
        if (picked != null && progress == null) state.pickedVideo = picked
    }
    val info by produceState<PublishVideoInfo?>(null, uri) {
        value = withContext(Dispatchers.IO) {
            val size = context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cur ->
                if (cur.moveToFirst() && !cur.isNull(0)) cur.getLong(0) else -1L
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
            PublishVideoInfo(meta.first, size, meta.second, meta.third)
        }
    }
    val tooBig = (info?.sizeBytes ?: -1L) > SupabaseApi.MAX_VIDEO_BYTES
    val scan by produceState<WatermarkCheck.Result?>(null, uri) {
        value = try {
            WatermarkCheck.scan(context, uri)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            WatermarkCheck.Result.Clear
        }
    }
    val quality by produceState<String?>(null, uri) {
        value = try {
            QualityCheck.problem(context, uri)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            ""
        }
    }
    val scanning = scan == null || quality == null
    val blockedBrand = (scan as? WatermarkCheck.Result.Blocked)?.brand
    val canPost = !tooBig && scan is WatermarkCheck.Result.Clear && quality == ""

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

    fun insertToken(token: String) {
        if (uploading) return
        caption = (caption + token).take(2200)
        captionFocus.requestFocus()
        keyboard?.show()
    }

    fun saveDraft() {
        val prefs = context.getSharedPreferences("orbit", Context.MODE_PRIVATE)
        val existing = runCatching { JSONArray(prefs.getString("video_drafts", "[]")) }.getOrDefault(JSONArray())
        val next = JSONArray()
        next.put(
            JSONObject()
                .put("uri", uri.toString())
                .put("caption", caption)
                .put("visibility", visibility)
                .put("cover_ms", coverMs)
        )
        for (i in 0 until existing.length()) next.put(existing.getJSONObject(i))
        prefs.edit().putString("video_drafts", next.toString()).apply()
        Notice.show("Saved to drafts")
    }

    fun shareLocal() {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = context.contentResolver.getType(uri) ?: "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, "Share video").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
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
                        PublishVideoInfo(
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
                    region = null,
                    visibility = visibility
                ) { progress = it }
                if (visibility == "public") {
                    state.posts = listOf(post) + state.posts.filter { it.key != post.key }
                }
                state.yourOrbitPosts = listOf(post) + state.yourOrbitPosts.filter { it.key != post.key }
                Notice.show(
                    when (visibility) {
                        "friends" -> "Posted for Friends"
                        "orbit" -> "Saved to Your Orbit"
                        else -> "Your video is live"
                    }
                )
                if (shareAfter) {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, MediaAccess.shareable(post.videoUrl) ?: "On Orbit, by ${post.handle}")
                    }
                    context.startActivity(Intent.createChooser(send, "Share video").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                state.tab = if (visibility == "orbit") 3 else 0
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

    val visTitle = when (visibility) {
        "friends" -> "Friends"
        "orbit" -> "Your Orbit"
        else -> "Public"
    }
    val visSub = when (visibility) {
        "friends" -> "Only mutual friends can watch"
        "orbit" -> "Only you can see this"
        else -> "Anyone can watch"
    }

    Box(Modifier.fillMaxSize().background(c.bg)) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()
        ) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).height(44.dp)) {
                Icon(
                    Icons.Outlined.Close, "Close", tint = c.ink,
                    modifier = Modifier.align(Alignment.CenterStart).size(28.dp).noRippleClickable { state.pickedVideo = null }
                )
                Text(
                    "New video", color = c.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(
                        Modifier.width(116.dp).height(178.dp).clip(RoundedCornerShape(16.dp)).background(OrbitVoid)
                            .noRippleClickable { muted = !muted }
                    ) {
                        VideoPlayer(player, Modifier.fillMaxSize())
                        Box(
                            Modifier.align(Alignment.BottomStart).padding(8.dp).size(28.dp).clip(CircleShape)
                                .background(OrbitVoid.copy(alpha = 0.55f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                                if (muted) "Sound off" else "Sound on",
                                tint = OrbitBone, modifier = Modifier.size(16.dp)
                            )
                        }
                        Text(
                            "Cover", color = OrbitBone, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(OrbitVoid.copy(alpha = 0.55f))
                                .noRippleClickable { sheet = PostSheet.Cover }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    Column(Modifier.weight(1f).height(178.dp), verticalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier.size(26.dp).clip(CircleShape).background(c.bg)
                                        .border(1.dp, c.line, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(handle.take(1).uppercase(), color = c.ink, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    AvatarPhoto(handle, Modifier.fillMaxSize().clip(CircleShape))
                                }
                                Spacer(Modifier.width(8.dp))
                                Text("Creating as", color = c.muted, fontSize = 13.sp)
                            }
                            Text(
                                handle, color = c.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                            val meta = buildList {
                                info?.durationMs?.takeIf { it > 0 }?.let { add(formatPublishDuration(it)) }
                                info?.sizeBytes?.takeIf { it > 0 }?.let { add("%.1f MB".format(it / 1_048_576.0)) }
                            }.joinToString(" · ")
                            if (meta.isNotBlank()) {
                                Text(
                                    meta, color = c.muted, fontSize = 13.sp,
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                    modifier = Modifier.padding(top = 8.dp)
                                )
                            }
                            Text(
                                "Tap the video to turn sound on or off.",
                                color = c.muted, fontSize = 13.sp, maxLines = 2,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                        Row(
                            Modifier.noRippleClickable(enabled = !uploading) {
                                pickVideo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                            },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.Refresh, "Change video", tint = c.ink, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Change video", color = c.ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))
                Column(
                    Modifier.fillMaxWidth().heightIn(min = 148.dp)
                        .clip(RoundedCornerShape(16.dp)).background(c.bg)
                        .border(1.dp, c.line, RoundedCornerShape(16.dp))
                        .padding(14.dp)
                ) {
                    BasicTextField(
                        value = caption,
                        onValueChange = { if (!uploading) caption = it.take(2200) },
                        enabled = !uploading,
                        textStyle = TextStyle(color = c.ink, fontSize = 15.sp),
                        cursorBrush = SolidColor(c.ink),
                        modifier = Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(min = 84.dp).focusRequester(captionFocus),
                        decorationBox = { field ->
                            Box {
                                if (caption.isEmpty()) {
                                    Text("Say something about your video...", color = c.muted, fontSize = 15.sp)
                                }
                                field()
                            }
                        }
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(top = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CaptionPill("@ mention") { insertToken("@") }
                        Spacer(Modifier.width(8.dp))
                        CaptionPill("# Hashtags") { insertToken("#") }
                        Spacer(Modifier.weight(1f))
                        Text(
                            "${caption.length}/2200", color = c.muted, fontSize = 12.sp,
                            style = TextStyle(fontFeatureSettings = "tnum")
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                SettingsPostRow(Icons.Outlined.Language, visTitle, visSub) { sheet = PostSheet.Visibility }
                Hairline()
                SettingsPostRow(Icons.Outlined.Share, "Share", "Send to people or other apps") { sheet = PostSheet.Share }
                Hairline()
                SettingsPostRow(Icons.Outlined.VerifiedUser, "Original only", "No other app watermarks") { sheet = PostSheet.Original }
                if (scanning) {
                    Text("Checking your video…", color = c.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp))
                }
                blockedBrand?.let { brand ->
                    Text(
                        "This video looks like it was exported from $brand. Orbit only accepts original uploads, so this file can't be shared. You can pick another video or appeal by reporting a problem in Settings.",
                        color = OrbitClay, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 12.dp)
                    )
                }
                quality?.takeIf { it.isNotEmpty() }?.let {
                    Text(it, color = OrbitClay, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp))
                }
                if (tooBig) {
                    Text(
                        "This video is ${(info?.sizeBytes ?: 0) / 1_048_576} MB. Orbit accepts videos up to 50 MB.",
                        color = OrbitClay, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 12.dp)
                    )
                }
                error?.let {
                    Text(it, color = OrbitClay, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp))
                }
                Spacer(Modifier.height(16.dp))
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                progress?.let { p ->
                    LinearProgressIndicator(
                        progress = { p },
                        modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                        color = OrbitSignal,
                        trackColor = c.line
                    )
                    Spacer(Modifier.height(10.dp))
                }
                Box(
                    Modifier.fillMaxWidth().height(52.dp)
                        .softDropShadow(OrbitVoid.copy(alpha = 0.24f), 26.dp, 14.dp, 5.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (canPost && !uploading) OrbitSignal else c.line)
                        .noRippleClickable(enabled = canPost && !uploading) { publish() },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        when {
                            progress == null && scanning -> "Checking video…"
                            progress == null && !canPost -> "Can't share this video"
                            progress == null -> if (error != null) "Try again" else "Post"
                            progress!! < 1f -> "Uploading ${(progress!! * 100).toInt()}%"
                            else -> "Going live…"
                        },
                        color = if (canPost && !uploading) OrbitVoid else c.muted,
                        fontSize = 16.sp, fontWeight = FontWeight.Bold,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                }
                Text(
                    "Drafts", color = c.muted, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                        .noRippleClickable(enabled = !uploading) {
                            saveDraft()
                            sheet = PostSheet.Drafts
                        }
                        .padding(top = 12.dp, bottom = 4.dp)
                )
            }
        }
        when (sheet) {
            PostSheet.Cover -> CoverSheet(uri, info?.durationMs ?: 0L, coverMs, { coverMs = it }) { sheet = null }
            PostSheet.Visibility -> ChoiceSheet(
                "Who can watch",
                listOf(
                    "public" to "Public · Anyone can watch",
                    "friends" to "Friends · Only mutual friends can watch",
                    "orbit" to "Your Orbit · Only you can see this"
                ),
                visibility
            ) { visibility = it; sheet = null }
            PostSheet.Share -> ShareSheet(shareAfter, { shareAfter = it }, { shareLocal() }) { sheet = null }
            PostSheet.Original -> MessageSheet(
                "Original only",
                "Orbit is for original videos. Clips with another app's watermark, like TikTok's, can't be posted."
            ) { sheet = null }
            PostSheet.Drafts -> DraftsSheet(context, onClose = { sheet = null }) { draftUri, draftCaption, draftVis ->
                caption = draftCaption
                visibility = draftVis
                state.pickedVideo = draftUri
                sheet = null
            }
            null -> Unit
        }
    }
}

@Composable
private fun CaptionPill(label: String, onClick: () -> Unit) {
    val c = OrbitTheme.colors
    Text(
        label, color = c.ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(c.bg)
            .border(1.dp, c.line, RoundedCornerShape(8.dp))
            .noRippleClickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    )
}

@Composable
private fun SettingsPostRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    val c = OrbitTheme.colors
    Row(
        Modifier.fillMaxWidth().noRippleClickable(onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(36.dp).clip(CircleShape).background(c.bg).border(1.dp, c.line, CircleShape),
            contentAlignment = Alignment.Center
        ) { Icon(icon, title, tint = c.ink, modifier = Modifier.size(18.dp)) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = c.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = c.muted, fontSize = 13.sp)
        }
        Icon(Icons.Outlined.ChevronRight, null, tint = c.muted, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun Hairline() {
    Box(Modifier.fillMaxWidth().height(0.5.dp).background(OrbitTheme.colors.line))
}

@Composable
private fun SheetScaffold(title: String, onClose: () -> Unit, content: @Composable () -> Unit) {
    val c = OrbitTheme.colors
    Box(
        Modifier.fillMaxSize().background(OrbitVoid.copy(alpha = 0.45f)).noRippleClickable(onClick = onClose),
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .background(c.bg).border(1.dp, c.line, RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .noRippleClickable {}
                .navigationBarsPadding()
                .padding(20.dp)
        ) {
            Text(title, color = c.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(14.dp))
            content()
        }
    }
}

@Composable
private fun CoverSheet(uri: Uri, durationMs: Long, coverMs: Long, onCover: (Long) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val c = OrbitTheme.colors
    var at by remember { mutableLongStateOf(coverMs) }
    val frame by produceState<Bitmap?>(null, uri, at) {
        value = withContext(Dispatchers.IO) {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(context, uri)
                r.getFrameAtTime(at * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            } catch (_: Exception) {
                null
            } finally {
                runCatching { r.release() }
            }
        }
    }
    SheetScaffold("Cover", onClose) {
        Box(
            Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(16.dp)).background(OrbitVoid),
            contentAlignment = Alignment.Center
        ) {
            frame?.let { Image(it.asImageBitmap(), "Cover frame", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
        Spacer(Modifier.height(12.dp))
        Slider(
            value = if (durationMs > 0) at.toFloat() / durationMs else 0f,
            onValueChange = { at = (it * durationMs).toLong().coerceIn(0L, durationMs.coerceAtLeast(0L)) },
            colors = SliderDefaults.colors(thumbColor = c.ink, activeTrackColor = c.ink, inactiveTrackColor = c.line)
        )
        Text(
            formatPublishDuration(at), color = c.muted, fontSize = 13.sp,
            style = TextStyle(fontFeatureSettings = "tnum")
        )
        Spacer(Modifier.height(12.dp))
        Box(
            Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(999.dp)).background(c.accent)
                .noRippleClickable { onCover(at); onClose() },
            contentAlignment = Alignment.Center
        ) { Text("Use this frame", color = c.onAccent, fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun ChoiceSheet(title: String, options: List<Pair<String, String>>, selected: String, onPick: (String) -> Unit) {
    val c = OrbitTheme.colors
    SheetScaffold(title, onClose = { onPick(selected) }) {
        options.forEach { (id, label) ->
            Text(
                label, color = c.ink, fontSize = 15.sp,
                fontWeight = if (id == selected) FontWeight.Bold else FontWeight.Medium,
                modifier = Modifier.fillMaxWidth().noRippleClickable { onPick(id) }.padding(vertical = 12.dp)
            )
        }
    }
}

@Composable
private fun ShareSheet(shareAfter: Boolean, onToggle: (Boolean) -> Unit, onShareNow: () -> Unit, onClose: () -> Unit) {
    val c = OrbitTheme.colors
    SheetScaffold("Share", onClose) {
        Text(
            if (shareAfter) "Share after posting is on" else "Share after posting is off",
            color = c.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.fillMaxWidth().noRippleClickable { onToggle(!shareAfter) }.padding(vertical = 10.dp)
        )
        Text(
            "Share this video now", color = c.ink, fontSize = 15.sp,
            modifier = Modifier.fillMaxWidth().noRippleClickable { onShareNow(); onClose() }.padding(vertical = 10.dp)
        )
    }
}

@Composable
private fun MessageSheet(title: String, body: String, onClose: () -> Unit) {
    val c = OrbitTheme.colors
    SheetScaffold(title, onClose) {
        Text(body, color = c.muted, fontSize = 14.sp)
        Spacer(Modifier.height(16.dp))
        Box(
            Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(999.dp)).background(c.accent)
                .noRippleClickable(onClick = onClose),
            contentAlignment = Alignment.Center
        ) { Text("Got it", color = c.onAccent, fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun DraftsSheet(context: Context, onClose: () -> Unit, onOpen: (Uri, String, String) -> Unit) {
    val c = OrbitTheme.colors
    val drafts = remember {
        val raw = context.getSharedPreferences("orbit", Context.MODE_PRIVATE).getString("video_drafts", "[]")
        val arr = runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
        List(arr.length()) { i -> arr.getJSONObject(i) }
    }
    SheetScaffold("Drafts", onClose) {
        if (drafts.isEmpty()) {
            Text("No drafts yet.", color = c.muted, fontSize = 14.sp)
        } else {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                items(drafts.size) { i ->
                    val d = drafts[i]
                    val label = d.optString("caption").ifBlank { "Untitled draft" }
                    Text(
                        label, color = c.ink, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().noRippleClickable {
                            val uri = runCatching { Uri.parse(d.optString("uri")) }.getOrNull() ?: return@noRippleClickable
                            onOpen(uri, d.optString("caption"), d.optString("visibility").ifBlank { "public" })
                        }.padding(vertical = 10.dp)
                    )
                }
            }
        }
    }
}

private fun formatPublishDuration(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(total / 60, total % 60)
}
