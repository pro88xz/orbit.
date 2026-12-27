package com.devbangs.orbit

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.launch

/** Playback line you can tap or drag to move through the clip. It thickens while held. */
@Composable
internal fun SeekBar(
    player: ExoPlayer,
    modifier: Modifier = Modifier,
    paused: Boolean = false,
    onDragging: (Boolean) -> Unit = {}
) {
    var frac by remember(player) { mutableFloatStateOf(0f) }
    var dragging by remember(player) { mutableStateOf(false) }
    var durationMs by remember(player) { mutableLongStateOf(0L) }
    var buffering by remember(player) { mutableStateOf(player.playbackState == Player.STATE_BUFFERING) }
    var playing by remember(player) { mutableStateOf(player.isPlaying) }
    var showBuffer by remember(player) { mutableStateOf(false) }
    LaunchedEffect(player) {
        while (true) {
            val d = player.duration.coerceAtLeast(0L)
            durationMs = d
            if (!dragging) frac = if (d > 0) (player.currentPosition.toFloat() / d).coerceIn(0f, 1f) else 0f
            playing = player.isPlaying
            kotlinx.coroutines.delay(200)
        }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                buffering = playbackState == Player.STATE_BUFFERING
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }
        }
        player.addListener(listener)
        buffering = player.playbackState == Player.STATE_BUFFERING
        playing = player.isPlaying
        onDispose { player.removeListener(listener) }
    }
    LaunchedEffect(buffering) {
        if (!buffering) {
            showBuffer = false
            return@LaunchedEffect
        }
        kotlinx.coroutines.delay(400)
        showBuffer = buffering
    }
    fun seek(x: Float, width: Int) {
        val d = player.duration
        if (d <= 0 || width <= 0) return
        frac = (x / width).coerceIn(0f, 1f)
        player.seekTo((frac * d).toLong())
    }
    val shimmer = rememberInfiniteTransition(label = "seekShimmer").animateFloat(
        0f, 1f, infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart),
        label = "seekShimmerX"
    )
    val pulse = rememberInfiniteTransition(label = "seekPulse").animateFloat(
        0.42f, 0.92f, infiniteRepeatable(tween(700, easing = LinearEasing), RepeatMode.Reverse),
        label = "seekPulseA"
    )
    val visible = seekBarVisible(playing = playing && !paused, dragging = dragging, stalled = showBuffer)
    val shown by animateFloatAsState(if (visible) 1f else 0f, tween(OrbitMotion.COMPONENT_MS), label = "seekReveal")
    val scrubShown by animateFloatAsState(if (dragging) 1f else 0f, tween(OrbitMotion.COMPONENT_MS), label = "scrubReveal")
    val trackHeight by animateFloatAsState(if (dragging) 8f else 3f, tween(OrbitMotion.COMPONENT_MS), label = "seekTrack")
    fun setDragging(on: Boolean) {
        dragging = on
        onDragging(on)
    }
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (scrubShown > 0.01f) {
            val positionMs = (frac * durationMs).toLong()
            Row(
                Modifier.padding(bottom = 10.dp).alpha(scrubShown),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    formatScrubTime(positionMs),
                    color = OrbitBone,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
                Text(
                    " / ",
                    color = OrbitBone.copy(alpha = 0.60f),
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Medium,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
                Text(
                    formatScrubTime(durationMs),
                    color = OrbitBone.copy(alpha = 0.60f),
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Medium,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
            }
        }
        Box(
            Modifier.fillMaxWidth().height(if (dragging) 22.dp else 16.dp)
                .pointerInput(player) { detectTapGestures { seek(it.x, size.width) } }
                .pointerInput(player) {
                    detectHorizontalDragGestures(
                        onDragStart = { setDragging(true); seek(it.x, size.width) },
                        onDragEnd = { setDragging(false) },
                        onDragCancel = { setDragging(false) }
                    ) { change, _ -> change.consume(); seek(change.position.x, size.width) }
                },
            contentAlignment = Alignment.CenterStart
        ) {
            val bufferingLine = showBuffer && !dragging
            BoxWithConstraints(
                Modifier.fillMaxWidth().height(trackHeight.dp).alpha(shown)
                    .clip(CircleShape).background(OrbitBone.copy(alpha = if (dragging) 0.28f else 0.22f))
                    .then(
                        if (!bufferingLine) Modifier
                        else Modifier.drawBehind {
                            val band = size.width * 0.38f
                            val x = shimmer.value * (size.width + band) - band
                            drawRect(OrbitSignal.copy(alpha = 0.18f * pulse.value))
                            drawRect(
                                brush = Brush.horizontalGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        OrbitSignal.copy(alpha = pulse.value),
                                        Color.Transparent
                                    ),
                                    startX = x,
                                    endX = x + band
                                ),
                                topLeft = Offset(x, 0f),
                                size = Size(band, size.height)
                            )
                        }
                    )
            ) {
                if (!bufferingLine) {
                    Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(OrbitSignal))
                }
                if (dragging) {
                    val thumb = 16.dp
                    val x = (maxWidth - thumb) * frac
                    Box(
                        Modifier.offset(x = x).size(thumb).clip(CircleShape).background(OrbitBone)
                    )
                }
            }
        }
    }
}

