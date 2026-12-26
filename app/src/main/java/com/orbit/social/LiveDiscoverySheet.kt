package com.orbit.social

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.sin

private val DISCOVERY_TOPICS = listOf("All", "General", "Music", "Gaming", "Tech", "Q&A", "IRL", "Art")

@Composable
internal fun LiveDiscoverySheet(
    streams: List<LiveStream>,
    signedIn: Boolean,
    onClose: () -> Unit,
    onGoLive: () -> Unit,
    onOpen: (LiveStream) -> Unit,
    onNeedSignIn: () -> Unit
) {
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var loading by remember { mutableStateOf(streams.isEmpty()) }
    var live by remember { mutableStateOf(streams) }
    var topic by remember { mutableStateOf("All") }
    var refreshTick by remember { mutableIntStateOf(0) }
    val shown = if (topic == "All") live else live.filter { it.topic.equals(topic, ignoreCase = true) }
    BackHandler(onBack = onClose)
    LaunchedEffect(refreshTick) {
        loading = live.isEmpty()
        live = runCatching { LiveRepository.fetchLiveStreams(context) }.getOrDefault(live)
        loading = false
        now = System.currentTimeMillis()
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(4000)
            live = runCatching { LiveRepository.fetchLiveStreams(context) }.getOrDefault(live)
            loading = false
            now = System.currentTimeMillis()
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    Column(Modifier.fillMaxSize().background(OrbitVoid).statusBarsPadding().navigationBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Live", color = OrbitBone, fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp)
            Spacer(Modifier.width(10.dp))
            LiveStatusChip(if (live.isEmpty()) "Studio ready" else "${live.size} live now")
            Spacer(Modifier.weight(1f))
            Icon(
                Icons.Outlined.Refresh, "Refresh", tint = OrbitBone,
                modifier = Modifier.size(22.dp).noRippleClickable { refreshTick++ }
            )
            Spacer(Modifier.width(14.dp))
            Icon(Icons.Outlined.Close, "Close", tint = OrbitBone, modifier = Modifier.size(24.dp).noRippleClickable(onClick = onClose))
        }
        Text(
            "Cinema-clean rooms. Swipe to move between broadcasts.",
            color = OrbitBone.copy(alpha = 0.55f),
            fontSize = 14.sp,
            modifier = Modifier.padding(horizontal = 18.dp)
        )
        Spacer(Modifier.height(14.dp))
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            DISCOVERY_TOPICS.forEach { label ->
                val on = topic == label
                Text(
                    label,
                    color = if (on) OrbitVoid else OrbitBone,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(OrbitRadius.pill))
                        .background(if (on) OrbitSignal else OrbitBone.copy(alpha = 0.10f))
                        .border(1.dp, if (on) OrbitSignal else OrbitBone.copy(alpha = 0.12f), RoundedCornerShape(OrbitRadius.pill))
                        .noRippleClickable { topic = label }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Looking for live rooms", color = OrbitBone.copy(alpha = 0.6f))
            }
            live.isEmpty() -> Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
                BroadcastHeroCard(
                    signedIn = signedIn,
                    onGoLive = onGoLive,
                    onNeedSignIn = onNeedSignIn
                )
            }
            shown.isEmpty() -> Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text("No $topic rooms right now.", color = OrbitBone.copy(alpha = 0.65f), fontSize = 15.sp)
            }
            else -> {
                Box(
                    Modifier.padding(horizontal = 18.dp).fillMaxWidth().height(48.dp)
                        .clip(RoundedCornerShape(16.dp)).background(OrbitSignal)
                        .noRippleClickable {
                            if (!signedIn) onNeedSignIn() else onGoLive()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text("Go LIVE", color = OrbitVoid, fontSize = 16.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
                }
                Spacer(Modifier.height(14.dp))
                LazyColumn(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 18.dp)
                ) {
                    items(shown, key = { it.id.ifBlank { it.roomName } }) { stream ->
                        LiveDiscoveryRow(stream, now) { onOpen(stream) }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveStatusChip(label: String) {
    Row(
        Modifier.clip(RoundedCornerShape(OrbitRadius.pill))
            .background(OrbitBone.copy(alpha = 0.08f))
            .border(1.dp, OrbitSignal.copy(alpha = 0.28f), RoundedCornerShape(OrbitRadius.pill))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LivePulseDot(true)
        Spacer(Modifier.width(6.dp))
        Text(label, color = OrbitBone, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun BroadcastHeroCard(
    signedIn: Boolean,
    onGoLive: () -> Unit,
    onNeedSignIn: () -> Unit
) {
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(OrbitBone.copy(alpha = 0.06f))
            .border(1.dp, OrbitSignal.copy(alpha = 0.25f), RoundedCornerShape(22.dp))
            .padding(20.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LiveSignalBadge()
            Spacer(Modifier.width(10.dp))
            Text("ORBIT LIVE", color = OrbitSignal, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
        }
        Spacer(Modifier.height(14.dp))
        Text(
            "Start a cinema-clean broadcast",
            color = OrbitBone,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "Full-bleed camera, a quiet HUD, and a stage that stays out of the way.",
            color = OrbitBone.copy(alpha = 0.62f),
            fontSize = 14.sp
        )
        Spacer(Modifier.height(16.dp))
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("1080p HD", "Co-host Stage", "Live Polls", "Clean HUD").forEach { pill ->
                Text(
                    pill,
                    color = OrbitBone,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(OrbitRadius.pill))
                        .background(OrbitVoid.copy(alpha = 0.45f))
                        .border(1.dp, OrbitBone.copy(alpha = 0.12f), RoundedCornerShape(OrbitRadius.pill))
                        .padding(horizontal = 9.dp, vertical = 5.dp)
                )
            }
        }
        Spacer(Modifier.height(18.dp))
        Box(
            Modifier.fillMaxWidth().height(52.dp)
                .clip(RoundedCornerShape(16.dp)).background(OrbitSignal)
                .noRippleClickable {
                    if (!signedIn) onNeedSignIn() else onGoLive()
                },
            contentAlignment = Alignment.Center
        ) {
            Text("Go LIVE", color = OrbitVoid, fontSize = 16.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
        }
    }
}

@Composable
private fun LiveSignalBadge() {
    val phase by rememberInfiniteTransition(label = "heroWave").animateFloat(
        0f, 6.28f, infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart), label = "heroWavePhase"
    )
    Row(
        Modifier.clip(RoundedCornerShape(OrbitRadius.pill))
            .background(OrbitVoid.copy(alpha = 0.55f))
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LivePulseDot(true)
        Spacer(Modifier.width(6.dp))
        Canvas(Modifier.size(width = 28.dp, height = 12.dp)) {
            val bars = 5
            val gap = size.width / bars
            for (i in 0 until bars) {
                val wave = (sin((phase + i * 0.7f).toDouble()).toFloat() * 0.5f + 0.5f)
                val h = size.height * (0.28f + 0.72f * wave)
                val x = gap * i + gap / 2f
                drawLine(
                    color = OrbitSignal,
                    start = Offset(x, size.height / 2f - h / 2f),
                    end = Offset(x, size.height / 2f + h / 2f),
                    strokeWidth = 2.6f,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

@Composable
private fun LiveDiscoveryRow(stream: LiveStream, now: Long, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(OrbitBone.copy(alpha = 0.06f))
            .border(1.dp, OrbitBone.copy(alpha = 0.08f), RoundedCornerShape(18.dp))
            .noRippleClickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(56.dp).clip(CircleShape).background(OrbitVoid), contentAlignment = Alignment.Center) {
            Text(stream.hostHandle.firstOrNull()?.uppercase() ?: "?", color = OrbitBone, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            AvatarPhoto(stream.hostHandle, Modifier.fillMaxSize().clip(CircleShape))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("@${stream.hostHandle}", color = OrbitBone, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(stream.title.ifBlank { "Live on Orbit" }, color = OrbitBone.copy(alpha = 0.8f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stream.topic,
                    color = OrbitVoid,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(OrbitRadius.pill)).background(OrbitSignal).padding(horizontal = 8.dp, vertical = 3.dp)
                )
                Row(
                    Modifier.clip(RoundedCornerShape(OrbitRadius.pill)).background(OrbitVoid.copy(alpha = 0.45f)).padding(horizontal = 7.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LivePulseDot(true)
                    Spacer(Modifier.width(5.dp))
                    Text("LIVE", color = OrbitSignal, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
                }
                Text("${LiveLogic.compactCount(stream.viewerCount)} watching", color = OrbitBone.copy(alpha = 0.6f), fontSize = 12.sp)
                Text(LiveLogic.elapsedLabel(stream.startedAt, now), color = OrbitBone.copy(alpha = 0.6f), fontSize = 12.sp, style = OrbitType.tabular)
            }
        }
    }
}
