package com.devbangs.orbit

import android.graphics.Bitmap
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** A cut is a bar, a move is a dot. The same everywhere. */
private fun DrawScope.mark(x: Float, y: Float, cut: Boolean, ink: Color, big: Float = 1f) {
    if (cut) { val w = 5.dp.toPx() * big; val h = 16.dp.toPx() * big; drawRoundRect(ink, Offset(x - w / 2, y - h / 2), Size(w, h), CornerRadius(w / 2)) } else drawCircle(ink, 4.5.dp.toPx() * big, Offset(x, y))
}

/** What Sync video does, told once, before the first time. */
@Composable
internal fun SyncTell(onSync: () -> Unit, onClose: () -> Unit) {
    val c = OrbitTheme.colors
    Box(Modifier.fillMaxSize().background(OrbitVoid.copy(alpha = OrbitAlpha.panel)).keepsTouches(onClose), contentAlignment = Alignment.BottomCenter) {
        Column(
            Modifier.column(OrbitFrame.sheetMax).clip(RoundedCornerShape(topStart = OrbitRadius.sheet, topEnd = OrbitRadius.sheet)).background(c.panel).keepsTouches {}
                .verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.lg)
        ) {
            SyncDemo(Modifier.fillMaxWidth().height(132.dp))
            Text("Make them one", color = c.ink, style = OrbitText.title, modifier = Modifier.padding(top = OrbitSpace.md))
            Text("Sync video watches your clip and listens to your part of the song. Then it moves your cuts and your moves onto the beat.", color = c.muted, style = OrbitText.body, modifier = Modifier.padding(top = OrbitSpace.xs, bottom = OrbitSpace.sm))
            for ((icon, words) in listOf(
                Ph.ScissorsBold to "Your cuts and moves are found by watching the picture", Ph.MusicNotesBold to "The beat is found by listening, whatever the tempo",
                Ph.CheckBold to "All of it happens on this phone, and you can go back to the original"
            )) Row(Modifier.padding(vertical = OrbitSpace.xs), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)) {
                Icon(icon, null, tint = c.ink, modifier = Modifier.size(OrbitIcon.button)); Text(words, color = c.ink, style = OrbitText.body, modifier = Modifier.weight(1f))
            }
            OrbitButton("Sync video", Modifier.fillMaxWidth().padding(top = OrbitSpace.md), ButtonRole.Signal, ButtonSize.Large, onClick = onSync)
            OrbitButton("Not now", Modifier.fillMaxWidth().padding(top = OrbitSpace.xs), ButtonRole.Plain, onClick = onClose)
        }
    }
}

/** Seven moments drift apart from seven beats, and are pulled onto them. */
@Composable
private fun SyncDemo(modifier: Modifier) {
    val c = OrbitTheme.colors
    val still = rememberReducedMotion()
    val clock = if (still) null else rememberInfiniteTransition(label = "sync").animateFloat(0f, 5f, infiniteRepeatable(tween(5_000, easing = LinearEasing), RepeatMode.Restart), label = "clock")
    val apart = remember { floatArrayOf(0.10f, -0.17f, 0.20f, -0.12f, 0.16f, -0.20f, 0.08f) }
    Canvas(modifier.clip(RoundedCornerShape(OrbitRadius.input)).background(c.ink.copy(alpha = OrbitAlpha.wash)).semantics { contentDescription = "Moments of a video moving onto the beats of a song" }) {
        val t = clock?.value ?: 3f; val u = ((t - 1.2f) / 0.9f).coerceIn(0f, 1f); val k = 1 - (1 - u) * (1 - u) * (1 - u)
        val side = 28.dp.toPx(); val gap = (size.width - 2 * side) / (apart.size - 1); val top = 34.dp.toPx(); val low = size.height - 38.dp.toPx()
        val now = if (still || u < 1f) -1 else ((t - 2.1f) / 0.4f).toInt()
        for (i in apart.indices) {
            val beat = side + i * gap; val x = beat + apart[i] * gap * 1.7f * (1 - k); val w = 4.dp.toPx()
            drawRoundRect(c.ink.copy(alpha = OrbitAlpha.off), Offset(beat - w / 2, low), Size(w, 24.dp.toPx()), CornerRadius(w / 2))
            drawLine(c.ink.copy(alpha = OrbitAlpha.line + (OrbitAlpha.soft - OrbitAlpha.line) * k), Offset(x, top + 14.dp.toPx()), Offset(beat, low - 4.dp.toPx()), 1.5.dp.toPx())
            mark(x, top, i == 3, if (i == now) OrbitSignal else c.ink, if (i == now) 1.8f else 1.5f)
        }
    }
}

