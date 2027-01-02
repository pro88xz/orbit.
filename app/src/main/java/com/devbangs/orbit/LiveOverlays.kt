package com.devbangs.orbit

import androidx.compose.ui.semantics.Role
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.sin
import kotlin.random.Random

@Composable
internal fun LivePulseDot(active: Boolean, modifier: Modifier = Modifier) {
    val pulse by rememberLoop(0.45f, 1f, 900, back = true, label = "livePulse")
    Box(
        modifier
            .size(8.dp)
            .clip(CircleShape)
            .background(if (active) OrbitSignal.copy(alpha = pulse) else OrbitBone.copy(alpha = 0.35f))
    )
}

@Composable
internal fun LiveQualityDot(quality: LiveQuality, reconnecting: Boolean, modifier: Modifier = Modifier) {
    val color = when {
        reconnecting -> OrbitClay
        quality == LiveQuality.Excellent -> OrbitSignal
        quality == LiveQuality.Good -> OrbitBone
        quality == LiveQuality.Poor || quality == LiveQuality.Lost -> OrbitClay
        else -> OrbitBone.copy(alpha = 0.45f)
    }
    Box(modifier.size(8.dp).clip(CircleShape).background(color))
}

@Composable
internal fun LivePreviewBanner(
    visible: Boolean,
    message: String,
    onDismiss: () -> Unit,
    onRetry: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    if (!visible || message.isBlank()) return
    Row(
        modifier
            .clip(RoundedCornerShape(OrbitRadius.pill))
            .background(OrbitVoid.copy(alpha = 0.72f))
            .border(1.dp, OrbitBone.copy(alpha = 0.14f), RoundedCornerShape(OrbitRadius.pill))
            .then(if (onRetry != null) Modifier.noRippleClickable(onClick = onRetry) else Modifier)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            message,
            color = OrbitBone,
            fontSize = 11.sp,
            modifier = Modifier.weight(1f, fill = false)
        )
        if (onRetry != null) {
            Spacer(Modifier.width(8.dp))
            Text(
                "Retry",
                color = OrbitBone,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(Modifier.width(8.dp))
        Icon(Ph.XBold, "Dismiss", tint = OrbitBone, modifier = Modifier.size(16.dp).noRippleClickable(onClick = onDismiss))
    }
}

/** Who it is, that it is live and for how many, and the way out. What the host should do next goes right under it. */
@Composable
internal fun LiveTopBar(
    stream: LiveStream, viewers: Int, elapsed: String, quality: LiveQuality, reconnecting: Boolean, following: Boolean, isHost: Boolean, sparks: Int,
    onFollow: () -> Unit, onClose: () -> Unit, onOpenProfile: () -> Unit, onOpenStats: () -> Unit, modifier: Modifier = Modifier
) {
    val glass = OrbitVoid.copy(alpha = 0.55f); val pill = RoundedCornerShape(OrbitRadius.pill)
    Row(
        modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = OrbitSpace.sm, vertical = OrbitSpace.sm),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)
    ) {
        // The name gives way first. Everything after it, Leave above all, must stay on screen on small phones.
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
            Row(
                Modifier.weight(1f, fill = false).height(44.dp).clip(pill).background(glass).noRippleClickable(role = Role.Button, onClick = onOpenProfile).padding(start = 4.dp, end = if (isHost || following) 12.dp else 0.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(OrbitBone), contentAlignment = Alignment.Center) {
                    Text(stream.hostHandle.firstOrNull()?.uppercase() ?: "?", color = OrbitVoid, fontSize = OrbitType.body, fontWeight = FontWeight.Bold)
                    AvatarPhoto(stream.hostHandle, Modifier.fillMaxSize().clip(CircleShape))
                }
                Column(Modifier.weight(1f, fill = false).padding(horizontal = OrbitSpace.xs)) {
                    Text(stream.hostHandle, color = OrbitBone, fontSize = OrbitType.label, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${LiveLogic.compactCount(sparks)} sparks", color = OrbitSignal, fontSize = OrbitType.meta, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                // The same plus as in the feed: there while there is somebody to follow, and gone when you do.
                if (!isHost && !following) Box(Modifier.size(44.dp).noRippleClickable(role = Role.Button, onClick = onFollow), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(28.dp).background(OrbitSignal, CircleShape), contentAlignment = Alignment.Center) { Icon(Ph.PlusBold, "Follow", tint = OrbitVoid, modifier = Modifier.size(14.dp)) }
                }
            }
            Row(
                Modifier.height(44.dp).clip(pill).background(glass).noRippleClickable(role = Role.Button, onClickLabel = "Live details", onClick = onOpenStats).padding(horizontal = OrbitSpace.sm),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (isHost) LiveQualityDot(quality, reconnecting)
                Text("LIVE", color = OrbitSignal, fontSize = OrbitType.label, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
                if (isHost) Text(elapsed, color = OrbitBone, fontSize = OrbitType.label, fontWeight = FontWeight.Bold, style = OrbitType.tabular, maxLines = 1)
                Icon(Ph.EyeBold, "Watching", tint = OrbitBone, modifier = Modifier.size(14.dp))
                Text(LiveLogic.compactCount(viewers), color = OrbitBone, fontSize = OrbitType.label, fontWeight = FontWeight.Bold, style = OrbitType.tabular, maxLines = 1, softWrap = false)
            }
        }
        Box(Modifier.size(44.dp).clip(CircleShape).background(glass).noRippleClickable(role = Role.Button, onClick = onClose), contentAlignment = Alignment.Center) {
            Icon(Ph.XBold, if (isHost) "End live" else "Leave", tint = OrbitBone, modifier = Modifier.size(20.dp))
        }
    }
}

