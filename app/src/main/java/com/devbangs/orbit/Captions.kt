package com.devbangs.orbit

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** One line of what is said, and when. Times are in milliseconds. */
data class CaptionLine(val startMs: Long, val endMs: Long, val text: String)

internal object Captions {
    const val MAX_LINE = 120
    const val MAX_LINES = 400
    const val MAX_ALL = 10_000
    private const val SHORTEST = 400L

    /** Plain words on one line, no longer than people can read at a glance. */
    fun words(typed: String): String = typed.replace(Regex("\\s+"), " ").trim().take(MAX_LINE).trim()

    /** Long enough to read, for a line added without playing the part it belongs to. */
    fun reading(text: String): Long = (900L + 65L * text.length).coerceIn(1_200L, 6_000L)

    /**
     * In order and never two at once. When lines run into each other the earlier one gives way, but keeps enough time to
     * be seen. No line is ever dropped here.
     */
    fun tidy(lines: List<CaptionLine>): List<CaptionLine> {
        val out = ArrayList<CaptionLine>()
        for (line in lines.sortedBy { it.startMs }) {
            val before = out.lastOrNull()
            var start = line.startMs.coerceAtLeast(0L)
            if (before != null && before.endMs > start) {
                val end = maxOf(start, before.startMs + SHORTEST)
                out[out.lastIndex] = before.copy(endMs = end)
                start = end
            }
            out += CaptionLine(start, maxOf(line.endMs, start + SHORTEST), line.text)
        }
        return out
    }

    /** The lines as they go with what is posted: counted from its start, and only what is said inside it. */
    fun posted(lines: List<CaptionLine>, startMs: Long, keptMs: Long): List<CaptionLine> = tidy(lines).mapNotNull { line ->
        val from = maxOf(line.startMs - startMs, 0L); val to = minOf(line.endMs - startMs, keptMs)
        if (to - from < SHORTEST / 2) null else CaptionLine(from, to, line.text)
    }

    fun at(lines: List<CaptionLine>, ms: Long): CaptionLine? = lines.firstOrNull { ms >= it.startMs && ms < it.endMs }

    fun toJson(lines: List<CaptionLine>): JSONArray = JSONArray().also { all -> lines.forEach { all.put(JSONObject().put("s", it.startMs).put("e", it.endMs).put("t", it.text)) } }

    fun fromJson(all: JSONArray?): List<CaptionLine> = if (all == null) emptyList() else tidy((0 until all.length()).mapNotNull { all.optJSONObject(it) }.mapNotNull { o ->
        val text = words(o.optString("t")); val s = o.optLong("s", -1); val e = o.optLong("e", -1)
        if (text.isEmpty() || s < 0 || e <= s) null else CaptionLine(s, e, text)
    })

    /** Whether one more line, or a changed one, still fits what Orbit keeps. */
    fun fits(lines: List<CaptionLine>): Boolean = lines.size <= MAX_LINES && lines.sumOf { it.text.length } <= MAX_ALL
}

/** The words over a video, the same in the feed and while they are being written. */
@Composable
internal fun CaptionLabel(text: String, modifier: Modifier = Modifier) = Text(
    text, color = OrbitBone, fontSize = OrbitType.name, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
    modifier = modifier.clip(RoundedCornerShape(OrbitRadius.compact)).background(OrbitVoid.copy(alpha = OrbitAlpha.panel)).padding(horizontal = 10.dp, vertical = 5.dp)
)

/** Follows a playing video and shows what is being said. */
@Composable
internal fun CaptionOverlay(player: Player?, lines: List<CaptionLine>, modifier: Modifier = Modifier) {
    if (player == null || lines.isEmpty()) return
    var line by remember(lines) { mutableStateOf<CaptionLine?>(null) }
    LaunchedEffect(player, lines) {
        while (true) {
            line = Captions.at(lines, player.currentPosition)
            delay(90)
        }
    }
    line?.let { CaptionLabel(it.text, modifier) }
}

