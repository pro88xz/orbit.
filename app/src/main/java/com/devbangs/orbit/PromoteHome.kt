package com.devbangs.orbit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.runtime.mutableStateMapOf
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private enum class PromoteTab { Create, Dashboard, Mine }
private enum class PromoteSheet { Videos, About, Preview }

@Composable
internal fun PromoteHome(
    state: OrbitState, startTab: Int, onBack: () -> Unit, context: android.content.Context = LocalContext.current,
    count: suspend (FeedPost) -> LaunchRoom? = { LaunchApi.room(context, it) }, start: suspend (FeedPost, LaunchPlan) -> Answer<String> = { post, plan -> LaunchApi.start(context, post, plan) },
    onOpen: (String) -> Unit
) {
    val c = OrbitTheme.colors
    val scope = rememberCoroutineScope()
    val videos = remember(state.yourOrbitPosts) { sendable(state.yourOrbitPosts) }
    val handle = remember { context.getSharedPreferences("orbit", android.content.Context.MODE_PRIVATE).getString("handle", "").orEmpty() }
    var tab by remember { mutableStateOf(if (startTab == 1) PromoteTab.Dashboard else PromoteTab.Create) }
    var goal by remember { mutableStateOf(PromoteGoal.Views) }
    var everywhere by remember { mutableStateOf(true) }
    var days by remember { mutableIntStateOf(LaunchPlan().days) }
    var chosen by remember { mutableStateOf(emptyList<String>()) }
    var sheet by remember { mutableStateOf<PromoteSheet?>(null) }
    var previewIndex by remember { mutableIntStateOf(0) }
    var sent by remember { mutableIntStateOf(0) }
    var sending by remember { mutableStateOf(false) }
    val rooms = remember { mutableStateMapOf<String, LaunchRoom>() }
    var failed by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    // One that is out already can't be sent again until it is back.
    val waiting = videos.filter { Launches.of(it) == null }
    val most = PromoteForm.free(Launches.out.size)
    val picked = waiting.filter { it.key in chosen }
    val known = picked.mapNotNull { rooms[it.key] }
    val ready = picked.isNotEmpty() && known.size == picked.size
    val stop = if (most == 0) "Two of your videos are already out. Wait for one to finish." else PromoteForm.stop(known)
    val country = known.firstNotNullOfOrNull { it.country }.takeIf { known.isNotEmpty() && known.all { r -> r.here != null } }
    val plan = LaunchPlan(days, everywhere || country == null, goal.launch)

    LaunchedEffect(waiting.map { it.key }, most) {
        chosen = chosen.filter { key -> waiting.any { it.key == key } }.takeLast(most.coerceAtLeast(1))
        if (chosen.isEmpty()) chosen = waiting.take(1).map { it.key }
    }
    // The server counts who each one could reach. Asked again when the connection is back.
    LaunchedEffect(chosen, tick, Net.returns) {
        failed = false
        for (post in waiting.filter { it.key in chosen && it.key !in rooms }) count(post)?.let { rooms[post.key] = it } ?: run { failed = true }
    }

    fun go(next: PromoteTab) { tab = next; sheet = null }
    fun toggle(key: String) { chosen = PromoteForm.toggle(chosen, key, most) }
    fun send() {
        if (!ready || stop != null || sending) return
        sending = true
        scope.launch {
            var problem: String? = null
            var out = 0
            for (post in picked) start(post, plan).let { if (it.got != null) out++ else problem = it.refusal ?: problem }
            Launches.refresh(context)
            rooms.clear(); tick++
            sending = false
            sent = out
            if (out < picked.size) Notice.show(problem ?: "Couldn't send. Try again.")
        }
    }

    Box(Modifier.fillMaxSize().background(c.bg).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Column(Modifier.fillMaxSize()) {
            PromoteHeader(onBack) { sheet = PromoteSheet.About }
            PromoteTabs(tab, ::go)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    tab == PromoteTab.Dashboard -> PromoteDashboard(Modifier.fillMaxSize())
                    tab == PromoteTab.Mine -> PromoteMine(Modifier.fillMaxSize(), onOpen)
                    sent > 0 -> PromoteSent(sent, goal, plan, country, onMine = { sent = 0; go(PromoteTab.Mine) }) { sent = 0 }
                    videos.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        if (!state.yourOrbitReady) OrbitLoader()
                        else EmptyState("Nothing to send yet", "Post a video everyone can see, and it can go further.", "Create", { state.promoting = emptyList(); state.createOpen = true }, icon = Ph.TargetBold)
                    }
                    waiting.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        EmptyState("Already out", "All your videos are being promoted. See how they do under Mine.", "Open Mine", { go(PromoteTab.Mine) }, icon = Ph.TargetBold)
                    }
                    else -> PromoteList(Modifier.fillMaxSize()) {
                        GoalCard(goal) { goal = it }
                        VideosCard(waiting, chosen, most, ::toggle) { sheet = PromoteSheet.Videos }
                        ReachCard(known, ready, failed, stop, plan, country, picked.size, { tick++ }, { everywhere = it }) { days = it }
                        PreviewCard(picked.isNotEmpty()) { previewIndex = 0; sheet = PromoteSheet.Preview }
                        PromoteCard("How it works") { About(Modifier.padding(top = OrbitSpace.sm)) }
                        Spacer(Modifier.height(OrbitSpace.sm))
                    }
                }
            }
            if (tab == PromoteTab.Create && sent == 0 && waiting.isNotEmpty()) SendBar(ready && stop == null, sending, picked.size, ::send)
        }
        when (sheet) {
            PromoteSheet.Videos -> PromoteSheetFrame("Which one goes further?", { sheet = null }) {
                Text(mostWords(most), color = c.muted, style = OrbitText.body, modifier = Modifier.padding(bottom = OrbitSpace.sm))
                waiting.chunked(3).forEach { row ->
                    Row(Modifier.fillMaxWidth().padding(bottom = OrbitSpace.xs), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
                        row.forEach { post ->
                            Column(Modifier.weight(1f)) {
                                CreativeThumb(post, post.key in chosen, Modifier.fillMaxWidth()) { toggle(post.key) }
                                Text(LaunchWords.name(post), color = c.muted, style = OrbitText.meta, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = OrbitSpace.xxs))
                            }
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            PromoteSheet.Preview -> PromoteSheetFrame("Preview", { sheet = null }) {
                val idx = previewIndex.coerceIn(0, (picked.size - 1).coerceAtLeast(0))
                FeedPreview(picked.getOrNull(idx), handle.ifBlank { "you" }, goal.launch.button)
                if (picked.size > 1) Row(Modifier.fillMaxWidth().padding(top = OrbitSpace.xs), horizontalArrangement = Arrangement.Center) {
                    picked.forEachIndexed { i, post ->
                        Box(Modifier.size(OrbitSpace.touch).noRippleClickable(onClickLabel = LaunchWords.name(post), role = Role.Button) { previewIndex = i }, contentAlignment = Alignment.Center) {
                            Box(Modifier.size(OrbitSpace.xs).clip(CircleShape).background(if (i == idx) c.ink else c.line))
                        }
                    }
                }
            }
            PromoteSheet.About -> PromoteSheetFrame("About Promote", { sheet = null }) { About() }
            null -> {}
        }
    }
}

private fun mostWords(most: Int) = if (most > 1) "Choose one or two. Two can be out at the same time." else "Choose one. Another of yours is already out."

/** Only what is true of every promotion today. */
@Composable
private fun About(modifier: Modifier = Modifier) = Column(modifier, verticalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
    listOf(
        Ph.CheckBold to "It's free. Nothing is charged.",
        Ph.UserBold to "A person looks at each video before it goes out.",
        Ph.TargetBold to "It goes to people in Discover who haven't met it, with the word Promoted on it.",
        Ph.XBold to "You can stop it at any time under Mine."
    ).forEach { (icon, words) ->
        Row(horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)) {
            Icon(icon, null, Modifier.padding(top = 2.dp).size(OrbitIcon.small), tint = OrbitTheme.colors.muted)
            Text(words, color = OrbitTheme.colors.ink, style = OrbitText.body, modifier = Modifier.weight(1f))
        }
    }
}

