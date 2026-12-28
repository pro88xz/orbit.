package com.devbangs.orbit

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private val Quiet = OrbitBone.copy(alpha = 0.60f)
private val Hairline = OrbitBone.copy(alpha = 0.14f)
private val Fill = OrbitBone.copy(alpha = 0.08f)

internal val LiveTool.icon: ImageVector
    get() = when (this) {
        LiveTool.Screen -> Ph.ScreencastBold
        LiveTool.Score -> Ph.TrophyBold
        LiveTool.Questions -> Ph.QuestionBold
        LiveTool.Requests -> Ph.MusicNotesBold
        LiveTool.Song -> Ph.MusicNotesBold
        LiveTool.Progress -> Ph.HourglassBold
        LiveTool.Goal -> Ph.TargetBold
        LiveTool.Timer -> Ph.TimerBold
        LiveTool.Card -> Ph.TextTBold
        LiveTool.Poll -> Ph.ChartBarBold
    }

/** Bone button for everything in a live except going live, which is the only Signal one. */
@Composable
internal fun LiveButton(text: String, modifier: Modifier = Modifier, quiet: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(OrbitRadius.pill))
            .background(if (quiet) Fill else OrbitBone.copy(alpha = if (enabled) 1f else 0.3f))
            .noRippleClickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = OrbitSpace.md, vertical = OrbitSpace.sm),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text, fontSize = OrbitType.label, fontWeight = FontWeight.Bold, maxLines = 1,
            color = if (quiet) OrbitBone.copy(alpha = if (enabled) 1f else 0.4f) else OrbitVoid
        )
    }
}

@Composable
internal fun LiveField(value: String, hint: String, max: Int, modifier: Modifier = Modifier, number: Boolean = false, onValue: (String) -> Unit) {
    BasicTextField(
        value = value,
        onValueChange = { raw -> onValue((if (number) raw.filter(Char::isDigit) else raw).take(max)) },
        singleLine = true,
        cursorBrush = SolidColor(OrbitBone),
        textStyle = TextStyle(color = OrbitBone, fontSize = OrbitType.body),
        keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
        modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(OrbitRadius.input)).background(Fill).padding(horizontal = 14.dp, vertical = 13.dp),
        decorationBox = { inner -> if (value.isEmpty()) Text(hint, color = OrbitBone.copy(alpha = 0.4f), fontSize = OrbitType.body); inner() }
    )
}

/** The one sheet every live tool opens in. Back or a tap outside closes it. */
@Composable
internal fun LiveSheet(title: String, onClose: () -> Unit, onBack: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onBack ?: onClose)
    Box(Modifier.fillMaxSize().background(OrbitVoid.copy(alpha = 0.55f)).noRippleClickable(onClickLabel = "Close", onClick = onClose), contentAlignment = Alignment.BottomCenter) {
        Column(
            Modifier.imePadding().fillMaxWidth().heightIn(max = 520.dp)
                .clip(RoundedCornerShape(topStart = OrbitRadius.sheet, topEnd = OrbitRadius.sheet))
                .background(OrbitVoid)
                .noRippleClickable { }
                .navigationBarsPadding()
                .padding(OrbitSpace.gutter)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) {
                    Icon(Ph.ArrowLeftBold, "Back", tint = OrbitBone, modifier = Modifier.noRippleClickable(onClick = onBack).padding(end = OrbitSpace.sm).size(22.dp))
                }
                Text(title, color = OrbitBone, fontSize = OrbitType.section, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Icon(Ph.XBold, "Close", tint = OrbitBone, modifier = Modifier.noRippleClickable(onClick = onClose).padding(4.dp).size(20.dp))
            }
            Spacer(Modifier.height(OrbitSpace.md))
            Column(Modifier.verticalScroll(rememberScrollState()), content = content)
        }
    }
}

