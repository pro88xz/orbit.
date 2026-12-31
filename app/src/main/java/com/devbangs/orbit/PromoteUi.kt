package com.devbangs.orbit

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import kotlin.math.absoluteValue
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

private val Soft = OrbitBone.copy(alpha = OrbitAlpha.soft)
private val Hair = OrbitBone.copy(alpha = OrbitAlpha.line)

/** What can go further: everybody has to be able to see it already. The most watched first. */
internal fun sendable(videos: List<FeedPost>): List<FeedPost> =
    videos.filter { it.id != null && it.videoUrl != null && it.status == "published" && it.visibility == "public" && !it.removedByOrbit }.sortedByDescending { it.viewCount }

/** Sending a video further, from choosing it to what came of it. One route, and its own way back through the pages. */
@Composable
internal fun PromoteScreen(state: OrbitState) {
    val context = LocalContext.current
    // Still drawn while it moves away, when there is no page left.
    var at by remember { mutableStateOf(state.promoting.lastOrNull() ?: PromoteAt.Deck) }
    state.promoting.lastOrNull()?.let { if (it != at) at = it }
    fun back() { state.promoting = if (at is PromoteAt.Sent) emptyList() else state.promoting.dropLast(1) }
    fun open(next: PromoteAt) { state.promoting += next }
    var tab by remember { mutableIntStateOf(if (at == PromoteAt.Past) 1 else 0) }
    remember { state.launchPlan = LaunchPlan(); true }
    BackHandler(enabled = state.promoting.isNotEmpty()) { back() }
    LaunchedEffect(Unit) {
        Launches.refresh(context)
        if (!state.yourOrbitReady) runCatching { SupabaseApi.fetchYourOrbit(context) }.getOrNull()?.let { state.yourOrbitPosts = it; state.yourOrbitReady = true }
    }
    val reduced = rememberReducedMotion()
    AnimatedContent(at, Modifier.fillMaxSize(), {
        val come = fadeIn(tween(OrbitMotion.ROUTE_MS, easing = OrbitMotion.easeOut))
        (if (reduced) come else come + scaleIn(tween(OrbitMotion.MEDIA_MS, easing = OrbitMotion.easeOut), 1.04f)) togetherWith fadeOut(tween(OrbitMotion.COMPONENT_MS))
    }, label = "promote") { page ->
        when (page) {
            PromoteAt.Deck, PromoteAt.Past -> PromoteHome(state, tab, { tab = it }, ::back, { open(PromoteAt.Results(it)) }) { open(PromoteAt.Look(it)) }
            is PromoteAt.Aim -> AimPage(state, page.post, ::back, onOut = { state.promoting = state.promoting.dropLast(1) + PromoteAt.Results(it) }) { open(PromoteAt.Look(page.post)) }
            is PromoteAt.Look -> LookPage(state, page.post, ::back) { id -> state.promoting = state.promoting.filter { it == PromoteAt.Deck } + PromoteAt.Sent(id) }
            is PromoteAt.Sent -> SentPage(page.launch, onSee = { state.promoting = state.promoting.dropLast(1) + PromoteAt.Results(page.launch) }) { state.promoting = emptyList() }
            is PromoteAt.Results -> ResultsPage(page.launch, ::back) { post -> state.launchPlan = LaunchPlan(); open(PromoteAt.Aim(post)) }
        }
    }
}

/** A page filled with the colour of the video it is about. */
@Composable
private fun SkyPage(tint: VideoTint, toTheEdge: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val deep by animateColorAsState(tint.deep, tween(OrbitMotion.MEDIA_MS), label = "deep")
    val glow by animateColorAsState(tint.glow, tween(OrbitMotion.MEDIA_MS), label = "glow")
    Column(Modifier.fillMaxSize().videoSky { VideoTint(deep, glow) }.windowInsetsPadding(if (toTheEdge) WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal) else WindowInsets.safeDrawing), horizontalAlignment = Alignment.CenterHorizontally, content = content)
}

/** The one large number of a page. It is a picture as much as a word, so it keeps its size when letters are set large, and gives way when it gets long. */
@Composable
private fun OneNumber(n: Int, modifier: Modifier = Modifier, style: TextStyle = OrbitText.reach, before: String = "") {
    val rolling by animateIntAsState(n, tween(if (rememberReducedMotion()) 0 else OrbitMotion.MEDIA_MS, easing = OrbitMotion.easeOut), label = "number")
    val final = before + LaunchWords.number(n)
    val by = if (final.length <= 4) 1f else 4f / final.length + 0.12f
    val density = LocalDensity.current
    fun fixed(v: androidx.compose.ui.unit.TextUnit) = with(density) { (v.value * by).dp.toSp() }
    val size = style.copy(fontSize = fixed(style.fontSize), lineHeight = fixed(style.lineHeight), letterSpacing = fixed(style.letterSpacing))
    Text(before + LaunchWords.number(rolling), color = OrbitBone, style = size.merge(OrbitType.tabular), maxLines = 1, softWrap = false, modifier = modifier.clearAndSetSemantics { contentDescription = final })
}

// The front door: make one, see what came of them, and your account

private const val SOON = "Coming soon"

/** A goal, and whether Orbit can really run it. The rest are shown, and say they are coming. */
private class Aim(val icon: androidx.compose.ui.graphics.vector.ImageVector, val title: String, val what: String, val works: Boolean = false)

private val Aims = listOf(
    "Boost account" to listOf(Aim(Ph.PlayFill, "More video views", "Put your video in front of more people", true), Aim(Ph.HeartBold, "More likes and comments", "Reach people likely to join in")),
    "Get sales" to listOf(Aim(Ph.GlobeBold, "More engaged visits", "Drive quality traffic to your website"), Aim(Ph.LinkBold, "More app installs", "Send people to your app's store page")),
    "Boost LIVE" to listOf(Aim(Ph.VideoCameraBold, "More LIVE viewers", "Bring people in while you are live")),
    "Get leads" to listOf(Aim(Ph.ChatCircleBold, "More messages", "Get people to write to you"), Aim(Ph.FileTextBold, "More sign-ups", "Collect details from a form")),
)

private val Actions = listOf("Learn more", "Shop now", "Download", "Sign up", "Contact us")

