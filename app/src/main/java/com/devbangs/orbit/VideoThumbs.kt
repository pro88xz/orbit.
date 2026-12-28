package com.devbangs.orbit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.ContentMetadata
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Disk + memory frames for profile grids. Repeat opens read `cacheDir/thumbs/<sha256>.jpg`. */
internal object VideoThumbs {
    /** The picture for a video at [coverMs], or from its opening when no cover was chosen. */
    fun load(context: Context, url: String, coverMs: Int? = null): Bitmap? {
        if (url.isBlank()) return null
        val key = key(url, coverMs)
        readDisk(context, key)?.let { return it }
        val frame = extract(context, url, coverMs) ?: return null
        writeDisk(context, key, frame)
        return frame
    }

    /** The picture if this phone already has it. Never asks the network. */
    fun kept(context: Context, url: String, coverMs: Int?): Bitmap? = readDisk(context, key(url, coverMs)) ?: coverMs?.let { readDisk(context, url) }

    /** A video with another cover is another picture. */
    fun key(url: String, coverMs: Int?): String = if (coverMs == null) url else "$url#cover=$coverMs"

    private fun diskFile(context: Context, key: String): File {
        val dir = File(context.cacheDir, "thumbs").apply { mkdirs() }
        return File(dir, sha256(key) + ".jpg")
    }

    /** A grid only shows what is on the phone when there is no connection, so trying to fetch would just make it wait. */
    private fun reachable(url: String) = !url.startsWith("http") || !Net.offline

    private fun readDisk(context: Context, key: String): Bitmap? {
        val file = diskFile(context, key)
        if (!file.isFile || file.length() <= 0L) return null
        return BitmapFactory.decodeFile(file.absolutePath)
    }

    private fun writeDisk(context: Context, key: String, frame: Bitmap) {
        val file = diskFile(context, key)
        runCatching {
            file.outputStream().use { out -> frame.compress(Bitmap.CompressFormat.JPEG, 82, out) }
        }
    }

    private fun extract(context: Context, url: String, coverMs: Int?): Bitmap? {
        // A file already on the phone is read where it is. It belongs to someone, so nothing here may delete it.
        if (!url.startsWith("http")) return frameFromRetriever(coverMs) { it.setDataSource(url.removePrefix("file://")) }
        fromFeedCache(context, url, coverMs)?.let { return it }
        // Its opening is often here from the feed. That beats fetching for a picture, and it is all there is offline.
        if (coverMs == null || !reachable(url)) Stills.fromKeptVideo(context, url)?.let { return it }
        if (!reachable(url)) return null
        frameFromRetriever(coverMs) { it.setDataSource(url, HashMap(MediaAccess.headers(context, url))) }?.let { return it }
        val local = downloadTemp(context, url) ?: return null
        return try {
            frameFromRetriever(coverMs) { it.setDataSource(local.absolutePath) }
        } finally {
            local.delete()
        }
    }

    @OptIn(UnstableApi::class)
    private fun fromFeedCache(context: Context, url: String, coverMs: Int?): Bitmap? {
        val cache = FeedCache.get(context)
        // Only when all of it is here. Reading a half-kept video through the cache would fetch the rest of it for one picture.
        val length = ContentMetadata.getContentLength(cache.getContentMetadata(url))
        if (length <= 0 || !cache.isCached(url, 0, length)) return null
        val dest = File(context.cacheDir, "thumbs/${sha256(url)}.src")
        val factory = CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(MediaAccess.source(context))
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        val source = factory.createDataSource()
        return try {
            source.open(DataSpec(Uri.parse(url)))
            dest.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = source.read(buf, 0, buf.size)
                    if (n == C.RESULT_END_OF_INPUT) break
                    out.write(buf, 0, n)
                }
            }
            if (dest.length() <= 0L) null
            else frameFromRetriever(coverMs) { it.setDataSource(dest.absolutePath) }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { source.close() }
            dest.delete()
        }
    }

    private fun downloadTemp(context: Context, url: String): File? {
        val dest = File(context.cacheDir, "thumbs/${sha256(url)}.dl")
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 12_000
            readTimeout = 20_000
            setRequestProperty("User-Agent", "Orbit")
            MediaAccess.headers(context, url).forEach { (k, v) -> setRequestProperty(k, v) }
        }
        return try {
            if (conn.responseCode !in 200..299) {
                dest.delete()
                null
            } else {
                conn.inputStream.use { input -> dest.outputStream().use { input.copyTo(it) } }
                dest.takeIf { it.length() > 0L }
            }
        } catch (_: Exception) {
            dest.delete()
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun frameFromRetriever(coverMs: Int?, bind: (MediaMetadataRetriever) -> Unit): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            bind(retriever)
            // Somebody picked this exact moment, so the nearest easy frame won't do.
            coverMs?.let { scaledFrame(retriever, it * 1000L, MediaMetadataRetriever.OPTION_CLOSEST) }
                ?: scaledFrame(retriever, 500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(-1)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun scaledFrame(retriever: MediaMetadataRetriever, timeUs: Long, exactly: Int): Bitmap? {
        if (Build.VERSION.SDK_INT >= 27) {
            retriever.getScaledFrameAtTime(
                timeUs,
                exactly,
                360,
                480
            )?.let { return it }
        }
        val full = retriever.getFrameAtTime(timeUs, exactly) ?: return null
        val w = minOf(full.width, 360).coerceAtLeast(1)
        val h = (full.height * w / full.width.toFloat()).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(full, w, h, true).also { if (it !== full) full.recycle() }
    }

    internal fun sha256(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
        return digest.joinToString("") { b -> "%02x".format(b) }
    }
}
