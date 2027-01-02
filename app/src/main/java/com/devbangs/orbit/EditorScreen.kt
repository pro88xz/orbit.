package com.devbangs.orbit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.view.TextureView
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.withFrameMillis
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.annotation.OptIn
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import java.util.UUID
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Faint = OrbitBone.copy(alpha = OrbitAlpha.muted)
private val Line = OrbitBone.copy(alpha = OrbitAlpha.line)

/** Plays from [ms], also after the video was put away with stop() or its decoder gave up. */
internal fun ExoPlayer.playFrom(ms: Long) { if (playbackState == Player.STATE_IDLE) prepare(); seekTo(ms); play() }

/** Stops a video that plays, and plays one that doesn't. */
internal fun ExoPlayer.playOrPause() { if (playWhenReady && playbackState != Player.STATE_IDLE) pause() else playFrom(currentPosition) }

/**
 * Phones have few decoders and take them away, for another app or while a video changes its place on the screen. The
 * video would stay black from then on, so it is started again. A file that really can't be played is given up on.
 */
private class DecoderCare(private val player: ExoPlayer) : Player.Listener {
    private var tries = 0; private var last = 0L
    override fun onPlayerError(error: PlaybackException) {
        if (error.errorCode !in PlaybackException.ERROR_CODE_DECODER_INIT_FAILED..PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED) return
        val now = android.os.SystemClock.uptimeMillis()
        if (now - last > 5_000) tries = 0
        last = now
        if (tries++ < 3) player.prepare()
    }
}

/**
 * Keeps an added sound with the picture while someone watches. A jump takes a moment to be heard, and how long differs from
 * phone to phone. That is learned from the first jumps and allowed for in the ones after, so the two are soon together.
 */
internal class SoundFollow {
    private var ahead = 0L; private var lessons = 0; private var quietUntil = 0L; private var playing = false

    fun paused() { playing = false }

    /** Where to jump to when the sound should be at [want] and is at [at], or null when it is fine as it is. */
    fun jump(want: Long, at: Long, clock: Long): Long? {
        val off = at - want
        if (playing) {
            // Jumping again before the last one is heard would only stutter.
            if (clock < quietUntil) return null
            val learns = abs(off) in 26..400 && lessons < 3
            if (learns) { lessons++; ahead = (ahead - off).coerceIn(-100L, 500L) } else if (abs(off) <= 160) return null
        }
        playing = true; quietUntil = clock + 900
        return want + ahead
    }
}

/** Plays the part of a video that is kept, over and over unless [loop] is off. Stops when the app is left. */
@OptIn(UnstableApi::class)
@Composable
internal fun rememberEditPlayer(uri: Uri, edit: VideoEdit, silent: Boolean, loop: Boolean = true): ExoPlayer {
    val context = LocalContext.current
    val now by rememberUpdatedState(edit)
    val player = remember(uri) {
        val builder = ExoPlayer.Builder(context.applicationContext)
        // A video that is already posted may only open with its maker's sign-in.
        if (uri.scheme == "https") builder.setMediaSourceFactory(DefaultMediaSourceFactory(heroSourceFactory(context.applicationContext)))
        builder.build().apply {
            setMediaItem(MediaItem.fromUri(uri))
            repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            volume = 0f
            playWhenReady = true
            addListener(DecoderCare(this))
            prepare()
        }
    }
    val track = edit.heard
    val added = remember(track?.file) {
        track?.let { sound ->
            ExoPlayer.Builder(context.applicationContext).build().apply {
                setMediaItem(MediaItem.fromUri(Uri.fromFile(AddedSounds.file(context, sound))))
                volume = 0f
                prepare()
            }
        }
    }
    DisposableEffect(added) { onDispose { added?.release() } }
    LaunchedEffect(added, track?.volume, silent) { added?.volume = if (silent) 0f else track?.volume ?: 0f }
    DisposableEffect(player, added) {
        val lifecycle = (context as? ComponentActivity)?.lifecycle
        var wasPlaying = true
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) { wasPlaying = player.playWhenReady; player.pause(); added?.pause() }
            else if (event == Lifecycle.Event.ON_START && wasPlaying) player.play()
        }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer) }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    LaunchedEffect(player, edit.voiceVolume, silent) { player.volume = if (silent) 0f else edit.voiceVolume }
    // A sound nobody hears would still hold every change of speed back until it has played out.
    val mute = edit.bend != null && (silent || edit.voiceVolume <= 0f)
    LaunchedEffect(player, mute) { player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_AUDIO, mute).build() }
    // The added sound follows the video: it starts, stops and jumps with it.
    LaunchedEffect(player, added) {
        val sound = added ?: return@LaunchedEffect
        val follow = SoundFollow(); var jumped = true; var last: Bend? = null
        val jumps = object : Player.Listener { override fun onPositionDiscontinuity(from: Player.PositionInfo, to: Player.PositionInfo, reason: Int) { jumped = true } }
        player.addListener(jumps)
        try {
            while (true) {
                val edited = now; val bend = edited.bend
                if (bend != last) { last = bend; jumped = true; follow.paused(); if (bend == null) player.setPlaybackSpeed(1f) }
                if (bend == null) {
                    val want = if (player.isPlaying) edited.track?.at(player.currentPosition, edited.startMs) else null
                    if (want == null) { sound.pause(); follow.paused() }
                    else follow.jump(want, sound.currentPosition, android.os.SystemClock.uptimeMillis())?.let { sound.seekTo(it.coerceAtLeast(0L)); sound.play() }
                } else if (!player.isPlaying) { sound.pause(); jumped = true }
                else {
                    val source = player.currentPosition - edited.startMs
                    if (jumped) { jumped = false; sound.seekTo((bend.songFromMs + bend.shownAt(source)).coerceAtLeast(0L)); sound.play() }
                    else if (sound.isPlaying) {
                        val ahead = source - bend.sourceAt(sound.currentPosition - bend.songFromMs)
                        if (BendFollow.lost(ahead)) jumped = true
                        else BendFollow.speed(bend, source, ahead).let { if (abs(it - player.playbackParameters.speed) > 0.012f) player.setPlaybackSpeed(it) }
                    }
                }
                delay(50)
            }
        } finally { player.removeListener(jumps) }
    }
    LaunchedEffect(player) {
        while (true) {
            val at = player.currentPosition
            val over = now.endMs > 0 && at >= now.endMs
            if (player.isPlaying && over && !loop) player.pause()
            else if (player.isPlaying && (over || at < now.startMs - 250)) player.seekTo(now.startMs)
            delay(40)
        }
    }
    return player
}

