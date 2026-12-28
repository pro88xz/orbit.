package com.devbangs.orbit

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private val Quiet = OrbitBone.copy(alpha = 0.60f)
private val Fill = OrbitBone.copy(alpha = 0.08f)

/** One thing to do, in the same shape as a tool in the host's toolbox. Clay is for what puts someone out. */
@Composable
internal fun LiveSheetRow(icon: ImageVector, text: String, hint: String? = null, danger: Boolean = false, more: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().noRippleClickable(role = Role.Button, onClick = onClick).padding(vertical = OrbitSpace.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(Fill), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = if (danger) OrbitClay else OrbitBone, modifier = Modifier.size(OrbitSpace.lg))
        }
        Column(Modifier.weight(1f).padding(horizontal = OrbitSpace.sm)) {
            Text(text, color = if (danger) OrbitClay else OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold)
            if (hint != null) Text(hint, color = Quiet, fontSize = OrbitType.label)
        }
        if (more) Icon(Ph.CaretRightBold, null, tint = Quiet, modifier = Modifier.size(OrbitSpace.md))
    }
}

@Composable
private fun Heading(text: String) = Text(text, color = Quiet, fontSize = OrbitType.label, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = OrbitSpace.md, bottom = OrbitSpace.xxs))

/** Someone in a list, with the one thing that can be done about them. */
@Composable
private fun PersonLine(handle: String, detail: String?, action: String, onAction: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = OrbitSpace.xxs), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
        Column(Modifier.weight(1f)) {
            Text("@$handle", color = OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(detail, color = Quiet, fontSize = OrbitType.label, style = OrbitType.tabular)
        }
        LiveButton(action, quiet = true, onClick = onAction)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Choices(options: List<Pair<T, String>>, chosen: T, onPick: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs), verticalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
        options.forEach { (value, label) -> LiveButton(label, quiet = value != chosen) { onPick(value) } }
    }
}

/** What can be done about a comment and whoever wrote it. Everyone gets the first and last parts, the host and moderators the middle. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LivePersonSheet(
    message: LiveMessage, mine: Boolean, power: LivePower, canAct: Boolean, isMod: Boolean, mutedUntil: Long?, now: Long,
    onPin: () -> Unit, onTakeDown: () -> Unit, onMute: (Int?) -> Unit, onUnmute: () -> Unit, onRemove: () -> Unit, onModerator: (Boolean) -> Unit,
    onProfile: () -> Unit, onReport: () -> Unit, onBlock: () -> Unit, onClose: () -> Unit
) {
    fun then(what: () -> Unit) = { onClose(); what() }
    LiveSheet("@${message.authorHandle}", onClose) {
        Text(
            message.body, color = OrbitBone, fontSize = OrbitType.body, maxLines = 4, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(OrbitRadius.input)).background(Fill).padding(OrbitSpace.sm)
        )
        Spacer(Modifier.height(OrbitSpace.xs))
        if (power == LivePower.Host && !message.held) LiveSheetRow(Ph.PushPinBold, "Pin for everyone", onClick = then(onPin))
        if (mine) LiveSheetRow(Ph.TrashBold, "Delete comment", danger = true, onClick = then(onTakeDown))
        if (canAct) {
            LiveSheetRow(Ph.TrashBold, "Take down comment", onClick = then(onTakeDown))
            Heading(if (mutedUntil == null) "Stop them commenting" else "They can't comment now")
            if (mutedUntil != null) {
                LiveButton(if (mutedUntil == LiveSafetyLogic.WHOLE_LIVE) "Allow comments again" else "Allow comments again · ${LiveSafetyLogic.clock(mutedUntil - now)}", quiet = true, onClick = then(onUnmute))
            } else FlowRow(horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs), verticalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
                LiveSafetyLogic.MUTES.forEach { (minutes, label) -> LiveButton(label, quiet = true, onClick = then { onMute(minutes) }) }
            }
            Spacer(Modifier.height(OrbitSpace.xs))
            LiveSheetRow(Ph.UserMinusBold, "Remove from this live", "They can't come back unless you let them", danger = true, onClick = then(onRemove))
        }
        if (power == LivePower.Host && !mine) {
            LiveSheetRow(
                Ph.ShieldCheckBold, if (isMod) "Take off the moderators" else "Make moderator",
                if (isMod) null else "They can mute, remove and check comments, in all your lives", onClick = then { onModerator(!isMod) }
            )
        }
        if (!mine) {
            if (power != LivePower.Host) LiveSheetRow(Ph.UserBold, "Open profile", "You leave this live", onClick = then(onProfile))
            LiveSheetRow(Ph.FlagBold, "Report comment", "A person at Orbit looks at every report", onClick = then(onReport))
            LiveSheetRow(Ph.ProhibitBold, "Block @${message.authorHandle}", danger = true, onClick = then(onBlock))
        }
    }
}

/** What someone watching can do about the live itself. */
@Composable
internal fun LiveAboutSheet(host: String, onProfile: () -> Unit, onClean: (() -> Unit)?, onReport: () -> Unit, onBlock: () -> Unit, onClose: () -> Unit) {
    LiveSheet("@$host", onClose) {
        if (onClean != null) LiveSheetRow(Ph.EyeSlashBold, "Clean view", "Only the picture") { onClose(); onClean() }
        LiveSheetRow(Ph.UserBold, "Open profile", "You leave this live") { onClose(); onProfile() }
        LiveSheetRow(Ph.FlagBold, "Report this live", "A person at Orbit looks at every report") { onClose(); onReport() }
        LiveSheetRow(Ph.ProhibitBold, "Block @$host", "You leave this live", danger = true) { onClose(); onBlock() }
    }
}

