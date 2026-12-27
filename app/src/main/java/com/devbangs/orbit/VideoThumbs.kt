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
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Disk + memory frames for profile grids. Repeat opens read `cacheDir/thumbs/<sha256>.jpg`. */
internal object VideoThumbs {
    fun load(context: Context, url: String): Bitmap? {
        if (url.isBlank()) return null
        readDisk(context, url)?.let { return it }
        val frame = extract(context, url) ?: return null
        writeDisk(context, url, frame)
        return frame
    }

    fun diskFile(context: Context, url: String): File {
        val dir = File(context.cacheDir, "thumbs").apply { mkdirs() }
        return File(dir, sha256(url) + ".jpg")
    }

    private fun readDisk(context: Context, url: String): Bitmap? {
        val file = diskFile(context, url)
        if (!file.isFile || file.length() <= 0L) return null
        return BitmapFactory.decodeFile(file.absolutePath)
    }

    private fun writeDisk(context: Context, url: String, frame: Bitmap) {
        val file = diskFile(context, url)
        runCatching {
            file.outputStream().use { out -> frame.compress(Bitmap.CompressFormat.JPEG, 82, out) }
        }
    }

    private fun extract(context: Context, url: String): Bitmap? {
        fromFeedCache(context, url)?.let { return it }
        frameFromRetriever { it.setDataSource(url, hashMapOf()) }?.let { return it }
        val local = downloadTemp(context, url) ?: return null
        return try {
            frameFromRetriever { it.setDataSource(local.absolutePath) }
        } finally {
            local.delete()
        }
    }

    @OptIn(UnstableApi::class)
    private fun fromFeedCache(context: Context, url: String): Bitmap? {
        val cache = FeedCache.get(context)
        if (!cache.isCached(url, 0, 64 * 1024)) return null
        val dest = File(context.cacheDir, "thumbs/${sha256(url)}.src")
        val factory = CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(
                DefaultDataSource.Factory(context, DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true))
            )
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
            else frameFromRetriever { it.setDataSource(dest.absolutePath) }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { source.close() }
            dest.delete()
        }
    }

    private fun downloadTemp(context: Context, url: String): File? {
        if (!url.startsWith("http")) {
            val local = File(url.removePrefix("file://"))
            return local.takeIf { it.isFile }
        }
        val dest = File(context.cacheDir, "thumbs/${sha256(url)}.dl")
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 12_000
            readTimeout = 20_000
            setRequestProperty("User-Agent", "Orbit")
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

    private fun frameFromRetriever(bind: (MediaMetadataRetriever) -> Unit): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            bind(retriever)
            scaledFrame(retriever, 500_000L)
                ?: retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(-1)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun scaledFrame(retriever: MediaMetadataRetriever, timeUs: Long): Bitmap? {
        if (Build.VERSION.SDK_INT >= 27) {
            retriever.getScaledFrameAtTime(
                timeUs,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                360,
                480
            )?.let { return it }
        }
        val full = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return null
        val w = minOf(full.width, 360).coerceAtLeast(1)
        val h = (full.height * w / full.width.toFloat()).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(full, w, h, true).also { if (it !== full) full.recycle() }
    }

    internal fun sha256(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
        return digest.joinToString("") { b -> "%02x".format(b) }
    }
}
