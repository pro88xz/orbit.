package com.devbangs.orbit

import android.content.Context
import android.media.AudioManager
import android.net.Uri
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A song chosen before recording. [cut] is an exact copy of [part] alone, with [AddedSounds.LEAD_MS] in front of it. */
internal data class SongToRecord(val whole: AddedSound, val part: SongPart, val cut: AddedSound) {
    /** Once a recording uses the copy, a draft or a post on its way may still need it. */
    var used = false

    fun forget(context: Context) { if (!used) AddedSounds.file(context, cut).delete() }
}

/** One recording made while the song played. The song reaches it [skipMs] into the file, and [keepMs] from there is used. Its own sound is [micLateMs] behind the picture. */
internal data class SongTake(val uri: Uri, val skipMs: Long, val keepMs: Long, val micLateMs: Long)

/** What a finished recording to a song opens with in the editor: only the clean song is heard, and it is tied to the picture. */
internal fun songEdit(cut: AddedSound, skipMs: Long, keepMs: Long, fileMs: Long, micLateMs: Long = 0L): VideoEdit = VideoEdit(
    startMs = skipMs, endMs = (skipMs + keepMs).takeIf { it < fileMs - 20 } ?: 0L, sound = false,
    track = cut.copy(volume = 1f, fromMs = AddedSounds.LEAD_MS, anchorMs = skipMs, micLateMs = micLateMs)
)

/** Plays a song out loud. It gives way to a call, and stops when Orbit is left. */
@OptIn(UnstableApi::class)
internal class SongPlayer(context: Context, file: java.io.File) {
    private val player = ExoPlayer.Builder(context.applicationContext)
        // Some MP3s only say roughly where a moment is. This finds it by counting, so a part starts where it is drawn.
        .setMediaSourceFactory(DefaultMediaSourceFactory(context.applicationContext, DefaultExtractorsFactory().setMp3ExtractorFlags(Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING)))
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
        .setHandleAudioBecomingNoisy(true).build().apply { setMediaItem(MediaItem.fromUri(Uri.fromFile(file))); prepare() }
    var playing by mutableStateOf(false)
        private set

    init {
        player.addListener(object : Player.Listener {
            override fun onEvents(p: Player, events: Player.Events) { playing = p.playWhenReady && p.playbackState != Player.STATE_ENDED && p.playbackState != Player.STATE_IDLE }
        })
    }

    /** What is heard right now, with the time the speaker takes already counted. */
    val atMs: Long get() = player.currentPosition
    val sounding: Boolean get() = player.isPlaying
    /** Ready at this moment, so that play() is heard at once. */
    fun cue(ms: Long) { player.pause(); player.seekTo(ms) }
    fun play() = player.play()
    fun pause() = player.pause()
    fun release() = player.release()
}

internal fun mediaMuted(context: Context): Boolean = context.getSystemService(AudioManager::class.java)?.getStreamVolume(AudioManager.STREAM_MUSIC) == 0

// ── On the camera ──

/** Add a song, or the song that is going to play. */
@Composable
internal fun SongPill(song: SongToRecord?, onOpen: () -> Unit, onRemove: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.height(OrbitSpace.touch).clip(RoundedCornerShape(OrbitRadius.pill)).background(OrbitVoid.copy(alpha = OrbitAlpha.control)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            Modifier.height(OrbitSpace.touch).weight(1f, fill = false).noRippleClickable(role = Role.Button, onClickLabel = if (song == null) "Choose a song to record to" else "Change the part", onClick = onOpen)
                .padding(start = OrbitSpace.md, end = if (song == null) OrbitSpace.md else OrbitSpace.xxs),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)
        ) {
            Icon(Ph.MusicNotesBold, null, tint = OrbitBone, modifier = Modifier.size(OrbitIcon.button))
            Text(song?.whole?.name ?: "Add a song", color = OrbitBone, style = OrbitText.body.merge(androidx.compose.ui.text.TextStyle(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false).widthIn(max = 180.dp))
        }
        if (song != null) OrbitIconButton(Ph.XBold, "Record without a song", glyph = OrbitIcon.small, tint = OrbitBone, onClick = onRemove)
    }
}