@Composable
private fun PromoteHome(state: OrbitState, tab: Int, onTab: (Int) -> Unit, onBack: () -> Unit, onOpen: (String) -> Unit, onLook: (FeedPost) -> Unit) {
    val videos = remember(state.yourOrbitPosts) { sendable(state.yourOrbitPosts) }
    // The page takes its colour from the video, the first one chosen.
    var picked by remember { mutableStateOf<List<String>>(emptyList()) }
    val face = videos.firstOrNull { it.key in picked } ?: videos.firstOrNull()
    SkyPage(face?.let { rememberTint(it) } ?: VideoTint.None) {
        OrbitTopBar("Promote", onBack)
        OrbitTabs(listOf("Create", "Dashboard", "Mine"), tab, gap = OrbitSpace.xl) { onTab(it) }
        when {
            tab == 1 -> Dashboard(Modifier.weight(1f), onOpen)
            tab == 2 -> Mine(Modifier.weight(1f))
            videos.isEmpty() -> Box(Modifier.weight(1f)) {
                CenteredState {
                    if (!state.yourOrbitReady) OrbitLoader()
                    else EmptyState("Nothing to send yet", "Post a video everyone can see, and it can go further.", "Create", { state.promoting = emptyList(); state.createOpen = true }, icon = Ph.TargetBold)
                }
            }
            else -> CreateTab(state, videos, picked.ifEmpty { listOf(videos.first().key) }, { picked = it }, Modifier.weight(1f), onOpen, onLook)
        }
    }
}

@Composable
private fun CreateTab(state: OrbitState, videos: List<FeedPost>, picked: List<String>, onPicked: (List<String>) -> Unit, modifier: Modifier, onOpen: (String) -> Unit, onLook: (FeedPost) -> Unit) {
    val context = LocalContext.current
    var group by remember { mutableIntStateOf(0) }
    var aimed by remember { mutableIntStateOf(0) }
    var link by remember { mutableStateOf("") }
    var action by remember { mutableStateOf(Actions.first()) }
    var editing by remember { mutableStateOf<String?>(null) }
    val aim = Aims[group].second[aimed]
    val here = videos.firstOrNull { it.key in picked } ?: videos.first()
    var room by remember(here.key) { mutableStateOf<LaunchRoom?>(null) }
    var failed by remember(here.key) { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(here.key, tick, Net.returns) {
        val got = LaunchApi.room(context, here)
        if (got?.on != null) Launches.refresh(context)
        if (got != null) room = got
        failed = got == null && room == null
    }
    val plan = state.launchPlan
    val split = room?.here != null
    val n = room?.count(plan.days, plan.everywhere || !split) ?: 0
    val running = Launches.of(here)
    val stop = LaunchWords.blocked(room?.blocked) ?: if ((room?.busy ?: 0) >= 2) "Two of your videos are already out." else null
    val soon = !aim.works

    Column(modifier.verticalScroll(rememberScrollState()).column().padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.sm), verticalArrangement = Arrangement.spacedBy(OrbitSpace.sm)) {
        Card("Choose your goal") {
            GoalTabs(Aims.map { it.first }, group) { group = it; aimed = 0 }
            Spacer(Modifier.height(OrbitSpace.xs))
            Aims[group].second.forEachIndexed { i, a -> GoalRow(a.icon, a.title, if (a.works) a.what else "${a.what}. $SOON", i == aimed) { aimed = i } }
        }
        Card("Which one goes further?") {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
                videos.forEach { post ->
                    val on = post.key == here.key
                    Box(
                        Modifier.size(104.dp, 156.dp).clip(RoundedCornerShape(OrbitRadius.input)).background(OrbitVoid)
                            .border(2.dp, if (on) OrbitSignal else Color.Transparent, RoundedCornerShape(OrbitRadius.input))
                            .noRippleClickable(role = Role.Button) { onPicked(listOf(post.key)) }
                            .semantics { contentDescription = LaunchWords.name(post) + ", ${post.viewCount} views" + if (on) ", chosen" else "" }
                    ) {
                        post.videoUrl?.let { VideoThumb(it, Modifier.fillMaxSize(), post.coverMs) }
                        Text(LaunchWords.number(post.viewCount) + if (post.viewCount == 1) " view" else " views", color = OrbitBone, style = OrbitText.label.copy(shadow = overVideoShadow()), modifier = Modifier.align(Alignment.BottomStart).padding(OrbitSpace.xs))
                    }
                }
            }
            Text(LaunchWords.name(here), color = Soft, style = OrbitText.body, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = OrbitSpace.xs))
        }
        Card("Destination link", "Edit", { editing = "link" }) {
            Text(link.ifBlank { "Add your website or store link" }, color = if (link.isBlank()) Soft else OrbitBone, style = OrbitText.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(SOON, color = Soft, style = OrbitText.meta)
        }
        Card("Call to action", "Edit", { editing = "action" }) {
            Text(action, color = OrbitBone, style = OrbitText.body)
            Text(SOON, color = Soft, style = OrbitText.meta)
        }
        Card("Budget and duration") {
            MenuRow("Daily budget", "Free today", null)
            val days = listOf(1, 3, 5, 7)
            Chips(days.map { LaunchWords.days(it) }, days.indexOf(plan.days)) { state.launchPlan = plan.copy(days = days[it]) }
        }
        Card("Audience") {
            if (split) Chips(listOf(LaunchWords.place(room?.country), "Everywhere"), if (plan.everywhere) 1 else 0) { state.launchPlan = plan.copy(everywhere = it == 1) }
            else Text("Everywhere", color = OrbitBone, style = OrbitText.body)
            MenuRow("Age, gender and interests", SOON) { Notice.show(SOON) }
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.sm),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.md)
    ) {
        Column(Modifier.weight(1f)) {
            Text(if (soon) "-" else "Free", color = OrbitBone, style = OrbitText.section)
            Text(
                when {
                    !aim.works -> "This goal is coming soon"
                    running != null -> "This one is already out"
                    failed -> "Couldn't reach Orbit"
                    stop != null -> stop
                    room == null -> "Counting..."
                    n == 0 -> "Nobody new to reach yet"
                    else -> "Can reach ${LaunchWords.number(n)} ${if (n == 1) "person" else "people"}"
                }, color = Soft, style = OrbitText.label, maxLines = 2
            )
        }
        // A set width: left to itself the button takes the whole row and squeezes the words beside it.
        OrbitButton(
            if (soon) "Start" else if (running != null) "Results" else if (failed) "Retry" else "Start", Modifier.width(140.dp), ButtonRole.Signal, ButtonSize.Large,
            enabled = !soon && (running != null || failed || (room != null && stop == null))
        ) {
            when {
                running != null -> onOpen(running.id)
                failed -> { failed = false; tick++ }
                else -> { state.launchPlan = plan.copy(goal = LaunchGoal.Views, everywhere = plan.everywhere || !split); onLook(here) }
            }
        }
    }
    editing?.let { what ->
        AlertDialog(
            onDismissRequest = { editing = null }, containerColor = OrbitVoid,
            title = { Text(if (what == "link") "Destination link" else "Call to action", color = OrbitBone, style = OrbitText.section) },
            text = {
                if (what == "link") androidx.compose.material3.OutlinedTextField(link, { link = it.take(300) }, singleLine = true, textStyle = OrbitText.body.copy(color = OrbitBone), placeholder = { Text("https://", color = Soft) })
                else Column { Actions.forEach { a -> MenuRow(a, if (a == action) "Chosen" else "") { action = a; editing = null } } }
            },
            confirmButton = { TextButton(onClick = { editing = null }) { Text("Done", color = OrbitSignal, style = OrbitText.name) } }
        )
    }
}

