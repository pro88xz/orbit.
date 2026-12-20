package com.orbit.social

import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

/** One ExoPlayer shared by the whole feed (avoids exhausting hardware decoders). */
@Composable
fun rememberFeedPlayer(): ExoPlayer {
    val context = LocalContext.current
    val player = remember {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_ONE
            volume = 0f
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

/** Shows the shared player's output only on the active page. */
@Composable
fun VideoPlayer(player: ExoPlayer, active: Boolean, modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { ctx -> LayoutInflater.from(ctx).inflate(R.layout.feed_player_view, null) as PlayerView },
        update = { it.player = if (active) player else null },
        onRelease = { it.player = null }
    )
}
