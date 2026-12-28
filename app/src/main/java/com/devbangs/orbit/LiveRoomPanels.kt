package com.devbangs.orbit

import java.util.UUID
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Whatever is open over the live. */
@Composable
internal fun LiveRoom.Panels(blocks: Set<String>, go: LiveDoors, shareScreen: () -> Unit) {
    val rules = rememberLiveRules()
    when (panel) {
        LivePanel.None -> Unit
        LivePanel.Tools -> LiveToolsSheet(
            current.topic, shown, sparkCount, viewers, engineState.sharingScreen, ui.poll != null, ui.torch, plan, current.rules, feed.desk?.waiting ?: 0, feed.desk?.mods?.size ?: 0,
            onAction = { act(it) },
            onOpen = { box ->
                panel = LivePanel.None
                fun look(page: LiveSafetyPage) { desk = page; panel = LivePanel.Safety }
                when (box) {
                    LiveToolbox.Poll -> if (ui.poll == null) panel = LivePanel.Poll
                    LiveToolbox.Screen -> shareScreen()
                    LiveToolbox.Comments -> look(LiveSafetyPage.Comments)
                    LiveToolbox.Held -> look(LiveSafetyPage.Held)
                    LiveToolbox.Mods -> look(LiveSafetyPage.Mods)
                    LiveToolbox.Log -> look(LiveSafetyPage.Log)
                    LiveToolbox.Rules -> scope.launch { Notice.show(if (LiveRepository.pinWords(context, current.id, current.rules)) "Rules pinned" else "Couldn't pin that. Try again.") }
                    LiveToolbox.Light -> if (!engineState.torchReady) Notice.show("This camera has no light") else engine.setTorch(!engineState.torch)
                    LiveToolbox.Flip -> scope.launch { engine.flipCamera() }
                    LiveToolbox.Details -> panel = LivePanel.Details
                    LiveToolbox.Clean -> ui = LiveLogic.reduce(ui, LiveRoomEvent.Clean(true))
                }
            },
            onClose = { if (panel == LivePanel.Tools) panel = LivePanel.None }
        )
        LivePanel.Asks -> LiveAsksSheet(
            asksTool, shown, plan.takeIf { served && LiveNextKind.FirstQuestion !in usedNext } ?: LivePlan(), story?.answered.orEmpty(), act = { act(it); if (it is LiveToolAction.Answer) panel = LivePanel.None },
            onOpen = { q -> if (served) { about = q.asMessage(stream.id); aboutQuestion = true; panel = LivePanel.Person } },
            onFirst = { firstQuestion(); panel = LivePanel.None }, onClose = { panel = LivePanel.None }
        )
        LivePanel.Person -> about?.let { msg ->
            val who = LivePerson(msg.userId, msg.authorHandle)
            LivePersonSheet(
                msg, mine = msg.userId == me, power = power, canAct = LiveSafetyLogic.canActOn(power, msg.userId, me, stream.hostId, feed.desk),
                isMod = feed.desk?.mods.orEmpty().any { it.userId == msg.userId }, mutedUntil = feed.desk?.mutedUntil(msg.userId, now), now = now,
                onPin = { scope.launch { if (!LiveRepository.pinMessage(context, current.id, msg)) Notice.show("Couldn't pin that. Try again.") } },
                onTakeDown = { if (aboutQuestion) safety.dropAsk(msg.id) else safety.takeDown(msg.id) }, onMute = { safety.mute(who, it) }, onUnmute = { safety.unmute(who) }, onRemove = { safety.remove(who) },
                onModerator = { safety.moderator(who, it) }, onProfile = { go.onOpenProfile(msg.authorHandle) },
                onReport = { go.onReport(ReportTarget(if (aboutQuestion) "live_ask" else "live_comment", msg.id, msg.authorHandle)) },
                onBlock = { blocking = msg.authorHandle; panel = LivePanel.Block }, onClose = { panel = LivePanel.None }, question = aboutQuestion
            )
        }
        LivePanel.Safety -> LiveSafetySheet(desk, power, current, feed.desk ?: LiveDesk(), now, safety, rules.takeIf { asHost }, onBack = if (asHost) ({ panel = LivePanel.Tools }) else null) { panel = LivePanel.None }
        LivePanel.About -> LiveAboutSheet(
            current, LiveLogic.elapsedLabel(current.startedAt, now), onProfile = { go.onOpenProfile(current.hostHandle) }, onClean = { ui = LiveLogic.reduce(ui, LiveRoomEvent.Clean(true)) },
            onReport = { if (signedIn) go.onReport(ReportTarget("live", stream.id, current.hostHandle)) else go.onNeedSignIn() },
            onBlock = { if (signedIn) { blocking = current.hostHandle; panel = LivePanel.Block } else go.onNeedSignIn() }, onClose = { panel = LivePanel.None }
        )
        LivePanel.Block -> LiveConfirm(
            "Block $blocking?", if (blocking.equals(current.hostHandle, true)) "You leave this live, and you won't see each other anywhere in Orbit." else if (asHost) "They leave your live, and you won't see each other anywhere in Orbit." else "You won't see each other anywhere in Orbit. They aren't told.",
            yes = "Block", no = "Cancel", destructive = true,
            onYes = {
                panel = LivePanel.None
                go.onBlock(blocking)
                if (blocking.equals(current.hostHandle, true)) go.onClose()
            },
            onNo = { panel = LivePanel.None }
        )
        LivePanel.Ask -> LiveAskSheet(
            current.hostHandle, asksTool, shown.copy(asks = shown.asks.filter { it.handle.lowercase() !in blocks }), me, if (served) feed.me.asked else voted,
            mine = feed.me.asks, line = line, onTakeBack = { question(it, "drop") },
            onOpen = if (served) ({ q -> about = q.asMessage(stream.id); aboutQuestion = true; panel = LivePanel.Person }) else null,
            onSend = { text ->
                if (served) scope.launch {
                    val id = unasked?.takeIf { it.first == text }?.second ?: UUID.randomUUID().toString()
                    val answer = LiveQuestionsApi.ask(context, stream.id, id, text)
                    val got = answer.got
                    unasked = if (got == null) text to id else null
                    if (got == null) { Notice.show(answer.refusal ?: "Couldn't send. Try again."); return@launch }
                    follower.mine { f ->
                        f.copy(me = if (got.joined) f.me.copy(asked = f.me.asked + got.id) else f.me.copy(asks = f.me.asks.filter { it.id != got.id } + LiveMyAsk(got.id, LiveToolLogic.clean(text, 140), got.state)))
                    }
                    Notice.show(LiveQuestionLogic.said(got) ?: "Asked. We'll tell you when it's your turn")
                    panel = LivePanel.None
                } else scope.launch {
                    val sent = engine.send(LiveToolLogic.encodeAskMessage(UUID.randomUUID().toString(), text), to = stream.hostId)
                    Notice.show(if (sent) "Sent to the host" else "Couldn't send. Try again.")
                }
            },
            onVote = { id ->
                if (served) scope.launch {
                    val problem = LiveQuestionsApi.vote(context, id)
                    if (problem == null) follower.mine { it.copy(me = it.me.copy(asked = it.me.asked + id)) } else Notice.show(problem)
                } else { voted = voted + id; scope.launch { engine.send(LiveToolLogic.encodeVote(id), to = stream.hostId) } }
            },
            onClose = { panel = LivePanel.None }
        )
        LivePanel.Details -> LiveDetailsSheet(
            viewers, maxOf(peak, viewers), if (served) story?.answered?.size else null, story?.followers, sparkCount, current.rules,
            LiveLogic.connectionWords(ui.quality, ui.link == LiveLinkState.Reconnecting, ui.error)
        ) { panel = LivePanel.None }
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
            onLaunch = { startPoll(pollQuestion, pollOptions) { panel = LivePanel.None; pollQuestion = ""; pollOptions = listOf("", "") } },
            onClose = { panel = LivePanel.None }
        )
        LivePanel.EndLive -> LiveSheet("End your live?", { panel = LivePanel.None }) {
            Text(LiveLogic.endWords(story?.answered?.size ?: 0, maxOf(peak, viewers), viewers), color = OrbitBone.copy(alpha = 0.6f), fontSize = OrbitType.label, modifier = Modifier.padding(bottom = OrbitSpace.md))
            Box(
                Modifier.fillMaxWidth().height(OrbitSpace.touch).clip(RoundedCornerShape(OrbitRadius.pill)).background(OrbitClay).noRippleClickable(enabled = !ending, role = androidx.compose.ui.semantics.Role.Button) { endLive() },
                contentAlignment = Alignment.Center
            ) { Text(if (ending) "Ending" else "End live", color = OrbitVoid, fontSize = OrbitType.body, fontWeight = FontWeight.Bold) }
            Spacer(Modifier.height(10.dp))
            LiveButton("Keep going", Modifier.fillMaxWidth(), quiet = true) { panel = LivePanel.None }
        }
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
                Text(g.userHandle, color = OrbitBone, fontSize = OrbitType.body, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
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