/** The cards of a page. On a wide screen they stay one column in the middle. */
@Composable
private fun PromoteList(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) = Column(
    modifier.verticalScroll(rememberScrollState()).padding(horizontal = OrbitSpace.xs, vertical = OrbitSpace.sm), horizontalAlignment = Alignment.CenterHorizontally
) { Column(Modifier.column(), verticalArrangement = Arrangement.spacedBy(OrbitSpace.sm), content = content) }

/** Letters so large that words no longer fit side by side. */
@Composable
private fun large() = LocalDensity.current.fontScale > 1.3f

@Composable
private fun PromoteHeader(onBack: () -> Unit, onInfo: () -> Unit) {
    val c = OrbitTheme.colors
    Box(Modifier.fillMaxWidth().height(OrbitFrame.topBar).padding(horizontal = OrbitSpace.xs)) {
        OrbitIconButton(Ph.ArrowLeftBold, "Back", Modifier.align(Alignment.CenterStart), onClick = onBack)
        Text("Promote", color = c.ink, style = OrbitText.section, modifier = Modifier.align(Alignment.Center).semantics { heading() })
        OrbitIconButton(Ph.InfoBold, "About Promote", Modifier.align(Alignment.CenterEnd), onClick = onInfo)
    }
}

@Composable
private fun PromoteTabs(tab: PromoteTab, onTab: (PromoteTab) -> Unit) {
    val c = OrbitTheme.colors
    val large = large()
    Row((if (large) Modifier.horizontalScroll(rememberScrollState()) else Modifier.fillMaxWidth()).padding(horizontal = OrbitSpace.xs).heightIn(min = OrbitFrame.tab).height(IntrinsicSize.Max)) {
        PromoteTab.entries.forEach { item ->
            val on = item == tab
            Box(
                (if (large) Modifier.width(IntrinsicSize.Max).padding(horizontal = OrbitSpace.sm) else Modifier.weight(1f).fillMaxWidth()).heightIn(min = OrbitFrame.tab).noRippleClickable(role = Role.Tab) { onTab(item) }.semantics { selected = on },
                contentAlignment = Alignment.Center
            ) {
                Text(item.name, color = if (on) c.ink else c.muted, style = if (on) OrbitText.name else OrbitText.body, maxLines = 1, softWrap = false)
                if (on) Box(Modifier.align(Alignment.BottomCenter).padding(horizontal = if (large) 0.dp else OrbitSpace.md).fillMaxWidth().height(2.dp).background(c.ink))
            }
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
}

@Composable
private fun PromoteCard(title: String, action: String? = null, onAction: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val c = OrbitTheme.colors
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(OrbitRadius.input)).background(c.raised).border(1.dp, c.line, RoundedCornerShape(OrbitRadius.input)).padding(OrbitSpace.md)
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = OrbitSpace.xl), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = c.ink, style = OrbitText.section, modifier = Modifier.weight(1f).semantics { heading() })
            if (action != null) Row(
                Modifier.heightIn(min = OrbitSpace.touch).noRippleClickable(role = Role.Button, onClick = onAction ?: {}).padding(start = OrbitSpace.sm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(action, color = c.muted, style = OrbitText.body)
                Icon(Ph.CaretRightBold, null, Modifier.size(OrbitIcon.small), tint = c.muted)
            }
        }
        content()
    }
}

