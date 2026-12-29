package com.devbangs.orbit

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Quiet = OrbitBone.copy(alpha = 0.60f)

@Composable
private fun Part(text: String) = Text(text, color = OrbitBone, fontSize = OrbitType.section, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = OrbitSpace.lg, bottom = OrbitSpace.xs))

/** The four quiet buttons, right above the box to write in. */
@Composable
internal fun LiveNudgeRow(pressed: Set<LiveNudge>, onPress: (LiveNudge) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = OrbitSpace.sm).semantics { contentDescription = "Tell the host quietly" },
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) { LiveNudge.entries.forEach { n -> Pill(n.label, n in pressed, 0.55f) { onPress(n) } } }
}

/** One of several to choose. Chosen is Void on Bone, as everywhere in Orbit. */
@Composable
private fun Pill(text: String, on: Boolean, back: Float = 0f, onClick: () -> Unit) {
    val shape = RoundedCornerShape(OrbitRadius.pill)
    Box(
        Modifier.heightIn(min = 48.dp).clip(shape).background(if (on) OrbitBone else OrbitVoid.copy(alpha = back)).then(if (on) Modifier else Modifier.border(1.dp, OrbitBone.copy(alpha = 0.14f), shape))
            .noRippleClickable(role = Role.Button, onClick = onClick).semantics { selected = on }.padding(horizontal = 15.dp),
        contentAlignment = Alignment.Center
    ) { Text(text, color = if (on) OrbitVoid else OrbitBone, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
}

/** What people watching need, in one line for the host. Only ever a number. */
@Composable
internal fun LiveToldBar(nudges: Map<LiveNudge, Int>, onHeard: (LiveNudge) -> Unit, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val what = LiveWatchLogic.first(nudges) ?: return
    LiveCard(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).heightIn(min = 48.dp).noRippleClickable(role = Role.Button, onClickLabel = "See all", onClick = onOpen), contentAlignment = Alignment.CenterStart) {
                Text(LiveWatchLogic.told(what, nudges.getValue(what)), color = OrbitBone, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, style = OrbitType.tabular)
            }
            LiveButton("OK") { onHeard(what) }
        }
    }
}

/** All four next to each other, for the host. */
@Composable
internal fun LiveToldSheet(nudges: Map<LiveNudge, Int>, onHeard: (LiveNudge) -> Unit, onClose: () -> Unit) = LiveSheet("From people watching", onClose) {
    Text("Totals from the last two minutes. Orbit doesn't tell you who, and with one or two it doesn't say how many.", color = Quiet, fontSize = OrbitType.label, modifier = Modifier.padding(bottom = OrbitSpace.sm))
    val most = maxOf(nudges.values.maxOrNull() ?: 0, 10)
    LiveNudge.entries.forEach { n ->
        val count = nudges[n]
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)) {
            Text(n.label, color = OrbitBone, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(112.dp))
            Box(Modifier.weight(1f).height(12.dp).clip(RoundedCornerShape(4.dp)).background(OrbitBone.copy(alpha = 0.08f))) {
                if (count != null) Box(Modifier.fillMaxHeight().fillMaxWidth(maxOf(count, 1) / most.toFloat()).background(OrbitBone))
            }
            Text(if (count == null) "" else if (count == 0) "1\u20132" else "$count", color = OrbitBone, fontSize = 14.sp, style = OrbitType.tabular, textAlign = TextAlign.End, modifier = Modifier.width(32.dp))
        }
    }
    LiveWatchLogic.first(nudges)?.takeIf { it != LiveNudge.Loving }?.let { n ->
        Spacer(Modifier.height(OrbitSpace.sm))
        LiveButton("I heard: ${n.label.lowercase()}", Modifier.fillMaxWidth()) { onHeard(n) }
    }
    if (nudges.isEmpty()) Text("Nobody needs anything right now.", color = Quiet, fontSize = OrbitType.label, modifier = Modifier.padding(top = OrbitSpace.sm))
}

