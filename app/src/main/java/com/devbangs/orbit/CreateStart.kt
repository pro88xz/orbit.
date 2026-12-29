package com.devbangs.orbit

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.LayoutInflater
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

/** Keeps the latest import or recording so the Create screen can show the user's own work. */
internal fun rememberLastVideo(context: Context, uri: Uri) {
    runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    context.getSharedPreferences("orbit", Context.MODE_PRIVATE).edit().putString("last_video", uri.toString()).apply()
}

/** Newest draft first, then the latest import; only one that still opens. */
private fun ownVideo(context: Context): Uri? {
    val prefs = context.getSharedPreferences("orbit", Context.MODE_PRIVATE)
    Drafts.list(context).firstOrNull()?.let { return Uri.fromFile(Drafts.file(context, it)) }
    val candidates = listOfNotNull(prefs.getString("last_video", null))
    return candidates.filter { it.isNotBlank() }.map(Uri::parse).firstOrNull { uri ->
        runCatching { context.contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false }.getOrDefault(false)
    }
}

/** A short silent loop, blurred and dimmed so it reads as colour and motion, not as something to watch. */
@OptIn(UnstableApi::class)
@Composable
private fun OwnVideoBackdrop(uri: Uri) {
    val context = LocalContext.current
    val player = remember(uri) {
        ExoPlayer.Builder(context.applicationContext)
            .setMediaSourceFactory(
                androidx.media3.exoplayer.source.DefaultMediaSourceFactory(
                    if (uri.scheme?.startsWith("http") == true) heroSourceFactory(context.applicationContext)
                    else androidx.media3.datasource.DefaultDataSource.Factory(context.applicationContext)
                )
            )
            .build().apply {
            setMediaItem(
                MediaItem.Builder().setUri(uri)
                    .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setEndPositionMs(6_000).build())
                    .build()
            )
            repeatMode = Player.REPEAT_MODE_ONE
            volume = 0f
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_AUDIO, true).build()
            playWhenReady = true
            prepare()
        }
    }
    DisposableEffect(player) {
        val lifecycle = (context as? ComponentActivity)?.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) player.pause()
            else if (event == Lifecycle.Event.ON_RESUME) player.play()
        }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer); player.release() }
    }
    AndroidView(
        factory = {
            (LayoutInflater.from(it).inflate(R.layout.feed_player_view, null) as PlayerView).apply {
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                useController = false
                this.player = player
            }
        },
        // Blur needs Android 12; the heavy dim covers older phones.
        modifier = Modifier.fillMaxSize().clipToBounds().blur(48.dp)
    )
    Box(Modifier.fillMaxSize().background(OrbitVoid.copy(alpha = if (android.os.Build.VERSION.SDK_INT >= 31) .6f else .86f)))
}

@Composable
internal fun ChooseVideoScreen(state: OrbitState, onAllowCamera: (() -> Unit)? = null) {
    val context = LocalContext.current
    val own = remember { ownVideo(context) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(PhotoPost.MOST)) { state.fromPhone(context, it) }
    val choose = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }
    Box(Modifier.fillMaxSize().background(OrbitVoid)) {
        // Your own video if you have one, otherwise the best one in the feed.
        val backdrop = own ?: remember(state.posts) {
            (context.getSharedPreferences("orbit", Context.MODE_PRIVATE).getString("hero_url", null)
                ?: rankHeroVideos(state.posts).firstOrNull()?.videoUrl)?.let(Uri::parse)
        }
        if (backdrop != null) OwnVideoBackdrop(backdrop)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.35f to OrbitVoid.copy(alpha = 0f), 0.75f to OrbitVoid)))
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                OrbitIconButton(Ph.XBold, "Close", tint = OrbitBone) { closeCreate(state) }
                Spacer(Modifier.weight(1f))
                OrbitWordmark(height = OrbitFrame.wordmark, onDark = true)
            }
            Spacer(Modifier.weight(1f))
            Box(Modifier.width(24.dp).height(2.dp).background(OrbitSignal))
            Text("Create an\noriginal video", color = OrbitBone, fontSize = OrbitType.display, lineHeight = 39.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp))
            Text("Record here, or choose photos or a video from your phone.", color = OrbitBone.copy(alpha = OrbitAlpha.muted), fontSize = OrbitType.name, modifier = Modifier.padding(top = 12.dp, bottom = 28.dp))
            if (onAllowCamera != null) {
                OrbitButton("Record in Orbit", Modifier.column(OrbitFrame.buttonMax), ButtonRole.Signal, ButtonSize.Large) { onAllowCamera() }
                Spacer(Modifier.height(OrbitSpace.xs))
            }
            OrbitButton("Choose from your phone", Modifier.column(OrbitFrame.buttonMax), ButtonRole.Quiet, ButtonSize.Large, Ph.UploadSimpleBold) { choose() }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                listOf("Write a text post" to { state.writingPost = true }, "Combine clips" to { state.layoutOpen = true }).forEach { (label, open) ->
                    Text(label, color = OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold, modifier = Modifier.noRippleClickable(onClick = open).padding(horizontal = 8.dp, vertical = 14.dp))
                }
            }
            val drafts = remember { Drafts.list(context).size }
            if (drafts > 0) Text(
                if (drafts == 1) "1 draft waiting" else "$drafts drafts waiting", color = OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.CenterHorizontally).noRippleClickable { state.draftsOpen = true }.padding(horizontal = 16.dp, vertical = 14.dp)
            )
            if (onAllowCamera != null) Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Icon(Ph.LockBold, null, tint = OrbitBone.copy(alpha = OrbitAlpha.muted), modifier = Modifier.size(14.dp))
                Text("Camera and mic are asked only if you record.", color = OrbitBone.copy(alpha = OrbitAlpha.muted), fontSize = OrbitType.meta, modifier = Modifier.padding(start = 6.dp))
            }
        }
    }
}