/** Four numbers, and how the connection is doing. */
@Composable
internal fun LiveDetailsSheet(watching: Int, most: Int, answered: Int?, followers: Int?, sparks: Int, rules: String, connection: String, onClose: () -> Unit) {
    LiveSheet("Live details", onClose) {
        BigNumbers(
            listOf(
                LiveLogic.compactCount(watching) to "Watching now", LiveLogic.compactCount(most) to "Most at once",
                (answered?.toString() ?: "\u2013") to "Questions answered", if (followers == null) LiveLogic.compactCount(sparks) to "Sparks" else "$followers" to "New followers"
            )
        )
        DetailRow("Connection", connection)
        if (rules.isNotBlank()) DetailRow("Rules", rules)
    }
}

@Composable
private fun DetailRow(label: String, text: String) {
    Column(Modifier.fillMaxWidth().padding(top = OrbitSpace.md)) {
        Text(label, color = OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold)
        Text(text, color = OrbitBone.copy(alpha = 0.6f), fontSize = OrbitType.label)
    }
}

/** Two by two, with hairlines between. */
@Composable
internal fun BigNumbers(four: List<Pair<String, String>>, modifier: Modifier = Modifier) {
    val line = OrbitBone.copy(alpha = 0.14f)
    Column(modifier.fillMaxWidth()) {
        four.chunked(2).forEach { two ->
            Box(Modifier.fillMaxWidth().height(1.dp).background(line))
            Row(Modifier.fillMaxWidth()) {
                two.forEach { (n, what) ->
                    Column(Modifier.weight(1f).padding(vertical = OrbitSpace.sm)) {
                        Text(n, color = OrbitBone, fontSize = OrbitType.display, fontWeight = FontWeight.Bold, style = OrbitType.tabular)
                        Text(what, color = OrbitBone.copy(alpha = 0.6f), fontSize = OrbitType.label)
                    }
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(line))
    }
}


@Composable
internal fun LiveChatFeed(
    messages: List<LiveMessage>,
    pinnedText: String?,
    onOpen: (LiveMessage) -> Unit,
    modifier: Modifier = Modifier,
    size: LiveTextSize = LiveTextSize.Medium, friends: Set<String> = emptySet()
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var behind by remember { mutableStateOf(false) }
    var opened by remember { mutableStateOf(false) }
    // Follow the newest message, unless they scrolled up to read. Then say there is more and leave them be.
    LaunchedEffect(messages.lastOrNull()?.id) {
        if (messages.isEmpty()) return@LaunchedEffect
        if (!opened) {
            opened = true
            listState.scrollToItem(messages.lastIndex)
            return@LaunchedEffect
        }
        val seen = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
        if (seen >= messages.lastIndex - 3) listState.animateScrollToItem(messages.lastIndex) else behind = true
    }
    LaunchedEffect(listState.canScrollForward) { if (!listState.canScrollForward) behind = false }
    Column(modifier) {
        if (!pinnedText.isNullOrBlank()) Row(
            Modifier.padding(start = OrbitSpace.sm, end = 64.dp, top = OrbitSpace.xxs, bottom = OrbitSpace.xxs).clip(RoundedCornerShape(OrbitRadius.compact)).background(OrbitVoid.copy(alpha = 0.55f)).padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)
        ) {
            Icon(Ph.PushPinBold, "Pinned", tint = OrbitBone, modifier = Modifier.size(14.dp))
            Text(pinnedText, color = OrbitBone, fontSize = OrbitType.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Box {
            LazyColumn(
                state = listState,
                // The oldest line fades out at the top instead of being cut.
                modifier = Modifier.fillMaxWidth().height(152.dp).graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }.drawWithContent {
                    drawContent(); drawRect(Brush.verticalGradient(listOf(Color.Transparent, OrbitVoid), endY = 24.dp.toPx()), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
                },
                verticalArrangement = Arrangement.Bottom
            ) {
                itemsIndexed(messages, key = { idx, msg -> msg.id.ifBlank { "msg-$idx" } }) { _, msg ->
                    LiveChatRow(msg, size, msg.authorHandle.lowercase() in friends, onOpen)
                }
            }
            if (behind) {
                Text(
                    "New messages",
                    color = OrbitVoid,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.BottomCenter)
                        .clip(RoundedCornerShape(OrbitRadius.pill))
                        .background(OrbitBone)
                        .noRippleClickable { scope.launch { listState.animateScrollToItem(messages.lastIndex) } }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun LiveChatRow(msg: LiveMessage, size: LiveTextSize, friend: Boolean, onOpen: (LiveMessage) -> Unit) {
    val badge = when (msg.authorRole.lowercase()) { "host" -> "Host"; "mod" -> "Mod"; "cohost" -> "Guest"; else -> if (friend) "Friend" else null }
    val shadow = TextStyle(shadow = androidx.compose.ui.graphics.Shadow(OrbitVoid, Offset(0f, 2f), 6f))
    Column(
        Modifier.fillMaxWidth().noRippleCombinedClickable(onClickLabel = "Report, block and more", onLongClick = { onOpen(msg) }, onClick = { onOpen(msg) })
            .padding(start = OrbitSpace.sm, end = 64.dp, top = 3.dp, bottom = 3.dp)
    ) {
        Row(verticalAlignment = Alignment.Top) {
            if (badge != null) Text(
                badge, color = OrbitVoid, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(end = 5.dp, top = 2.dp).clip(RoundedCornerShape(5.dp)).background(OrbitBone).padding(horizontal = 5.dp, vertical = 1.dp)
            )
            Text(
                androidx.compose.ui.text.buildAnnotatedString {
                    pushStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.Bold)); append(msg.authorHandle); pop(); append("  "); append(msg.body)
                },
                color = OrbitBone, fontSize = size.sp.sp, lineHeight = (size.sp * 1.36f).sp, style = shadow
            )
        }
        if (msg.held) Text("Only you can see this. The host checks it first.", color = OrbitBone.copy(alpha = 0.7f), fontSize = OrbitType.meta, style = shadow)
    }
}

@Composable
internal fun LiveComposer(
    value: String, onValue: (String) -> Unit, cooldownMs: Long, enabled: Boolean, onSend: () -> Unit, modifier: Modifier = Modifier,
    /** Why this person can't write right now. */
    silence: String? = null, hint: String = "Say something"
) {
    val open = enabled && cooldownMs == 0L; val pill = RoundedCornerShape(OrbitRadius.pill)
    BasicTextField(
        value = value, onValueChange = onValue, enabled = open, singleLine = true, cursorBrush = SolidColor(OrbitBone), textStyle = TextStyle(color = OrbitBone, fontSize = 16.sp),
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Send),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSend = { if (value.isNotBlank()) onSend() }),
        modifier = modifier.fillMaxWidth().height(OrbitSpace.touch).clip(pill).background(OrbitVoid.copy(alpha = 0.55f)).border(1.dp, OrbitBone.copy(alpha = 0.14f), pill),
        decorationBox = { inner ->
            Row(Modifier.padding(start = OrbitSpace.md, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text(
                        silence ?: if (cooldownMs > 0) "Slow mode ${((cooldownMs + 999) / 1000)}s" else hint,
                        color = OrbitBone.copy(alpha = 0.6f), fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, style = OrbitType.tabular
                    )
                    inner()
                }
                // Only there when there is something to send, like the keyboard's own key.
                if (open && value.isNotBlank()) Box(
                    Modifier.size(44.dp).clip(CircleShape).background(OrbitBone).noRippleClickable(role = Role.Button, onClick = onSend), contentAlignment = Alignment.Center
                ) { Icon(Ph.PaperPlaneTiltBold, "Send", tint = OrbitVoid, modifier = Modifier.size(20.dp)) }
            }
        }
    )
}

@Composable
internal fun LiveReactionLayer(
    sparks: List<Long>,
    modifier: Modifier = Modifier
) {
    Box(modifier.fillMaxSize()) {
        sparks.forEach { id ->
            key(id) { LiveSpark(id) }
        }
    }
}

@Composable
private fun LiveSpark(id: Long) {
    val t = remember { Animatable(0f) }
    val drift = remember { (Random.nextFloat() - 0.5f) * 80f }
    LaunchedEffect(id) { t.animateTo(1f, tween(1400, easing = FastOutSlowInEasing)) }
    val p = t.value
    val x = 0.78f + 0.08f * sin(p * Math.PI).toFloat() + drift / 1000f
    val y = 0.82f - 0.55f * p
    Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - p }) {
        val cx = size.width * x
        val cy = size.height * y
        drawCircle(OrbitSignal.copy(alpha = 0.9f), radius = 7.dp.toPx() * (1f - 0.3f * p), center = Offset(cx, cy))
        drawCircle(OrbitBone.copy(alpha = 0.35f), radius = 14.dp.toPx() * p, center = Offset(cx, cy))
    }
}

@Composable
internal fun LiveReactionTrigger(
    onSpark: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    Box(
        modifier
            .size(OrbitSpace.touch)
            .clip(CircleShape)
            .background(OrbitVoid.copy(alpha = 0.5f))
            .border(1.5.dp, OrbitSignal, CircleShape)
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onSpark() },
                    onLongPress = {
                        scope.launch {
                            repeat(8) {
                                onSpark()
                                delay(90)
                            }
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(Ph.LightningFill, "Send a spark", tint = OrbitSignal, modifier = Modifier.size(22.dp))
    }
}

/** The poll, under the top bar with everything else the host has put up. Shares show once they are worth something: to the host, and to whoever voted. */
@Composable
internal fun LivePollCard(poll: LivePoll, votes: List<Int>, myVote: Int?, isHost: Boolean, onVote: (Int) -> Unit, onEnd: () -> Unit, onHide: () -> Unit, modifier: Modifier = Modifier) {
    val counts = List(poll.options.size) { votes.getOrElse(it) { 0 } }
    val percents = LiveLogic.pollPercents(counts.toIntArray())
    val told = isHost || myVote != null
    LiveCard(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(poll.question, color = OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            // Someone who came to watch can put it away. The next poll shows again.
            if (!isHost) Box(Modifier.size(44.dp).noRippleClickable(role = Role.Button, onClick = onHide), contentAlignment = Alignment.CenterEnd) { Icon(Ph.XBold, "Hide poll", tint = OrbitBone.copy(alpha = 0.6f), modifier = Modifier.size(14.dp)) }
        }
        poll.options.forEachIndexed { i, label ->
            // Changing your mind is fine while the poll is open. The server keeps one vote per person.
            Box(
                Modifier.fillMaxWidth().padding(top = 6.dp).height(44.dp).clip(RoundedCornerShape(OrbitRadius.compact)).background(OrbitBone.copy(alpha = 0.10f))
                    .noRippleClickable(enabled = !isHost && poll.isActive && myVote != i, role = Role.Button) { onVote(i) }
            ) {
                if (told) Box(Modifier.fillMaxWidth(percents.getOrElse(i) { 0 } / 100f).height(44.dp).background(OrbitBone.copy(alpha = 0.24f)))
                Row(Modifier.fillMaxSize().padding(horizontal = OrbitSpace.sm), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (myVote == i) "$label (your vote)" else label, color = OrbitBone, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (told) Text("${percents.getOrElse(i) { 0 }}%", color = OrbitBone, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, style = OrbitType.tabular)
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(counts.sum().let { if (it == 1) "1 vote" else "$it votes" }, color = OrbitBone.copy(alpha = 0.6f), fontSize = OrbitType.meta, modifier = Modifier.weight(1f))
            if (isHost && poll.isActive) LiveButton("End poll", quiet = true, onClick = onEnd)
        }
    }
}

/** What the host has put on the live sits on one of these. [mine] is a question of whoever is looking. */
@Composable
internal fun LiveCard(modifier: Modifier = Modifier, mine: Boolean = false, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(OrbitRadius.input)
    Column(
        modifier.fillMaxWidth().clip(shape).background(OrbitVoid.copy(alpha = 0.76f)).then(if (mine) Modifier.border(2.dp, OrbitSignal, shape) else Modifier).padding(horizontal = 13.dp, vertical = 10.dp),
        content = content
    )
}

@Composable
internal fun LiveCommandDock(
    performing: Boolean,
    isHost: Boolean,
    cameraOn: Boolean,
    micOn: Boolean,
    torch: Boolean,
    /** False when somebody turned the sound of this live off. */
    listening: Boolean,
    reacting: Boolean,
    pendingGuests: Int,
    waitingAsks: Int,
    asksLabel: String,
    /** How many comments and questions wait for a yes. Null for everyone who has no say. */
    held: Int?,
    ask: LiveTool?,
    /** Someone watching can go on stage here, unless the host turned guests off. */
    guests: Boolean,
    onFlip: () -> Unit,
    onMic: () -> Unit,
    onCamera: () -> Unit,
    onTorch: () -> Unit,
    onReact: () -> Unit,
    onView: () -> Unit,
    onTools: () -> Unit,
    onStage: () -> Unit,
    onAsk: () -> Unit,
    onSafety: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
    /** Null for somebody without friends on Orbit, and for a moderator, whose dock is full. They find it under More. */
    friends: LiveDockFriends? = null
) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isHost) {
            DockIcon(if (micOn) Ph.MicrophoneBold else Ph.MicrophoneSlashBold, if (micOn) "Mic" else "Muted", onMic, off = !micOn)
            DockIcon(if (cameraOn) Ph.VideoCameraBold else Ph.VideoCameraSlashBold, "Camera", onCamera, off = !cameraOn)
            DockIcon(Ph.QuestionBold, asksLabel, onAsk, count = waitingAsks)
            DockIcon(Ph.UsersThreeBold, "Stage", onStage, count = pendingGuests)
            DockIcon(Ph.WrenchBold, "Tools", onTools, count = held ?: 0)
        } else {
            // A guest's own microphone and camera are in LiveOnStageControls, right above.
            if (ask != null) DockIcon(ask.icon, if (ask == LiveTool.Requests) "Request" else "Ask", onAsk)
            if (performing) DockIcon(Ph.CameraRotateBold, "Flip", onFlip) else {
                DockIcon(Ph.ChatCircleBold, "React", onReact, active = reacting)
                // The sound is chosen in there. While it is off, the button says so.
                if (listening) DockIcon(Ph.EyeBold, "View", onView) else DockIcon(Ph.SpeakerSlashBold, "Muted", onView, off = true)
                if (friends != null && held == null) DockIcon(Ph.UsersBold, "Friends", friends.onOpen, active = friends.only, count = friends.news)
            }
            if (performing && held == null) DockIcon(Ph.LightningBold, "Light", onTorch, active = torch)
            if (held != null) DockIcon(Ph.ShieldCheckBold, "Safety", onSafety, count = held)
            if (guests || performing) DockIcon(Ph.UsersThreeBold, "Stage", onStage, active = performing)
            DockIcon(Ph.DotsThreeBold, "More", onMore)
        }
    }
}

/** [news] is how much friends wrote that wasn't seen yet. */
internal class LiveDockFriends(val only: Boolean, val news: Int, val onOpen: () -> Unit)

/** On is a Bone disc, off is a Clay icon. Signal stays with LIVE. */
@Composable
private fun DockIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit, active: Boolean = false, off: Boolean = false, count: Int = 0) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.noRippleClickable(role = Role.Button, onClick = onClick).padding(horizontal = 2.dp)) {
        Box {
            Box(
                Modifier.size(OrbitSpace.touch).clip(CircleShape)
                    .background(if (active) OrbitBone else OrbitVoid.copy(alpha = 0.55f))
                    .border(1.dp, OrbitBone.copy(alpha = 0.14f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, null, tint = if (active) OrbitVoid else if (off) OrbitClay else OrbitBone, modifier = Modifier.size(20.dp))
            }
            if (count > 0) Text(
                if (count > 99) "99+" else "$count", color = OrbitVoid, fontSize = 11.sp, fontWeight = FontWeight.Bold, style = OrbitType.tabular, textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-4).dp).clip(RoundedCornerShape(OrbitRadius.pill)).background(OrbitBone).widthIn(min = 20.dp).padding(horizontal = 5.dp, vertical = 2.dp)
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(label, color = OrbitBone.copy(alpha = 0.86f), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

/**
 * How text stands in everything about Live. Google's own style gives every line the height of large text, which pushed
 * small labels out of line. Here one line takes only its own height, and several get the room to be read.
 */
@Composable
internal fun LiveText(content: @Composable () -> Unit) = androidx.compose.material3.ProvideTextStyle(
    androidx.compose.material3.LocalTextStyle.current.copy(
        lineHeight = 1.4.em, lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center, androidx.compose.ui.text.style.LineHeightStyle.Trim.Both)
    ), content
)

/** A line of advice during a live. */
@Composable
internal fun LiveTip(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(RoundedCornerShape(OrbitRadius.input)).background(OrbitVoid.copy(alpha = 0.72f))
            .border(1.dp, OrbitBone.copy(alpha = 0.14f), RoundedCornerShape(OrbitRadius.input)).padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Ph.SpeakerHighBold, null, tint = OrbitClay, modifier = Modifier.size(16.dp))
        Text(text, color = OrbitBone, fontSize = 13.sp, modifier = Modifier.padding(start = 8.dp))
    }
}

/** Someone on stage with their camera off. The ring lights up while they talk. */
@Composable
internal fun LiveVoiceOnly(handle: String, speaking: Boolean, size: androidx.compose.ui.unit.Dp = 104.dp, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(size).border(2.dp, if (speaking) OrbitSignal else OrbitBone.copy(alpha = 0.14f), CircleShape).padding(6.dp)
                .clip(CircleShape).background(OrbitBone.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center
        ) {
            Text(handle.firstOrNull()?.uppercase() ?: "?", color = OrbitBone, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            AvatarPhoto(handle, Modifier.fillMaxSize().clip(CircleShape))
        }
    }
}



internal fun formatLiveDuration(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

@Composable
internal fun LiveBottomFade(modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxWidth().height(280.dp)
            .background(Brush.verticalGradient(listOf(Color.Transparent, OrbitVoid.copy(alpha = 0.82f))))
    )
}
