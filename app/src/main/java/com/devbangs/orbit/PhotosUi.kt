package com.devbangs.orbit

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private val Faint = OrbitBone.copy(alpha = OrbitAlpha.muted)
private val Quiet = OrbitBone.copy(alpha = OrbitAlpha.fill)
private val Corner = RoundedCornerShape(OrbitRadius.input)

/** What somebody chose with Android's own picker, which shows Orbit nothing but that. */
internal fun OrbitState.fromPhone(context: Context, uris: List<Uri>) {
    val app = context.applicationContext
    scope?.launch {
        // Asking what a file is can mean opening it.
        val chosen = withContext(Dispatchers.IO) { Chosen.of(uris.map { it to WatermarkCheck.isPhoto(app, it) }) }
        if (!createOpen) return@launch
        when (chosen) {
            null -> Unit
            is Chosen.No -> Notice.show(chosen.why)
            is Chosen.Video -> startEditing(chosen.uri)
            is Chosen.Photos -> bringPhotos(app, chosen.uris) { arrange(taken + it) }
        }
    }
}

/** Copies photos into Orbit one after another, so ten large ones don't need the memory of ten. */
internal fun OrbitState.bringPhotos(app: Context, uris: List<Uri>, then: (List<Photo>) -> Unit) {
    if (bringing > 0) return
    bringing = uris.size
    scope?.launch {
        var refused: String? = null
        val all = try {
            uris.mapNotNull { uri ->
                val mark = try { WatermarkCheck.scan(app, uri) as? WatermarkCheck.Result.Blocked } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
                if (mark != null) { refused = mark.why; null } else PhotoFiles.take(app, uri).also { if (it == null) refused = refused ?: "It may be too small." }
            }
        } finally { bringing = 0 }
        val left = uris.size - all.size
        if (left > 0) Notice.show(if (uris.size == 1) "That photo can't be used. $refused" else if (left == 1) "One photo can't be used. $refused" else "$left photos can't be used. $refused")
        // Create may have been closed while they were being read.
        if (all.isNotEmpty() && createOpen) then(all)
    }
}

/** Android's picker for up to [room] photos. It can't be asked for exactly one, so that has its own. */
@Composable
internal fun rememberPhotoPicker(room: Int, onPicked: (List<Uri>) -> Unit): () -> Unit {
    val done by rememberUpdatedState(onPicked)
    val many: ManagedActivityResultLauncher<PickVisualMediaRequest, List<Uri>> = rememberLauncherForActivityResult(remember(room) { ActivityResultContracts.PickMultipleVisualMedia(room.coerceAtLeast(2)) }) { done(it.take(room)) }
    val one = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { if (it != null) done(listOf(it)) }
    val request = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
    return { if (room >= 2) many.launch(request) else if (room == 1) one.launch(request) else Notice.show("${PhotoPost.MOST} photos is the most") }
}