private enum class SafetyPage { Main, Words, Mods, Log }

/** The host's and moderators' panel: what waits for a yes, how people can comment, and who did what. */
@Composable
internal fun LiveSafetySheet(
    power: LivePower, stream: LiveStream, desk: LiveDesk, now: Long, act: LiveSafetyActions,
    rules: LiveRulesState?, onClose: () -> Unit
) {
    var page by remember { mutableStateOf(SafetyPage.Main) }
    val back = { page = SafetyPage.Main }
    when (page) {
        SafetyPage.Words -> LiveSheet("Blocked words", onClose, back) { rules?.let { WordsEditor(it) } }
        SafetyPage.Mods -> LiveSheet("Moderators", onClose, back) { rules?.let { ModsEditor(it) } }
        SafetyPage.Log -> LiveSheet("Who did what", onClose, back) { LiveLog(desk.log, now) }
        SafetyPage.Main -> LiveSheet("Safety", onClose) {
            LiveSafetyMain(
                power, stream.hostHandle, stream.commentsOn, stream.slowModeSeconds, desk, now,
                onLet = act::letThrough, onTurnDown = act::turnDown, onComments = act::comments, onSlow = act::slow, onUnmute = act::unmute, onLetBack = act::letBack,
                onWords = { page = SafetyPage.Words }, onMods = { page = SafetyPage.Mods }, onLog = { page = SafetyPage.Log }, onStop = { onClose(); act.stopHelping() }
            )
        }
    }
}

