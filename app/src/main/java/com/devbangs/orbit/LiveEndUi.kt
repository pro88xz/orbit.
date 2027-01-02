package com.devbangs.orbit

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private val Quiet = OrbitBone.copy(alpha = 0.60f)

/** What the live came to, for its host. [story] is null until the server has told us, or when it couldn't. */
@Composable
internal fun LiveHostEnd(s: LiveSummary, story: LiveStory?, onNext: () -> Unit, onDone: () -> Unit) = EndPage("Nice work", onDone) {
    LiveLogic.endedBecause(s.endReason, host = true)?.let { Text(it, color = OrbitBone, fontSize = OrbitType.body, modifier = Modifier.padding(bottom = OrbitSpace.xs)) }
    Text("You were live for ${formatLiveDuration(s.durationMs)}.", color = Quiet, fontSize = OrbitType.label, modifier = Modifier.padding(bottom = OrbitSpace.sm))
    val unknown = "\u2013"
    BigNumbers(
        listOf(
            LiveLogic.compactCount(s.peakViewers) to "Most at once", (story?.answered?.size?.toString() ?: unknown) to "Questions answered",
            (story?.followers?.toString() ?: unknown) to "New followers", LiveLogic.compactCount(s.reactions) to "Sparks"
        )
    )
    story?.left?.let { left ->
        EndHeading("For next time")
        Text(
            when (left) { 0 -> "You cleared every question."; 1 -> "1 question was left. It would make a good next live."; else -> "$left questions were left. They would make a good next live." },
            color = Quiet, fontSize = OrbitType.label
        )
    }
    LiveButton("Schedule the next one", Modifier.fillMaxWidth().padding(top = OrbitSpace.md), quiet = true, onClick = onNext)
    Answered(story, "What you answered")
}

@Composable
internal fun LiveViewerEnd(
    stream: LiveStream, reason: String?, story: LiveStory?, following: Boolean, others: List<LiveStream>, onOther: (LiveStream) -> Unit, onFollow: () -> Unit, onDone: () -> Unit
) = EndPage("That's the end", onDone) {
    LiveLogic.endedBecause(reason, host = false)?.let { Text(it, color = Quiet, fontSize = OrbitType.label, modifier = Modifier.padding(bottom = OrbitSpace.sm)) }
    LivePersonLine(stream.hostHandle, stream.title.ifBlank { null }, if (following) "Following" else "Follow", quiet = following, onAction = onFollow)
    Answered(story, "What was answered")
    if (others.isNotEmpty()) {
        EndHeading("Live now")
        others.take(4).chunked(2).forEach { two ->
            Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                two.forEach { s -> Box(Modifier.weight(1f)) { LivePicture(s, large = false) { onOther(s) } } }
                if (two.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Answered(story: LiveStory?, title: String) {
    val list = story?.answered.orEmpty()
    if (list.isEmpty()) return
    EndHeading(title)
    list.forEach { a ->
        Box(Modifier.fillMaxWidth().height(1.dp).background(OrbitBone.copy(alpha = 0.14f)))
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(vertical = OrbitSpace.xs), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(a.text, color = OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold)
                Text(if (a.mine) "You asked this" else "Asked by ${a.handle.ifBlank { "someone watching" }}", color = Quiet, fontSize = OrbitType.label)
            }
            Text(LiveToolLogic.timerLabel(a.atMs), color = Quiet, fontSize = OrbitType.label, style = OrbitType.tabular)
        }
    }
}

@Composable
private fun EndHeading(text: String) = Text(text, color = OrbitBone, fontSize = OrbitType.section, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = OrbitSpace.lg, bottom = OrbitSpace.xs))

@Composable
private fun EndPage(title: String, onDone: () -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().background(OrbitVoid).noRippleClickable { }.statusBarsPadding().navigationBarsPadding()) {
        Text(title, color = OrbitBone, fontSize = OrbitType.display, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 18.dp, vertical = OrbitSpace.md))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) { content() }
        LiveButton("Done", Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = OrbitSpace.md), onClick = onDone)
    }
}
