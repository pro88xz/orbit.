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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

private val Quiet = OrbitBone.copy(alpha = 0.60f)
private val Line = OrbitBone.copy(alpha = 0.14f)

private fun reasonIcon(reason: String?): ImageVector = when (reason) {
    "yours", "follow" -> Ph.UserBold
    "new" -> Ph.UserPlusBold
    "talk" -> Ph.ChatCircleBold
    "keep" -> Ph.BookmarkSimpleBold
    "watch", "creator" -> Ph.PlanetBold
    "more" -> Ph.PlusBold
    "again" -> Ph.CheckBold
    "opened" -> Ph.EyeBold
    else -> Ph.SlidersHorizontalBold
}

/** Says why this video is here, above the name, when there is something to say. Tapping it is how someone changes that. */
@Composable
internal fun WhyLine(post: FeedPost, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.heightIn(min = 44.dp).noRippleClickable(onClickLabel = "Change what Discover shows", role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OverVideoIcon(if (post.launchId != null) Ph.TargetBold else reasonIcon(post.reason), OrbitBone, Modifier.size(14.dp))
        Spacer(Modifier.width(6.dp))
        // Where there is no room for who promoted it, that it was promoted is still said whole.
        var cramped by remember(post.key) { mutableStateOf(false) }
        Text(
            if (cramped) Why.PROMOTED else Why.words(post), color = OrbitBone, style = OrbitText.label.copy(shadow = overVideoShadow()), maxLines = 1, overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (post.launchId != null && !cramped && it.hasVisualOverflow && it.getLineEnd(0, visibleEnd = true) <= Why.PROMOTED.length + 3) cramped = true }
        )
    }
}

/** On every video its maker marked, in every feed. */
@Composable
internal fun AiMadeMark(modifier: Modifier = Modifier) = Text(
    "AI-made", color = OrbitBone, fontSize = OrbitType.meta, fontWeight = FontWeight.SemiBold,
    modifier = modifier.clip(RoundedCornerShape(OrbitRadius.compact)).background(OrbitVoid.copy(alpha = 0.55f)).padding(horizontal = OrbitSpace.xs, vertical = OrbitSpace.xxs)
)

/** Gets the next videos before anyone reaches the end, and tries again by itself when the connection is bad. */
@Composable
internal fun DiscoverMore(state: OrbitState) {
    val context = LocalContext.current
    // Once the account has said whether Gravity is on for this person.
    LaunchedEffect(Discover.pulled) {
        if (!Discover.pulled) return@LaunchedEffect
        delay(1_500)
        Gravity.introduce(context) { state.discover.tuning = true }
    }
    // Looked for again every few videos, and when a fresh list has taken the place of the one it was in. On a slow
    // connection that comes long after the first videos. The server says how many there may be.
    LaunchedEffect(Unit) {
        snapshotFlow { LaunchMix.moment(state.posts, state.posts.indexOfFirst { it.key == state.discover.at }.coerceAtLeast(0), state.discover.turn) }
            .collectLatest { if (it.wants) { delay(1_000); Launches.bring(context, state) } }
    }
    LaunchedEffect(Unit) {
        snapshotFlow { Discover.wantsMore(state) to state.discover.turn }.collectLatest { (wants, _) ->
            if (!wants) return@collectLatest
            var wait = 2_000L
            while (Discover.wantsMore(state) && !Discover.fill(context, state)) {
                delay(wait)
                wait = (wait * 2).coerceAtMost(30_000L)
            }
        }
    }
}

/** Everything was turned off, or everything there is has been. It never looks like Orbit has no videos. */
@Composable
internal fun DiscoverEmpty(state: OrbitState, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.Center) {
        EmptyState(
            "Nothing left to show", "Your choices leave no videos. Turn something back on to fill Discover.",
            "Your Discover", { state.discover.tuning = true }, ink = OrbitBone, mute = Quiet
        )
    }
}