@Composable
internal fun LiveSafetyMain(
    power: LivePower, host: String, commentsOn: Boolean, slow: Int, desk: LiveDesk, now: Long,
    onLet: (String) -> Unit, onTurnDown: (String) -> Unit, onComments: (Boolean) -> Unit, onSlow: (Int) -> Unit, onUnmute: (LivePerson) -> Unit, onLetBack: (LivePerson) -> Unit,
    onWords: () -> Unit, onMods: () -> Unit, onLog: () -> Unit, onStop: () -> Unit
) = Column {
    if (desk.held.isNotEmpty()) {
        Text(if (desk.heldCount == 1) "1 comment waits for you" else "${desk.heldCount} comments wait for you", color = OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.Bold)
        desk.held.forEach { h ->
            Column(Modifier.fillMaxWidth().padding(top = OrbitSpace.xs).clip(RoundedCornerShape(OrbitRadius.input)).background(Fill).padding(OrbitSpace.sm)) {
                Text(if (h.word.isBlank()) "@${h.handle}" else "@${h.handle} · held for \u201C${h.word}\u201D", color = Quiet, fontSize = OrbitType.label, fontWeight = FontWeight.SemiBold)
                Text(h.body, color = OrbitBone, fontSize = OrbitType.body)
                Row(Modifier.padding(top = OrbitSpace.xs), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
                    LiveButton("Let through", Modifier.weight(1f)) { onLet(h.id) }
                    LiveButton("Turn down", Modifier.weight(1f), quiet = true) { onTurnDown(h.id) }
                }
            }
        }
    }
    Heading("Comments")
    Choices(listOf(true to "Everyone", false to "Off"), commentsOn, onComments)
    Heading("Slow mode")
    Choices((LIVE_SLOW_MODES + slow).distinct().sorted().map { it to if (it == 0) "Off" else "$it seconds" }, slow, onSlow)
    if (desk.muted.any { it.until > now }) {
        Heading("Can't comment")
        desk.muted.filter { it.until > now }.forEach { m ->
            PersonLine(m.handle, if (m.until == LiveSafetyLogic.WHOLE_LIVE) "For the rest of the live" else "${LiveSafetyLogic.clock(m.until - now)} left", "Allow") { onUnmute(LivePerson(m.userId, m.handle)) }
        }
    }
    if (desk.removed.isNotEmpty()) {
        Heading("Removed")
        desk.removed.forEach { p -> PersonLine(p.handle, null, "Let back in") { onLetBack(p) } }
    }
    Spacer(Modifier.height(OrbitSpace.sm))
    if (power == LivePower.Host) {
        LiveSheetRow(Ph.ShieldCheckBold, "Moderators", if (desk.mods.isEmpty()) "People who help you keep it kind" else desk.mods.joinToString(" ") { "@${it.handle}" }.take(60), more = true, onClick = onMods)
        LiveSheetRow(Ph.TextTBold, "Blocked words", "Comments with these wait for you", more = true, onClick = onWords)
    }
    LiveSheetRow(Ph.ClockCounterClockwiseBold, "Who did what", desk.log.firstOrNull()?.let(LiveSafetyLogic::deed) ?: "Nothing yet", more = true, onClick = onLog)
    if (power == LivePower.Mod) {
        Spacer(Modifier.height(OrbitSpace.sm))
        LiveButton("Stop moderating for @$host", Modifier.fillMaxWidth(), quiet = true, onClick = onStop)
    }
}

@Composable
internal fun LiveLog(log: List<LiveDeed>, now: Long) = Column {
    if (log.isEmpty()) Text("Nothing yet. When you or a moderator steps in, it's written down here.", color = Quiet, fontSize = OrbitType.body)
    log.forEach { d ->
        Row(Modifier.fillMaxWidth().padding(vertical = OrbitSpace.xs), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)) {
            Text(LiveSafetyLogic.deed(d), color = OrbitBone, fontSize = OrbitType.body, modifier = Modifier.weight(1f))
            Text(InboxLogic.threadTime(d.at, now), color = Quiet, fontSize = OrbitType.meta, maxLines = 1)
        }
    }
}

// What a host sets up once

/** The host's words and moderators, as the server has them. Null until they have been read, so nothing is changed blind. */
internal class LiveRulesState(private val context: android.content.Context, private val scope: kotlinx.coroutines.CoroutineScope) {
    var rules by mutableStateOf<LiveRules?>(null)
        private set
    var failed by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set

    private fun run(call: suspend () -> Answer<LiveRules>, then: () -> Unit = {}) {
        if (busy) return
        busy = true
        scope.launch {
            val answer = call()
            busy = false
            if (answer.got != null) { rules = answer.got; failed = false; then() }
            else if (rules == null) failed = true
            else Notice.show(answer.refusal ?: "Something went wrong. Try again.")
        }
    }

    fun load() = run({ LiveSafetyApi.rules(context) })
    fun word(word: String, on: Boolean, then: () -> Unit = {}) = run({ LiveSafetyApi.word(context, word, on) }, then)
    fun mod(handle: String, on: Boolean, then: () -> Unit = {}) = run({ LiveSafetyApi.mod(context, handle, on) }, then)
}

@Composable
internal fun rememberLiveRules(): LiveRulesState {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    return remember { LiveRulesState(context, scope) }
}

@Composable
private fun WhenLoaded(state: LiveRulesState, content: @Composable (LiveRules) -> Unit) {
    LaunchedEffect(state) { state.load() }
    val rules = state.rules
    when {
        rules != null -> content(rules)
        state.failed -> Column {
            Text("Couldn't load this. Check your connection and try again.", color = Quiet, fontSize = OrbitType.body)
            Spacer(Modifier.height(OrbitSpace.sm))
            LiveButton("Try again") { state.load() }
        }
        else -> Box(Modifier.fillMaxWidth().padding(OrbitSpace.xl), contentAlignment = Alignment.Center) { OrbitLoader() }
    }
}