/** A question with two answers, for the few steps in a live that cannot be taken back. */
@Composable
internal fun LiveConfirm(title: String, body: String, yes: String, no: String, destructive: Boolean = false, onYes: () -> Unit, onNo: () -> Unit) {
    BackHandler(onBack = onNo)
    Box(Modifier.fillMaxSize().background(OrbitVoid.copy(alpha = 0.72f)).noRippleClickable { }, contentAlignment = Alignment.Center) {
        Column(
            Modifier.padding(OrbitSpace.xl).widthIn(max = 360.dp).clip(RoundedCornerShape(OrbitRadius.sheet)).background(OrbitVoid)
                .border(1.dp, Hairline, RoundedCornerShape(OrbitRadius.sheet)).padding(OrbitSpace.xl)
        ) {
            Text(title, color = OrbitBone, fontSize = OrbitType.section, fontWeight = FontWeight.Bold)
            Text(body, color = Quiet, fontSize = OrbitType.body, modifier = Modifier.padding(top = OrbitSpace.xs, bottom = OrbitSpace.lg))
            if (destructive) {
                Box(
                    Modifier.fillMaxWidth().height(OrbitSpace.touch).clip(RoundedCornerShape(OrbitRadius.pill)).background(OrbitClay)
                        .noRippleClickable(role = Role.Button, onClick = onYes),
                    contentAlignment = Alignment.Center
                ) { Text(yes, color = OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.Bold) }
            } else LiveButton(yes, Modifier.fillMaxWidth(), onClick = onYes)
            Spacer(Modifier.height(OrbitSpace.xs))
            LiveButton(no, Modifier.fillMaxWidth(), quiet = true, onClick = onNo)
        }
    }
}

// What everyone sees

@Composable
private fun rememberTimerLeft(timer: LiveTimer): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(timer) {
        now = System.currentTimeMillis()
        while (timer.pausedMs == null && timer.leftMs(now) > 0) {
            delay(250)
            now = System.currentTimeMillis()
        }
    }
    return timer.leftMs(now)
}

@Composable
private fun ShelfPill(icon: ImageVector, text: String, value: String? = null) {
    Row(
        Modifier.clip(RoundedCornerShape(OrbitRadius.pill)).background(OrbitVoid.copy(alpha = 0.55f)).padding(horizontal = OrbitSpace.sm, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(icon, null, tint = OrbitBone, modifier = Modifier.size(14.dp))
        if (text.isNotBlank()) {
            Text(text, color = OrbitBone, fontSize = OrbitType.label, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        }
        value?.let { Text(it, color = OrbitBone, fontSize = OrbitType.label, fontWeight = FontWeight.Bold, style = OrbitType.tabular, maxLines = 1) }
    }
}

/** A thin Signal bar, the same mark Orbit uses for progress everywhere else. */
@Composable
private fun ShelfBar(title: String, value: Int, target: Int) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(OrbitRadius.input)).background(OrbitVoid.copy(alpha = 0.55f)).padding(horizontal = OrbitSpace.sm, vertical = 9.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = OrbitBone, fontSize = OrbitType.label, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(
                if (value >= target) "Reached" else "${LiveLogic.compactCount(value)} / ${LiveLogic.compactCount(target)}",
                color = OrbitBone, fontSize = OrbitType.meta, style = OrbitType.tabular, modifier = Modifier.padding(start = OrbitSpace.xs)
            )
        }
        Spacer(Modifier.height(7.dp))
        Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(OrbitBone.copy(alpha = 0.18f))) {
            Box(Modifier.fillMaxWidth((value.toFloat() / target.coerceAtLeast(1)).coerceIn(0f, 1f)).height(4.dp).clip(CircleShape).background(OrbitSignal))
        }
    }
}

