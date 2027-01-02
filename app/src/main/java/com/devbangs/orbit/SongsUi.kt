package com.devbangs.orbit

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Plays one song at a time while someone looks for the right one. Stops for a call, and when Orbit is left. */
internal class SongListener(context: Context) {
    private val player = ExoPlayer.Builder(context.applicationContext)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
        .setHandleAudioBecomingNoisy(true).build()
    var song by mutableStateOf<Song?>(null)
        private set
    var playing by mutableStateOf(false)
        private set

    init {
        player.addListener(object : Player.Listener {
            // What the button shows is what a tap undoes, also in the moment before a song can be heard.
            override fun onEvents(p: Player, events: Player.Events) { playing = p.playWhenReady && p.playbackState != Player.STATE_ENDED }
            override fun onPlayerError(error: PlaybackException) { Notice.show("Orbit can't play that file. Try another one."); song = null }
            override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) { player.pause(); player.seekTo(0) } }
        })
    }

    val atMs: Long get() = player.currentPosition.coerceAtLeast(0L)
    fun toggle(next: Song) {
        if (next.id != song?.id) { song = next; player.setMediaItem(MediaItem.fromUri(next.uri)); player.prepare(); player.play() }
        else if (player.playWhenReady) player.pause() else player.play()
    }
    fun seek(ms: Long) = player.seekTo(ms)
    fun pause() = player.pause()
    fun release() = player.release()
}

/** Everything between Add a sound and a song on the video: being asked, looking, listening. */
@Composable
internal fun SongsScreen(busy: Boolean, onUse: (Uri, String) -> Unit, onFile: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(Songs.allowed(context)) }
    var refused by rememberSaveable { mutableStateOf(false) }
    var look by remember { mutableIntStateOf(0) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { yes -> allowed = yes; refused = !yes }
    // It can be changed in the phone's settings, and songs can arrive, while Orbit is in the background.
    LifecycleResumeEffect(Unit) { allowed = Songs.allowed(context); look++; onPauseOrDispose { } }
    val all by produceState<List<Song>?>(null, allowed, look) { if (allowed) value = Songs.load(context) }
    val listener = remember { SongListener(context) }
    DisposableEffect(listener) {
        val lifecycle = (context as? ComponentActivity)?.lifecycle
        val away = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) listener.pause() }
        lifecycle?.addObserver(away)
        onDispose { lifecycle?.removeObserver(away); listener.release() }
    }
    var at by remember { mutableLongStateOf(0L) }
    LaunchedEffect(listener.song, listener.playing) { while (true) { at = listener.atMs; if (!listener.playing) break; delay(200) } }
    var words by rememberSaveable { mutableStateOf("") }
    var shelf by rememberSaveable { mutableStateOf(SongShelf.All) }
    // Taken even while it is busy, or it would leave the screen underneath.
    BackHandler { if (!busy) onClose() }
    // After two refusals Android stops asking, and only its own settings can change that.
    val stuck = refused && (context as? ComponentActivity)?.let { !ActivityCompat.shouldShowRequestPermissionRationale(it, Songs.permission) } == true
    SongsPage(
        allowed, stuck, all, words, shelf, listener.song, listener.playing, { at }, busy, { words = it }, { shelf = it },
        onAllow = {
            if (stuck) runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) }
            else ask.launch(Songs.permission)
        },
        onListen = listener::toggle, onSeek = { listener.seek(it); at = it }, onUse = { s -> listener.pause(); onUse(s.uri, s.title) }, onFile = { listener.pause(); onFile() }, onClose = onClose
    )
}

