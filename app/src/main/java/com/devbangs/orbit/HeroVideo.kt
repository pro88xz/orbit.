package com.devbangs.orbit

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The feed videos best fit to front the app: upright and at least 720 wide when any are,
 * then by what people did with them, then by sharpness.
 */
internal fun rankHeroVideos(posts: List<FeedPost>): List<FeedPost> {
    val playable = posts.filter { !it.videoUrl.isNullOrBlank() && it.status == "published" }
    val sharp = playable.filter { it.height >= it.width && it.width >= 720 }
    return sharp.ifEmpty { playable }.sortedWith(
        compareByDescending<FeedPost> { it.likeCount * 5L + it.viewCount }
            .thenByDescending { it.width.toLong() * it.height }
    )
}

/** Feed cache in front of the network, so a warmed clip starts from the phone. */
@OptIn(UnstableApi::class)
internal fun heroSourceFactory(context: Context): CacheDataSource.Factory =
    CacheDataSource.Factory()
        .setCache(FeedCache.get(context))
        .setUpstreamDataSourceFactory(
            DefaultDataSource.Factory(context, DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true))
        )
        .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

/** Saves the opening of the clip and its first frame for next time. */
@OptIn(UnstableApi::class)
private fun warm(context: Context, url: String) {
    runCatching {
        CacheWriter(heroSourceFactory(context).createDataSource(), DataSpec(Uri.parse(url), 0, 4L * 1024 * 1024), null, null).cache()
    }
    runCatching { VideoThumbs.load(context, url) }
}

/**
 * Last launch's pick is returned straight away, without waiting for the feed. Once the feed
 * arrives the best clip is chosen again and fetched for next time.
 */
@Composable
internal fun rememberHeroVideo(posts: List<FeedPost>): String? {
    val context = LocalContext.current.applicationContext
    val prefs = remember { context.getSharedPreferences("orbit", Context.MODE_PRIVATE) }
    var shown by remember { mutableStateOf(prefs.getString("hero_url", null)) }
    LaunchedEffect(posts) {
        val best = rankHeroVideos(posts).firstOrNull()?.videoUrl ?: return@LaunchedEffect
        // Keep what is already on screen, unless that video is no longer in the feed.
        if (shown == null || posts.none { it.videoUrl == shown }) shown = best
        prefs.edit().putString("hero_url", best).apply()
        withContext(Dispatchers.IO) { warm(context, best) }
    }
    return shown
}