@Composable
private fun WordsEditor(state: LiveRulesState) = WhenLoaded(state) { WordsList(it.words, state.busy, onAdd = { w, done -> state.word(w, true, done) }, onDrop = { state.word(it, false) }) }

@Composable
private fun ModsEditor(state: LiveRulesState) = WhenLoaded(state) { ModsList(it.mods, state.busy, onAdd = { h, done -> state.mod(h, true, done) }, onDrop = { state.mod(it, false) }) }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WordsList(words: List<String>, busy: Boolean, onAdd: (String, () -> Unit) -> Unit, onDrop: (String) -> Unit) = Column {
    var text by remember { mutableStateOf("") }
    Text(
        "Comments with one of these wait until you or a moderator lets them through. Viewers never see your list. Capitals, accents and spellings like 1d1ot are caught too.",
        color = Quiet, fontSize = OrbitType.label
    )
    Spacer(Modifier.height(OrbitSpace.sm))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
        LiveField(text, "Word, phrase or emoji", 40, Modifier.weight(1f)) { text = it }
        LiveButton("Add", enabled = text.isNotBlank() && !busy) { onAdd(text) { text = "" } }
    }
    Spacer(Modifier.height(OrbitSpace.sm))
    if (words.isEmpty()) Text("No blocked words yet.", color = Quiet, fontSize = OrbitType.body)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs), verticalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
        words.forEach { w ->
            Row(
                Modifier.heightIn(min = OrbitSpace.touch).clip(RoundedCornerShape(OrbitRadius.pill)).background(Fill)
                    .noRippleClickable(enabled = !busy, role = Role.Button, onClickLabel = "Take off the list") { onDrop(w) }.padding(horizontal = OrbitSpace.md),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)
            ) {
                Text(w, color = OrbitBone, fontSize = OrbitType.body, modifier = Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Ph.XBold, null, tint = Quiet, modifier = Modifier.size(OrbitSpace.sm))
            }
        }
    }
    if (words.size > LiveSafetyLogic.MAX_WORDS - 20) Text("${words.size} of ${LiveSafetyLogic.MAX_WORDS}", color = Quiet, fontSize = OrbitType.meta, modifier = Modifier.padding(top = OrbitSpace.xs))
}

@Composable
internal fun ModsList(mods: List<LivePerson>, busy: Boolean, onAdd: (String, () -> Unit) -> Unit, onDrop: (String) -> Unit) = Column {
    var text by remember { mutableStateOf("") }
    Text(
        "Moderators can check held comments, stop people commenting and remove them, in all your lives. They can't end your live. Everything they do is written down for you.",
        color = Quiet, fontSize = OrbitType.label
    )
    Spacer(Modifier.height(OrbitSpace.sm))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
        LiveField(text, "Username", 41, Modifier.weight(1f)) { text = it.trim() }
        LiveButton("Add", enabled = text.isNotBlank() && !busy) { onAdd(text) { text = "" } }
    }
    Spacer(Modifier.height(OrbitSpace.sm))
    if (mods.isEmpty()) Text("No moderators yet.", color = Quiet, fontSize = OrbitType.body)
    mods.forEach { m -> PersonLine(m.handle, null, "Take off") { if (!busy) onDrop(m.handle) } }
    if (mods.size >= LiveSafetyLogic.MAX_MODS) Text("That's all ${LiveSafetyLogic.MAX_MODS}. Take one off to add another.", color = Quiet, fontSize = OrbitType.label, modifier = Modifier.padding(top = OrbitSpace.xs))
}

/** The same two lists before going live, so they are ready when the first comment comes. */
@Composable
internal fun LiveRulesSheet(onClose: () -> Unit) {
    val state = rememberLiveRules()
    var page by remember { mutableIntStateOf(0) }
    LiveSheet("Safety", onClose) {
        Choices(listOf(0 to "Blocked words", 1 to "Moderators"), page) { page = it }
        Spacer(Modifier.height(OrbitSpace.md))
        if (page == 0) WordsEditor(state) else ModsEditor(state)
    }
}