/** The video as it will be posted: its look and its words, on the player's own frames. */
@Composable
internal fun EditPreview(player: ExoPlayer, edit: VideoEdit, aspect: Float, modifier: Modifier = Modifier, hidden: String? = null, asks: Boolean = false) {
    Box(modifier.aspectRatio(aspect.coerceIn(0.3f, 3f))) {
        AndroidView(
            factory = { TextureView(it).also { view -> view.isOpaque = false; player.setVideoTextureView(view) } },
            update = { view ->
                val tint = edit.tint
                view.setLayerPaint(if (tint === Tint.NONE) null else Paint().apply { colorFilter = ColorMatrixColorFilter(tint.forScreen()) })
            },
            onRelease = { player.clearVideoTextureView(it) },
            modifier = Modifier.fillMaxSize()
        )
        val timed = edit.texts.any { it.timed }
        val at = remember { mutableLongStateOf(0L) }
        // Every frame, so words fade as smoothly here as in the finished video. Only when some of them come and go.
        if (timed) LaunchedEffect(player) { while (true) withFrameMillis { at.longValue = player.currentPosition } }
        Words(edit.texts.filter { it.id != hidden && (asks || it.text.isNotBlank()) }, Modifier.fillMaxSize(), asks) { if (timed) at.longValue else null }
    }
}

@Composable
internal fun Words(items: List<TextItem>, modifier: Modifier = Modifier, asks: Boolean = false, at: () -> Long? = { null }) {
    if (items.isEmpty()) return
    Canvas(modifier.semantics { contentDescription = items.joinToString { it.shown } }) {
        drawIntoCanvas { TextPainter.draw(it.nativeCanvas, size.width, size.height, items, at(), asks) }
    }
}

/**
 * A few small stills, spread over the video. Quick ones come from the nearest full frame, and some videos have very few
 * of those. [exactly] takes longer and shows what is really there.
 */
