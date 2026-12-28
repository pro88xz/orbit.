package com.devbangs.orbit

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheWriter
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What to fetch before anybody swipes to it. [bytes] null means all of it. */
internal data class AheadItem(val url: String, val bytes: Long?)

internal object AheadPlan {
    /**
     * Openings of the next few videos, so a swipe starts at once. When the one on screen has fully arrived and the
     * connection costs nothing, the next few are kept whole, and those are the ones that still play without a signal.
     */
    fun plan(urls: List<String?>, current: Int, whole: Boolean, signal: Signal, metered: Boolean, roomBytes: Long): List<AheadItem> {
        if (signal == Signal.None || current < 0 || roomBytes < 300L * 1024 * 1024) return emptyList()
        val next = urls.drop(current + 1).filterNotNull().filter { it.startsWith("http") }.distinct()
        val openings = when {
            signal == Signal.Weak -> next.take(2).map { AheadItem(it, 384L * 1024) }
            metered -> next.take(3).map { AheadItem(it, 768L * 1024) }
            else -> next.take(6).map { AheadItem(it, 1024L * 1024) }
        }
        val kept = if (whole && !metered && signal == Signal.Good) next.take(5).map { AheadItem(it, null) } else emptyList()
        return openings + kept
    }
}

/** Fetches ahead of the viewer, one thing at a time, and stops the moment the video on screen needs the connection. */
@OptIn(UnstableApi::class)
internal class FeedAhead(private val app: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private var job: Job? = null
    private var doing: List<AheadItem> = emptyList()
    @Volatile private var writer: CacheWriter? = null

    fun fetch(urls: List<String?>, current: Int, whole: Boolean) {
        val plan = AheadPlan.plan(urls, current, whole, Net.signal, Net.metered(app), app.cacheDir.usableSpace)
        if (plan == doing) return
        stop()
        doing = plan
        job = scope.launch {
            for (item in plan) {
                if (!isActive) return@launch
                if (item.bytes == null) { if (!FeedCache.holdsAll(app, item.url)) get(item.url, null) }
                else {
                    if (FeedCache.head(app, item.url) < item.bytes) get(item.url, item.bytes)
                    Stills.fromKeptVideo(app, item.url)
                }
            }
        }
    }

    private fun get(url: String, bytes: Long?) {
        val spec = DataSpec.Builder().setUri(Uri.parse(url)).apply { if (bytes != null) setLength(bytes) }.build()
        val next = CacheWriter(FeedCache.source(app).createDataSource(), spec, null, null)
        writer = next
        // Being stopped half way is normal here. What did arrive stays, and the player carries on from it.
        runCatching { next.cache() }
        writer = null
    }

    fun stop() {
        job?.cancel()
        writer?.cancel()
        job = null
        doing = emptyList()
    }
}

/**
 * The first picture of each video. It stands in front until the video itself has drawn, so a page never shows black
 * or somebody else's last frame, and it is still there when the video can't load at all.
 */
internal object Stills {
    private val memory = object : android.util.LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 12).toInt().coerceAtMost(32 * 1024 * 1024)) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    private fun key(url: String) = "$url#first"

    /** One at a time. Reading a picture out of a video takes a decoder, and the videos themselves need those. */
    private val reading = Any()
    /** How much of a video there was when no picture came out of it. Trying again is only worth it once there is more. */
    private val failedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    fun ready(url: String): Bitmap? = memory.get(url)

    /** From this phone only. Asking the network for a picture would take the connection from the video itself. */
    fun load(app: Context, url: String, coverMs: Int?): Bitmap? =
        memory.get(url) ?: (Kept.picture(app, key(url)) ?: fromKeptVideo(app, url) ?: VideoThumbs.kept(app, url, coverMs))?.also { it.prepareToDraw(); memory.put(url, it) }

    /** Orbit's videos keep their index at the front, so the opening alone is enough to draw the first picture. */
    fun fromKeptVideo(app: Context, url: String): Bitmap? {
        if (Kept.pictureFile(app, key(url)).length() > 0L) return Kept.picture(app, key(url))
        val local = !url.startsWith("http")
        val head = if (local) File(url.removePrefix("file://")).length() else FeedCache.head(app, url)
        // A few kilobytes of a download hold no picture yet. A whole file is a whole file, however small.
        if ((!local && head < 48 * 1024) || head < (failedAt[url] ?: 0L) * 2) return null
        return synchronized(reading) {
            // Somebody else may have made it while this one waited.
            if (Kept.pictureFile(app, key(url)).length() > 0L) Kept.picture(app, key(url))
            else (if (local) frame(url.removePrefix("file://")) else fromHead(app, url, head)).also { if (it == null) failedAt[url] = head else if (local) Kept.keepPicture(app, key(url), it) }
        }
    }

    private fun fromHead(app: Context, url: String, head: Long): Bitmap? {
        val part = File.createTempFile("still", ".mp4", app.cacheDir)
        return try {
            copyHead(app, url, minOf(head, 2L * 1024 * 1024), part)
            frame(part.path)?.also { Kept.keepPicture(app, key(url), it) }
        } catch (_: Exception) {
            null
        } finally {
            part.delete()
        }
    }

    @OptIn(UnstableApi::class)
    private fun copyHead(app: Context, url: String, bytes: Long, to: File) {
        val source = FeedCache.source(app).createDataSourceForDownloading()
        try {
            source.open(DataSpec.Builder().setUri(Uri.parse(url)).setLength(bytes).build())
            to.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                while (true) { val n = source.read(buffer, 0, buffer.size); if (n <= 0) break; out.write(buffer, 0, n) }
            }
        } finally { runCatching { source.close() } }
    }

    private fun frame(path: String): Bitmap? {
        val reader = MediaMetadataRetriever()
        return try {
            reader.setDataSource(path)
            (if (Build.VERSION.SDK_INT >= 27) reader.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 540, 960) else null)
                ?: reader.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { reader.release() }
        }
    }
}

/** The still for [url], at once when it is in memory. Looks again whenever [again] changes, such as when the video has loaded a little. */
@Composable
internal fun rememberStill(url: String?, coverMs: Int?, again: Any? = null): Bitmap? {
    val app = LocalContext.current.applicationContext
    val still by produceState(url?.let(Stills::ready), url, again) {
        if (url == null) { value = null; return@produceState }
        value = Stills.ready(url) ?: withContext(Dispatchers.IO) { Stills.load(app, url, coverMs) } ?: value
    }
    return still
}