@Composable
internal fun SongsPage(
    allowed: Boolean, stuck: Boolean, all: List<Song>?, words: String, shelf: SongShelf, song: Song?, playing: Boolean, at: () -> Long, busy: Boolean,
    onWords: (String) -> Unit, onShelf: (SongShelf) -> Unit, onAllow: () -> Unit, onListen: (Song) -> Unit, onSeek: (Long) -> Unit, onUse: (Song) -> Unit, onFile: () -> Unit, onClose: () -> Unit
) {
    val c = OrbitTheme.colors
    val focus = LocalFocusManager.current
    Column(Modifier.fillMaxSize().background(c.bg).keepsTouches { focus.clearFocus() }.statusBarsPadding().navigationBarsPadding().imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        OrbitTopBar("Add a sound", { if (!busy) onClose() })
        when {
            !allowed -> Middle(Modifier.weight(1f)) {
                EmptyState(
                    "Your music, right here",
                    "Orbit can list the songs on this phone, so you can search and listen without leaving your video. The list stays on your phone." +
                        // Before Android 13 there is no question for music alone, so the one people get sounds like more.
                        if (Build.VERSION.SDK_INT < 33) " Your phone will ask about all your files. Orbit only looks at sound." else "",
                    if (stuck) "Open phone settings" else "Show my music", onAllow, "Pick one file instead", onFile, icon = Ph.MusicNotesBold
                )
            }
            all == null -> SkeletonList("Looking for your songs", modifier = Modifier.weight(1f))
            all.isEmpty() -> Middle(Modifier.weight(1f)) {
                EmptyState("No songs on this phone", "Orbit lists sound files saved on the phone. Songs kept inside a music app can't be used here.", "Pick a file", onFile, icon = Ph.MusicNotesBold)
            }
            else -> {
                val shown = remember(all, shelf, words) { Songs.pick(all, shelf, words) }
                OrbitField(words, onWords, "Search songs and artists", Modifier.column().padding(horizontal = OrbitSpace.gutter), Ph.MagnifyingGlassBold, trailing = if (words.isEmpty()) null else ({ OrbitIconButton(Ph.XBold, "Clear the search", glyph = OrbitIcon.small) { onWords("") } }))
                Row(Modifier.column().horizontalScroll(rememberScrollState()).padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.sm), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
                    // Older phones don't tell a recording from a song, so there the shelf would always be empty.
                    SongShelf.entries.filter { s -> s != SongShelf.Recordings || all.any { it.recording } }.forEach { s -> OrbitChip(s.label, s == shelf) { onShelf(s) } }
                }
                val list = rememberLazyListState()
                // To the top for another search, but not for coming back to the same one.
                var showing by rememberSaveable { mutableStateOf("$shelf $words") }
                LaunchedEffect(shelf, words) { if (showing != "$shelf $words") { showing = "$shelf $words"; list.scrollToItem(0) } }
                LazyColumn(Modifier.weight(1f).column(), list, contentPadding = PaddingValues(bottom = OrbitSpace.md)) {
                    if (shown.isEmpty()) item(key = "none") {
                        if (words.isBlank()) EmptyState(if (shelf == SongShelf.Recordings) "No recordings" else "Nothing here", if (shelf == SongShelf.Recordings) "Voice memos and sounds you made show up here." else "Look under Recordings, or pick a file.")
                        else EmptyState("Nothing called \u201C${words.trim()}\u201D", "Try fewer letters, or another word.")
                    }
                    itemsIndexed(shown, key = { _, s -> s.id }) { i, s ->
                        if (shelf == SongShelf.Artists && s.artist != shown.getOrNull(i - 1)?.artist) {
                            Text(s.artist.ifEmpty { "Unknown artist" }, color = c.muted, style = OrbitText.label, modifier = Modifier.padding(start = OrbitSpace.gutter, end = OrbitSpace.gutter, top = OrbitSpace.md, bottom = OrbitSpace.xxs))
                        }
                        SongRow(s, s.id == song?.id, playing) { focus.clearFocus(); onListen(s) }
                    }
                    item(key = "file") { FileRow(onFile) }
                }
                if (song != null) NowListening(song, playing, at, busy, { onListen(song) }, onSeek) { onUse(song) }
            }
        }
    }
}

