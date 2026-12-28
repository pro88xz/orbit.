package com.devbangs.orbit

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.flow.collectLatest
import java.util.UUID
import android.content.pm.PackageManager
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun LiveRoomScreen(
    start: LiveStream,
    catalog: List<LiveStream>,
    asHost: Boolean,
    following: Set<String>,
    onFollow: (String, Boolean) -> Unit,
    onOpenProfile: (String) -> Unit,
    onClose: () -> Unit,
    onNeedSignIn: () -> Unit,
    onReport: (ReportTarget) -> Unit,
    onBlock: (String) -> Unit,
    hostDraft: LiveStudioDraft = LiveStudioDraft()
) {
    // Refreshes add new lives below. Reordering here would throw viewers out of the live they are watching.
    var rooms by remember(start.id) { mutableStateOf(if (asHost) listOf(start) else LiveLogic.extendRooms(listOf(start), catalog)) }
    LaunchedEffect(catalog) { if (!asHost) rooms = LiveLogic.extendRooms(rooms, catalog) }
    val pager = rememberPagerState { rooms.size }
    BackHandler(enabled = !asHost, onBack = onClose)
    VerticalPager(state = pager, userScrollEnabled = !asHost, key = { rooms[it].id }, modifier = Modifier.fillMaxSize()) { page ->
        val stream = rooms[page]
        LiveRoomPage(
            stream = stream,
            asHost = asHost && stream.id == start.id,
            following = stream.hostHandle in following,
            active = page == pager.settledPage,
            onFollow = onFollow,
            onOpenProfile = onOpenProfile,
            onClose = onClose,
            onNeedSignIn = onNeedSignIn,
            onReport = onReport,
            onBlock = onBlock,
            hostDraft = hostDraft
        )
    }
}

private fun can(context: Context, permission: String) =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

/** Which panel is open over the live. Only one at a time. */
private enum class LivePanel { None, Tools, Ask, Stage, Poll, Stats, EndLive, Invite, Person, Safety, About, Block }