/** Whatever the host has switched on, in one quiet column under the top bar. */
@Composable
internal fun LiveToolShelf(state: LiveToolState, sparks: Int, viewers: Int, isHost: Boolean, onAnswered: () -> Unit, modifier: Modifier = Modifier) {
    if (!state.onStage) return
    Column(modifier.widthIn(max = 280.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        state.score?.let { ShelfPill(Ph.TrophyBold, "Won ${it.wins}", "Lost ${it.losses}") }
        state.timer?.let { ShelfPill(Ph.TimerBold, it.label, LiveToolLogic.timerLabel(rememberTimerLeft(it))) }
        state.song?.let { ShelfPill(Ph.MusicNotesBold, if (it.artist.isBlank()) it.title else "${it.title} · ${it.artist}") }
        state.goal?.let { ShelfBar(it.title.ifBlank { it.kind.label }, LiveToolLogic.goalValue(it, sparks, viewers), it.target) }
        state.progress?.let { ShelfBar(it.label.ifBlank { "Progress" }, it.done, it.total) }
        if (state.card.isNotBlank()) {
            Text(
                state.card, color = OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clip(RoundedCornerShape(OrbitRadius.input)).background(OrbitVoid.copy(alpha = 0.55f)).padding(horizontal = OrbitSpace.sm, vertical = 9.dp)
            )
        }
        state.answering?.let { ask ->
            Column(Modifier.clip(RoundedCornerShape(OrbitRadius.input)).background(OrbitBone).padding(OrbitSpace.sm)) {
                Text("@${ask.handle}", color = OrbitVoid.copy(alpha = 0.6f), fontSize = OrbitType.meta, fontWeight = FontWeight.SemiBold)
                Text(ask.text, color = OrbitVoid, fontSize = OrbitType.body, fontWeight = FontWeight.Bold)
                if (isHost) {
                    Text("Done", color = OrbitVoid, fontSize = OrbitType.label, fontWeight = FontWeight.Bold, modifier = Modifier.noRippleClickable(role = Role.Button, onClick = onAnswered).padding(top = OrbitSpace.xs, end = OrbitSpace.xl, bottom = OrbitSpace.xxs))
                }
            }
        }
    }
}

/** Viewers ask here and add their vote to what others asked. */
@Composable
internal fun LiveAskSheet(tool: LiveTool, state: LiveToolState, me: String?, voted: Set<String>, onSend: (String) -> Unit, onVote: (String) -> Unit, onClose: () -> Unit) {
    var text by remember { mutableStateOf("") }
    LiveSheet(tool.label, onClose) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
            LiveField(text, if (tool == LiveTool.Requests) "What would you like?" else "Ask a question", 140, Modifier.weight(1f)) { text = it }
            LiveButton("Send", enabled = text.isNotBlank()) { onSend(text); text = "" }
        }
        Spacer(Modifier.height(OrbitSpace.sm))
        if (state.asks.isEmpty()) Text("Nothing yet. Be the first.", color = Quiet, fontSize = OrbitType.body, modifier = Modifier.padding(vertical = OrbitSpace.sm))
        state.asks.forEach { ask ->
            val done = ask.id in voted || ask.userId == me
            AskRow(ask) {
                LiveButton(if (ask.votes > 0) "+${ask.votes}" else if (done) "0" else "+1", quiet = done, enabled = !done) { onVote(ask.id) }
            }
        }
    }
}

@Composable
private fun AskRow(ask: LiveAsk, end: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = OrbitSpace.xs), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
        Column(Modifier.weight(1f)) {
            Text("@${ask.handle}", color = Quiet, fontSize = OrbitType.meta, fontWeight = FontWeight.SemiBold)
            Text(ask.text, color = OrbitBone, fontSize = OrbitType.body)
        }
        end()
    }
}

// What the host uses