internal suspend fun stills(context: Context, uri: Uri, count: Int, height: Int, exactly: Boolean): List<Bitmap> = withContext(Dispatchers.IO) {
    val r = MediaMetadataRetriever()
    try {
        r.setDataSource(context, uri)
        val which = if (exactly) MediaMetadataRetriever.OPTION_CLOSEST else MediaMetadataRetriever.OPTION_CLOSEST_SYNC
        val length = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        (0 until count).mapNotNull { i ->
            ensureActive()
            val at = length * 1000 * (2 * i + 1) / (2 * count)
            runCatching {
                if (Build.VERSION.SDK_INT >= 27) r.getScaledFrameAtTime(at, which, height, height)
                else r.getFrameAtTime(at, which)
                    ?.let { Bitmap.createScaledBitmap(it, (height * it.width / it.height).coerceAtLeast(1), height, true) }
            }.getOrNull()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        emptyList()
    } finally {
        runCatching { r.release() }
    }
}

/** A second text starts a little lower, so it never hides the first. */
private fun newText(edit: VideoEdit) = TextItem(UUID.randomUUID().toString(), "", y = (0.3f + 0.12f * (edit.texts.size % 4)))

internal enum class EditTool(val label: String) { Looks("Looks"), Text("Text"), Templates("Templates"), Trim("Trim"), Sound("Sound"), Cover("Cover") }

@Composable
internal fun EditorScreen(uri: Uri, start: VideoEdit, onChange: (VideoEdit) -> Unit, onNext: () -> Unit, onClose: () -> Unit, still: Boolean = false, first: EditTool? = null, onPhotos: (() -> Unit)? = null) {
    val context = LocalContext.current
    var edit by remember { mutableStateOf(start) }
    var tool by remember { mutableStateOf(first?.takeIf { it != EditTool.Text }) }
    var writing by remember { mutableStateOf(if (first == EditTool.Text) newText(start) else null) }
    var leaving by remember { mutableStateOf(false) }
    var comparing by remember { mutableStateOf(false) }
    var playOnAfterwards by remember { mutableStateOf(false) }
    val facts by produceState<VideoFacts?>(null, uri) { value = withContext(Dispatchers.IO) { videoFacts(context, uri) } }
    val frames by produceState(emptyList<Bitmap>(), uri) {
        value = stills(context, uri, 8, 160, exactly = false)
        stills(context, uri, 8, 160, exactly = true).let { if (it.size >= value.size) value = it }
    }
    // While a part is being chosen, the video plays along with it. Nothing is changed until it is used.
    var songs by remember { mutableStateOf(false) }
    var part by remember { mutableStateOf<AddedSound?>(null) }
    val player = rememberEditPlayer(uri, part?.let { edit.copy(track = it) } ?: edit, silent = false)
    fun change(next: VideoEdit) { edit = next; onChange(next) }
    val scope = rememberCoroutineScope()
    var adding by remember { mutableStateOf(false) }
    // What was searched for is still there when someone listens to a part and comes back for another song.
    val kept = rememberSaveableStateHolder()
    fun closeSongs() { songs = false; part = null; kept.removeState("songs"); player.playFrom(edit.startMs) }
    fun useSound(from: Uri, title: String?) {
        if (adding) return
        adding = true
        scope.launch {
            when (val taken = AddedSounds.take(context.applicationContext, from, title)) {
                is AddedSounds.Taken.Refused -> Notice.show(taken.why)
                is AddedSounds.Taken.Ready -> {
                    // Under people talking it starts at half. With nothing to compete with, it starts at full.
                    val sound = taken.sound.copy(volume = edit.track?.volume ?: if (edit.voiceVolume > 0f) 0.5f else 1f)
                    // A sound no longer than the video has no part to choose.
                    if (sound.lengthMs - edit.keptMs(facts?.durationMs ?: 0L) > 500) { part = sound; player.playFrom(edit.startMs) }
                    else { change(edit.copy(track = sound)); closeSongs() }
                }
            }
            adding = false
        }
    }
    val pickSound = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { from -> if (from != null) useSound(from, null) }
    // The first time, Sync video says what it is going to do.
    var telling by remember { mutableStateOf(false) }
    var syncing by remember { mutableStateOf<SyncNews?>(null) }
    val syncJob = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }
    fun stopSync() { syncJob[0]?.cancel(); syncing = null; player.playFrom(edit.startMs) }
    fun sync() {
        // Watching takes a decoder, and phones have few.
        player.stop()
        syncing = SyncNews()
        syncJob[0] = scope.launch {
            val done = Syncing.run(context.applicationContext, uri, edit, facts?.durationMs ?: 0L) { syncing = it }
            when (done) { is Syncing.Done.Ready -> change(edit.copy(sync = done.synced)); is Syncing.Done.No -> Notice.show(done.why) }
            syncing = null
            player.playFrom(edit.startMs)
        }
    }
    var at by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(true) }
    LaunchedEffect(facts) {
        // Orbit takes ten minutes. A longer film starts out trimmed, where it can be seen and moved.
        val length = facts?.durationMs ?: 0L
        if (length > MakeRules.LONGEST_MS && edit.endMs == 0L) change(edit.copy(endMs = edit.startMs + MakeRules.LONGEST_MS))
    }
    LaunchedEffect(player) {
        while (true) { at = player.currentPosition; playing = player.playWhenReady; delay(50) }
    }
    BackHandler { when { telling -> telling = false; syncing != null -> stopSync(); writing != null -> writing = null; tool == EditTool.Cover -> { tool = null; player.seekTo(edit.startMs); player.play() }; tool != null -> tool = null; edit.blank -> onClose(); else -> leaving = true } }

    // The player draws in one place at a time, so the editor steps aside for the other two and comes back with the picture.
    if (part == null && !songs && syncing == null) EditorPage(
        edit, facts, frames, tool, at, playing, writing, adding, still,
        preview = { modifier -> EditPreview(player, if (comparing) edit.copy(look = Look.Original) else edit, facts?.aspect ?: (9f / 16f), modifier, hidden = writing?.id, asks = true) },
        onEdit = ::change,
        onTool = { next ->
            // Choosing a cover holds the video still at that moment. Leaving the panel lets it play again.
            if (next == EditTool.Cover) { player.pause(); player.seekTo(coverShown(edit, facts?.durationMs ?: 0L)) }
            else if (tool == EditTool.Cover) { player.seekTo(edit.startMs); player.play() }
            tool = next
        }, onWriting = { writing = it },
        onCompare = { comparing = it },
        onHold = { holding ->
            if (holding) { playOnAfterwards = player.playWhenReady; player.pause() } else if (playOnAfterwards) player.play()
        },
        onPlay = { player.playOrPause() },
        // The song list has no place for the video, and a decoder with nowhere to draw fails on some phones.
        onAddSound = { player.stop(); songs = true },
        onChoosePart = { part = edit.track; player.playFrom(edit.startMs) },
        onSync = {
            val prefs = context.getSharedPreferences("orbit", Context.MODE_PRIVATE)
            if (prefs.getBoolean("knows_sync", false)) sync() else { player.pause(); telling = true }
        },
        onSeek = { player.pause(); player.seekTo(it) },
        onSeekDone = { player.seekTo(edit.startMs); player.play() },
        onNext = onNext, onClose = { if (edit.blank) onClose() else leaving = true }, onPhotos = onPhotos
    )
    syncing?.let { SyncWork(it, frames, ::stopSync) }
    if (telling) SyncTell(onSync = { context.getSharedPreferences("orbit", Context.MODE_PRIVATE).edit().putBoolean("knows_sync", true).apply(); telling = false; sync() }, onClose = { telling = false; player.play() })
    part?.let { sound ->
        val length = facts?.durationMs ?: 0L
        PartScreen(
            sound, edit.keptMs(length), playing, { at - edit.startMs },
            { modifier -> EditPreview(player, edit, facts?.aspect ?: (9f / 16f), modifier) },
            onFrom = { part = sound.copy(fromMs = it); player.playFrom(edit.startMs) },
            onPlay = { player.playOrPause() },
            onUse = { change(edit.copy(track = part)); closeSongs() },
            // Back to the list if that is where it came from.
            onBack = { part = null; if (songs) player.stop() else player.playFrom(edit.startMs) }
        )
    } ?: run { if (songs) kept.SaveableStateProvider("songs") { SongsScreen(adding, { from, title -> useSound(from, title) }, { pickSound.launch("audio/*") }, ::closeSongs) } }
    if (leaving) AlertDialog(
        onDismissRequest = { leaving = false }, containerColor = OrbitVoid,
        title = { Text("Leave without these changes?", color = OrbitBone, fontSize = OrbitType.section, fontWeight = FontWeight.Bold) },
        text = { Text("What you changed here goes. The video itself stays.", color = Faint, fontSize = OrbitType.body) },
        confirmButton = { TextButton(onClick = { leaving = false; onClose() }) { Text("Leave", color = OrbitClay, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = { leaving = false }) { Text("Keep editing", color = OrbitBone, fontWeight = FontWeight.Bold) } }
    )
}

