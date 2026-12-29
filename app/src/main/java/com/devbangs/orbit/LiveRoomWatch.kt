package com.devbangs.orbit

import android.content.Context
import android.net.ConnectivityManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Watching a live your own way: what this phone does about it. How it looks is in LiveWatchUi.kt.

/** What Android's small window needs to know about a live. [auto] opens it when somebody leaves Orbit. */
internal data class LiveFloat(val sound: Boolean, val auto: Boolean, val onSound: () -> Unit)

internal val LiveRoom.mode: LiveWatchMode get() = if (listening) LiveWatchMode.Listen else if (ui.cleanView) LiveWatchMode.Clean else LiveWatchMode.Full

/** A question of theirs that nobody has answered yet. */
internal val LiveRoom.stillAsking: String? get() = if (asHost || !current.live || ui.ended) null else feed.me.asks.firstOrNull { it.state == "waiting" }?.text

internal fun LiveRoom.show(way: LiveWatchMode) {
    listen(way == LiveWatchMode.Listen)
    // Whoever asks for the picture back has changed their mind about sound only, or the next live would hide it again.
    if (!listening && choices.data == LiveData.SoundOnly) choose(choices.copy(data = LiveData.Auto))
    ui = LiveLogic.reduce(ui, LiveRoomEvent.Clean(way == LiveWatchMode.Clean))
    panel = LivePanel.None
}

/** Listening with the sound off would leave nothing at all. */
private fun LiveRoom.listen(on: Boolean) {
    listening = on
    if (on) engine.setListening(true)
}

internal fun LiveRoom.choose(next: LiveChoices) {
    val was = choices
    choices = next
    next.save(context)
    if (next.data != was.data) {
        listen(next.data == LiveData.SoundOnly)
        if (listening) { ui = LiveLogic.reduce(ui, LiveRoomEvent.Clean(false)); panel = LivePanel.None }
    }
}

/** Leaving. A question that is still waiting is worth a word first. */
internal fun LiveRoom.leave(go: LiveDoors) {
    if (ui.role == LiveRole.Cohost && !ui.ended) panel = LivePanel.Leave
    else if (stillAsking != null) panel = LivePanel.Going
    else go.onClose()
}

internal fun LiveRoom.press(what: LiveNudge, go: LiveDoors) {
    if (!signedIn) { go.onNeedSignIn(); return }
    val on = what !in nudged; val was = pressedAt
    pressedAt = if (on) was + (what to System.currentTimeMillis()) else was - what
    scope.launch {
        val problem = LiveWatchApi.nudge(context, current.id, what, on)
        if (problem != null) { pressedAt = was; Notice.show(problem) }
        else if (on && !toldQuiet) { toldQuiet = true; Notice.show("Sent quietly. Only the host sees the total") }
    }
}

internal fun LiveRoom.heard(what: LiveNudge) {
    follower.mine { it.copy(nudges = it.nudges - what) }
    scope.launch { LiveWatchApi.heard(context, current.id, what)?.let { problem -> Notice.show(problem); follower.soon() } }
}

/** The host said they heard something. Whoever asked for it is told, and their button comes up again. */
internal fun LiveRoom.watchNews(feed: LiveFeed) {
    val stream = feed.doc?.stream ?: return
    val before = heardAt
    heardAt = stream.heardAt
    if (before == null) {
        // Coming back into a live. What was pressed before still counts.
        val at = System.currentTimeMillis()
        pressedAt = feed.me.nudged.associateWith { at } + pressedAt
    } else if (before != stream.heardAt && stream.heard != null && stream.heard in nudged) {
        pressedAt = pressedAt - stream.heard
        LiveWatchLogic.answered(stream.heard, stream.hostHandle)?.let(Notice::show)
    }
}

/**
 * Whether this phone stays connected, how much picture it asks for, the small window, and sound with the phone locked.
 * Leaving Orbit used to leave the sound of a live playing with no way to stop it.
 */
@Composable
internal fun LiveRoom.YourWay(active: Boolean, following: Set<String>, friendly: Set<String>, onFloat: (LiveFloat?) -> Unit, go: LiveDoors) {
    if (asHost) return
    SideEffect { if (follows != following) follows = following; if (friends != friendly) friends = friendly }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val watch = LifecycleEventObserver { _, _ -> onScreen = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) }
        owner.lifecycle.addObserver(watch)
        onDispose { owner.lifecycle.removeObserver(watch) }
    }
    val stays = LiveWatchLogic.staysOn(onScreen, onStage, mode)
    LaunchedEffect(stays) {
        engine.hush(!stays)
        if (stays) away = false else { delay(LiveWatchLogic.AWAY_MS); away = true }
    }
    LaunchedEffect(active, choices.data) {
        val network = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        while (active) {
            metered = network?.isActiveNetworkMetered == true
            engine.limit(LiveWatchLogic.cap(choices.data, metered, Comfort.savingData(context)))
            delay(5_000)
        }
    }
    // Android only lets sound go on behind a locked screen while a notice says so. Its button stops the live.
    val behind = listening && active && !onStage && signedIn && !ui.ended && !ui.banned
    DisposableEffect(behind) {
        engine.soundOnly = behind
        if (behind) LiveService.listen(context, current.hostHandle, current.title)
        onDispose { engine.soundOnly = false; if (behind) LiveService.stop(context) }
    }
    LaunchedEffect(behind) { if (behind) LiveService.stops.collect { go.onClose() } }
    val floats = active && !onStage && !ui.ended && !ui.banned && !listening
    LaunchedEffect(floats, choices.leaveSmall, engineState.listening) {
        onFloat(if (floats) LiveFloat(engineState.listening, choices.leaveSmall) { engine.setListening(!engineState.listening) } else null)
    }
    DisposableEffect(Unit) { onDispose { onFloat(null) } }
}

/** Android's small window shows the host and nothing else, until there is nothing to show. */
@Composable
internal fun LiveRoom.OverSmallWindow() {
    if (ui.ended || ui.banned) Box(Modifier.fillMaxSize().background(OrbitVoid), contentAlignment = Alignment.Center) {
        Text("The live has ended", color = OrbitBone, fontSize = OrbitType.label, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
}

/** Listening, in the space the top and the bottom leave free. A low screen keeps what matters. */
@Composable
internal fun LiveRoom.Listening(modifier: Modifier) = BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
    LiveListenPage(current.hostHandle, speaking = engineState.speakingIds.isNotEmpty(), room = maxHeight, onPicture = { show(LiveWatchMode.Full) })
}

@Composable
internal fun LiveRoom.WatchPanels(go: LiveDoors) {
    val activity = context as? android.app.Activity
    val canFloat = activity != null && Windows.canFloat(context) && !onStage
    val close = { panel = LivePanel.None }
    val float = {
        close()
        if (activity != null) Windows.floatLive(activity, LiveFloat(engineState.listening, choices.leaveSmall) {})
    }
    when (panel) {
        LivePanel.View -> LiveViewSheet(
            mode, choices, engineState.listening, canFloat, metered, onMode = { show(it) }, onFloat = { if (listening) show(LiveWatchMode.Full); float() }, onChoose = { choose(it) },
            onSound = { engine.setListening(it) }, onClose = close
        )
        LivePanel.Told -> LiveToldSheet(feed.nudges, onHeard = { heard(it) }, onClose = close)
        LivePanel.Going -> LiveBeforeYouGo(stillAsking.orEmpty(), canFloat && !listening, onFloat = float, onLeave = { close(); go.onClose() }, onClose = close)
        else -> Unit
    }
}
