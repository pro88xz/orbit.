package com.devbangs.orbit

import android.content.Context
import android.graphics.Matrix
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import java.io.File

/** Videos kept on the phone, oldest out first, so one that was watched or fetched early plays again without a connection. */
@OptIn(UnstableApi::class)
internal object FeedCache {
    private const val SMALLEST = 128L * 1024 * 1024
    private const val LARGEST = 512L * 1024 * 1024
    @Volatile private var cache: SimpleCache? = null

    /** A tenth of the free space, within limits. A phone that is nearly full keeps less. */
    fun room(freeBytes: Long): Long = (freeBytes / 10).coerceIn(SMALLEST, LARGEST)

    fun get(context: Context): SimpleCache = cache ?: synchronized(this) {
        cache ?: SimpleCache(
            File(context.applicationContext.cacheDir, "feed_video"),
            LeastRecentlyUsedCacheEvictor(room(context.applicationContext.cacheDir.usableSpace)),
            StandaloneDatabaseProvider(context.applicationContext)
        ).also { cache = it }
    }

    /** Everything that isn't being played right now. */
    fun clear(context: Context) {
        val kept = runCatching { get(context) }.getOrNull() ?: return
        kept.keys.toList().forEach { runCatching { kept.removeResource(it) } }
    }

    fun evict(context: Context, url: String) {
        if (url.isBlank()) return
        runCatching { get(context).removeResource(url) }
    }

    /** True when every byte is here, so it plays with no connection at all. Reads the disk: not for the main thread. */
    fun holdsAll(context: Context, url: String): Boolean {
        if (!url.startsWith("http")) return true
        return runCatching {
            val cache = get(context)
            val length = ContentMetadata.getContentLength(cache.getContentMetadata(url))
            length > 0 && cache.isCached(url, 0, length)
        }.getOrDefault(false)
    }

    /** How much of the start is here without a gap. */
    fun head(context: Context, url: String): Long =
        runCatching { get(context).getCachedLength(url, 0, 8L * 1024 * 1024) }.getOrDefault(0L).coerceAtLeast(0L)

    fun source(context: Context, block: Boolean = false): CacheDataSource.Factory =
        CacheDataSource.Factory()
            .setCache(get(context))
            .setUpstreamDataSourceFactory(MediaAccess.source(context))
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR or if (block) CacheDataSource.FLAG_BLOCK_ON_CACHE else 0)
}

/**
 * Decides how much each player loads. The one on screen gets the connection. One waiting its turn stops after a few
 * seconds, which is all it needs to start at once. A weak link starts a little later so it doesn't stop straight after.
 */
@OptIn(UnstableApi::class)
private class FeedLoadControl(bufferBytes: Int) : DefaultLoadControl(
    DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE), 20_000, 45_000, 700, 2_000, bufferBytes, false, 0, false
) {
    @Volatile var onScreen = false

    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean =
        if (!onScreen && parameters.bufferedDurationUs >= WAITING_US) false else super.shouldContinueLoading(parameters)

    override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean {
        if (!super.shouldStartPlayback(parameters)) return false
        val needed = if (Net.signal != Signal.Weak) return true else if (parameters.rebuffering) 5_000_000L else 2_000_000L
        // Everything there is counts as enough, or a two second clip would never start.
        return parameters.bufferedDurationUs >= needed || !super.shouldContinueLoading(parameters) || endsSoon(parameters)
    }

    private fun endsSoon(p: LoadControl.Parameters): Boolean = runCatching {
        val period = p.timeline.getPeriodByUid(p.mediaPeriodId.periodUid, androidx.media3.common.Timeline.Period())
        period.durationUs != C.TIME_UNSET && p.playbackPositionUs + p.bufferedDurationUs >= period.durationUs - 300_000
    }.getOrDefault(true)

    private companion object { const val WAITING_US = 3_000_000L }
}

