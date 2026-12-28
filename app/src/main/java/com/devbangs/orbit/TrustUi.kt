package com.devbangs.orbit

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Filled for the main step, outlined for the other, Clay for what cannot be undone. */
@Composable
internal fun TrustButton(text: String, modifier: Modifier = Modifier, filled: Boolean = true, danger: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) = OrbitButton(
    text, modifier, when { filled -> if (danger) ButtonRole.Danger else ButtonRole.Solid; danger -> ButtonRole.Remove; else -> ButtonRole.Outline }, ButtonSize.Large, enabled = enabled, onClick = onClick
)

@Composable
internal fun TrustField(value: String, hint: String, max: Int, modifier: Modifier = Modifier, lines: Int = 1, onValue: (String) -> Unit) =
    OrbitField(value, { onValue(it.take(max)) }, hint, modifier.fillMaxWidth(), lines = if (lines == 1) 1 else 8, minLines = lines)

/** The top bar every page here shares. */
@Composable
internal fun TrustPage(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    val c = OrbitTheme.colors
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(c.bg).clearOfEdges()) {
        OrbitTopBar(title, onBack)
        content()
    }
}

/** Pick a reason, add a line if you like, done. It ends by offering to block, which is what most people want next. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReportSheet(state: OrbitState, target: ReportTarget, onClose: () -> Unit) {
    val context = LocalContext.current
    val c = OrbitTheme.colors
    val scope = rememberCoroutineScope()
    var reason by remember { mutableStateOf<ReportReason?>(null) }
    var details by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var sent by remember { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = c.panel,
        shape = RoundedCornerShape(topStart = OrbitRadius.sheet, topEnd = OrbitRadius.sheet), dragHandle = null
    ) {
        ReportSteps(
            target, reason, details, sending, sent, blocked = SafetyStore.isBlocked(context, target.handle),
            onReason = { reason = it }, onDetails = { details = it },
            onSend = {
                val picked = reason ?: return@ReportSteps
                sending = true
                scope.launch {
                    val problem = TrustApi.report(context, target, picked, details)
                    sending = false
                    if (problem == null) sent = true else Notice.show(problem)
                }
            },
            onBlock = {
                SafetySync.setBlocked(context, state, target.handle, true)
                state.posts = state.posts.filter { !it.handle.equals(target.handle, true) }
                Notice.show("Blocked @${target.handle}")
                onClose()
            },
            onClose = onClose
        )
    }
}

@Composable
internal fun ReportSteps(
    target: ReportTarget, reason: ReportReason?, details: String, sending: Boolean, sent: Boolean, blocked: Boolean,
    onReason: (ReportReason?) -> Unit, onDetails: (String) -> Unit, onSend: () -> Unit, onBlock: () -> Unit, onClose: () -> Unit
) {
    val c = OrbitTheme.colors
    val context = LocalContext.current
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(OrbitSpace.gutter)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (reason != null && !sent) {
                Icon(Ph.ArrowLeftBold, "Back", tint = c.ink, modifier = Modifier.noRippleClickable { onReason(null) }.padding(end = OrbitSpace.sm).size(22.dp))
            }
            Text(
                when { sent -> "Report sent"; reason != null -> reason.label; target.kind == "person" -> "Report @${target.handle}"; else -> "Report this ${TrustWords.thing(target.kind)}" },
                color = c.ink, fontSize = OrbitType.section, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f)
            )
            Icon(Ph.XBold, "Close", tint = c.ink, modifier = Modifier.noRippleClickable(onClick = onClose).padding(4.dp).size(20.dp))
        }
        Spacer(Modifier.height(OrbitSpace.sm))
        when {
            sent -> {
                Text("A person will look at it, and we'll tell you what we decide. @${target.handle} won't know it was you.", color = c.muted, fontSize = OrbitType.body)
                Spacer(Modifier.height(OrbitSpace.lg))
                if (!blocked) {
                    TrustButton("Block @${target.handle}", Modifier.fillMaxWidth(), filled = false, danger = true, onClick = onBlock)
                    Spacer(Modifier.height(OrbitSpace.xs))
                }
                TrustButton("Done", Modifier.fillMaxWidth(), onClick = onClose)
            }
            reason == null -> ReportReason.entries.forEach { r ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = OrbitSpace.touch).noRippleClickable(role = Role.Button) { onReason(r) },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(r.label, color = c.ink, fontSize = OrbitType.body, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    Icon(Ph.CaretRightBold, null, tint = c.muted, modifier = Modifier.size(16.dp))
                }
            }
            else -> {
                if (reason == ReportReason.SelfHarm || reason == ReportReason.MinorSafety) {
                    Text("If someone is in danger right now, call your local emergency number first.", color = c.clay, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = OrbitSpace.sm))
                }
                TrustField(details, "Anything that helps us understand? Optional", 500, lines = 3, onValue = onDetails)
                Spacer(Modifier.height(OrbitSpace.md))
                TrustButton(if (sending) "Sending" else "Send report", Modifier.fillMaxWidth(), enabled = !sending, onClick = onSend)
                if (reason == ReportReason.MinorSafety) {
                    Spacer(Modifier.height(OrbitSpace.xs))
                    OrbitButton("How Orbit protects young people", Modifier.fillMaxWidth(), ButtonRole.Plain, icon = Ph.ArrowSquareOutBold) { OrbitWeb.open(context, OrbitWeb.CHILD_SAFETY) }
                }
            }
        }
    }
}

// Follower approval

/** Sits above notifications while anyone is waiting for an answer. */
@Composable
internal fun FollowRequestsRow(count: Int, first: String, onOpen: () -> Unit) {
    val c = OrbitTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).noRippleClickable(role = Role.Button, onClick = onOpen).padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.xs),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)
    ) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(c.accent), contentAlignment = Alignment.Center) {
            Icon(Ph.UserPlusBold, null, tint = c.onAccent, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f)) {
            Text("Follow requests", color = c.ink, fontSize = OrbitType.body, fontWeight = FontWeight.Bold)
            Text(if (count == 1) first else "$first and ${count - 1} more", color = c.muted, fontSize = OrbitType.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Ph.CaretRightBold, null, tint = c.muted, modifier = Modifier.size(16.dp))
    }
}

