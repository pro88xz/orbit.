package com.orbit.social

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.Poll
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.VideocamOff
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

@Composable
internal fun LivePulseDot(active: Boolean, modifier: Modifier = Modifier) {
    val pulse by rememberInfiniteTransition(label = "livePulse").animateFloat(
        0.45f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse), label = "livePulseA"
    )
    Box(
        modifier
            .size(8.dp)
            .clip(CircleShape)
            .background(if (active) OrbitSignal.copy(alpha = pulse) else OrbitBone.copy(alpha = 0.35f))
    )
}

@Composable
internal fun LiveBadge(elapsed: String, modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(RoundedCornerShape(OrbitRadius.pill))
            .background(OrbitVoid.copy(alpha = 0.55f))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LivePulseDot(true)
        Spacer(Modifier.width(6.dp))
        Text("LIVE", color = OrbitSignal, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp)
        Spacer(Modifier.width(8.dp))
        Text(elapsed, color = OrbitBone, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, style = OrbitType.tabular)
    }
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
            .border(1.dp, OrbitSignal.copy(alpha = 0.45f), RoundedCornerShape(OrbitRadius.pill))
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
                color = OrbitSignal,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(Modifier.width(8.dp))
        Icon(Icons.Outlined.Close, "Dismiss", tint = OrbitBone, modifier = Modifier.size(16.dp).noRippleClickable(onClick = onDismiss))
    }
}

@Composable
internal fun LiveTopBar(
    stream: LiveStream,
    elapsed: String,
    quality: LiveQuality,
    reconnecting: Boolean,
    following: Boolean,
    isHost: Boolean,
    sparks: Int,
    onFollow: () -> Unit,
    onClose: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenStats: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            Modifier
                .clip(RoundedCornerShape(OrbitRadius.pill))
                .background(OrbitVoid.copy(alpha = 0.48f))
                .border(1.dp, OrbitBone.copy(alpha = 0.10f), RoundedCornerShape(OrbitRadius.pill))
                .noRippleClickable(onClick = onOpenProfile)
                .padding(start = 4.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(32.dp).clip(CircleShape).background(OrbitVoid), contentAlignment = Alignment.Center) {
                Text(stream.hostHandle.firstOrNull()?.uppercase() ?: "?", color = OrbitBone, fontWeight = FontWeight.Bold)
                AvatarPhoto(stream.hostHandle, Modifier.fillMaxSize().clip(CircleShape))
            }
            Spacer(Modifier.width(8.dp))
            Column {
                Text("@${stream.hostHandle}", color = OrbitBone, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text("${LiveLogic.compactCount(sparks)} sparks", color = OrbitSignal, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            }
            if (!isHost) {
                Spacer(Modifier.width(8.dp))
                Text(
                    if (following) "Following" else "Follow",
                    color = if (following) OrbitBone.copy(alpha = 0.7f) else OrbitVoid,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(OrbitRadius.pill))
                        .background(if (following) Color.Transparent else OrbitBone)
                        .noRippleClickable(onClick = onFollow)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Row(
            Modifier.clip(RoundedCornerShape(OrbitRadius.pill)).background(OrbitVoid.copy(alpha = 0.48f))
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LivePulseDot(true)
            Spacer(Modifier.width(6.dp))
            Text("LIVE", color = OrbitSignal, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp)
            Spacer(Modifier.width(6.dp))
            Text(elapsed, color = OrbitBone, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, style = OrbitType.tabular)
            Spacer(Modifier.width(6.dp))
            LiveQualityDot(quality, reconnecting)
        }
        Spacer(Modifier.weight(1f))
        Row(
            Modifier.clip(RoundedCornerShape(OrbitRadius.pill)).background(OrbitVoid.copy(alpha = 0.48f))
                .noRippleClickable(onClick = onOpenStats)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(LiveLogic.compactCount(stream.viewerCount), color = OrbitBone, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, style = OrbitType.tabular)
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier.size(36.dp).clip(CircleShape).background(OrbitVoid.copy(alpha = 0.48f)).noRippleClickable(onClick = onClose),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.PowerSettingsNew, if (isHost) "End live" else "Leave", tint = OrbitBone, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
internal fun LiveStatsOverlay(
    totalViews: Int,
    peakViewers: Int,
    sparks: Int,
    messages: Int,
    elapsed: String,
    localPreview: Boolean,
    quality: LiveQuality,
    reconnecting: Boolean,
    keysConfigured: Boolean = false,
    connectionError: String? = null,
    onClose: () -> Unit
) {
    val connection = when {
        localPreview && !keysConfigured -> "Local preview"
        !connectionError.isNullOrBlank() -> "Couldn't connect"
        localPreview -> "Camera preview"
        reconnecting -> "Reconnecting"
        quality == LiveQuality.Poor || quality == LiveQuality.Lost -> "Weak connection"
        else -> "Good connection"
    }
    Box(Modifier.fillMaxSize().background(OrbitVoid.copy(alpha = 0.72f)).noRippleClickable(onClick = onClose)) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(20.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(OrbitBone.copy(alpha = 0.10f))
                        .noRippleClickable(onClick = onClose),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Outlined.Close, "Back", tint = OrbitBone, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(12.dp))
                Text("Live stats", color = OrbitBone, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(22.dp))
            Column(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(OrbitVoid.copy(alpha = 0.55f))
                    .border(1.dp, OrbitBone.copy(alpha = 0.10f), RoundedCornerShape(22.dp))
                    .padding(18.dp)
            ) {
                StatsLine("Total views", LiveLogic.compactCount(totalViews))
                StatsLine("Peak viewers", LiveLogic.compactCount(peakViewers))
                StatsLine("Sparks", LiveLogic.compactCount(sparks))
                StatsLine("Messages", LiveLogic.compactCount(messages))
                StatsLine("Connection", connection)
                StatsLine("Elapsed", elapsed)
            }
        }
    }
}

@Composable
private fun StatsLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = OrbitBone.copy(alpha = 0.62f), fontSize = 15.sp, modifier = Modifier.weight(1f))
        Text(value, color = OrbitBone, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, style = OrbitType.tabular)
    }
}

