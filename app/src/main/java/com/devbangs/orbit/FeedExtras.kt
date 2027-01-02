package com.devbangs.orbit

import android.content.Context
import androidx.compose.animation.core.animateFloatAsState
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
            if (d != durationMs) durationMs = d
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
                    fontSize = OrbitType.display,
                    fontWeight = FontWeight.Bold,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
                Text(
                    " / ",
                    color = OrbitBone.copy(alpha = OrbitAlpha.muted),
                    fontSize = OrbitType.display,
                    fontWeight = FontWeight.Medium,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
                Text(
                    formatScrubTime(durationMs),
                    color = OrbitBone.copy(alpha = OrbitAlpha.muted),
                    fontSize = OrbitType.display,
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
            // Before the first picture there is a ring in the middle, and one sign is enough.
            if (showBuffer && !dragging) { if (frac > 0f) WaitingLine(Modifier.fillMaxWidth().height(trackHeight.dp).alpha(shown)) }
            else if (shown > 0.01f) androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(if (dragging) 16.dp else trackHeight.dp).alpha(shown)) {
                // Drawn, not laid out: the position changes five times a second and must not measure the page again.
                val line = trackHeight.dp.toPx()
                val y = (size.height - line) / 2f
                val round = androidx.compose.ui.geometry.CornerRadius(line / 2f)
                drawRoundRect(OrbitBone.copy(alpha = OrbitAlpha.edge), Offset(0f, y), Size(size.width, line), round)
                drawRoundRect(OrbitSignal, Offset(0f, y), Size(size.width * frac, line), round)
                if (dragging) drawCircle(OrbitBone, 8.dp.toPx(), Offset((size.width * frac).coerceIn(8.dp.toPx(), size.width - 8.dp.toPx()), size.height / 2f))
            }
        }
    }
}

/**
 * The video is waiting for the network. A short light that breathes in the middle, and never one that starts at the left:
 * that looks like progress. It only exists while it can be seen.
 */
@Composable
private fun WaitingLine(modifier: Modifier) {
    val breath = rememberLoop(0f, 1f, 900, back = true, rest = 0.5f, label = "seekWait")
    androidx.compose.foundation.Canvas(modifier) {
        val wide = size.width * (0.08f + 0.16f * breath.value)
        drawRoundRect(
            OrbitBone.copy(alpha = OrbitAlpha.soft), Offset((size.width - wide) / 2f, 0f), Size(wide, size.height),
            androidx.compose.ui.geometry.CornerRadius(size.height / 2f)
        )
    }
}

/** Long-press menu. Blocking and muting ask first and can be undone in Settings. */
@Composable
internal fun PostMenu(context: Context, videoUrl: String?, postId: String?, handle: String, state: OrbitState, captioned: Boolean, onHide: () -> Unit, onDismiss: () -> Unit) {
    var pending by remember { mutableStateOf<SafetyAction?>(null) }
    var deleting by remember { mutableStateOf(false) }
    val mine = handle == deviceHandle(context)
    val post = (state.yourOrbitPosts + state.posts).firstOrNull { it.videoUrl == videoUrl }
    /** [asks] is for the ones that ask first. Closing the menu would take the question away with it. */
    @Composable
    fun Item(label: String, asks: Boolean = false, danger: Boolean = false, action: () -> Unit) =
        OrbitButton(label, Modifier.fillMaxWidth(), if (danger) ButtonRole.Remove else ButtonRole.Plain) { if (!asks) onDismiss(); action() }
    if (deleting && postId != null) {
        DeleteVideoDialog(hidden = post?.status == "removed" || post?.removedByOrbit == true, onDelete = {
            state.scope?.launch { deleteVideo(context, state, postId) }
            onDismiss()
        }, onKeep = onDismiss)
        return
    }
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
                    state.scope?.let { SavedCopies.save(context, it, videoUrl, handle, mine = handle == deviceHandle(context)) }
                }
                if (captioned) Item(if (Comfort.Captions.on) "Turn captions off" else "Turn captions on") { Comfort.Captions.set(context, !Comfort.Captions.on) }
                if (mine && post?.id != null) Item(if (post.captions.isEmpty()) "Add captions" else "Change captions") { state.captioning = post }
                if (mine && post?.id != null && !post.removedByOrbit) Item("How it's doing") { state.discover.reachFor = post }
                if (mine && post?.id != null) Item("Topic and AI label") { state.discover.aboutFor = post }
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
                    } else if (post.status != "processing") Item("Remove from public") {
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
                if (mine && postId != null) Item("Delete video", asks = true, danger = true) { deleting = true }
                // Everywhere else it is their friends, people nearby or a video they opened, and there is Mute for those.
                val here = state.posts.firstOrNull { it.videoUrl == videoUrl }
                if (state.inDiscover && here != null) {
                    if (!mine && here.id != null) Item("Not interested") { Discover.choose(context, state, "You won't see that video again", Choice.video(here.id, true)) }
                    Item("Why this video") { state.discover.whyFor = here }
                }
                (context as? android.app.Activity)?.let { activity ->
                    if (Windows.canFloat(activity)) Item("Keep playing in a small window") { Windows.float(activity, state.controls?.playing == true) }
                    if (activity.isInMultiWindowMode && android.os.Build.VERSION.SDK_INT >= 34) Item("Fill the screen") { Windows.fill(activity) }
                    if (orbitWindow.twoPanes) Item("Open a second window") { Windows.another(activity) }
                }
                if (!mine) {
                    Item("Message $handle") {
                        if (Auth.email(context) == null) Notice.show("Sign in to send messages")
                        else {
                            state.pendingChatHandle = handle
                            state.tab = 2
                        }
                    }
                    Item("Report") {
                        if (Auth.email(context) == null) state.promptSignIn("Sign in to report")
                        else state.reporting = if (postId != null) ReportTarget("video", postId, handle) else ReportTarget("person", handle, handle)
                    }
                    Item(if (SafetyStore.isMuted(context, handle)) "Unmute" else "Mute", asks = true) { pending = SafetyAction.Mute }
                    Item(if (SafetyStore.isBlocked(context, handle)) "Unblock" else "Block", asks = true) { pending = SafetyAction.Block }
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