/** In the middle of what is left, and it scrolls where that is too low, as on a phone turned sideways. */
@Composable
private fun Middle(modifier: Modifier, content: @Composable () -> Unit) = BoxWithConstraints(modifier) {
    Box(Modifier.verticalScroll(rememberScrollState()).heightIn(min = maxHeight), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun SongRow(song: Song, chosen: Boolean, playing: Boolean, onListen: () -> Unit) {
    val c = OrbitTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).background(if (chosen) c.ink.copy(alpha = OrbitAlpha.wash) else c.bg)
            .noRippleClickable(role = Role.Button, onClickLabel = if (chosen && playing) "Pause" else "Listen", onClick = onListen).padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.xs),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)
    ) {
        Cover(song) { if (chosen) Listening(playing) }
        Column(Modifier.weight(1f)) {
            Text(song.title, color = c.ink, style = OrbitText.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song.artist.ifEmpty { if (song.recording) "Recording" else "Unknown artist" }, color = c.muted, style = OrbitText.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(formatScrubTime(song.lengthMs), color = c.muted, style = OrbitText.label.merge(OrbitType.tabular))
    }
}

@Composable
private fun FileRow(onFile: () -> Unit) {
    val c = OrbitTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).noRippleClickable(role = Role.Button, onClick = onFile).padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.xs),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)
    ) {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(OrbitRadius.compact)).background(c.ink.copy(alpha = OrbitAlpha.fill)), contentAlignment = Alignment.Center) { Icon(Ph.UploadSimpleBold, null, tint = c.ink, modifier = Modifier.size(OrbitIcon.button)) }
        Column {
            Text("Pick a file instead", color = c.ink, style = OrbitText.name)
            Text("From anywhere on your phone", color = c.muted, style = OrbitText.body)
        }
    }
}

@Composable
private fun Cover(song: Song, over: @Composable () -> Unit) {
    val c = OrbitTheme.colors
    val context = LocalContext.current
    val px = with(LocalDensity.current) { 48.dp.roundToPx() }
    val art by produceState<android.graphics.Bitmap?>(null, song.albumId) { value = Songs.cover(context, song, px) }
    Box(Modifier.size(48.dp).clip(RoundedCornerShape(OrbitRadius.compact)).background(c.ink.copy(alpha = OrbitAlpha.fill)), contentAlignment = Alignment.Center) {
        art?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            ?: Icon(if (song.recording) Ph.MicrophoneBold else Ph.MusicNotesBold, null, tint = c.muted, modifier = Modifier.size(OrbitIcon.button))
        over()
    }
}

/** Three bars that move while it plays. Something is happening right now, so they are Signal. */
@Composable
private fun Listening(playing: Boolean) {
    val still = rememberReducedMotion() || !playing
    val t = if (still) null else rememberInfiniteTransition(label = "listening").animateFloat(0f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart), label = "bars")
    Canvas(Modifier.fillMaxSize().background(OrbitVoid.copy(alpha = OrbitAlpha.control))) {
        val w = 4.dp.toPx(); val gap = 3.dp.toPx(); val left = (size.width - 3 * w - 2 * gap) / 2
        repeat(3) { i ->
            val u = t?.value?.let { 0.35f + 0.65f * kotlin.math.abs(kotlin.math.sin((it * (i + 1) + i * 0.3f) * Math.PI)).toFloat() } ?: floatArrayOf(0.5f, 0.9f, 0.65f)[i]
            val h = size.height * 0.42f * u
            drawRoundRect(OrbitSignal, Offset(left + i * (w + gap), size.height * 0.71f - h), Size(w, h), CornerRadius(w / 2))
        }
    }
}

