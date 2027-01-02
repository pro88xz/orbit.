package com.devbangs.orbit

import androidx.core.content.FileProvider
import java.io.File
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class PostSheet { Visibility, Topic, Share, Original }

/**
 * New video: preview, caption, visibility, and Post. Follows Light / Dark with one white or black surface.
 */
@Composable
internal fun PostVideoScreen(state: OrbitState, uri: Uri) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val c = OrbitTheme.colors
    val draft = remember { state.openDraft }
    var caption by state::postCaption
    var progress by remember { mutableStateOf<Float?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var muted by remember { mutableStateOf(true) }
    var visibility by state::postVisibility
    val edit = state.edit
    // Made while the caption is being written, and thrown away if someone goes back to change something.
    val made = remember(uri, edit.forFile) { MadeVideo(state.scope ?: scope, context.applicationContext, uri, edit.forFile) }
    DisposableEffect(made) { onDispose { made.discard() } }
    var waiting by remember { mutableStateOf(false) }
    var shareAfter by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf<PostSheet?>(null) }
    val uploading = progress != null
    KeepAwake(waiting || uploading)
    val handle = remember { deviceHandle(context) }
    val captionFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { picked ->
        if (picked != null && progress == null && !waiting) state.startEditing(picked)
    }
    val info by produceState<VideoFacts?>(null, uri) { value = withContext(Dispatchers.IO) { videoFacts(context, uri) } }
    // Orbit made a text post itself, so there is nobody else's mark to look for and nothing to be blurry.
    val fromWords = state.words != null
    val soundless = (fromWords || state.fromPhotos) && edit.track == null
    val scan by produceState<WatermarkCheck.Result?>(null, uri) {
        value = if (fromWords) WatermarkCheck.Result.Clear else try {
            WatermarkCheck.scan(context, uri)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            WatermarkCheck.Result.Clear
        }
    }
    val quality by produceState<String?>(null, uri) {
        // Photos were measured when they were chosen.
        value = if (fromWords || state.fromPhotos) "" else try {
            QualityCheck.problem(context, uri)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            ""
        }
    }
    val scanning = scan == null || quality == null
    val blockedBrand = (scan as? WatermarkCheck.Result.Blocked)?.brand
    val canPost = scan is WatermarkCheck.Result.Clear && quality == ""

    val player = rememberEditPlayer(uri, edit, silent = muted)

    fun insertToken(token: String) {
        if (uploading) return
        caption = (caption + token).take(2200)
        captionFocus.requestFocus()
        keyboard?.show()
    }

    fun saveDraft() {
        if (saving) return
        saving = true
        scope.launch {
            val saved = Drafts.save(context, draft, uri, caption.trim(), visibility, edit, state.words, state.postTopic, state.postAiMade, state.photos)
            saving = false
            if (saved == null) {
                Notice.show("Couldn't save this draft. Your phone may be out of space.")
                return@launch
            }
            closeCreate(state)
            Notice.show("Saved to drafts")
        }
    }

    fun shareLocal() {
        scope.launch {
            waiting = true
            val ready = made.ready()
            waiting = false
            if (ready == null) {
                Notice.show("Couldn't make this video on this phone")
                return@launch
            }
            val send = Intent(Intent.ACTION_SEND).apply {
                type = videoMime(context.contentResolver, ready)
                // Another app may not open Orbit's own files directly, so they go out through a one-time pass.
                putExtra(
                    Intent.EXTRA_STREAM,
                    if (ready.scheme == "file") FileProvider.getUriForFile(context, "${context.packageName}.files", File(ready.path.orEmpty())) else ready
                )
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(send, "Share video").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun publish() {
        if (uploading || waiting || !canPost) return
        if (Auth.email(context) == null) {
            error = "Sign in to share a video."
            return
        }
        error = null
        waiting = true
        scope.launch {
            val ready = made.ready()
            waiting = false
            if (ready == null) {
                error = "Couldn't make this video on this phone. Try again, or go back and change less."
                return@launch
            }
            progress = 0f
            try {
                val privacy = SupabaseApi.loadPrivacy(context)
                val hash = if (privacy?.nearbyOptIn == true) coarseGeohash(context) else null
                val meta = withContext(Dispatchers.IO) { videoFacts(context, ready) }
                val original = withContext(Dispatchers.IO) { videoFacts(context, uri) }.durationMs
                val post = SupabaseApi.publishVideo(
                    context = context,
                    resolver = context.contentResolver,
                    uri = ready,
                    caption = caption.trim(),
                    width = meta.width,
                    height = meta.height,
                    durationMs = meta.durationMs,
                    watermarkClear = scan is WatermarkCheck.Result.Clear,
                    qualityOk = quality == "",
                    geohash = hash,
                    region = null,
                    visibility = visibility,
                    coverMs = edit.coverInPost(original),
                    captions = Captions.posted(edit.captions, edit.startMs, edit.keptMs(original)).map { l -> edit.bend?.let { l.copy(startMs = it.shownAt(l.startMs), endMs = it.shownAt(l.endMs)) } ?: l },
                    topic = state.postTopic,
                    aiMade = state.postAiMade
                ) { progress = it }
                if (visibility == "public") {
                    state.posts = listOf(post) + state.posts.filter { it.key != post.key }
                }
                state.yourOrbitPosts = listOf(post) + state.yourOrbitPosts.filter { it.key != post.key }
                Notice.show(
                    when (visibility) {
                        "friends" -> "Posted for Friends"
                        "orbit" -> "Saved to Your Orbit"
                        else -> "Your video is live"
                    }
                )
                if (shareAfter) {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, MediaAccess.shareable(post.videoUrl) ?: "On Orbit, by ${post.handle}")
                    }
                    context.startActivity(Intent.createChooser(send, "Share video").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                state.tab = if (visibility == "orbit") 3 else 0
                state.feed = 0
                draft?.let { Drafts.delete(context, it) }
                closeCreate(state)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = (e as? UploadException)?.message ?: "Couldn't upload. Check your connection and try again."
                progress = null
            }
        }
    }

    val visTitle = when (visibility) {
        "friends" -> "Friends"
        "orbit" -> "Your Orbit"
        else -> "Public"
    }
    val visSub = when (visibility) {
        "friends" -> "Only mutual friends can watch"
        "orbit" -> "Only you can see this"
        else -> "Anyone can watch"
    }

    Box(Modifier.fillMaxSize().background(c.bg)) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()
        ) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).height(44.dp)) {
                Icon(
                    Ph.ArrowLeftBold, "Back", tint = c.ink,
                    modifier = Modifier.align(Alignment.CenterStart).size(28.dp).noRippleClickable { state.backFromPost() }
                )
                Text(
                    if (fromWords) "New text post" else if (state.fromPhotos) "New photo post" else "New video", color = c.ink, fontSize = OrbitType.title, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(
                        Modifier.width(116.dp).height(178.dp).clip(RoundedCornerShape(OrbitRadius.input)).background(OrbitVoid)
                            .noRippleClickable(enabled = !soundless) { muted = !muted }
                    ) {
                        EditPreview(player, edit, info?.aspect ?: (9f / 16f), Modifier.align(Alignment.Center))
                        if (!soundless) Box(
                            Modifier.align(Alignment.BottomStart).padding(8.dp).size(28.dp).clip(CircleShape)
                                .background(OrbitVoid.copy(alpha = OrbitAlpha.control)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                if (muted) Ph.SpeakerSlashBold else Ph.SpeakerHighBold,
                                if (muted) "Sound off" else "Sound on",
                                tint = OrbitBone, modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    Column(Modifier.weight(1f).height(178.dp), verticalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier.size(26.dp).clip(CircleShape).background(c.bg)
                                        .border(1.dp, c.line, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(handle.take(1).uppercase(), color = c.ink, fontSize = OrbitType.micro, fontWeight = FontWeight.Bold)
                                    AvatarPhoto(handle, Modifier.fillMaxSize().clip(CircleShape))
                                }
                                Spacer(Modifier.width(8.dp))
                                Text("Creating as", color = c.muted, fontSize = OrbitType.label)
                            }
                            Text(
                                handle, color = c.ink, fontSize = OrbitType.name, fontWeight = FontWeight.Bold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                            val meta = buildList {
                                info?.durationMs?.takeIf { it > 0 }?.let { add(formatPublishDuration(edit.postMs(it))) }
                                info?.takeIf { it.bytes > 0 && !MakeRules.mustMake(edit, it) }?.let { add("%.1f MB".format(it.bytes / 1_048_576.0)) }
                            }.joinToString(" · ")
                            if (meta.isNotBlank()) {
                                Text(
                                    meta, color = c.muted, fontSize = OrbitType.label,
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                    modifier = Modifier.padding(top = 8.dp)
                                )
                            }
                            Text(
                                if (soundless) "Tap Edit to add a sound or a look." else "Tap the video to turn sound on or off.",
                                color = c.muted, fontSize = OrbitType.label, maxLines = 2,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                            PostActions(state, enabled = !uploading && !waiting) { pickVideo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) }
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))
                Column(
                    Modifier.fillMaxWidth().heightIn(min = 148.dp)
                        .clip(RoundedCornerShape(OrbitRadius.input)).background(c.bg)
                        .border(1.dp, c.line, RoundedCornerShape(OrbitRadius.input))
                        .padding(14.dp)
                ) {
                    BasicTextField(
                        value = caption,
                        onValueChange = { if (!uploading) caption = it.take(2200) },
                        enabled = !uploading,
                        textStyle = TextStyle(color = c.ink, fontSize = OrbitType.body),
                        cursorBrush = SolidColor(c.ink),
                        modifier = Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(min = 84.dp).focusRequester(captionFocus),
                        decorationBox = { field ->
                            Box {
                                if (caption.isEmpty()) {
                                    Text(if (fromWords) "Add a caption if you like" else if (state.fromPhotos) "Say something about your photos..." else "Say something about your video...", color = c.muted, fontSize = OrbitType.body)
                                }
                                field()
                            }
                        }
                    )
                    Row(
                        Modifier.fillMaxWidth().padding(top = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CaptionPill("@ mention") { insertToken("@") }
                        Spacer(Modifier.width(8.dp))
                        CaptionPill("# Hashtags") { insertToken("#") }
                        Spacer(Modifier.weight(1f))
                        Text(
                            "${caption.length}/2200", color = c.muted, fontSize = OrbitType.meta,
                            style = TextStyle(fontFeatureSettings = "tnum")
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                SettingsPostRow(Ph.GlobeBold, visTitle, visSub) { sheet = PostSheet.Visibility }
                Hairline()
                AboutRows(state, enabled = !uploading) { sheet = PostSheet.Topic }
                if (!fromWords && !state.fromPhotos) {
                    val lines = edit.captions.size
                    SettingsPostRow(Ph.SubtitlesBold, "Captions", when (lines) { 0 -> "For people watching without sound"; 1 -> "1 line"; else -> "$lines lines" }) { if (!uploading && !waiting) state.captionsOpen = true }
                    Hairline()
                }
                SettingsPostRow(Ph.ShareNetworkBold, "Share", "Send to people or other apps") { sheet = PostSheet.Share }
                Hairline()
                SettingsPostRow(Ph.SealCheckBold, "Original only", "No other app watermarks") { sheet = PostSheet.Original }
                if (scanning) {
                    Text("Checking your video…", color = c.muted, fontSize = OrbitType.label, modifier = Modifier.padding(top = 12.dp))
                }
                blockedBrand?.let { brand ->
                    Text(
                        "This video looks like it was exported from $brand. Orbit only accepts original uploads, so this file can't be shared. Choose another one.",
                        color = OrbitClay, fontSize = OrbitType.label, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 12.dp)
                    )
                }
                quality?.takeIf { it.isNotEmpty() }?.let {
                    Text(it, color = OrbitClay, fontSize = OrbitType.label, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp))
                }
                error?.let {
                    Text(it, color = OrbitClay, fontSize = OrbitType.label, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp))
                }
                Spacer(Modifier.height(16.dp))
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                progress?.let { p ->
                    LinearProgressIndicator(
                        progress = { p },
                        modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(OrbitRadius.pill)),
                        color = OrbitSignal,
                        trackColor = c.line
                    )
                    Spacer(Modifier.height(10.dp))
                }
                OrbitButton(
                    when {
                        waiting -> made.progress?.let { "Making your video ${(it * 100).toInt()}%" } ?: "Getting it ready"
                        progress == null && scanning -> "Checking video"
                        progress == null && !canPost -> "Can't share this video"
                        progress == null -> if (error != null) "Try again" else "Post"
                        progress!! < 1f -> "Uploading ${(progress!! * 100).toInt()}%"
                        else -> "Going live"
                    },
                    Modifier.column(OrbitFrame.buttonMax).align(Alignment.CenterHorizontally), ButtonRole.Signal, ButtonSize.Large, enabled = canPost && !uploading && !waiting
                ) { publish() }
                Text(
                    when { saving -> "Saving"; draft != null -> "Save changes to draft"; else -> "Save draft" },
                    color = c.ink, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                        .noRippleClickable(enabled = !uploading && !saving && !waiting) { saveDraft() }
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                )
            }
        }
        when (sheet) {
            PostSheet.Visibility -> ChoiceSheet(
                "Who can watch",
                listOf(
                    "public" to "Public · Anyone can watch",
                    "friends" to "Friends · Only mutual friends can watch",
                    "orbit" to "Your Orbit · Only you can see this"
                ),
                visibility
            ) { visibility = it; sheet = null }
            PostSheet.Topic -> TopicSheet(state) { sheet = null }
            PostSheet.Share -> ShareSheet(shareAfter, { shareAfter = it }, { shareLocal() }) { sheet = null }
            PostSheet.Original -> MessageSheet(
                "Original only",
                "Orbit is for original videos. Clips with another app's watermark, like TikTok's, can't be posted."
            ) { sheet = null }
            null -> Unit
        }
    }
}