@Composable
private fun GoalCard(goal: PromoteGoal, onGoal: (PromoteGoal) -> Unit) {
    val c = OrbitTheme.colors
    PromoteCard("Choose your goal") {
        val each: @Composable (PromoteGoal, Modifier) -> Unit = { g, place ->
            val on = g == goal
            Box(
                place.heightIn(min = OrbitSpace.touch).clip(RoundedCornerShape(OrbitRadius.compact)).background(if (on) c.ink else c.ink.copy(alpha = OrbitAlpha.wash))
                    .noRippleClickable(role = Role.RadioButton) { onGoal(g) }.padding(horizontal = OrbitSpace.xxs, vertical = OrbitSpace.xs).semantics { selected = on },
                contentAlignment = Alignment.Center
            ) { Text(g.chip, color = if (on) c.bg else c.ink, style = OrbitText.label, maxLines = 2, textAlign = TextAlign.Center) }
        }
        if (large()) Column(Modifier.padding(top = OrbitSpace.sm), verticalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) { PromoteGoal.entries.forEach { each(it, Modifier.fillMaxWidth()) } }
        else Row(Modifier.fillMaxWidth().padding(top = OrbitSpace.sm), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) { PromoteGoal.entries.forEach { each(it, Modifier.weight(1f)) } }
        Row(Modifier.fillMaxWidth().padding(top = OrbitSpace.md), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)) {
            Icon(goalIcon(goal), null, Modifier.size(OrbitIcon.bar), tint = c.ink)
            Column(Modifier.weight(1f)) {
                Text(goal.title, color = c.ink, style = OrbitText.name)
                Text(goal.desc, color = c.muted, style = OrbitText.label)
            }
        }
    }
}