private fun saveVideo(context: Context, url: String, headers: Map<String, String>) {
    val name = "orbit-${System.currentTimeMillis()}.mp4"
    val request = DownloadManager.Request(Uri.parse(url))
    headers.forEach { (k, v) -> request.addRequestHeader(k, v) }
    request
        .setTitle(name)
        .setMimeType("video/mp4")
        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
    // Older Android needs a storage permission for the shared folder, so it gets the app's own folder.
    if (Build.VERSION.SDK_INT >= 29) request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
    else request.setDestinationInExternalFilesDir(context, Environment.DIRECTORY_MOVIES, name)
    val ok = runCatching { (context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(request) }.isSuccess
    Notice.show(if (ok) "Saving video…" else "Couldn't save this video")
}

/** Long-press menu. Blocking and muting ask first and can be undone in Settings. */
@Composable
internal fun PostMenu(context: Context, videoUrl: String?, postId: String?, handle: String, state: OrbitState, onHide: () -> Unit, onDismiss: () -> Unit) {
    var pending by remember { mutableStateOf<SafetyAction?>(null) }
    @Composable
    fun Item(label: String, action: () -> Unit) =
        TextButton(onClick = { onDismiss(); action() }, modifier = Modifier.fillMaxWidth()) { Text(label, color = OrbitBone) }
    pending?.let { action ->
        val on = when (action) {
            SafetyAction.Block -> SafetyStore.isBlocked(context, handle)
            SafetyAction.Mute -> SafetyStore.isMuted(context, handle)
            SafetyAction.Report -> false
        }
        SafetyConfirmDialog(action, handle, on, onConfirm = {
            when (action) {
                SafetyAction.Report -> Unit
                SafetyAction.Block -> {
                    SafetySync.setBlocked(context, state, handle, !on)
                    if (!on) onHide()
                    Notice.show(if (on) "Unblocked @$handle" else "Blocked @$handle")
                }
                SafetyAction.Mute -> {
                    if (on) SafetyStore.unmute(context, handle) else SafetyStore.mute(context, handle)
                    if (!on) onHide()
                    Notice.show(if (on) "Unmuted @$handle" else "Muted @$handle")
                }
            }
            pending = null
            onDismiss()
        }, onDismiss = { pending = null })
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = OrbitVoid,
        confirmButton = {},
        text = {
            Column {
                if (videoUrl?.startsWith("http") == true && (!MediaAccess.isPrivate(videoUrl) || handle == deviceHandle(context))) Item("Save video") {
                    state.scope?.launch {
                        val headers = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { MediaAccess.headers(context, videoUrl) }
                        saveVideo(context, videoUrl, headers)
                    }
                }
                val mine = handle == deviceHandle(context)
                val post = (state.yourOrbitPosts + state.posts).firstOrNull { it.videoUrl == videoUrl }
                if (mine && post?.id != null) {
                    if (post.removedByOrbit) Item("Why was this removed?") {
                        state.settingsPage = "standing"
                        state.settingsOpen = true
                    } else if (post.status == "removed") Item("Make public again") {
                        state.scope?.launch {
                            val updated = SupabaseApi.setPostStatus(context, post.id, "published")
                            if (updated == null) Notice.show("Couldn't restore that video")
                            else {
                                state.yourOrbitPosts = state.yourOrbitPosts.map { if (it.id == post.id) updated else it }
                                state.reload()
                                Notice.show("Video is public again")
                                settleAndReload(context, state)
                            }
                        }
                    } else Item("Remove from public") {
                        state.scope?.launch {
                            val updated = SupabaseApi.setPostStatus(context, post.id, "removed")
                            if (updated == null) Notice.show("Couldn't remove that video")
                            else {
                                state.yourOrbitPosts = state.yourOrbitPosts.map { if (it.id == post.id) updated else it }
                                state.posts = state.posts.filter { it.id != post.id }
                                Notice.show("Removed from Discover. It stays in Your Orbit.")
                                settleAndReload(context, state)
                            }
                        }
                    }
                }
                Item("Message $handle") {
                    if (Auth.email(context) == null) Notice.show("Sign in to send messages")
                    else {
                        state.pendingChatHandle = handle
                        state.tab = 2
                    }
                }
                Item("Not interested") { onHide() }
                if (!mine) {
                    Item("Report") {
                        if (Auth.email(context) == null) state.promptSignIn("Sign in to report")
                        else state.reporting = if (postId != null) ReportTarget("video", postId, handle) else ReportTarget("person", handle, handle)
                    }
                    Item(if (SafetyStore.isMuted(context, handle)) "Unmute" else "Mute") { pending = SafetyAction.Mute }
                    Item(if (SafetyStore.isBlocked(context, handle)) "Unblock" else "Block") { pending = SafetyAction.Block }
                }
            }
        }
    )
}

/** Moves files to match who may see them now, then loads their new addresses. */
internal suspend fun settleAndReload(context: Context, state: OrbitState) {
    TrustApi.settleMedia(context)
    state.reload()
}