/** Which video each player should hold. Kept apart from the players so the rule can be tested on its own. */
internal object SlotPlan {
    /**
     * The player to use for [url]. One that already holds it wins, then an empty one, then the one furthest from
     * [page] that nobody can see. Null when all of them are on screen, which means wait.
     */
    fun pick(url: String, page: Int, held: List<Pair<Int, String?>>, visible: IntRange): Int? {
        held.indexOfFirst { it.second == url }.let { if (it >= 0) return it }
        held.indexOfFirst { it.second == null }.let { if (it >= 0) return it }
        return held.withIndex().filter { it.value.first !in visible }.maxByOrNull { kotlin.math.abs(it.value.first - page) }?.index
    }
}

/**
 * The players behind the feed. Each one belongs to a video, not to a page number, and is never taken from a page that
 * can still be seen. A page only gets a player once that player holds the page's own video. That is what keeps the
 * last video's picture from flashing up on the next page.
 */
@OptIn(UnstableApi::class)
class FeedPlayerPool(context: Context) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val tier = PhoneTier.of(app)

    /** One player and the video it holds. */
    inner class Slot internal constructor() {
        private val control = FeedLoadControl(tier.bufferBytes)
        val player: ExoPlayer = ExoPlayer.Builder(app).setLoadControl(control).build()
        var url by mutableStateOf<String?>(null)
            internal set
        internal var page = -1
        internal var retries = 0
        internal var cacheRetried = false
        internal var waitingForNetwork = false
        private var boundAt = 0L

        /** When this video last put its first picture on a surface. Zero until it has. */
        var drawnAt by mutableLongStateOf(0L)
            private set
        internal var onScreen: Boolean
            get() = control.onScreen
            set(value) { control.onScreen = value }

        init {
            player.repeatMode = Player.REPEAT_MODE_ONE
            player.playWhenReady = false
            // Do not let ExoPlayer pause the feed when a call or another app holds audio focus.
            player.setAudioAttributes(AudioAttributes.Builder().setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).setUsage(C.USAGE_MEDIA).build(), false)
            player.addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) = handleError(this@Slot, error)
                override fun onPlaybackStateChanged(playbackState: Int) { if (playbackState == Player.STATE_READY) prepareNext.run() }
            })
            player.addAnalyticsListener(object : AnalyticsListener {
                // The time it was drawn, because news of the last video's picture can arrive after this one was set.
                override fun onRenderedFirstFrame(eventTime: AnalyticsListener.EventTime, output: Any, renderTimeMs: Long) {
                    if (renderTimeMs >= boundAt) drawnAt = renderTimeMs
                }
            })
        }

        internal fun hold(url: String, page: Int, skipCache: Boolean = false) {
            // Off the old page's picture first, so nothing of this video can ever land there.
            player.clearVideoSurface()
            boundAt = SystemClock.elapsedRealtime()
            drawnAt = 0L
            this.page = page
            this.url = url
            waitingForNetwork = false
            // A file on this phone is already here. Keeping a second copy would only push out videos that aren't.
            val source = if (skipCache || !url.startsWith("http")) MediaAccess.source(app) else FeedCache.source(app)
            player.setMediaSource(DefaultMediaSourceFactory(source).setLoadErrorHandlingPolicy(patient).createMediaSource(MediaItem.fromUri(url)))
            player.prepare()
        }

        internal fun empty() {
            if (url == null) return
            player.clearVideoSurface()
            player.stop()
            player.clearMediaItems()
            url = null
            page = -1
            drawnAt = 0L
        }
    }

    /** Keeps trying through a dropped signal instead of giving up after three. */
    private val patient = object : DefaultLoadErrorHandlingPolicy() {
        override fun getMinimumLoadableRetryCount(dataType: Int): Int = 6
    }

    private val slots = List(tier.players) { Slot() }
    private var urls: List<String?> = emptyList()
    private var current = -1
    private var visible = IntRange.EMPTY
    private var released = false
    private var playWhenReady = false
    private var forceSilent = false
    private var focusGranted = true
    private val ahead = FeedAhead(app)

    private val audioFocus = FeedAudioFocus(app) { granted ->
        focusGranted = granted
        applyVolume()
    }
    private val recoverFocus = object : Runnable {
        override fun run() {
            if (released || !playWhenReady) return
            val next = audioFocus.available()
            if (next != focusGranted) {
                focusGranted = next
                applyVolume()
            }
            main.postDelayed(this, 1000)
        }
    }

    /** Called on the main thread when the *visible* video fails after recovery. */
    var onError: (String) -> Unit = {}

    /** The player that holds [url], or null while none does. Safe to read while composing. */
    fun slotFor(url: String?): Slot? = if (url == null) null else slots.firstOrNull { it.url == url }

    fun playerFor(url: String?): ExoPlayer? = slotFor(url)?.player

    private fun active(): Slot? = slotFor(urls.getOrNull(current))

    /**
     * Plays page [current] of [urls]. [visible] is every page with any part on screen: their players are left alone.
     */
    fun show(urls: List<String?>, current: Int, visible: IntRange, play: Boolean) {
        if (released) return
        val moved = current != this.current || urls.getOrNull(current) != this.urls.getOrNull(this.current)
        this.urls = urls
        this.current = current
        this.visible = visible
        if (play != playWhenReady || moved) {
            playWhenReady = play
            main.removeCallbacks(recoverFocus)
            if (play) {
                focusGranted = audioFocus.available()
                main.postDelayed(recoverFocus, 1000)
            } else audioFocus.abandon()
        }
        if (moved) ahead.stop()
        val url = urls.getOrNull(current)
        // Anything else still on screen is on its way out: it holds its last picture and goes quiet.
        slots.forEach { s ->
            if (s.url != url) {
                s.onScreen = false
                s.player.playWhenReady = false
                s.player.volume = 0f
                // Back to the start while nobody is looking, so coming back to it never shows a jump.
                if (s.url != null && s.page !in visible && s.player.currentPosition > 80) s.player.seekTo(0)
            }
        }
        if (url != null) {
            val index = SlotPlan.pick(url, current, slots.map { it.page to it.url }, visible)
            val slot = index?.let { slots[it] }
            if (slot != null) {
                if (slot.url != url) { slot.retries = 0; slot.cacheRetried = false; slot.hold(url, current) }
                slot.page = current
                slot.onScreen = true
                slot.player.playWhenReady = play
            }
        }
        applyVolume()
        prepareNext.run()
    }

    /** Clears this URL from the feed cache and plays it again from the network. */
    fun retry(url: String) {
        if (released || url.isBlank()) return
        val slot = slotFor(url) ?: return
        FeedCache.evict(app, url)
        slot.retries = 0
        slot.cacheRetried = true
        slot.hold(url, slot.page, skipCache = true)
        slot.player.playWhenReady = playWhenReady && slot === active()
        applyVolume()
    }

    /** The connection is back. Anything that stopped for lack of it carries on from where it was. */
    fun networkReturned() {
        if (released) return
        slots.forEach { s ->
            if (s.url != null && (s.waitingForNetwork || s.player.playbackState == Player.STATE_IDLE)) {
                s.waitingForNetwork = false
                s.retries = 0
                s.player.prepare()
            }
        }
        prepareNext.run()
    }

    fun setForceSilent(silent: Boolean) {
        forceSilent = silent
        applyVolume()
    }

    fun release() {
        released = true
        ahead.stop()
        audioFocus.abandon()
        main.removeCallbacksAndMessages(null)
        slots.forEach { it.player.release() }
    }

    private fun applyVolume() {
        if (released) return
        active()?.player?.volume = feedPlaybackVolume(focusGranted, Comfort.StartMuted.on, forceSilent)
    }

    private fun handleError(slot: Slot, error: PlaybackException) {
        if (released) return
        val url = slot.url ?: return
        val cacheFault = error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ||
            error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED
        // Without a connection there is nothing to fetch again, so what is kept must not be thrown away.
        if (cacheFault && !slot.cacheRetried && !Net.offline) {
            slot.cacheRetried = true
            main.post {
                if (released || slot.url != url) return@post
                FeedCache.evict(app, url)
                slot.hold(url, slot.page, skipCache = true)
                slot.player.playWhenReady = playWhenReady && slot === active()
                applyVolume()
            }
            return
        }
        if (Net.offline) {
            slot.waitingForNetwork = true
            if (slot === active()) onError(url)
            return
        }
        if (!cacheFault && slot.retries < 3) {
            slot.retries++
            // prepare() alone keeps the place in the video.
            main.postDelayed({ if (!released && slot.url == url) slot.player.prepare() }, 1000L * slot.retries)
            return
        }
        slot.waitingForNetwork = !cacheFault
        if (slot === active()) onError(url)
    }

    /** Gets the neighbours ready once the video on screen is safely ahead, so they never share a slow link with it. */
    private val prepareNext = object : Runnable {
        override fun run() {
            main.removeCallbacks(this)
            if (released || current < 0) return
            val p = active()?.player ?: return
            val left = if (p.duration > 0) p.duration - p.bufferedPosition else Long.MAX_VALUE
            val lead = p.bufferedPosition - p.currentPosition
            val whole = left < 500
            if (p.playbackState != Player.STATE_READY || !(whole || lead >= if (Net.signal == Signal.Weak) 8_000 else 3_000)) {
                main.postDelayed(this, 400)
                return
            }
            // Data Saver: people pay for the video they are watching, not for one they may never reach.
            if (Comfort.savingData(app)) return
            val next = urls.getOrNull(current + 1)
            if (next != null && slotFor(next) == null) {
                val index = SlotPlan.pick(next, current + 1, slots.map { it.page to it.url }, minOf(visible.first, current)..maxOf(visible.last, current))
                // Every player is on screen, which only lasts as long as the swipe.
                if (index == null) { main.postDelayed(this, 250); return }
                val slot = slots[index]
                slot.retries = 0
                slot.cacheRetried = false
                slot.onScreen = false
                slot.player.playWhenReady = false
                slot.player.volume = 0f
                slot.hold(next, current + 1)
            }
            ahead.fetch(urls, current, whole)
            if (!whole) main.postDelayed(this, 1500)
        }
    }
}

