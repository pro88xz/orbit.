package com.orbit.social

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import java.io.File

/** On-disk LRU cache so a clip that was already watched (or pre-buffered) never hits the network twice. */
@OptIn(UnstableApi::class)
private object FeedCache {
    private const val MAX_BYTES = 256L * 1024 * 1024
    @Volatile private var cache: SimpleCache? = null

    fun get(context: Context): SimpleCache = cache ?: synchronized(this) {
        cache ?: SimpleCache(
            File(context.applicationContext.cacheDir, "feed_video"),
            LeastRecentlyUsedCacheEvictor(MAX_BYTES),
            StandaloneDatabaseProvider(context.applicationContext)
        ).also { cache = it }
    }
}

/**
 * Three ExoPlayers, one per page in a sliding window (previous, current, next).
 * Neighbours are prepared and paused on their first frame, so a swipe lands on a video that is
 * already buffered and decoded. Page N always uses slot N mod 3, so the window never collides.
 */
@OptIn(UnstableApi::class)
class FeedPlayerPool(context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private val urls = arrayOfNulls<String>(SIZE)
    private val retries = IntArray(SIZE)
    private var lastCurrent = -1
    private var released = false

    /** Called on the main thread when the *visible* video fails after all retries. */
    var onError: (String) -> Unit = {}

    private val players: List<ExoPlayer> = List(SIZE) { slot ->
        val upstream = DefaultDataSource.Factory(
            context.applicationContext,
            DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
        )
        val cached = CacheDataSource.Factory()
            .setCache(FeedCache.get(context))
            .setUpstreamDataSourceFactory(upstream)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        ExoPlayer.Builder(context.applicationContext)
            .setMediaSourceFactory(DefaultMediaSourceFactory(cached))
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(2_000, 10_000, 400, 800)
                    .setPrioritizeTimeOverSizeThresholds(true)
                    .build()
            )
            .build()
            .apply {
                repeatMode = Player.REPEAT_MODE_ONE
                playWhenReady = false
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                        .setUsage(C.USAGE_MEDIA)
                        .build(),
                    true
                )
                addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        if (retries[slot] < 3) {
                            retries[slot]++
                            main.postDelayed({ if (!released) prepare() }, 1000L * retries[slot])
                        } else if (slot == Math.floorMod(lastCurrent, SIZE)) {
                            onError(error.errorCodeName)
                        }
                    }
                })
            }
    }

    fun playerFor(page: Int): ExoPlayer = players[Math.floorMod(page, SIZE)]

    /**
     * Makes the window around [current] match the feed: loads what is missing, plays only the
     * current page (and only when [play]), and keeps neighbours paused and silent.
     */
    fun sync(urlOf: (Int) -> String?, current: Int, play: Boolean) {
        if (released) return
        val becameCurrent = current != lastCurrent
        lastCurrent = current
        for (offset in -1..1) {
            val page = current + offset
            val slot = Math.floorMod(page, SIZE)
            val p = players[slot]
            val url = urlOf(page)
            if (url == null) {
                if (urls[slot] != null) { p.stop(); p.clearMediaItems(); urls[slot] = null }
                p.playWhenReady = false
                continue
            }
            if (urls[slot] != url) {
                urls[slot] = url
                retries[slot] = 0
                p.setMediaItem(MediaItem.fromUri(url))
                p.prepare()
            } else if (offset == 0 && becameCurrent) {
                p.seekTo(0)
            }
            if (offset == 0) {
                p.volume = 1f
                p.playWhenReady = play
            } else {
                p.volume = 0f
                p.playWhenReady = false
            }
        }
    }

    fun release() {
        released = true
        main.removeCallbacksAndMessages(null)
        players.forEach { it.release() }
    }

    private companion object { const val SIZE = 3 }
}

@Composable
fun rememberFeedPlayerPool(): FeedPlayerPool {
    val context = LocalContext.current
    val pool = remember { FeedPlayerPool(context) }
    DisposableEffect(pool) { onDispose { pool.release() } }
    return pool
}

/**
 * Renders [player]; null means this page is outside the preload window.
 */
@OptIn(UnstableApi::class)
@Composable
fun VideoPlayer(
    player: ExoPlayer?,
    modifier: Modifier = Modifier,
    wholeFrame: Boolean = false
) {
    val viewRef = remember { arrayOfNulls<PlayerView>(1) }
    var ratio by remember(player) { mutableFloatStateOf(player?.videoSize?.ratio() ?: 0f) }
    var backdrop by remember(player) { mutableStateOf<android.graphics.Bitmap?>(null) }
    // A tiny copy of the current frame, stretched, makes a soft backdrop on every Android version.
    LaunchedEffect(player, wholeFrame) {
        while (wholeFrame && player != null) {
            val texture = viewRef[0]?.videoSurfaceView as? android.view.TextureView
            if (ratio > 0f) texture?.getBitmap(24, (24 / ratio).toInt().coerceAtLeast(1))?.let { backdrop = it }
            kotlinx.coroutines.delay(400)
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        val soft = backdrop
        if (wholeFrame && soft != null) {
            Image(
                soft.asImageBitmap(), null, Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
                colorFilter = ColorFilter.tint(Color.Black.copy(alpha = .55f), BlendMode.SrcAtop)
            )
        }
        AndroidView(
            // Same view in both modes, so opening comments never restarts the picture.
            modifier = if (wholeFrame && ratio > 0f) {
                Modifier.statusBarsPadding().padding(8.dp).aspectRatio(ratio).clip(RoundedCornerShape(20.dp))
            } else Modifier.fillMaxSize(),
            factory = { ctx ->
                (LayoutInflater.from(ctx).inflate(R.layout.feed_player_view, null) as PlayerView)
                    .also { viewRef[0] = it }
            },
            update = { if (it.player !== player) it.player = player },
            onRelease = { it.player = null }
        )
    }
    // Portrait clips fill the whole screen (full-bleed); anything wider stays letterboxed.
    DisposableEffect(player, wholeFrame) {
        val p = player ?: return@DisposableEffect onDispose { }
        fun fit(size: VideoSize) {
            val view = viewRef[0] ?: return
            val portrait = size.width > 0 && size.height > 0 && size.width.toFloat() / size.height < 0.7f
            view.resizeMode =
                if (portrait && !wholeFrame) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
        fit(p.videoSize)
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                ratio = videoSize.ratio()
                fit(videoSize)
            }
        }
        p.addListener(listener)
        onDispose { p.removeListener(listener) }
    }
}

private fun VideoSize.ratio() = if (height > 0) width * pixelWidthHeightRatio / height else 0f