/** What Discover opens over the feed: why a video is here, everything someone chose, and what their own video is about. */
@Composable
internal fun DiscoverSheets(state: OrbitState) {
    val d = state.discover
    val context = LocalContext.current
    d.whyFor?.let { post ->
        WhySheet(post, mine = post.handle == deviceHandle(context), choices = Discover.choices.let { it.copy(gravity = it.gravity && Auth.email(context) != null) }, onTune = { d.whyFor = null; d.tuning = true },
            onAbout = { d.whyFor = null; d.aboutFor = post }, onClose = { d.whyFor = null }) { say, choice ->
            d.whyFor = null
            Discover.choose(context, state, say, choice)
        }
    }
    d.aboutFor?.let { post -> AboutSheet(state, post) { d.aboutFor = null } }
    d.reachFor?.let { post -> ReachSheet(post) { d.reachFor = null } }
    if (d.tuning) {
        LaunchedEffect(Unit) { Discover.refresh(context) }
        YourDiscoverSheet(Discover.choices, Discover.learned.takeIf { Auth.email(context) != null }, onForget = { d.forgetting = true }, onReset = {
            d.tuning = false
            Discover.choose(context, state, "Your choices are cleared", Choice.reset)
        }, onClose = { d.tuning = false }) { Discover.choose(context, state, null, *it.toTypedArray()) }
    }
    if (d.forgetting) LiveConfirm(
        "Forget what Gravity learned?", "It starts from nothing and learns again. Your own choices stay. This can't be undone.", "Forget", "Keep it", destructive = true,
        onYes = { d.forgetting = false; Discover.choose(context, state, null, Choice.forget); Notice.show("Gravity starts again") }, onNo = { d.forgetting = false }
    )
}

@Composable
internal fun WhySheet(
    post: FeedPost, mine: Boolean, choices: DiscoverChoices, onTune: () -> Unit, onAbout: () -> Unit, onClose: () -> Unit, onChoose: (String, Choice) -> Unit
) = LiveSheet("Why you're seeing this", onClose) {
    val topic = Topic.of(post.topic)
    val level = choices.level(topic)
    Fact(if (post.launchId != null) Ph.TargetBold else reasonIcon(post.reason), Why.words(post))
    if (post.launchId != null) Fact(Ph.ShieldCheckBold, "Somebody at Orbit looked at it first. About one in ten videos at most is promoted")
    if (topic != null) Fact(Ph.SquaresFourBold, if (level == Level.Normal && choices.gravity) "Gravity decides how much ${topic.label} you see" else "${topic.label} is set to ${level.name}")
    else Fact(Ph.SquaresFourBold, if (mine) "You haven't given it a topic" else "Its maker hasn't given it a topic")
    if (post.aiMade) Fact(Ph.RobotBold, "Its maker marked it as AI-made")
    Rule()
    if (mine) {
        if (post.id != null) LiveSheetRow(Ph.PencilSimpleLineBold, "Topic and AI label", onClick = onAbout)
    } else {
        if (topic != null) {
            if (level != Level.More) LiveSheetRow(Ph.PlusBold, "More ${topic.label}") { onChoose("More ${topic.label} from the next video", Choice.topic(topic, Level.More)) }
            if (level != Level.Less) LiveSheetRow(Ph.MinusBold, "Less ${topic.label}") { onChoose("Less ${topic.label} from the next video", Choice.topic(topic, Level.Less)) }
        }
        if (post.id != null) LiveSheetRow(Ph.EyeSlashBold, "Not interested", "Hides this video for good") { onChoose("You won't see that video again", Choice.video(post.id, true)) }
        if (post.aiMade) LiveSheetRow(Ph.RobotBold, "No AI-made videos") { onChoose("AI-made videos are off", Choice.aiMade(false)) }
        LiveSheetRow(Ph.UserMinusBold, "Never show ${post.handle}", "Only in Discover. They aren't told") { onChoose("${post.handle} won't be in Discover", Choice.creator(post.handle, true)) }
        if (topic != null) LiveSheetRow(Ph.ProhibitBold, "Never show ${topic.label}", "Stays off until you turn it back on", danger = true) {
            onChoose("${topic.label} is off, and stays off", Choice.topic(topic, Level.Never))
        }
    }
    LiveSheetRow(Ph.SlidersHorizontalBold, "Your Discover", "Every topic in one place", more = true, onClick = onTune)
}

/**
 * Gravity first, for everyone who would rather not set anything up. Under it, everything someone chose and the way to
 * take each of it back. [learned] is null signed out.
 */