@Composable
fun rememberFeedPlayerPool(): FeedPlayerPool {
    val context = LocalContext.current
    val pool = remember { FeedPlayerPool(context) }
    DisposableEffect(pool) { onDispose { pool.release() } }
    LaunchedEffect(Net.returns) { if (Net.returns > 0) pool.networkReturned() }
    return pool
}

/**
 * Draws the video in [slot]. [onDrawn] says whether what can be seen belongs to it yet. Until then the page keeps its
 * still picture in front.
 */
@OptIn(UnstableApi::class)
@Composable
fun VideoPlayer(
    slot: FeedPlayerPool.Slot?,
    modifier: Modifier = Modifier,
    onDrawn: (Boolean) -> Unit = {}
) {
    val viewRef = remember { arrayOfNulls<PlayerView>(1) }
    var attachedAt by remember { mutableLongStateOf(Long.MAX_VALUE) }
    val player = slot?.player
    val drawn = slot != null && slot.drawnAt >= attachedAt
    LaunchedEffect(drawn) { onDrawn(drawn) }
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            (LayoutInflater.from(ctx).inflate(R.layout.feed_player_view, null) as PlayerView).also {
                viewRef[0] = it
                resetVideoTransform(it)
            }
        },
        // The same view serves page after page. Building one takes longer than a frame on a cheap phone.
        onReset = { it.player = null },
        update = {
            viewRef[0] = it
            if (it.player !== player) {
                it.player = null
                // Taken before attaching, so the first picture on this view always counts as later.
                attachedAt = if (player == null) Long.MAX_VALUE else SystemClock.elapsedRealtime()
                it.player = player
            }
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

/** An upright video fills the page. A wide one is shown whole. The still picture in front follows the same rule. */
internal fun fillsPage(width: Int, height: Int): Boolean = width > 0 && height > 0 && width.toFloat() / height <= 0.85f

@OptIn(UnstableApi::class)
private fun applyResizeMode(view: PlayerView, size: VideoSize?) {
    view.resizeMode =
        if (fillsPage(size?.width ?: 0, size?.height ?: 0)) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
}

@OptIn(UnstableApi::class)
private fun resetVideoTransform(view: PlayerView) {
    (view.videoSurfaceView as? TextureView)?.setTransform(Matrix())
}