@Composable
private fun NowListening(song: Song, playing: Boolean, at: () -> Long, busy: Boolean, onToggle: () -> Unit, onSeek: (Long) -> Unit, onUse: () -> Unit) {
    val c = OrbitTheme.colors
    Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
    Column(Modifier.column().padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.xs)) {
        var held by remember(song.id) { mutableStateOf<Long?>(null) }
        // Only this part is drawn again as the song moves on, not the whole list.
        val now = held ?: at()
        SongLine(now, song.lengthMs, held != null, { held = it }) { held?.let(onSeek); held = null }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)) {
            OrbitIconButton(if (playing) Ph.PauseFill else Ph.PlayFill, if (playing) "Pause" else "Play", style = DiscStyle.Quiet, enabled = !busy, onClick = onToggle)
            Column(Modifier.weight(1f)) {
                Text(song.title, color = c.ink, style = OrbitText.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${formatScrubTime(now)} of ${formatScrubTime(song.lengthMs)}", color = c.muted, style = OrbitText.label.merge(OrbitType.tabular))
            }
            OrbitButton("Use it", Modifier.width(IntrinsicSize.Max), ButtonRole.Signal, busy = busy, onClick = onUse)
        }
    }
}

/** The same thin line as under a video. It thickens while a finger is on it, and the song jumps once it lifts. */
@Composable
private fun SongLine(at: Long, lengthMs: Long, held: Boolean, onHold: (Long) -> Unit, onDone: () -> Unit) {
    val c = OrbitTheme.colors
    val hold by rememberUpdatedState(onHold); val done by rememberUpdatedState(onDone)
    val thick by animateDpAsState(if (held) 8.dp else 3.dp, tween(OrbitMotion.COMPONENT_MS), label = "songLine")
    Canvas(
        Modifier.fillMaxWidth().height(OrbitSpace.xxl).semantics {
            contentDescription = "Where in the song"
            progressBarRangeInfo = ProgressBarRangeInfo(at.toFloat(), 0f..lengthMs.toFloat())
            setProgress { onHold(it.toLong().coerceIn(0L, lengthMs)); onDone(); true }
        }
            .pointerInput(lengthMs) { detectTapGestures { hold((lengthMs * (it.x / size.width).coerceIn(0f, 1f)).toLong()); done() } }
            .pointerInput(lengthMs) { detectHorizontalDragGestures(onDragEnd = { done() }, onDragCancel = { done() }) { change, _ -> hold((lengthMs * (change.position.x / size.width).coerceIn(0f, 1f)).toLong()) } }
    ) {
        val h = thick.toPx(); val y = (size.height - h) / 2; val x = size.width * (at.toFloat() / lengthMs).coerceIn(0f, 1f)
        drawRoundRect(c.ink.copy(alpha = OrbitAlpha.edge), Offset(0f, y), Size(size.width, h), CornerRadius(h / 2))
        drawRoundRect(OrbitSignal, Offset(0f, y), Size(x.coerceAtLeast(h), h), CornerRadius(h / 2))
    }
}

// Choosing the part

/** Which part of the sound goes with the video. The video plays along, so the choice is made by watching and listening. */
@Composable
internal fun PartScreen(sound: AddedSound, needMs: Long, playing: Boolean, playedMs: () -> Long, preview: @Composable (Modifier) -> Unit, onFrom: (Long) -> Unit, onPlay: () -> Unit, onUse: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val shape by produceState<SoundShape?>(null, sound.file) { SoundShape.read(AddedSounds.file(context, sound)) { value = it } }
    BackHandler(onBack = onBack)
    PartPage(sound, needMs, shape, playing, playedMs, preview, onFrom, onPlay, onUse, onBack)
}

