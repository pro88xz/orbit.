package com.devbangs.orbit

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import kotlinx.coroutines.flow.collectLatest
import java.util.UUID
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
import androidx.compose.runtime.getValue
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
    hostDraft: LiveStudioDraft = LiveStudioDraft(),
    friends: Set<String> = emptySet(),
    taste: LiveTaste = LiveTaste(),
    /** Friends a live can be sent to. */
    people: List<SocialPerson> = emptyList(),
    /** Whether this is Android's small window right now, and what that one needs to know. */
    floating: Boolean = false,
    onFloat: (LiveFloat?) -> Unit = {}
) {
    // Refreshes add new lives below. Reordering here would throw viewers out of the live they are watching.
    var rooms by remember(start.id) { mutableStateOf(if (asHost) listOf(start) else LiveLogic.extendRooms(listOf(start), LiveOrder.next(catalog, taste, start))) }
    LaunchedEffect(catalog) { if (!asHost) rooms = LiveLogic.extendRooms(rooms, LiveOrder.next(catalog, taste, start)) }
    val pager = rememberPagerState { rooms.size }
    val scope = rememberCoroutineScope()
    BackHandler(enabled = !asHost, onBack = onClose)
    // Each live nobody opened themselves says once why it is here.
    val told = remember(start.id) { HashSet<String>() }
    LaunchedEffect(pager.settledPage) { rooms.getOrNull(pager.settledPage)?.let { if (it.id != start.id && told.add(it.id)) Notice.show(LiveOrder.why(it, taste, start)) } }
    // A swipe shouldn't take anyone off a stage.
    var standing by remember { mutableStateOf(false) }
    VerticalPager(state = pager, userScrollEnabled = !asHost && !standing && !floating, key = { rooms[it].id }, modifier = Modifier.fillMaxSize()) { page ->
        val stream = rooms[page]
        LiveRoomPage(
            stream = stream,
            asHost = asHost && stream.id == start.id,
            following = stream.hostHandle in following,
            active = page == pager.settledPage,
            onStanding = { standing = it },
            onOther = { other -> rooms = LiveLogic.extendRooms(rooms, listOf(other)); scope.launch { pager.animateScrollToPage(rooms.indexOfFirst { it.id == other.id }.coerceAtLeast(0)) } },
            go = LiveDoors(onFollow, onOpenProfile, onClose, onNeedSignIn, onReport, onBlock),
            hostDraft = hostDraft, follows = remember(following) { following.mapTo(HashSet()) { it.lowercase() } }, friends = remember(friends) { friends.mapTo(HashSet()) { it.lowercase() } },
            floating = floating, onFloat = onFloat,
            next = rooms.getOrNull(page + 1)?.takeIf { !asHost }?.let { n -> LiveUpNext(n, LiveOrder.why(n, taste, start)) { scope.launch { pager.animateScrollToPage(page + 1) } } },
            why = if (asHost || stream.id == start.id) null else LiveOrder.why(stream, taste, start), people = people
        )
    }
}