/** The host's toolbox for this type of live. Each row says what is on right now. */
@Composable
internal fun LiveToolsSheet(
    topic: String, state: LiveToolState, sparks: Int, viewers: Int, sharing: Boolean, pollOn: Boolean, held: Int,
    onSafety: () -> Unit, onAction: (LiveToolAction) -> Unit, onShare: () -> Unit, onPoll: () -> Unit, onStats: () -> Unit, onClean: () -> Unit, onClose: () -> Unit
) {
    var open by remember { mutableStateOf<LiveTool?>(null) }
    val tool = open
    if (tool != null) {
        LiveSheet(tool.label, onClose, onBack = { open = null }) {
            when (tool) {
                LiveTool.Card -> CardEditor(state, onAction)
                LiveTool.Goal -> GoalEditor(state, sparks, viewers, onAction)
                LiveTool.Timer -> TimerEditor(state, onAction)
                LiveTool.Score -> ScoreEditor(state, onAction)
                LiveTool.Song -> SongEditor(state, onAction)
                LiveTool.Progress -> ProgressEditor(state, onAction)
                LiveTool.Questions, LiveTool.Requests -> AsksEditor(tool, state, onAction)
                LiveTool.Screen, LiveTool.Poll -> Unit
            }
        }
        return
    }
    LiveSheet(if (topic == "General") "Live tools" else "$topic tools", onClose) {
        LiveSheetRow(
            Ph.ShieldBold, "Safety", when (held) { 0 -> "Comments, moderators and who did what"; 1 -> "1 comment waits for you"; else -> "$held comments wait for you" }, more = true
        ) { onSafety() }
        LiveToolLogic.toolsFor(topic).forEach { t ->
            val now = status(t, state, sharing, pollOn)
            Row(
                Modifier.fillMaxWidth().noRippleClickable(role = Role.Button) {
                    when (t) {
                        LiveTool.Screen -> { onShare(); onClose() }
                        LiveTool.Poll -> { onPoll(); onClose() }
                        else -> open = t
                    }
                }.padding(vertical = OrbitSpace.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(44.dp).clip(CircleShape).background(if (now != null) OrbitBone else Fill), contentAlignment = Alignment.Center) {
                    Icon(t.icon, null, tint = if (now != null) OrbitVoid else OrbitBone, modifier = Modifier.size(20.dp))
                }
                Column(Modifier.weight(1f).padding(horizontal = OrbitSpace.sm)) {
                    Text(if (t == LiveTool.Screen && sharing) "Stop sharing" else t.label, color = OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold)
                    Text(now ?: t.hint, color = Quiet, fontSize = OrbitType.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(Ph.CaretRightBold, null, tint = Quiet, modifier = Modifier.size(16.dp))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = OrbitSpace.sm), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
            LiveButton("Stats", Modifier.weight(1f), quiet = true) { onStats(); onClose() }
            LiveButton("Clean view", Modifier.weight(1f), quiet = true) { onClean(); onClose() }
        }
    }
}

/** What a tool is doing now, or null while it is off. */
private fun status(t: LiveTool, s: LiveToolState, sharing: Boolean, pollOn: Boolean): String? = when (t) {
    LiveTool.Screen -> if (sharing) "Viewers see your screen" else null
    LiveTool.Poll -> if (pollOn) "Running" else null
    LiveTool.Card -> s.card.ifBlank { null }
    LiveTool.Goal -> s.goal?.let { it.title.ifBlank { it.kind.label } }
    LiveTool.Timer -> s.timer?.let { if (it.pausedMs != null) "Paused" else "Running" }
    LiveTool.Score -> s.score?.let { "Won ${it.wins}, lost ${it.losses}" }
    LiveTool.Song -> s.song?.title
    LiveTool.Progress -> s.progress?.let { "${it.done} of ${it.total}" }
    LiveTool.Questions, LiveTool.Requests -> if (s.asksOpen) (if (s.asks.isEmpty()) "Open" else "${s.asks.size} waiting") else null
}

@Composable
private fun Buttons(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = OrbitSpace.sm), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs), verticalAlignment = Alignment.CenterVertically, content = content)
}

@Composable
private fun CardEditor(s: LiveToolState, act: (LiveToolAction) -> Unit) {
    var text by remember { mutableStateOf(s.card) }
    LiveField(text, "Where you are, what's next, a rule", 80) { text = it }
    Buttons {
        LiveButton("Show", Modifier.weight(1f), enabled = text.isNotBlank()) { act(LiveToolAction.Card(text)) }
        if (s.card.isNotBlank()) LiveButton("Take down", Modifier.weight(1f), quiet = true) { act(LiveToolAction.Card("")); text = "" }
    }
}

