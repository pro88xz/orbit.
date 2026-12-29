package com.devbangs.orbit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.StateFlow

private val Quiet = OrbitBone.copy(alpha = 0.60f)

@Composable
private fun Note(text: String, modifier: Modifier = Modifier) = Text(text, color = Quiet, fontSize = OrbitType.label, modifier = modifier.padding(bottom = OrbitSpace.sm))

@Composable
private fun Part(text: String) = Text(text, color = OrbitBone, fontSize = OrbitType.section, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = OrbitSpace.lg, bottom = OrbitSpace.xs))

/** What the host sees and does about the stage: how it looks, who asks, who is on it, and who could come. */
@Composable
internal fun LiveStageSheet(
    layout: LiveLayout, open: Boolean, guests: List<LiveGuest>, onAir: Set<String>, present: Set<String>,
    /** Null while asking. */
    invitees: List<LiveInvitee>?, failed: Boolean, busy: Set<String>,
    onLayout: (LiveLayout) -> Unit, onOpen: (Boolean) -> Unit, onSet: (LiveGuest, LiveGuestStatus) -> Unit, onInvite: (LiveInvitee) -> Unit, onPerson: (LiveGuest) -> Unit, onAgain: () -> Unit, onClose: () -> Unit
) = LiveSheet("Stage", onClose) {
    val on = guests.filter { it.status == LiveGuestStatus.Approved }
    val asking = guests.filter { it.status == LiveGuestStatus.Requested }
    val invited = guests.filter { it.status == LiveGuestStatus.Invited }
    val full = on.size + invited.size >= LiveStageLogic.GUESTS
    Text("${on.size} of ${LiveStageLogic.GUESTS} guests", color = Quiet, fontSize = OrbitType.label, style = OrbitType.tabular)
    LiveLayoutPicker(layout, onLayout)
    if (asking.isNotEmpty()) {
        Part("Asking to join")
        if (full) Note("The stage is full. Take someone off it first.")
        asking.forEach { g ->
            LiveSeatLine(g.userHandle, if (g.userId !in present) "Not here right now" else g.about.ifBlank { "Wants to join you" }, onPerson = { onPerson(g) }) {
                LiveButton("No", quiet = true, enabled = g.id !in busy) { onSet(g, LiveGuestStatus.Declined) }
                LiveButton("Let in", enabled = !full && g.id !in busy) { onSet(g, LiveGuestStatus.Approved) }
            }
        }
    }
    if (on.isNotEmpty()) {
        Part("On stage")
        on.forEach { g ->
            val how = when { g.userId in onAir -> null; g.userId in present -> "Getting ready"; else -> "Not here right now" }
            LiveSeatLine(g.userHandle, how, onPerson = { onPerson(g) }) { LiveButton("Remove", quiet = true, enabled = g.id !in busy) { onSet(g, LiveGuestStatus.Removed) } }
        }
    }
    if (open) {
        Part("Invite")
        invited.forEach { g ->
            LiveSeatLine(g.userHandle, if (g.userId in present) "Invited" else "Invited, not here right now") { LiveButton("Take back", quiet = true, enabled = g.id !in busy) { onSet(g, LiveGuestStatus.Declined) } }
        }
        val rest = invitees.orEmpty().filter { i -> guests.none { it.userId == i.id } }
        rest.forEach { i ->
            LiveSeatLine(i.handle, if (i.no) "Said not now" else if (i.friend) "Friend, watching now" else "Watching now") {
                if (!i.no) LiveButton("Invite", enabled = !full && i.id !in busy) { onInvite(i) }
            }
        }
        when {
            failed && rest.isEmpty() -> Row(verticalAlignment = Alignment.CenterVertically) { Note("Couldn't check who is watching.", Modifier.weight(1f)); LiveButton("Try again", quiet = true, onClick = onAgain) }
            invitees == null -> Note("Checking who is watching")
            rest.isEmpty() -> Note("Friends who are watching, and people who comment, show up here.")
        }
    }
    Spacer(Modifier.height(OrbitSpace.md))
    LiveToggle("Guests on stage", "People can ask to join, and you can invite", open, onOpen)
}

/** Who is on stage, for everyone else, and the way off it. */
@Composable
internal fun LiveOnStageSheet(seats: List<LiveSeat>, hidden: Boolean, me: String?, onLeave: () -> Unit, onClose: () -> Unit) = LiveSheet("You're on stage", onClose) {
    val host = seats.firstOrNull { it.host }?.handle.orEmpty()
    Note(if (hidden) "Only $host is on the screen right now. Everyone still hears you." else "Everyone watching sees and hears whoever is up here.")
    seats.forEach { s -> LiveSeatLine(s.handle, if (s.host) "Host" else if (s.micOff) "Muted" else null, name = if (s.identity == me) "You" else s.handle) {} }
    Spacer(Modifier.height(OrbitSpace.md))
    LiveButton("Leave stage", Modifier.fillMaxWidth(), quiet = true, onClick = onLeave)
}

