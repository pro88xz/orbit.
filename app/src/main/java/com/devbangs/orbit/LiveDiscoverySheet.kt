package com.devbangs.orbit

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private val DISCOVERY_TOPICS = listOf("All") + LIVE_TOPICS

/** Every live that is on, as pictures. The first one is large. Going live yourself is always one tap away at the bottom. */
@Composable
internal fun LiveDiscoverySheet(
    streams: List<LiveStream>, signedIn: Boolean,
    /** Being on camera in front of strangers is for grown-ups. */
    mayHost: Boolean,
    onClose: () -> Unit, onGoLive: () -> Unit, onOpen: (LiveStream) -> Unit, onNeedSignIn: () -> Unit
) {
    val context = LocalContext.current
    var live by remember { mutableStateOf(streams) }
    var loading by remember { mutableStateOf(streams.isEmpty()) }
    var failed by remember { mutableStateOf(false) }
    var tries by remember { mutableStateOf(0) }
    BackHandler(onBack = onClose)
    LaunchedEffect(tries) {
        while (true) {
            val got = runCatching { LiveRepository.fetchLiveStreams(context) }.getOrNull()
            // A weak signal must not look like nobody being live.
            if (got != null) live = got
            failed = got == null
            loading = false
            delay(8_000)
        }
    }
    LiveListPage(live, loading, failed, signedIn, mayHost, onClose, onGoLive, onOpen, onNeedSignIn, onRetry = { loading = true; tries++ })
}

@Composable
internal fun LiveListPage(
    live: List<LiveStream>, loading: Boolean, failed: Boolean, signedIn: Boolean, mayHost: Boolean,
    onClose: () -> Unit, onGoLive: () -> Unit, onOpen: (LiveStream) -> Unit, onNeedSignIn: () -> Unit, onRetry: () -> Unit
) {
    var topic by remember { mutableStateOf("All") }
    val shown = (if (topic == "All") live else live.filter { it.topic.equals(topic, ignoreCase = true) }).sortedByDescending { it.viewerCount }
    Column(Modifier.fillMaxSize().background(OrbitVoid).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp, top = OrbitSpace.xs), verticalAlignment = Alignment.CenterVertically) {
            Text("Live", color = OrbitBone, fontSize = OrbitType.display, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp)
            if (live.isNotEmpty()) Row(
                Modifier.padding(start = 10.dp).clip(RoundedCornerShape(OrbitRadius.pill)).background(OrbitBone.copy(alpha = 0.10f)).padding(horizontal = 11.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                LivePulseDot(true)
                Text("${live.size} live now", color = OrbitBone, fontSize = OrbitType.label, fontWeight = FontWeight.SemiBold, style = OrbitType.tabular)
            }
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(OrbitSpace.touch).noRippleClickable(role = Role.Button, onClick = onClose), contentAlignment = Alignment.Center) { Icon(Ph.XBold, "Close", tint = OrbitBone, modifier = Modifier.size(22.dp)) }
        }
        LiveChips(DISCOVERY_TOPICS, topic, onSelect = { topic = it }, modifier = Modifier.padding(horizontal = 18.dp, vertical = OrbitSpace.sm))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                loading && live.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { OrbitLoader() }
                live.isEmpty() && failed -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { ErrorState("Couldn't load lives", "Check your connection. Orbit keeps trying too.", onRetry = onRetry) }
                live.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState("Nobody is live right now", if (mayHost) "Go live and your followers hear about it." else "Lives by people on Orbit show up here. Hosting opens when you are $GROWN_UP.")
                }
                shown.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { EmptyState("Nobody is live in $topic", "Try another kind, or see all of them.") }
                else -> LazyVerticalGrid(
                    GridCells.Fixed(2), contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsIndexed(shown, key = { _, s -> s.id }, span = { i, _ -> GridItemSpan(if (i == 0) 2 else 1) }) { i, s -> LivePicture(s, large = i == 0) { onOpen(s) } }
                }
            }
        }
        if (mayHost) Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = OrbitSpace.sm)) {
            Box(
                Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(OrbitRadius.input)).background(OrbitSignal).noRippleClickable(role = Role.Button) { if (signedIn) onGoLive() else onNeedSignIn() },
                contentAlignment = Alignment.Center
            ) { Text("Go LIVE", color = OrbitVoid, fontSize = 17.sp, fontWeight = FontWeight.Bold) }
        }
    }
}

/** One live: its cover, or the host's own photo when there is none. */
@Composable
internal fun LivePicture(s: LiveStream, large: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(if (large) OrbitRadius.sheet else OrbitRadius.input)
    Box(Modifier.fillMaxWidth().height(if (large) 290.dp else 172.dp).clip(shape).background(OrbitBone.copy(alpha = 0.08f)).noRippleClickable(role = Role.Button, onClickLabel = "Watch", onClick = onClick)) {
        if (s.cover.isNotBlank()) RemotePicture(LiveCover.url(s.cover), Modifier.fillMaxSize())
        else Box(Modifier.fillMaxSize().padding(bottom = if (large) 60.dp else 44.dp), contentAlignment = Alignment.Center) { LivePhoto(s.hostHandle, if (large) 112.dp else 64.dp) }
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(if (large) 174.dp else 103.dp).background(Brush.verticalGradient(listOf(Color.Transparent, OrbitVoid.copy(alpha = 0.88f)))))
        Row(
            Modifier.padding(if (large) OrbitSpace.sm else OrbitSpace.xs).clip(RoundedCornerShape(OrbitRadius.pill)).background(OrbitVoid.copy(alpha = 0.55f)).padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (large) LivePulseDot(true) else Box(Modifier.size(OrbitSpace.xs).clip(CircleShape).background(OrbitSignal))
            Text(if (large) "LIVE" else LiveLogic.compactCount(s.viewerCount), color = OrbitBone, fontSize = OrbitType.meta, fontWeight = FontWeight.Bold, style = OrbitType.tabular)
        }
        Column(Modifier.align(Alignment.BottomStart).padding(horizontal = if (large) 14.dp else 10.dp, vertical = if (large) OrbitSpace.sm else 9.dp)) {
            Text(s.title.ifBlank { "Live on Orbit" }, color = OrbitBone, fontSize = if (large) 17.sp else 14.sp, lineHeight = if (large) 21.sp else 18.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val who = if (LiveAudience.of(s.visibility) == LiveAudience.Public) s.hostHandle else "${s.hostHandle}, ${LiveAudience.of(s.visibility).label.lowercase()}"
            Text(if (large) "$who, ${LiveLogic.compactCount(s.viewerCount)} watching" else who, color = OrbitBone.copy(alpha = 0.85f), fontSize = OrbitType.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