private fun goalIcon(goal: PromoteGoal): ImageVector = when (goal) {
    PromoteGoal.Views -> Ph.PlayFill
    PromoteGoal.Visits -> Ph.UserBold
    PromoteGoal.Follows -> Ph.UserPlusBold
}

@Composable
private fun RadioMark(on: Boolean) {
    val c = OrbitTheme.colors
    Box(Modifier.size(22.dp).border(if (on) 7.dp else 2.dp, if (on) c.ink else c.muted, CircleShape).background(c.raised, CircleShape))
}

@Composable
private fun VideosCard(videos: List<FeedPost>, chosen: List<String>, most: Int, onToggle: (String) -> Unit, onAll: () -> Unit) {
    PromoteCard("Which one goes further?", if (videos.size > 3) "All ${videos.size}" else null, onAll) {
        Row(Modifier.padding(top = OrbitSpace.sm).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
            videos.take(12).forEach { post -> CreativeThumb(post, post.key in chosen, Modifier.width(80.dp)) { onToggle(post.key) } }
        }
        Text(mostWords(most), color = OrbitTheme.colors.muted, style = OrbitText.label, modifier = Modifier.padding(top = OrbitSpace.sm))
    }
}

@Composable
private fun CreativeThumb(post: FeedPost, selected: Boolean, modifier: Modifier, onToggle: () -> Unit) {
    val c = OrbitTheme.colors
    Box(
        modifier.aspectRatio(3f / 4f).clip(RoundedCornerShape(OrbitRadius.compact)).background(OrbitVoid)
            .then(if (selected) Modifier.border(1.5.dp, c.ink, RoundedCornerShape(OrbitRadius.compact)) else Modifier)
            .noRippleClickable(role = Role.Button, onClick = onToggle)
            .semantics { contentDescription = LaunchWords.name(post) + ", ${post.viewCount} views" + if (selected) ", chosen" else "" }
    ) {
        post.videoUrl?.let { VideoThumb(it, Modifier.fillMaxSize(), post.coverMs) }
        Box(
            Modifier.align(Alignment.TopEnd).padding(OrbitSpace.xxs).size(20.dp).clip(CircleShape)
                .background(if (selected) c.ink else OrbitVoid.copy(alpha = OrbitAlpha.control))
                .border(1.5.dp, OrbitBone, CircleShape),
            contentAlignment = Alignment.Center
        ) { if (selected) Icon(Ph.CheckBold, null, Modifier.size(12.dp), tint = c.bg) }
        Row(Modifier.align(Alignment.BottomEnd).padding(OrbitSpace.xxs), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Icon(Ph.PlayFill, null, Modifier.size(11.dp), tint = OrbitBone)
            Text(LaunchWords.number(post.viewCount), color = OrbitBone, style = OrbitText.meta.copy(shadow = overVideoShadow()))
        }
    }
}