/** The sync while it happens. Everything drawn is what was really found, at the moment it is found. */
@Composable
internal fun SyncWork(news: SyncNews, frames: List<Bitmap>, onStop: () -> Unit) {
    val c = OrbitTheme.colors
    val cuts = news.moments.count { it.cut }; val moves = news.moments.size - cuts
    val pull by animateFloatAsState(if (news.bend != null) 1f else 0f, tween(if (rememberReducedMotion()) 0 else 900, easing = OrbitMotion.easeOut), label = "pull")
    fun some(n: Int, one: String) = if (n == 1) "1 $one" else "$n ${one}s"
    Column(
        Modifier.fillMaxSize().background(c.bg).keepsTouches {}.statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = OrbitSpace.gutter),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
    ) {
        Canvas(Modifier.column().height(196.dp).semantics { contentDescription = "What was found in your video, and the beats of the song" }) {
            val n = frames.size.coerceAtLeast(1); val gap = 4.dp.toPx(); val w = (size.width - (n - 1) * gap) / n; val h = 76.dp.toPx(); val r = CornerRadius(6.dp.toPx())
            for (i in 0 until n) {
                val seen = news.step > 0 || (i + 0.5f) / n < news.share; val x = i * (w + gap)
                drawRoundRect(c.ink.copy(alpha = OrbitAlpha.fill), Offset(x, 0f), Size(w, h), r)
                frames.getOrNull(i)?.let { b ->
                    // As much of the still as fills its place, from the middle.
                    val fit = minOf(b.width / w, b.height / h); val sw = (w * fit).roundToInt().coerceIn(1, b.width); val sh = (h * fit).roundToInt().coerceIn(1, b.height)
                    clipPath(androidx.compose.ui.graphics.Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(x, 0f, x + w, h, r)) }) {
                        drawImage(b.asImageBitmap(), IntOffset((b.width - sw) / 2, (b.height - sh) / 2), IntSize(sw, sh), IntOffset(x.roundToInt(), 0), IntSize(w.roundToInt(), h.roundToInt()), alpha = if (seen) 1f else 0.25f)
                    }
                }
            }
            if (news.lengthMs <= 0) return@Canvas
            val top = h + 24.dp.toPx(); val low = size.height - 24.dp.toPx(); fun at(ms: Float) = size.width * (ms / news.lengthMs)
            val start = AddedSounds.LEAD_MS + (((news.bend?.songFromMs ?: AddedSounds.LEAD_MS) - AddedSounds.LEAD_MS) * pull)
            for (b in news.beats) { val x = at(b - start); if (x in 0f..size.width) drawRoundRect(c.ink.copy(alpha = OrbitAlpha.off), Offset(x - 1.dp.toPx(), low - 10.dp.toPx()), Size(2.dp.toPx(), 20.dp.toPx()), CornerRadius(1.dp.toPx())) }
            for (m in news.moments) {
                val was = (m.t * 1000).toFloat(); val x = at(was + ((news.bend?.shownAt(was.toLong())?.toFloat() ?: was) - was) * pull)
                if (pull > 0f) drawLine(c.ink.copy(alpha = OrbitAlpha.off * pull), Offset(x, top + 11.dp.toPx()), Offset(x, low - 14.dp.toPx()), 1.dp.toPx())
                mark(x, top, m.cut, c.ink)
            }
            if (news.step == 0) drawRect(OrbitSignal, Offset(size.width * news.share - 1.dp.toPx(), 0f), Size(2.dp.toPx(), h + 36.dp.toPx()))
        }
        Column(Modifier.column().padding(top = OrbitSpace.xl).semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(OrbitSpace.sm)) {
            val lines = listOf(
                if (news.moments.isEmpty()) "Watching your video ${(news.share * 100).roundToInt()}%" else listOfNotNull(some(cuts, "cut").takeIf { cuts > 0 }, some(moves, "move").takeIf { moves > 0 }).joinToString(" and ") + " found",
                if (news.bpm > 0) "${news.bpm.roundToInt()} beats a minute" else "Listening to the song", if (news.bend != null) "Moved onto the beat" else "Matching them"
            )
            val done = listOf(news.moments.isNotEmpty(), news.bpm > 0, news.bend != null)
            lines.forEachIndexed { i, words ->
                val now = !done[i] && i == done.indexOf(false)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)) {
                    Box(Modifier.size(OrbitIcon.bar), contentAlignment = Alignment.Center) { if (done[i]) Icon(Ph.CheckBold, null, tint = c.ink, modifier = Modifier.size(OrbitIcon.button)) else if (now) OrbitBrokenRing(diameter = OrbitIcon.button, color = c.ink) }
                    Text(words, color = if (done[i] || now) c.ink else c.muted, style = OrbitText.name)
                }
            }
        }
        Spacer(Modifier.height(OrbitSpace.xl))
        OrbitButton("Stop", Modifier.column(OrbitFrame.buttonMax), onClick = onStop)
    }
}