/** One live in the pager. It only puts the parts on top of each other: the picture, what is over it, and the open panel. */
@Composable
private fun LiveRoomPage(
    stream: LiveStream, asHost: Boolean, following: Boolean, active: Boolean, onStanding: (Boolean) -> Unit, onOther: (LiveStream) -> Unit, go: LiveDoors, hostDraft: LiveStudioDraft,
    follows: Set<String>, friends: Set<String>, floating: Boolean, onFloat: (LiveFloat?) -> Unit, next: LiveUpNext?, why: String?, people: List<SocialPerson>
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val room = remember(stream.id) { LiveRoom(context, scope, stream, asHost, hostDraft) }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        room.asked = true; room.look()
        // Someone still watching only needed it for a look at themselves. Their connection has nothing to do with it.
        if (room.onStage) room.joinTick++
    }
    val share = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val permission = result.data
        if (result.resultCode == Activity.RESULT_OK && permission != null) scope.launch {
            Notice.show(if (room.engine.startScreenShare(permission)) "Viewers see your screen. Open your game." else "Couldn't share your screen")
        }
    }
    val shareScreen = { room.toggleScreen { share.launch(it) } }
    // Blocking reaches the server in a moment. Here it counts straight away.
    androidx.compose.runtime.SideEffect { room.next = next; room.why = why; if (room.people != people) room.people = people }
    val blocks = remember(room.feed, room.panel) { SafetyStore.blocked(context) + SafetyStore.muted(context) }

    room.YourWay(active, follows, friends, { if (active) onFloat(it) }, go)
    val here = active && !room.away
    room.Connection(here) { permissions.launch(it) }
    room.News(here)
    if (asHost) BackHandler(enabled = room.ui.summary == null) { room.panel = LivePanel.EndLive } else room.WayOff(onStanding)
    Box(
        Modifier.fillMaxSize().background(OrbitVoid).pointerInput(room) {
            detectHorizontalDragGestures { _, drag ->
                if (drag > 24f && !room.listening) room.ui = LiveLogic.reduce(room.ui, LiveRoomEvent.Clean(true))
                if (drag < -24f) room.ui = LiveLogic.reduce(room.ui, LiveRoomEvent.Clean(false))
            }
        }
    ) {
        // One picture for the whole screen and for the small window. A new one would start black.
        if (floating || room.mode != LiveWatchMode.Listen) room.Picture(here, alone = floating)
        if (floating) { room.OverSmallWindow(); return@Box }
        room.Hud(following, blocks, go, shareScreen)
        room.InTheWay(go)
        room.Panels(blocks, go, shareScreen) { permissions.launch(it) }
        room.TheEnd(following, onOther, go)
    }
}