/** From the song list to a part of any length, ready to record to. */
@Composable
internal fun SongForCamera(now: SongToRecord?, onReady: (SongToRecord) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var whole by remember { mutableStateOf(now?.whole) }
    var busy by remember { mutableStateOf(false) }
    fun take(from: Uri, title: String?) {
        if (busy) return
        busy = true
        scope.launch {
            when (val taken = AddedSounds.take(context.applicationContext, from, title)) {
                is AddedSounds.Taken.Refused -> Notice.show(taken.why)
                is AddedSounds.Taken.Ready -> if (taken.sound.lengthMs < SongPart.SHORTEST_MS) Notice.show("That sound is too short to record to.") else whole = taken.sound
            }
            busy = false
        }
    }
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { if (it != null) take(it, null) }
    whole?.let { sound ->
        SongPartScreen(sound, now?.takeIf { it.whole.file == sound.file }?.part, busy, onUse = { part ->
            busy = true
            scope.launch {
                val cut = AddedSounds.cut(context.applicationContext, sound, part)
                busy = false
                if (cut == null) Notice.show("Orbit couldn't get that part ready. Your phone may be out of space.") else onReady(SongToRecord(sound, part, cut))
            }
        }, onOther = { whole = null }, onBack = { if (now != null) onClose() else whole = null })
    } ?: SongsScreen(busy, { from, title -> take(from, title) }, { pick.launch("audio/*") }, onClose)
}

@Composable
private fun SongPartScreen(sound: AddedSound, before: SongPart?, busy: Boolean, onUse: (SongPart) -> Unit, onOther: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    var part by remember(sound.file) { mutableStateOf(before ?: SongPart(0L, minOf(30_000L, sound.lengthMs), sound.lengthMs)) }
    // What is heard. It follows once the finger lifts, or the song would stutter all the way.
    var heard by remember(sound.file) { mutableStateOf(part) }
    var touched by remember(sound.file) { mutableStateOf(before != null) }
    val shape by produceState<SoundShape?>(null, sound.file) { SoundShape.read(AddedSounds.file(context, sound)) { value = it } }
    val player = remember(sound.file) { SongPlayer(context, AddedSounds.file(context, sound)).apply { cue(part.fromMs); play() } }
    DisposableEffect(player) {
        val lifecycle = (context as? ComponentActivity)?.lifecycle
        val away = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) player.pause() }
        lifecycle?.addObserver(away)
        onDispose { lifecycle?.removeObserver(away); player.release() }
    }
    var at by remember(sound.file) { mutableLongStateOf(0L) }
    fun set(next: SongPart, done: Boolean) { part = next; if (done && next != heard) { heard = next; player.cue(next.fromMs); player.play() } }
    LaunchedEffect(player) { while (true) { at = player.atMs; if (player.playing && (at >= heard.toMs || at < heard.fromMs - 400)) { player.cue(heard.fromMs); player.play() }; delay(40) } }
    // Until someone chooses, the strongest part is the best guess there is.
    LaunchedEffect(shape?.done) { if (shape?.done == true && !touched) shape?.let { set(SoundShape.best(it.levels, sound.lengthMs), true) } }
    LaunchedEffect(busy) { if (busy) player.pause() }
    // Taken even while it is busy, or it would close the camera underneath.
    BackHandler { if (!busy) onBack() }
    SongPartPage(
        sound.name, part, shape, player.playing, { at }, busy, onPart = { p, done -> touched = true; set(p, done) },
        onPlay = { if (player.playing) player.pause() else { if (player.atMs !in heard.fromMs..heard.toMs) player.cue(heard.fromMs); player.play() } }, onUse = { onUse(part) }, onOther = onOther, onBack = onBack
    )
}

