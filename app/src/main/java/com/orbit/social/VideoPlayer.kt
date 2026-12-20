package com.orbit.social

import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.TextureView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

/** One ExoPlayer shared by the whole feed (avoids exhausting hardware decoders). */
@Composable
fun rememberFeedPlayer(): ExoPlayer {
    val context = LocalContext.current
    val player = remember {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_ONE
            volume = 1f
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                true
            )
        }
    }
    DisposableEffect(player) {
        val handler = Handler(Looper.getMainLooper())
        var retries = 0
        val listener = object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { retries = 0 }
            override fun onPlayerError(error: PlaybackException) {
                if (retries < 3) {
                    retries++
                    handler.postDelayed({ player.prepare(); player.play() }, 1000L * retries)
                } else {
                    Toast.makeText(context, "Video error: ${error.errorCodeName}", Toast.LENGTH_LONG).show()
                }
            }
        }
        player.addListener(listener)
        val lifecycle = (context as? ComponentActivity)?.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> player.pause()
                Lifecycle.Event.ON_START -> if (player.mediaItemCount > 0) player.play()
                else -> Unit
            }
        }
        lifecycle?.addObserver(observer)
        onDispose {
            lifecycle?.removeObserver(observer)
            handler.removeCallbacksAndMessages(null)
            player.removeListener(listener)
            player.release()
        }
    }
    return player
}

/** Shows the shared player's output only on the active page and reports its colour. */
@Composable
fun VideoPlayer(
    player: ExoPlayer,
    active: Boolean,
    modifier: Modifier = Modifier,
    onFrameColor: (Color) -> Unit = {}
) {
    val viewRef = remember { arrayOfNulls<PlayerView>(1) }
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            (LayoutInflater.from(ctx).inflate(R.layout.feed_player_view, null) as PlayerView)
                .also { viewRef[0] = it }
        },
        update = { it.player = if (active) player else null },
        onRelease = { it.player = null }
    )
    // Sample a tiny frame from the video that is already on screen (no second decoder).
    LaunchedEffect(active, player) {
        if (!active) return@LaunchedEffect
        delay(600)
        while (true) {
            val tv = viewRef[0]?.videoSurfaceView as? TextureView
            if (tv != null && tv.isAvailable && player.playbackState == Player.STATE_READY) {
                runCatching { tv.getBitmap(24, 24) }.getOrNull()
                    ?.let { VideoColors.fromBitmap(it) }
                    ?.let(onFrameColor)
            }
            delay(2000)
        }
    }
}