@Composable
private fun Card(title: String, side: String? = null, onSide: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(OrbitRadius.sheet)).background(OrbitVoid.copy(alpha = OrbitAlpha.control)).padding(OrbitSpace.md)
) {
    Row(Modifier.fillMaxWidth().padding(bottom = OrbitSpace.sm), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = OrbitBone, style = OrbitText.section, modifier = Modifier.weight(1f).semantics { heading() })
        if (side != null) Text(side, color = Soft, style = OrbitText.body, modifier = if (onSide == null) Modifier else Modifier.noRippleClickable(role = Role.Button, onClick = onSide).padding(start = OrbitSpace.md))
    }
    content()
}

@Composable
private fun GoalRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, what: String, on: Boolean, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 56.dp).noRippleClickable(role = Role.RadioButton, onClick = onClick).semantics(mergeDescendants = true) { selected = on },
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)
) {
    Icon(icon, null, Modifier.size(24.dp), tint = if (on) OrbitSignal else OrbitBone)
    Column(Modifier.weight(1f)) {
        Text(title, color = OrbitBone, style = OrbitText.name)
        Text(what, color = Soft, style = OrbitText.label)
    }
    Box(Modifier.size(22.dp).border(2.dp, if (on) OrbitSignal else Hair, CircleShape), contentAlignment = Alignment.Center) {
        if (on) Box(Modifier.size(10.dp).clip(CircleShape).background(OrbitSignal))
    }
}

@Composable
private fun MenuRow(title: String, side: String, onClick: (() -> Unit)?) = Row(
    Modifier.fillMaxWidth().heightIn(min = 48.dp).then(if (onClick == null) Modifier else Modifier.noRippleClickable(role = Role.Button, onClick = onClick)).semantics(mergeDescendants = true) {},
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)
) {
    Text(title, color = OrbitBone, style = OrbitText.name, modifier = Modifier.weight(1f))
    Text(side, color = Soft, style = OrbitText.label)
    if (onClick != null) Icon(Ph.CaretRightBold, null, Modifier.size(16.dp), tint = Soft)
}

@Composable
private fun Chips(words: List<String>, chosen: Int, onChoose: (Int) -> Unit) = Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
    words.forEachIndexed { i, word ->
        Box(
            Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(OrbitRadius.compact)).background(OrbitBone.copy(alpha = OrbitAlpha.wash))
                .border(1.dp, if (i == chosen) OrbitSignal else Color.Transparent, RoundedCornerShape(OrbitRadius.compact))
                .noRippleClickable(role = Role.Button) { onChoose(i) }.padding(horizontal = OrbitSpace.sm),
            contentAlignment = Alignment.Center
        ) { Text(word, color = if (i == chosen) OrbitSignal else OrbitBone, style = OrbitText.name) }
    }
}

/** All the goals in sight at once: each gets room by the length of its name. */
@Composable
private fun GoalTabs(words: List<String>, chosen: Int, onChoose: (Int) -> Unit) = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
    words.forEachIndexed { i, word ->
        Box(
            Modifier.weight(word.length.toFloat()).heightIn(min = 40.dp).clip(RoundedCornerShape(OrbitRadius.compact)).background(OrbitBone.copy(alpha = OrbitAlpha.wash))
                .border(1.dp, if (i == chosen) OrbitSignal else Color.Transparent, RoundedCornerShape(OrbitRadius.compact))
                .noRippleClickable(role = Role.Button) { onChoose(i) }.padding(horizontal = 2.dp),
            contentAlignment = Alignment.Center
        ) { Text(word, color = if (i == chosen) OrbitSignal else OrbitBone, style = OrbitText.label.copy(fontSize = 12.sp), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }
    }
}

@Composable
private fun Mine(modifier: Modifier) = Column(modifier.verticalScroll(rememberScrollState()).column().padding(OrbitSpace.gutter), verticalArrangement = Arrangement.spacedBy(OrbitSpace.sm)) {
    @Composable fun rows(vararg names: String) = names.forEach { MenuRow(it, SOON) { Notice.show(SOON) } }
    Card("Your account") { rows("Payment", "Ad credit", "Discount vouchers", "Beneficiary and payer") }
    Card("Success Centre") { rows("Missions and rewards") }
    Card("Academy") { rows("Tips and support") }
    Card("Other functions") { rows("Requests", "Assistant", "Transactions", "Invoices") }
}

@Composable
private fun Dashboard(modifier: Modifier, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var filter by remember { mutableIntStateOf(0) }
    var kind by remember { mutableIntStateOf(0) }
    val mine = Launches.mine
    val all = mine.orEmpty()
    val shown = all.filter { when (filter) { 1 -> it.state == LaunchState.Check; 2 -> it.state == LaunchState.Run; 3 -> !it.state.out; else -> true } }
    Column(modifier.verticalScroll(rememberScrollState()).column().padding(OrbitSpace.gutter), verticalArrangement = Arrangement.spacedBy(OrbitSpace.sm)) {
        if (mine == null && Launches.failed) OfflineState({ scope.launch { Launches.refresh(context) } }, OrbitBone, Soft)
        Card("Results overview", "All time") {
            Chips(listOf("Video", "LIVE"), kind) { kind = it }
            Spacer(Modifier.height(OrbitSpace.sm))
            val live = kind == 1
            fun value(n: Int) = if (live) "-" else if (mine == null) "..." else LaunchWords.number(n)
            listOf(
                "Ad cost" to if (live) "-" else "Free", "People reached" to value(all.sumOf { it.people }),
                "New followers" to value(all.sumOf { it.follows }), "Profile views" to value(all.sumOf { it.visits }),
                "Likes" to value(all.sumOf { it.likes }), "Landing page views" to "-"
            ).chunked(2).forEach { two ->
                Row(Modifier.fillMaxWidth().padding(bottom = OrbitSpace.xs), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
                    two.forEach { (what, n) ->
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(OrbitRadius.input)).background(OrbitBone.copy(alpha = OrbitAlpha.wash)).padding(OrbitSpace.sm).semantics(mergeDescendants = true) {}) {
                            Text(what, color = Soft, style = OrbitText.label)
                            Text(n, color = OrbitBone, style = OrbitText.display.merge(OrbitType.tabular))
                        }
                    }
                }
            }
            if (live) Text("LIVE promotion is coming soon", color = Soft, style = OrbitText.label)
        }
        Card("Order history") {
            Chips(listOf("All", "Under review", "Active", "Completed"), filter) { filter = it }
            if (shown.isEmpty()) Text("No orders here yet.", color = Soft, style = OrbitText.body, modifier = Modifier.padding(top = OrbitSpace.sm))
            shown.forEach { l ->
                Row(
                    Modifier.fillMaxWidth().noRippleClickable(role = Role.Button) { onOpen(l.id) }.padding(top = OrbitSpace.sm),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)
                ) {
                    Box(Modifier.size(48.dp, 64.dp).clip(RoundedCornerShape(OrbitRadius.compact)).background(OrbitBone.copy(alpha = OrbitAlpha.wash))) { l.post.videoUrl?.let { VideoThumb(it, Modifier.fillMaxSize(), l.post.coverMs) } }
                    Column(Modifier.weight(1f)) {
                        Text(LaunchWords.name(l.post), color = OrbitBone, style = OrbitText.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(LaunchWords.state(l), color = Soft, style = OrbitText.body)
                    }
                    if (l.day > 0) Column(horizontalAlignment = Alignment.End) {
                        Text("+" + LaunchWords.number(l.gained), color = OrbitBone, style = OrbitText.section.merge(OrbitType.tabular))
                        Text(l.goal.counted(l.gained), color = Soft, style = OrbitText.meta)
                    }
                }
            }
        }
    }
}