/** How far and how long. The number is the server's own count, never a guess. */
@Composable
private fun ReachCard(
    rooms: List<LaunchRoom>, ready: Boolean, failed: Boolean, stop: String?, plan: LaunchPlan, country: String?, videos: Int,
    onRetry: () -> Unit, onFar: (Boolean) -> Unit, onDays: (Int) -> Unit
) {
    val c = OrbitTheme.colors
    PromoteCard("How far and how long") {
        Column(Modifier.fillMaxWidth().padding(top = OrbitSpace.sm).clip(RoundedCornerShape(OrbitRadius.compact)).background(c.bg).heightIn(min = 104.dp).padding(OrbitSpace.md), verticalArrangement = Arrangement.Center) {
            val n = PromoteForm.people(rooms, plan.days, plan.everywhere)
            when {
                stop != null -> Text(stop, color = c.clay, style = OrbitText.body)
                videos == 0 -> Text("Choose a video to see who it could reach.", color = c.muted, style = OrbitText.body)
                ready -> {
                    Text(if (n == 0) "Nobody yet" else LaunchWords.number(n), color = c.ink, style = OrbitText.display.merge(OrbitType.tabular))
                    Text(PromoteForm.counted(n, plan.days, videos), color = c.muted, style = OrbitText.body, modifier = Modifier.padding(top = OrbitSpace.xxs))
                }
                failed -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)) {
                    Text("Couldn't count who it could reach.", color = c.muted, style = OrbitText.body, modifier = Modifier.weight(1f))
                    OrbitButton("Try again", role = ButtonRole.Quiet, size = ButtonSize.Small, onClick = onRetry)
                }
                else -> OrbitLoader(Modifier.align(Alignment.CenterHorizontally))
            }
        }
        if (country != null) Column(Modifier.padding(top = OrbitSpace.sm)) {
            SheetOption("Everywhere", plan.everywhere) { onFar(true) }
            SheetOption(LaunchWords.place(country), !plan.everywhere) { onFar(false) }
        }
        Row(Modifier.fillMaxWidth().padding(top = OrbitSpace.md), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("It is out for", color = c.ink, style = OrbitText.body)
            Text(LaunchWords.days(plan.days), color = c.ink, style = OrbitText.name.merge(OrbitType.tabular))
        }
        Slider(
            value = plan.days.toFloat(), onValueChange = { onDays(it.roundToInt().coerceIn(1, 7)) }, valueRange = 1f..7f, steps = 5,
            modifier = Modifier.semantics { contentDescription = "Days it is out" },
            colors = SliderDefaults.colors(thumbColor = c.ink, activeTrackColor = c.ink, inactiveTrackColor = c.line, activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent)
        )
    }
}

@Composable
private fun PreviewCard(enabled: Boolean, onOpen: () -> Unit) {
    val c = OrbitTheme.colors
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(OrbitRadius.input)).background(c.raised).border(1.dp, c.line, RoundedCornerShape(OrbitRadius.input))
            .noRippleClickable(enabled = enabled, role = Role.Button, onClick = onOpen).heightIn(min = 56.dp).padding(horizontal = OrbitSpace.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(vertical = OrbitSpace.sm)) {
            Text("Preview", color = c.ink, style = OrbitText.section)
            Text("How it looks in Discover", color = c.muted, style = OrbitText.label)
        }
        Icon(Ph.CaretRightBold, null, Modifier.size(OrbitIcon.small), tint = c.muted)
    }
}

@Composable
private fun SendBar(enabled: Boolean, busy: Boolean, videos: Int, onSend: () -> Unit) {
    val c = OrbitTheme.colors
    Column(Modifier.fillMaxWidth().background(c.raised), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
        if (large()) OrbitButton("Send for review", Modifier.padding(horizontal = OrbitSpace.xl, vertical = OrbitSpace.sm).fillMaxWidth(), ButtonRole.Signal, ButtonSize.Large, enabled = enabled, busy = busy, onClick = onSend)
        else Row(Modifier.padding(horizontal = OrbitSpace.xl, vertical = OrbitSpace.sm).column(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.md)) {
            Column(Modifier.weight(1f)) {
                Text("Free", color = c.ink, style = OrbitText.section)
                Text(PromoteForm.videosWord(videos), color = c.muted, style = OrbitText.label)
            }
            OrbitButton("Send for review", Modifier.width(IntrinsicSize.Max), ButtonRole.Signal, ButtonSize.Large, enabled = enabled, busy = busy, onClick = onSend)
        }
    }
}

@Composable
private fun PriceLine(label: String, value: String) {
    val c = OrbitTheme.colors
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = c.muted, style = OrbitText.body)
        Text(value, color = c.ink, style = OrbitText.body.merge(OrbitType.tabular))
    }
}