@Composable
internal fun PartPage(sound: AddedSound, needMs: Long, shape: SoundShape?, playing: Boolean, playedMs: () -> Long, preview: @Composable (Modifier) -> Unit, onFrom: (Long) -> Unit, onPlay: () -> Unit, onUse: () -> Unit, onBack: () -> Unit) {
    val c = OrbitTheme.colors
    val spare = (sound.lengthMs - needMs).coerceAtLeast(0L)
    // Moves with the finger. The sound follows once the finger lifts, or it would stutter all the way.
    var from by remember(sound.file, sound.fromMs) { mutableLongStateOf(sound.fromMs.coerceIn(0L, spare)) }
    val move = { ms: Long -> from = ms.coerceIn(0L, spare) }
    val watch: @Composable (Modifier) -> Unit = { m ->
        Box(m.padding(horizontal = OrbitSpace.md, vertical = OrbitSpace.xs), contentAlignment = Alignment.Center) {
            Box(Modifier.clip(RoundedCornerShape(OrbitRadius.sheet)).noRippleClickable(role = Role.Button, onClickLabel = if (playing) "Pause" else "Play", onClick = onPlay), contentAlignment = Alignment.Center) {
                preview(Modifier)
                if (!playing) Box(Modifier.size(64.dp).clip(CircleShape).background(OrbitVoid.copy(alpha = OrbitAlpha.control)), contentAlignment = Alignment.Center) { Icon(Ph.PlayFill, "Play", tint = OrbitBone, modifier = Modifier.size(OrbitIcon.feed)) }
            }
        }
    }
    val choose: @Composable (Modifier) -> Unit = { m ->
        Column(m.padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = OrbitSpace.sm)) {
                    Text(sound.name, color = c.ink, style = OrbitText.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${formatScrubTime(from)} to ${formatScrubTime(from + needMs)}", color = c.muted, style = OrbitText.label.merge(OrbitType.tabular))
                }
                OrbitButton("Strongest part", size = ButtonSize.Small, enabled = shape?.done == true) { shape?.let { move(SoundShape.strongest(it.levels, sound.lengthMs, needMs)); onFrom(from) } }
            }
            Spacer(Modifier.height(OrbitSpace.sm))
            CloseUp(sound.lengthMs, from, needMs, shape, if (playing && from == sound.fromMs) playedMs else null, move) { onFrom(from) }
            Spacer(Modifier.height(OrbitSpace.xs))
            WholeSong(sound.lengthMs, from, needMs, shape, move) { onFrom(from) }
            Text("Drag the frame across the song.", color = c.muted, style = OrbitText.meta, modifier = Modifier.padding(top = OrbitSpace.xs))
        }
    }
    Column(Modifier.fillMaxSize().background(c.bg).statusBarsPadding().navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        OrbitTopBar("Choose the part", onBack) { OrbitButton("Use it", Modifier.padding(end = OrbitSpace.xs).width(IntrinsicSize.Max), ButtonRole.Signal, onClick = onUse) }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            // On a phone turned sideways the video and the song stand beside each other, or the video would be a thumbnail.
            if (maxWidth > maxHeight) Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                watch(Modifier.weight(1f).fillMaxHeight())
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) { choose(Modifier.column()) }
            } else Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                watch(Modifier.weight(1f).fillMaxWidth())
                choose(Modifier.column())
            }
        }
    }
}

/** The bars of a sound between two times. A part that hasn't been read yet is a line of dots. */
internal fun DrawScope.bars(shape: SoundShape?, a: Double, b: Double, end: Long, pad: Float, colour: androidx.compose.ui.graphics.Color) {
    val pitch = 4.dp.toPx(); val w = 2.4.dp.toPx(); val n = (size.width / pitch).toInt(); val room = size.height - 2 * pad
    for (i in 0 until n) {
        val x = a + (b - a) * i / n; val y = a + (b - a) * (i + 1) / n
        if (y <= 0 || x >= end) continue
        val h = max(w, room * (shape?.peak(x, y) ?: 0f))
        drawRoundRect(colour, Offset(i * pitch, pad + (room - h) / 2), Size(w, h), CornerRadius(w / 2))
    }
}
private fun max(a: Float, b: Float) = if (a > b) a else b