// How far, how long, and what it asks for

@Composable
private fun AimPage(state: OrbitState, post: FeedPost, onBack: () -> Unit, onOut: (String) -> Unit, onNext: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var room by remember(post.key) { mutableStateOf<LaunchRoom?>(null) }
    var failed by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(post.key, tick, Net.returns) {
        val got = LaunchApi.room(context, post)
        // It went out from another phone, or an answer got lost on the way here.
        got?.on?.let { Launches.refresh(context); if (Launches.find(it) != null) return@LaunchedEffect onOut(it) }
        if (got != null) room = got
        failed = got == null && room == null
    }
    val zoom = remember { Animatable(if (state.launchPlan.everywhere) 1f else 0f) }
    fun far(everywhere: Boolean) { state.launchPlan = state.launchPlan.copy(everywhere = everywhere); scope.launch { zoom.animateTo(if (everywhere) 1f else 0f, tween(OrbitMotion.MEDIA_MS, easing = OrbitMotion.easeOut)) } }
    AimView(
        post, post.videoUrl?.let { url -> rememberThumb(url, post.coverMs) }, rememberTint(post), room, failed, state.launchPlan, { zoom.value }, onBack, onRetry = { failed = false; tick++ },
        onPlan = { next -> if (next.everywhere != state.launchPlan.everywhere) far(next.everywhere) else state.launchPlan = next },
        onPull = { by -> scope.launch { zoom.snapTo((zoom.value + by).coerceIn(0f, 1f)); if ((zoom.value > 0.5f) != state.launchPlan.everywhere) state.launchPlan = state.launchPlan.copy(everywhere = zoom.value > 0.5f) } },
        onLetGo = { far(zoom.value > 0.5f) }, onNext = onNext
    )
}

@Composable
internal fun AimView(
    post: FeedPost, picture: android.graphics.Bitmap?, tint: VideoTint, room: LaunchRoom?, failed: Boolean, plan: LaunchPlan, zoom: () -> Float,
    onBack: () -> Unit, onRetry: () -> Unit, onPlan: (LaunchPlan) -> Unit, onPull: (Float) -> Unit, onLetGo: () -> Unit, onNext: () -> Unit
) = SkyPage(tint) {
    OrbitTopBar(LaunchWords.name(post), onBack)
    val stop = LaunchWords.blocked(room?.blocked) ?: if ((room?.busy ?: 0) >= 2) "Two of your videos are already out. Wait for one to finish." else null
    if (failed || stop != null) {
        CenteredState {
            if (failed) ErrorState("Couldn't reach Orbit", "It has to count who your video can reach first.", ink = OrbitBone, mute = Soft, onRetry = onRetry)
            else EmptyState("Not this one, not now", stop!!, "Back", onBack, ink = OrbitBone, mute = Soft, icon = Ph.TargetBold)
        }
        return@SkyPage
    }
    val split = room?.here != null
    fun counted(days: Int): MapPeople { val all = room?.count(days, true) ?: 0; val here = if (split) room.count(days, false) else all; return MapPeople(here, all - here) }
    val everyone = counted(7); val lit = counted(plan.days)
    val n = if (plan.everywhere || !split) lit.all else lit.here

    val beside = orbitWindow.size.width > orbitWindow.size.height && orbitWindow.size.width >= 560.dp
    @Composable fun Number(modifier: Modifier = Modifier, tight: Boolean = false) {
        // Nought is said in words. As the largest thing on the page it would only look broken.
        val words: @Composable (Modifier) -> Unit = { Text(LaunchWords.reach(n, plan.days), it, color = if (n > 0) OrbitBone else Soft, style = if (n > 0) OrbitText.section else OrbitText.body, textAlign = if (tight && beside) TextAlign.Start else TextAlign.Center) }
        val number: @Composable () -> Unit = { if (n > 0) OneNumber(n, style = if (tight) OrbitText.poster else OrbitText.reach) else Text("Nobody yet", color = OrbitBone, style = OrbitText.display) }
        if (room == null) Box(modifier.height(if (tight) 80.dp else 112.dp), contentAlignment = Alignment.Center) { OrbitLoader() }
        // On its side a phone has no height to spare, so the words stand next to the number.
        else if (tight && beside) Row(modifier.padding(horizontal = OrbitSpace.sm), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)) { number(); words(Modifier.weight(1f, fill = false)) }
        else Column(modifier.padding(horizontal = OrbitSpace.xl).heightIn(min = if (tight) 80.dp else 112.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) { number(); words(Modifier) }
    }
    @Composable fun Map(side: Dp) = LaunchMap(
        picture, everyone, lit, split, zoom,
        Modifier.size(side).semantics { contentDescription = "$n ${if (n == 1) "person" else "people"}, ${if (plan.everywhere || !split) "everywhere" else LaunchWords.place(room.country)}" },
        waves = room != null, onPull = if (split) onPull else null, onLetGo = onLetGo
    )
    @Composable fun Far(modifier: Modifier = Modifier, tight: Boolean = false) = Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        if (!tight) Text(
            when {
                everyone.each > 1 -> "Each dot is about ${everyone.each} people"
                everyone.all == 0 -> if (split) "Pull the green dot to go further" else "Everyone on Orbit"
                split -> "Each dot is one person. Pull the green one"
                else -> "Each dot is one person"
            }, color = Soft, style = OrbitText.label, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = OrbitSpace.gutter)
        )
        if (split) OrbitTabs(listOf(LaunchWords.place(room.country), "Everywhere"), if (plan.everywhere) 1 else 0, gap = OrbitSpace.xl) { onPlan(plan.copy(everywhere = it == 1)) }
        else Spacer(Modifier.height(OrbitSpace.sm))
    }
    val next: @Composable (Modifier) -> Unit = { OrbitButton("See how it looks", it, ButtonRole.Signal, ButtonSize.Large, enabled = room != null, onClick = onNext) }

    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        val tall = maxHeight; val across = maxWidth
        if (beside) Row(Modifier.fillMaxSize().padding(horizontal = OrbitSpace.gutter), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) { Map(min(tall - OrbitSpace.md, OrbitMap.most)) }
            Column(Modifier.weight(1f).widthIn(max = OrbitFrame.columnMax).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                val tight = tall < 320.dp
                Number(tight = tight); Far(tight = tight); Dials(plan, tight, onPlan); next(Modifier.padding(top = if (tight) OrbitSpace.xxs else OrbitSpace.sm).column(OrbitFrame.buttonMax))
            }
        } else {
            // The map gets whatever the words leave. When that is too little, with very large letters, the page scrolls instead.
            var words by remember { mutableIntStateOf(0) }
            val density = LocalDensity.current
            val tight = tall < 400.dp
            val side = (tall - with(density) { words.toDp() }).coerceIn(if (tight) OrbitMap.least * 0.75f else OrbitMap.least, min(OrbitMap.most, across - OrbitSpace.md * 2))
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = tall), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceEvenly) {
                var a by remember { mutableIntStateOf(0) }; var b by remember { mutableIntStateOf(0) }
                Number(Modifier.onSizeChanged { a = it.height; words = a + b }, tight); Map(side); Far(Modifier.onSizeChanged { b = it.height; words = a + b }, tight)
            }
        }
    }
    if (!beside) {
        Dials(plan, false, onPlan)
        next(Modifier.padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.md).column(OrbitFrame.buttonMax))
    }
}

