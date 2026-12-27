package com.devbangs.orbit

import android.content.Context
import android.graphics.Matrix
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
 * Two pooled players: the clip on screen, and the next clip warmed only after the active
 * player has rendered its first frame. The previous page is never prepared.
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
    private var activeReady = false
    private var forceSilent = false
    private var focusGranted = true
    private var urlOf: (Int) -> String? = { null }
    private val audioFocus = FeedAudioFocus(app) { granted ->
        focusGranted = granted
        applyActiveVolume()
    }
    private val recoverFocus = object : Runnable {
        override fun run() {
            if (released || !playWhenReady) return
            val next = audioFocus.available()
            if (next != focusGranted) {
                focusGranted = next
                applyActiveVolume()
            }
            main.postDelayed(this, 1000)
        }
    }

    /** Called on the main thread when the *visible* video fails after recovery. */
    var onError: (String) -> Unit = {}

    private val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
    private val upstream = DefaultDataSource.Factory(app, http)

    private val players: List<ExoPlayer> = List(SIZE) { slot ->
        ExoPlayer.Builder(app)
            .setLoadControl(
                DefaultLoadControl.Builder()
                    // min, max, needed to start, needed to resume after a stall
                    .setBufferDurationsMs(30_000, 60_000, 1_500, 4_000)
                    .setPrioritizeTimeOverSizeThresholds(true)
                    .build()
            )
            .build()
            .apply {
                repeatMode = Player.REPEAT_MODE_ONE
                playWhenReady = false
                // Do not let ExoPlayer pause the feed when a call or another app holds audio focus.
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                        .setUsage(C.USAGE_MEDIA)
                        .build(),
                    false
                )
                addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        handleError(slot, error)
                    }
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_READY) markActiveReady(slot)
                    }
                    override fun onRenderedFirstFrame() {
                        markActiveReady(slot)
                    }
                })
            }
    }

    fun playerFor(page: Int): ExoPlayer = players[Math.floorMod(page, SIZE)]

    /**
     * Plays the current page. The next page is prepared only after the active player is ready,
     * so startup keeps the whole connection.
     */
    fun sync(urlOf: (Int) -> String?, current: Int, play: Boolean) {
        if (released) return
        this.urlOf = urlOf
        playWhenReady = play
        main.removeCallbacks(recoverFocus)
        if (play) {
            focusGranted = audioFocus.available()
            main.postDelayed(recoverFocus, 1000)
        } else {
            audioFocus.abandon()
        }
        val becameCurrent = current != lastCurrent
        lastCurrent = current
        val activeSlot = Math.floorMod(current, SIZE)
        val nextSlot = Math.floorMod(current + 1, SIZE)
        if (becameCurrent) activeReady = false

        bindActive(activeSlot, urlOf(current), play, becameCurrent)

        if (nextSlot != activeSlot && (!activeReady || urls[nextSlot] != urlOf(current + 1))) releaseSlot(nextSlot)
        if (activeReady) warmStandby.run()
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
        activeReady = false
        releaseSlot(Math.floorMod(lastCurrent + 1, SIZE))
        prepare(slot, url, fromNetwork = true)
        applyActiveVolume()
        players[slot].playWhenReady = playWhenReady
    }

    fun setForceSilent(silent: Boolean) {
        forceSilent = silent
        applyActiveVolume()
    }

    fun release() {
        released = true
        audioFocus.abandon()
        main.removeCallbacks(recoverFocus)
        main.removeCallbacksAndMessages(null)
        players.forEach { it.release() }
    }

    private fun markActiveReady(slot: Int) {
        if (released || lastCurrent < 0) return
        if (slot != Math.floorMod(lastCurrent, SIZE)) return
        activeReady = true
        warmStandby.run()
    }

    private fun bindActive(slot: Int, url: String?, play: Boolean, becameCurrent: Boolean) {
        val p = players[slot]
        if (url == null) {
            releaseSlot(slot)
            return
        }
        if (urls[slot] != url) {
            urls[slot] = url
            retries[slot] = 0
            cacheRetried[slot] = false
            bypassCache[slot] = false
            activeReady = false
            prepare(slot, url, fromNetwork = false)
        } else if (becameCurrent && p.currentPosition > 80) {
            p.seekTo(0)
        }
        applyActiveVolume()
        p.playWhenReady = play
        if (p.playbackState == Player.STATE_READY) activeReady = true
    }

    private fun applyActiveVolume() {
        if (released || lastCurrent < 0) return
        val startMuted = app.getSharedPreferences("orbit", Context.MODE_PRIVATE)
            .getBoolean("setting_start_muted", false)
        players[Math.floorMod(lastCurrent, SIZE)].volume =
            feedPlaybackVolume(focusGranted, startMuted, forceSilent)
    }

    private fun bindStandby(slot: Int, url: String?) {
        if (released || slot == Math.floorMod(lastCurrent, SIZE)) return
        val p = players[slot]
        if (url == null) {
            releaseSlot(slot)
            return
        }
        if (urls[slot] != url) {
            urls[slot] = url
            retries[slot] = 0
            cacheRetried[slot] = false
            bypassCache[slot] = false
            prepare(slot, url, fromNetwork = false)
        }
        p.volume = 0f
        p.playWhenReady = false
    }

    private fun releaseSlot(slot: Int) {
        if (slot == Math.floorMod(lastCurrent, SIZE) && urls[slot] != null) return
        val p = players[slot]
        if (urls[slot] != null) {
            p.stop()
            p.clearMediaItems()
            urls[slot] = null
        }
        p.playWhenReady = false
        p.volume = 0f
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

    /** Loads the next clip only once the one on screen is safely ahead, so they don't share a slow link. */
    private val warmStandby = object : Runnable {
        override fun run() {
            main.removeCallbacks(this)
            if (released || lastCurrent < 0 || !activeReady) return
            val p = players[Math.floorMod(lastCurrent, SIZE)]
            val safe = p.bufferedPosition - p.currentPosition >= STANDBY_AFTER_MS ||
                (p.duration > 0 && p.bufferedPosition >= p.duration - 500)
            if (safe) bindStandby(Math.floorMod(lastCurrent + 1, SIZE), urlOf(lastCurrent + 1))
            else main.postDelayed(this, 1000)
        }
    }

    private companion object {
        const val STANDBY_AFTER_MS = 15_000L
        const val SIZE = 2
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