/** Puts photos in order. Choosing another tool, or Next, turns them into a video. */
@Composable
internal fun PhotosScreen(state: OrbitState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val before = remember { state.photos }
    var post by remember { mutableStateOf(before ?: PhotoPost(emptyList())) }
    var open by remember { mutableStateOf<String?>(null) }
    var making by remember { mutableStateOf<Float?>(null) }
    var leaving by remember { mutableStateOf(false) }
    val add = rememberPhotoPicker(PhotoPost.MOST - post.photos.size) { uris -> state.bringPhotos(context.applicationContext, uris) { post = post.copy(photos = (post.photos + it).take(PhotoPost.MOST)) } }
    val replace = rememberPhotoPicker(1) { uris ->
        val old = post.photos.firstOrNull { it.id == open }
        if (old != null) state.bringPhotos(context.applicationContext, uris) { all -> post = post.with(all[0].copy(id = old.id, ms = old.ms)) }
    }
    fun back() {
        when {
            making != null -> Unit
            open != null -> open = null
            // There is a finished video to go back to, as it was.
            state.pickedVideo != null && post == before && state.openDraft != null -> state.leaveArranging(null)
            else -> leaving = true
        }
    }
    fun done(tool: EditTool?) {
        if (making != null || post.photos.isEmpty()) return
        if (post == before && state.pickedVideo != null) { state.leaveArranging(tool); return }
        val said = post
        making = 0f
        scope.launch {
            try {
                val file = VideoMaker.photos(context.applicationContext, said) { making = it }
                state.usePhotos(said, file, tool)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Notice.show("Couldn't put these photos together on this phone. They are still here.")
            }
            making = null
        }
    }
    BackHandler { back() }
    KeepAwake(making != null)
    PhotosPage(
        post, open, making, state.edit, busy = state.bringing > 0,
        onPost = { post = it; if (it.photos.none { p -> p.id == open }) open = null }, onOpen = { open = it },
        onAdd = add, onReplace = replace, onTool = ::done, onBack = ::back
    )
    if (leaving) AlertDialog(
        onDismissRequest = { leaving = false }, containerColor = OrbitVoid,
        title = { Text("Leave without posting?", color = OrbitBone, fontSize = OrbitType.section, fontWeight = FontWeight.Bold) },
        text = { Text("What you made here goes. Photos you took stay in your gallery.", color = Faint, fontSize = OrbitType.body) },
        confirmButton = { TextButton(onClick = { leaving = false; state.dropPicked() }) { Text("Leave", color = OrbitClay, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = { leaving = false }) { Text("Keep editing", color = OrbitBone, fontWeight = FontWeight.Bold) } }
    )
}

private enum class PhotoTask { Crop, Time }

@Composable
internal fun PhotosPage(
    post: PhotoPost, open: String?, making: Float?, edit: VideoEdit, busy: Boolean,
    onPost: (PhotoPost) -> Unit, onOpen: (String?) -> Unit, onAdd: () -> Unit, onReplace: () -> Unit, onTool: (EditTool?) -> Unit, onBack: () -> Unit
) {
    val context = LocalContext.current
    val reader = remember { PhotoReader(context.applicationContext, 1280) }
    var task by remember(open) { mutableStateOf(PhotoTask.Time) }
    val one = post.photos.firstOrNull { it.id == open }
    Column(Modifier.fillMaxSize().background(OrbitVoid).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(start = OrbitSpace.xxs, end = OrbitSpace.md), verticalAlignment = Alignment.CenterVertically) {
            OrbitIconButton(Ph.ArrowLeftBold, "Back", tint = OrbitBone, onClick = onBack)
            Spacer(Modifier.weight(1f))
            Text(formatScrubTime(post.totalMs), color = Faint, fontSize = OrbitType.label, fontWeight = FontWeight.SemiBold, style = OrbitType.tabular)
            Spacer(Modifier.width(OrbitSpace.md))
            OrbitButton("Next", Modifier.width(IntrinsicSize.Max), ButtonRole.Solid, enabled = making == null && !busy && post.photos.isNotEmpty()) { onTool(null) }
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = OrbitSpace.md, vertical = OrbitSpace.xs), contentAlignment = Alignment.Center) {
            if (one != null) StillPhoto(one, reader, task == PhotoTask.Crop) { onPost(post.with(it)) } else PlayingPhotos(post, reader, edit)
            if (making != null || busy) Text(
                if (making != null) "Putting your photos together ${(making * 100).toInt()}%" else "Getting your photos",
                color = OrbitBone, style = OrbitText.name.merge(OrbitType.tabular),
                modifier = Modifier.clip(RoundedCornerShape(OrbitRadius.pill)).background(OrbitVoid.copy(alpha = OrbitAlpha.cover)).padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.sm)
            )
        }
        if (one != null) OnePhoto(post, one, task, onTask = { task = it }, onPost = onPost, onReplace = onReplace, onDone = { onOpen(null) })
        else AllPhotos(post, onPost, onOpen, onAdd)
        Row(Modifier.fillMaxWidth().padding(horizontal = OrbitSpace.xs, vertical = OrbitSpace.xs)) {
            Tool(Ph.ImagesBold, "Photos", true) { onOpen(null) }
            Tool(Ph.CircleHalfBold, if (edit.look == Look.Original) "Looks" else edit.look.label, false) { onTool(EditTool.Looks) }
            Tool(Ph.TextTBold, "Text", false) { onTool(EditTool.Text) }
            Tool(Ph.StackBold, "Templates", false) { onTool(EditTool.Templates) }
            Tool(if (edit.track != null) Ph.MusicNotesBold else Ph.SpeakerHighBold, "Sound", false) { onTool(EditTool.Sound) }
            Tool(Ph.ImageBold, "Cover", false) { onTool(EditTool.Cover) }
        }
    }
}

