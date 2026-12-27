package com.devbangs.orbit

import androidx.core.content.FileProvider
import java.io.File
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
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

private data class PublishVideoInfo(val durationMs: Long, val sizeBytes: Long, val width: Int = 0, val height: Int = 0)

private enum class PostSheet { Visibility, Share, Original }

/**
 * New video: preview, caption, visibility, and Post. Follows Light / Dark with one white or black surface.
 */
@Composable
internal fun PostVideoScreen(state: OrbitState, uri: Uri) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val c = OrbitTheme.colors
    val draft = remember { state.openDraft }
    var caption by remember { mutableStateOf(draft?.caption.orEmpty()) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var muted by remember { mutableStateOf(true) }
    var visibility by remember { mutableStateOf(draft?.visibility ?: "public") }
    var shareAfter by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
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
            val size = videoSize(context.contentResolver, uri)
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
        if (saving) return
        saving = true
        scope.launch {
            val saved = Drafts.save(context, draft, uri, caption.trim(), visibility)
            saving = false
            if (saved == null) {
                Notice.show("Couldn't save this draft. Your phone may be out of space.")
                return@launch
            }
            closeCreate(state)
            Notice.show("Saved to drafts")
        }
    }

    fun shareLocal() {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = videoMime(context.contentResolver, uri)
            // Another app may not open Orbit's own files directly, so a draft goes out through a one-time pass.
            putExtra(
                Intent.EXTRA_STREAM,
                if (uri.scheme == "file") FileProvider.getUriForFile(context, "${context.packageName}.files", File(uri.path.orEmpty())) else uri
            )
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
                draft?.let { Drafts.delete(context, it) }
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
                    Ph.XBold, "Close", tint = c.ink,
                    modifier = Modifier.align(Alignment.CenterStart).size(28.dp).noRippleClickable { state.pickedVideo = null; state.openDraft = null }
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
                                if (muted) Ph.SpeakerSlashBold else Ph.SpeakerHighBold,
                                if (muted) "Sound off" else "Sound on",
                                tint = OrbitBone, modifier = Modifier.size(16.dp)
                            )
                        }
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
                            Icon(Ph.ArrowClockwiseBold, "Change video", tint = c.ink, modifier = Modifier.size(18.dp))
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
                SettingsPostRow(Ph.GlobeBold, visTitle, visSub) { sheet = PostSheet.Visibility }
                Hairline()
                SettingsPostRow(Ph.ShareNetworkBold, "Share", "Send to people or other apps") { sheet = PostSheet.Share }
                Hairline()
                SettingsPostRow(Ph.SealCheckBold, "Original only", "No other app watermarks") { sheet = PostSheet.Original }
                if (scanning) {
                    Text("Checking your video…", color = c.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp))
                }
                blockedBrand?.let { brand ->
                    Text(
                        "This video looks like it was exported from $brand. Orbit only accepts original uploads, so this file can't be shared. Choose another one.",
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
                    when { saving -> "Saving"; draft != null -> "Save changes to draft"; else -> "Save draft" },
                    color = c.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                        .noRippleClickable(enabled = !uploading && !saving && !tooBig) { saveDraft() }
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                )
            }
        }
        when (sheet) {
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
        Icon(Ph.CaretRightBold, null, tint = c.muted, modifier = Modifier.size(22.dp))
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

private fun formatPublishDuration(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(total / 60, total % 60)
}