@Composable
internal fun LiveChatFeed(
    messages: List<LiveMessage>,
    pinnedText: String?,
    unreadBelow: Int,
    isHost: Boolean,
    onPin: (LiveMessage) -> Unit,
    onBan: (LiveMessage) -> Unit,
    onJumpLatest: () -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    LaunchedEffect(messages.size) {
        if (unreadBelow == 0 && messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }
    Column(modifier) {
        if (!pinnedText.isNullOrBlank()) {
            Text(
                pinnedText,
                color = OrbitBone,
                fontSize = 13.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(horizontal = 14.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(OrbitVoid.copy(alpha = 0.55f))
                    .border(1.dp, OrbitSignal.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            )
        }
        Box {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxWidth().height(168.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                itemsIndexed(messages, key = { idx, msg -> msg.id.ifBlank { "msg-$idx" } }) { _, msg ->
                    LiveChatRow(msg, isHost, onPin, onBan)
                }
            }
            if (unreadBelow > 0) {
                Text(
                    "New messages",
                    color = OrbitVoid,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.BottomCenter)
                        .clip(RoundedCornerShape(OrbitRadius.pill))
                        .background(OrbitSignal)
                        .noRippleClickable(onClick = onJumpLatest)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun LiveChatRow(
    msg: LiveMessage,
    isHost: Boolean,
    onPin: (LiveMessage) -> Unit,
    onBan: (LiveMessage) -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    Column(
        Modifier
            .padding(horizontal = 14.dp)
            .noRippleCombinedClickable(
                onLongClick = { if (isHost) menu = true },
                onClick = { menu = false }
            )
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("@${msg.authorHandle}", color = OrbitBone.copy(alpha = 0.78f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            val role = msg.authorRole.lowercase()
            if (role == "host" || role == "cohost") {
                Spacer(Modifier.width(6.dp))
                Text(
                    if (role == "host") "HOST" else "CO-HOST",
                    color = if (role == "host") OrbitVoid else OrbitVoid,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (role == "host") OrbitSignal else OrbitBone)
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                )
            }
        }
        Text(msg.body, color = OrbitBone, fontSize = 14.sp)
        if (menu && isHost) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 4.dp)) {
                Text("Pin", color = OrbitSignal, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.noRippleClickable { onPin(msg); menu = false })
                Text("Ban", color = OrbitClay, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.noRippleClickable { onBan(msg); menu = false })
            }
        }
    }
}

@Composable
internal fun LiveComposer(
    value: String,
    onValue: (String) -> Unit,
    cooldownMs: Long,
    enabled: Boolean,
    onSend: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValue,
            enabled = enabled && cooldownMs == 0L,
            singleLine = true,
            cursorBrush = SolidColor(OrbitSignal),
            textStyle = TextStyle(color = OrbitBone, fontSize = 15.sp),
            modifier = Modifier.weight(1f)
                .clip(RoundedCornerShape(OrbitRadius.pill))
                .background(OrbitVoid.copy(alpha = 0.5f))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            decorationBox = { inner ->
                if (value.isEmpty()) {
                    Text(
                        if (cooldownMs > 0) "Slow mode ${((cooldownMs + 999) / 1000)}s" else "Say something",
                        color = OrbitBone.copy(alpha = 0.45f),
                        fontSize = 15.sp
                    )
                }
                inner()
            }
        )
        Spacer(Modifier.width(8.dp))
        Text(
            "Send",
            color = OrbitVoid,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            modifier = Modifier
                .clip(RoundedCornerShape(OrbitRadius.pill))
                .background(if (enabled && cooldownMs == 0L && value.isNotBlank()) OrbitSignal else OrbitBone.copy(alpha = 0.3f))
                .noRippleClickable(enabled = enabled && cooldownMs == 0L && value.isNotBlank(), onClick = onSend)
                .padding(horizontal = 14.dp, vertical = 10.dp)
        )
    }
}

private data class Spark(val id: Long, val drift: Float, val lift: Float)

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
            .size(52.dp)
            .clip(CircleShape)
            .background(OrbitVoid.copy(alpha = 0.5f))
            .border(1.dp, OrbitSignal.copy(alpha = 0.55f), CircleShape)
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
        Canvas(Modifier.size(22.dp)) {
            drawCircle(OrbitSignal, radius = size.minDimension * 0.22f)
            repeat(6) { i ->
                val a = Math.toRadians(i * 60.0)
                drawCircle(
                    OrbitSignal.copy(alpha = 0.7f),
                    radius = 2.4.dp.toPx(),
                    center = Offset(
                        center.x + (size.minDimension * 0.38f * cos(a)).toFloat(),
                        center.y + (size.minDimension * 0.38f * sin(a)).toFloat()
                    )
                )
            }
        }
    }
}