@Composable
internal fun SongPartPage(
    name: String, part: SongPart, shape: SoundShape?, playing: Boolean, at: () -> Long, busy: Boolean,
    onPart: (SongPart, Boolean) -> Unit, onPlay: () -> Unit, onUse: () -> Unit, onOther: () -> Unit, onBack: () -> Unit
) {
    val c = OrbitTheme.colors
    val best = remember(shape?.done, part.songMs) { shape?.takeIf { it.done }?.let { SoundShape.best(it.levels, part.songMs) } }
    val listen: @Composable (Modifier) -> Unit = { m ->
        Column(m.padding(horizontal = OrbitSpace.gutter), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(name, color = c.ink, style = OrbitText.section, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Text(formatScrubTime(part.forMs), color = c.ink, style = OrbitText.display.merge(OrbitType.tabular).copy(fontSize = OrbitType.count, lineHeight = OrbitType.count), modifier = Modifier.padding(top = OrbitSpace.sm))
            Text("${formatScrubTime(part.fromMs)} to ${formatScrubTime(part.toMs)}", color = c.muted, style = OrbitText.body.merge(OrbitType.tabular), modifier = Modifier.padding(top = OrbitSpace.xxs))
            OrbitIconButton(if (playing) Ph.PauseFill else Ph.PlayFill, if (playing) "Pause" else "Play", Modifier.padding(top = OrbitSpace.md), DiscStyle.Quiet, disc = 56.dp, enabled = !busy, onClick = onPlay)
            OrbitButton("Another song", Modifier.padding(top = OrbitSpace.xs), ButtonRole.Plain, ButtonSize.Small, enabled = !busy, onClick = onOther)
        }
    }
    val choose: @Composable (Modifier) -> Unit = { m ->
        Column(m.padding(vertical = OrbitSpace.sm)) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = OrbitSpace.gutter), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
                if (best == null) OrbitButton("Strongest part", size = ButtonSize.Small, enabled = false) {} else OrbitChip("Strongest part", part == best) { onPart(best, true) }
                for ((label, ms) in listOf("15s" to 15_000L, "30s" to 30_000L, "60s" to 60_000L)) if (ms < part.songMs) OrbitChip(label, part.forMs == ms && part != best) { onPart(part.lasting(ms), true) }
                if (part.songMs <= SongPart.LONGEST_MS) OrbitChip("Whole song", part.forMs == part.songMs) { onPart(SongPart(0L, part.songMs, part.songMs), true) }
                else OrbitChip("3 min", part.forMs == SongPart.LONGEST_MS) { onPart(part.lasting(SongPart.LONGEST_MS), true) }
            }
            Column(Modifier.padding(horizontal = OrbitSpace.gutter)) {
                Spacer(Modifier.height(OrbitSpace.md))
                NearPart(part, shape, if (playing) at else null, onPart)
                Spacer(Modifier.height(OrbitSpace.xs))
                PartInSong(part, shape, onPart)
                Text("Drag either end to make it longer or shorter. Only use music you made or have permission to use.", color = c.muted, style = OrbitText.meta, modifier = Modifier.padding(top = OrbitSpace.xs))
            }
        }
    }
    Column(Modifier.fillMaxSize().background(c.bg).keepsTouches {}.statusBarsPadding().navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        OrbitTopBar("Choose the part", { if (!busy) onBack() }) { OrbitButton("Use it", Modifier.padding(end = OrbitSpace.xs).width(IntrinsicSize.Max), ButtonRole.Signal, busy = busy, onClick = onUse) }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            if (maxWidth > maxHeight) Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) { listen(Modifier.weight(1f).verticalScroll(rememberScrollState())); Box(Modifier.weight(1f)) { choose(Modifier.column()) } }
            else Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) { listen(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())); choose(Modifier.column()) }
        }
    }
}

internal enum class Grab { Start, End, Move, Jump }

/** What a finger at [x] takes hold of: an end, the part itself, or a place further along. Ends can be missed by [slack]. */
internal fun grabAt(x: Float, left: Float, right: Float, slack: Float): Grab {
    // Inside a narrow part there is still room to hold the middle.
    val inside = minOf(slack / 2, (right - left) / 4)
    return when {
        x < left - slack || x > right + slack -> Grab.Jump
        x < left + inside -> Grab.Start
        x > right - inside -> Grab.End
        else -> Grab.Move
    }
}