@Composable
internal fun FollowRequestsScreen(people: List<SocialPerson>, onProfile: (String) -> Unit, onAnswer: (SocialPerson, Boolean) -> Unit, onBack: () -> Unit) {
    val c = OrbitTheme.colors
    TrustPage("Follow requests", onBack) {
        if (people.isEmpty()) {
            EmptyState("No requests waiting", "When your account is private, people ask here before they can see your videos.")
            return@TrustPage
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = OrbitSpace.xl)) {
            items(people, key = { it.id }) { person ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.xs),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)
                ) {
                    Row(
                        Modifier.weight(1f).noRippleClickable(onClickLabel = "Open profile") { onProfile(person.username) },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)
                    ) {
                        PersonPhoto(person.username)
                        Column {
                            Text(person.username, color = c.ink, fontSize = OrbitType.body, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (person.displayName.isNotBlank()) Text(person.displayName, color = c.muted, fontSize = OrbitType.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    TrustButton("Accept") { onAnswer(person, true) }
                    Box(
                        Modifier.size(OrbitSpace.touch).noRippleClickable(role = Role.Button) { onAnswer(person, false) }, contentAlignment = Alignment.Center
                    ) { Icon(Ph.XBold, "Refuse ${person.username}", tint = c.muted, modifier = Modifier.size(20.dp)) }
                }
            }
        }
    }
}

@Composable
private fun PersonPhoto(handle: String) {
    val c = OrbitTheme.colors
    Box(Modifier.size(44.dp).clip(CircleShape).background(c.ink.copy(alpha = OrbitAlpha.wash)).border(1.dp, c.line, CircleShape), contentAlignment = Alignment.Center) {
        Text(handle.take(1).uppercase(), color = c.ink, fontSize = OrbitType.body, fontWeight = FontWeight.Bold)
        AvatarPhoto(handle, Modifier.fillMaxSize().clip(CircleShape))
    }
}

// Decisions about me

internal object TrustWords {
    /** What people call it. */
    fun thing(kind: String): String = when (kind) { "live_comment" -> "comment"; "live_ask" -> "question"; else -> kind }

    fun action(kind: String, action: String): String = when (action) {
        "remove" -> when (thing(kind)) { "comment" -> "Comment removed"; "question" -> "Question removed"; "live" -> "Live ended"; else -> "Video removed" }
        "warn" -> "Warning"
        "suspend" -> "Account paused"
        "age" -> "Date of birth"
        else -> "Decision"
    }

