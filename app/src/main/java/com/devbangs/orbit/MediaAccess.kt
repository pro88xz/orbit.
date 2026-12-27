package com.devbangs.orbit

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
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
        val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
        val signed = ResolvingDataSource.Factory(http) { spec ->
            val extra = headers(app, spec.uri.toString())
            if (extra.isEmpty()) spec else spec.withAdditionalHeaders(extra)
        }
        return DefaultDataSource.Factory(app, signed)
    }

    /** What to share for a video, or null when the link would not open for anyone else. */
    fun shareable(url: String?): String? = url?.takeIf { !isPrivate(it) && Uri.parse(it).scheme?.startsWith("http") == true }
}