@Composable
private fun GoalEditor(s: LiveToolState, sparks: Int, viewers: Int, act: (LiveToolAction) -> Unit) {
    val goal = s.goal
    if (goal != null) {
        val value = LiveToolLogic.goalValue(goal, sparks, viewers)
        Text("$value of ${goal.target} · ${goal.kind.label}", color = OrbitBone, fontSize = OrbitType.body, style = OrbitType.tabular)
        Buttons {
            if (goal.kind == LiveGoalKind.Count) {
                Round(Ph.MinusBold, "One less") { act(LiveToolAction.GoalCount(-1)) }
                Round(Ph.PlusBold, "One more") { act(LiveToolAction.GoalCount(1)) }
            }
            LiveButton("Remove goal", Modifier.weight(1f), quiet = true) { act(LiveToolAction.Goal(null)) }
        }
        return
    }
    var title by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(LiveGoalKind.Sparks) }
    var target by remember { mutableStateOf("100") }
    LiveField(title, "What happens when you get there?", 40) { title = it }
    Buttons { LiveGoalKind.entries.forEach { k -> LiveButton(k.label, quiet = k != kind) { kind = k } } }
    Spacer(Modifier.height(OrbitSpace.sm))
    LiveField(target, "How many", 7, number = true) { target = it }
    Buttons {
        LiveButton("Set goal", Modifier.weight(1f), enabled = (target.toIntOrNull() ?: 0) > 0) {
            act(LiveToolAction.Goal(LiveGoal(title, kind, target.toIntOrNull() ?: 1, start = if (kind == LiveGoalKind.Sparks) sparks else 0)))
        }
    }
}

@Composable
private fun TimerEditor(s: LiveToolState, act: (LiveToolAction) -> Unit) {
    val timer = s.timer
    if (timer != null) {
        Text(LiveToolLogic.timerLabel(rememberTimerLeft(timer)), color = OrbitBone, fontSize = OrbitType.display, fontWeight = FontWeight.Bold, style = OrbitType.tabular)
        Buttons {
            LiveButton(if (timer.pausedMs != null) "Carry on" else "Pause", Modifier.weight(1f)) { act(LiveToolAction.ToggleTimer) }
            LiveButton("Remove", Modifier.weight(1f), quiet = true) { act(LiveToolAction.ClearTimer) }
        }
        return
    }
    var label by remember { mutableStateOf("") }
    var minutes by remember { mutableStateOf("5") }
    LiveField(label, "What for? Starting soon, last round", 30) { label = it }
    Buttons { listOf("1", "3", "5", "10", "15").forEach { m -> LiveButton(m, Modifier.weight(1f), quiet = m != minutes) { minutes = m } } }
    Spacer(Modifier.height(OrbitSpace.sm))
    LiveField(minutes, "Minutes", 3, number = true) { minutes = it }
    Buttons {
        LiveButton("Start", Modifier.weight(1f), enabled = (minutes.toIntOrNull() ?: 0) > 0) {
            act(LiveToolAction.StartTimer(label, (minutes.toLongOrNull() ?: 1L) * 60_000L))
        }
    }
}

@Composable
private fun ScoreEditor(s: LiveToolState, act: (LiveToolAction) -> Unit) {
    val score = s.score ?: LiveScore()
    Counter("Won", score.wins) { act(LiveToolAction.Score(score.copy(wins = score.wins + it))) }
    Counter("Lost", score.losses) { act(LiveToolAction.Score(score.copy(losses = score.losses + it))) }
    Buttons {
        LiveButton("Start over", Modifier.weight(1f), quiet = true) { act(LiveToolAction.Score(LiveScore())) }
        if (s.score != null) LiveButton("Hide", Modifier.weight(1f), quiet = true) { act(LiveToolAction.Score(null)) }
        else LiveButton("Show", Modifier.weight(1f)) { act(LiveToolAction.Score(score)) }
    }
}

@Composable
private fun SongEditor(s: LiveToolState, act: (LiveToolAction) -> Unit) {
    var title by remember { mutableStateOf(s.song?.title.orEmpty()) }
    var artist by remember { mutableStateOf(s.song?.artist.orEmpty()) }
    LiveField(title, "Song", 60) { title = it }
    Spacer(Modifier.height(OrbitSpace.xs))
    LiveField(artist, "Artist", 40) { artist = it }
    Buttons {
        LiveButton("Show", Modifier.weight(1f), enabled = title.isNotBlank()) { act(LiveToolAction.Song(LiveSong(title, artist))) }
        if (s.song != null) LiveButton("Take down", Modifier.weight(1f), quiet = true) { act(LiveToolAction.Song(null)); title = ""; artist = "" }
    }
}

