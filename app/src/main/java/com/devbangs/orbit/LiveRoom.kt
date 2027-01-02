package com.devbangs.orbit

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Which panel is open over the live. Only one at a time. */
internal enum class LivePanel { None, Tools, Asks, Ask, Stage, Check, Waiting, Next, Leave, View, Told, Going, Friends, Share, Poll, Details, EndLive, Person, Safety, About, Block }

/** What the open person sheet is about: something they said, a question of theirs, or their place on the stage. */
internal enum class LiveAbout { Comment, Question, Guest, Friend }

/** The ways out of a live, into the rest of Orbit. */
@Stable
internal class LiveDoors(
    val onFollow: (String, Boolean) -> Unit, val onOpenProfile: (String) -> Unit, val onClose: () -> Unit,
    val onNeedSignIn: () -> Unit, val onReport: (ReportTarget) -> Unit, val onBlock: (String) -> Unit
)

/**
 * One live, as this phone sees it, and what can be done in it. The screen is in parts that all read this: one function
 * holding everything grew past what Android will load, and that only shows on a real device.
 */
@Stable
internal class LiveRoom(val context: Context, val scope: CoroutineScope, val stream: LiveStream, val asHost: Boolean, hostDraft: LiveStudioDraft) {
    /** The engine owns the camera, mic and light. The screen only shows what the engine says is on. */
    val engine = LiveEngine(context).also { if (asHost) it.applyHostMedia(hostDraft.cameraOn, hostDraft.micOn, hostDraft.frontCamera, hostDraft.torch) }
    val follower = LiveFollower(stream.id, ask = { LiveRepository.catchUp(context, stream.id, it) })
    val safety = LiveSafetyActions(context, scope, stream.id, follower)
    val me = Session.userId(context)

    var engineState by mutableStateOf(engine.state.value)
    var feed by mutableStateOf(follower.feed.value)
    var ui by mutableStateOf(LiveRoomUi(stream = stream, role = if (asHost) LiveRole.Host else LiveRole.Viewer))
    var tools by mutableStateOf(if (asHost) LiveHosting.tools(context, stream.id) ?: LiveToolLogic.startState(stream.topic) else LiveToolState())
    var panel by mutableStateOf(LivePanel.None)
    var draft by mutableStateOf("")
    /** What the host got ready is already filled in. */
    val plan = if (asHost) hostDraft.plan else LivePlan()
    var pollQuestion by mutableStateOf(if (plan.hasPoll) plan.pollQuestion else "")
    var pollOptions by mutableStateOf(if (plan.hasPoll) plan.pollOptions else listOf("", ""))
    var usedNext by mutableStateOf(emptySet<LiveNextKind>())
    var hiddenNext by mutableStateOf(emptyMap<LiveNextKind, Long>())
    val sparks = mutableStateListOf<Long>()
    private var sparkSeq = 0L
    var unsentSparks by mutableIntStateOf(0)
    var sparkCount by mutableIntStateOf(stream.totalReactions)
    var peak by mutableIntStateOf(stream.peakViewers)
    var now by mutableLongStateOf(System.currentTimeMillis())
    var voted by mutableStateOf(emptySet<String>())
    var desk by mutableStateOf(LiveSafetyPage.All)
    /** What was answered so far, and at the end what the live came to. */
    var story by mutableStateOf<LiveStory?>(null)
    /** Who else is live, asked once this one is over. */
    var others by mutableStateOf<List<LiveStream>>(emptyList())
    /** Friends it can be sent to. */
    var people by mutableStateOf<List<SocialPerson>>(emptyList())
    /** Why this one came up. Null for the one they opened themselves. */
    var why by mutableStateOf<String?>(null)
    /** Writing to friends only, and what of theirs has been on the screen. */
    var friendsOnly by mutableStateOf(false)
    var friendsRead by mutableStateOf(emptySet<String>())
    var friendsBusy by mutableStateOf(false)
    /** A box of its own. Words meant for friends must never end up in the one that goes to everybody. */
    var friendDraft by mutableStateOf("")
    var friendUnsent: Pair<String, String>? = null
    /** What a swipe up leads to. */
    var next by mutableStateOf<LiveUpNext?>(null)
    var rulesSeen by mutableStateOf(false)
    /** The poll someone put away. */
    var hiddenPoll by mutableStateOf("")
    /** The comment or question someone tapped, and who they are about to block. */
    var about by mutableStateOf<LiveMessage?>(null)
    var aboutKind by mutableStateOf(LiveAbout.Comment)
    var blocking by mutableStateOf("")
    /** The question and the comment that didn't get an answer, with their ids. Sending the same words again must not say them twice. */
    var unasked: Pair<String, String>? = null
    var unsent: Pair<String, String>? = null
    var mySeat by mutableStateOf<LiveGuestStatus?>(null)
    var seatBusy by mutableStateOf(false)
    /** Watching your own way. What was chosen is the same in every live; the rest is about this one. */
    var choices by mutableStateOf(LiveChoices.read(context))
    var listening by mutableStateOf(!asHost && choices.data == LiveData.SoundOnly)
    var metered by mutableStateOf(false)
    /** Orbit is in front, or in its small window. [away] once it has been gone for a while. */
    var onScreen by mutableStateOf(true)
    var away by mutableStateOf(false)
    var follows by mutableStateOf(emptySet<String>())
    var friends by mutableStateOf(emptySet<String>())
    var hiddenHere by mutableStateOf(emptySet<String>())
    /** The four quiet buttons, and when each was pressed. */
    var reacting by mutableStateOf(false)
    var pressedAt by mutableStateOf(emptyMap<LiveNudge, Long>())
    val nudged by derivedStateOf { pressedAt.filterValues { it + LiveWatchLogic.NUDGE_MS > now }.keys }
    var toldQuiet by mutableStateOf(false)
    var heardAt by mutableStateOf<String?>(null)
    var stageAbout by mutableStateOf("")
    /** The host's side of the stage: who could be invited (null until the server said), who is being changed right now, and whose invitation was taken back. */
    var invitees by mutableStateOf<List<LiveInvitee>?>(null)
    var invitesFailed by mutableStateOf(false)
    var inviteTick by mutableIntStateOf(0)
    var stageBusy by mutableStateOf(emptySet<String>())
    var takenBack by mutableStateOf(emptySet<String>())
    var hostAway by mutableStateOf(false)
    var ending by mutableStateOf(false)
    var asked by mutableStateOf(false)
    var joinTick by mutableIntStateOf(0)

