package com.devbangs.orbit

import android.graphics.Matrix
import android.net.Uri
import android.view.TextureView
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where one clip sits, as shares of the screen. */
internal data class Cell(val x: Float, val y: Float, val w: Float, val h: Float) {
    /** The shape of what is in it, on an upright screen. */
    val aspect: Float get() = w * 9f / (h * 16f)

    /** A hair smaller where it meets another clip, so a fine dark line keeps them apart. The edges of the screen stay full. */
    val inset: Cell get() {
        val gx = 2f / 1080; val gy = 2f / 1920
        val left = if (x > 0f) x + gx else x; val top = if (y > 0f) y + gy else y
        val right = (x + w).let { if (it < 0.999f) it - gx else 1f }; val bottom = (y + h).let { if (it < 0.999f) it - gy else 1f }
        return Cell(left, top, right - left, bottom - top)
    }
}

internal enum class ScreenSplit(val label: String, val cells: List<Cell>) {
    Stacked("Stacked", listOf(Cell(0f, 0f, 1f, 0.5f), Cell(0f, 0.5f, 1f, 0.5f))),
    Beside("Side by side", listOf(Cell(0f, 0f, 0.5f, 1f), Cell(0.5f, 0f, 0.5f, 1f))),
    Rows("Three rows", listOf(Cell(0f, 0f, 1f, 1f / 3), Cell(0f, 1f / 3, 1f, 1f / 3), Cell(0f, 2f / 3, 1f, 1f / 3))),
    OneAndTwo("Mixed", listOf(Cell(0f, 0f, 1f, 0.5f), Cell(0f, 0.5f, 0.5f, 0.5f), Cell(0.5f, 0.5f, 0.5f, 0.5f)))
}

/** One clip and how it is framed. [panX] and [panY] go from 0 to 1 across whatever doesn't fit in its place. */
internal data class LaidClip(val uri: String, val facts: VideoFacts, val sound: Boolean, val panX: Float = 0.5f, val panY: Float = 0.5f)

/** The part of a picture that is shown, as shares of it. */
internal data class Framed(val left: Float, val top: Float, val right: Float, val bottom: Float)

internal data class ClipLayout(val split: ScreenSplit = ScreenSplit.Stacked, val clips: List<LaidClip?> = listOf(null, null)) {
    val full: Boolean get() = clips.size == split.cells.size && clips.all { it != null }

    /** Everything plays together, so it lasts as long as the shortest clip. */
    val lengthMs: Long get() = clips.filterNotNull().minOfOrNull { it.facts.durationMs }?.coerceAtMost(MakeRules.LONGEST_MS) ?: 0L

    /** Keeps the clips when the arrangement changes. One that no longer has a place goes, the last one first. */
    fun arranged(next: ScreenSplit): ClipLayout = copy(split = next, clips = List(next.cells.size) { i -> clips.getOrNull(i) })

    /** Puts new clips in the empty places, in order. The first one brings its sound and the others start quiet. */
    fun filled(more: List<LaidClip>, at: Int? = null): ClipLayout {
        val out = clips.toMutableList(); val left = ArrayDeque(more)
        if (at != null && left.isNotEmpty()) out[at] = left.removeFirst().copy(sound = out[at]?.sound ?: out.none { it != null })
        for (i in out.indices) if (out[i] == null && left.isNotEmpty()) out[i] = left.removeFirst().copy(sound = out.none { it?.sound == true })
        return copy(clips = out)
    }

    fun changed(i: Int, how: (LaidClip) -> LaidClip): ClipLayout = copy(clips = clips.mapIndexed { n, c -> if (n == i) c?.let(how) else c })

    companion object {
        /** Fills the place from edge to edge, never stretched. The preview and the finished video both frame with this. */
        fun frame(videoAspect: Float, cellAspect: Float, panX: Float, panY: Float): Framed =
            if (videoAspect > cellAspect) (cellAspect / videoAspect).let { w -> ((1 - w) * panX.coerceIn(0f, 1f)).let { Framed(it, 0f, it + w, 1f) } }
            else (videoAspect / cellAspect).let { h -> ((1 - h) * panY.coerceIn(0f, 1f)).let { Framed(0f, it, 1f, it + h) } }
    }
}

