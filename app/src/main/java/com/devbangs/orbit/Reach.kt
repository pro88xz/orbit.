package com.devbangs.orbit

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONObject

/** How one of somebody's own videos did, as `video_report` tells it. Only totals. */
internal data class VideoReport(
    val state: String, val step: Int = 1, val why: String = "", val viewers: Int = 0, val next: Int? = null,
    val talked: Int = 0, val shared: Int = 0, val saved: Int = 0, val liked: Int = 0,
    /** How much of it people watched, in percent. Null below five people, so nobody's own watching can be read. */
    val watched: Int? = null
) {
    /** One sentence for where it stands, and one for the reason. */
    fun headline(): String = when (state) {
        "closed" -> "This video isn't public"
        "wide" -> "It can reach anyone on Orbit"
        "growing" -> "It's travelling further"
        "slowed" -> "It has slowed down"
        else -> "It's finding its first viewers"
    }

    fun reason(): String = when {
        state == "closed" -> "Only public videos from an open account travel."
        why == "left" -> "Most people swiped on early. The first two seconds matter most."
        why == "unwanted" -> "Several people said they're not interested."
        why == "quiet" -> "People watched, but few commented or shared. A question in the caption can help."
        why == "talk" -> "People are talking about it."
        why == "share" -> "People are sending it to others."
        why == "watch" -> "People keep watching it."
        why == "save" -> "People are saving it."
        why == "like" -> "People like it."
        else -> "Every video goes to a small group first. What they do decides what happens next."
    }

    /** What has to happen before the next step. Null when there is no next one, or this group has already answered. */
    fun ahead(): String? = next?.takeIf { state == "start" || state == "growing" }?.let { group ->
        val left = (group - viewers).coerceAtLeast(1)
        "$left more ${if (left == 1) "person" else "people"} until it can go further"
    }

    companion object {
        const val STEPS = 5
        fun from(o: JSONObject) = VideoReport(
            o.optString("state"), o.optInt("step", 1), if (o.isNull("why")) "" else o.optString("why"), o.optInt("viewers"), if (o.isNull("next")) null else o.optInt("next"),
            o.optInt("talked"), o.optInt("shared"), o.optInt("saved"), o.optInt("liked"), if (o.isNull("watched")) null else o.optInt("watched")
        )
    }
}

/** Opens from the menu of somebody's own video. */
@Composable
internal fun ReachSheet(post: FeedPost, onClose: () -> Unit) {
    val context = LocalContext.current
    var report by remember(post.id) { mutableStateOf<VideoReport?>(null) }
    var failed by remember(post.id) { mutableStateOf(false) }
    var tries by remember { mutableIntStateOf(0) }
    LaunchedEffect(post.id, tries) {
        failed = false
        report = SupabaseApi.videoReport(context, post.id.orEmpty())
        failed = report == null
    }
    LiveSheet("How it's doing", onClose) { ReachBody(report, failed) { tries++ } }
}

@Composable
internal fun ReachBody(report: VideoReport?, failed: Boolean, onRetry: () -> Unit) {
    val quiet = OrbitBone.copy(alpha = OrbitAlpha.muted)
    if (report == null) {
        if (failed) ErrorState("Couldn't load this", "Check your connection and try again.", ink = OrbitBone, mute = quiet, onRetry = onRetry)
        else Box(Modifier.fillMaxWidth().padding(vertical = OrbitSpace.xl), contentAlignment = Alignment.Center) { OrbitLoader() }
        return
    }
    Text(report.headline(), color = OrbitBone, style = OrbitText.name)
    Text(report.reason(), color = quiet, style = OrbitText.body, modifier = Modifier.padding(top = OrbitSpace.xxs))
    if (report.state == "closed") return
    // One part for each group it can reach. Signal, because it is progress.
    Row(Modifier.fillMaxWidth().padding(top = OrbitSpace.md), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xxs)) {
        repeat(VideoReport.STEPS) { i ->
            val on = i < report.step
            Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(OrbitRadius.pill)).background(if (!on) OrbitBone.copy(alpha = OrbitAlpha.line) else if (report.state == "slowed") quiet else OrbitSignal))
        }
    }
    report.ahead()?.let { Text(it, color = quiet, style = OrbitText.label, modifier = Modifier.padding(top = OrbitSpace.xs)) }
    Spacer(Modifier.height(OrbitSpace.md))
    Line("People who found it", SupabaseApi.compact(report.viewers))
    Line("Commented", SupabaseApi.compact(report.talked))
    Line("Shared", SupabaseApi.compact(report.shared))
    Line("Watched on average", report.watched?.let { "$it%" } ?: "Too few people yet")
    Line("Saved", SupabaseApi.compact(report.saved))
    Line("Liked", SupabaseApi.compact(report.liked))
    Text(
        "In the order they count. Only signed-in people, each of them once. You and people from Promote aren't counted.",
        color = quiet, style = OrbitText.label, modifier = Modifier.padding(top = OrbitSpace.sm)
    )
}

@Composable
private fun Line(what: String, value: String) = Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(what, color = OrbitBone, style = OrbitText.body, modifier = Modifier.weight(1f))
    Text(value, color = OrbitBone, style = OrbitText.body.merge(OrbitType.tabular).copy(fontWeight = FontWeight.SemiBold))
}

/** What comes after the last new video: the ones seen longest ago, so Discover has no end. */
internal object FeedRound {
    /** How many videos lie between seeing one and seeing it again, when there are enough. */
    private const val APART = 10
    private const val FEWEST = 4

    /**
     * Moves videos seen longest ago to the end, those people answered to most first. The ones just watched stay where
     * they are, so swiping back still works. Null when there is nothing to come round yet. A promoted video is shown once.
     */
    fun next(posts: List<FeedPost>, at: String?, most: Int = 20): List<FeedPost>? {
        val here = posts.indexOfFirst { it.key == at }
        if (posts.size < FEWEST || here < 0) return null
        val apart = minOf(APART, posts.size / 2)
        val old = posts.take((here - apart).coerceAtLeast(0)).take(most)
        if (old.isEmpty()) return null
        val back = old.filter { it.launchId == null }.sortedByDescending { it.commentCount() * 4 + it.shareCount * 3 + it.saveCount * 2.5 + it.likeCount * 0.5 }
        return posts.drop(old.size) + back.map { it.copy(reason = "again") }
    }

    private fun FeedPost.commentCount() = comments.toIntOrNull() ?: 0
}