private fun DrawScope.frame(left: Float, right: Float, grip: Float, line: Float, ink: androidx.compose.ui.graphics.Color, notch: androidx.compose.ui.graphics.Color) {
    val r = CornerRadius(OrbitRadius.compact.toPx())
    drawRoundRect(ink, Offset(left - grip / 2, line / 2), Size(right - left + grip, size.height - line), r, Stroke(line))
    for (x in listOf(left - grip, right)) {
        drawRoundRect(ink, Offset(x, 0f), Size(grip, size.height), r)
        val w = 2.dp.toPx(); val h = size.height * 0.28f; drawRoundRect(notch, Offset(x + (grip - w) / 2, (size.height - h) / 2), Size(w, h), CornerRadius(w / 2))
    }
}

/** Nothing under this page takes a tap. A button would do that too, but then a screen reader finds one big button and none of what is on it. */
internal fun Modifier.keepsTouches(onTap: () -> Unit): Modifier = pointerInput(Unit) { detectTapGestures { onTap() } }

/** The part itself, large. Its ends move under a finger, and anywhere else the song slides along beneath it. */
@Composable
private fun NearPart(part: SongPart, shape: SoundShape?, at: (() -> Long)?, onPart: (SongPart, Boolean) -> Unit) {
    val c = OrbitTheme.colors
    val still = rememberReducedMotion()
    val now by rememberUpdatedState(part); val tell by rememberUpdatedState(onPart)
    var hold by remember { mutableStateOf<Grab?>(null) }
    // Where the finger came down. A drag is only recognised a little further on.
    var touched by remember { mutableFloatStateOf(0f) }
    // While an end is pulled the picture stands still. Then it draws near or away, so the whole part is in view again.
    val from = remember { Animatable(part.fromMs.toFloat()) }; val span = remember { Animatable(part.forMs.toFloat()) }
    LaunchedEffect(part, hold) {
        when (hold) {
            Grab.Start, Grab.End -> Unit
            null -> if (still) { from.snapTo(part.fromMs.toFloat()); span.snapTo(part.forMs.toFloat()) } else { launch { from.animateTo(part.fromMs.toFloat(), tween(OrbitMotion.ROUTE_MS)) }; span.animateTo(part.forMs.toFloat(), tween(OrbitMotion.ROUTE_MS)) }
            else -> { from.snapTo(part.fromMs.toFloat()); span.snapTo(part.forMs.toFloat()) }
        }
    }
    val edge = 0.16f
    Canvas(
        Modifier.fillMaxWidth().height(104.dp).semantics {
            contentDescription = "Where the part starts"
            progressBarRangeInfo = ProgressBarRangeInfo(part.fromMs.toFloat(), 0f..(part.songMs - part.forMs).coerceAtLeast(1L).toFloat())
            setProgress { tell(now.movedTo(it.toLong()), true); true }
        }.pointerInput(Unit) { awaitEachGesture { touched = awaitFirstDown(requireUnconsumed = false).position.x } }.pointerInput(Unit) {
            // The finger can lift before the last move is drawn, so the gesture keeps its own count.
            var first = now; var last = now; var moved = 0f
            fun per() = span.value / (size.width * (1 - 2 * edge))
            detectHorizontalDragGestures(
                onDragStart = { first = now; last = now; moved = 0f; hold = grabAt(touched, size.width * edge, size.width * (1 - edge), 32.dp.toPx()).let { if (it == Grab.Jump) Grab.Move else it } },
                onDragEnd = { hold = null; tell(last, true) }, onDragCancel = { hold = null; tell(last, true) }
            ) { change, by ->
                change.consume(); moved += by
                val ms = (moved * per()).toLong(); val out = (size.width * edge * 0.8f * per()).toLong()
                last = when (hold) {
                    Grab.Start -> first.startingAt((first.fromMs + ms).coerceAtLeast(first.fromMs - out))
                    Grab.End -> first.endingAt((first.toMs + ms).coerceAtMost(first.toMs + out))
                    else -> first.movedTo(first.fromMs - ms)
                }
                tell(last, false)
            }
        }
    ) {
        val l = size.width * edge; val per = span.value / (size.width * (1 - 2 * edge)).toDouble()
        fun x(ms: Long) = (l + (ms - from.value) / per).toFloat()
        val a = from.value - l * per; val b = a + size.width * per; val left = x(part.fromMs); val right = x(part.toMs); val pad = 14.dp.toPx()
        bars(shape, a, b, part.songMs, pad, c.ink.copy(alpha = OrbitAlpha.off))
        clipRect(left, 0f, right.coerceAtLeast(left), size.height) { drawRect(c.bg); bars(shape, a, b, part.songMs, pad, c.ink) }
        at?.invoke()?.let { t -> if (t in part.fromMs..part.toMs) drawRect(OrbitSignal, Offset(x(t) - 1.dp.toPx(), 5.dp.toPx()), Size(2.dp.toPx(), size.height - 10.dp.toPx())) }
        frame(left, right, 14.dp.toPx(), 3.dp.toPx(), c.ink, c.bg)
    }
}

