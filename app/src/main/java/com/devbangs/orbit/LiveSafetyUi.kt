package com.devbangs.orbit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private val Quiet = OrbitBone.copy(alpha = 0.60f)
private val Fill = OrbitBone.copy(alpha = 0.08f)

/** One thing to do, or to look into. Clay is for what puts someone out. */
@Composable
internal fun LiveSheetRow(icon: ImageVector, text: String, hint: String? = null, danger: Boolean = false, more: Boolean = false, end: String? = null, onClick: () -> Unit) {
    Column(Modifier.noRippleClickable(role = Role.Button, onClick = onClick)) {
        Hairline()
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(vertical = OrbitSpace.xs), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)) {
            Icon(icon, null, tint = if (danger) OrbitClay else OrbitBone, modifier = Modifier.size(21.dp))
            Column(Modifier.weight(1f)) {
                Text(text, color = if (danger) OrbitClay else OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold)
                if (!hint.isNullOrBlank()) Text(hint, color = Quiet, fontSize = OrbitType.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (end != null) Text(end, color = Quiet, fontSize = 14.sp, style = OrbitType.tabular)
            if (more) Icon(Ph.CaretRightBold, null, tint = Quiet, modifier = Modifier.size(OrbitSpace.md))
        }
    }
}

@Composable
private fun Hairline() = Box(Modifier.fillMaxWidth().height(1.dp).background(OrbitBone.copy(alpha = 0.14f)))

/** Something that is on or off, and what that means. */
@Composable
internal fun LiveToggle(text: String, hint: String, on: Boolean, onChange: (Boolean) -> Unit) {
    val slide by androidx.compose.animation.core.animateDpAsState(if (on) 23.dp else 3.dp, androidx.compose.animation.core.tween(OrbitMotion.COMPONENT_MS), label = "liveToggle")
    Column(Modifier.noRippleClickable(role = Role.Switch) { onChange(!on) }.semantics { stateDescription = if (on) "On" else "Off" }) {
        Hairline()
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(vertical = OrbitSpace.xs), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(text, color = OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold)
                Text(hint, color = Quiet, fontSize = OrbitType.label)
            }
            Box(Modifier.size(width = 50.dp, height = 30.dp).clip(RoundedCornerShape(OrbitRadius.pill)).background(if (on) OrbitBone else OrbitBone.copy(alpha = 0.14f))) {
                Box(Modifier.padding(start = slide, top = 3.dp).size(24.dp).clip(CircleShape).background(if (on) OrbitVoid else OrbitBone))
            }
        }
    }
}

@Composable
internal fun LivePhoto(handle: String, size: androidx.compose.ui.unit.Dp = 40.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(OrbitBone), contentAlignment = Alignment.Center) {
        Text(handle.take(1).uppercase(), color = OrbitVoid, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        AvatarPhoto(handle, Modifier.fillMaxSize().clip(CircleShape))
    }
}

@Composable
private fun Heading(text: String) = Text(text, color = OrbitBone, fontSize = OrbitType.section, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = OrbitSpace.lg, bottom = OrbitSpace.xs))

