package com.devbangs.orbit

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// The stage inside a live: what this phone does about it. How it looks is in LiveStageUi.kt.

private fun LiveRoom.moveSeat(seat: LiveGuestStatus?, id: String? = null) {
    mySeat = seat
    follower.mine { it.copy(me = it.me.copy(seat = seat, seatId = id ?: it.me.seatId)) }
}

/** The Stage button, for someone who isn't the host. */
internal fun LiveRoom.openStage(go: LiveDoors) {
    if (!signedIn) { go.onNeedSignIn(); return }
    if (Ages.limited) { Notice.show("Joining on camera is for people $GROWN_UP and over"); return }
    panel = when (LiveStageLogic.door(ui.role, mySeat)) {
        LiveStageDoor.Stage -> LivePanel.Stage
        LiveStageDoor.Waiting -> LivePanel.Waiting
        LiveStageDoor.Next -> LivePanel.Next
        LiveStageDoor.Check -> LivePanel.Check
    }
}

private fun LiveRoom.askForStage() {
    if (seatBusy) return
    seatBusy = true
    scope.launch {
        val answer = LiveStageApi.ask(context, current.id, stageAbout)
        seatBusy = false
        val seat = answer.got ?: return@launch Notice.show(answer.refusal ?: "Couldn't ask. Try again.")
        stageAbout = ""; panel = LivePanel.None
        moveSeat(seat.status, seat.id)
        Notice.show("Asked. You can keep watching")
    }
}

/** Yes to an invitation. The server checks once more, and only then does this phone start sending anything. */
private fun LiveRoom.acceptInvitation() {
    if (seatBusy) return
    seatBusy = true
    scope.launch {
        val problem = LiveStageApi.goOn(context, current.id)
        seatBusy = false
        if (problem != null) { Notice.show(problem); return@launch }
        moveSeat(LiveGuestStatus.Approved)
        stepUp()
    }
}

/** The camera and microphone start here, with what was picked on the way. */
private fun LiveRoom.stepUp() {
    panel = LivePanel.None
    // Up there you have to see each other.
    listening = false
    ui = LiveLogic.reduce(ui, LiveRoomEvent.Clean(false)).copy(role = LiveRole.Cohost)
    Notice.show("You're on stage")
}

/** Off the stage, out of the line, or no to an invitation. */
internal fun LiveRoom.leaveSeat() {
    if (seatBusy) return
    val seat = feed.me.seatId ?: return
    val was = mySeat
    seatBusy = true
    scope.launch {
        val problem = LiveRepository.setGuestStatus(context, seat, LiveGuestStatus.Left)
        seatBusy = false
        if (problem != null) { Notice.show(problem); return@launch }
        moveSeat(LiveGuestStatus.Left); panel = LivePanel.None
        if (ui.role == LiveRole.Cohost) { ui = ui.copy(role = LiveRole.Viewer); Notice.show("You left the stage") }
        else if (was == LiveGuestStatus.Requested) Notice.show("Request cancelled")
    }
}

/** They left the live from the stage. Their place is free at once, instead of being held for a phone that is gone. */
private fun LiveRoom.giveUpSeat() {
    val seat = feed.me.seatId ?: return
    if (asHost || ui.role != LiveRole.Cohost || ui.ended) return
    val app = context.applicationContext
    // This screen is closing, and what it started stops with it.
    leaving.launch { LiveRepository.setGuestStatus(app, seat, LiveGuestStatus.Left) }
}

private val leaving = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/** Back, the cross and swiping, for someone who may be on stage. */
@Composable
internal fun LiveRoom.WayOff(onStanding: (Boolean) -> Unit) {
    val standing = ui.role == LiveRole.Cohost && !ui.ended
    LaunchedEffect(standing) { onStanding(standing) }
    BackHandler(enabled = standing || stillAsking != null) { panel = if (standing) LivePanel.Leave else LivePanel.Going }
    DisposableEffect(this) {
        // Turning the phone closes this screen too, and that is no reason to lose a place. They come back to "You're next".
        onDispose { if ((context as? Activity)?.isChangingConfigurations != true) giveUpSeat(); onStanding(false) }
    }
}

/** People who are asking and are still there. */
internal val LiveRoom.askingNow: List<LiveGuest> get() = LiveLogic.requestedGuests(ui.guests).filter { it.userId in engineState.present }