    fun appeal(p: Penalty): String? = when (p.appealStatus) {
        "open" -> "Your appeal is with a person. We aim to answer within 48 hours."
        "upheld" -> "Appeal answered: the decision stays." + p.appealNote.let { if (it.isBlank()) "" else " $it" }
        "overturned" -> "Appeal accepted. This was undone."
        else -> null
    }
}

@Composable
internal fun StandingScreen(onOpenVideo: (String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<Penalty>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(tick) {
        val loaded = TrustApi.standing(context)
        failed = loaded == null
        if (loaded != null) items = loaded
    }
    StandingPage(items, failed, onRetry = { failed = false; tick++ }, onOpenVideo, onAppeal = { p, text ->
        scope.launch {
            val problem = TrustApi.appeal(context, p.id, text)
            Notice.show(problem ?: "Appeal sent")
            tick++
        }
    }, onBack)
}

@Composable
internal fun StandingPage(items: List<Penalty>?, failed: Boolean, onRetry: () -> Unit, onOpenVideo: (String) -> Unit, onAppeal: (Penalty, String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val c = OrbitTheme.colors
    TrustPage("Account standing", onBack) {
        when {
            items == null && failed -> CenteredState { ErrorState("Couldn't load this", "Check your connection and try again.", onRetry = onRetry) }
            items == null -> SkeletonList("Loading account standing")
            items.isEmpty() -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = OrbitSpace.xxl)) {
                EmptyState("All good", "Nothing of yours has been removed and there are no warnings.", icon = Ph.CheckBold)
                SettingsPart("If that ever changes") {
                    FactRow(Ph.FileTextBold, "You see it here", "Which rule it was, the reason, and until when if something is paused."); Line()
                    FactRow(Ph.ScalesBold, "You can ask again", "A person looks once more. We aim to answer within 48 hours."); Line()
                    FactRow(Ph.UserBold, "Only you know", "Nobody else on Orbit sees your standing.")
                }
                SettingsPart("Good to know") { GoRow("Community guidelines", "What is welcome on Orbit and what isn't", Ph.UsersThreeBold, web = true) { OrbitWeb.open(context, OrbitWeb.GUIDELINES) } }
            }
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(OrbitSpace.gutter), verticalArrangement = Arrangement.spacedBy(OrbitSpace.sm)) {
                items(items, key = { it.id }) { p ->
                    var writing by remember(p.id) { mutableStateOf(false) }
                    var text by remember(p.id) { mutableStateOf("") }
                    TrustCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(TrustWords.action(p.kind, p.action), color = if (p.appealStatus == "overturned") c.muted else c.clay, fontSize = OrbitType.body, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            Text(InboxLogic.threadTime(p.createdAt, System.currentTimeMillis()), color = c.muted, fontSize = OrbitType.meta)
                        }
                        Labelled("Rule", p.rule.label)
                        if (p.note.isNotBlank()) Labelled("Why", p.note)
                        if (p.snapshot.isNotBlank()) Labelled(if (TrustWords.thing(p.kind) == "comment" || p.kind == "live_ask") "What you wrote" else "What it was", p.snapshot)
                        p.until?.let { Labelled("Until", InboxLogic.noticeTime(it, System.currentTimeMillis())) }
                        p.videoUrl?.let { url -> TrustButton("Watch it", Modifier.fillMaxWidth(), filled = false) { onOpenVideo(url) } }
                        val answer = TrustWords.appeal(p)
                        when {
                            answer != null -> Text(answer, color = c.ink, fontSize = OrbitType.label, fontWeight = FontWeight.SemiBold)
                            writing -> {
                                TrustField(text, "Tell us what we got wrong", 1000, lines = 3) { text = it }
                                TrustButton("Send appeal", Modifier.fillMaxWidth(), enabled = text.isNotBlank()) { onAppeal(p, text); writing = false }
                            }
                            else -> TrustButton("Ask a person to look again", Modifier.fillMaxWidth()) { writing = true }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrustCard(content: @Composable () -> Unit) {
    val c = OrbitTheme.colors
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(OrbitRadius.input)).background(c.ink.copy(alpha = OrbitAlpha.wash)).padding(OrbitSpace.md),
        verticalArrangement = Arrangement.spacedBy(OrbitSpace.sm)
    ) { content() }
}

@Composable
private fun Labelled(label: String, text: String) {
    val c = OrbitTheme.colors
    Column {
        Text(label, color = c.muted, fontSize = OrbitType.meta, fontWeight = FontWeight.SemiBold)
        Text(text, color = c.ink, fontSize = OrbitType.body)
    }
}

// Reviewing

@Composable
internal fun ReviewScreen(onOpenVideo: (String) -> Unit, onOpenLive: (LiveStream) -> Unit, onOpenProfile: (String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(0) }
    var queue by remember { mutableStateOf<List<ReviewItem>?>(null) }
    var appeals by remember { mutableStateOf<List<AppealItem>?>(null) }
    var launches by remember { mutableStateOf<List<Launch>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(tick) {
        val q = TrustApi.reviewQueue(context)
        val a = TrustApi.appeals(context)
        val l = LaunchApi.queue(context)
        failed = q == null || a == null || l == null
        if (q != null) queue = q
        if (a != null) appeals = a
        if (l != null) launches = l
    }
    ReviewPage(
        tab, queue, appeals, failed, onTab = { tab = it }, onRetry = { failed = false; tick++ }, onOpenVideo,
        onOpenLive = { id ->
            scope.launch {
                val live = LiveRepository.fetchStream(context, id)
                if (live?.live == true) onOpenLive(live) else Notice.show(if (live == null) "Couldn't open this live. It may be over." else "This live is over")
            }
        },
        onOpenProfile,
        onDecide = { item, action, rule, note, days ->
            scope.launch {
                val problem = TrustApi.decide(context, item, action, rule, note, days)
                if (problem == null) {
                    queue = queue?.filter { it.id != item.id || it.kind != item.kind }
                    Notice.show(if (action == "dismiss") "Closed. No rule broken." else "Done. They've been told why.")
                    // A removed video's file has to leave the public folder too.
                    if (action == "remove" && item.kind == "video") TrustApi.settleMedia(context)
                } else { Notice.show(problem); tick++ }
            }
        },
        onAnswer = { item, overturn, note ->
            scope.launch {
                val problem = TrustApi.answerAppeal(context, item.id, overturn, note)
                if (problem == null) {
                    appeals = appeals?.filter { it.id != item.id }
                    Notice.show(if (item.kind == "age") (if (overturn) "Corrected" else "First date kept") else if (overturn) "Undone" else "Decision kept")
                    if (overturn) TrustApi.settleMedia(context)
                } else { Notice.show(problem); tick++ }
            }
        },
        onBack, launches,
        onLaunch = { item, ok, rule, note ->
            scope.launch {
                val problem = LaunchApi.decide(context, item.id, ok, rule, note)
                if (problem == null) { launches = launches?.filter { it.id != item.id }; Notice.show(if (ok) "It is out. They've been told." else "Not promoted. They've been told why.") }
                else { Notice.show(problem); tick++ }
            }
        }
    )
}

@Composable
internal fun ReviewPage(
    tab: Int, queue: List<ReviewItem>?, appeals: List<AppealItem>?, failed: Boolean, onTab: (Int) -> Unit, onRetry: () -> Unit,
    onOpenVideo: (String) -> Unit, onOpenLive: (String) -> Unit, onOpenProfile: (String) -> Unit,
    onDecide: (ReviewItem, String, ReportReason, String, Int?) -> Unit, onAnswer: (AppealItem, Boolean, String) -> Unit, onBack: () -> Unit,
    launches: List<Launch>? = emptyList(), onLaunch: (Launch, Boolean, ReportReason, String) -> Unit = { _, _, _, _ -> }
) {
    val now = System.currentTimeMillis()
    TrustPage("Review", onBack) {
        Row(Modifier.padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.xs), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
            Pick("Reports ${queue?.size ?: ""}".trim(), tab == 0) { onTab(0) }
            Pick("Appeals ${appeals?.size ?: ""}".trim(), tab == 1) { onTab(1) }
            Pick("Promote ${launches?.size ?: ""}".trim(), tab == 2) { onTab(2) }
        }
        val waiting = when (tab) { 0 -> queue; 1 -> appeals; else -> launches }
        when {
            waiting == null && failed -> CenteredState { ErrorState("Couldn't load this", "Check your connection and try again.", onRetry = onRetry) }
            waiting == null -> SkeletonList("Loading reports")
            waiting.isEmpty() -> EmptyState(when (tab) { 0 -> "Nothing to review"; 1 -> "No appeals"; else -> "No videos waiting" }, "You're up to date.")
            tab == 0 -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(OrbitSpace.gutter), verticalArrangement = Arrangement.spacedBy(OrbitSpace.sm)) {
                items(queue.orEmpty(), key = { it.kind + it.id }) { item -> ReviewCard(item, now, onOpenVideo, onOpenLive, onOpenProfile, onDecide) }
            }
            tab == 2 -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(OrbitSpace.gutter), verticalArrangement = Arrangement.spacedBy(OrbitSpace.sm)) {
                items(launches.orEmpty(), key = { it.id }) { item -> LaunchReviewCard(item, now, onOpenVideo, onOpenProfile, onLaunch) }
            }
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(OrbitSpace.gutter), verticalArrangement = Arrangement.spacedBy(OrbitSpace.sm)) {
                items(appeals.orEmpty(), key = { it.id }) { item ->
                    var note by remember(item.id) { mutableStateOf("") }
                    TrustCard {
                        CardHead("@${item.subject}", TrustWords.action(item.kind, item.action), InboxLogic.threadTime(item.appealedAt, now), item.kind) { onOpenProfile(item.subject) }
                        val age = item.kind == "age"
                        if (!age) Labelled("Rule", item.rule.label)
                        if (item.note.isNotBlank()) Labelled("We said", item.note)
                        if (item.snapshot.isNotBlank()) Labelled(if (age) "Asks to correct" else "What it was", item.snapshot)
                        Labelled("They say", item.appeal)
                        item.videoUrl?.let { url -> TrustButton("Watch the video", Modifier.fillMaxWidth(), filled = false) { onOpenVideo(url) } }
                        // They are told which way it went. There is nothing to explain about an age.
                        if (!age) TrustField(note, "Your answer to them", 500) { note = it }
                        else Text("Look at their videos first. If you aren't sure, keep the first date.", color = OrbitTheme.colors.muted, fontSize = OrbitType.label)
                        Row(horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
                            TrustButton(if (age) "Correct it" else "Undo it", Modifier.weight(1f)) { onAnswer(item, true, note) }
                            TrustButton(if (age) "Keep first date" else "Keep it", Modifier.weight(1f), filled = false) { onAnswer(item, false, note) }
                        }
                    }
                }
            }
        }
    }
}

