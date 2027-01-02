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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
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
    onClose: () -> Unit, onGoLive: () -> Unit, onOpen: (LiveStream) -> Unit, onNeedSignIn: () -> Unit, onProfile: (String) -> Unit
) {
    val context = LocalContext.current
    var live by remember { mutableStateOf(streams) }
    var loading by remember { mutableStateOf(streams.isEmpty()) }
    var failed by remember { mutableStateOf(false) }
    var tries by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    val dates = remember { LiveDates(context.applicationContext, scope) }
    val turnOnAlerts = rememberTurnOnAlerts { }
    var dropping by remember { mutableStateOf<LiveDate?>(null) }
    // Null while nobody is searching.
    var typed by remember { mutableStateOf<String?>(null) }
    var found by remember { mutableStateOf(emptyList<LiveStream>()) }
    LaunchedEffect(typed) {
        found = emptyList()
        if (LiveLogic.searchWords(typed.orEmpty()).length < 2) return@LaunchedEffect
        delay(350)
        found = runCatching { LiveRepository.search(context, typed.orEmpty()) }.getOrNull().orEmpty()
    }
    BackHandler { if (typed != null) typed = null else onClose() }
    LaunchedEffect(tries) { while (true) { dates.load(); delay(40_000) } }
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
    LiveListPage(
        (live + found).distinctBy { it.id }, loading, failed, signedIn, mayHost, onClose, onGoLive, onOpen, onNeedSignIn, onRetry = { loading = true; tries++ },
        typed = typed, onTyped = { typed = it }, liveNow = live.size,
        soon = dates.list.orEmpty(), soonBusy = dates.busy, onHost = { if (it.mine) onGoLive() else onProfile(it.host) },
        onAct = { d ->
            if (!signedIn) onNeedSignIn()
            else if (d.mine) dropping = d
            else dates.remind(d, !d.reminded) {
                if (d.reminded) Notice.show("Reminder off")
                // Asking to be told is no use on a phone that isn't allowed to tell.
                else if (!Alerts.on || !Alerts.allowed(context)) turnOnAlerts()
                else Notice.show("We'll tell you when it starts")
            }
        }
    )
    dropping?.let { d -> LiveDropPlan(d, onYes = { dropping = null; dates.drop { Notice.show("Schedule cancelled") } }, onNo = { dropping = null }) }
}