    /** What can change while the live is open: signing in from here, or allowing the camera in the phone's settings. See [look]. */
    var signedIn by mutableStateOf(Auth.email(context) != null)
        private set
    var canCamera by mutableStateOf(can(Manifest.permission.CAMERA))
        private set
    var canMic by mutableStateOf(can(Manifest.permission.RECORD_AUDIO))
        private set
    val power by derivedStateOf { when { asHost -> LivePower.Host; feed.me.mod -> LivePower.Mod; else -> LivePower.None } }
    val onStage by derivedStateOf { ui.role != LiveRole.Viewer }
    val connected by derivedStateOf { engineState.link == LiveLinkState.Connected }
    val current by derivedStateOf { ui.stream ?: stream }
    val asksTool get() = LiveToolLogic.asksTool(current.topic)

    /** The server keeps the questions. Only a host with an older app still keeps them on their own phone. */
    val served by derivedStateOf { current.asksOpen != null }
    val line by derivedStateOf { feed.doc?.line }
    val shown by derivedStateOf { LiveQuestionLogic.merge(tools, current.asksOpen, line) }
    val waitingAsks get() = line?.order?.size ?: shown.asks.size
    val myPlace by derivedStateOf { if (asHost) null else LiveQuestionLogic.mine(feed.me.asks, line) }
    val answeringMe by derivedStateOf { shown.answering?.let { a -> feed.me.asks.any { it.id == a.id } } == true }
    val silence get() = LiveSafetyLogic.silence(feed.me, power, current.commentsOn, now)