private fun Modifier.stage() = fillMaxHeight().aspectRatio(PhotoPost.W / PhotoPost.H, matchHeightConstraintsFirst = true).clip(RoundedCornerShape(OrbitRadius.sheet))

/** Plays the photos as the finished video will, with the look and the words already on it. */
@Composable
private fun PlayingPhotos(post: PhotoPost, reader: PhotoReader, edit: VideoEdit) {
    var ms by remember { mutableLongStateOf(0L) }
    val now by rememberUpdatedState(post)
    // Read ahead, off the main thread. Until a photo is there, its place is Void.
    val ready = remember { androidx.compose.runtime.mutableStateMapOf<String, Bitmap>() }
    LaunchedEffect(post.photos.map { it.file }, post.indexAt(ms)) {
        val i = post.indexAt(ms); val near = listOf(i, (i + 1) % post.photos.size.coerceAtLeast(1)).mapNotNull { post.photos.getOrNull(it) }
        near.forEach { p -> if (p.file !in ready) withContext(Dispatchers.IO) { reader.get(p) }?.let { ready[p.file] = it } }
        ready.keys.retainAll(near.mapTo(HashSet()) { it.file })
    }
    LaunchedEffect(Unit) {
        var last = withFrameMillis { it }
        while (true) withFrameMillis { t -> ms = (ms + (t - last)).mod(now.totalMs.coerceAtLeast(1L)); last = t }
    }
    val tint = remember(edit.tint) { if (edit.tint === Tint.NONE) null else android.graphics.Paint().apply { colorFilter = android.graphics.ColorMatrixColorFilter(edit.tint.forScreen()) } }
    Canvas(Modifier.stage().semantics { contentDescription = "Your photos, playing" }) {
        if (post.photos.isEmpty()) return@Canvas
        val at = ms.coerceAtMost(post.totalMs - 1)
        drawIntoCanvas {
            val c = it.nativeCanvas
            if (tint != null) c.saveLayer(0f, 0f, size.width, size.height, tint)
            PhotoPainter.draw(c, size.width, size.height, post, at) { p -> ready[p.file] }
            if (tint != null) c.restore()
            TextPainter.draw(c, size.width, size.height, edit.said, at)
        }
    }
}

/** One photo at rest. While its part is being chosen it follows the fingers. A double tap shows all of it, or fills the screen. */
@Composable
private fun StillPhoto(photo: Photo, reader: PhotoReader, cropping: Boolean, onPhoto: (Photo) -> Unit) {
    val picture by produceState<Bitmap?>(null, photo.file) { value = withContext(Dispatchers.IO) { reader.get(photo) } }
    val now by rememberUpdatedState(photo)
    val change by rememberUpdatedState(onPhoto)
    Canvas(
        Modifier.stage()
            .then(if (cropping) Modifier.border(2.dp, OrbitBone, RoundedCornerShape(OrbitRadius.sheet)) else Modifier)
            .semantics { contentDescription = if (cropping) "Drag to move the photo, pinch to make it larger" else "The photo" }
            .pointerInput(cropping) {
                if (cropping) detectTransformGestures { middle, pan, pinch, _ ->
                    val w = size.width.toFloat(); val h = size.height.toFloat()
                    val was = now.place(w, h); val next = now.copy(zoom = (now.zoom * pinch).coerceIn(now.whole, Photo.MOST))
                    // The point under the fingers stays under them.
                    val fx = (middle.x - was.left) / was.width(); val fy = (middle.y - was.top) / was.height()
                    val s = maxOf(w / next.width, h / next.height) * next.zoom
                    change(next.copy(cx = fx - (middle.x + pan.x - w / 2) / (next.width * s), cy = fy - (middle.y + pan.y - h / 2) / (next.height * s)).settled())
                }
            }
            .pointerInput(cropping) { if (cropping) detectTapGestures(onDoubleTap = { change(now.copy(zoom = if (now.zoom < 0.999f) 1f else now.whole).settled()) }) }
    ) { drawIntoCanvas { PhotoPainter.still(it.nativeCanvas, size.width, size.height, photo, picture) } }
}