@Composable
private fun LiveSeatLine(handle: String, detail: String?, onPerson: (() -> Unit)? = null, name: String = handle, actions: @Composable () -> Unit) {
    Column {
        Box(Modifier.fillMaxWidth().height(1.dp).background(OrbitBone.copy(alpha = 0.14f)))
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(vertical = OrbitSpace.xs), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
            Row(
                Modifier.weight(1f).noRippleClickable(enabled = onPerson != null, role = Role.Button) { onPerson?.invoke() },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)
            ) {
                LivePhoto(handle)
                Column {
                    Text(name, color = OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (detail != null) Text(detail, color = Quiet, fontSize = OrbitType.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            actions()
        }
    }
}

@Composable
private fun LiveLayoutPicker(now: LiveLayout, onPick: (LiveLayout) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = OrbitSpace.sm), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
        LiveLayout.entries.forEach { l ->
            val shape = RoundedCornerShape(OrbitRadius.input)
            Column(
                Modifier.weight(1f).clip(shape).then(if (l == now) Modifier.border(2.dp, OrbitBone, shape) else Modifier)
                    .noRippleClickable(role = Role.RadioButton) { onPick(l) }.semantics { selected = l == now }.padding(vertical = OrbitSpace.xs),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Canvas(Modifier.size(44.dp, 60.dp)) {
                    val gap = 2.dp.toPx() / 2
                    SKETCH.getValue(l).forEach { s ->
                        val at = Offset(size.width * s.left + if (s.left > 0) gap else 0f, size.height * s.top + if (s.top > 0) gap else 0f)
                        val to = Offset(size.width * s.right - if (s.right < 1) gap else 0f, size.height * s.bottom - if (s.bottom < 1) gap else 0f)
                        drawRoundRect(OrbitBone.copy(alpha = 0.4f), at, Size(to.x - at.x, to.y - at.y), CornerRadius(3.dp.toPx()))
                    }
                }
                Text(l.label, color = OrbitBone, fontSize = OrbitType.meta, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

private val SKETCH = mapOf(
    LiveLayout.Spotlight to listOf(LiveSpot(0f, 0f, 1f, 0.667f), LiveSpot(0f, 0.667f, 0.5f, 1f), LiveSpot(0.5f, 0.667f, 1f, 1f)),
    LiveLayout.Grid to listOf(LiveSpot(0f, 0f, 0.5f, 0.5f), LiveSpot(0.5f, 0f, 1f, 0.5f), LiveSpot(0f, 0.5f, 0.5f, 1f), LiveSpot(0.5f, 0.5f, 1f, 1f)),
    LiveLayout.Side to listOf(LiveSpot(0f, 0f, 0.5f, 1f), LiveSpot(0.5f, 0f, 1f, 1f)),
    LiveLayout.Full to listOf(LiveSpot(0f, 0f, 1f, 1f))
)

/**
 * A look at yourself before anyone else gets one. The picture and the sound stay on this phone until "Join now" or
 * "Go on stage", and what is switched off here is off when you get there.
 */
@Composable
internal fun LiveCheckSheet(
    host: String, viewers: Int, invited: Boolean, handle: String, cameraOn: Boolean, micOn: Boolean, canCamera: Boolean, canMic: Boolean, level: StateFlow<Float>, about: String, busy: Boolean,
    onAbout: (String) -> Unit, onCamera: () -> Unit, onMic: () -> Unit, onFlip: () -> Unit, onAllow: () -> Unit, onGo: () -> Unit, onNo: () -> Unit, onClose: () -> Unit,
    picture: @Composable (Modifier) -> Unit
) = LiveSheet("Go on stage", onClose) {
    val seen = cameraOn && canCamera; val heard = micOn && canMic
    Note(if (invited) "$host invited you. Check how you look and sound first. Only you can see this." else "Check how you look and sound first. Only you can see this.")
    Box(Modifier.fillMaxWidth().height(210.dp).clip(RoundedCornerShape(OrbitRadius.input)).background(OrbitBone.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) {
        if (seen) picture(Modifier.fillMaxSize()) else LivePhoto(handle, 76.dp)
        if (heard) LiveAudioWaveform(level, active = true, modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(44.dp).padding(horizontal = OrbitSpace.md, vertical = OrbitSpace.xs))
        if (seen) Box(
            Modifier.align(Alignment.TopEnd).padding(OrbitSpace.xs).size(OrbitSpace.touch).clip(CircleShape).background(OrbitVoid.copy(alpha = 0.55f)).noRippleClickable(role = Role.Button, onClick = onFlip),
            contentAlignment = Alignment.Center
        ) { Icon(Ph.CameraRotateBold, "Flip camera", tint = OrbitBone, modifier = Modifier.size(20.dp)) }
    }
    Row(Modifier.padding(top = OrbitSpace.sm), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        LiveButton(if (!canMic) "Allow microphone" else if (micOn) "Mic on" else "Mic off", Modifier.weight(1f), quiet = true, onClick = if (canMic) onMic else onAllow)
        LiveButton(if (!canCamera) "Allow camera" else if (cameraOn) "Camera on" else "Camera off", Modifier.weight(1f), quiet = true, onClick = if (canCamera) onCamera else onAllow)
    }
    Spacer(Modifier.height(OrbitSpace.sm))
    if (!invited) LiveField(about, "What do you want to talk about?", LiveStageLogic.ABOUT_MAX, onValue = onAbout)
    else Note(LiveStageLogic.audience(viewers, seen, heard))
    Spacer(Modifier.height(if (invited) 0.dp else OrbitSpace.sm))
    // Someone who allows neither has nothing to go on stage with.
    LiveButton(if (invited) "Go on stage" else "Ask to join", Modifier.fillMaxWidth(), enabled = !busy && (canCamera || canMic), onClick = onGo)
    if (invited) { Spacer(Modifier.height(10.dp)); LiveButton("Not now", Modifier.fillMaxWidth(), quiet = true, enabled = !busy, onClick = onNo) }
}

@Composable
internal fun LiveWaitingSheet(host: String, busy: Boolean, onCancel: () -> Unit, onClose: () -> Unit) = LiveSheet("Waiting for the stage", onClose) {
    Note("$host can see your request. Nothing is on until you say yes.")
    LiveButton("Cancel request", Modifier.fillMaxWidth(), quiet = true, enabled = !busy, onClick = onCancel)
}

@Composable
internal fun LiveYoureNextSheet(host: String, viewers: Int, camera: Boolean, mic: Boolean, busy: Boolean, onJoin: () -> Unit, onNo: () -> Unit, onClose: () -> Unit) = LiveSheet("You're next", onClose) {
    Note("$host let you in. ${LiveStageLogic.audience(viewers, camera, mic)}")
    LiveButton("Join now", Modifier.fillMaxWidth(), enabled = !busy, onClick = onJoin)
    Spacer(Modifier.height(10.dp))
    LiveButton("Not now", Modifier.fillMaxWidth(), quiet = true, enabled = !busy, onClick = onNo)
}

/** Someone asked this person up. It stays where it is until they answer, and never opens the camera by itself. */
@Composable
internal fun LiveInvitedBar(host: String, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    Row(
        modifier.fillMaxWidth().padding(top = 9.dp).clip(RoundedCornerShape(OrbitRadius.input)).background(OrbitBone).padding(start = 13.dp, top = 6.dp, bottom = 6.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("$host invited you on stage", color = OrbitVoid, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Box(Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(OrbitRadius.pill)).background(OrbitVoid).noRippleClickable(role = Role.Button, onClick = onOpen).padding(horizontal = 15.dp), contentAlignment = Alignment.Center) {
            Text("Get ready", color = OrbitBone, fontSize = OrbitType.label, fontWeight = FontWeight.Bold)
        }
    }
}

/** Mute, camera and the way off, for someone on another person's stage. */
@Composable
internal fun LiveOnStageControls(micOn: Boolean, cameraOn: Boolean, onMic: () -> Unit, onCamera: () -> Unit, onLeave: () -> Unit, modifier: Modifier = Modifier) {
    @Composable
    fun one(text: String, clay: Boolean, weight: Modifier, onClick: () -> Unit) = Box(
        weight.heightIn(min = 46.dp).clip(RoundedCornerShape(OrbitRadius.pill)).background(OrbitVoid.copy(alpha = 0.55f)).border(1.dp, OrbitBone.copy(alpha = 0.14f), RoundedCornerShape(OrbitRadius.pill))
            .noRippleClickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Text(text, color = if (clay) OrbitClay else OrbitBone, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1) }
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
        one(if (micOn) "Mute" else "Unmute", !micOn, Modifier.weight(1f), onMic)
        one(if (cameraOn) "Camera off" else "Camera on", !cameraOn, Modifier.weight(1f), onCamera)
        one("Leave stage", true, Modifier.weight(1f), onLeave)
    }
}