@Composable
private fun PromoteSent(count: Int, goal: PromoteGoal, plan: LaunchPlan, country: String?, onMine: () -> Unit, onAgain: () -> Unit) {
    val c = OrbitTheme.colors
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = OrbitSpace.xl, vertical = 64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(56.dp).clip(CircleShape).background(c.signal), contentAlignment = Alignment.Center) { Icon(Ph.CheckBold, null, Modifier.size(OrbitIcon.bar), tint = c.onSignal) }
        Text("Sent for review", color = c.ink, style = OrbitText.title, modifier = Modifier.padding(top = OrbitSpace.md, bottom = OrbitSpace.xs).semantics { heading() })
        Text(
            "${PromoteForm.videosWord(count)} \u00B7 ${goal.title}\n${LaunchWords.days(plan.days)} \u00B7 ${if (plan.everywhere) "Everywhere" else LaunchWords.place(country)}\nIt goes out once a person has looked at it.",
            color = c.muted, style = OrbitText.body, textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(OrbitSpace.xl))
        OrbitButton("See it under Mine", Modifier.column(OrbitFrame.buttonMax), ButtonRole.Signal, ButtonSize.Large, onClick = onMine)
        Spacer(Modifier.height(OrbitSpace.xs))
        OrbitButton("Send another", Modifier.column(OrbitFrame.buttonMax), ButtonRole.Quiet, ButtonSize.Large, onClick = onAgain)
    }
}

@Composable
private fun PromoteDashboard(modifier: Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val mine = Launches.mine
    val c = OrbitTheme.colors
    PromoteList(modifier) {
        when {
            mine == null && Launches.failed -> OfflineState({ scope.launch { Launches.refresh(context) } })
            mine == null -> Box(Modifier.fillMaxWidth().padding(OrbitSpace.xl), contentAlignment = Alignment.Center) { OrbitLoader() }
            mine.isEmpty() -> EmptyState("Nothing to show yet", "Promote a video, and what it reaches shows up here.", icon = Ph.TargetBold)
            else -> {
                val dash = PromoteForm.dashboard(mine)
                PromoteCard("What they reached") {
                    Column(Modifier.padding(top = OrbitSpace.sm)) {
                        PriceLine("People", LaunchWords.number(dash.people))
                        PriceLine("Profile visits", LaunchWords.number(dash.visits))
                        PriceLine("New followers", LaunchWords.number(dash.follows))
                        PriceLine("Likes", LaunchWords.number(dash.likes))
                    }
                    Text("All your promotions together", color = c.muted, style = OrbitText.label, modifier = Modifier.padding(top = OrbitSpace.xs))
                }
                PromoteCard("People by day") {
                    val top = dash.daily.max().coerceAtLeast(1)
                    Row(Modifier.fillMaxWidth().padding(top = OrbitSpace.md), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs), verticalAlignment = Alignment.Bottom) {
                        dash.daily.forEachIndexed { i, n ->
                            Column(Modifier.weight(1f).semantics(mergeDescendants = true) { contentDescription = "Day ${i + 1}, ${LaunchWords.number(n)}" }, horizontalAlignment = Alignment.CenterHorizontally) {
                                if (n > 0) Text(LaunchWords.number(n), color = c.ink, style = OrbitText.meta.merge(OrbitType.tabular), maxLines = 1, softWrap = false)
                                Box(Modifier.fillMaxWidth().height((112f * n / top).dp.coerceAtLeast(4.dp)).clip(RoundedCornerShape(OrbitRadius.compact)).background(if (n > 0) c.ink else c.line))
                                Text("${i + 1}", color = c.muted, style = OrbitText.meta, modifier = Modifier.padding(top = OrbitSpace.xs))
                            }
                        }
                    }
                    Text("Day 1 is the first day a video was out", color = c.muted, style = OrbitText.label, modifier = Modifier.padding(top = OrbitSpace.xs))
                }
            }
        }
    }
}