@Composable
internal fun EditorPage(
    edit: VideoEdit, facts: VideoFacts?, frames: List<Bitmap>, tool: EditTool?, at: Long, playing: Boolean, writing: TextItem?, adding: Boolean, still: Boolean,
    preview: @Composable (Modifier) -> Unit,
    onEdit: (VideoEdit) -> Unit, onTool: (EditTool?) -> Unit, onWriting: (TextItem?) -> Unit, onCompare: (Boolean) -> Unit, onHold: (Boolean) -> Unit,
    onPlay: () -> Unit, onAddSound: () -> Unit, onChoosePart: () -> Unit, onSync: () -> Unit, onSeek: (Long) -> Unit, onSeekDone: () -> Unit, onNext: () -> Unit, onClose: () -> Unit, onPhotos: (() -> Unit)? = null
) {
    val length = facts?.durationMs ?: 0L
    Box(Modifier.fillMaxSize().background(OrbitVoid)) {
        // While someone is typing, only the typing is there.
        val chrome = if (writing == null) 1f else 0f
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().height(56.dp).alpha(chrome).padding(start = OrbitSpace.xxs, end = OrbitSpace.md), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(OrbitSpace.touch).noRippleClickable(role = Role.Button, onClick = onClose), contentAlignment = Alignment.Center) {
                    Icon(Ph.ArrowLeftBold, "Back", tint = OrbitBone, modifier = Modifier.size(24.dp))
                }
                Spacer(Modifier.weight(1f))
                if (length > 0) Text(formatScrubTime(edit.postMs(length)), color = Faint, fontSize = OrbitType.label, fontWeight = FontWeight.SemiBold, style = OrbitType.tabular)
                Spacer(Modifier.width(OrbitSpace.md))
                OrbitButton("Next", Modifier.width(IntrinsicSize.Max), ButtonRole.Solid, enabled = facts != null, onClick = onNext)
            }
            val stage: @Composable (Modifier) -> Unit = { m ->
                Box(m.padding(horizontal = OrbitSpace.md, vertical = OrbitSpace.xs), contentAlignment = Alignment.Center) {
                    // A cover is chosen on a still picture, with nothing on top of it.
                    Stage(edit, facts?.aspect ?: (9f / 16f), at, playing || tool == EditTool.Cover, writing != null, preview, onEdit, onWriting, onCompare, onHold, onPlay)
                }
            }
            val panel: @Composable (Modifier) -> Unit = { m ->
                Box(m.alpha(chrome)) {
                    when (tool) {
                        EditTool.Looks -> LooksPanel(edit, frames.getOrNull(frames.size / 2), onEdit)
                        EditTool.Trim -> if (length > 0) TrimPanel(edit, length, frames, at, onEdit, onSeek, onSeekDone)
                        EditTool.Templates -> if (length > 0) TemplatesPanel(edit, length, frames.getOrNull(frames.size / 2), facts?.aspect ?: (9f / 16f)) { onEdit(it); onSeekDone() }
                        EditTool.Cover -> if (length > 0) CoverPanel(edit, length, frames, facts?.aspect ?: (9f / 16f), onEdit, onSeek)
                        EditTool.Sound -> SoundPanel(edit, length, at, onEdit, onAddSound, onChoosePart, onSync.takeIf { onPhotos == null })
                        else -> Unit
                    }
                }
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                // On a phone turned sideways a panel under the video would push it off the screen.
                if (maxWidth > maxHeight * 1.4f) Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    stage(Modifier.weight(1f).fillMaxHeight())
                    if (tool != null) panel(Modifier.weight(1f).verticalScroll(rememberScrollState()))
                } else Column(Modifier.fillMaxSize()) { stage(Modifier.weight(1f).fillMaxWidth()); panel(Modifier) }
            }
            Row(Modifier.fillMaxWidth().alpha(chrome).padding(horizontal = OrbitSpace.xs, vertical = OrbitSpace.xs)) {
                if (onPhotos != null) Tool(Ph.ImagesBold, "Photos", false, onClick = onPhotos)
                Tool(Ph.CircleHalfBold, if (edit.look == Look.Original) "Looks" else edit.look.label, tool == EditTool.Looks) { onTool(if (tool == EditTool.Looks) null else EditTool.Looks) }
                Tool(Ph.TextTBold, "Text", false) {
                    onTool(null)
                    onWriting(newText(edit))
                }
                if (!still) Tool(Ph.StackBold, "Templates", tool == EditTool.Templates) { onTool(if (tool == EditTool.Templates) null else EditTool.Templates) }
                // How long photos show is set on each of them.
                if (onPhotos == null) Tool(Ph.ScissorsBold, "Trim", tool == EditTool.Trim) { onTool(if (tool == EditTool.Trim) null else EditTool.Trim) }
                val silent = edit.voiceVolume <= 0f && edit.track == null
                Tool(
                    when { edit.track != null -> Ph.MusicNotesBold; silent -> Ph.SpeakerSlashBold; else -> Ph.SpeakerHighBold }, if (silent) "Sound off" else "Sound",
                    tool == EditTool.Sound, tint = if (silent) OrbitClay else OrbitBone
                ) { onTool(if (tool == EditTool.Sound) null else EditTool.Sound) }
                // Words on a card look the same from start to end.
                if (!still) Tool(Ph.ImageBold, "Cover", tool == EditTool.Cover) { onTool(if (tool == EditTool.Cover) null else EditTool.Cover) }
            }
        }
        writing?.let { item ->
            WriteOver(
                item, isNew = edit.texts.none { it.id == item.id }, startMs = edit.startMs, endMs = edit.startMs + edit.keptMs(length), onItem = onWriting,
                onDone = {
                    val said = item.copy(text = item.text.trim())
                    onEdit(edit.copy(texts = if (said.shown.isEmpty()) edit.texts.filter { it.id != said.id } else if (edit.texts.any { it.id == said.id }) edit.texts.map { if (it.id == said.id) said else it } else edit.texts + said))
                    onWriting(null)
                },
                onDelete = { onEdit(edit.copy(texts = edit.texts.filter { it.id != item.id })); onWriting(null) }
            )
        }
    }
}

/** The video, and the fingers on it. One finger moves words, two size and turn them, a tap edits them or plays. */
@Composable
private fun Stage(
    edit: VideoEdit, aspect: Float, at: Long, playing: Boolean, writing: Boolean, preview: @Composable (Modifier) -> Unit,
    onEdit: (VideoEdit) -> Unit, onWriting: (TextItem?) -> Unit, onCompare: (Boolean) -> Unit, onHold: (Boolean) -> Unit, onPlay: () -> Unit
) {
    val now by rememberUpdatedState(edit)
    val moment by rememberUpdatedState(at)
    val haptic = LocalHapticFeedback.current
    var moving by remember { mutableStateOf<String?>(null) }
    Box(
        Modifier.aspectRatio(aspect.coerceIn(0.3f, 3f)).clip(RoundedCornerShape(OrbitRadius.sheet)).background(OrbitBone.copy(alpha = OrbitAlpha.wash))
            .pointerInput(Unit) {
                val slack = 14.dp.toPx()
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val w = size.width.toFloat(); val h = size.height.toFloat()
                    // The one on top is the one drawn last.
                    val hit = now.texts.lastOrNull { it.there(moment) > 0f && TextPainter.place(it, w, h).holds(down.position.x, down.position.y, slack) }
                    // Timed by the finger, not by the clock: a busy phone may get round to a quick tap late.
                    val began = down.uptimeMillis
                    var ended = began
                    var held = false
                    var moved = false
                    var travelled = Offset.Zero
                    var centred = false
                    while (true) {
                        val event = if (hit == null && !held && !moved) withTimeoutOrNull(280) { awaitPointerEvent() } else awaitPointerEvent()
                        if (event == null) { held = true; onCompare(true); continue }
                        ended = event.changes.maxOf { it.uptimeMillis }
                        if (event.changes.all { it.changedToUp() || !it.pressed }) break
                        travelled += event.calculatePan()
                        if (!moved && (travelled.getDistance() > slop || event.changes.count { it.pressed } > 1)) {
                            moved = true
                            moving = hit?.id
                            // Words that come and go would leave from under the finger, so the video waits.
                            if (hit?.timed == true) onHold(true)
                        }
                        val id = hit?.id
                        if (moved && id != null && event.calculateCentroid() != Offset.Unspecified) {
                            val pan = event.calculatePan()
                            val zoom = event.calculateZoom(); val spin = event.calculateRotation()
                            onEdit(now.copy(texts = now.texts.map { t ->
                                if (t.id != id) t else {
                                    val next = t.moved(pan.x / w, pan.y / h, zoom, spin)
                                    val near = abs(next.x - 0.5f) < 0.012f
                                    if (near && !centred) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    centred = near
                                    next
                                }
                            }))
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    }
                    if (held) onCompare(false)
                    if (moved && hit?.timed == true) onHold(false)
                    moving = null
                    if (!moved && !held && ended - began < 600) if (hit != null) onWriting(now.texts.first { it.id == hit.id }) else onPlay()
                    // Straight and centred are what people mean when they are nearly there.
                    if (moved && hit != null) onEdit(now.copy(texts = now.texts.map { t ->
                        if (t.id != hit.id) t else t.copy(x = if (abs(t.x - 0.5f) < 0.012f) 0.5f else t.x, turn = if (abs(t.turn) < 4f) 0f else t.turn)
                    }))
                }
            }
    ) {
        preview(Modifier.fillMaxSize())
        if (moving != null) FeedGuide(edit.texts.firstOrNull { it.id == moving }?.let { TextPainter.covered(it, aspect) } == true)
        if (!playing && !writing) Box(
            Modifier.align(Alignment.Center).size(64.dp).clip(CircleShape).background(OrbitVoid.copy(alpha = OrbitAlpha.control)), contentAlignment = Alignment.Center
        ) { Icon(Ph.PlayFill, "Play", tint = OrbitBone, modifier = Modifier.size(28.dp)) }
    }
}