/** Everything about how this phone shows a live. Each choice counts at once. */
@Composable
internal fun LiveViewSheet(
    mode: LiveWatchMode, choices: LiveChoices, sound: Boolean, canFloat: Boolean, metered: Boolean,
    onMode: (LiveWatchMode) -> Unit, onFloat: () -> Unit, onChoose: (LiveChoices) -> Unit, onSound: (Boolean) -> Unit, onClose: () -> Unit
) = LiveSheet("Watch your way", onClose) {
    Part("Picture")
    val ways = buildList {
        add(Way("Full", "Everything", mode == LiveWatchMode.Full) { onMode(LiveWatchMode.Full) })
        add(Way("Clean", "Only the video", mode == LiveWatchMode.Clean) { onMode(LiveWatchMode.Clean) })
        if (canFloat) add(Way("Small window", "Over other apps", false, onFloat))
        add(Way("Listen", "Sound only", mode == LiveWatchMode.Listen) { onMode(LiveWatchMode.Listen) })
    }
    ways.chunked(2).forEach { two ->
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            two.forEach { w ->
                Column(
                    Modifier.weight(1f).heightIn(min = 58.dp).clip(RoundedCornerShape(OrbitRadius.input)).background(if (w.on) OrbitBone else OrbitBone.copy(alpha = 0.1f))
                        .noRippleClickable(role = Role.Button, onClick = w.go).semantics { selected = w.on }.padding(horizontal = OrbitSpace.xs, vertical = 9.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
                ) {
                    Text(w.name, color = if (w.on) OrbitVoid else OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.Bold)
                    Text(w.hint, color = if (w.on) OrbitVoid else OrbitBone, fontSize = OrbitType.meta)
                }
            }
            if (two.size == 1) Spacer(Modifier.weight(1f))
        }
    }
    if (mode != LiveWatchMode.Listen) LiveToggle("Sound", "Off keeps the picture", sound, onSound)
    if (canFloat) LiveToggle("Small window when I leave Orbit", "Otherwise the live goes quiet until you're back", choices.leaveSmall) { onChoose(choices.copy(leaveSmall = it)) }
    Part("Data")
    val now = if (mode == LiveWatchMode.Listen) LiveData.SoundOnly else choices.data
    LiveData.entries.forEach { d ->
        val hint = when (d) {
            LiveData.Auto -> "Best picture for your signal, up to ${LiveWatchLogic.perHour(LiveWatchLogic.cap(d, metered, false))} an hour" + if (metered) " on mobile data" else ""
            LiveData.Light -> "A smaller picture, about ${LiveWatchLogic.perHour(LiveWatchLogic.cap(d, metered, false))} an hour"
            LiveData.SoundOnly -> "No picture, about ${LiveWatchLogic.soundPerHour()} an hour"
        }
        // Out of Listen, a choice with a picture brings the picture back, also when it is the one from before.
        Column(Modifier.noRippleClickable(role = Role.RadioButton) { onChoose(choices.copy(data = d)); if (mode == LiveWatchMode.Listen && d != LiveData.SoundOnly) onMode(LiveWatchMode.Full) }.semantics { selected = d == now }) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(OrbitBone.copy(alpha = 0.14f)))
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(vertical = OrbitSpace.xs), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(d.label, color = OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold)
                    Text(hint, color = Quiet, fontSize = OrbitType.label)
                }
                if (d == now) Icon(Ph.CheckBold, null, tint = OrbitBone, modifier = Modifier.size(21.dp))
            }
        }
    }
    Part("Comments from")
    Choices(LiveFrom.entries.map { it.label }, choices.from.ordinal) { onChoose(choices.copy(from = LiveFrom.entries[it])) }
    Part("Size of comments")
    Choices(LiveTextSize.entries.map { it.label }, choices.size.ordinal) { onChoose(choices.copy(size = LiveTextSize.entries[it])) }
}

private class Way(val name: String, val hint: String, val on: Boolean, val go: () -> Unit)

@Composable
private fun Choices(names: List<String>, at: Int, onPick: (Int) -> Unit) =
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) { names.forEachIndexed { i, n -> Pill(n, i == at) { onPick(i) } } }

/** A live without its picture. */
@Composable
internal fun LiveListenPage(host: String, speaking: Boolean, room: androidx.compose.ui.unit.Dp, onPicture: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = 30.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (room > 320.dp) LivePhoto(host, 92.dp)
        if (room > 130.dp) LiveSoundMark(speaking)
        if (room > 320.dp) Text(host, color = OrbitBone, fontSize = OrbitType.name, fontWeight = FontWeight.Bold)
        if (room > 190.dp) Text("Sound only. You can lock your phone and keep listening.", color = Quiet, fontSize = 14.sp, textAlign = TextAlign.Center)
        LiveButton("Show the picture", onClick = onPicture)
    }
}

/** Moves while somebody talks and rests while nobody does. */
@Composable
private fun LiveSoundMark(speaking: Boolean) {
    val still = rememberReducedMotion() || !speaking
    val beat = if (still) null else rememberInfiniteTransition(label = "sound").animateFloat(0.25f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "beat")
    Row(Modifier.height(44.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf(22, 38, 16, 44, 28, 36, 14, 30).forEachIndexed { i, high ->
            Box(Modifier.width(5.dp).height(high.dp).graphicsLayer { val b = beat?.value ?: 0.3f; scaleY = if (i % 2 == 0) b else 1.25f - b }.clip(RoundedCornerShape(5.dp)).background(OrbitBone))
        }
    }
}

/** Leaving while a question of theirs is still waiting. */
@Composable
internal fun LiveBeforeYouGo(question: String, canFloat: Boolean, onFloat: () -> Unit, onLeave: () -> Unit, onClose: () -> Unit) = LiveSheet("Before you go", onClose) {
    Text("Your question, \u201c$question\u201d, hasn't been answered yet.", color = Quiet, fontSize = OrbitType.label, modifier = Modifier.padding(bottom = OrbitSpace.sm))
    if (canFloat) { LiveButton("Keep it in a small window", Modifier.fillMaxWidth(), onClick = onFloat); Spacer(Modifier.height(10.dp)) }
    LiveButton("Leave", Modifier.fillMaxWidth(), quiet = canFloat, onClick = onLeave)
}