/** What the video is about. Kept out of the screen above, which is as big as Android lets one function be. */
@Composable
private fun AboutRows(state: OrbitState, enabled: Boolean, onTopic: () -> Unit) {
    val guess = remember(state.postCaption) { Topic.fromTags(state.postCaption) }
    val about = when {
        state.postTopic == Topic.NONE -> "No topic"
        state.postTopic != null -> Topic.of(state.postTopic)?.label
        guess != null -> "${guess.label}, from your hashtags"
        else -> null
    }
    SettingsPostRow(Ph.SquaresFourBold, "Topic", about ?: "Helps the right people find it") { if (enabled) onTopic() }
    Hairline()
    SettingsPostRow(Ph.RobotBold, "AI-made", "Made, or mostly changed, with AI", on = state.postAiMade) { if (enabled) state.postAiMade = !state.postAiMade }
    Hairline()
}

@Composable
private fun TopicSheet(state: OrbitState, onClose: () -> Unit) {
    val shown = state.postTopic ?: Topic.fromTags(state.postCaption)?.id ?: Topic.NONE
    ChoiceSheet("Topic", listOf(Topic.NONE to "No topic") + Topic.entries.map { it.id to it.label }, shown) {
        // Closing the sheet hands back what was already there, and that isn't a choice.
        if (it != shown) state.postTopic = it
        onClose()
    }
}