@Composable
internal fun LivePollCard(
    poll: LivePoll,
    votes: List<LivePollVote>,
    myVote: Int?,
    isHost: Boolean,
    onVote: (Int) -> Unit,
    onEnd: () -> Unit,
    modifier: Modifier = Modifier
) {
    val counts = LiveLogic.pollTallies(poll.options.size, votes)
    val percents = LiveLogic.pollPercents(counts)
    Column(
        modifier
            .widthIn(max = 280.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(OrbitVoid.copy(alpha = 0.72f))
            .border(1.dp, OrbitBone.copy(alpha = 0.12f), RoundedCornerShape(18.dp))
            .padding(14.dp)
    ) {
        Text(poll.question, color = OrbitBone, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(10.dp))
        poll.options.forEachIndexed { i, label ->
            val locked = myVote != null || !poll.isActive
            Box(
                Modifier.fillMaxWidth().padding(vertical = 4.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(OrbitBone.copy(alpha = 0.08f))
                    .noRippleClickable(enabled = !locked) { onVote(i) }
            ) {
                Box(
                    Modifier.fillMaxWidth(percents.getOrElse(i) { 0 } / 100f)
                        .height(36.dp)
                        .background(if (myVote == i) OrbitSignal.copy(alpha = 0.35f) else OrbitBone.copy(alpha = 0.12f))
                )
                Row(
                    Modifier.fillMaxWidth().height(36.dp).padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(label, color = OrbitBone, fontSize = 13.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${percents.getOrElse(i) { 0 }}%", color = OrbitBone, fontSize = 12.sp, style = OrbitType.tabular)
                }
            }
        }
        if (isHost && poll.isActive) {
            Spacer(Modifier.height(8.dp))
            Text("End poll", color = OrbitClay, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.noRippleClickable(onClick = onEnd))
        }
    }
}

@Composable
internal fun LiveCommandDock(
    isHost: Boolean,
    cameraOn: Boolean,
    micOn: Boolean,
    torch: Boolean,
    pendingGuests: Int,
    clean: Boolean,
    onFlip: () -> Unit,
    onMic: () -> Unit,
    onCamera: () -> Unit,
    onTorch: () -> Unit,
    onPoll: () -> Unit,
    onStage: () -> Unit,
    onStats: () -> Unit,
    onClean: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isHost) {
            DockIcon(Icons.Outlined.Cameraswitch, "Flip", onFlip)
            DockIcon(if (micOn) Icons.Outlined.Mic else Icons.Outlined.MicOff, "Mic", onMic, active = micOn)
            DockIcon(if (cameraOn) Icons.Outlined.Videocam else Icons.Outlined.VideocamOff, "Cam", onCamera, active = cameraOn)
            DockIcon(Icons.Outlined.FlashOn, "Flash", onTorch, active = torch)
            DockIcon(Icons.Outlined.Poll, "Poll", onPoll)
        }
        Box {
            DockIcon(Icons.Outlined.Groups, "Stage", onStage)
            if (isHost && pendingGuests > 0) {
                Box(Modifier.align(Alignment.TopEnd).size(8.dp).clip(CircleShape).background(OrbitSignal))
            }
        }
        DockIcon(Icons.Outlined.BarChart, "Stats", onStats)
        DockIcon(Icons.Outlined.VisibilityOff, if (clean) "HUD" else "Clean", onClean, active = clean)
    }
}

@Composable
private fun DockIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit, active: Boolean = false) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.noRippleClickable(onClick = onClick).padding(horizontal = 2.dp)) {
        Box(
            Modifier.size(42.dp).clip(CircleShape)
                .background(OrbitVoid.copy(alpha = 0.55f))
                .border(1.dp, if (active) OrbitSignal.copy(alpha = 0.55f) else OrbitBone.copy(alpha = 0.12f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, label, tint = if (active) OrbitSignal else OrbitBone, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.height(4.dp))
        Text(label, color = OrbitBone.copy(alpha = 0.8f), fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun LiveSummaryCard(summary: LiveSummary, onDone: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(22.dp))
            .background(OrbitVoid.copy(alpha = 0.88f))
            .border(1.dp, OrbitBone.copy(alpha = 0.12f), RoundedCornerShape(22.dp))
            .padding(22.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Live ended", color = OrbitBone, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(16.dp))
        SummaryRow("Duration", formatLiveDuration(summary.durationMs))
        SummaryRow("Peak viewers", LiveLogic.compactCount(summary.peakViewers))
        SummaryRow("Reactions", LiveLogic.compactCount(summary.reactions))
        SummaryRow("Messages", LiveLogic.compactCount(summary.messages))
        Spacer(Modifier.height(18.dp))
        Text(
            "Done",
            color = OrbitVoid,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.clip(RoundedCornerShape(OrbitRadius.pill)).background(OrbitSignal)
                .noRippleClickable(onClick = onDone).padding(horizontal = 22.dp, vertical = 10.dp)
        )
    }
}

@Composable
private fun SummaryRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, color = OrbitBone.copy(alpha = 0.6f), fontSize = 14.sp, modifier = Modifier.weight(1f))
        Text(value, color = OrbitBone, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, style = OrbitType.tabular)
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
internal fun LiveStageGrid(
    seats: List<LiveSeat>,
    modifier: Modifier = Modifier,
    seatContent: @Composable (LiveSeat) -> Unit
) {
    val (cols, rows) = LiveLogic.stageLayout(seats.size.coerceAtLeast(1))
    Column(modifier.fillMaxSize()) {
        seats.chunked(cols).take(rows).forEach { row ->
            Row(Modifier.weight(1f).fillMaxWidth()) {
                row.forEach { seat ->
                    Box(
                        Modifier.weight(1f).fillMaxSize().padding(if (seats.size == 1) 0.dp else 2.dp)
                            .then(
                                if (seat.speaking) Modifier.border(2.dp, OrbitSignal, RoundedCornerShape(if (seats.size == 1) 0.dp else 12.dp))
                                else Modifier
                            )
                    ) {
                        seatContent(seat)
                        if (seats.size > 1) {
                            Row(
                                Modifier.align(Alignment.TopStart)
                                    .statusBarsPadding()
                                    .padding(start = 8.dp, top = 56.dp)
                                    .clip(RoundedCornerShape(OrbitRadius.pill))
                                    .background(OrbitVoid.copy(alpha = 0.5f))
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("@${seat.handle}", color = OrbitBone, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                if (seat.micOff) {
                                    Spacer(Modifier.width(6.dp))
                                    Icon(Icons.Outlined.MicOff, "Muted", tint = OrbitClay, modifier = Modifier.size(12.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun LiveBottomFade(modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxWidth().height(280.dp)
            .background(Brush.verticalGradient(listOf(Color.Transparent, OrbitVoid.copy(alpha = 0.82f))))
    )
}
