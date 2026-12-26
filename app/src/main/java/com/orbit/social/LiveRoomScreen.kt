package com.orbit.social

import android.Manifest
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
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import kotlinx.coroutines.CancellationException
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
    hostDraft: LiveStudioDraft = LiveStudioDraft()
) {
    val rooms = remember(start.id, catalog) {
        val list = catalog.filter { it.live }.ifEmpty { listOf(start) }
        if (list.any { it.id == start.id }) list else listOf(start) + list
    }
    val pager = rememberPagerState(rooms.indexOfFirst { it.id == start.id }.coerceAtLeast(0)) { rooms.size }
    BackHandler(onBack = onClose)
    VerticalPager(state = pager, userScrollEnabled = !asHost, modifier = Modifier.fillMaxSize()) { page ->
        val stream = rooms.getOrNull(page) ?: start
        LiveRoomPage(
            stream = stream,
            asHost = asHost && stream.id == start.id,
            following = stream.hostHandle in following,
            active = page == pager.currentPage,
            onFollow = onFollow,
            onOpenProfile = onOpenProfile,
            onClose = onClose,
            onNeedSignIn = onNeedSignIn,
            hostDraft = hostDraft
        )
    }
}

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
    hostDraft: LiveStudioDraft
) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val engine = remember(stream.id) { LiveEngine(context.applicationContext) }
    val engineState by engine.state.collectAsState()
    var ui by remember(stream.id) {
        mutableStateOf(
            LiveRoomUi(
                stream = stream,
                role = if (asHost) LiveRole.Host else LiveRole.Viewer,
                followingHost = following,
                frontCamera = if (asHost) hostDraft.frontCamera else true,
                torch = if (asHost) hostDraft.torch else false,
                cameraOn = if (asHost) hostDraft.cameraOn else true,
                micOn = if (asHost) hostDraft.micOn else true
            )
        )
    }
    var draft by remember { mutableStateOf("") }
    var stageOpen by remember { mutableStateOf(false) }
    var pollOpen by remember { mutableStateOf(false) }
    var pollQuestion by remember { mutableStateOf("") }
    var pollOptions by remember { mutableStateOf(listOf("", "")) }
    val sparks = remember { mutableStateListOf<Long>() }
    var sparkSeq by remember { mutableLongStateOf(0L) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var statsOpen by remember { mutableStateOf(false) }
    var totalViews by remember { mutableStateOf(stream.viewerCount.coerceAtLeast(1)) }
    var sparkCount by remember { mutableStateOf(stream.totalReactions) }
    var liveToken by remember(stream.id) { mutableStateOf<LiveToken?>(null) }
    var livePublish by remember(stream.id) { mutableStateOf(false) }
    val signedIn = Auth.email(context) != null
    val hudAlpha by animateFloatAsState(if (ui.cleanView) 0f else 1f, label = "liveHud")

    suspend fun connectLive(token: LiveToken, publish: Boolean) {
        liveToken = token
        livePublish = publish
        engine.connect(token, publish)
    }

    DisposableEffect(active) {
        val window = (view.context as? android.app.Activity)?.window
        if (active) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (active) engine.disconnect()
        }
    }

    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }
    LaunchedEffect(active, stream.id) {
        if (!active) {
            engine.disconnect()
            return@LaunchedEffect
        }
        val needCam = asHost || ui.role == LiveRole.Cohost
        if (needCam) {
            val cam = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
            val mic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (!cam || !mic) ask.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
        }
        val role = if (asHost) LiveRole.Host else LiveRole.Viewer
        ui = ui.copy(role = role, stream = stream)
        if (asHost || role == LiveRole.Cohost) {
            engine.applyHostMedia(ui.cameraOn, ui.micOn, ui.frontCamera, ui.torch)
        }
        try {
            if (signedIn) {
                val token = LiveRepository.fetchToken(context, stream.id, role)
                if (token != null) connectLive(token, publish = role != LiveRole.Viewer)
                else connectLive(LiveToken(false, null, null, stream.roomName, role, listOf("live-token")), publish = false)
            } else {
                connectLive(LiveToken(false, null, null, stream.roomName, LiveRole.Viewer, emptyList()), publish = false)
            }
            if (LiveRepository.isBanned(context, stream.id)) ui = LiveLogic.reduce(ui, LiveRoomEvent.Banned)
            if (asHost) {
                engine.setMic(ui.micOn)
                engine.setTorch(ui.torch && ui.cameraOn)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            val existing = liveToken
            if (existing?.configured == true) {
                ui = LiveLogic.reduce(
                    ui,
                    LiveRoomEvent.EngineSync(
                        link = LiveLinkState.LocalPreview,
                        localPreview = true,
                        quality = engineState.quality,
                        error = t.message ?: "Couldn't connect to LiveKit",
                        keysConfigured = true
                    )
                )
            } else {
                connectLive(LiveToken(false, null, null, stream.roomName, role, listOf("live-token")), publish = false)
            }
        }
    }

    LaunchedEffect(
        engineState.link,
        engineState.localPreview,
        engineState.quality,
        engineState.error,
        engineState.keysConfigured
    ) {
        ui = LiveLogic.reduce(
            ui,
            LiveRoomEvent.EngineSync(
                link = engineState.link,
                localPreview = engineState.localPreview,
                quality = engineState.quality,
                error = engineState.error,
                keysConfigured = engineState.keysConfigured
            )
        )
    }

    LaunchedEffect(active, stream.id) {
        if (!active) return@LaunchedEffect
        while (true) {
            try {
                now = System.currentTimeMillis()
                ui = LiveLogic.reduce(ui, LiveRoomEvent.Tick(now))
                val fresh = LiveRepository.fetchStream(context, stream.id)
                if (fresh != null) {
                    ui = LiveLogic.reduce(ui, LiveRoomEvent.Stream(fresh))
                    totalViews = maxOf(totalViews, fresh.viewerCount, fresh.peakViewers)
                    sparkCount = maxOf(sparkCount, fresh.totalReactions)
                    if (!fresh.live && ui.summary == null) {
                        ui = LiveLogic.reduce(ui, LiveRoomEvent.Ended(LiveLogic.summaryOf(fresh, ui.messages.size, now)))
                    }
                }
                val messages = LiveRepository.fetchMessages(context, stream.id)
                ui = ui.copy(messages = LiveLogic.mergeMessages(ui.messages, messages))
                if (signedIn) {
                    val guests = LiveRepository.fetchGuests(context, stream.id)
                    ui = LiveLogic.reduce(ui, LiveRoomEvent.Guests(guests))
                    val mine = guests.firstOrNull { it.userId == Session.userId(context) }
                    if (!asHost && mine?.status == LiveGuestStatus.Approved && ui.role != LiveRole.Cohost) {
                        ui = ui.copy(role = LiveRole.Cohost)
                        val token = LiveRepository.fetchToken(context, stream.id, LiveRole.Cohost)
                        if (token != null) connectLive(token, publish = true)
                    }
                }
                val poll = LiveRepository.fetchActivePoll(context, stream.id)
                val votes = poll?.let { LiveRepository.fetchVotes(context, it.id) }.orEmpty()
                val myVote = votes.firstOrNull { it.userId == Session.userId(context) }?.optionIndex
                ui = LiveLogic.reduce(ui, LiveRoomEvent.Poll(poll, votes, myVote))
                if (asHost) LiveRepository.updateViewerCount(context, stream.id, engineState.participantCount.coerceAtLeast(ui.stream?.viewerCount ?: 1))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
            delay(1500)
        }
    }

    val current = ui.stream ?: stream
    val elapsed = LiveLogic.elapsedLabel(current.startedAt, now)
    val cooldown = LiveLogic.slowModeRemainingMs(current.slowModeSeconds, ui.lastSentAtMs, now)
    val approved = LiveLogic.approvedGuests(ui.guests)
    val seats = buildList {
        add(
            LiveSeat(
                identity = current.hostId,
                handle = current.hostHandle,
                host = true,
                cameraOff = asHost && !ui.cameraOn,
                micOff = asHost && !ui.micOn,
                speaking = engineState.speakingIds.contains(current.hostId)
            )
        )
        approved.forEach { g ->
            add(LiveSeat(g.userId, g.userHandle, false, cameraOff = false, micOff = false, speaking = engineState.speakingIds.contains(g.userId)))
        }
    }.take(4)

    fun spark() {
        if (!signedIn) { onNeedSignIn(); return }
        sparkSeq += 1L
        val id = sparkSeq
        sparks.add(id)
        sparkCount += 1
        scope.launch {
            LiveRepository.incrementReactions(context, current.id, 1)
            engine.publishReaction()
            delay(1500)
            sparks.remove(id)
        }
    }

    Box(
        Modifier.fillMaxSize().background(OrbitVoid).pointerInput(ui.cleanView) {
            detectHorizontalDragGestures { _, drag ->
                if (drag > 24f) ui = LiveLogic.reduce(ui, LiveRoomEvent.Clean(true))
                if (drag < -24f) ui = LiveLogic.reduce(ui, LiveRoomEvent.Clean(false))
            }
        }
    ) {
        LiveStageGrid(seats, Modifier.fillMaxSize()) { seat ->
            val local = (asHost && seat.host) || (ui.role == LiveRole.Cohost && seat.identity == Session.userId(context))
            val track = when {
                local -> engineState.localVideo
                else -> engineState.remoteVideo[seat.identity] ?: engineState.remoteVideo.values.firstOrNull()
            }
            Box(Modifier.fillMaxSize().background(OrbitVoid), contentAlignment = Alignment.Center) {
                when {
                    local && ui.cameraOn && track != null && !engineState.localPreview ->
                        LiveKitVideo(engine, track, mirror = ui.frontCamera, modifier = Modifier.fillMaxSize())
                    local && ui.cameraOn ->
                        LiveCameraPreview(
                            engine,
                            ui.frontCamera,
                            ui.torch,
                            enabled = active && engineState.previewActive,
                            modifier = Modifier.fillMaxSize()
                        )
                    !local && track != null ->
                        LiveKitVideo(engine, track, mirror = false, modifier = Modifier.fillMaxSize())
                    else -> LiveAudioWaveform(engineState.micLevel, active = true, modifier = Modifier.fillMaxWidth().height(140.dp).padding(32.dp))
                }
            }
        }
        LiveFrontFillLight(enabled = active && ui.cameraOn && ui.frontCamera && ui.torch)
        LiveReactionLayer(sparks)
        Column(Modifier.fillMaxSize().graphicsLayer { alpha = hudAlpha }) {
            LiveTopBar(
                stream = current,
                elapsed = elapsed,
                quality = ui.quality,
                reconnecting = ui.link == LiveLinkState.Reconnecting,
                following = ui.followingHost,
                isHost = asHost,
                sparks = sparkCount,
                onOpenStats = { statsOpen = true },
                onFollow = {
                    if (!signedIn) onNeedSignIn()
                    else {
                        val next = !ui.followingHost
                        ui = LiveLogic.reduce(ui, LiveRoomEvent.Follow(next))
                        onFollow(current.hostHandle, next)
                    }
                },
                onClose = {
                    if (asHost) {
                        scope.launch {
                            val ended = LiveRepository.endStream(context, current.id) ?: current
                            ui = LiveLogic.reduce(ui, LiveRoomEvent.Ended(LiveLogic.summaryOf(ended, ui.messages.size, System.currentTimeMillis())))
                            engine.disconnect()
                        }
                    } else onClose()
                },
                onOpenProfile = { onOpenProfile(current.hostHandle) }
            )
            val bannerKind = LiveLogic.previewBannerKind(
                keysConfigured = ui.keysConfigured,
                link = ui.link,
                localPreview = ui.localPreview,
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
                        scope.launch {
                            val token = liveToken ?: if (signedIn) {
                                LiveRepository.fetchToken(context, stream.id, ui.role)
                            } else null
                            if (token != null) connectLive(token, livePublish || asHost || ui.role == LiveRole.Cohost)
                        }
                    }
                } else null,
                modifier = Modifier.padding(horizontal = 14.dp)
            )
            if (ui.link == LiveLinkState.Reconnecting) {
                Text("Reconnecting", color = OrbitClay, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }
            Spacer(Modifier.weight(1f))
            ui.poll?.let { poll ->
                LivePollCard(
                    poll = poll,
                    votes = ui.pollVotes,
                    myVote = ui.myVote,
                    isHost = asHost,
                    onVote = { idx ->
                        if (!signedIn) onNeedSignIn()
                        else scope.launch {
                            if (LiveRepository.vote(context, poll.id, idx)) ui = ui.copy(myVote = idx)
                        }
                    },
                    onEnd = { scope.launch { LiveRepository.closePoll(context, poll.id) } },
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
                        messages = ui.messages,
                        pinnedText = current.pinnedMessageText,
                        unreadBelow = ui.unreadBelow,
                        isHost = asHost,
                        onPin = { msg -> scope.launch { LiveRepository.pinMessage(context, current.id, msg) } },
                        onBan = { msg -> scope.launch { LiveRepository.banUser(context, current.id, msg.userId, "Removed from live") } },
                        onJumpLatest = { ui = LiveLogic.reduce(ui, LiveRoomEvent.Unread(0)) }
                    )
                    Row(Modifier.fillMaxWidth().padding(end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        LiveComposer(
                            value = draft,
                            onValue = { draft = it.take(300) },
                            cooldownMs = cooldown,
                            enabled = signedIn && !ui.banned && current.live,
                            onSend = {
                                if (!signedIn) { onNeedSignIn(); return@LiveComposer }
                                val body = draft
                                if (!LiveLogic.canSendChat(current.slowModeSeconds, ui.lastSentAtMs, System.currentTimeMillis(), body, ui.banned)) return@LiveComposer
                                scope.launch {
                                    val sent = LiveRepository.sendMessage(context, current, body, ui.role)
                                    if (sent != null) {
                                        draft = ""
                                        ui = LiveLogic.reduce(ui, LiveRoomEvent.Sent(System.currentTimeMillis()))
                                        ui = ui.copy(messages = LiveLogic.mergeMessages(ui.messages, listOf(sent)), unreadBelow = 0)
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                        LiveReactionTrigger(onSpark = { spark() })
                    }
                    if (!asHost && current.allowGuests && ui.role == LiveRole.Viewer) {
                        Text(
                            "Join Stage",
                            color = OrbitVoid,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(start = 14.dp, bottom = 6.dp)
                                .clip(RoundedCornerShape(OrbitRadius.pill)).background(OrbitBone)
                                .noRippleClickable {
                                    if (!signedIn) onNeedSignIn()
                                    else scope.launch { LiveRepository.requestSeat(context, current.id) }
                                }
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                        )
                    }
                    LiveCommandDock(
                        isHost = asHost || ui.role == LiveRole.Cohost,
                        cameraOn = ui.cameraOn,
                        micOn = ui.micOn,
                        torch = ui.torch,
                        pendingGuests = LiveLogic.requestedGuests(ui.guests).size,
                        clean = ui.cleanView,
                        onFlip = {
                            ui = LiveLogic.reduce(ui, LiveRoomEvent.Front(!ui.frontCamera))
                            scope.launch { engine.flipCamera() }
                        },
                        onMic = {
                            val next = !ui.micOn
                            ui = LiveLogic.reduce(ui, LiveRoomEvent.Mic(next))
                            scope.launch { engine.setMic(next) }
                        },
                        onCamera = {
                            val next = !ui.cameraOn
                            ui = LiveLogic.reduce(ui, LiveRoomEvent.Camera(next))
                            scope.launch { engine.setCamera(next) }
                        },
                        onTorch = {
                            val next = !ui.torch
                            ui = LiveLogic.reduce(ui, LiveRoomEvent.Torch(next))
                            engine.setTorch(next)
                        },
                        onPoll = { pollOpen = true },
                        onStage = { stageOpen = true },
                        onStats = { statsOpen = true },
                        onClean = { ui = LiveLogic.reduce(ui, LiveRoomEvent.Clean(!ui.cleanView)) }
                    )
                }
            }
        }
        if (ui.cleanView) {
            Text(
                "HUD",
                color = OrbitBone,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.CenterEnd).padding(12.dp)
                    .clip(RoundedCornerShape(OrbitRadius.pill)).background(OrbitVoid.copy(alpha = 0.45f))
                    .noRippleClickable { ui = LiveLogic.reduce(ui, LiveRoomEvent.Clean(false)) }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }
        if (statsOpen) {
            LiveStatsOverlay(
                totalViews = totalViews.coerceAtLeast(current.viewerCount),
                peakViewers = current.peakViewers.coerceAtLeast(current.viewerCount),
                sparks = sparkCount,
                messages = ui.messages.size,
                elapsed = elapsed,
                localPreview = ui.localPreview,
                quality = ui.quality,
                reconnecting = ui.link == LiveLinkState.Reconnecting,
                keysConfigured = ui.keysConfigured,
                connectionError = ui.error,
                onClose = { statsOpen = false }
            )
        }
        if (stageOpen) {
            LiveStageSheet(
                guests = ui.guests,
                isHost = asHost,
                onApprove = { g -> scope.launch { LiveRepository.setGuestStatus(context, g.id, LiveGuestStatus.Approved) } },
                onDecline = { g -> scope.launch { LiveRepository.setGuestStatus(context, g.id, LiveGuestStatus.Declined) } },
                onRemove = { g -> scope.launch { LiveRepository.setGuestStatus(context, g.id, LiveGuestStatus.Removed) } },
                onClose = { stageOpen = false }
            )
        }
        if (pollOpen && asHost) {
            LivePollComposer(
                question = pollQuestion,
                options = pollOptions,
                onQuestion = { pollQuestion = it.take(140) },
                onOption = { i, v -> pollOptions = pollOptions.toMutableList().also { it[i] = v.take(40) } },
                onAdd = { if (pollOptions.size < 4) pollOptions = pollOptions + "" },
                onLaunch = {
                    scope.launch {
                        LiveRepository.launchPoll(context, current.id, pollQuestion, pollOptions)
                        pollOpen = false
                        pollQuestion = ""
                        pollOptions = listOf("", "")
                    }
                },
                onClose = { pollOpen = false }
            )
        }
        if (ui.banned) {
            Box(Modifier.fillMaxSize().background(OrbitVoid.copy(alpha = 0.8f)), contentAlignment = Alignment.Center) {
                Text("You can't join this live.", color = OrbitBone, fontSize = 16.sp)
            }
        }
        ui.summary?.let { summary ->
            Box(Modifier.fillMaxSize().background(OrbitVoid.copy(alpha = 0.72f)), contentAlignment = Alignment.Center) {
                LiveSummaryCard(summary, onDone = onClose, modifier = Modifier.padding(24.dp))
            }
        }
    }
}

@Composable
private fun LiveStageSheet(
    guests: List<LiveGuest>,
    isHost: Boolean,
    onApprove: (LiveGuest) -> Unit,
    onDecline: (LiveGuest) -> Unit,
    onRemove: (LiveGuest) -> Unit,
    onClose: () -> Unit
) {
    Box(Modifier.fillMaxSize().background(OrbitVoid.copy(alpha = 0.45f)).noRippleClickable(onClick = onClose), contentAlignment = Alignment.BottomCenter) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)).background(OrbitVoid)
                .noRippleClickable { }
                .padding(18.dp)
        ) {
            Text("Stage", color = OrbitBone, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            val rows = if (isHost) guests.filter { it.status == LiveGuestStatus.Requested || it.status == LiveGuestStatus.Approved } else LiveLogic.approvedGuests(guests)
            if (rows.isEmpty()) Text("No requests yet.", color = OrbitBone.copy(alpha = 0.55f), fontSize = 14.sp)
            rows.forEach { g ->
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("@${g.userHandle}", color = OrbitBone, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                    if (isHost && g.status == LiveGuestStatus.Requested) {
                        Text("Approve", color = OrbitSignal, fontWeight = FontWeight.Bold, modifier = Modifier.noRippleClickable { onApprove(g) }.padding(8.dp))
                        Text("Decline", color = OrbitClay, fontWeight = FontWeight.Bold, modifier = Modifier.noRippleClickable { onDecline(g) }.padding(8.dp))
                    } else if (isHost && g.status == LiveGuestStatus.Approved) {
                        Text("Remove", color = OrbitClay, fontWeight = FontWeight.Bold, modifier = Modifier.noRippleClickable { onRemove(g) }.padding(8.dp))
                    } else {
                        Text(g.status.wire, color = OrbitBone.copy(alpha = 0.6f), fontSize = 12.sp)
                    }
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
    Box(Modifier.fillMaxSize().background(OrbitVoid.copy(alpha = 0.5f)).noRippleClickable(onClick = onClose), contentAlignment = Alignment.Center) {
        Column(
            Modifier.padding(24.dp).clip(RoundedCornerShape(20.dp)).background(OrbitVoid).padding(18.dp).noRippleClickable { }
        ) {
            Text("Signal poll", color = OrbitBone, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            BasicTextField(
                value = question, onValueChange = onQuestion, cursorBrush = SolidColor(OrbitSignal),
                textStyle = TextStyle(color = OrbitBone, fontSize = 15.sp),
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(OrbitBone.copy(alpha = 0.08f)).padding(12.dp),
                decorationBox = { inner -> if (question.isEmpty()) Text("Question", color = OrbitBone.copy(alpha = 0.4f)); inner() }
            )
            options.forEachIndexed { i, opt ->
                Spacer(Modifier.height(8.dp))
                BasicTextField(
                    value = opt, onValueChange = { onOption(i, it) }, cursorBrush = SolidColor(OrbitSignal),
                    textStyle = TextStyle(color = OrbitBone, fontSize = 15.sp),
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(OrbitBone.copy(alpha = 0.08f)).padding(12.dp),
                    decorationBox = { inner -> if (opt.isEmpty()) Text("Option ${i + 1}", color = OrbitBone.copy(alpha = 0.4f)); inner() }
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                if (options.size < 4) Text("Add option", color = OrbitBone, modifier = Modifier.noRippleClickable(onClick = onAdd))
                Spacer(Modifier.weight(1f))
                Text(
                    "Launch",
                    color = OrbitVoid,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(OrbitRadius.pill)).background(OrbitSignal)
                        .noRippleClickable(enabled = LiveLogic.validPoll(question, options), onClick = onLaunch)
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }
    }
}
