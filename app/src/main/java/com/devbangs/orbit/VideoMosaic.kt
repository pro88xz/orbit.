package com.devbangs.orbit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Videos in blocks, so a page has a rhythm instead of being a sheet of stamps. A block opens with one lead video, four
 * times the size, with small ones stacked beside it. Two plain rows follow, and the next block leads from the other side.
 */
internal object VideoMosaic {
    sealed interface Part
    /** [videos] starts with the lead. */
    data class Block(val videos: List<FeedPost>, val leadFirst: Boolean) : Part
    data class Plain(val videos: List<FeedPost>) : Part

    /** How many a block holds in [columns]: the lead takes two by two and the rest of those two rows is filled. */
    fun blockSize(columns: Int) = 1 + (columns - 2) * 2

    fun parts(videos: List<FeedPost>, columns: Int): List<Part> {
        val out = ArrayList<Part>()
        var left = videos
        var leadFirst = true
        while (left.size >= blockSize(columns)) {
            out += Block(left.take(blockSize(columns)), leadFirst)
            left = left.drop(blockSize(columns))
            leadFirst = !leadFirst
            val plain = left.take(columns * 2)
            if (plain.isNotEmpty()) out += Plain(plain)
            left = left.drop(plain.size)
        }
        if (left.isNotEmpty()) out += Plain(left)
        return out
    }

    fun rows(count: Int, columns: Int): Int = parts(List(count) { FeedPost("", "", "", "", "", "") }, columns).sumOf {
        when (it) { is Block -> 2; is Plain -> (it.videos.size + columns - 1) / columns }
    }
}

/** Puts [videos] in a grid of [columns]. [tile] draws one, with the space it was given and whether it leads. */
internal fun LazyGridScope.videoMosaic(videos: List<FeedPost>, columns: Int, tile: @Composable (post: FeedPost, modifier: Modifier, lead: Boolean) -> Unit) {
    VideoMosaic.parts(videos, columns).forEach { part ->
        when (part) {
            is VideoMosaic.Plain -> items(part.videos, key = { it.key }, contentType = { "video" }) { tile(it, Modifier.aspectRatio(OrbitFrame.tile), false) }
            is VideoMosaic.Block -> item(key = "block-${part.videos.first().key}", span = { GridItemSpan(maxLineSpan) }, contentType = "block") {
                val gap = Arrangement.spacedBy(OrbitFrame.gridGap)
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = gap) {
                    val lead: @Composable () -> Unit = { tile(part.videos.first(), Modifier.weight(2f).fillMaxHeight(), true) }
                    if (part.leadFirst) lead()
                    // Two high each. Their own shape sets the height of the block and the lead fills it.
                    part.videos.drop(1).chunked(2).forEach { pair ->
                        Column(Modifier.weight(1f), verticalArrangement = gap) { pair.forEach { tile(it, Modifier.fillMaxWidth().aspectRatio(OrbitFrame.tile), false) } }
                    }
                    if (!part.leadFirst) lead()
                }
            }
        }
    }
}