/** What can still be changed. Kept out of the screen above, which is as big as Android lets one function be. */
@Composable
private fun PostActions(state: OrbitState, enabled: Boolean, onChange: () -> Unit) {
    if (state.words != null) PostAction(Ph.TextTBold, "Words", enabled) { state.writingPost = true }
    if (state.photos != null) PostAction(Ph.ImagesBold, "Photos", enabled) { state.arranging = true }
    PostAction(Ph.PencilSimpleLineBold, "Edit", enabled) { state.firstTool = null; state.editing = true }
    if (state.words == null && state.photos == null) PostAction(Ph.ArrowClockwiseBold, "Change", enabled, onChange)
}

@Composable
private fun PostAction(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    val c = OrbitTheme.colors
    Row(Modifier.heightIn(min = 44.dp).noRippleClickable(enabled = enabled, onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = c.ink, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = c.ink, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun CaptionPill(label: String, onClick: () -> Unit) {
    val c = OrbitTheme.colors
    Text(
        label, color = c.ink, fontSize = OrbitType.label, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(OrbitRadius.compact)).background(c.bg)
            .border(1.dp, c.line, RoundedCornerShape(OrbitRadius.compact))
            .noRippleClickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    )
}

@Composable
private fun SettingsPostRow(icon: ImageVector, title: String, subtitle: String, on: Boolean? = null, onClick: () -> Unit) {
    val c = OrbitTheme.colors
    Row(
        (if (on == null) Modifier.fillMaxWidth().noRippleClickable(onClick = onClick) else Modifier.fillMaxWidth().noRippleToggleable(on, onClick)).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(36.dp).clip(CircleShape).background(c.bg).border(1.dp, c.line, CircleShape),
            contentAlignment = Alignment.Center
        ) { Icon(icon, title, tint = c.ink, modifier = Modifier.size(18.dp)) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = c.ink, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = c.muted, fontSize = OrbitType.label)
        }
        if (on == null) Icon(Ph.CaretRightBold, null, tint = c.muted, modifier = Modifier.size(22.dp)) else OrbitSwitch(on)
    }
}