/** The whole song with the part in it. Here one pull covers a chorus. */
@Composable
private fun PartInSong(part: SongPart, shape: SoundShape?, onPart: (SongPart, Boolean) -> Unit) {
    val c = OrbitTheme.colors
    val now by rememberUpdatedState(part); val tell by rememberUpdatedState(onPart)
    val margin = 10.dp
    var touched by remember { mutableFloatStateOf(0f) }
    Canvas(
        Modifier.fillMaxWidth().height(56.dp).semantics {
            contentDescription = "How long the part is"
            progressBarRangeInfo = ProgressBarRangeInfo(part.forMs.toFloat(), 0f..minOf(part.songMs, SongPart.LONGEST_MS).toFloat())
            setProgress { tell(now.lasting(it.toLong()), true); true }
        }
            .pointerInput(Unit) { awaitEachGesture { touched = awaitFirstDown(requireUnconsumed = false).position.x } }
            .pointerInput(Unit) { detectTapGestures { p -> val m = margin.toPx(); tell(now.movedTo(((p.x - m) / (size.width - 2 * m) * now.songMs).toLong() - now.forMs / 2), true) } }
            .pointerInput(Unit) {
                var first = now; var last = now; var moved = 0f; var hold = Grab.Move
                detectHorizontalDragGestures(
                    onDragStart = {
                        val m = margin.toPx(); val px = (size.width - 2 * m) / now.songMs
                        hold = grabAt(touched, m + now.fromMs * px, m + now.toMs * px, 24.dp.toPx()); moved = 0f
                        first = if (hold == Grab.Jump) now.movedTo(((touched - m) / px).toLong() - now.forMs / 2) else now
                        last = first; tell(first, false)
                    }, onDragEnd = { tell(last, true) }, onDragCancel = { tell(last, true) }
                ) { change, by ->
                    change.consume(); moved += by
                    val ms = (moved / (size.width - 2 * margin.toPx()) * now.songMs).toLong()
                    last = when (hold) { Grab.Start -> first.startingAt(first.fromMs + ms); Grab.End -> first.endingAt(first.toMs + ms); else -> first.movedTo(first.fromMs + ms) }
                    tell(last, false)
                }
            }
    ) {
        val m = margin.toPx(); val px = (size.width - 2 * m) / part.songMs; val left = m + part.fromMs * px; val right = m + part.toMs * px; val pad = 12.dp.toPx()
        val a = -m / px.toDouble(); val b = part.songMs + m / px.toDouble()
        bars(shape, a, b, part.songMs, pad, c.ink.copy(alpha = OrbitAlpha.off))
        clipRect(left, 0f, right.coerceAtLeast(left), size.height) { bars(shape, a, b, part.songMs, pad, c.ink) }
        frame(left, right, 8.dp.toPx(), 2.dp.toPx(), c.ink, c.bg)
    }
}