/** Choosing two or three clips and how they share the screen. Next makes them one video, which opens in the editor. */
@Composable
internal fun LayoutScreen(state: OrbitState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val before = remember { state.layout }
    var layout by remember { mutableStateOf(before ?: ClipLayout()) }
    var step by remember { mutableStateOf<String?>(null) }
    var leaving by remember { mutableStateOf(false) }
    var target by remember { mutableStateOf<Int?>(null) }
    // Each clip is checked from the moment it is added, so Next rarely has to wait.
    val checks = remember { HashMap<String, Deferred<String?>>() }
    fun check(clip: LaidClip) = checks.getOrPut(clip.uri) { scope.async { refusal(context.applicationContext, Uri.parse(clip.uri)) } }
    LaunchedEffect(layout) { layout.clips.forEach { if (it != null) check(it) } }
    fun take(uris: List<Uri>, at: Int?) {
        if (uris.isEmpty()) return
        scope.launch {
            val read = withContext(Dispatchers.IO) { uris.map { LaidClip(it.toString(), videoFacts(context, it), sound = false) } }
            val good = read.filter { it.facts.width > 0 && it.facts.durationMs >= MakeRules.SHORTEST_MS }
            if (good.size < read.size) Notice.show("Clips need to be at least a second long")
            // Three clips need three places.
            val room = if (at == null && good.size + layout.clips.count { it != null } > layout.clips.size && layout.clips.size < 3) layout.arranged(ScreenSplit.Rows) else layout
            layout = room.filled(good, at)
        }
    }
    val pickMany = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(3)) { take(it, null) }
    val pickOne = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { take(listOf(it), target) } }
    val videos = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
    LaunchedEffect(Unit) { if (layout.clips.all { it == null }) pickMany.launch(videos) }
    KeepAwake(step != null)
    fun back() { if (layout.clips.all { it == null }) state.dropPicked() else leaving = true }
    BackHandler { back() }
    LayoutPage(
        layout, step, picture = { i, clip, cell -> LaidVideo(i, clip, cell) }, players = { content -> LaidPlayers(layout, step == null, content) },
        onLayout = { if (step == null) layout = it },
        onPick = { i -> if (step == null) { target = i; if (layout.clips.count { it != null } == 0) pickMany.launch(videos) else pickOne.launch(videos) } },
        onBack = ::back,
        onNext = {
            if (layout == before && state.pickedVideo != null) { state.layoutOpen = false; state.editing = true }
            else if (step == null && layout.full) scope.launch {
                val chosen = layout
                try {
                    step = "Checking"
                    chosen.clips.filterNotNull().forEachIndexed { i, clip ->
                        check(clip).await()?.let { why -> Notice.show("Clip ${i + 1}: $why"); step = null; return@launch }
                    }
                    step = "Making it 0%"
                    val file = VideoMaker.together(context.applicationContext, chosen) { step = "Making it ${(it * 100).toInt()}%" }
                    state.useLayout(chosen, file)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    Notice.show(if (chosen.clips.size > 2) "This phone couldn't put three clips together. Try two." else "This phone couldn't put these clips together. Try shorter ones.")
                }
                step = null
            }
        }
    )
    if (leaving) AlertDialog(
        onDismissRequest = { leaving = false }, containerColor = OrbitVoid,
        title = { Text("Leave this layout?", color = OrbitBone, fontSize = OrbitType.section, fontWeight = FontWeight.Bold) },
        text = { Text("Your clips stay in your gallery.", color = OrbitBone.copy(alpha = OrbitAlpha.muted), fontSize = OrbitType.body) },
        confirmButton = { TextButton(onClick = { leaving = false; state.dropPicked() }) { Text("Leave", color = OrbitClay, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = { leaving = false }) { Text("Keep it", color = OrbitBone, fontWeight = FontWeight.Bold) } }
    )
}

/** Why a clip can't be used, or null. Each one is checked by itself, because half size on a shared screen a mark is easy to miss. */
private suspend fun refusal(context: android.content.Context, uri: Uri): String? {
    val scan = try { WatermarkCheck.scan(context, uri) } catch (e: CancellationException) { throw e } catch (_: Exception) { WatermarkCheck.Result.Clear }
    if (scan is WatermarkCheck.Result.Blocked) return "it looks like it came from ${scan.brand}. Orbit only takes originals."
    return try { QualityCheck.problem(context, uri).ifEmpty { null } } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
}