/** What the sync did: the video's moments above, the beats below, and a line where they meet. */
@Composable
internal fun SyncResult(synced: Synced, at: () -> Long, onMode: (SyncMode) -> Unit) {
    val c = OrbitTheme.colors
    val bend = synced.bend; val run = bend ?: remember(synced) { SyncMatch.untouched(AddedSounds.LEAD_MS, synced.lengthAsFilmed()) }
    val on = remember(synced) { synced.together(bend) }; val hit = on.count { it }; val was = remember(synced.moments, synced.beats) { synced.together(null).count { it } }
    Canvas(Modifier.fillMaxWidth().padding(top = OrbitSpace.xs).height(52.dp).semantics { contentDescription = "$hit of ${on.size} moments are on the beat" }) {
        val top = 11.dp.toPx(); val low = size.height - 9.dp.toPx(); val side = 6.dp.toPx(); fun x(shown: Long) = side + (size.width - 2 * side) * shown / run.lengthMs
        // Beats too close together to tell apart would only be a grey bar.
        val step = generateSequence(1) { it * 2 }.first { it * (size.width - 2 * side) * 60_000 / (synced.bpm.coerceAtLeast(40.0) * run.lengthMs) >= 4.dp.toPx() }
        synced.beats.forEachIndexed { i, b -> val t = b - run.songFromMs; if (i % step == 0 && t in 0..run.lengthMs) drawRect(c.ink.copy(alpha = OrbitAlpha.off), Offset(x(t) - 1.dp.toPx(), low - 6.dp.toPx()), Size(2.dp.toPx(), 12.dp.toPx())) }
        synced.moments.forEachIndexed { i, m ->
            val p = x(run.shownAt(m)); val ink = if (on[i]) c.ink else c.ink.copy(alpha = OrbitAlpha.off)
            if (on[i]) drawLine(ink, Offset(p, top + 9.dp.toPx()), Offset(p, low - 8.dp.toPx()), 1.5.dp.toPx()); mark(p, top, synced.cuts[i], ink, 0.9f)
        }
        drawRect(OrbitSignal, Offset(x(run.shownAt(at()).coerceIn(0L, run.lengthMs)) - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height))
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs, Alignment.CenterHorizontally)) { SyncMode.entries.forEach { m -> OrbitChip(m.label, m == synced.mode) { onMode(m) } } }
    Text(
        if (bend == null) "As you filmed it. $was of ${on.size} happen to be on the beat." else "$hit of ${on.size} on the beat, $was before. Speed changes up to ${(bend.most * 100).roundToInt()}%.",
        color = c.muted, style = OrbitText.meta.merge(OrbitType.tabular), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
    )
}
