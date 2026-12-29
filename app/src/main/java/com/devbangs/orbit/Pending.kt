package com.devbangs.orbit

/**
 * Likes and saves made without a connection. The phone remembers what the server last said, so when it answers again
 * the difference is what this person did in the meantime, and none of it is lost.
 */
internal object Pending {
    /** What the list should be now. With no memory of the server's last answer, its word is final. */
    fun merge(here: Set<String>, lastKnown: Set<String>?, server: Set<String>): Set<String> =
        if (lastKnown == null) server else server + (here - lastKnown) - (lastKnown - here)
}

/** The feed keeps its place when new videos arrive. */
internal object FeedOrder {
    private fun FeedPost.same(o: FeedPost) = if (id != null && o.id != null) id == o.id else key == o.key

    /**
     * What has been watched stays exactly as it was, up to the video on screen, and everything new follows it.
     * With nothing on screen yet the new list is used as it is.
     *
     * A video is known by its id and not by its address, which changes when somebody makes it private. One that is not
     * in the new list is not gone: Discover sends some videos and not all of them. See [SupabaseApi.stillThere].
     */
    fun merge(shown: List<FeedPost>, fresh: List<FeedPost>, onScreen: String?): List<FeedPost> {
        val at = if (onScreen == null) -1 else shown.indexOfFirst { it.key == onScreen }
        if (at < 0) return fresh
        // The reason stays the one it was shown with, and a promoted one stays marked.
        val seen = shown.take(at + 1).map { old -> fresh.firstOrNull { it.same(old) }?.cameLike(old) ?: old }
        return seen + fresh.filter { new -> seen.none { it.same(new) } }
    }

    /** Without a connection, the videos that are all here come first. The rest keep their order behind them. */
    fun playableFirst(posts: List<FeedPost>, here: (String) -> Boolean): List<FeedPost> =
        posts.partition { p -> p.videoUrl?.let(here) == true }.let { (now, later) -> now + later }
}