/** Shows where the feed puts the name, caption and buttons, while words are being moved. */
@Composable
private fun FeedGuide(over: Boolean) {
    val shade = if (over) OrbitClay.copy(alpha = OrbitAlpha.off) else OrbitVoid.copy(alpha = OrbitAlpha.control)
    Canvas(Modifier.fillMaxSize()) {
        val top = size.height * FeedCover.BOTTOM
        val left = size.width * FeedCover.RIGHT
        val from = size.height * FeedCover.BUTTONS_FROM
        drawRect(shade, Offset(0f, top), Size(size.width, size.height - top))
        drawRect(shade, Offset(left, from), Size(size.width - left, top - from))
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomStart) {
        Text("Your name, caption and buttons sit here", color = OrbitBone, fontSize = OrbitType.meta, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(OrbitSpace.sm))
    }
}

@Composable
internal fun RowScope.Tool(icon: ImageVector, label: String, on: Boolean, tint: Color = OrbitBone, onClick: () -> Unit) {
    Column(Modifier.weight(1f).noRippleClickable(role = Role.Button, onClick = onClick).padding(vertical = OrbitSpace.xxs), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(OrbitSpace.touch).clip(CircleShape).background(if (on) OrbitBone else OrbitBone.copy(alpha = OrbitAlpha.fill)), contentAlignment = Alignment.Center
        ) { Icon(icon, null, tint = if (on) OrbitVoid else tint, modifier = Modifier.size(22.dp)) }
        Text(label, color = OrbitBone, fontSize = OrbitType.meta, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 6.dp).wrapContentWidth(unbounded = true))
    }
}

@Composable
private fun LooksPanel(edit: VideoEdit, frame: Bitmap?, onEdit: (VideoEdit) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = OrbitSpace.xs)) {
        if (edit.look != Look.Original) {
            Row(Modifier.fillMaxWidth().padding(horizontal = OrbitSpace.gutter), verticalAlignment = Alignment.CenterVertically) {
                Bar(edit.strength, 0f..1f, "Strength of ${edit.look.label}", Modifier.weight(1f)) { onEdit(edit.copy(strength = it)) }
                Text("${(edit.strength * 100).toInt()}", color = OrbitBone, fontSize = OrbitType.label, fontWeight = FontWeight.SemiBold, style = OrbitType.tabular, textAlign = TextAlign.End, modifier = Modifier.width(36.dp))
            }
        } else Text("Hold the video to see it without a look.", color = Faint, fontSize = OrbitType.label, modifier = Modifier.padding(horizontal = OrbitSpace.gutter, vertical = 14.dp))
        // Opens on the look in use, which may be past the edge of the screen.
        val step = with(LocalDensity.current) { (60.dp + OrbitSpace.sm).roundToPx() }
        val scroll = rememberScrollState(((edit.look.ordinal - 1) * step).coerceAtLeast(0))
        Row(Modifier.fillMaxWidth().horizontalScroll(scroll).padding(horizontal = OrbitSpace.gutter), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)) {
            Look.entries.forEach { look ->
                val on = look == edit.look
                Column(
                    Modifier.width(60.dp).noRippleClickable(role = Role.RadioButton) { onEdit(edit.copy(look = look, strength = if (on) edit.strength else 1f)) },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        Modifier.size(60.dp, 76.dp).clip(RoundedCornerShape(OrbitRadius.input)).background(OrbitBone.copy(alpha = OrbitAlpha.fill))
                            .border(if (on) 2.dp else 1.dp, if (on) OrbitBone else Line, RoundedCornerShape(OrbitRadius.input))
                    ) {
                        frame?.let {
                            Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, colorFilter = ColorFilter.colorMatrix(ColorMatrix(look.tint.forScreen())))
                        }
                    }
                    Text(look.label, color = if (on) OrbitBone else Faint, fontSize = OrbitType.meta, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1, modifier = Modifier.padding(top = 6.dp, bottom = OrbitSpace.xs))
                }
            }
        }
    }
}