@Composable
private fun Hairline() {
    Box(Modifier.fillMaxWidth().height(0.5.dp).background(OrbitTheme.colors.line))
}

@Composable
private fun SheetScaffold(title: String, onClose: () -> Unit, content: @Composable () -> Unit) {
    val c = OrbitTheme.colors
    Box(
        Modifier.fillMaxSize().background(OrbitVoid.copy(alpha = OrbitAlpha.control)).noRippleClickable(onClick = onClose),
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = OrbitRadius.sheet, topEnd = OrbitRadius.sheet))
                .background(c.bg).border(1.dp, c.line, RoundedCornerShape(topStart = OrbitRadius.sheet, topEnd = OrbitRadius.sheet))
                .noRippleClickable {}
                .navigationBarsPadding()
                .padding(20.dp)
        ) {
            Text(title, color = c.ink, fontSize = OrbitType.section, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(14.dp))
            content()
        }
    }
}

@Composable
private fun ChoiceSheet(title: String, options: List<Pair<String, String>>, selected: String, onPick: (String) -> Unit) {
    val c = OrbitTheme.colors
    SheetScaffold(title, onClose = { onPick(selected) }) {
        Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
            options.forEach { (id, label) ->
                Text(
                    label, color = c.ink, fontSize = OrbitType.body,
                    fontWeight = if (id == selected) FontWeight.Bold else FontWeight.Medium,
                    modifier = Modifier.fillMaxWidth().noRippleClickable { onPick(id) }.padding(vertical = 12.dp)
                )
            }
        }
    }
}