/** A video somebody wants to send further. A no needs a rule and a sentence, and is not a penalty. */
@Composable
private fun LaunchReviewCard(item: Launch, now: Long, onOpenVideo: (String) -> Unit, onOpenProfile: (String) -> Unit, onLaunch: (Launch, Boolean, ReportReason, String) -> Unit) {
    val c = OrbitTheme.colors
    var refusing by remember(item.id) { mutableStateOf(false) }
    var rule by remember(item.id) { mutableStateOf(ReportReason.NotOriginal) }
    var note by remember(item.id) { mutableStateOf("") }
    TrustCard {
        val past = if (item.pastActions == 0) "" else " · ${item.pastActions} before"
        CardHead("@${item.post.handle}", "Wants to promote a video$past", "", "video") { onOpenProfile(item.post.handle) }
        if (item.reports > 0) Text(if (item.reports == 1) "Somebody reported this video" else "${item.reports} people reported this video", color = c.clay, fontSize = OrbitType.label, fontWeight = FontWeight.SemiBold)
        if (item.post.description.isNotBlank()) Labelled("Caption", item.post.description)
        Labelled("Where and how long", "${LaunchWords.place(item.country)}, ${LaunchWords.days(item.days)}")
        item.post.videoUrl?.let { url -> TrustButton("Watch the video", Modifier.fillMaxWidth(), filled = false) { onOpenVideo(url) } }
        if (!refusing) {
            Row(horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
                TrustButton("Don't", Modifier.weight(1f), filled = false) { refusing = true }
                TrustButton("Promote it", Modifier.weight(1f)) { onLaunch(item, true, rule, "") }
            }
            return@TrustCard
        }
        Text("Why not?", color = c.muted, fontSize = OrbitType.meta, fontWeight = FontWeight.SemiBold)
        ReportReason.entries.forEach { r ->
            Row(Modifier.fillMaxWidth().heightIn(min = OrbitSpace.touch).noRippleClickable(role = Role.RadioButton) { rule = r }, verticalAlignment = Alignment.CenterVertically) {
                Text(r.label, color = c.ink, fontSize = OrbitType.label, fontWeight = if (r == rule) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.weight(1f))
                if (r == rule) Icon(Ph.CheckBold, "Chosen", tint = c.ink, modifier = Modifier.size(OrbitIcon.small))
            }
        }
        TrustField(note, "Why, in words they'll understand", 500, lines = 2) { note = it }
        Row(horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
            TrustButton("Back", Modifier.weight(1f), filled = false) { refusing = false }
            TrustButton("Don't promote it", Modifier.weight(1f), enabled = note.isNotBlank()) { onLaunch(item, false, rule, note) }
        }
    }
}