@Composable
private fun TrimPanel(edit: VideoEdit, length: Long, frames: List<Bitmap>, at: Long, onEdit: (VideoEdit) -> Unit, onSeek: (Long) -> Unit, onSeekDone: () -> Unit) {
    val now by rememberUpdatedState(edit)
    val end = if (edit.endMs > 0) edit.endMs else length
    Column(Modifier.fillMaxWidth().padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.xs)) {
        Row(Modifier.fillMaxWidth().padding(bottom = OrbitSpace.xs), verticalAlignment = Alignment.CenterVertically) {
            Text("${formatScrubTime(edit.startMs)} to ${formatScrubTime(end)}", color = OrbitBone, fontSize = OrbitType.label, fontWeight = FontWeight.SemiBold, style = OrbitType.tabular, modifier = Modifier.weight(1f))
            if (edit.startMs > edit.floorMs || edit.endMs > 0) Text(
                "Use it all", color = OrbitBone, fontSize = OrbitType.label, fontWeight = FontWeight.Bold,
                modifier = Modifier.noRippleClickable(role = Role.Button) { onEdit(edit.copy(startMs = edit.floorMs, endMs = 0).retimed(edit, length)) }.padding(vertical = OrbitSpace.xs)
            )
        }
        BoxWithConstraints(Modifier.fillMaxWidth().height(60.dp)) {
            val grip = 18.dp
            val track = maxWidth - grip * 2
            val px = with(LocalDensity.current) { track.toPx() }
            fun x(ms: Long): Dp = track * (ms.toFloat() / length).coerceIn(0f, 1f)
            Row(Modifier.padding(horizontal = grip).fillMaxSize().clip(RoundedCornerShape(OrbitRadius.compact)).background(OrbitBone.copy(alpha = OrbitAlpha.fill))) {
                frames.forEach { Image(it.asImageBitmap(), null, Modifier.weight(1f).fillMaxHeight(), contentScale = ContentScale.Crop) }
            }
            Box(Modifier.padding(start = grip).width(x(edit.startMs)).fillMaxHeight().background(OrbitVoid.copy(alpha = OrbitAlpha.panel)))
            Box(Modifier.offset(x = grip + x(end)).width(track - x(end)).fillMaxHeight().background(OrbitVoid.copy(alpha = OrbitAlpha.panel)))
            Box(Modifier.offset(x = x(edit.startMs) + grip / 2).width(x(end) - x(edit.startMs) + grip).fillMaxHeight().border(2.dp, OrbitBone, RoundedCornerShape(OrbitRadius.compact)))
            if (at in edit.startMs..end) Box(Modifier.offset(x = grip + x(at) - 1.dp).width(2.dp).fillMaxHeight().background(OrbitBone))
            @Composable
            fun Grip(left: Boolean) = Box(
                Modifier.offset(x = if (left) x(edit.startMs) else grip + x(end)).width(grip).fillMaxHeight()
                    .clip(RoundedCornerShape(OrbitRadius.compact)).background(OrbitBone)
                    .semantics { contentDescription = if (left) "Start of the video" else "End of the video" }
                    .pointerInput(length, px) {
                        var ms = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { ms = (if (left) now.startMs else if (now.endMs > 0) now.endMs else length).toFloat() },
                            onDragEnd = onSeekDone, onDragCancel = onSeekDone
                        ) { change, by ->
                            change.consume()
                            ms += by / px * length
                            val e = if (now.endMs > 0) now.endMs else length
                            val (s, f) = if (left) trimTo(ms.toLong().coerceAtLeast(now.floorMs), e, length, true) else trimTo(now.startMs, ms.toLong(), length, false)
                            onEdit(now.copy(startMs = s, endMs = if (f >= length) 0L else f).retimed(now, length))
                            onSeek(if (left) s else (f - 60).coerceAtLeast(s))
                        }
                    },
                contentAlignment = Alignment.Center
            ) { Box(Modifier.width(2.dp).height(18.dp).background(OrbitVoid)) }
            Grip(true); Grip(false)
        }
    }
}

/** Where the cover is now: the chosen moment, or where Orbit takes it from when nobody chose. Always inside what is kept. */
internal fun coverShown(edit: VideoEdit, length: Long): Long {
    val end = edit.startMs + edit.keptMs(length)
    return (edit.coverMs ?: (edit.startMs + 500L)).coerceIn(edit.startMs, (end - 1).coerceAtLeast(edit.startMs))
}

/** One finger along the video picks the picture people see before it plays. */
@Composable
private fun CoverPanel(edit: VideoEdit, length: Long, frames: List<Bitmap>, aspect: Float, onEdit: (VideoEdit) -> Unit, onSeek: (Long) -> Unit) {
    val now by rememberUpdatedState(edit)
    val shown = coverShown(edit, length)
    val end = edit.startMs + edit.keptMs(length)
    Column(Modifier.fillMaxWidth().padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.xs)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("The picture on your profile", color = Faint, fontSize = OrbitType.label, modifier = Modifier.weight(1f))
            if (edit.coverMs != null) Text(
                "Reset", color = OrbitBone, fontSize = OrbitType.label, fontWeight = FontWeight.Bold,
                modifier = Modifier.noRippleClickable(role = Role.Button) { val next = edit.copy(coverMs = null); onEdit(next); onSeek(coverShown(next, length)) }.padding(start = OrbitSpace.md, top = OrbitSpace.xs, bottom = OrbitSpace.xs)
            )
        }
        BoxWithConstraints(
            Modifier.fillMaxWidth().height(64.dp)
                .semantics { contentDescription = "Cover, at ${formatScrubTime(shown)}" }
                .pointerInput(length) {
                    fun pick(x: Float) {
                        val at = (x / size.width * length).toLong()
                        val next = now.copy(coverMs = at)
                        val kept = now.copy(coverMs = coverShown(next, length))
                        onEdit(kept)
                        onSeek(kept.coverMs ?: 0L)
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        pick(down.position.x)
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            if (change.positionChanged()) { pick(change.position.x); change.consume() }
                        }
                    }
                },
            contentAlignment = Alignment.CenterStart
        ) {
            val track = maxWidth
            fun x(ms: Long): Dp = track * (ms.toFloat() / length).coerceIn(0f, 1f)
            Row(Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(OrbitRadius.compact)).background(OrbitBone.copy(alpha = OrbitAlpha.fill))) {
                frames.forEach { Image(it.asImageBitmap(), null, Modifier.weight(1f).fillMaxHeight(), contentScale = ContentScale.Crop) }
            }
            // What was trimmed away can't be the cover.
            Box(Modifier.width(x(edit.startMs)).height(56.dp).background(OrbitVoid.copy(alpha = OrbitAlpha.panel)))
            Box(Modifier.offset(x = x(end)).width(track - x(end)).height(56.dp).background(OrbitVoid.copy(alpha = OrbitAlpha.panel)))
            val wide = (64.dp * aspect).coerceIn(28.dp, 72.dp)
            Box(
                Modifier.offset(x = (x(shown) - wide / 2).coerceIn(0.dp, track - wide)).size(wide, 64.dp)
                    .border(3.dp, OrbitBone, RoundedCornerShape(OrbitRadius.compact))
            )
        }
        Spacer(Modifier.height(OrbitSpace.xs))
    }
}