/** Two things to set, side by side: how long it is out, and what it asks people for. */
@Composable
private fun Dials(plan: LaunchPlan, tight: Boolean, onPlan: (LaunchPlan) -> Unit) = Row(
    Modifier.column().background(OrbitVoid.copy(alpha = OrbitAlpha.shade)).drawBehind {
        val line = 1.dp.toPx()
        drawLine(Hair, Offset(0f, 0f), Offset(size.width, 0f), line); drawLine(Hair, Offset(0f, size.height), Offset(size.width, size.height), line)
        drawLine(Hair, Offset(size.width / 2f, 0f), Offset(size.width / 2f, size.height), line)
    }, verticalAlignment = Alignment.CenterVertically
) {
    DayRuler(plan.days, tight) { onPlan(plan.copy(days = it)) }
    Dial(
        plan.goal.label, "It asks people to", tight,
        Modifier.noRippleClickable(onClickLabel = "Change", role = Role.Button) { onPlan(plan.copy(goal = LaunchGoal.entries[(plan.goal.ordinal + 1) % LaunchGoal.entries.size])) }
    ) {
        Row(Modifier.height(OrbitSpace.xl), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs), verticalAlignment = Alignment.Bottom) {
            LaunchGoal.entries.forEach { Box(Modifier.size(OrbitSpace.xs).clip(CircleShape).background(if (it == plan.goal) OrbitSignal else OrbitBone.copy(alpha = OrbitAlpha.off))) }
        }
    }
}

@Composable
private fun RowScope.Dial(value: String, what: String, tight: Boolean, modifier: Modifier, under: @Composable () -> Unit) = Column(
    Modifier.weight(1f).then(modifier).padding(vertical = if (tight) OrbitSpace.xxs else OrbitSpace.sm, horizontal = OrbitSpace.xs), horizontalAlignment = Alignment.CenterHorizontally
) {
    Text(what, color = Soft, style = OrbitText.meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(value, color = OrbitBone, style = OrbitText.section, maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
    under()
}

/** One to seven days. Slide along it, tap a mark, or use the volume of a screen reader. */
@Composable
private fun RowScope.DayRuler(days: Int, tight: Boolean, onDays: (Int) -> Unit) {
    val haptic = LocalHapticFeedback.current
    val now by rememberUpdatedState(days)
    val set by rememberUpdatedState(onDays)
    fun at(x: Float, width: Int) { val d = (x / width * 7).toInt().coerceIn(0, 6) + 1; if (d != now) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); set(d) } }
    Dial(
        LaunchWords.days(days), "It is out for", tight,
        Modifier.pointerInput(Unit) { detectTapGestures { at(it.x, size.width) } }.pointerInput(Unit) { detectHorizontalDragGestures { change, _ -> change.consume(); at(change.position.x, size.width) } }
            .clearAndSetSemantics {
                contentDescription = "How long it is out: ${LaunchWords.days(days)}"
                progressBarRangeInfo = ProgressBarRangeInfo(days.toFloat(), 1f..7f, 5)
                setProgress { set(it.roundToInt().coerceIn(1, 7)); true }
            }
    ) {
        val spot by animateFloatAsState(days.toFloat(), OrbitMotion.component(), label = "days")
        Box(Modifier.fillMaxWidth().height(OrbitSpace.xl).drawBehind {
            val step = size.width / 7
            for (d in 1..7) {
                val x = step * (d - 0.5f)
                val on = 1f - (spot - d).absoluteValue.coerceAtMost(1f)
                val high = (12 + 12 * on).dp.toPx()
                drawLine(if (on > 0.5f) OrbitSignal else OrbitBone.copy(alpha = OrbitAlpha.off), Offset(x, size.height), Offset(x, size.height - high + 2.dp.toPx()), (2 + on).dp.toPx(), StrokeCap.Round)
            }
        })
    }
}

// How people will see it, and sending it

/** A launched video has reached somebody once it has played for two seconds. One that never started, on a weak signal, has not. */
@Composable
internal fun LaunchMeter(launch: () -> String?, player: () -> androidx.media3.common.Player?, onSeen: (String) -> Unit) {
    val showing by rememberUpdatedState(launch)
    val playing by rememberUpdatedState(player)
    val seen by rememberUpdatedState(onSeen)
    LaunchedEffect(Unit) {
        snapshotFlow { showing() }.collectLatest { id ->
            if (id == null) return@collectLatest
            var ms = 0
            while (ms < 2_000) { delay(250); if (playing()?.isPlaying == true) ms += 250 }
            seen(id)
        }
    }
}