@Composable
private fun LiveRoomPage(
    stream: LiveStream,
    asHost: Boolean,
    following: Boolean,
    active: Boolean,
    onFollow: (String, Boolean) -> Unit,
    onOpenProfile: (String) -> Unit,
    onClose: () -> Unit,
    onNeedSignIn: () -> Unit,
    onReport: (ReportTarget) -> Unit,
    onBlock: (String) -> Unit,
    hostDraft: LiveStudioDraft
) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    // The engine owns the camera, mic and light. The screen only shows what the engine says is on.
    val engine = remember(stream.id) {
        LiveEngine(context).also {
            if (asHost) it.applyHostMedia(hostDraft.cameraOn, hostDraft.micOn, hostDraft.frontCamera, hostDraft.torch)
        }
    }
    val engineState by engine.state.collectAsState()
    var ui by remember(stream.id) { mutableStateOf(LiveRoomUi(stream = stream, role = if (asHost) LiveRole.Host else LiveRole.Viewer)) }
    var tools by remember(stream.id) { mutableStateOf(if (asHost) LiveToolLogic.startState(stream.topic) else LiveToolState()) }
    var panel by remember(stream.id) { mutableStateOf(LivePanel.None) }
    var draft by remember(stream.id) { mutableStateOf("") }
    var pollQuestion by remember { mutableStateOf("") }
    var pollOptions by remember { mutableStateOf(listOf("", "")) }
    val sparks = remember(stream.id) { mutableStateListOf<Long>() }
    var sparkSeq by remember { mutableLongStateOf(0L) }
    var unsentSparks by remember(stream.id) { mutableIntStateOf(0) }
    var sparkCount by remember(stream.id) { mutableIntStateOf(stream.totalReactions) }
    var peak by remember(stream.id) { mutableIntStateOf(stream.peakViewers) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var voted by remember(stream.id) { mutableStateOf(emptySet<String>()) }
    val follower = remember(stream.id) { LiveFollower(stream.id, ask = { LiveRepository.catchUp(context, stream.id, it) }) }
    val feed by follower.feed.collectAsState()
    val safety = remember(stream.id) { LiveSafetyActions(context, scope, stream.id, follower) }
    val rules = rememberLiveRules()
    val power = when { asHost -> LivePower.Host; feed.me.mod -> LivePower.Mod; else -> LivePower.None }
    /** The comment someone tapped, and who they are about to block. */
    var about by remember(stream.id) { mutableStateOf<LiveMessage?>(null) }
    var blocking by remember(stream.id) { mutableStateOf("") }
    // Blocking reaches the server in a moment. Here it counts straight away.
    val blocks = remember(feed, panel) { SafetyStore.blocked(context) }
    /** The comment that didn't get an answer, and its id. Sending the same words again must not say them twice. */
    var unsent by remember(stream.id) { mutableStateOf<Pair<String, String>?>(null) }
    var mySeat by remember(stream.id) { mutableStateOf<LiveGuestStatus?>(null) }
    var hostAway by remember(stream.id) { mutableStateOf(false) }
    var ending by remember(stream.id) { mutableStateOf(false) }
    var asked by remember(stream.id) { mutableStateOf(false) }
    var joinTick by remember(stream.id) { mutableIntStateOf(0) }
    val me = remember { Session.userId(context) }
    val signedIn = Auth.email(context) != null
    val onStage = ui.role != LiveRole.Viewer
    val connected = engineState.link == LiveLinkState.Connected
    val current = ui.stream ?: stream
    val asksTool = LiveToolLogic.asksTool(current.topic)
    val hudAlpha by animateFloatAsState(if (ui.cleanView) 0f else 1f, OrbitMotion.component(), label = "liveHud")

    fun act(action: LiveToolAction) { tools = LiveToolLogic.reduce(tools, action, System.currentTimeMillis()) }

    fun finish(ended: LiveStream) {
        engine.disconnect()
        panel = LivePanel.None
        ui = LiveLogic.reduce(ui, LiveRoomEvent.Ended(LiveLogic.summaryOf(ended, ui.messages.size, System.currentTimeMillis())))
    }

    fun endLive() {
        if (ending) return
        ending = true
        scope.launch {
            val ended = LiveRepository.endStream(context, stream.id)
            if (ended != null && !ended.live) LiveHosting.clear(context, stream.id)
            // Offline: the picture stops now, and LiveHosting tells the server as soon as there is signal.
            else Notice.show("You're offline. Your live closes as soon as you're back.")
            finish(ended ?: current)
        }
    }

    DisposableEffect(active) {
        val window = (view.context as? android.app.Activity)?.window
        if (active) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            engine.disconnect()
        }
    }

    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        asked = true
        joinTick++
    }
    val share = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val permission = result.data
        if (result.resultCode == Activity.RESULT_OK && permission != null) scope.launch {
            Notice.show(if (engine.startScreenShare(permission)) "Viewers see your screen. Open your game." else "Couldn't share your screen")
        }
    }

    // One place decides how this phone is connected. Changing role, permissions or Retry starts it again.
    val canCamera = can(context, Manifest.permission.CAMERA)
    val canMic = can(context, Manifest.permission.RECORD_AUDIO)
    LaunchedEffect(active, ui.role, joinTick, signedIn) {
        if (!active || !signedIn || ui.ended || ui.banned) return@LaunchedEffect
        val role = ui.role
        if (role != LiveRole.Viewer) {
            if (!asked && (!canCamera || !canMic)) {
                ask.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
                return@LaunchedEffect
            }
            if (!canCamera && !canMic) return@LaunchedEffect
            val s = engine.state.value
            engine.applyHostMedia(s.cameraOn && canCamera, s.micOn && canMic, s.frontCamera, s.torch)
        }
        if (role == LiveRole.Host) LiveHosting.mark(context, stream.id)
        engine.join(publish = role != LiveRole.Viewer, music = stream.topic == "Music") {
            LiveRepository.fetchToken(context, stream.id, role)
        }
    }

    LaunchedEffect(engineState) {
        ui = LiveLogic.reduce(
            ui,
            LiveRoomEvent.EngineSync(
                link = engineState.link,
                localPreview = engineState.localPreview,
                quality = engineState.quality,
                error = engineState.error,
                keysConfigured = engineState.keysConfigured
            )
        ).copy(cameraOn = engineState.cameraOn, micOn = engineState.micOn, torch = engineState.torch, frontCamera = engineState.frontCamera)
    }

    // What the host puts on the live reaches everyone at once, again for late joiners, and again in case it got lost.
    LaunchedEffect(tools.rev, connected) {
        if (asHost && connected) engine.send(LiveToolLogic.encodeTools(tools, System.currentTimeMillis()))
    }
    LaunchedEffect(asHost, active) {
        if (!asHost || !active) return@LaunchedEffect
        launch {
            engine.joined.collectLatest {
                delay(400)
                engine.send(LiveToolLogic.encodeTools(tools, System.currentTimeMillis()))
            }
        }
        while (true) {
            delay(10_000)
            engine.send(LiveToolLogic.encodeTools(tools, System.currentTimeMillis()))
        }
    }

    fun showSparks(count: Int) {
        repeat(count.coerceAtMost(5)) {
            if (sparks.size >= 24) return
            sparkSeq += 1L
            val id = sparkSeq
            sparks.add(id)
            scope.launch { delay(1500); sparks.remove(id) }
        }
    }

    LaunchedEffect(engine) {
        val handles = mutableMapOf<String, String>()
        engine.incoming.collect { (from, signal) ->
            when (signal) {
                // Only the host may change what is on the live. The sender is checked by the server, not by the message.
                is LiveSignal.Tools -> if (!asHost && from == stream.hostId) tools = LiveToolLogic.accept(tools, signal.state)
                is LiveSignal.Ask -> if (asHost && follower.feed.value.desk?.let { d -> d.removed.any { it.userId == from } || d.mutedUntil(from, System.currentTimeMillis()) != null } != true) launch {
                    val handle = handles[from] ?: LiveRepository.handleOf(context, from)?.also { handles[from] = it } ?: "orbit"
                    act(LiveToolAction.Ask(LiveAsk(signal.id, from, handle, signal.text)))
                }
                is LiveSignal.Vote -> if (asHost && follower.feed.value.desk?.removed.orEmpty().none { it.userId == from }) act(LiveToolAction.Vote(signal.id, from))
                is LiveSignal.Sparks -> { sparkCount += signal.count; showSparks(signal.count) }
            }
        }
    }

    // Taps are gathered for a moment. One request per tap would swamp the server in a busy live.
    LaunchedEffect(engine, active) {
        while (active) {
            delay(800)
            val count = unsentSparks.coerceAtMost(LiveToolLogic.MAX_SPARKS)
            if (count == 0) continue
            unsentSparks -= count
            launch { LiveRepository.incrementReactions(context, stream.id, count) }
            engine.send(LiveToolLogic.encodeSparks(count), reliable = false)
        }
    }

    LaunchedEffect(active) {
        while (active) {
            now = System.currentTimeMillis()
            delay(500)
        }
    }

    val approved = LiveLogic.approvedGuests(ui.guests)
    val audience = LiveLogic.audience(engineState.present, approved.mapTo(HashSet()) { it.userId })
    val viewers = if (asHost && connected) audience else current.viewerCount
    // Chat, polls, guests and the rest arrive by themselves. This asks only on arrival, when something got lost, and now
    // and then to be sure. A host's asking is also how the server knows the live is still on.
    val situation by rememberUpdatedState(LiveSituation(connected, onAir = asHost && connected, present = audience.takeIf { asHost && connected }))
    LaunchedEffect(active, stream.id, signedIn) {
        if (active && signedIn && !ui.ended && !ui.banned) follower.run { situation }
    }
    LaunchedEffect(engine) { engine.sealed.collect { follower.heard(it) } }
    // A fresh connection may have missed something, and the count is worth sending while people come and go.
    LaunchedEffect(connected) { if (connected) follower.soon() }
    LaunchedEffect(audience) { if (asHost && connected) { peak = maxOf(peak, audience); follower.soon(2_000) } }
    LaunchedEffect(follower) {
        follower.feed.collect { feed ->
            ui = LiveLogic.reduce(ui, LiveRoomEvent.Feed(feed))
            if (ui.banned) { engine.disconnect(); return@collect }
            val fresh = feed.doc?.stream ?: return@collect
            peak = maxOf(peak, fresh.viewerCount, fresh.peakViewers)
            sparkCount = maxOf(sparkCount, fresh.totalReactions)
            if (!fresh.live && !ending && ui.summary == null) {
                if (asHost) LiveHosting.clear(context, stream.id)
                finish(fresh)
                return@collect
            }
            if (!asHost) {
                val seat = feed.me.seat
                // Being let on stage turns on a camera, so it always needs a yes from the person first.
                if (seat == LiveGuestStatus.Approved && mySeat != seat && ui.role == LiveRole.Viewer) panel = LivePanel.Invite
                if (seat != LiveGuestStatus.Approved && ui.role == LiveRole.Cohost) {
                    ui = ui.copy(role = LiveRole.Viewer)
                    Notice.show("You left the stage")
                }
                mySeat = seat
            }
        }
    }

    var wasMod by remember(stream.id) { mutableStateOf(false) }
    LaunchedEffect(power) {
        if (power == LivePower.Mod) Notice.show("You're a moderator for @${stream.hostHandle}")
        else if (wasMod) { if (panel == LivePanel.Safety) panel = LivePanel.None; Notice.show("You no longer moderate this live") }
        wasMod = power == LivePower.Mod
    }
    val silence = LiveSafetyLogic.silence(feed.me, power, current.commentsOn, now)

    val hostHere = asHost || stream.hostId in engineState.present
    LaunchedEffect(connected, hostHere) {
        hostAway = false
        if (connected && !hostHere) {
            delay(5000)
            hostAway = true
        }
    }

    val elapsed = LiveLogic.elapsedLabel(current.startedAt, now)
    val cooldown = LiveLogic.slowModeRemainingMs(current.slowModeSeconds, ui.lastSentAtMs, now)
    val seats = buildList {
        add(LiveSeat(current.hostId, current.hostHandle, true, asHost && !ui.cameraOn, asHost && !ui.micOn, current.hostId in engineState.speakingIds))
        approved.filter { it.userId in engineState.present || (it.userId == me && ui.role == LiveRole.Cohost) }
            .forEach { g -> add(LiveSeat(g.userId, g.userHandle, false, cameraOff = false, micOff = false, speaking = g.userId in engineState.speakingIds)) }
    }.take(4)

    fun spark() {
        if (!signedIn) { onNeedSignIn(); return }
        sparkCount += 1
        unsentSparks += 1
        showSparks(1)
    }

    fun toggleScreen() {
        if (engineState.sharingScreen) { scope.launch { engine.stopScreenShare() }; return }
        if (!connected) { Notice.show("Wait until you're connected"); return }
        val manager = context.getSystemService(MediaProjectionManager::class.java) ?: return
        runCatching { share.launch(manager.createScreenCaptureIntent()) }.onFailure { Notice.show("This phone can't share its screen") }
    }

    if (asHost) BackHandler(enabled = ui.summary == null) { panel = LivePanel.EndLive }

    Box(
        Modifier.fillMaxSize().background(OrbitVoid).pointerInput(Unit) {
            detectHorizontalDragGestures { _, drag ->
                if (drag > 24f) ui = LiveLogic.reduce(ui, LiveRoomEvent.Clean(true))
                if (drag < -24f) ui = LiveLogic.reduce(ui, LiveRoomEvent.Clean(false))
            }
        }
    ) {
        val seatVideo: @Composable (LiveSeat) -> Unit = { seat ->
            val local = (asHost && seat.host) || (ui.role == LiveRole.Cohost && seat.identity == me)
            // Never fall back to someone else's picture: a guest without video would appear as the host.
            val track = if (local) engineState.localVideo else engineState.remoteVideo[seat.identity]
            Box(Modifier.fillMaxSize().background(OrbitVoid), contentAlignment = Alignment.Center) {
                when {
                    local && ui.cameraOn && track != null && !engineState.localPreview ->
                        LiveKitVideo(engine, track, mirror = ui.frontCamera, modifier = Modifier.fillMaxSize())
                    local && ui.cameraOn && canCamera ->
                        LiveCameraPreview(
                            engine,
                            ui.frontCamera,
                            enabled = active && engineState.previewActive,
                            modifier = Modifier.fillMaxSize()
                        )
                    !local && track != null ->
                        LiveKitVideo(engine, track, mirror = false, modifier = Modifier.fillMaxSize())
                    local -> LiveAudioWaveform(engine.micLevel, active = ui.micOn, modifier = Modifier.fillMaxWidth().height(140.dp).padding(32.dp))
                    else -> LiveVoiceOnly(seat.handle, seat.speaking)
                }
            }
        }
        val screen = engineState.remoteScreens.values.firstOrNull()
        if (screen != null) {
            LiveKitVideo(engine, screen, mirror = false, modifier = Modifier.fillMaxSize(), fit = true)
            if (engineState.remoteVideo[current.hostId] != null) {
                Box(
                    Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 64.dp, end = 12.dp)
                        .size(width = 96.dp, height = 136.dp).clip(RoundedCornerShape(OrbitRadius.input))
                ) { seatVideo(seats.first()) }
            }
        } else LiveStageGrid(seats, Modifier.fillMaxSize(), seatVideo)
        LiveFrontFillLight(enabled = active && onStage && ui.cameraOn && ui.frontCamera && ui.torch)
        LiveReactionLayer(sparks)
        if (hostAway && !ui.ended) {
            Text(
                "The host will be right back", color = OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.Center).clip(RoundedCornerShape(OrbitRadius.pill))
                    .background(OrbitVoid.copy(alpha = 0.55f)).padding(horizontal = 16.dp, vertical = 10.dp)
            )
        }
        Column(Modifier.fillMaxSize().graphicsLayer { alpha = hudAlpha }) {
            // Hidden controls must not take taps, or clean view ends lives by accident.
            if (hudAlpha > 0f) {
                LiveTopBar(
                    stream = current,
                    viewers = viewers,
                    elapsed = elapsed,
                    quality = ui.quality,
                    reconnecting = ui.link == LiveLinkState.Reconnecting,
                    following = following,
                    isHost = asHost,
                    sparks = sparkCount,
                    onOpenStats = { panel = LivePanel.Stats },
                    onFollow = { if (signedIn) onFollow(current.hostHandle, !following) else onNeedSignIn() },
                    onClose = { if (asHost) panel = LivePanel.EndLive else onClose() },
                    onOpenProfile = { if (!asHost) panel = LivePanel.About }
                )
                val bannerKind = LiveLogic.previewBannerKind(
                    keysConfigured = ui.keysConfigured || ui.error != null || ui.link == LiveLinkState.Failed,
                    link = ui.link,
                    localPreview = ui.localPreview && onStage,
                    localVideoPresent = engineState.localVideo != null,
                    error = ui.error,
                    dismissed = ui.previewBannerDismissed
                )
                LivePreviewBanner(
                    visible = bannerKind != LivePreviewBannerKind.Hidden,
                    message = LiveLogic.previewBannerMessage(bannerKind, ui.error).orEmpty(),
                    onDismiss = { ui = LiveLogic.reduce(ui, LiveRoomEvent.Banner(true)) },
                    onRetry = if (bannerKind == LivePreviewBannerKind.ConnectionError) {
                        {
                            ui = LiveLogic.reduce(ui, LiveRoomEvent.Banner(false))
                            joinTick++
                        }
                    } else null,
                    modifier = Modifier.padding(horizontal = 14.dp)
                )
                if (ui.link == LiveLinkState.Reconnecting) {
                    Text("Reconnecting", color = OrbitClay, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                }
                if (engineState.howling) {
                    LiveTip(
                        if (onStage) "Another phone is playing your live near you. Move it away or turn it down."
                        else "This phone is too close to the host. Move away or use headphones.",
                        Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
                    )
                }
                if (engineState.sharingScreen) {
                    Row(
                        Modifier.padding(horizontal = 14.dp, vertical = 4.dp).clip(RoundedCornerShape(OrbitRadius.pill))
                            .background(OrbitBone).noRippleClickable { toggleScreen() }.padding(horizontal = 12.dp, vertical = 8.dp)
                    ) { Text("Sharing your screen · Stop", color = OrbitVoid, fontSize = OrbitType.label, fontWeight = FontWeight.Bold) }
                }
                LiveToolShelf(
                    tools, sparkCount, viewers, isHost = asHost, onAnswered = { act(LiveToolAction.Answered) },
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
                Spacer(Modifier.weight(1f))
                ui.poll?.let { poll ->
                    LivePollCard(
                        poll = poll,
                        votes = ui.pollCounts,
                        myVote = ui.myVote,
                        isHost = asHost,
                        onVote = { idx ->
                            if (!signedIn) onNeedSignIn()
                            else scope.launch {
                                if (LiveRepository.vote(context, poll.id, idx)) follower.mine { it.copy(me = it.me.copy(vote = idx)) }
                                else Notice.show("Couldn't vote. Try again.")
                            }
                        },
                        onEnd = {
                            scope.launch {
                                if (LiveRepository.closePoll(context, poll.id)) follower.mine { it.copy(doc = it.doc?.copy(poll = null, counts = emptyList())) }
                                else Notice.show("Couldn't end the poll. Try again.")
                            }
                        },
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
                Box(Modifier.fillMaxWidth()) {
                    LiveBottomFade(Modifier.align(Alignment.BottomCenter))
                    Column(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            .navigationBarsPadding()
                            .imePadding()
                    ) {
                        LiveChatFeed(
                            messages = if (blocks.isEmpty()) ui.messages else ui.messages.filter { it.authorHandle.lowercase() !in blocks },
                            pinnedText = current.pinnedMessageText,
                            onOpen = { msg -> about = msg; panel = LivePanel.Person }
                        )
                        Row(Modifier.fillMaxWidth().padding(end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            LiveComposer(
                                value = draft,
                                onValue = { draft = it.take(300) },
                                cooldownMs = cooldown,
                                enabled = signedIn && !ui.banned && current.live && silence == null,
                                silence = silence,
                                onSend = {
                                    val body = draft
                                    if (!LiveLogic.canSendChat(current.slowModeSeconds, ui.lastSentAtMs, System.currentTimeMillis(), body, ui.banned)) return@LiveComposer
                                    draft = ""
                                    scope.launch {
                                        val id = unsent?.takeIf { it.first == body }?.second ?: UUID.randomUUID().toString()
                                        val answer = LiveRepository.say(context, current.id, id, body)
                                        val sent = answer.got
                                        if (sent != null) {
                                            unsent = null
                                            ui = LiveLogic.reduce(ui, LiveRoomEvent.Sent(System.currentTimeMillis()))
                                            follower.mine { it.copy(messages = LiveFeedLogic.mix(it.messages, listOf(sent))) }
                                            if (sent.held) Notice.show("The host checks this comment first")
                                        } else {
                                            unsent = body to id
                                            // Give the words back, unless they already started on the next ones.
                                            if (draft.isEmpty()) draft = body
                                            Notice.show(answer.refusal ?: "Couldn't send. Try again.")
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            )
                            // Sparks come from the people watching, so a host has nothing to tap here.
                            if (!asHost) LiveReactionTrigger(onSpark = { spark() })
                        }
                        LiveCommandDock(
                            performing = onStage,
                            isHost = asHost,
                            cameraOn = ui.cameraOn,
                            micOn = ui.micOn,
                            torch = ui.torch,
                            listening = engineState.listening,
                            pendingGuests = LiveLogic.requestedGuests(ui.guests).size,
                            waitingAsks = tools.asks.size + (feed.desk?.heldCount ?: 0),
                            held = if (power == LivePower.Mod) feed.desk?.heldCount ?: 0 else null,
                            ask = asksTool.takeIf { !asHost && tools.asksOpen },
                            seat = if (!asHost && current.allowGuests) LiveSeatButton.of(ui.role, mySeat) else null,
                            onFlip = { scope.launch { engine.flipCamera() } },
                            onMic = { scope.launch { engine.setMic(!engineState.micOn) } },
                            onCamera = { scope.launch { engine.setCamera(!engineState.cameraOn) } },
                            onTorch = {
                                if (!engineState.torchReady) Notice.show("This camera has no light")
                                else engine.setTorch(!engineState.torch)
                            },
                            onListen = { engine.setListening(!engineState.listening) },
                            onTools = { panel = LivePanel.Tools },
                            onStage = { panel = LivePanel.Stage },
                            onAsk = {
                                if (!signedIn) onNeedSignIn()
                                else if (feed.me.mutedUntil != null && silence != null) Notice.show(silence)
                                else panel = LivePanel.Ask
                            },
                            onSeat = {
                                if (!signedIn) onNeedSignIn()
                                else if (Ages.limited) Notice.show("Joining on camera is for people $GROWN_UP and over")
                                else scope.launch {
                                    if (ui.role == LiveRole.Cohost || mySeat == LiveGuestStatus.Requested) {
                                        val seat = follower.feed.value.me.seatId
                                        if (seat != null && LiveRepository.setGuestStatus(context, seat, LiveGuestStatus.Left)) {
                                            mySeat = LiveGuestStatus.Left
                                            follower.mine { it.copy(me = it.me.copy(seat = LiveGuestStatus.Left)) }
                                            ui = ui.copy(role = LiveRole.Viewer)
                                        } else Notice.show("Couldn't do that. Try again.")
                                    } else {
                                        val seat = LiveRepository.requestSeat(context, current.id)
                                        if (seat != null) {
                                            mySeat = LiveGuestStatus.Requested
                                            follower.mine { it.copy(me = it.me.copy(seat = seat.status, seatId = seat.id)) }
                                            Notice.show("Asked to join")
                                        } else Notice.show("Couldn't ask. Try again.")
                                    }
                                }
                            },
                            onSafety = { panel = LivePanel.Safety },
                            onMore = { panel = LivePanel.About }
                        )
                    }
                }
            }
        }
        if (ui.cleanView) {
            BackHandler { ui = LiveLogic.reduce(ui, LiveRoomEvent.Clean(false)) }
            Box(
                Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp).size(OrbitSpace.touch).clip(CircleShape)
                    .background(OrbitVoid.copy(alpha = 0.45f))
                    .noRippleClickable { ui = LiveLogic.reduce(ui, LiveRoomEvent.Clean(false)) },
                contentAlignment = Alignment.Center
            ) { Icon(Ph.EyeBold, "Show controls", tint = OrbitBone, modifier = Modifier.size(20.dp)) }
        }
        if (onStage && !canCamera && !canMic && asked) {
            Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Orbit needs your camera or microphone", color = OrbitBone, fontSize = OrbitType.section, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                LiveButton("Open settings") {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                }
                Spacer(Modifier.height(8.dp))
                LiveButton("Try again", quiet = true) { asked = false; joinTick++ }
            }
        }
        if (!signedIn) {
            Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Log in to watch live", color = OrbitBone, fontSize = OrbitType.section, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                LiveButton("Log in or sign up", onClick = onNeedSignIn)
            }
        }
        when (panel) {
            LivePanel.None -> Unit
            LivePanel.Tools -> LiveToolsSheet(
                current.topic, tools, sparkCount, viewers, engineState.sharingScreen, ui.poll != null, feed.desk?.heldCount ?: 0,
                onSafety = { panel = LivePanel.Safety },
                onAction = { act(it) },
                onShare = { toggleScreen() },
                onPoll = { panel = LivePanel.Poll },
                onStats = { panel = LivePanel.Stats },
                onClean = { ui = LiveLogic.reduce(ui, LiveRoomEvent.Clean(true)) },
                onClose = { if (panel == LivePanel.Tools) panel = LivePanel.None }
            )
            LivePanel.Person -> about?.let { msg ->
                val who = LivePerson(msg.userId, msg.authorHandle)
                LivePersonSheet(
                    msg, mine = msg.userId == me, power = power, canAct = LiveSafetyLogic.canActOn(power, msg.userId, me, stream.hostId, feed.desk),
                    isMod = feed.desk?.mods.orEmpty().any { it.userId == msg.userId }, mutedUntil = feed.desk?.mutedUntil(msg.userId, now), now = now,
                    onPin = { scope.launch { if (!LiveRepository.pinMessage(context, current.id, msg)) Notice.show("Couldn't pin that. Try again.") } },
                    onTakeDown = { safety.takeDown(msg.id) }, onMute = { safety.mute(who, it) }, onUnmute = { safety.unmute(who) }, onRemove = { safety.remove(who) },
                    onModerator = { safety.moderator(who, it) }, onProfile = { onOpenProfile(msg.authorHandle) },
                    onReport = { onReport(ReportTarget("live_comment", msg.id, msg.authorHandle)) },
                    onBlock = { blocking = msg.authorHandle; panel = LivePanel.Block }, onClose = { panel = LivePanel.None }
                )
            }
            LivePanel.Safety -> LiveSafetySheet(power, current, feed.desk ?: LiveDesk(), now, safety, rules.takeIf { asHost }) { panel = LivePanel.None }
            LivePanel.About -> LiveAboutSheet(
                current.hostHandle, onProfile = { onOpenProfile(current.hostHandle) }, onClean = { ui = LiveLogic.reduce(ui, LiveRoomEvent.Clean(true)) },
                onReport = { if (signedIn) onReport(ReportTarget("live", stream.id, current.hostHandle)) else onNeedSignIn() },
                onBlock = { if (signedIn) { blocking = current.hostHandle; panel = LivePanel.Block } else onNeedSignIn() }, onClose = { panel = LivePanel.None }
            )
            LivePanel.Block -> LiveConfirm(
                "Block @$blocking?", if (blocking.equals(current.hostHandle, true)) "You leave this live, and you won't see each other anywhere in Orbit." else if (asHost) "They leave your live, and you won't see each other anywhere in Orbit." else "You won't see each other anywhere in Orbit. They aren't told.",
                yes = "Block", no = "Cancel", destructive = true,
                onYes = {
                    panel = LivePanel.None
                    onBlock(blocking)
                    if (blocking.equals(current.hostHandle, true)) onClose()
                },
                onNo = { panel = LivePanel.None }
            )
            LivePanel.Ask -> LiveAskSheet(
                asksTool ?: LiveTool.Questions, tools, me, voted,
                onSend = { text ->
                    scope.launch {
                        val sent = engine.send(LiveToolLogic.encodeAskMessage(UUID.randomUUID().toString(), text), to = stream.hostId)
                        Notice.show(if (sent) "Sent to the host" else "Couldn't send. Try again.")
                    }
                },
                onVote = { id -> voted = voted + id; scope.launch { engine.send(LiveToolLogic.encodeVote(id), to = stream.hostId) } },
                onClose = { panel = LivePanel.None }
            )
            LivePanel.Stats -> LiveStatsOverlay(
                watching = viewers,
                peakViewers = maxOf(peak, viewers),
                sparks = sparkCount,
                messages = ui.messages.size,
                elapsed = elapsed,
                localPreview = ui.localPreview,
                quality = ui.quality,
                reconnecting = ui.link == LiveLinkState.Reconnecting,
                keysConfigured = ui.keysConfigured,
                connectionError = ui.error,
                onClose = { panel = LivePanel.None }
            )
            LivePanel.Stage -> LiveStageSheet(
                guests = ui.guests,
                isHost = asHost,
                onSet = { g, status ->
                    scope.launch {
                        if (LiveRepository.setGuestStatus(context, g.id, status)) {
                            // Shown straight away. The server's own list follows in a moment.
                            follower.mine { feed ->
                                val stage = feed.doc?.stage.orEmpty().filter { it.id != g.id } + listOf(g.copy(status = status)).filter { status == LiveGuestStatus.Approved }
                                feed.copy(asking = feed.asking.filter { it.id != g.id }, doc = feed.doc?.copy(stage = stage))
                            }
                        } else Notice.show("Couldn't do that. Try again.")
                    }
                },
                onClose = { panel = LivePanel.None }
            )
            LivePanel.Poll -> LivePollComposer(
                question = pollQuestion,
                options = pollOptions,
                onQuestion = { pollQuestion = it.take(140) },
                onOption = { i, v -> pollOptions = pollOptions.toMutableList().also { it[i] = v.take(40) } },
                onAdd = { if (pollOptions.size < 4) pollOptions = pollOptions + "" },
                onLaunch = {
                    scope.launch {
                        val poll = LiveRepository.launchPoll(context, current.id, pollQuestion, pollOptions)
                        if (poll == null) { Notice.show("Couldn't start the poll. Try again."); return@launch }
                        follower.mine { it.copy(doc = it.doc?.copy(poll = poll, counts = emptyList()), me = it.me.copy(vote = null)) }
                        panel = LivePanel.None
                        pollQuestion = ""
                        pollOptions = listOf("", "")
                    }
                },
                onClose = { panel = LivePanel.None }
            )
            LivePanel.EndLive -> LiveConfirm(
                "End your live?", if (viewers == 1) "1 person is watching." else "${LiveLogic.compactCount(viewers)} people are watching.",
                yes = if (ending) "Ending" else "End live", no = "Keep going", destructive = true,
                onYes = { endLive() }, onNo = { panel = LivePanel.None }
            )
            LivePanel.Invite -> LiveConfirm(
                "You're invited on stage", "Everyone watching will see and hear you.",
                yes = "Join", no = "Not now",
                onYes = { panel = LivePanel.None; asked = false; ui = ui.copy(role = LiveRole.Cohost) },
                onNo = {
                    panel = LivePanel.None
                    scope.launch {
                        follower.feed.value.me.seatId?.let { LiveRepository.setGuestStatus(context, it, LiveGuestStatus.Left) }
                    }
                }
            )
        }
        if (ui.banned) {
            Box(Modifier.fillMaxSize().background(OrbitVoid.copy(alpha = 0.8f)).noRippleClickable { }, contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("You can't join this live.", color = OrbitBone, fontSize = 16.sp)
                    Spacer(Modifier.height(12.dp))
                    LiveButton("Leave", onClick = onClose)
                }
            }
        }
        ui.summary?.let { summary ->
            if (asHost) BackHandler(onBack = onClose)
            Box(Modifier.fillMaxSize().background(OrbitVoid.copy(alpha = 0.72f)).then(if (asHost) Modifier.noRippleClickable { } else Modifier), contentAlignment = Alignment.Center) {
                LiveSummaryCard(isHost = asHost, summary = summary.copy(peakViewers = maxOf(summary.peakViewers, peak), reactions = maxOf(summary.reactions, sparkCount)), onDone = onClose, modifier = Modifier.padding(24.dp))
            }
        }
    }
}

@Composable
private fun LiveStageSheet(
    guests: List<LiveGuest>,
    isHost: Boolean,
    onSet: (LiveGuest, LiveGuestStatus) -> Unit,
    onClose: () -> Unit
) {
    LiveSheet("Stage", onClose) {
        val rows = (if (isHost) LiveLogic.requestedGuests(guests) else emptyList()) + LiveLogic.approvedGuests(guests)
        val full = LiveLogic.approvedGuests(guests).size >= 3
        if (rows.isEmpty()) Text(if (isHost) "No requests yet." else "Only the host is on stage.", color = OrbitBone.copy(alpha = 0.6f), fontSize = OrbitType.body)
        rows.forEach { g ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("@${g.userHandle}", color = OrbitBone, fontSize = OrbitType.body, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                if (isHost && g.status == LiveGuestStatus.Requested) {
                    LiveButton(if (full) "Stage full" else "Let in", enabled = !full) { onSet(g, LiveGuestStatus.Approved) }
                    LiveButton("Decline", quiet = true) { onSet(g, LiveGuestStatus.Declined) }
                } else if (isHost) {
                    Text("Remove", color = OrbitClay, fontSize = OrbitType.label, fontWeight = FontWeight.Bold, modifier = Modifier.noRippleClickable { onSet(g, LiveGuestStatus.Removed) }.padding(12.dp))
                }
            }
        }
    }
}

@Composable
private fun LivePollComposer(
    question: String,
    options: List<String>,
    onQuestion: (String) -> Unit,
    onOption: (Int, String) -> Unit,
    onAdd: () -> Unit,
    onLaunch: () -> Unit,
    onClose: () -> Unit
) {
    LiveSheet("Poll", onClose) {
        LiveField(question, "Question", 140, onValue = onQuestion)
        options.forEachIndexed { i, opt ->
            Spacer(Modifier.height(8.dp))
            LiveField(opt, "Option ${i + 1}", 40) { onOption(i, it) }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (options.size < 4) LiveButton("Add option", Modifier.weight(1f), quiet = true, onClick = onAdd)
            LiveButton("Start poll", Modifier.weight(1f), enabled = LiveLogic.validPoll(question, options), onClick = onLaunch)
        }
    }
}