@Composable
private fun ShareSheet(shareAfter: Boolean, onToggle: (Boolean) -> Unit, onShareNow: () -> Unit, onClose: () -> Unit) {
    val c = OrbitTheme.colors
    SheetScaffold("Share", onClose) {
        Text(
            if (shareAfter) "Share after posting is on" else "Share after posting is off",
            color = c.ink, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.fillMaxWidth().noRippleClickable { onToggle(!shareAfter) }.padding(vertical = 10.dp)
        )
        Text(
            "Share this video now", color = c.ink, fontSize = OrbitType.body,
            modifier = Modifier.fillMaxWidth().noRippleClickable { onShareNow(); onClose() }.padding(vertical = 10.dp)
        )
    }
}

@Composable
private fun MessageSheet(title: String, body: String, onClose: () -> Unit) {
    val c = OrbitTheme.colors
    SheetScaffold(title, onClose) {
        Text(body, color = c.muted, fontSize = OrbitType.body)
        Spacer(Modifier.height(16.dp))
        Box(
            Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(OrbitRadius.pill)).background(c.accent)
                .noRippleClickable(onClick = onClose),
            contentAlignment = Alignment.Center
        ) { Text("Got it", color = c.onAccent, fontWeight = FontWeight.Bold) }
    }
}

private fun formatPublishDuration(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(total / 60, total % 60)
}