@Composable
internal fun LayoutPage(
    layout: ClipLayout, step: String?, picture: @Composable (Int, LaidClip, Cell) -> Unit, players: @Composable (@Composable () -> Unit) -> Unit,
    onLayout: (ClipLayout) -> Unit, onPick: (Int) -> Unit, onBack: () -> Unit, onNext: () -> Unit
) {
    val faint = OrbitBone.copy(alpha = OrbitAlpha.muted)
    val now by rememberUpdatedState(layout)
    val change by rememberUpdatedState(onLayout)
    Column(Modifier.fillMaxSize().background(OrbitVoid).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(start = OrbitSpace.xxs, end = OrbitSpace.md), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(OrbitSpace.touch).noRippleClickable(role = Role.Button, onClick = onBack), contentAlignment = Alignment.Center) { Icon(Ph.ArrowLeftBold, "Back", tint = OrbitBone, modifier = Modifier.size(24.dp)) }
            Text("Layout", color = OrbitBone, fontSize = OrbitType.section, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            val ready = layout.full && step == null
            Box(
                Modifier.height(40.dp).clip(RoundedCornerShape(OrbitRadius.pill)).background(if (ready) OrbitBone else OrbitBone.copy(alpha = OrbitAlpha.line)).noRippleClickable(enabled = ready, role = Role.Button, onClick = onNext).padding(horizontal = OrbitSpace.lg),
                contentAlignment = Alignment.Center
            ) { Text(step ?: "Next", color = if (ready) OrbitVoid else faint, fontSize = OrbitType.body, fontWeight = FontWeight.Bold, style = OrbitType.tabular) }
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = OrbitSpace.md, vertical = OrbitSpace.xs), contentAlignment = Alignment.Center) {
            BoxWithConstraints(Modifier.aspectRatio(9f / 16f).clip(RoundedCornerShape(OrbitRadius.sheet)).background(OrbitVoid)) {
                players {
                    layout.split.cells.map { it.inset }.forEachIndexed { i, cell ->
                        val clip = layout.clips.getOrNull(i)
                        Box(
                            Modifier.offset(maxWidth * cell.x, maxHeight * cell.y).size(maxWidth * cell.w, maxHeight * cell.h).clipToBounds().background(OrbitBone.copy(alpha = OrbitAlpha.fill))
                                .then(if (clip == null) Modifier.noRippleClickable(role = Role.Button) { onPick(i) } else Modifier.pointerInput(i, cell, clip.uri) {
                                    detectDragGestures { drag, by ->
                                        drag.consume()
                                        val c = now.clips.getOrNull(i) ?: return@detectDragGestures
                                        val a = c.facts.aspect; val b = size.width.toFloat() / size.height
                                        // One finger's width of dragging moves the picture by just that much.
                                        val spareX = size.width * (a / b - 1f); val spareY = size.height * (b / a - 1f)
                                        change(now.changed(i) { it.copy(
                                            panX = if (spareX > 1f) (it.panX - by.x / spareX).coerceIn(0f, 1f) else it.panX,
                                            panY = if (spareY > 1f) (it.panY - by.y / spareY).coerceIn(0f, 1f) else it.panY
                                        ) })
                                    }
                                }),
                            contentAlignment = Alignment.Center
                        ) {
                            if (clip == null) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Ph.PlusBold, null, tint = OrbitBone, modifier = Modifier.size(24.dp))
                                Text("Add clip ${i + 1}", color = OrbitBone, fontSize = OrbitType.label, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = OrbitSpace.xs))
                            } else {
                                picture(i, clip, cell)
                                CellButton(if (clip.sound) Ph.SpeakerHighBold else Ph.SpeakerSlashBold, if (clip.sound) "Turn clip ${i + 1} off" else "Turn clip ${i + 1} on", Modifier.align(Alignment.BottomStart)) { onLayout(layout.changed(i) { it.copy(sound = !it.sound) }) }
                                CellButton(Ph.ArrowClockwiseBold, "Change clip ${i + 1}", Modifier.align(Alignment.BottomEnd)) { onPick(i) }
                            }
                        }
                    }
                }
            }
        }
        Text(
            if (!layout.full) "Everything plays together." else "As long as the shortest, ${formatScrubTime(layout.lengthMs)}. Drag to frame.", color = faint, fontSize = OrbitType.label,
            modifier = Modifier.padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.xs)
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = OrbitSpace.md, vertical = OrbitSpace.xs), horizontalArrangement = Arrangement.SpaceEvenly) {
            ScreenSplit.entries.forEach { split ->
                val on = split == layout.split
                Column(Modifier.weight(1f).noRippleClickable(enabled = step == null, role = Role.RadioButton) { if (!on) onLayout(layout.arranged(split)) }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(OrbitSpace.touch).clip(CircleShape).background(if (on) OrbitBone else OrbitBone.copy(alpha = OrbitAlpha.fill)), contentAlignment = Alignment.Center) {
                        val ink = if (on) OrbitVoid else OrbitBone
                        Canvas(Modifier.size(15.dp, 24.dp)) {
                            val gap = 2.dp.toPx()
                            split.cells.forEach { c ->
                                val left = if (c.x > 0) gap / 2 else 0f; val top = if (c.y > 0) gap / 2 else 0f; val right = if (c.x + c.w < 0.99f) gap / 2 else 0f; val bottom = if (c.y + c.h < 0.99f) gap / 2 else 0f
                                drawRect(ink, Offset(size.width * c.x + left, size.height * c.y + top), Size(size.width * c.w - left - right, size.height * c.h - top - bottom))
                            }
                        }
                    }
                    Text(split.label, color = if (on) OrbitBone else faint, fontSize = OrbitType.meta, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
        Spacer(Modifier.height(OrbitSpace.xs))
    }
}

@Composable
private fun CellButton(icon: ImageVector, says: String, modifier: Modifier, onClick: () -> Unit) = Box(modifier.size(OrbitSpace.touch).noRippleClickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
    Box(Modifier.size(30.dp).clip(CircleShape).background(OrbitVoid.copy(alpha = OrbitAlpha.control)), contentAlignment = Alignment.Center) { Icon(icon, says, tint = OrbitBone, modifier = Modifier.size(16.dp)) }
}

private val LocalLaidPlayers = androidx.compose.runtime.compositionLocalOf<List<ExoPlayer?>> { emptyList() }

/** Plays every clip from its start, together, over and over for as long as the shortest one lasts. */
@Composable
private fun LaidPlayers(layout: ClipLayout, playing: Boolean, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val uris = layout.clips.map { it?.uri }
    val players = uris.mapIndexed { i, uri ->
        key(i, uri) {
            val player = remember {
                uri?.let { ExoPlayer.Builder(context.applicationContext).build().apply { setMediaItem(MediaItem.fromUri(it)); volume = 0f; prepare() } }
            }
            DisposableEffect(Unit) { onDispose { player?.release() } }
            val sound = layout.clips[i]?.sound == true
            LaunchedEffect(player, sound) { player?.volume = if (sound) 1f else 0f }
            player
        }
    }
    val length by rememberUpdatedState(layout.lengthMs)
    var front by remember { mutableStateOf(true) }
    DisposableEffect(Unit) {
        val lifecycle = (context as? ComponentActivity)?.lifecycle
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) front = false else if (event == Lifecycle.Event.ON_START) front = true }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer) }
    }
    LaunchedEffect(uris, playing, front) {
        val all = players.filterNotNull()
        if (!playing || !front) { all.forEach { it.pause() }; return@LaunchedEffect }
        while (true) {
            // Starting together matters more than starting at once.
            all.forEach { it.pause(); it.seekTo(0) }
            while (all.any { it.playbackState != Player.STATE_READY && it.playbackState != Player.STATE_ENDED && it.playerError == null }) delay(30)
            all.forEach { it.play() }
            while (all.none { it.currentPosition >= length - 40 || it.playbackState == Player.STATE_ENDED }) delay(40)
        }
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalLaidPlayers provides players) { content() }
}