@Composable
private fun ProgressEditor(s: LiveToolState, act: (LiveToolAction) -> Unit) {
    val now = s.progress
    if (now != null) {
        Counter(now.label.ifBlank { "Progress" }, now.done, "of ${now.total}") { act(LiveToolAction.Progress(now.copy(done = now.done + it))) }
        Buttons { LiveButton("Remove", Modifier.weight(1f), quiet = true) { act(LiveToolAction.Progress(null)) } }
        return
    }
    var label by remember { mutableStateOf("") }
    var total by remember { mutableStateOf("5") }
    LiveField(label, "What are you making?", 40) { label = it }
    Spacer(Modifier.height(OrbitSpace.xs))
    LiveField(total, "How many steps", 3, number = true) { total = it }
    Buttons {
        LiveButton("Show", Modifier.weight(1f), enabled = (total.toIntOrNull() ?: 0) > 0) { act(LiveToolAction.Progress(LiveProgress(label, 0, total.toIntOrNull() ?: 1))) }
    }
}

@Composable
private fun AsksEditor(tool: LiveTool, s: LiveToolState, act: (LiveToolAction) -> Unit) {
    val name = tool.label.lowercase()
    LiveButton(if (s.asksOpen) "Stop taking $name" else "Take $name", Modifier.fillMaxWidth(), quiet = s.asksOpen) { act(LiveToolAction.OpenAsks(!s.asksOpen)) }
    if (s.asks.isEmpty()) {
        Text(if (s.asksOpen) "What viewers send will show here." else "Viewers can't send any right now.", color = Quiet, fontSize = OrbitType.body, modifier = Modifier.padding(vertical = OrbitSpace.md))
    }
    s.asks.forEach { ask ->
        AskRow(ask) {
            if (ask.votes > 0) Text("+${ask.votes}", color = Quiet, fontSize = OrbitType.label, style = OrbitType.tabular)
            LiveButton("Show") { act(LiveToolAction.Answer(ask.id)) }
            Icon(Ph.TrashBold, "Remove", tint = Quiet, modifier = Modifier.noRippleClickable { act(LiveToolAction.RemoveAsk(ask.id)) }.padding(10.dp).size(18.dp))
        }
    }
}

@Composable
private fun Counter(label: String, value: Int, suffix: String = "", onStep: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = OrbitSpace.xs), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)) {
        Text(label, color = OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Round(Ph.MinusBold, "One less") { onStep(-1) }
        Text("$value $suffix".trim(), color = OrbitBone, fontSize = OrbitType.section, fontWeight = FontWeight.Bold, style = OrbitType.tabular)
        Round(Ph.PlusBold, "One more") { onStep(1) }
    }
}

@Composable
private fun Round(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(OrbitSpace.touch).clip(CircleShape).background(Fill).noRippleClickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = OrbitBone, modifier = Modifier.size(18.dp))
    }
}

/** Every live type at once. It used to be one pill that changed when tapped, so nobody found the others. */
@Composable
internal fun LiveTypePicker(selected: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    LiveChips(LIVE_TOPICS, selected, onSelect, modifier)
}

@Composable
internal fun LiveChips(options: List<String>, selected: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    androidx.compose.foundation.lazy.LazyRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
        items(options.size) { i ->
            val option = options[i]
            val on = option == selected
            Text(
                option, color = if (on) OrbitVoid else OrbitBone, fontSize = OrbitType.label, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(OrbitRadius.pill)).background(if (on) OrbitBone else Fill)
                    .border(1.dp, if (on) Color.Transparent else Hairline, RoundedCornerShape(OrbitRadius.pill))
                    .noRippleClickable(role = Role.Tab) { onSelect(option) }
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            )
        }
    }
}