/** The picture, the voice and what the host puts up: everything that goes over the streaming connection. */
@Composable
private fun LiveRoom.Connection(active: Boolean, askFor: (Array<String>) -> Unit) {
    val view = LocalView.current
    DisposableEffect(active) { onDispose { engine.disconnect() } }
    // Nobody has to look at sound.
    val bright = active && !listening
    DisposableEffect(bright) {
        val window = (view.context as? Activity)?.window
        if (bright) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    LaunchedEffect(engine) { engine.state.collect { engineState = it } }

    // One place decides how this phone is connected. Changing role, permissions or Retry starts it again.
    LaunchedEffect(active, ui.role, joinTick, signedIn) {
        if (!active || !signedIn || ui.ended || ui.banned) return@LaunchedEffect
        val role = ui.role
        if (role != LiveRole.Viewer) {
            if (!asked && (!canCamera || !canMic)) {
                askFor(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
                return@LaunchedEffect
            }
            if (!canCamera && !canMic) return@LaunchedEffect
            val s = engine.state.value
            engine.applyHostMedia(s.cameraOn && canCamera, s.micOn && canMic, s.frontCamera, s.torch)
        }
        if (role == LiveRole.Host) LiveHosting.mark(context, stream.id)
        engine.join(publish = role != LiveRole.Viewer, music = stream.topic == "Music", guest = role == LiveRole.Cohost) {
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
    // Orbit's newer apps get the questions from the server. Older ones only know what this sends.
    LaunchedEffect(tools.rev, shown.asksOpen, shown.answering?.id, connected) {
        if (asHost && connected) engine.send(LiveToolLogic.encodeTools(shown, System.currentTimeMillis()))
    }
    LaunchedEffect(tools.rev) { if (asHost) LiveHosting.keep(context, stream.id, tools) }
    LaunchedEffect(asHost, active) {
        if (!asHost || !active) return@LaunchedEffect
        launch {
            engine.joined.collectLatest {
                delay(400)
                engine.send(LiveToolLogic.encodeTools(shown, System.currentTimeMillis()))
            }
        }
        while (true) {
            delay(10_000)
            engine.send(LiveToolLogic.encodeTools(shown, System.currentTimeMillis()))
        }
    }

    LaunchedEffect(engine) {
        val handles = mutableMapOf<String, String>()
        engine.incoming.collect { (from, signal) ->
            when (signal) {
                // Only the host may change what is on the live. The sender is checked by the server, not by the message.
                is LiveSignal.Tools -> if (!asHost && from == stream.hostId) tools = LiveToolLogic.accept(tools, signal.state)
                is LiveSignal.Ask -> if (asHost && follower.feed.value.desk?.let { d -> d.removed.any { it.userId == from } || d.mutedUntil(from, System.currentTimeMillis()) != null } != true) launch {
                    if (follower.feed.value.doc?.stream?.asksOpen != null) {
                        // From an older app. The server takes it without a name, because this phone can't prove who asked.
                        runCatching { UUID.fromString(signal.id) }.getOrNull()?.let { LiveQuestionsApi.relay(context, stream.id, it.toString(), signal.text) }
                        return@launch
                    }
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
            look()
            delay(500)
        }
    }
}

/** Chat, polls, guests and the rest. They arrive by themselves, and [LiveFollower] asks only on arrival, when something got lost, and now and then to be sure. */
@Composable
private fun LiveRoom.News(active: Boolean) {
    // A host's asking is also how the server knows the live is still on.
    LaunchedEffect(active, stream.id, signedIn) {
        if (active && signedIn && !ui.ended && !ui.banned) follower.run { situation }
    }
    LaunchedEffect(engine) { engine.sealed.collect { follower.heard(it) } }
    // A fresh connection may have missed something, and the count is worth sending while people come and go.
    LaunchedEffect(connected) { if (connected) follower.soon() }
    LaunchedEffect(audience) { if (asHost && connected) { peak = maxOf(peak, audience); follower.soon(2_000) } }
    LaunchedEffect(follower) {
        follower.feed.collect { feed ->
            val guests = ui.guests
            this@News.feed = feed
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
            if (asHost) guestNews(guests, ui.guests) else { seatNews(feed.me.seat); watchNews(feed) }
        }
    }

    var wasMod by remember(stream.id) { mutableStateOf(false) }
    LaunchedEffect(power) {
        if (power == LivePower.Mod) Notice.show("You're a moderator for ${stream.hostHandle}")
        else if (wasMod) { if (panel == LivePanel.Safety) panel = LivePanel.None; Notice.show("You no longer moderate this live") }
        wasMod = power == LivePower.Mod
    }
    LaunchedEffect(ui.ended) {
        if (ui.ended && !asHost) others = runCatching { LiveRepository.fetchLiveStreams(context) }.getOrNull().orEmpty().filter { it.live && it.id != stream.id }.sortedByDescending { it.viewerCount }
    }
    LaunchedEffect(panel, ui.ended, shown.answering?.id) {
        if (served && signedIn && (panel == LivePanel.Asks || panel == LivePanel.Details || panel == LivePanel.EndLive || ui.ended)) LiveQuestionsApi.story(context, stream.id)?.let { story = it }
    }
    // The card says it while it is being answered. This says it once it is done.
    var wasMine by remember(stream.id) { mutableStateOf(false) }
    LaunchedEffect(answeringMe) {
        if (wasMine && !answeringMe) Notice.show("Your question was answered")
        wasMine = answeringMe && !asHost
    }

    LaunchedEffect(connected, hostHere) {
        hostAway = false
        if (connected && !hostHere) {
            delay(5000)
            hostAway = true
        }
    }
}

/** [alone] is the host without anyone or anything else, for a window the size of a thumb. */
@Composable
internal fun LiveRoom.Picture(active: Boolean, alone: Boolean = false) = Box(Modifier.fillMaxSize()) {
    val seatVideo: @Composable (LiveSeat, LiveFace) -> Unit = { seat, face ->
        val local = (asHost && seat.host) || (ui.role == LiveRole.Cohost && seat.identity == me)
        // Never fall back to someone else's picture: a guest without video would appear as the host.
        val track = if (local) engineState.localVideo else engineState.remoteVideo[seat.identity]
        Box(Modifier.fillMaxSize().background(OrbitVoid), contentAlignment = face.align) {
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
                local && seats.size == 1 -> LiveAudioWaveform(engine.micLevel, active = ui.micOn, modifier = Modifier.fillMaxWidth().height(140.dp).padding(OrbitSpace.xxl))
                else -> {
                    // Something to look at until the host's picture arrives.
                    if (seat.host && current.cover.isNotBlank()) {
                        RemotePicture(LiveCover.url(current.cover), Modifier.fillMaxSize())
                        Box(Modifier.fillMaxSize().background(OrbitVoid.copy(alpha = 0.55f)))
                    }
                    LiveVoiceOnly(seat.handle, seat.speaking, face.size, Modifier.padding(face.room))
                }
            }
        }
    }
    val screen = engineState.remoteScreens.values.firstOrNull()
    if (screen != null) {
        LiveKitVideo(engine, screen, mirror = false, modifier = Modifier.fillMaxSize(), fit = true)
        if (!alone && engineState.remoteVideo[current.hostId] != null) {
            Box(
                Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 64.dp, end = 12.dp)
                    .size(width = 96.dp, height = 136.dp).clip(RoundedCornerShape(OrbitRadius.input))
            ) { seatVideo(seats.first(), LiveFace(56.dp)) }
        }
    } else LiveStage(if (alone) seats.take(1) else seats, current.layout, Modifier.fillMaxSize(), seatVideo)
    LiveFrontFillLight(enabled = active && onStage && ui.cameraOn && ui.frontCamera && ui.torch)
    LiveReactionLayer(sparks)
    if (hostAway && !ui.ended) {
        Text(
            "The host will be right back", color = OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.align(Alignment.Center).clip(RoundedCornerShape(OrbitRadius.pill))
                .background(OrbitVoid.copy(alpha = 0.55f)).padding(horizontal = 16.dp, vertical = 10.dp)
        )
    }
}

/** Everything around the picture. A swipe hides it. */
@Composable
private fun LiveRoom.Hud(following: Boolean, blocks: Set<String>, go: LiveDoors, shareScreen: () -> Unit) {
    val hudAlpha by animateFloatAsState(if (ui.cleanView) 0f else 1f, OrbitMotion.component(), label = "liveHud")
    // Hidden controls must not take taps, or clean view ends lives by accident.
    if (hudAlpha > 0f) Column(Modifier.fillMaxSize().graphicsLayer { alpha = hudAlpha }) {
        OnTop(following, go, shareScreen)
        if (listening) Listening(Modifier.weight(1f).fillMaxWidth()) else Spacer(Modifier.weight(1f))
        AtTheBottom(blocks, go)
    }
}

/** From the top down: who it is, what to do next, what everyone is looking at, and anything wrong. */
@Composable
private fun LiveRoom.OnTop(following: Boolean, go: LiveDoors, shareScreen: () -> Unit) {
    LiveTopBar(
        stream = current,
        viewers = viewers,
        elapsed = LiveLogic.elapsedLabel(current.startedAt, now),
        quality = ui.quality,
        reconnecting = ui.link == LiveLinkState.Reconnecting,
        following = following,
        isHost = asHost,
        sparks = sparkCount,
        onOpenStats = { panel = if (asHost) LivePanel.Details else LivePanel.About },
        onFollow = { if (signedIn) go.onFollow(current.hostHandle, !following) else go.onNeedSignIn() },
        onClose = { if (asHost) panel = LivePanel.EndLive else leave(go) },
        onOpenProfile = { if (!asHost) panel = LivePanel.About }
    )
    val side = Modifier.padding(horizontal = OrbitSpace.sm)
    if (asHost && current.live) LiveNextLogic.pick(
        LiveMoment(
            now, now - LiveLogic.parseTimeMs(current.startedAt), viewers, feed.desk?.waiting ?: 0, askingNow, shown.answering != null,
            shown.asks.firstOrNull(), waitingAsks, ui.poll != null, plan.takeIf { served } ?: LivePlan(), usedNext, hiddenNext
        )
    )?.let { next ->
        LiveNextBar(
            next,
            onDo = {
                when (next.kind) {
                    LiveNextKind.Held -> { desk = LiveSafetyPage.Held; panel = LivePanel.Safety }
                    LiveNextKind.Stage -> panel = LivePanel.Stage
                    LiveNextKind.TopQuestion -> act(LiveToolAction.Answer(next.id))
                    LiveNextKind.FirstQuestion -> firstQuestion()
                    LiveNextKind.Poll -> startPoll(plan.pollQuestion, plan.pollOptions)
                    LiveNextKind.Share -> { usedNext = usedNext + LiveNextKind.Share; panel = LivePanel.Share }
                }
            },
            onHide = { hiddenNext = hiddenNext + (next.kind to System.currentTimeMillis() + LiveNextLogic.HIDE_MS) }, modifier = side
        )
    }
    // Read once, on the way in.
    if (!asHost && current.rules.isNotBlank() && !rulesSeen) LiveCard(side) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${current.hostHandle}'s rules", color = OrbitBone.copy(alpha = 0.6f), fontSize = OrbitType.meta)
                Text(current.rules, color = OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.Bold)
            }
            LiveButton("OK") { rulesSeen = true }
        }
    }
    shown.answering?.let { q ->
        LiveAnswering(q, asHost, answeringMe, first = asHost && q.text == plan.question, onDone = { act(LiveToolAction.Answered) }, modifier = side.padding(top = 9.dp))
    }
    StageWords(side.padding(top = OrbitSpace.xs))
    if (asHost && current.live) LiveToldBar(feed.nudges, onHeard = { heard(it) }, onOpen = { panel = LivePanel.Told }, modifier = side.padding(top = 9.dp))
    Trouble(shareScreen)
    ui.poll?.takeIf { it.id != hiddenPoll }?.let { poll ->
        LivePollCard(
            poll = poll, votes = ui.pollCounts, myVote = ui.myVote, isHost = asHost,
            onVote = { idx ->
                if (!signedIn) go.onNeedSignIn()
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
            onHide = { hiddenPoll = poll.id },
            modifier = side.padding(top = 9.dp)
        )
    }
    if (!answeringMe) myPlace?.let { LivePlace(it, side.padding(top = OrbitSpace.xs)) { panel = LivePanel.Ask } }
    LiveToolShelf(shown, sparkCount, viewers, modifier = side.padding(top = OrbitSpace.xs))
}

@Composable
private fun LiveRoom.Trouble(shareScreen: () -> Unit) {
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
                .background(OrbitSignal).noRippleClickable { shareScreen() }.padding(horizontal = 12.dp, vertical = 8.dp)
        ) { Text("Sharing your screen · Stop", color = OrbitVoid, fontSize = OrbitType.label, fontWeight = FontWeight.Bold) }
    }
}