/** On your own video, outside Discover, while it is being checked or is out: where it stands, and the way to what came of it. */
@Composable
internal fun OwnLaunchLine(state: OrbitState, post: FeedPost, modifier: Modifier = Modifier) {
    val launch = Launches.of(post) ?: return
    Row(
        modifier.heightIn(min = 44.dp).noRippleClickable(onClickLabel = "See what came of it", role = Role.Button) { state.promote(PromoteAt.Deck, PromoteAt.Results(launch.id)); state.profilePlayerPosts = emptyList(); state.profilePlayerKey = null },
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        OverVideoIcon(Ph.TargetBold, OrbitBone, Modifier.size(14.dp))
        Text(if (launch.state == LaunchState.Check) "Promote: being checked" else "You're promoting this. ${LaunchWords.state(launch)}", color = OrbitBone, style = OrbitText.label.copy(shadow = overVideoShadow()), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The button a launched video carries. Looking at who made it counts as a visit. */
@Composable
internal fun LaunchAsk(state: OrbitState, post: FeedPost) {
    val context = LocalContext.current
    val words = post.launchGoal.button ?: return
    if (post.launchGoal == LaunchGoal.Follows && post.handle in state.following) return
    OrbitButton(words, role = ButtonRole.Solid, size = ButtonSize.Small) {
        if (post.launchGoal == LaunchGoal.Visits) state.openMaker(context, post)
        else { state.following.add(post.handle); Notice.show("Following ${post.handle}") }
    }
}

@Composable
private fun LookPage(state: OrbitState, post: FeedPost, onBack: () -> Unit, onSent: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    LookView(post, state.launchPlan, Launches.homeCountry, busy, onBack) {
        if (busy) return@LookView
        busy = true
        scope.launch {
            val got = LaunchApi.start(context, post, state.launchPlan)
            if (got.got != null) { Launches.refresh(context); onSent(got.got) } else { busy = false; Notice.show(got.refusal ?: "Something went wrong. Try again.") }
        }
    }
}

@Composable
internal fun LookView(post: FeedPost, plan: LaunchPlan, country: String?, busy: Boolean, onBack: () -> Unit, onLaunch: () -> Unit) {
    val place = if (plan.everywhere) "Everywhere" else LaunchWords.place(country)
    @Composable fun Preview(modifier: Modifier) = Box(modifier.background(OrbitVoid)) {
        post.videoUrl?.let { VideoThumb(it, Modifier.fillMaxSize(), post.coverMs) }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to OrbitVoid.copy(alpha = OrbitAlpha.control), 0.25f to Color.Transparent, 0.5f to Color.Transparent, 1f to OrbitVoid.copy(alpha = OrbitAlpha.panel))))
        // A picture of the feed, so nothing on it answers to a tap or is read out as a button.
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = OrbitSpace.gutter, end = OrbitFrame.feedActions, bottom = OrbitSpace.xl)
                .clearAndSetSemantics { contentDescription = "In the feed it says: Promoted by ${post.handle}" + (plan.goal.button?.let { ", with a $it button" } ?: "") }
        ) {
            WhyLine(post.copy(launchId = "preview"), Modifier.closeSet(OrbitText.label.lineHeight)) {}
            Text(post.handle, color = OrbitBone, style = OrbitText.name.copy(shadow = overVideoShadow()), modifier = Modifier.padding(top = OrbitSpace.xxs))
            if (post.description.isNotBlank()) Text(post.description, color = OrbitBone, style = OrbitText.body.copy(shadow = overVideoShadow()), maxLines = 2, overflow = TextOverflow.Ellipsis)
            plan.goal.button?.let { OrbitButton(it, role = ButtonRole.Solid, size = ButtonSize.Small) {} }
        }
        Column(Modifier.align(Alignment.BottomEnd).padding(end = OrbitSpace.md, bottom = OrbitSpace.xl).clearAndSetSemantics {}, verticalArrangement = Arrangement.spacedBy(OrbitSpace.lg)) {
            listOf(Ph.HeartFill, Ph.ChatCircleFill, Ph.PaperPlaneTiltFill, Ph.BookmarkSimpleFill).forEach { OverVideoIcon(it, OrbitBone, Modifier.size(OrbitIcon.feed)) }
        }
    }
    @Composable fun Panel(modifier: Modifier) = Column(modifier.padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.md), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Free", color = OrbitBone, style = OrbitText.display, modifier = Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.End) {
                Text(place, color = OrbitBone, style = OrbitText.name)
                Text(LaunchWords.days(plan.days), color = Soft, style = OrbitText.body)
            }
        }
        HoldButton("Hold to launch", "Keep holding", busy, Modifier.padding(vertical = OrbitSpace.sm).column(OrbitFrame.buttonMax), onLaunch)
        Text("Somebody at Orbit looks at it first. You can stop it at any time.", color = Soft, style = OrbitText.label, textAlign = TextAlign.Center)
    }
    if (orbitWindow.rail) Row(Modifier.fillMaxSize().background(OrbitVoid).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) { OrbitTopBar("How people see it", onBack); Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Panel(Modifier.verticalScroll(rememberScrollState()).column(OrbitFrame.buttonMax + OrbitSpace.gutter * 2)) } }
        Preview(Modifier.fillMaxHeight().padding(OrbitSpace.sm).width(min(orbitWindow.size.height * OrbitFrame.upright, orbitWindow.size.width * 0.45f)).clip(RoundedCornerShape(OrbitRadius.sheet)))
    } else Column(Modifier.fillMaxSize().background(OrbitVoid)) {
        Box(Modifier.weight(1f).clip(RoundedCornerShape(bottomStart = OrbitRadius.sheet, bottomEnd = OrbitRadius.sheet))) {
            Preview(Modifier.fillMaxSize())
            OrbitTopBar("How people see it", onBack, Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)))
        }
        Panel(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)))
    }
}

/** For something that can't happen by accident: it fills while a finger stays on it. A screen reader presses it once. */
@Composable
internal fun HoldButton(label: String, holding: String, busy: Boolean, modifier: Modifier = Modifier, onDone: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val fill = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var held by remember { mutableStateOf(false) }
    val done by rememberUpdatedState(onDone)
    val works by rememberUpdatedState(!busy)
    val paint = buttonPaint(ButtonRole.Signal, OrbitTheme.colors)
    LaunchedEffect(busy) { if (!busy) fill.snapTo(0f) }
    Box(
        modifier.height(ButtonSize.Large.height).clip(RoundedCornerShape(OrbitRadius.pill)).background(paint.fill)
            .drawBehind { drawRect(OrbitBone, size = Size(size.width * fill.value, size.height)) }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown()
                    if (!works) return@awaitEachGesture
                    held = true
                    val run = scope.launch {
                        fill.animateTo(1f, tween(((1f - fill.value) * HOLD_MS).toInt(), easing = LinearEasing))
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        held = false; done()
                    }
                    waitForUpOrCancellation()
                    if (run.isActive) { run.cancel(); held = false; scope.launch { fill.animateTo(0f, OrbitMotion.component()) }; Notice.show("Keep your finger down to launch it") }
                }
            }
            .clearAndSetSemantics { contentDescription = label; role = Role.Button; onClick { if (works) done(); true } },
        contentAlignment = Alignment.Center
    ) {
        if (busy) OrbitBrokenRing(diameter = OrbitIcon.button, color = paint.ink)
        else Text(if (held) holding else label, color = paint.ink, style = ButtonSize.Large.text)
    }
}