    val approved by derivedStateOf { LiveLogic.approvedGuests(ui.guests) }
    val audience by derivedStateOf { LiveLogic.audience(engineState.present, approved.mapTo(HashSet()) { it.userId }) }
    val viewers by derivedStateOf { if (asHost && connected) audience else current.viewerCount }
    val hostHere by derivedStateOf { asHost || stream.hostId in engineState.present }
    val situation get() = LiveSituation(connected, onAir = asHost && connected, present = audience.takeIf { asHost && connected })
    val seats by derivedStateOf {
        buildList {
            add(LiveSeat(current.hostId, current.hostHandle, true, asHost && !ui.cameraOn, if (asHost) !ui.micOn else current.hostId in engineState.silent, current.hostId in engineState.speakingIds))
            // Let in isn't on stage yet. They stand there once their phone may send a picture or a voice.
            approved.forEach { g ->
                val mine = g.userId == me
                if (if (mine) ui.role == LiveRole.Cohost else g.userId in engineState.stage) add(
                    LiveSeat(g.userId, g.userHandle, false, mine && !ui.cameraOn, if (mine) !ui.micOn else g.userId in engineState.silent, g.userId in engineState.speakingIds)
                )
            }
        }.take(LiveStageLogic.GUESTS + 1)
    }

    /** The clock on the screen, and everything Android doesn't tell us about. */
    fun look() {
        now = System.currentTimeMillis(); signedIn = Auth.email(context) != null
        canCamera = can(Manifest.permission.CAMERA); canMic = can(Manifest.permission.RECORD_AUDIO)
    }

    private fun can(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun question(id: String, what: String) = scope.launch {
        val problem = LiveQuestionsApi.set(context, id, what)
        if (problem != null) Notice.show(problem)
        else follower.mine { f -> f.copy(doc = f.doc?.let { it.copy(line = it.line?.after(id, what)) }, me = if (what == "drop") f.me.copy(asks = f.me.asks.filter { it.id != id }) else f.me) }
    }

    fun act(action: LiveToolAction) {
        if (served) when (action) {
            is LiveToolAction.OpenAsks -> { scope.launch { if (!LiveQuestionsApi.open(context, stream.id, action.open)) Notice.show("Couldn't change that. Try again.") }; return }
            is LiveToolAction.Answer -> { question(action.id, "show"); return }
            LiveToolAction.Answered -> { line?.on?.let { question(it.id, "done") }; return }
            is LiveToolAction.RemoveAsk -> { question(action.id, "drop"); return }
            is LiveToolAction.Ask, is LiveToolAction.Vote -> return
            else -> Unit
        }
        tools = LiveToolLogic.reduce(tools, action, System.currentTimeMillis())
    }

    fun firstQuestion() {
        usedNext = usedNext + LiveNextKind.FirstQuestion
        scope.launch {
            val problem = LiveQuestionsApi.showOwn(context, stream.id, plan.question)
            if (problem != null) { usedNext = usedNext - LiveNextKind.FirstQuestion; Notice.show(problem) }
        }
    }

    fun startPoll(ask: String, options: List<String>, then: () -> Unit = {}) {
        scope.launch {
            val poll = LiveRepository.launchPoll(context, stream.id, ask, options)
            if (poll == null) { Notice.show("Couldn't start the poll. Try again."); return@launch }
            usedNext = usedNext + LiveNextKind.Poll
            follower.mine { it.copy(doc = it.doc?.copy(poll = poll, counts = emptyList()), me = it.me.copy(vote = null)) }
            then()
        }
    }

    fun finish(ended: LiveStream) {
        engine.disconnect()
        panel = LivePanel.None
        ui = LiveLogic.reduce(ui, LiveRoomEvent.Ended(LiveLogic.summaryOf(ended, ui.messages.size, System.currentTimeMillis())))
    }

    fun endLive() {
        if (ending) return
        ending = true
        LiveHosting.ending(context, stream.id)
        scope.launch {
            val ended = LiveRepository.endStream(context, stream.id)
            if (ended != null && !ended.live) LiveHosting.clear(context, stream.id)
            // Offline: the picture stops now, and LiveHosting tells the server as soon as there is signal.
            else Notice.show("You're offline. Your live closes as soon as you're back.")
            finish(ended ?: current)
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

    fun spark(go: LiveDoors) {
        if (!signedIn) { go.onNeedSignIn(); return }
        sparkCount += 1
        unsentSparks += 1
        showSparks(1)
    }

    /** The phone asks before anything on it is shown. [start] opens that question. */
    fun toggleScreen(start: (Intent) -> Unit) {
        if (engineState.sharingScreen) { scope.launch { engine.stopScreenShare() }; return }
        if (!connected) { Notice.show("Wait until you're connected"); return }
        val manager = context.getSystemService(MediaProjectionManager::class.java) ?: return
        runCatching { start(manager.createScreenCaptureIntent()) }.onFailure { Notice.show("This phone can't share its screen") }
    }
}