/** Chat, the box to write in, and the buttons. */
@Composable
private fun LiveRoom.AtTheBottom(blocks: Set<String>, go: LiveDoors) {
    val silence = this.silence
    Box(Modifier.fillMaxWidth()) {
        LiveBottomFade(Modifier.align(Alignment.BottomCenter))
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
        ) {
            val from = if (asHost) LiveFrom.Everyone else choices.from
            val messages = remember(ui.messages, blocks, hiddenHere, from, follows, friends) { ui.messages.filter { LiveWatchLogic.heard(it, from, me, stream.hostId, follows, friends, blocks + hiddenHere) } }
            // With friends only, this is another chat in the same place.
            val between = if (friendsOnly && !onStage) feed.friends?.notes.orEmpty() else null
            // It closed by itself, or they went on stage. They should know that everybody reads the next words.
            val closed = friendsOnly && (feed.friends == null || onStage)
            LaunchedEffect(closed) { if (closed) { friendsOnly = false; Notice.show("You're back in everyone's chat") } }
            LaunchedEffect(between) { between?.let { all -> friendsRead = all.mapTo(HashSet()) { it.id } } }
            LiveChatFeed(
                messages = between?.filter { it.authorHandle.lowercase() !in blocks } ?: messages,
                pinnedText = current.pinnedMessageText.takeIf { between == null },
                onOpen = { msg -> if (between == null || msg.userId != me) { about = msg; aboutKind = if (between == null) LiveAbout.Comment else LiveAbout.Friend; panel = LivePanel.Person } },
                size = choices.size, friends = if (asHost) emptySet() else friends
            )
            if (ui.role == LiveRole.Cohost) LiveOnStageControls(
                ui.micOn, ui.cameraOn, onMic = { scope.launch { engine.setMic(!engineState.micOn) } }, onCamera = { scope.launch { engine.setCamera(!engineState.cameraOn) } }, onLeave = { leaveSeat() },
                modifier = Modifier.padding(horizontal = OrbitSpace.sm).padding(top = OrbitSpace.xs)
            )
            if (reacting && !onStage) LiveNudgeRow(nudged, onPress = { press(it, go) }, modifier = Modifier.padding(top = OrbitSpace.xs))
            Row(Modifier.fillMaxWidth().padding(horizontal = OrbitSpace.sm, vertical = OrbitSpace.xs), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
                // Nobody writes into a chat they turned off.
                if (between != null) LiveComposer(friendDraft, { friendDraft = it.take(300) }, 0L, enabled = signedIn && !ui.banned && current.live, onSend = { sayToFriends() }, modifier = Modifier.weight(1f), hint = "Say something to friends")
                else if (from == LiveFrom.Off) Spacer(Modifier.weight(1f)) else LiveComposer(
                    value = draft,
                    onValue = { draft = it.take(300) },
                    cooldownMs = LiveLogic.slowModeRemainingMs(current.slowModeSeconds, ui.lastSentAtMs, now),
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
                if (!asHost) LiveReactionTrigger(onSpark = { spark(go) })
            }
            LiveCommandDock(
                performing = onStage,
                isHost = asHost,
                cameraOn = ui.cameraOn,
                micOn = ui.micOn,
                torch = ui.torch,
                listening = engineState.listening,
                reacting = reacting,
                pendingGuests = askingNow.size,
                waitingAsks = waitingAsks,
                asksLabel = asksTool.label,
                held = if (power == LivePower.None) null else feed.desk?.waiting ?: 0,
                ask = asksTool.takeIf { !asHost && shown.asksOpen },
                guests = current.allowGuests || mySeat == LiveGuestStatus.Approved,
                onFlip = { scope.launch { engine.flipCamera() } },
                onMic = { scope.launch { engine.setMic(!engineState.micOn) } },
                onCamera = { scope.launch { engine.setCamera(!engineState.cameraOn) } },
                onTorch = {
                    if (!engineState.torchReady) Notice.show("This camera has no light")
                    else engine.setTorch(!engineState.torch)
                },
                onReact = { reacting = !reacting },
                onView = { panel = LivePanel.View },
                friends = if (asHost || !signedIn || friends.isEmpty()) null else LiveDockFriends(between != null, if (between != null) 0 else LiveTogetherLogic.news(feed.friends, me, friendsRead)) { panel = LivePanel.Friends },
                onTools = { panel = LivePanel.Tools },
                onStage = { if (asHost) panel = LivePanel.Stage else openStage(go) },
                onAsk = {
                    if (asHost) panel = LivePanel.Asks
                    else if (!signedIn) go.onNeedSignIn()
                    else if (feed.me.mutedUntil != null && silence != null) Notice.show(silence)
                    else panel = LivePanel.Ask
                },
                onSafety = { desk = LiveSafetyPage.All; panel = LivePanel.Safety },
                onMore = { panel = LivePanel.About }
            )
        }
    }
}