internal const val HOLD_MS = 900

@Composable
private fun SentPage(id: String, onSee: () -> Unit, onDone: () -> Unit) {
    val launch = Launches.find(id)
    val tint = launch?.let { rememberTint(it.post) } ?: VideoTint.None
    val picture = launch?.let { it.post.videoUrl?.let { url -> rememberThumb(url, it.post.coverMs) } }
    // It starts as the video alone and the view draws back until the ring is there.
    val away = remember { Animatable(0f) }
    val reduced = rememberReducedMotion()
    LaunchedEffect(Unit) { if (reduced) away.snapTo(1f) else away.animateTo(1f, tween(1_600, easing = OrbitMotion.easeOut)) }
    SkyPage(tint) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            LaunchMap(picture, MapPeople(0, 0), MapPeople(0, 0), true, { away.value }, Modifier.size(min(min(maxWidth, maxHeight), OrbitMap.most)).graphicsLayer { val s = 1.9f - 0.9f * away.value; scaleX = s; scaleY = s })
        }
        Column(Modifier.padding(horizontal = OrbitSpace.xl).graphicsLayer { alpha = ((away.value - 0.5f) * 2f).coerceIn(0f, 1f) }, horizontalAlignment = Alignment.CenterHorizontally) {
            Text("On its way", color = OrbitBone, style = OrbitText.display, modifier = Modifier.semantics { heading() })
            Text("Somebody at Orbit looks at it first. It says so in your Inbox when it goes out.", color = Soft, style = OrbitText.body, textAlign = TextAlign.Center, modifier = Modifier.padding(top = OrbitSpace.xs).widthIn(max = OrbitFrame.buttonMax))
        }
        Column(Modifier.padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.md).column(OrbitFrame.buttonMax), verticalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
            OrbitButton("See how it's going", Modifier.fillMaxWidth(), ButtonRole.Solid, ButtonSize.Large, onClick = onSee)
            OrbitButton("Done", Modifier.fillMaxWidth(), ButtonRole.Quiet, ButtonSize.Large, onClick = onDone)
        }
    }
}

// What came of it

@Composable
private fun ResultsPage(id: String, onBack: () -> Unit, onAgain: (FeedPost) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val launch = Launches.find(id)
    var stopping by remember { mutableStateOf(false) }
    LaunchedEffect(id) { while (true) { Launches.refresh(context); delay(30_000) } }
    if (launch == null) {
        SkyPage(VideoTint.None) {
            OrbitTopBar("Promote", onBack)
            CenteredState { if (Launches.failed) OfflineState({ scope.launch { Launches.refresh(context) } }, OrbitBone, Soft) else if (Launches.mine == null) OrbitLoader() else EmptyState("It isn't here any more", "The video was deleted, and what came of it went with it.", "Back", onBack, ink = OrbitBone, mute = Soft) }
        }
        return
    }
    ResultsView(launch, launch.post.videoUrl?.let { url -> rememberThumb(url, launch.post.coverMs) }, rememberTint(launch.post), onBack, onStop = { stopping = true }) { onAgain(launch.post) }
    if (stopping) AlertDialog(
        onDismissRequest = { stopping = false }, containerColor = OrbitVoid,
        title = { Text(if (launch.state == LaunchState.Check) "Take it back?" else "Stop it here?", color = OrbitBone, style = OrbitText.section) },
        text = {
            Text(
                if (launch.state == LaunchState.Check) "Nobody has been shown it yet. You can send it again another time."
                else "It keeps what it gained: ${LaunchWords.number(launch.people)} ${LaunchGoal.Views.counted(launch.people)} reached. It can't go on from here, only start again.", color = Soft, style = OrbitText.body
            )
        },
        confirmButton = {
            TextButton(onClick = {
                stopping = false
                scope.launch {
                    val problem = LaunchApi.stop(context, id)
                    if (problem == null && launch.state == LaunchState.Check) onBack()
                    Launches.refresh(context); Notice.show(problem ?: if (launch.state == LaunchState.Check) "Taken back" else "Stopped")
                }
            }) { Text(if (launch.state == LaunchState.Check) "Take it back" else "Stop it", color = OrbitTheme.colors.clay, style = OrbitText.name) }
        },
        dismissButton = { TextButton(onClick = { stopping = false }) { Text("Leave it", color = OrbitBone, style = OrbitText.name) } }
    )
}

@Composable
internal fun ResultsView(l: Launch, picture: android.graphics.Bitmap?, tint: VideoTint, onBack: () -> Unit, onStop: () -> Unit, onAgain: () -> Unit) = SkyPage(tint, toTheEdge = true) {
    OrbitTopBar(LaunchWords.name(l.post), onBack)
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        val side = min(min(maxWidth - OrbitSpace.md * 2, maxHeight * 0.46f), OrbitMap.most).coerceAtLeast(OrbitMap.least)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            if (l.day > 0) {
                OneNumber(l.gained, before = "+")
                Text(l.goal.counted(l.gained), color = OrbitBone, style = OrbitText.section)
            }
            val met = MapPeople(l.people, 0)
            LaunchMap(picture, met, met, false, { 1f }, Modifier.padding(vertical = OrbitSpace.sm).size(side).semantics { contentDescription = "${l.people} ${LaunchGoal.Views.counted(l.people)} reached so far" }, waves = l.state == LaunchState.Run)
            Row(
                Modifier.clip(RoundedCornerShape(OrbitRadius.pill)).background(OrbitVoid.copy(alpha = OrbitAlpha.control)).padding(horizontal = OrbitSpace.md, vertical = OrbitSpace.xs),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)
            ) {
                Box(Modifier.size(OrbitSpace.xs).clip(CircleShape).background(if (l.state == LaunchState.Run) OrbitSignal else OrbitBone))
                Text(LaunchWords.state(l), color = OrbitBone, style = OrbitText.label)
            }
            Column(
                // Black all the way down, also when there is little to say.
                Modifier.padding(top = OrbitSpace.lg).column().drawBehind { drawRect(OrbitVoid, Offset(0f, size.height - 1f), Size(size.width, 2_000.dp.toPx())) }
                    .clip(RoundedCornerShape(topStart = OrbitRadius.sheet, topEnd = OrbitRadius.sheet)).background(OrbitVoid).padding(OrbitSpace.gutter).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)),
                verticalArrangement = Arrangement.spacedBy(OrbitSpace.xl)
            ) {
                ResultsWords(l)
                if (l.day > 0) {
                    DayChart(l)
                    WhatCame(l)
                    if (l.places.isNotEmpty()) Places(l)
                }
                Part("What you chose") {
                    Text("${LaunchWords.days(l.days)}, ${LaunchWords.place(l.country).let { if (l.country == null) "everywhere" else it }}. It asked people to ${l.goal.label.replaceFirstChar { it.lowercase() }}.", color = Soft, style = OrbitText.body)
                }
                if (l.state.out) OrbitButton(if (l.state == LaunchState.Check) "Take it back" else "Stop it", Modifier.fillMaxWidth(), ButtonRole.Remove, ButtonSize.Large, onClick = onStop)
                else if (LaunchWords.canGoAgain(l)) OrbitButton("Launch it again", Modifier.fillMaxWidth(), ButtonRole.Signal, ButtonSize.Large, onClick = onAgain)
            }
        }
    }
}