/** How loud the video is, and a sound from the phone to go with it. */
@Composable
private fun SoundPanel(edit: VideoEdit, length: Long, at: Long, onEdit: (VideoEdit) -> Unit, onAdd: () -> Unit, onPart: () -> Unit, onSync: (() -> Unit)?) {
    val track = edit.track
    Column(Modifier.fillMaxWidth().padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.xs)) {
        Loudness(
            if (edit.voiceVolume > 0f) Ph.SpeakerHighBold else Ph.SpeakerSlashBold, "Video", if (edit.voiceVolume > 0f) "Turn the video's sound off" else "Turn the video's sound on", edit.voiceVolume,
            onIcon = { onEdit(if (edit.voiceVolume > 0f) edit.copy(sound = false) else edit.copy(sound = true, voice = if (edit.voice > 0f) edit.voice else 1f)) }
        ) { v -> onEdit(if (v < 0.01f) edit.copy(sound = false, voice = 0f) else edit.copy(sound = true, voice = v)) }
        if (track == null) {
            OrbitButton("Add a sound", Modifier.fillMaxWidth().padding(top = OrbitSpace.xs), icon = Ph.MusicNotesBold, onClick = onAdd)
            Text("From this phone. Only use sound you made or have permission to use.", color = Faint, fontSize = OrbitType.meta, modifier = Modifier.padding(top = OrbitSpace.xs, bottom = OrbitSpace.xxs))
            return@Column
        }
        Loudness(Ph.MusicNotesBold, "Added", null, track.volume, onIcon = null) { v -> onEdit(edit.copy(track = track.copy(volume = v))) }
        val kept = edit.keptMs(length)
        // Recorded to the song, so another part of it would no longer fit. What can still be off is the ear's own business.
        if (track.anchorMs != null) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            var late by remember(track.file, track.lateMs) { mutableFloatStateOf(track.lateMs.toFloat()) }
            Text("Line up", color = OrbitBone, fontSize = OrbitType.label, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(76.dp))
            Bar(late, -AddedSound.MOST_LATE.toFloat()..AddedSound.MOST_LATE.toFloat(), "Song earlier or later", Modifier.weight(1f), onDone = { onEdit(edit.copy(track = track.copy(lateMs = Math.round(late / 10) * 10L))) }) { late = it }
            Text(Math.round(late / 10).let { if (it == 0) "0" else "%+.2f".format(it / 100f) }, color = OrbitBone, fontSize = OrbitType.label, fontWeight = FontWeight.SemiBold, style = OrbitType.tabular, textAlign = TextAlign.End, modifier = Modifier.width(44.dp))
        }
        else if (edit.sync?.fits(edit) == true) SyncResult(edit.sync, { at - edit.startMs }) { m -> onEdit(edit.copy(sync = edit.sync.copy(mode = m))) }
        else {
            if (track.lengthMs - kept > 500) OrbitButton("Part: ${formatScrubTime(track.fromMs)} to ${formatScrubTime(track.fromMs + kept)}", Modifier.fillMaxWidth().padding(top = OrbitSpace.xs), icon = Ph.ScissorsBold, onClick = onPart)
            // Photos have their own times, and nothing in them moves to a beat.
            if (onSync != null) OrbitButton("Sync video", Modifier.fillMaxWidth().padding(top = OrbitSpace.xs), ButtonRole.Solid, icon = Ph.MetronomeBold, enabled = length > 0, onClick = onSync)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(track.name, color = Faint, fontSize = OrbitType.label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text("Change", color = OrbitBone, fontSize = OrbitType.label, fontWeight = FontWeight.Bold, modifier = Modifier.noRippleClickable(role = Role.Button, onClick = onAdd).padding(horizontal = OrbitSpace.md, vertical = OrbitSpace.sm))
            Text("Remove", color = OrbitClay, fontSize = OrbitType.label, fontWeight = FontWeight.Bold, modifier = Modifier.noRippleClickable(role = Role.Button) { onEdit(edit.copy(track = null)) }.padding(start = OrbitSpace.md, top = OrbitSpace.sm, bottom = OrbitSpace.sm))
        }
    }
}

@Composable
private fun Loudness(icon: ImageVector, label: String, iconDoes: String?, value: Float, onIcon: (() -> Unit)?, onValue: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.width(76.dp).height(OrbitSpace.touch).then(if (onIcon != null) Modifier.noRippleClickable(onClickLabel = iconDoes, role = Role.Button, onClick = onIcon) else Modifier), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = if (value > 0f) OrbitBone else OrbitClay, modifier = Modifier.size(18.dp))
            Text(label, color = OrbitBone, fontSize = OrbitType.label, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(start = 6.dp))
        }
        Bar(value, 0f..1f, "How loud: $label", Modifier.weight(1f)) { onValue(it) }
        Text("${(value * 100).toInt()}", color = OrbitBone, fontSize = OrbitType.label, fontWeight = FontWeight.SemiBold, style = OrbitType.tabular, textAlign = TextAlign.End, modifier = Modifier.width(44.dp))
    }
}

@Composable
internal fun Bar(value: Float, range: ClosedFloatingPointRange<Float>, says: String, modifier: Modifier = Modifier, onDone: (() -> Unit)? = null, onValue: (Float) -> Unit) = Slider(
    value, onValue, modifier = modifier.semantics { contentDescription = says }, valueRange = range, onValueChangeFinished = onDone,
    colors = SliderDefaults.colors(thumbColor = OrbitBone, activeTrackColor = OrbitBone, inactiveTrackColor = OrbitBone.copy(alpha = OrbitAlpha.edge))
)