/**
 * Writing captions: play a bit, tap the field and the video waits, type what was said, add it. The line takes the time
 * from where playing began to where it stopped, so nobody has to set times by hand.
 */
@Composable
internal fun CaptionsScreen(uri: Uri, edit: VideoEdit, start: List<CaptionLine>, onDone: suspend (lines: List<CaptionLine>, lengthMs: Long) -> Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val facts by produceState<VideoFacts?>(null, uri) { value = if (uri.scheme == "http" || uri.scheme == "https") null else withContext(Dispatchers.IO) { videoFacts(context, uri) } }
    val player = rememberEditPlayer(uri, edit, silent = false, loop = false)
    var lines by remember { mutableStateOf(start) }
    var typed by remember { mutableStateOf("") }
    // The line being changed, or null while writing a new one.
    var changing by remember { mutableStateOf<CaptionLine?>(null) }
    var at by remember { mutableLongStateOf(edit.startMs) }
    var from by remember { mutableLongStateOf(edit.startMs) }
    var length by remember { mutableLongStateOf(0L) }
    var aspect by remember { mutableStateOf<Float?>(null) }
    var playing by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    LaunchedEffect(player) {
        while (true) {
            at = player.currentPosition
            playing = player.playWhenReady && player.playbackState != Player.STATE_ENDED
            if (player.duration > 0) length = player.duration
            player.videoSize.takeIf { it.width > 0 && it.height > 0 }?.let { aspect = it.width * it.pixelWidthHeightRatio / it.height }
            delay(50)
        }
    }
    val end = if (length > 0) edit.startMs + edit.keptMs(length) else 0L
    fun jump(ms: Long) { player.seekTo(ms); at = ms; from = ms }
    fun play() {
        if (player.playbackState == Player.STATE_ENDED || (end > 0 && player.currentPosition >= end - 120)) jump(edit.startMs) else from = player.currentPosition
        player.play()
    }
    fun save() {
        val text = Captions.words(typed)
        val old = changing
        if (text.isEmpty()) { if (old != null) { lines = lines - old; changing = null }; return }
        val now = player.currentPosition
        val line = when {
            old != null -> old.copy(text = text)
            now - from >= 500 -> CaptionLine(from, now, text)
            // Added without playing: it gets time to be read, inside the video even at its very end.
            else -> maxOf(edit.startMs, if (end > 0) minOf(now, end - Captions.reading(text)) else now).let { CaptionLine(it, it + Captions.reading(text), text) }
        }
        val next = Captions.tidy((if (old != null) lines - old else lines) + line)
        if (!Captions.fits(next)) { Notice.show("That's as much as Orbit can keep for one video"); return }
        lines = next
        typed = ""
        changing = null
        focus.clearFocus()
        if (old == null) play()
    }
    fun leave() { if (lines == start && typed.isBlank()) onClose() else leaving = true }
    BackHandler { leave() }
    CaptionsPage(
        lines, typed, changing, at, edit.startMs, end, playing, saving,
        preview = { modifier -> EditPreview(player, edit, aspect ?: facts?.aspect ?: (9f / 16f), modifier) },
        onTyped = { if (it.length <= Captions.MAX_LINE) typed = it }, onFocus = { player.pause() }, onSave = ::save,
        onPlay = { if (playing) player.pause() else play() }, onSeek = { player.pause(); jump(it) },
        onPick = { changing = it; typed = it.text; player.pause(); jump(it.startMs) },
        onDelete = { lines = lines - it; if (changing == it) { changing = null; typed = "" } },
        onDone = {
            if (typed.isNotBlank()) save()
            player.pause()
            saving = true
            scope.launch { if (!onDone(lines, length)) saving = false }
        },
        onClose = ::leave
    )
    if (leaving) AlertDialog(
        onDismissRequest = { leaving = false }, containerColor = OrbitVoid,
        title = { Text("Leave without these captions?", color = OrbitBone, fontSize = OrbitType.section, fontWeight = FontWeight.Bold) },
        text = { Text("What you wrote or changed here goes.", color = OrbitBone.copy(alpha = OrbitAlpha.muted), fontSize = OrbitType.body) },
        confirmButton = { TextButton(onClick = { leaving = false; onClose() }) { Text("Leave", color = OrbitClay, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = { leaving = false }) { Text("Keep writing", color = OrbitBone, fontWeight = FontWeight.Bold) } }
    )
}

/** The same screen for a video that is already posted. Saving goes straight to the server. */
@Composable
internal fun PostedCaptionsScreen(state: OrbitState, post: FeedPost) {
    val context = LocalContext.current
    val id = post.id
    val url = post.videoUrl
    fun close() { state.startKey = post.key; state.captioning = null }
    if (id == null || url == null) { LaunchedEffect(post) { close() }; return }
    CaptionsScreen(Uri.parse(url), VideoEdit(), post.captions, onDone = { lines, length ->
        val saved = SupabaseApi.setCaptions(context, id, if (length > 0) Captions.posted(lines, 0, length) else lines)
        if (saved == null) Notice.show("Couldn't save the captions. Check your connection and try again.")
        else {
            state.replacePost(saved)
            Notice.show(if (lines.isEmpty()) "Captions removed" else "Captions saved")
            close()
        }
        saved != null
    }, onClose = ::close)
}

@Composable
internal fun CaptionsPage(
    lines: List<CaptionLine>, typed: String, changing: CaptionLine?, at: Long, startMs: Long, endMs: Long, playing: Boolean, saving: Boolean,
    preview: @Composable (Modifier) -> Unit, onTyped: (String) -> Unit, onFocus: () -> Unit, onSave: () -> Unit, onPlay: () -> Unit, onSeek: (Long) -> Unit,
    onPick: (CaptionLine) -> Unit, onDelete: (CaptionLine) -> Unit, onDone: () -> Unit, onClose: () -> Unit
) {
    val faint = OrbitBone.copy(alpha = OrbitAlpha.muted)
    // With the keyboard up there is only room for the video and the line being written.
    val keyboard = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    Column(Modifier.fillMaxSize().background(OrbitVoid).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(start = OrbitSpace.xxs, end = OrbitSpace.md), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(OrbitSpace.touch).noRippleClickable(role = Role.Button, onClick = onClose), contentAlignment = Alignment.Center) {
                Icon(Ph.ArrowLeftBold, "Back", tint = OrbitBone, modifier = Modifier.size(24.dp))
            }
            Text("Captions", color = OrbitBone, fontSize = OrbitType.section, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Box(
                Modifier.height(40.dp).clip(RoundedCornerShape(OrbitRadius.pill)).background(if (saving) OrbitBone.copy(alpha = OrbitAlpha.line) else OrbitBone)
                    .noRippleClickable(enabled = !saving, role = Role.Button, onClick = onDone).padding(horizontal = OrbitSpace.lg),
                contentAlignment = Alignment.Center
            ) { Text(if (saving) "Saving" else "Done", color = if (saving) faint else OrbitVoid, fontSize = OrbitType.body, fontWeight = FontWeight.Bold) }
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = OrbitSpace.md), contentAlignment = Alignment.Center) {
            Box {
                preview(Modifier.clip(RoundedCornerShape(OrbitRadius.sheet)))
                // What people will see at this moment, with the line being written in its place. It stays on the picture.
                val shown = typed.ifBlank { Captions.at(lines, at)?.text.orEmpty() }
                if (shown.isNotBlank()) Box(Modifier.matchParentSize().padding(OrbitSpace.sm), contentAlignment = Alignment.BottomCenter) { CaptionLabel(shown) }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = OrbitSpace.xs), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(OrbitSpace.touch).noRippleClickable(role = Role.Button, onClick = onPlay), contentAlignment = Alignment.Center) {
                Icon(if (playing) Ph.PauseFill else Ph.PlayFill, if (playing) "Pause" else "Play", tint = OrbitBone, modifier = Modifier.size(22.dp))
            }
            val range = startMs.toFloat()..maxOf(endMs, startMs + 1).toFloat()
            Bar(at.toFloat().coerceIn(range), range, "Place in the video", Modifier.weight(1f)) { onSeek(it.toLong()) }
            Text(formatScrubTime((at - startMs).coerceAtLeast(0)), color = OrbitBone, fontSize = OrbitType.label, fontWeight = FontWeight.SemiBold, style = OrbitType.tabular, modifier = Modifier.width(52.dp).padding(start = OrbitSpace.xs))
        }
        if (!keyboard) {
            if (lines.isEmpty()) Text(
                "Play a few words, then type what was said. Each line keeps the time you played.", color = faint, fontSize = OrbitType.label,
                modifier = Modifier.padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.sm)
            ) else {
                val now = lines.indexOfLast { it.startMs <= at }.coerceAtLeast(0)
                val list = rememberLazyListState()
                LaunchedEffect(now, lines.size) { if (!list.isScrollInProgress) list.animateScrollToItem(maxOf(0, now - 1)) }
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 152.dp), state = list) {
                    itemsIndexed(lines) { i, line ->
                        val on = line == changing || (changing == null && i == now && at < line.endMs)
                        Row(Modifier.fillMaxWidth().heightIn(min = OrbitSpace.touch).noRippleClickable(onClickLabel = "Change this line", role = Role.Button) { onPick(line) }.padding(start = OrbitSpace.gutter), verticalAlignment = Alignment.CenterVertically) {
                            Text(formatScrubTime((line.startMs - startMs).coerceAtLeast(0)), color = faint, fontSize = OrbitType.label, style = OrbitType.tabular, modifier = Modifier.width(52.dp))
                            Text(line.text, color = if (on) OrbitBone else OrbitBone.copy(alpha = OrbitAlpha.muted), fontSize = OrbitType.body, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(vertical = OrbitSpace.xxs))
                            Box(Modifier.size(OrbitSpace.touch).noRippleClickable(role = Role.Button) { onDelete(line) }, contentAlignment = Alignment.Center) {
                                Icon(Ph.TrashBold, "Delete this line", tint = faint, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = OrbitSpace.md, vertical = OrbitSpace.xs), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs), verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(
                typed, onTyped, enabled = !saving, cursorBrush = SolidColor(OrbitBone), singleLine = true,
                textStyle = TextStyle(color = OrbitBone, fontSize = OrbitType.name, fontWeight = FontWeight.Medium),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { onSave() }),
                modifier = Modifier.weight(1f).onFocusChanged { if (it.isFocused) onFocus() },
                decorationBox = { field ->
                    Box(Modifier.fillMaxWidth().height(OrbitSpace.touch).clip(RoundedCornerShape(OrbitRadius.input)).background(OrbitBone.copy(alpha = OrbitAlpha.fill)).padding(horizontal = 14.dp), contentAlignment = Alignment.CenterStart) {
                        if (typed.isEmpty()) Text("Type what was said", color = faint, fontSize = OrbitType.name)
                        field()
                    }
                }
            )
            val ready = typed.isNotBlank() && !saving
            Box(
                Modifier.height(OrbitSpace.touch).clip(RoundedCornerShape(OrbitRadius.input)).background(if (ready) OrbitBone else OrbitBone.copy(alpha = OrbitAlpha.fill))
                    .noRippleClickable(enabled = ready, role = Role.Button, onClick = onSave).padding(horizontal = OrbitSpace.md),
                contentAlignment = Alignment.Center
            ) { Text(if (changing != null) "Save" else "Add", color = if (ready) OrbitVoid else faint, fontSize = OrbitType.body, fontWeight = FontWeight.Bold) }
        }
        Spacer(Modifier.height(OrbitSpace.xxs))
    }
}