@Composable
internal fun YourDiscoverSheet(
    choices: DiscoverChoices, learned: Learned?, onForget: () -> Unit, onReset: () -> Unit, onClose: () -> Unit, onChoose: (List<Choice>) -> Unit
) = LiveSheet("Your Discover", onClose) {
    val gravity = choices.gravity && learned != null
    var open by remember { mutableStateOf<Topic?>(null) }
    if (learned == null) {
        Text("Gravity", color = OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold)
        Text("Learns what you like from what you watch. Sign in and it starts.", color = Quiet, fontSize = OrbitType.label)
    } else {
        SwitchRow("Gravity", "Learns what you like from what you watch", choices.gravity) { onChoose(listOf(Choice.gravity(it))) }
        if (gravity) GravityStatus(learned)
    }
    Rule()
    Text(if (gravity) "Or choose yourself. That always wins." else "Choose what you see.", color = Quiet, fontSize = OrbitType.label, fontWeight = FontWeight.SemiBold)
    Topic.entries.forEach { topic ->
        TopicRow(topic, choices.level(topic), gravity, open == topic, onOpen = { open = if (open == topic) null else topic }) { onChoose(listOf(Choice.topic(topic, it))) }
    }
    Rule()
    SwitchRow("New creators", "Gives people with few views a regular turn", choices.newCreators) { onChoose(listOf(Choice.newCreators(it))) }
    SwitchRow("AI-made videos", "Off hides every video its maker marked as AI-made", choices.aiMade) { onChoose(listOf(Choice.aiMade(it))) }
    if (choices.creators.isNotEmpty()) {
        Rule()
        Text("Creators you turned off", color = Quiet, fontSize = OrbitType.label, fontWeight = FontWeight.SemiBold)
        choices.creators.forEach { handle -> BackRow(handle) { onChoose(listOf(Choice.creator(handle, false))) } }
    }
    if (choices.videos.isNotEmpty()) {
        Rule()
        BackRow(if (choices.videos.size == 1) "1 video you hid" else "${choices.videos.size} videos you hid") { onChoose(choices.videos.map { Choice.video(it, false) }) }
    }
    Spacer(Modifier.height(OrbitSpace.lg))
    if (choices.copy(gravity = true) != DiscoverChoices()) LiveButton("Clear my choices", Modifier.fillMaxWidth(), quiet = true, onClick = onReset)
    if (gravity) {
        Spacer(Modifier.height(OrbitSpace.xs))
        LiveButton("Forget what Gravity learned", Modifier.fillMaxWidth(), quiet = true, onClick = onForget)
    }
}

/** What it has learned, said openly. Signal, because it is progress. */
@Composable
private fun GravityStatus(learned: Learned) {
    val words = when {
        learned.ready < 100 && learned.pull.isEmpty() -> "Getting to know you. Just watch, comment and share."
        learned.pull.isEmpty() -> "Nothing stands out yet."
        else -> "Closest to you: " + learned.pull.map { it.label }.let { if (it.size == 1) it[0] else it.dropLast(1).joinToString(", ") + " and " + it.last() }
    }
    if (learned.ready < 100) Box(Modifier.padding(vertical = OrbitSpace.xs).fillMaxWidth().height(3.dp).clip(RoundedCornerShape(OrbitRadius.pill)).background(Line)) {
        Box(Modifier.fillMaxWidth(learned.ready.coerceAtLeast(3) / 100f).height(3.dp).background(OrbitSignal))
    }
    Text(words, color = OrbitBone, fontSize = OrbitType.label)
    Text("Comments and shares count most, likes least. Added up with everybody else's, they also decide how far a video travels.", color = Quiet, fontSize = OrbitType.label, modifier = Modifier.padding(top = OrbitSpace.xxs))
}

/** One line for each topic, so a long list stays quick to read. Tapping it opens the four choices. */
@Composable
private fun TopicRow(topic: Topic, level: Level, gravity: Boolean, open: Boolean, onOpen: () -> Unit, onPick: (Level) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = OrbitSpace.touch).noRippleClickable(role = Role.Button, onClickLabel = if (open) "Close" else "Change", onClick = onOpen),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(topic.label, color = OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Text(word(level, gravity), color = when (level) { Level.Never -> OrbitClay; Level.Normal -> Quiet; else -> OrbitBone }, fontSize = OrbitType.label, fontWeight = FontWeight.SemiBold)
    }
    if (open) Box(Modifier.padding(bottom = OrbitSpace.sm)) { LevelRow(topic, level, gravity, onPick) }
}