/** Someone in a list, with the one thing that can be done about them. */
@Composable
internal fun LivePersonLine(handle: String, detail: String?, action: String, quiet: Boolean = true, enabled: Boolean = true, onAction: () -> Unit) {
    Column {
        Hairline()
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(vertical = OrbitSpace.xs), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)) {
            LivePhoto(handle)
            Column(Modifier.weight(1f)) {
                Text(handle, color = OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (detail != null) Text(detail, color = Quiet, fontSize = OrbitType.label, style = OrbitType.tabular)
            }
            LiveButton(action, quiet = quiet, enabled = enabled, onClick = onAction)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> Choices(options: List<Pair<T, String>>, chosen: T, onPick: (T) -> Unit) {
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
    onProfile: () -> Unit, onReport: () -> Unit, onBlock: () -> Unit, onClose: () -> Unit,
    about: LiveAbout = LiveAbout.Comment, onInvite: (() -> Unit)? = null, onHide: (() -> Unit)? = null
) {
    val question = about == LiveAbout.Question
    val thing = if (question) "question" else "comment"
    fun then(what: () -> Unit) = { onClose(); what() }
    LiveSheet(message.authorHandle, onClose) {
        if (message.body.isNotBlank()) Text(
            message.body, color = OrbitBone, fontSize = OrbitType.body, maxLines = 4, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(OrbitRadius.input)).background(Fill).padding(OrbitSpace.sm)
        )
        Spacer(Modifier.height(OrbitSpace.xs))
        if (power == LivePower.Host && !message.held && about == LiveAbout.Comment) LiveSheetRow(Ph.PushPinBold, "Pin for everyone", onClick = then(onPin))
        if (mine) LiveSheetRow(Ph.TrashBold, if (question) "Take back question" else "Delete comment", danger = true, onClick = then(onTakeDown))
        if (onInvite != null && !mine) LiveSheetRow(Ph.UsersThreeBold, "Invite on stage", "They choose whether to come up", onClick = then(onInvite))
        if (canAct) {
            if (about != LiveAbout.Guest) LiveSheetRow(Ph.TrashBold, "Take down $thing", onClick = then(onTakeDown))
            Heading(if (mutedUntil == null) "Stop them commenting" else "They can't comment now")
            if (mutedUntil != null) {
                LiveButton(if (mutedUntil == LiveSafetyLogic.WHOLE_LIVE) "Allow comments again" else "Allow comments again · ${LiveSafetyLogic.clock(mutedUntil - now)}", quiet = true, onClick = then(onUnmute))
            } else FlowRow(horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs), verticalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
                LiveSafetyLogic.MUTES.forEach { (minutes, label) -> LiveButton(label, quiet = true, onClick = then { onMute(minutes) }) }
            }
            Spacer(Modifier.height(OrbitSpace.xs))
            LiveSheetRow(Ph.UserMinusBold, "Remove from live", "They can't come back unless you let them", danger = true, onClick = then(onRemove))
        }
        if (power == LivePower.Host && !mine) {
            LiveSheetRow(
                Ph.ShieldCheckBold, if (isMod) "Take off the moderators" else "Make moderator",
                if (isMod) null else "They can mute, remove and check comments, in all your lives", onClick = then { onModerator(!isMod) }
            )
        }
        if (!mine) {
            if (power != LivePower.Host) LiveSheetRow(Ph.UserBold, "Open profile", "You leave this live", onClick = then(onProfile))
            if (onHide != null) LiveSheetRow(Ph.EyeSlashBold, "Hide their comments", "Only for you, in this live", onClick = then(onHide))
            LiveSheetRow(Ph.FlagBold, if (about == LiveAbout.Guest) "Report ${message.authorHandle}" else "Report $thing", "A person at Orbit looks at every report", onClick = then(onReport))
            LiveSheetRow(Ph.ProhibitBold, "Block ${message.authorHandle}", danger = true, onClick = then(onBlock))
        }
    }
}

/** What someone watching can know and do about the live itself. */
@Composable
private fun AboutLine(icon: ImageVector, title: String, text: String) = Column {
    Hairline()
    Row(Modifier.fillMaxWidth().padding(vertical = OrbitSpace.sm), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = OrbitBone, modifier = Modifier.size(21.dp))
        Column { Text(title, color = OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold); Text(text, color = Quiet, fontSize = OrbitType.label) }
    }
}

@Composable
internal fun LiveAboutSheet(stream: LiveStream, elapsed: String, onProfile: () -> Unit, onClean: (() -> Unit)?, onReport: () -> Unit, onBlock: () -> Unit, onClose: () -> Unit, next: LiveUpNext? = null, why: String? = null, onFriends: (() -> Unit)? = null, onShare: (() -> Unit)? = null) {
    LiveSheet(stream.title.ifBlank { stream.hostHandle }, onClose) {
        Text("${stream.hostHandle}, ${stream.topic}. Live for $elapsed.", color = Quiet, fontSize = OrbitType.label, modifier = Modifier.padding(bottom = OrbitSpace.sm))
        if (why != null) AboutLine(Ph.InfoBold, "Why you're seeing this", why)
        if (stream.rules.isNotBlank()) AboutLine(Ph.FileTextBold, "Rules", stream.rules)
        LiveSheetRow(Ph.UserBold, "Open profile", "You leave this live") { onClose(); onProfile() }
        if (onFriends != null) LiveSheetRow(Ph.UsersBold, "Watch with friends", "A chat the host can't read", onClick = onFriends)
        if (onShare != null) LiveSheetRow(Ph.PaperPlaneTiltBold, "Share this live", "A link, or straight to friends", onClick = onShare)
        if (onClean != null) LiveSheetRow(Ph.EyeSlashBold, "Clean view", "Only the picture") { onClose(); onClean() }
        if (next != null) LiveSheetRow(Ph.CaretRightBold, "Next live: ${next.stream.hostHandle}", "${next.why}. A swipe up does the same.") { onClose(); next.go() }
        LiveSheetRow(Ph.FlagBold, "Report this live", "A person reviews it", danger = true) { onClose(); onReport() }
        LiveSheetRow(Ph.ProhibitBold, "Block ${stream.hostHandle}", "Works on all your devices", danger = true) { onClose(); onBlock() }
    }
}

/** What the host and moderators can look into. [All] is where a moderator starts. The host gets to each from the toolbox. */
internal enum class LiveSafetyPage { All, Held, Comments, Mods, Log }

