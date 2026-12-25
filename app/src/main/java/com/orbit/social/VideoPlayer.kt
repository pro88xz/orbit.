package com.orbit.social

import android.content.Context
import android.graphics.Matrix
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.TextureView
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
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** On-disk LRU cache so a clip that was already watched (or pre-buffered) never hits the network twice. */
@OptIn(UnstableApi::class)
internal object FeedCache {
    private const val MAX_BYTES = 256L * 1024 * 1024
    @Volatile private var cache: SimpleCache? = null

    fun get(context: Context): SimpleCache = cache ?: synchronized(this) {
        cache ?: SimpleCache(
            File(context.applicationContext.cacheDir, "feed_video"),
            LeastRecentlyUsedCacheEvictor(MAX_BYTES),
            StandaloneDatabaseProvider(context.applicationContext)
        ).also { cache = it }
    }

    fun evict(context: Context, url: String) {
        if (url.isBlank()) return
        runCatching { get(context).removeResource(url) }
    }
}

/**
 * One active ExoPlayer downloads at a time so the clip on screen gets the whole connection.
 * Neighbours stay idle; once the current page is ready, the next clips are prefetched into [FeedCache].
 */
@OptIn(UnstableApi::class)
class FeedPlayerPool(context: Context) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val urls = arrayOfNulls<String>(SIZE)
    private val retries = IntArray(SIZE)
    private val cacheRetried = BooleanArray(SIZE)
    private val bypassCache = BooleanArray(SIZE)
    private var lastCurrent = -1
    private var released = false
    private var playWhenReady = false
    private var urlOf: (Int) -> String? = { null }
    private val prefetchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var prefetchJob: Job? = null
    @Volatile private var prefetchWriter: CacheWriter? = null

    /** Called on the main thread when the *visible* video fails after recovery. */
    var onError: (String) -> Unit = {}

    private val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
    private val upstream = DefaultDataSource.Factory(app, http)

    private val players: List<ExoPlayer> = List(SIZE) { slot ->
        ExoPlayer.Builder(app)
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(15_000, 45_000, 500, 1_000)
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
                        handleError(slot, error)
                    }
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_READY && slot == Math.floorMod(lastCurrent, SIZE)) {
                            startPrefetch()
                        }
                    }
                    override fun onRenderedFirstFrame() {
                        if (slot == Math.floorMod(lastCurrent, SIZE)) startPrefetch()
                    }
                })
            }
    }

    fun playerFor(page: Int): ExoPlayer = players[Math.floorMod(page, SIZE)]

    /**
     * Loads and plays only the current page. Neighbours are stopped so they cannot share the
     * connection; the next clips are prefetched after the current page is ready.
     */
    fun sync(urlOf: (Int) -> String?, current: Int, play: Boolean) {
        if (released) return
        this.urlOf = urlOf
        playWhenReady = play
        val becameCurrent = current != lastCurrent
        lastCurrent = current
        cancelPrefetch()
        for (offset in -1..1) {
            val page = current + offset
            val slot = Math.floorMod(page, SIZE)
            val p = players[slot]
            val url = urlOf(page)
            if (offset != 0 || url == null) {
                if (urls[slot] != null) {
                    p.stop()
                    p.clearMediaItems()
                    urls[slot] = null
                }
                p.playWhenReady = false
                continue
            }
            if (urls[slot] != url) {
                urls[slot] = url
                retries[slot] = 0
                cacheRetried[slot] = false
                bypassCache[slot] = false
                prepare(slot, url, fromNetwork = false)
            } else if (becameCurrent) {
                p.seekTo(0)
            }
            p.volume = 1f
            p.playWhenReady = play
            if (p.playbackState == Player.STATE_READY) startPrefetch()
        }
    }

    /** Clears this URL from the feed cache and plays it again from the network. */
    fun retry(url: String) {
        if (released || url.isBlank()) return
        FeedCache.evict(app, url)
        val slot = Math.floorMod(lastCurrent, SIZE)
        urls[slot] = url
        retries[slot] = 0
        cacheRetried[slot] = true
        bypassCache[slot] = true
        prepare(slot, url, fromNetwork = true)
        players[slot].volume = 1f
        players[slot].playWhenReady = playWhenReady
    }

    fun release() {
        released = true
        cancelPrefetch()
        prefetchScope.cancel()
        main.removeCallbacksAndMessages(null)
        players.forEach { it.release() }
    }

    private fun prepare(slot: Int, url: String, fromNetwork: Boolean) {
        val factory = if (fromNetwork) upstream else cachedFactory()
        val source = DefaultMediaSourceFactory(factory).createMediaSource(MediaItem.fromUri(url))
        players[slot].setMediaSource(source)
        players[slot].prepare()
    }

    private fun cachedFactory(): CacheDataSource.Factory =
        CacheDataSource.Factory()
            .setCache(FeedCache.get(app))
            .setUpstreamDataSourceFactory(upstream)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

    private fun handleError(slot: Int, error: PlaybackException) {
        if (released) return
        val url = urls[slot] ?: return
        val cacheFault = error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ||
            error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED
        if (cacheFault && !cacheRetried[slot]) {
            cacheRetried[slot] = true
            bypassCache[slot] = true
            FeedCache.evict(app, url)
            main.post { if (!released && urls[slot] == url) prepare(slot, url, fromNetwork = true) }
            return
        }
        if (!cacheFault && retries[slot] < 2) {
            retries[slot]++
            main.postDelayed({
                if (!released && urls[slot] == url) prepare(slot, url, fromNetwork = bypassCache[slot])
            }, 1000L * retries[slot])
            return
        }
        if (slot == Math.floorMod(lastCurrent, SIZE)) onError(url)
    }

    private fun startPrefetch() {
        if (released || prefetchJob?.isActive == true) return
        val current = lastCurrent
        val next = listOfNotNull(urlOf(current + 1), urlOf(current + 2)).distinct()
        if (next.isEmpty()) return
        prefetchJob = prefetchScope.launch {
            for (url in next) {
                if (released) return@launch
                prefetch(url)
            }
        }
    }

    private fun prefetch(url: String) {
        val cached = CacheDataSource.Factory()
            .setCache(FeedCache.get(app))
            .setUpstreamDataSourceFactory(upstream)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
            .createDataSource()
        val spec = DataSpec.Builder()
            .setUri(Uri.parse(url))
            .setPosition(0)
            .setLength(PREFETCH_BYTES)
            .build()
        val writer = CacheWriter(cached, spec, null, null)
        prefetchWriter = writer
        try {
            writer.cache()
        } catch (_: Exception) {
            // Prefetch is best-effort; the next swipe will load from the network if needed.
        } finally {
            if (prefetchWriter === writer) prefetchWriter = null
        }
    }

    private fun cancelPrefetch() {
        prefetchWriter?.cancel()
        prefetchWriter = null
        prefetchJob?.cancel()
        prefetchJob = null
    }

    private companion object {
        const val SIZE = 3
        const val PREFETCH_BYTES = 1_500_000L
    }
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
    modifier: Modifier = Modifier
) {
    val viewRef = remember { arrayOfNulls<PlayerView>(1) }
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            (LayoutInflater.from(ctx).inflate(R.layout.feed_player_view, null) as PlayerView)
                .also {
                    viewRef[0] = it
                    resetVideoTransform(it)
                }
        },
        update = {
            if (it.player !== player) it.player = player
            resetVideoTransform(it)
            applyResizeMode(it, player?.videoSize)
        },
        onRelease = { it.player = null }
    )
    DisposableEffect(player) {
        val p = player ?: return@DisposableEffect onDispose { }
        fun fit(size: VideoSize) {
            val view = viewRef[0] ?: return
            resetVideoTransform(view)
            applyResizeMode(view, size)
        }
        fit(p.videoSize)
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) = fit(videoSize)
        }
        p.addListener(listener)
        onDispose { p.removeListener(listener) }
    }
}

@OptIn(UnstableApi::class)
private fun applyResizeMode(view: PlayerView, size: VideoSize?) {
    val width = size?.width ?: 0
    val height = size?.height ?: 0
    val vertical = width > 0 && height > 0 && width.toFloat() / height <= 0.85f
    view.resizeMode =
        if (vertical) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
}

@OptIn(UnstableApi::class)
private fun resetVideoTransform(view: PlayerView) {
    (view.videoSurfaceView as? TextureView)?.setTransform(Matrix())
}