@Composable
private fun PromoteMine(modifier: Modifier, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val mine = Launches.mine
    val c = OrbitTheme.colors
    PromoteList(modifier) {
        when {
            mine == null && Launches.failed -> OfflineState({ scope.launch { Launches.refresh(context) } })
            mine == null -> Box(Modifier.fillMaxWidth().padding(OrbitSpace.xl), contentAlignment = Alignment.Center) { OrbitLoader() }
            mine.isEmpty() -> EmptyState("No promotions yet", "Create one, and it shows up here while it is reviewed and after it goes out.", icon = Ph.TargetBold)
            else -> PromoteCard("Your promotions") {
                mine.forEach { l ->
                    Row(
                        Modifier.fillMaxWidth().padding(top = OrbitSpace.sm).noRippleClickable(role = Role.Button) { onOpen(l.id) },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)
                    ) {
                        Box(Modifier.size(48.dp, 64.dp).clip(RoundedCornerShape(OrbitRadius.compact)).background(c.ink.copy(alpha = OrbitAlpha.wash))) {
                            l.post.videoUrl?.let { VideoThumb(it, Modifier.fillMaxSize(), l.post.coverMs) }
                        }
                        Column(Modifier.weight(1f)) {
                            Text(LaunchWords.name(l.post), color = c.ink, style = OrbitText.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(l.goal.label, color = c.muted, style = OrbitText.label)
                            Text("${LaunchWords.number(l.people)} ${if (l.people == 1) "person" else "people"}", color = c.muted, style = OrbitText.label)
                        }
                        val active = l.state == LaunchState.Run
                        Text(
                            PromoteForm.status(l), color = c.ink, style = OrbitText.meta,
                            modifier = Modifier.clip(RoundedCornerShape(OrbitRadius.pill)).background(if (active) c.signal else c.ink.copy(alpha = OrbitAlpha.fill)).padding(horizontal = OrbitSpace.xs, vertical = OrbitSpace.xxs)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PromoteSheetFrame(title: String, onClose: () -> Unit, doneLabel: String = "Done", doneEnabled: Boolean = true, onDone: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val c = OrbitTheme.colors
    Box(Modifier.fillMaxSize().background(OrbitVoid.copy(alpha = OrbitAlpha.control)).noRippleClickable(onClick = onClose)) {
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(max = 720.dp).clip(RoundedCornerShape(topStart = OrbitRadius.sheet, topEnd = OrbitRadius.sheet)).background(c.bg)
                .noRippleClickable(onClick = {})
        ) {
            Row(Modifier.fillMaxWidth().padding(start = OrbitSpace.xl, end = OrbitSpace.md, top = OrbitSpace.md, bottom = OrbitSpace.xs), verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = c.ink, style = OrbitText.section, modifier = Modifier.weight(1f).semantics { heading() })
                OrbitIconButton(Ph.XBold, "Close", onClick = onClose)
            }
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = OrbitSpace.xl, vertical = OrbitSpace.xs), content = content)
            Box(Modifier.fillMaxWidth().padding(OrbitSpace.xl)) {
                OrbitButton(doneLabel, Modifier.fillMaxWidth(), ButtonRole.Signal, ButtonSize.Large, enabled = doneEnabled, onClick = onDone ?: onClose)
            }
        }
    }
}

@Composable
private fun SheetOption(label: String, on: Boolean, onClick: () -> Unit) {
    val c = OrbitTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).noRippleClickable(role = Role.RadioButton, onClick = onClick).semantics { selected = on },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, color = c.ink, style = OrbitText.body)
        RadioMark(on)
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
}

@Composable
private fun FeedPreview(post: FeedPost?, handle: String, button: String?) {
    Box(Modifier.fillMaxWidth().padding(horizontal = OrbitSpace.xl).aspectRatio(9f / 15f).clip(RoundedCornerShape(OrbitRadius.input)).background(OrbitVoid)) {
        post?.videoUrl?.let { VideoThumb(it, Modifier.fillMaxSize(), post.coverMs) }
        Text("Discover", color = OrbitBone, style = OrbitText.name, modifier = Modifier.align(Alignment.TopCenter).padding(top = OrbitSpace.md))
        Icon(Ph.HeartFill, null, Modifier.align(Alignment.BottomEnd).padding(end = OrbitSpace.md, bottom = 116.dp).size(26.dp), tint = OrbitBone)
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(OrbitSpace.md), verticalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
            Text("@$handle", color = OrbitBone, style = OrbitText.name)
            Text(post?.let { LaunchWords.name(it) } ?: "Your video", color = OrbitBone, style = OrbitText.body, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("Promoted", color = OrbitBone, style = OrbitText.meta)
            if (button != null) Row(
                Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(OrbitRadius.compact)).background(OrbitSignal).padding(horizontal = OrbitSpace.sm),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(button, color = OrbitVoid, style = OrbitText.name)
                Icon(Ph.CaretRightBold, null, Modifier.size(OrbitIcon.small), tint = OrbitVoid)
            }
        }
    }
}