/** What the server just said about this person's place. */
internal fun LiveRoom.seatNews(seat: LiveGuestStatus?) {
    val was = mySeat
    if (ui.role == LiveRole.Cohost) {
        // "Invited" is an answer from just before the yes.
        if (seat == LiveGuestStatus.Approved || seat == LiveGuestStatus.Invited) return
        ui = ui.copy(role = LiveRole.Viewer)
        if (panel == LivePanel.Stage) panel = LivePanel.None
        Notice.show("You're off the stage")
    } else if (seat != was) {
        // They asked, and the host said yes. Being let up turns on a camera, so it still needs a yes from them.
        if (seat == LiveGuestStatus.Approved) panel = LivePanel.Next
        else if (panel == LivePanel.Waiting || panel == LivePanel.Next) panel = LivePanel.None
        else if (was == LiveGuestStatus.Invited && panel == LivePanel.Check) { panel = LivePanel.None; Notice.show("That invitation has ended") }
        if (was == LiveGuestStatus.Requested && seat == LiveGuestStatus.Declined) Notice.show("${current.hostHandle} can't take you on stage right now")
    }
    mySeat = seat
}

/** For the host: who answered an invitation since the last news. */
internal fun LiveRoom.guestNews(before: List<LiveGuest>, after: List<LiveGuest>) {
    val away = feed.desk?.removed.orEmpty().mapTo(HashSet()) { it.userId }
    if (current.allowGuests) LiveStageLogic.answers(before.filter { it.userId !in away }, after, takenBack).forEach(Notice::show)
}

private fun LiveRoom.setSeat(guest: LiveGuest, status: LiveGuestStatus) {
    if (guest.id in stageBusy) return
    stageBusy = stageBusy + guest.id
    if (guest.status == LiveGuestStatus.Invited) takenBack = takenBack + guest.userId
    scope.launch {
        val problem = LiveRepository.setGuestStatus(context, guest.id, status)
        stageBusy = stageBusy - guest.id
        if (problem != null) { Notice.show(problem); return@launch }
        // Shown straight away. The server's own list follows in a moment.
        follower.mine { feed ->
            val stage = feed.doc?.stage.orEmpty().filter { it.id != guest.id } + listOf(guest.copy(status = status)).filter { status == LiveGuestStatus.Approved }
            feed.copy(asking = feed.asking.filter { it.id != guest.id }, doc = feed.doc?.copy(stage = stage))
        }
    }
}

internal fun LiveRoom.invite(user: String, handle: String) {
    if (user in stageBusy) return
    stageBusy = stageBusy + user
    scope.launch {
        val answer = LiveStageApi.invite(context, current.id, user)
        stageBusy = stageBusy - user
        if (answer.got == null) { Notice.show(answer.refusal ?: "Couldn't invite. Try again."); return@launch }
        takenBack = takenBack - user
        Notice.show(if (answer.got == LiveGuestStatus.Approved) "$handle was asking already, so they're in" else "$handle is invited")
        follower.soon()
    }
}

private fun LiveRoom.pickLayout(layout: LiveLayout) {
    val was = current.layout
    if (layout == was) return
    follower.mine { f -> f.copy(doc = f.doc?.let { it.copy(stream = it.stream.copy(layout = layout)) }) }
    scope.launch {
        if (LiveStageApi.layout(context, current.id, layout)) return@launch
        follower.mine { f -> f.copy(doc = f.doc?.let { it.copy(stream = it.stream.copy(layout = was)) }) }
        Notice.show("Couldn't change that. Try again.")
    }
}

private fun LiveRoom.openToGuests(on: Boolean) {
    scope.launch {
        if (LiveStageApi.open(context, current.id, on)) follower.mine { f -> f.copy(doc = f.doc?.let { it.copy(stream = it.stream.copy(allowGuests = on)) }) }
        else Notice.show("Couldn't change that. Try again.")
    }
}