/** One clip in its place, framed the way it will be in the finished video. */
@Composable
private fun LaidVideo(i: Int, clip: LaidClip, cell: Cell) {
    val player = LocalLaidPlayers.current.getOrNull(i) ?: return
    val context = LocalContext.current
    var aspect by remember(player) { mutableFloatStateOf(clip.facts.aspect) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) { if (videoSize.width > 0 && videoSize.height > 0) aspect = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    val part = ClipLayout.frame(aspect, cell.aspect, clip.panX, clip.panY)
    AndroidView(
        factory = { TextureView(context).also { view -> view.contentDescription = "Clip ${i + 1}"; player.setVideoTextureView(view) } },
        update = { view ->
            fun fit() {
                val w = view.width.toFloat(); val h = view.height.toFloat()
                if (w <= 0f || h <= 0f) return
                // The view squeezes the whole picture into itself. This undoes that and shows only the framed part.
                val sx = 1f / (part.right - part.left); val sy = 1f / (part.bottom - part.top)
                view.setTransform(Matrix().apply { setScale(sx, sy); postTranslate(-part.left * w * sx, -part.top * h * sy) })
            }
            fit(); view.post { fit() }
        },
        onRelease = { player.clearVideoTextureView(it) },
        modifier = Modifier.fillMaxSize()
    )
}