@Composable
private fun CardHead(name: String, what: String, time: String, kind: String, onOpen: () -> Unit) {
    val c = OrbitTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
        Icon(kindIcon(kind), kind, tint = c.ink, modifier = Modifier.size(18.dp))
        Column(Modifier.weight(1f).noRippleClickable(onClickLabel = "Open profile", onClick = onOpen)) {
            Text(name, color = c.ink, fontSize = OrbitType.body, fontWeight = FontWeight.Bold)
            Text(what, color = c.muted, fontSize = OrbitType.label)
        }
        Text(time, color = c.muted, fontSize = OrbitType.meta)
    }
}

private fun kindIcon(kind: String): ImageVector = when (kind) {
    "video" -> Ph.PlayCircleBold
    "comment", "live_comment" -> Ph.ChatCircleBold
    "live_ask" -> Ph.QuestionBold
    "live" -> Ph.VideoCameraBold
    "message" -> Ph.EnvelopeSimpleBold
    else -> Ph.UserBold
}

@Composable
private fun ReviewCard(
    item: ReviewItem, now: Long, onOpenVideo: (String) -> Unit, onOpenLive: (String) -> Unit, onOpenProfile: (String) -> Unit,
    onDecide: (ReviewItem, String, ReportReason, String, Int?) -> Unit
) {
    val c = OrbitTheme.colors
    var acting by remember { mutableStateOf(false) }
    var rule by remember { mutableStateOf(item.reasons.firstOrNull() ?: ReportReason.Other) }
    var note by remember { mutableStateOf("") }
    val urgent = item.reasons.any { it == ReportReason.MinorSafety || it == ReportReason.SelfHarm }
    TrustCard {
        val past = if (item.pastActions == 0) "" else " · ${item.pastActions} before"
        CardHead("@${item.subject}", "${if (item.reports == 1) "1 report" else "${item.reports} reports"} on a ${when (item.kind) { "live_comment" -> "comment in a live"; "live_ask" -> "question in a live"; else -> item.kind }}$past", InboxLogic.threadTime(item.firstAt, now), item.kind) { onOpenProfile(item.subject) }
        Text(item.reasons.joinToString(" · ") { it.label }, color = if (urgent) c.clay else c.ink, fontSize = OrbitType.label, fontWeight = FontWeight.SemiBold)
        if (item.snapshot.isNotBlank()) Labelled(when (item.kind) { "video" -> "Caption"; "live" -> "What it was"; else -> "What it says" }, item.snapshot)
        if (item.details.isNotEmpty()) Labelled("What people told us", item.details.joinToString("\n"))
        item.videoUrl?.let { url -> TrustButton("Watch the video", Modifier.fillMaxWidth(), filled = false) { onOpenVideo(url) } }
        if (item.kind == "live") TrustButton("Watch the live", Modifier.fillMaxWidth(), filled = false) { onOpenLive(item.id) }
        if (!acting) {
            Row(horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
                TrustButton("No rule broken", Modifier.weight(1f), filled = false) { onDecide(item, "dismiss", rule, "", null) }
                TrustButton("Act on it", Modifier.weight(1f)) { acting = true }
            }
            return@TrustCard
        }
        Text("Which rule?", color = c.muted, fontSize = OrbitType.meta, fontWeight = FontWeight.SemiBold)
        (item.reasons + ReportReason.entries).distinct().forEach { r ->
            Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).noRippleClickable(role = Role.RadioButton) { rule = r }, verticalAlignment = Alignment.CenterVertically) {
                Text(r.label, color = c.ink, fontSize = OrbitType.label, fontWeight = if (r == rule) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.weight(1f))
                if (r == rule) Icon(Ph.CheckBold, "Chosen", tint = c.ink, modifier = Modifier.size(16.dp))
            }
        }
        TrustField(note, "Why, in words they'll understand", 500, lines = 2) { note = it }
        // Everyone gets a reason. That is the point of doing this by hand.
        val ready = note.isNotBlank()
        val thing = TrustWords.thing(item.kind)
        if (thing == "video" || thing == "comment" || thing == "live" || thing == "question") {
            TrustButton(if (thing == "live") "End the live" else "Remove the $thing", Modifier.fillMaxWidth(), danger = true, enabled = ready) { onDecide(item, "remove", rule, note, null) }
        }
        TrustButton("Warn them", Modifier.fillMaxWidth(), filled = false, enabled = ready) { onDecide(item, "warn", rule, note, null) }
        Row(horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
            listOf(1 to "Pause 1 day", 7 to "7 days", 30 to "30 days").forEach { (days, label) ->
                TrustButton(label, Modifier.weight(if (days == 1) 1.5f else 1f), filled = false, danger = true, enabled = ready) { onDecide(item, "suspend", rule, note, days) }
            }
        }
    }
}