@Composable
internal fun LiveSafetySheet(
    start: LiveSafetyPage, power: LivePower, stream: LiveStream, desk: LiveDesk, now: Long, act: LiveSafetyActions, rules: LiveRulesState?, onBack: (() -> Unit)?, onClose: () -> Unit
) {
    var page by remember(start) { mutableStateOf(start) }
    val back = if (start == LiveSafetyPage.All) ({ page = LiveSafetyPage.All }) else onBack
    when (page) {
        LiveSafetyPage.All -> LiveSheet("Safety", onClose) {
            LiveSheetRow(Ph.HourglassBold, "Held comments", "Waiting for a decision", end = "${desk.waiting}") { page = LiveSafetyPage.Held }
            LiveSheetRow(Ph.ChatCircleBold, "Comment safety", "Slow mode, and who can't comment", more = true) { page = LiveSafetyPage.Comments }
            LiveSheetRow(Ph.ClockCounterClockwiseBold, "Who did what", desk.log.firstOrNull()?.let(LiveSafetyLogic::deed) ?: "Nothing yet", more = true) { page = LiveSafetyPage.Log }
            Spacer(Modifier.height(OrbitSpace.sm))
            LiveButton("Stop moderating for ${stream.hostHandle}", Modifier.fillMaxWidth(), quiet = true) { onClose(); act.stopHelping() }
        }
        LiveSafetyPage.Held -> LiveSheet("Held comments", onClose, back) { LiveHeldPage(desk, act::letThrough, act::turnDown, act::letAsk, act::dropAsk) }
        LiveSafetyPage.Comments -> LiveSheet("Comment safety", onClose, back) {
            LiveCommentSafety(stream.commentsOn, act::comments, stream.slowModeSeconds, act::slow)
            if (power == LivePower.Host && rules != null) WordsEditor(rules)
            LiveQuieted(desk, now, act::unmute, act::letBack)
        }
        LiveSafetyPage.Mods -> LiveSheet("Moderators", onClose, back) { rules?.let { ModsEditor(it) } }
        LiveSafetyPage.Log -> LiveSheet("Who did what", onClose, back) { LiveLog(desk.log, now) }
    }
}

@Composable
internal fun LiveHeldPage(desk: LiveDesk, onLet: (String) -> Unit, onTurnDown: (String) -> Unit, onLetAsk: (String) -> Unit, onDropAsk: (String) -> Unit) = Column {
    Text(if (desk.waiting == 0) "Nothing is waiting. You're up to date." else "These matched a blocked word. Nobody else has seen them.", color = Quiet, fontSize = OrbitType.label, modifier = Modifier.padding(bottom = OrbitSpace.sm))
    desk.asks.forEach { HeldLine(it, "asked", { onLetAsk(it.id) }, { onDropAsk(it.id) }) }
    desk.held.forEach { HeldLine(it, null, { onLet(it.id) }, { onTurnDown(it.id) }) }
}

@Composable
private fun HeldLine(h: LiveHeld, did: String?, onLet: () -> Unit, onDrop: () -> Unit) = Column {
    Hairline()
    val who = h.handle.ifBlank { "Someone watching" }
    Row(Modifier.fillMaxWidth().padding(vertical = OrbitSpace.sm), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)) {
        LivePhoto(who)
        Column(Modifier.weight(1f)) {
            Text(h.body, color = OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold)
            Text(listOfNotNull(if (did == null) who else "$who $did", h.word.takeIf { it.isNotBlank() }?.let { "for \u201C$it\u201D" }).joinToString(", "), color = Quiet, fontSize = OrbitType.label)
        }
    }
    Row(Modifier.padding(bottom = OrbitSpace.sm), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        LiveButton("Show it", Modifier.weight(1f), onClick = onLet)
        LiveButton("Take it out", Modifier.weight(1f), quiet = true, onClick = onDrop)
    }
}

/** The part of comment safety that is about one live. Before going live it is what the next one starts with. */
@Composable
internal fun LiveCommentSafety(commentsOn: Boolean, onComments: (Boolean) -> Unit, slow: Int, onSlow: (Int) -> Unit) = Column {
    LiveToggle("Allow comments", "Off closes the comment box for everyone but you and your moderators", commentsOn, onComments)
    Hairline()
    Text("Slow mode", color = OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = OrbitSpace.sm))
    Text("Time between comments", color = Quiet, fontSize = OrbitType.label, modifier = Modifier.padding(bottom = OrbitSpace.xs))
    Choices((LIVE_SLOW_MODES + slow).distinct().sorted().map { it to if (it == 0) "Off" else "${it}s" }, slow, onSlow)
    Spacer(Modifier.height(OrbitSpace.md))
}