/** The panels about the stage. [askFor] opens Android's own question about the camera and microphone. */
@Composable
internal fun LiveRoom.StagePanels(go: LiveDoors, askFor: (Array<String>) -> Unit) {
    val close = { panel = LivePanel.None }
    when (panel) {
        LivePanel.Stage -> if (asHost) HostStage(close) else LiveOnStageSheet(seats, hidden = current.layout == LiveLayout.Full, me = me, onLeave = { leaveSeat() }, onClose = close)
        LivePanel.Check -> Check(askFor, close)
        LivePanel.Waiting -> LiveWaitingSheet(current.hostHandle, seatBusy, onCancel = { leaveSeat() }, onClose = close)
        LivePanel.Next -> LiveYoureNextSheet(
            current.hostHandle, viewers, camera = ui.cameraOn && (canCamera || !asked), mic = ui.micOn && (canMic || !asked), busy = seatBusy, onJoin = { stepUp() }, onNo = { leaveSeat() }, onClose = close
        )
        LivePanel.Leave -> LiveConfirm("Leave this live?", "You step off the stage too.", yes = "Leave", no = "Stay", onYes = { panel = LivePanel.None; go.onClose() }, onNo = close)
        else -> Unit
    }
}

@Composable
private fun LiveRoom.HostStage(close: () -> Unit) {
    // Who is watching changes all the time, so it is looked at again now and then while this is open.
    LaunchedEffect(inviteTick, current.allowGuests, feed.asking.size, feed.doc?.stage?.size) {
        while (current.allowGuests) {
            val found = LiveStageApi.couldInvite(context, current.id, engineState.present)
            if (found != null) invitees = found
            invitesFailed = found == null
            delay(8_000)
        }
    }
    LiveStageSheet(
        current.layout, current.allowGuests, ui.guests, engineState.stage, engineState.present, invitees, invitesFailed, stageBusy,
        onLayout = { pickLayout(it) }, onOpen = { openToGuests(it) }, onSet = { g, status -> setSeat(g, status) }, onInvite = { invite(it.id, it.handle) },
        onPerson = { g -> about = LiveMessage(g.id, stream.id, g.userId, g.userHandle, "viewer", g.about, ""); aboutKind = LiveAbout.Guest; panel = LivePanel.Person },
        onAgain = { inviteTick++ }, onClose = close
    )
}

@Composable
private fun LiveRoom.Check(askFor: (Array<String>) -> Unit, close: () -> Unit) {
    val invited = mySeat == LiveGuestStatus.Invited
    val wanted = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
    LaunchedEffect(Unit) { if (!asked && (!canCamera || !canMic)) askFor(wanted) }
    // Nothing leaves this phone here. The camera and the meter stop with the panel.
    LaunchedEffect(canCamera, canMic) { engine.check(true, canCamera, canMic) }
    DisposableEffect(engine) { onDispose { engine.check(false) } }
    val mine = remember { deviceHandle(context) }
    LiveCheckSheet(
        current.hostHandle, viewers, invited, mine, ui.cameraOn, ui.micOn, canCamera, canMic, engine.micLevel, stageAbout, seatBusy,
        onAbout = { stageAbout = it }, onCamera = { engine.choose(camera = !ui.cameraOn) }, onMic = { engine.choose(mic = !ui.micOn) }, onFlip = { scope.launch { engine.flipCamera() } },
        onAllow = {
            // Android stops asking after two noes. From then on only its own settings can change it.
            val activity = context as? Activity
            if (activity != null && wanted.any { activity.shouldShowRequestPermissionRationale(it) }) askFor(wanted)
            else runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) }
        },
        onGo = { if (invited) acceptInvitation() else askForStage() }, onNo = { leaveSeat() }, onClose = close
    ) { modifier -> LiveCameraPreview(engine, ui.frontCamera, enabled = engineState.previewActive, modifier = modifier) }
}

/** The stage in the space under the top bar: someone was invited, waits, is next, or is up there without being seen. */
@Composable
internal fun LiveRoom.StageWords(modifier: Modifier) {
    if (asHost || !current.live) return
    when {
        ui.role == LiveRole.Cohost -> if (current.layout == LiveLayout.Full && seats.size > 1) LivePlace("Only ${current.hostHandle} is on the screen now", modifier, Ph.UsersThreeBold) { panel = LivePanel.Stage }
        mySeat == LiveGuestStatus.Invited -> LiveInvitedBar(current.hostHandle, modifier) { panel = LivePanel.Check }
        mySeat == LiveGuestStatus.Requested -> LivePlace("You asked to join the stage", modifier, Ph.UsersThreeBold) { panel = LivePanel.Waiting }
        mySeat == LiveGuestStatus.Approved -> LivePlace("You're next on stage", modifier, Ph.UsersThreeBold) { panel = LivePanel.Next }
    }
}