@Composable
private fun Part(title: String, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth()) {
    Text(title, color = OrbitBone, style = OrbitText.section, modifier = Modifier.padding(bottom = OrbitSpace.xs).semantics { heading() })
    content()
}

/** What there is to say before the numbers, or instead of them. */
@Composable
private fun ResultsWords(l: Launch) {
    val (title, body) = when (l.state) {
        LaunchState.Check -> "Somebody is looking at it" to "It goes out as soon as they have. Your Inbox says when."
        LaunchState.Refused -> "Why not" to LaunchWords.refused(l.why) + (if (l.note.isBlank()) "" else " " + l.note) + "\n\nYour video stays where it is, and this doesn't count against you."
        LaunchState.Stopped -> if (l.why == "video") "It ended early" to "Promote stops when a video is hidden or taken down, or its account is private or paused." else return
        LaunchState.Run -> if (l.people == 0) "It is out there" to "The first people will show up here." else return
        LaunchState.Done -> if (l.people == 0) "It reached nobody new" to "Few people were around on those days. It costs nothing to try again." else return
    }
    Part(title) { Text(body, color = Soft, style = OrbitText.body) }
}

/** People it reached each day on top of what the video did by itself. Tap a day to read it. */
@Composable
private fun DayChart(l: Launch) = Part("Day by day") {
    var chosen by remember(l.id, l.day) { mutableIntStateOf(l.day) }
    val top = l.byDay.indices.maxOfOrNull { l.byDay[it] + l.ownByDay.getOrElse(it) { 0 } }?.coerceAtLeast(1) ?: 1
    fun own(d: Int) = l.ownByDay.getOrElse(d - 1) { 0 }
    fun sent(d: Int) = l.byDay.getOrElse(d - 1) { 0 }
    fun says(d: Int) = "Day $d: ${sent(d)} ${LaunchGoal.Views.counted(sent(d))} from Promote, ${own(d)} ${if (own(d) == 1) "view" else "views"} by itself"
    Text(says(chosen), color = Soft, style = OrbitText.body.merge(OrbitType.tabular), modifier = Modifier.padding(bottom = OrbitSpace.sm))
    Row(Modifier.fillMaxWidth().height(144.dp), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs), verticalAlignment = Alignment.Bottom) {
        for (d in 1..l.days) {
            val came = d <= l.day
            Column(
                Modifier.weight(1f).fillMaxHeight().then(if (came) Modifier.noFeedbackClickable(says(d)) { chosen = d } else Modifier).semantics { if (came) contentDescription = says(d) },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.Bottom)
            ) {
                val bar = Modifier.widthIn(max = 40.dp).fillMaxWidth()
                val quiet = if (came && d != chosen) OrbitAlpha.muted else 1f
                // Shares of the height that is left when the day's name and the gaps are taken off. The empty share stands on top.
                val rest = 1f - (sent(d) + own(d)).toFloat() / top
                if (rest > 0.001f) Spacer(Modifier.weight(rest))
                if (sent(d) > 0) Box(bar.weight(sent(d).toFloat() / top + 0.001f).clip(RoundedCornerShape(OrbitSpace.xxs)).background(OrbitSignal.copy(alpha = quiet)))
                if (own(d) > 0) Box(bar.weight(own(d).toFloat() / top + 0.001f).clip(RoundedCornerShape(OrbitSpace.xxs)).background(OrbitBone.copy(alpha = OrbitAlpha.off)))
                if (sent(d) + own(d) == 0) Box(bar.height(OrbitSpace.xxs).clip(RoundedCornerShape(OrbitSpace.xxs)).background(OrbitBone.copy(alpha = OrbitAlpha.line)))
                Text("$d", color = if (d == chosen) OrbitBone else Soft, style = OrbitText.meta.merge(OrbitType.tabular))
            }
        }
    }
    Row(Modifier.padding(top = OrbitSpace.xs), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.md)) {
        Key(OrbitSignal, "From Promote"); Key(OrbitBone.copy(alpha = OrbitAlpha.off), "By itself")
    }
}

@Composable
private fun Key(color: Color, words: String) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
    Box(Modifier.size(OrbitSpace.sm).clip(RoundedCornerShape(OrbitSpace.xxs)).background(color))
    Text(words, color = Soft, style = OrbitText.label)
}

@Composable
private fun WhatCame(l: Launch) = Part("What came of it") {
    val all = listOf(l.people to if (l.people == 1) "person reached" else "people reached", l.visits to LaunchGoal.Visits.counted(l.visits), l.follows to LaunchGoal.Follows.counted(l.follows), l.likes to if (l.likes == 1) "like" else "likes")
    all.chunked(2).forEach { two ->
        Row(Modifier.fillMaxWidth().padding(bottom = OrbitSpace.sm)) {
            two.forEach { (n, what) ->
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                    Text(LaunchWords.number(n), color = OrbitBone, style = OrbitText.display.merge(OrbitType.tabular))
                    Text(what, color = Soft, style = OrbitText.body)
                }
            }
        }
    }
}

@Composable
private fun Places(l: Launch) = Part("Where they are") {
    val all = l.places.sumOf { it.second }.coerceAtLeast(1)
    if (l.places.all { it.first == null }) { Text("Too few people in any one country to name it.", color = Soft, style = OrbitText.body); return@Part }
    l.places.forEach { (country, n) ->
        val share = n.toFloat() / all
        Row(
            Modifier.fillMaxWidth().padding(bottom = OrbitSpace.xxs).heightIn(min = 44.dp).clip(RoundedCornerShape(OrbitRadius.input)).background(OrbitBone.copy(alpha = OrbitAlpha.wash))
                .drawBehind { drawRect(OrbitBone.copy(alpha = OrbitAlpha.edge), size = Size(size.width * share, size.height)) }.padding(horizontal = OrbitSpace.sm).semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(if (country == null) "Elsewhere" else LaunchWords.place(country), color = OrbitBone, style = OrbitText.name, modifier = Modifier.weight(1f))
            Text("${(share * 100).roundToInt()}%", color = OrbitBone, style = OrbitText.name.merge(OrbitType.tabular))
        }
    }
}