@Composable
internal fun LiveQuieted(desk: LiveDesk, now: Long, onUnmute: (LivePerson) -> Unit, onLetBack: (LivePerson) -> Unit) = Column {
    val muted = desk.muted.filter { it.until > now }
    if (muted.isNotEmpty()) Heading("Can't comment")
    muted.forEach { m -> LivePersonLine(m.handle, if (m.until == LiveSafetyLogic.WHOLE_LIVE) "For the rest of the live" else "${LiveSafetyLogic.clock(m.until - now)} left", "Allow") { onUnmute(LivePerson(m.userId, m.handle)) } }
    if (desk.removed.isNotEmpty()) Heading("Removed")
    desk.removed.forEach { p -> LivePersonLine(p.handle, null, "Let back in") { onLetBack(p) } }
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

    /** People who follow each other are the likeliest to help. */
    var friends by mutableStateOf<List<String>>(emptyList())
        private set

    fun load() {
        run({ LiveSafetyApi.rules(context) })
        scope.launch { runCatching { SupabaseApi.fetchMutualFriends(context) }.getOrNull()?.let { all -> friends = all.map { it.username } } }
    }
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
internal fun WordsEditor(state: LiveRulesState) = WhenLoaded(state) { WordsList(it.words, state.busy, onAdd = { w, done -> state.word(w, true, done) }, onDrop = { state.word(it, false) }) }

@Composable
internal fun ModsEditor(state: LiveRulesState) = WhenLoaded(state) { ModsList(it.mods, state.friends, state.busy, onAdd = { h, done -> state.mod(h, true, done) }, onDrop = { state.mod(it, false) }) }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WordsList(words: List<String>, busy: Boolean, onAdd: (String, () -> Unit) -> Unit, onDrop: (String) -> Unit) = Column {
    var text by remember { mutableStateOf("") }
    Hairline()
    Text("Blocked words", color = OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = OrbitSpace.sm))
    Text("Comments and questions with these are held back for you. Spellings like 1d1ot are caught too. Viewers never see your list.", color = Quiet, fontSize = OrbitType.label)
    Row(Modifier.padding(vertical = OrbitSpace.sm), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
        LiveField(text, "Add a word, phrase or emoji", 40, Modifier.weight(1f)) { text = it }
        LiveButton("Add", enabled = text.isNotBlank() && !busy) { onAdd(text) { text = "" } }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs), verticalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
        words.forEach { w ->
            val pill = RoundedCornerShape(OrbitRadius.pill)
            Row(
                Modifier.heightIn(min = 44.dp).clip(pill).border(1.dp, OrbitBone.copy(alpha = 0.14f), pill)
                    .noRippleClickable(enabled = !busy, role = Role.Button, onClickLabel = "Take off the list") { onDrop(w) }.padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)
            ) {
                Text(w, color = OrbitBone, fontSize = 14.sp, modifier = Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Ph.XBold, null, tint = OrbitBone, modifier = Modifier.size(14.dp))
            }
        }
    }
    if (words.size > LiveSafetyLogic.MAX_WORDS - 20) Text("${words.size} of ${LiveSafetyLogic.MAX_WORDS}", color = Quiet, fontSize = OrbitType.meta, modifier = Modifier.padding(top = OrbitSpace.xs))
}

@Composable
internal fun ModsList(mods: List<LivePerson>, friends: List<String>, busy: Boolean, onAdd: (String, () -> Unit) -> Unit, onDrop: (String) -> Unit) = Column {
    var text by remember { mutableStateOf("") }
    val full = mods.size >= LiveSafetyLogic.MAX_MODS
    Text("They can mute, remove and check comments and questions, in all your lives. They can't end your live.", color = Quiet, fontSize = OrbitType.label, modifier = Modifier.padding(bottom = OrbitSpace.sm))
    mods.forEach { m -> LivePersonLine(m.handle, if (m.handle in friends) "Friend" else null, "Remove", enabled = !busy) { onDrop(m.handle) } }
    friends.filter { f -> mods.none { it.handle.equals(f, true) } }.take(20).forEach { f -> LivePersonLine(f, "Friend", "Add", quiet = false, enabled = !busy && !full) { onAdd(f) {} } }
    Hairline()
    Row(Modifier.padding(top = OrbitSpace.sm), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
        LiveField(text, "Someone else's username", 41, Modifier.weight(1f)) { text = it.trim() }
        LiveButton("Add", enabled = text.isNotBlank() && !busy && !full) { onAdd(text) { text = "" } }
    }
    if (full) Text("That's all ${LiveSafetyLogic.MAX_MODS}. Remove one to add another.", color = Quiet, fontSize = OrbitType.label, modifier = Modifier.padding(top = OrbitSpace.xs))
}