/** With Gravity on, leaving a topic alone means Gravity looks after it. */
private fun word(level: Level, gravity: Boolean) = if (level == Level.Normal && gravity) "Gravity" else level.name

@Composable
private fun LevelRow(topic: Topic, chosen: Level, gravity: Boolean, onPick: (Level) -> Unit) {
    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
        Level.entries.forEach { level ->
            val on = level == chosen
            // Never is an outline in Clay: something switched off that matters.
            val off = on && level == Level.Never
            Box(
                Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(OrbitRadius.pill))
                    .background(if (on && !off) OrbitBone else Color.Transparent)
                    .border(if (off) 1.5.dp else 1.dp, if (off) OrbitClay else if (on) OrbitBone else Line, RoundedCornerShape(OrbitRadius.pill))
                    .selectable(on, remember { MutableInteractionSource() }, null, role = Role.RadioButton) { if (!on) onPick(level) }
                    .semantics { contentDescription = "${topic.label}: ${word(level, gravity)}" },
                contentAlignment = Alignment.Center
            ) {
                Text(word(level, gravity), color = if (off) OrbitClay else if (on) OrbitVoid else OrbitBone, fontSize = OrbitType.label, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

@Composable
private fun SwitchRow(title: String, hint: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = OrbitSpace.touch).noRippleToggleable(on) { onChange(!on) }.padding(vertical = OrbitSpace.xs), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = OrbitSpace.sm)) {
            Text(title, color = OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold)
            Text(hint, color = Quiet, fontSize = OrbitType.label)
        }
        // The feed is always Void, so its switches are too.
        OrbitTheme(true) { OrbitSwitch(on) }
    }
}

@Composable
private fun BackRow(what: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = OrbitSpace.xxs), verticalAlignment = Alignment.CenterVertically) {
        Text(what, color = OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = OrbitSpace.sm))
        LiveButton("Show again", quiet = true, onClick = onBack)
    }
}

/** What someone's own posted video is about. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AboutSheet(state: OrbitState, post: FeedPost, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var topic by remember(post.id) { mutableStateOf(Topic.of(post.topic)) }
    var aiMade by remember(post.id) { mutableStateOf(post.aiMade) }
    var saving by remember { mutableStateOf(false) }
    LiveSheet("Topic and AI label", onClose) {
        Text("A topic helps the right people find your video.", color = Quiet, fontSize = OrbitType.label, modifier = Modifier.padding(bottom = OrbitSpace.sm))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs), verticalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
            LiveButton("No topic", quiet = topic != null) { topic = null }
            Topic.entries.forEach { t -> LiveButton(t.label, quiet = topic != t) { topic = t } }
        }
        Spacer(Modifier.height(OrbitSpace.sm))
        SwitchRow("AI-made", "Made, or mostly changed, with AI", aiMade) { aiMade = it }
        Spacer(Modifier.height(OrbitSpace.md))
        LiveButton(if (saving) "Saving" else "Save", Modifier.fillMaxWidth(), enabled = !saving && (topic?.id != post.topic || aiMade != post.aiMade)) {
            saving = true
            scope.launch {
                val reply = SupabaseApi.setPostAbout(context, post.id.orEmpty(), topic?.id, aiMade)
                saving = false
                val saved = reply.got
                if (saved == null) { Notice.show(reply.refusal ?: "Couldn't save. Try again."); return@launch }
                state.replacePost(saved)
                Notice.show("Saved")
                onClose()
            }
        }
    }
}

@Composable
private fun Fact(icon: ImageVector, text: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Quiet, modifier = Modifier.size(18.dp))
        Text(text, color = OrbitBone, fontSize = OrbitType.body, modifier = Modifier.padding(start = OrbitSpace.sm))
    }
}

@Composable
private fun Rule() = Box(Modifier.padding(vertical = OrbitSpace.sm).fillMaxWidth().height(1.dp).background(Line))
