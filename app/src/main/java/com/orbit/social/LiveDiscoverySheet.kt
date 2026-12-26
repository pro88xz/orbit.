package com.orbit.social

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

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
    BackHandler(onBack = onClose)
    LaunchedEffect(Unit) {
        while (true) {
            live = LiveRepository.fetchLiveStreams(context)
            loading = false
            now = System.currentTimeMillis()
            delay(4000)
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
            Text("Live", color = OrbitBone, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Icon(Icons.Outlined.Close, "Close", tint = OrbitBone, modifier = Modifier.size(24.dp).noRippleClickable(onClick = onClose))
        }
        Text(
            "Cinema-clean rooms. Swipe to move between broadcasts.",
            color = OrbitBone.copy(alpha = 0.55f),
            fontSize = 14.sp,
            modifier = Modifier.padding(horizontal = 18.dp)
        )
        Spacer(Modifier.height(16.dp))
        Box(
            Modifier.padding(horizontal = 18.dp).fillMaxWidth().height(52.dp)
                .clip(RoundedCornerShape(16.dp)).background(OrbitSignal)
                .noRippleClickable {
                    if (!signedIn) onNeedSignIn() else onGoLive()
                },
            contentAlignment = Alignment.Center
        ) {
            Text("Go Live", color = OrbitVoid, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(18.dp))
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Looking for live rooms", color = OrbitBone.copy(alpha = 0.6f))
            }
            live.isEmpty() -> Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text("No one is live yet. Start the first room.", color = OrbitBone.copy(alpha = 0.65f), fontSize = 15.sp)
            }
            else -> LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(live, key = { it.id }) { stream ->
                    LiveDiscoveryRow(stream, now) { onOpen(stream) }
                }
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
            .noRippleClickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(52.dp).clip(CircleShape).background(OrbitVoid), contentAlignment = Alignment.Center) {
            Text(stream.hostHandle.firstOrNull()?.uppercase() ?: "?", color = OrbitBone, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            AvatarPhoto(stream.hostHandle, Modifier.fillMaxSize().clip(CircleShape))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("@${stream.hostHandle}", color = OrbitBone, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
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
                Text("${LiveLogic.compactCount(stream.viewerCount)} watching", color = OrbitBone.copy(alpha = 0.6f), fontSize = 12.sp)
                Text(LiveLogic.elapsedLabel(stream.startedAt, now), color = OrbitBone.copy(alpha = 0.6f), fontSize = 12.sp, style = OrbitType.tabular)
            }
        }
        LivePulseDot(true)
    }
}

@Composable
internal fun LiveHomePill(active: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(RoundedCornerShape(OrbitRadius.pill))
            .background(OrbitVoid.copy(alpha = 0.45f))
            .noRippleClickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LivePulseDot(active)
        Spacer(Modifier.width(6.dp))
        Text("LIVE", color = OrbitBone, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
    }
}