@Composable
private fun Pick(text: String, on: Boolean, onClick: () -> Unit) {
    val c = OrbitTheme.colors
    Text(
        text, color = if (on) c.onAccent else c.ink, fontSize = OrbitType.label, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(OrbitRadius.pill)).background(if (on) c.accent else c.ink.copy(alpha = OrbitAlpha.wash))
            .noRippleClickable(role = Role.Tab, onClick = onClick).padding(horizontal = 14.dp, vertical = 11.dp)
    )
}

// Leaving for good

@Composable
internal fun DeleteAccountScreen(handle: String, onDeleted: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var typed by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    DeleteAccountPage(handle, typed, busy, problem, onTyped = { typed = it; problem = null }, onDelete = {
        busy = true
        scope.launch {
            problem = TrustApi.deleteAccount(context, typed.trim())
            busy = false
            if (problem == null) onDeleted()
        }
    }, onBack = { if (!busy) onBack() })
}

@Composable
internal fun DeleteAccountPage(handle: String, typed: String, busy: Boolean, problem: String?, onTyped: (String) -> Unit, onDelete: () -> Unit, onBack: () -> Unit) {
    val c = OrbitTheme.colors
    TrustPage("Delete account", onBack) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(OrbitSpace.gutter), verticalArrangement = Arrangement.spacedBy(OrbitSpace.md)) {
            Text("This removes everything, for good", color = c.ink, fontSize = OrbitType.title, fontWeight = FontWeight.Bold)
            Text("There is no waiting period and nobody at Orbit can bring it back.", color = c.muted, fontSize = OrbitType.body)
            LocalContext.current.let { web -> Text("How deleting works", color = c.ink, style = OrbitText.name.copy(textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline), modifier = Modifier.heightIn(min = OrbitSpace.touch).noRippleClickable(role = Role.Button, onClickLabel = "Opens the web page") { OrbitWeb.open(web, OrbitWeb.DELETION) }.wrapContentHeight()) }
            TrustCard {
                listOf(
                    "Your profile, photo and username", "Every video you posted, and its comments", "Your comments, likes and saves",
                    "Your conversations, for the other person too", "Who you follow, and who follows you"
                ).forEach { Text(it, color = c.ink, fontSize = OrbitType.body) }
            }
            AnswerArea {
                Text("Type $handle to confirm", color = c.ink, style = OrbitText.label)
                TrustField(typed, handle, 40) { onTyped(it.trim()) }
                problem?.let { Text(it, color = c.clay, style = OrbitText.body) }
                TrustButton(if (busy) "Deleting" else "Delete my account", Modifier.fillMaxWidth(), danger = true, enabled = !busy && typed.equals(handle, true), onClick = onDelete)
            }
            TrustButton("Keep my account", Modifier.fillMaxWidth(), filled = false, enabled = !busy, onClick = onBack)
        }
    }
}