/** What has to be sorted out before watching or going on camera. */
@Composable
private fun LiveRoom.InTheWay(go: LiveDoors) = Box(Modifier.fillMaxSize()) {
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
            LiveButton("Try again", quiet = true) { asked = false; look(); joinTick++ }
        }
    }
    if (!signedIn) {
        Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Log in to watch live", color = OrbitBone, fontSize = OrbitType.section, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            LiveButton("Log in or sign up", onClick = go.onNeedSignIn)
        }
    }
}

@Composable
private fun LiveRoom.TheEnd(following: Boolean, onOther: (LiveStream) -> Unit, go: LiveDoors) {

    if (ui.banned) {
        Box(Modifier.fillMaxSize().background(OrbitVoid.copy(alpha = 0.8f)).noRippleClickable { }, contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("You can't join this live.", color = OrbitBone, fontSize = 16.sp)
                Spacer(Modifier.height(12.dp))
                LiveButton("Leave", quiet = true, onClick = go.onClose)
            }
        }
    }
    ui.summary?.let { summary ->
        if (asHost) BackHandler(onBack = go.onClose)
        val whole = summary.copy(peakViewers = maxOf(summary.peakViewers, peak), reactions = maxOf(summary.reactions, sparkCount))
        var planning by remember { mutableStateOf(false) }
        if (asHost) LiveHostEnd(whole, story, onNext = { planning = true }, onDone = go.onClose)
        else LiveViewerEnd(current, whole.endReason, story, following, others, onOther, onFollow = { if (signedIn) go.onFollow(current.hostHandle, !following) else go.onNeedSignIn() }, onDone = go.onClose)
        if (planning) {
            val dates = remember { LiveDates(context, scope) }
            LivePlanner(dates, LiveStudioDraft(topic = current.topic, visibility = current.visibility), onTitle = {}, onClose = { planning = false })
        }
    }
}