/** Typing, right over the video, at the size and on the card it will have. */
@Composable
private fun WriteOver(item: TextItem, isNew: Boolean, startMs: Long, endMs: Long, onItem: (TextItem) -> Unit, onDone: () -> Unit, onDelete: () -> Unit) {
    val focus = remember { FocusRequester() }
    var typed by remember(item.id) { mutableStateOf(TextFieldValue(item.text, TextRange(item.text.length))) }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(Modifier.fillMaxSize().background(OrbitVoid.copy(alpha = OrbitAlpha.panel)).noRippleClickable(onClick = onDone).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = OrbitSpace.md), verticalAlignment = Alignment.CenterVertically) {
            if (!isNew) Text("Delete", color = OrbitClay, fontSize = OrbitType.body, fontWeight = FontWeight.Bold, modifier = Modifier.noRippleClickable(role = Role.Button, onClick = onDelete).padding(vertical = OrbitSpace.sm))
            Spacer(Modifier.weight(1f))
            Text("Done", color = OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.Bold, modifier = Modifier.noRippleClickable(role = Role.Button, onClick = onDone).padding(vertical = OrbitSpace.sm))
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = OrbitSpace.xl), contentAlignment = Alignment.Center) {
            val ink = if (item.card == TextCard.Light) OrbitVoid else OrbitBone
            BasicTextField(
                typed, {
                    if (it.text.length <= TextItem.MAX_LENGTH) {
                        typed = it
                        onItem(item.copy(text = it.text))
                    }
                }, cursorBrush = SolidColor(ink),
                textStyle = TextStyle(color = ink, fontSize = OrbitType.display, lineHeight = 34.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center),
                modifier = Modifier.focusRequester(focus).clip(RoundedCornerShape(OrbitRadius.input))
                    .background(when (item.card) { TextCard.Plain -> Color.Transparent; TextCard.Dark -> OrbitVoid; TextCard.Light -> OrbitBone })
                    .padding(horizontal = OrbitSpace.md, vertical = OrbitSpace.xs),
                decorationBox = { field -> Box(contentAlignment = Alignment.Center) { if (item.text.isEmpty()) Text(item.ask.ifEmpty { "Say something" }, color = ink.copy(alpha = OrbitAlpha.muted), fontSize = OrbitType.display, lineHeight = 34.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center); field() } }
            )
        }
        if (endMs - startMs > 1_000) WhenItShows(item, startMs, endMs, onItem)
        Row(Modifier.fillMaxWidth().padding(start = OrbitSpace.md, end = OrbitSpace.md, bottom = OrbitSpace.md), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs, Alignment.CenterHorizontally)) {
            TextCard.entries.forEach { card ->
                val on = card == item.card
                Text(
                    card.label, color = if (on) OrbitVoid else OrbitBone, fontSize = OrbitType.label, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(OrbitRadius.pill)).background(if (on) OrbitBone else OrbitBone.copy(alpha = OrbitAlpha.fill))
                        .noRippleClickable(role = Role.RadioButton) { onItem(item.copy(card = card)) }.padding(horizontal = 14.dp, vertical = 11.dp)
                )
            }
        }
    }
}

/** When these words come and go. Both ends of the bar are "from the start" and "to the end". */
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WhenItShows(item: TextItem, startMs: Long, endMs: Long, onItem: (TextItem) -> Unit) {
    val from = maxOf(item.fromMs, startMs); val to = if (item.toMs > 0) minOf(item.toMs, endMs) else endMs
    Column(Modifier.fillMaxWidth().padding(horizontal = OrbitSpace.gutter)) {
        Text(
            if (from <= startMs && to >= endMs) "Shows the whole time" else "Shows from ${formatScrubTime(from - startMs)} to ${formatScrubTime(to - startMs)}",
            color = OrbitBone, fontSize = OrbitType.label, fontWeight = FontWeight.SemiBold, style = OrbitType.tabular
        )
        RangeSlider(
            from.toFloat().coerceIn(startMs.toFloat(), to.toFloat())..to.toFloat(), { r ->
                val (a, b) = shownFor(r.start.toLong(), r.endInclusive.toLong(), startMs, endMs, movedStart = r.start.toLong() != from)
                onItem(item.copy(fromMs = a, toMs = b))
            }, valueRange = startMs.toFloat()..endMs.toFloat(), modifier = Modifier.semantics { contentDescription = "When these words show" },
            colors = SliderDefaults.colors(thumbColor = OrbitBone, activeTrackColor = OrbitBone, inactiveTrackColor = OrbitBone.copy(alpha = OrbitAlpha.edge))
        )
    }
}

/** Keeps the two times apart and inside the video. An end that touches the edge is saved as 0, so it follows a later trim. */
internal fun shownFor(from: Long, to: Long, startMs: Long, endMs: Long, movedStart: Boolean): Pair<Long, Long> {
    val shortest = minOf(500L, endMs - startMs)
    val a = if (movedStart) from.coerceIn(startMs, maxOf(startMs, to - shortest)) else from
    val b = if (movedStart) to else to.coerceIn(minOf(endMs, from + shortest), endMs)
    return (if (a - startMs < 60) 0L else a) to (if (endMs - b < 60) 0L else b)
}

@Composable
private fun TemplatesPanel(edit: VideoEdit, length: Long, frame: Bitmap?, aspect: Float, onEdit: (VideoEdit) -> Unit) {
    val now = edit.template
    Column(Modifier.fillMaxWidth().padding(vertical = OrbitSpace.xs)) {
        Text(
            if (now == null) "Ready-made words, timing and look." else "Tap words to change them. Empty ones are left out.",
            color = Faint, fontSize = OrbitType.label, modifier = Modifier.padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.xs)
        )
        val step = with(LocalDensity.current) { (76.dp + OrbitSpace.sm).roundToPx() }
        val scroll = rememberScrollState(((now?.ordinal ?: 0) * step).coerceAtLeast(0))
        Row(Modifier.fillMaxWidth().horizontalScroll(scroll).padding(horizontal = OrbitSpace.gutter), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)) {
            (listOf<Template?>(null) + Template.entries).forEach { template ->
                val on = template == now
                Column(
                    Modifier.width(76.dp).noRippleClickable(role = Role.RadioButton) { if (!on) onEdit(edit.with(template, length)) }, horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val shape = RoundedCornerShape(OrbitRadius.input)
                    Box(Modifier.size(76.dp, 100.dp).clip(shape).background(OrbitBone.copy(alpha = OrbitAlpha.fill)).border(if (on) 2.dp else 1.dp, if (on) OrbitBone else Line, shape)) {
                        val look = template?.let { it.look.tint.at(it.strength) } ?: Tint.NONE
                        frame?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, colorFilter = ColorFilter.colorMatrix(ColorMatrix(look.forScreen()))) }
                        // Its first words, large enough to tell the templates apart.
                        template?.items(0, 1000)?.first()?.let { first -> Words(listOf(first.copy(text = first.shown, x = 0.5f, y = 0.3f, size = 0.15f, fromMs = 0, toMs = 0)), Modifier.fillMaxSize()) }
                    }
                    Text(template?.label ?: "None", color = if (on) OrbitBone else Faint, fontSize = OrbitType.meta, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 6.dp, bottom = OrbitSpace.xs))
                }
            }
        }
    }
}