/** The part itself, large. The frame stands still and the song moves under it. */
@Composable
private fun CloseUp(lengthMs: Long, from: Long, needMs: Long, shape: SoundShape?, playedMs: (() -> Long)?, onMove: (Long) -> Unit, onDone: () -> Unit) {
    val c = OrbitTheme.colors
    val at by rememberUpdatedState(from); val moved by rememberUpdatedState(onMove); val done by rememberUpdatedState(onDone)
    val edge = 0.12
    Canvas(
        Modifier.fillMaxWidth().height(84.dp).semantics {
            contentDescription = "Where the part starts"
            progressBarRangeInfo = ProgressBarRangeInfo(from.toFloat(), 0f..(lengthMs - needMs).coerceAtLeast(1L).toFloat())
            setProgress { onMove(it.toLong()); onDone(); true }
        }.pointerInput(lengthMs, needMs) {
            val perPixel = needMs / (size.width * (1 - 2 * edge))
            var start = 0.0
            detectHorizontalDragGestures(onDragStart = { start = at.toDouble() }, onDragEnd = { done() }, onDragCancel = { done() }) { _, by -> start -= by * perPixel; moved(start.toLong()) }
        }
    ) {
        val l = (size.width * edge).toFloat(); val r = size.width - l; val per = needMs / (r - l).toDouble()
        val a = from - l * per; val b = from + needMs + l * per
        bars(shape, a, b, lengthMs, 12.dp.toPx(), c.ink.copy(alpha = OrbitAlpha.off))
        clipRect(l, 0f, r, size.height) { drawRect(c.bg); bars(shape, a, b, lengthMs, 12.dp.toPx(), c.ink) }
        val line = 3.dp.toPx()
        drawRoundRect(c.ink, Offset(l, line / 2), Size(r - l, size.height - line), CornerRadius(OrbitRadius.input.toPx()), Stroke(line))
        if (playedMs != null) drawRect(OrbitSignal, Offset(l + (r - l) * (playedMs().toFloat() / needMs).coerceIn(0f, 1f) - 1.dp.toPx(), 4.dp.toPx()), Size(2.dp.toPx(), size.height - 8.dp.toPx()))
    }
}

/** The whole song, small, with the part in it. A tap goes there, a drag carries it along. */
@Composable
private fun WholeSong(lengthMs: Long, from: Long, needMs: Long, shape: SoundShape?, onMove: (Long) -> Unit, onDone: () -> Unit) {
    val c = OrbitTheme.colors
    val at by rememberUpdatedState(from); val moved by rememberUpdatedState(onMove); val done by rememberUpdatedState(onDone)
    Canvas(
        Modifier.fillMaxWidth().height(OrbitSpace.touch)
            .pointerInput(lengthMs, needMs) { detectTapGestures { moved((lengthMs * it.x / size.width - needMs / 2.0).toLong()); done() } }
            .pointerInput(lengthMs, needMs) {
                var start = 0.0
                detectHorizontalDragGestures(onDragStart = { p ->
                    val t = lengthMs * p.x.toDouble() / size.width
                    start = if (t in at.toDouble()..(at + needMs).toDouble()) at.toDouble() else t - needMs / 2.0
                    moved(start.toLong())
                }, onDragEnd = { done() }, onDragCancel = { done() }) { _, by -> start += by.toDouble() / size.width * lengthMs; moved(start.toLong()) }
            }
    ) {
        // A few seconds of a long song would be too narrow to see, let alone to hold.
        val least = 14.dp.toPx(); val w = max(least, size.width * needMs / lengthMs); val l = ((size.width - w) * (from.toFloat() / (lengthMs - needMs).coerceAtLeast(1L))).coerceIn(0f, size.width - w)
        bars(shape, 0.0, lengthMs.toDouble(), lengthMs, 10.dp.toPx(), c.ink.copy(alpha = OrbitAlpha.off))
        clipRect(l, 0f, l + w, size.height) { bars(shape, 0.0, lengthMs.toDouble(), lengthMs, 10.dp.toPx(), c.ink) }
        val line = 2.dp.toPx()
        drawRoundRect(c.ink, Offset(l + line / 2, 3.dp.toPx()), Size(w - line, size.height - 6.dp.toPx()), CornerRadius(OrbitRadius.compact.toPx()), Stroke(line))
    }
}