@Composable
internal fun LiveListPage(
    live: List<LiveStream>, loading: Boolean, failed: Boolean, signedIn: Boolean, mayHost: Boolean,
    onClose: () -> Unit, onGoLive: () -> Unit, onOpen: (LiveStream) -> Unit, onNeedSignIn: () -> Unit, onRetry: () -> Unit,
    soon: List<LiveDate> = emptyList(), soonBusy: Boolean = false, onHost: (LiveDate) -> Unit = {}, onAct: (LiveDate) -> Unit = {}, now: Long = System.currentTimeMillis(),
    /** What somebody searches for, or null. */
    typed: String? = null, onTyped: (String?) -> Unit = {}, liveNow: Int = live.size
) {
    var topic by remember { mutableStateOf("All") }
    val searching = typed != null && LiveLogic.searchWords(typed).isNotEmpty()
    fun wanted(title: String, host: String, kind: String) = if (searching) LiveLogic.matches(typed.orEmpty(), title, host, kind) else topic == "All" || kind.equals(topic, ignoreCase = true)
    val shown = live.filter { wanted(it.title, it.hostHandle, it.topic) }.sortedByDescending { it.viewerCount }
    val coming = soon.filter { wanted(it.title, it.host, it.topic) }
    Column(Modifier.fillMaxSize().background(OrbitVoid).statusBarsPadding().navigationBarsPadding()) {
        if (typed != null) Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp, top = OrbitSpace.xs, bottom = OrbitSpace.sm), verticalAlignment = Alignment.CenterVertically) {
            val box = remember { androidx.compose.ui.focus.FocusRequester() }
            LaunchedEffect(Unit) { runCatching { box.requestFocus() } }
            LiveField(typed, "Title, host or kind", 40, Modifier.weight(1f).focusRequester(box), onValue = { onTyped(it) })
            Box(Modifier.size(OrbitSpace.touch).noRippleClickable(role = Role.Button) { onTyped(null) }, contentAlignment = Alignment.Center) { Icon(Ph.XBold, "Stop searching", tint = OrbitBone, modifier = Modifier.size(22.dp)) }
        } else {
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp, top = OrbitSpace.xs), verticalAlignment = Alignment.CenterVertically) {
                Text("Live", color = OrbitBone, fontSize = OrbitType.display, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp)
                if (liveNow > 0) Row(
                    Modifier.padding(start = 10.dp).clip(RoundedCornerShape(OrbitRadius.pill)).background(OrbitBone.copy(alpha = 0.10f)).padding(horizontal = 11.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    LivePulseDot(true)
                    Text("$liveNow live now", color = OrbitBone, fontSize = OrbitType.label, fontWeight = FontWeight.SemiBold, style = OrbitType.tabular)
                }
                Spacer(Modifier.weight(1f))
                Box(Modifier.size(OrbitSpace.touch).noRippleClickable(role = Role.Button) { onTyped("") }, contentAlignment = Alignment.Center) { Icon(Ph.MagnifyingGlassBold, "Search lives", tint = OrbitBone, modifier = Modifier.size(22.dp)) }
                Box(Modifier.size(OrbitSpace.touch).noRippleClickable(role = Role.Button, onClick = onClose), contentAlignment = Alignment.Center) { Icon(Ph.XBold, "Close", tint = OrbitBone, modifier = Modifier.size(22.dp)) }
            }
            LiveChips(DISCOVERY_TOPICS, topic, onSelect = { topic = it }, modifier = Modifier.padding(horizontal = 18.dp, vertical = OrbitSpace.sm))
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                loading && live.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { OrbitLoader() }
                shown.isNotEmpty() || coming.isNotEmpty() -> LiveGrid(shown, coming, if (searching) "No live like that right now" else if (topic == "All") "Nobody is live right now" else "Nobody is live in $topic", soonBusy, now, onOpen, onHost, onAct)
                searching -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { EmptyState("No live like that", "Try fewer words, or the host's name.") }
                live.isEmpty() && failed -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { ErrorState("Couldn't load lives", "Check your connection. Orbit keeps trying too.", onRetry = onRetry) }
                live.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState("Nobody is live right now", if (mayHost) "Go live and your followers hear about it." else "Lives by people on Orbit show up here. Hosting opens when you are $GROWN_UP.")
                }
                else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { EmptyState("Nobody is live in $topic", "Try another kind, or see all of them.") }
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

/** What is on, and under it what is coming. */
@Composable
private fun LiveGrid(shown: List<LiveStream>, coming: List<LiveDate>, nobody: String, busy: Boolean, now: Long, onOpen: (LiveStream) -> Unit, onHost: (LiveDate) -> Unit, onAct: (LiveDate) -> Unit) = LazyVerticalGrid(
    GridCells.Fixed(2), contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 18.dp),
    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
) {
    itemsIndexed(shown, key = { _, s -> s.id }, span = { i, _ -> GridItemSpan(if (i == 0) 2 else 1) }) { i, s -> LivePicture(s, large = i == 0) { onOpen(s) } }
    if (shown.isEmpty()) item(key = "nobody", span = { GridItemSpan(2) }) { Text("$nobody. This is coming up.", color = OrbitBone.copy(alpha = 0.6f), fontSize = OrbitType.body) }
    if (coming.isNotEmpty()) item(key = "soon", span = { GridItemSpan(2) }) {
        Column(Modifier.padding(top = OrbitSpace.sm)) {
            Text("Starting soon", color = OrbitBone, fontSize = OrbitType.section, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = OrbitSpace.xs))
            coming.forEach { d -> LiveSoonRow(d, now, busy, onHost = { onHost(d) }) { onAct(d) } }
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