@Composable
private fun AllPhotos(post: PhotoPost, onPost: (PhotoPost) -> Unit, onOpen: (String) -> Unit, onAdd: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = OrbitSpace.xs)) {
        Text(
            if (post.photos.size > 1) "Tap to change one. Hold and drag to move it." else "Tap the photo to change it.",
            color = Faint, fontSize = OrbitType.label, modifier = Modifier.padding(horizontal = OrbitSpace.gutter).padding(bottom = OrbitSpace.sm)
        )
        PhotoStrip(post, onPost, onOpen, onAdd)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = OrbitSpace.gutter).heightIn(min = OrbitSpace.touch).noRippleToggleable(post.moving) { onPost(post.copy(moving = !post.moving)) },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Gentle movement", color = OrbitBone, style = OrbitText.body, modifier = Modifier.weight(1f))
            OrbitTheme(true) { OrbitSwitch(post.moving) }
        }
    }
}

@Composable
private fun PhotoStrip(post: PhotoPost, onPost: (PhotoPost) -> Unit, onOpen: (String) -> Unit, onAdd: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val step = with(LocalDensity.current) { (60.dp + OrbitSpace.xs).toPx() }
    val now by rememberUpdatedState(post)
    val change by rememberUpdatedState(onPost)
    var held by remember { mutableStateOf<String?>(null) }
    var by by remember { mutableFloatStateOf(0f) }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = OrbitSpace.gutter), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
        post.photos.forEachIndexed { i, photo ->
            key(photo.id) {
                val thumb by produceThumb(photo)
                Box(
                    Modifier.zIndex(if (held == photo.id) 1f else 0f)
                        .graphicsLayer { if (held == photo.id) { translationX = by; scaleX = 1.08f; scaleY = 1.08f } }
                        .size(60.dp, 80.dp).clip(Corner).background(Quiet)
                        .pointerInput(photo.id) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { held = photo.id; by = 0f; haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                                onDragEnd = { held = null; by = 0f }, onDragCancel = { held = null; by = 0f }
                            ) { e, d ->
                                e.consume(); by += d.x
                                val from = now.photos.indexOfFirst { it.id == photo.id }; val to = (from + (by / step).roundToInt()).coerceIn(0, now.photos.lastIndex)
                                // The others make room as it passes them, and it stays under the finger.
                                if (to != from) { change(now.moved(from, to)); by -= (to - from) * step; haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                            }
                        }
                        .noRippleClickable(role = Role.Button) { onOpen(photo.id) }
                        .semantics {
                            contentDescription = "Photo ${i + 1}, ${photo.ms / 1000} seconds"
                            customActions = listOfNotNull(
                                if (i > 0) CustomAccessibilityAction("Move earlier") { onPost(post.moved(i, i - 1)); true } else null,
                                if (i < post.photos.lastIndex) CustomAccessibilityAction("Move later") { onPost(post.moved(i, i + 1)); true } else null
                            )
                        }
                ) {
                    thumb?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    Text(
                        "${photo.ms / 1000}s", color = OrbitBone, style = OrbitText.micro.merge(OrbitType.tabular).copy(fontWeight = FontWeight.SemiBold),
                        modifier = Modifier.align(Alignment.BottomEnd).padding(OrbitSpace.xxs).clip(RoundedCornerShape(OrbitRadius.compact)).background(OrbitVoid.copy(alpha = OrbitAlpha.panel)).padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
        }
        if (post.photos.size < PhotoPost.MOST) Box(Modifier.size(60.dp, 80.dp).clip(Corner).background(Quiet).noRippleClickable(role = Role.Button, onClickLabel = "Add photos", onClick = onAdd), contentAlignment = Alignment.Center) {
            Icon(Ph.PlusBold, "Add photos", tint = OrbitBone, modifier = Modifier.size(OrbitIcon.bar))
        }
    }
}

@Composable
private fun produceThumb(photo: Photo) = LocalContext.current.applicationContext.let { app ->
    produceState<Bitmap?>(null, photo.file) { value = withContext(Dispatchers.IO) { PhotoFiles.read(app, photo, 240) } }
}

@Composable
private fun OnePhoto(post: PhotoPost, photo: Photo, task: PhotoTask, onTask: (PhotoTask) -> Unit, onPost: (PhotoPost) -> Unit, onReplace: () -> Unit, onDone: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = OrbitSpace.xs)) {
        Row(Modifier.fillMaxWidth().padding(start = OrbitSpace.gutter, end = OrbitSpace.xs), verticalAlignment = Alignment.CenterVertically) {
            Text("Photo ${post.photos.indexOf(photo) + 1} of ${post.photos.size}", color = Faint, fontSize = OrbitType.label, modifier = Modifier.weight(1f))
            OrbitButton("Done", role = ButtonRole.Plain, size = ButtonSize.Small, onClick = onDone)
        }
        val seconds = photo.ms / 1000
        Row(Modifier.fillMaxWidth().padding(horizontal = OrbitSpace.gutter), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
            Task(Ph.CropBold, "Crop", task == PhotoTask.Crop) { onTask(PhotoTask.Crop) }
            Task(Ph.TimerBold, if (seconds == 1) "1 second" else "$seconds seconds", task == PhotoTask.Time) { onTask(PhotoTask.Time) }
            Task(Ph.ArrowsClockwiseBold, "Replace", false, onReplace)
            // The last one can be replaced but not removed: there would be nothing left to post.
            if (post.photos.size > 1) Task(Ph.TrashBold, "Remove", false) { onPost(post.copy(photos = post.photos - photo)) }
        }
        Box(Modifier.fillMaxWidth().height(OrbitSpace.touch).padding(horizontal = OrbitSpace.gutter), contentAlignment = Alignment.CenterStart) {
            if (task == PhotoTask.Time) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)) {
                Text("${PhotoPost.LENGTHS.first}s", color = OrbitBone, fontSize = OrbitType.label, style = OrbitType.tabular)
                Bar(seconds.toFloat(), PhotoPost.LENGTHS.first.toFloat()..PhotoPost.LENGTHS.last.toFloat(), "How long this photo shows", Modifier.weight(1f)) { onPost(post.with(photo.copy(ms = it.roundToInt() * 1000))) }
                Text("${PhotoPost.LENGTHS.last}s", color = OrbitBone, fontSize = OrbitType.label, style = OrbitType.tabular)
            } else Text("Drag and pinch the photo. Double tap shows all of it.", color = Faint, fontSize = OrbitType.label)
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Task(icon: ImageVector, label: String, on: Boolean, onClick: () -> Unit) = Column(
    Modifier.weight(1f).heightIn(min = 64.dp).clip(Corner).background(Quiet).then(if (on) Modifier.border(2.dp, OrbitBone, Corner) else Modifier)
        .noRippleClickable(role = Role.Button, onClick = onClick).padding(vertical = OrbitSpace.xs),
    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
) {
    Icon(icon, null, tint = OrbitBone, modifier = Modifier.size(OrbitIcon.button))
    Text(label, color = OrbitBone, style = OrbitText.meta, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = OrbitSpace.xxs))
}
