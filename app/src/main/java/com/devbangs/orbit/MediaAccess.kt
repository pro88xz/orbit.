package com.devbangs.orbit

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource

/**
 * Videos that are not for everyone live in a folder that only opens with the viewer's own sign-in. This adds
 * that sign-in to a request, and only to requests for that folder on Orbit's own server.
 */
internal object MediaAccess {
    const val PUBLIC_BUCKET = "videos"
    const val PRIVATE_BUCKET = "private_videos"
    private val privatePrefix = "${BuildConfig.SUPABASE_URL}/storage/v1/object/authenticated/$PRIVATE_BUCKET/"

    /** Checked against the full address, so the sign-in can never be sent to a look-alike one. */
    fun isPrivate(url: String?): Boolean = url != null && url.startsWith(privatePrefix)

    /** May refresh the session over the network. Never call it on the main thread. */
    fun headers(context: Context, url: String?): Map<String, String> {
        if (!isPrivate(url)) return emptyMap()
        val token = Session.ensure(context)?.token ?: return emptyMap()
        return mapOf("apikey" to BuildConfig.SUPABASE_KEY, "Authorization" to "Bearer $token")
    }

    /** What every player and thumbnail reads through. The headers are added as each request leaves, so they are always fresh. */
    @OptIn(UnstableApi::class)
    fun source(context: Context): DataSource.Factory {
        val app = context.applicationContext
        // Real downloads are the only honest measure of a bad connection, so each one is timed.
        val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true).setConnectTimeoutMs(12_000).setReadTimeoutMs(15_000)
        val signed = ResolvingDataSource.Factory({ TimedSource(http.createDataSource()) }) { spec ->
            val extra = headers(app, spec.uri.toString())
            if (extra.isEmpty()) spec else spec.withAdditionalHeaders(extra)
        }
        return DefaultDataSource.Factory(app, signed)
    }

    /** What to share for a video, or null when the link would not open for anyone else. */
    fun shareable(url: String?): String? = url?.takeIf { !isPrivate(it) && Uri.parse(it).scheme?.startsWith("http") == true }
}

/**
 * Times the reads themselves. A player with a full buffer stops reading for a while, and counting that as slow would
 * make a good connection look like a bad one.
 */
@OptIn(UnstableApi::class)
private class TimedSource(private val inner: DataSource) : DataSource by inner {
    private var bytes = 0L
    private var nanos = 0L

    // Kotlin doesn't pass Java's default methods on by itself.
    override fun getResponseHeaders(): Map<String, List<String>> = inner.responseHeaders

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val from = System.nanoTime()
        val n = inner.read(buffer, offset, length)
        nanos += System.nanoTime() - from
        if (n > 0) bytes += n
        // Told as it goes. A long video on a slow link would otherwise say so only when it is over.
        if (bytes >= 256 * 1024 || (nanos > 4_000_000_000L && bytes >= 32 * 1024)) tell()
        return n
    }

    override fun close() { tell(); inner.close() }

    private fun tell() { Net.measured(bytes, nanos / 1_000_000); bytes = 0L; nanos = 0L }
}
