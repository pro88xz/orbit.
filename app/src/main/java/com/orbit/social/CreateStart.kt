package com.orbit.social

import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Lock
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
import org.json.JSONArray
import kotlin.math.cos
import kotlin.math.sin

/** Keeps the latest import or recording so the Create screen can show the user's own work. */
internal fun rememberLastVideo(context: Context, uri: Uri) {
    runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    context.getSharedPreferences("orbit", Context.MODE_PRIVATE).edit().putString("last_video", uri.toString()).apply()
}

/** Newest draft first, then the latest import; only one that still opens. */
private fun ownVideo(context: Context): Uri? {
    val prefs = context.getSharedPreferences("orbit", Context.MODE_PRIVATE)
    val drafts = runCatching { JSONArray(prefs.getString("video_drafts", "[]")) }.getOrDefault(JSONArray())
    val candidates = (0 until drafts.length()).mapNotNull { drafts.optJSONObject(it)?.optString("uri") } +
        listOfNotNull(prefs.getString("last_video", null))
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
        ExoPlayer.Builder(context.applicationContext).build().apply {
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

/** Faint rings and one planet: drawn, so there is no picture of anyone. */
@Composable
private fun OrbitRingsBackdrop() {
    Canvas(Modifier.fillMaxSize()) {
        val centre = Offset(size.width / 2f, size.height * .3f)
        listOf(.2f, .34f, .5f).forEachIndexed { i, r ->
            drawCircle(OrbitBone.copy(alpha = .12f - i * .03f), size.width * r, centre, style = Stroke(1.dp.toPx()))
        }
        val a = Math.toRadians(-35.0)
        val r = size.width * .34f
        drawCircle(OrbitSignal, 6.dp.toPx(), Offset(centre.x + r * cos(a).toFloat(), centre.y + r * sin(a).toFloat()))
    }
}

@Composable
internal fun ChooseVideoScreen(state: OrbitState, onAllowCamera: (() -> Unit)? = null) {
    val context = LocalContext.current
    val own = remember { ownVideo(context) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) state.pickedVideo = uri
    }
    val choose = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) }
    Box(Modifier.fillMaxSize().background(OrbitVoid)) {
        // Only the person's own work goes back here. With none yet, Orbit's rings stand in.
        if (own != null) OwnVideoBackdrop(own) else OrbitRingsBackdrop()
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.35f to OrbitVoid.copy(alpha = 0f), 0.75f to OrbitVoid)))
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Close, "Close", tint = OrbitBone, modifier = Modifier.size(34.dp).noRippleClickable { closeCreate(state) })
                Spacer(Modifier.weight(1f))
                Text("Orbit", color = OrbitBone, fontSize = 20.sp)
            }
            Spacer(Modifier.weight(1f))
            Box(Modifier.width(24.dp).height(2.dp).background(OrbitSignal))
            Text("Create an\noriginal video", color = OrbitBone, fontSize = 34.sp, lineHeight = 39.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp))
            Text("Record here, or import one you already made.", color = OrbitBone.copy(alpha = .65f), fontSize = 16.sp, modifier = Modifier.padding(top = 12.dp, bottom = 28.dp))
            val shape = RoundedCornerShape(14.dp)
            if (onAllowCamera != null) {
                Box(Modifier.fillMaxWidth().height(56.dp).clip(shape).background(OrbitSignal).clickable { onAllowCamera() }, contentAlignment = Alignment.Center) {
                    Text("Record in Orbit", color = OrbitVoid, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Box(Modifier.align(Alignment.CenterEnd).padding(end = 14.dp).size(28.dp).clip(CircleShape).background(OrbitVoid), contentAlignment = Alignment.Center) {
                        Text("→", color = OrbitBone, fontSize = 16.sp)
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
            Row(
                Modifier.fillMaxWidth().height(56.dp).clip(shape).background(OrbitBone.copy(alpha = .08f))
                    .border(1.dp, OrbitBone.copy(alpha = .35f), shape).clickable { choose() },
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Outlined.FileUpload, null, tint = OrbitBone, modifier = Modifier.size(20.dp))
                Text("Import a video", color = OrbitBone, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 10.dp))
            }
            if (onAllowCamera != null) Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Lock, null, tint = OrbitBone.copy(alpha = .55f), modifier = Modifier.size(14.dp))
                Text("Camera and mic are asked only if you record.", color = OrbitBone.copy(alpha = .55f), fontSize = 12.sp, modifier = Modifier.padding(start = 6.dp))
            }
        }
    }
}
