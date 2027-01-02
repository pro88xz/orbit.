package com.devbangs.orbit

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** A video someone means to finish later. [owner] is the account it was made on, or blank when signed out. */
internal data class Draft(
    val id: String, val fileName: String, val caption: String, val visibility: String, val savedAt: Long, val owner: String,
    val edit: VideoEdit = VideoEdit(),
    /** Set when the video is a text post, so its words can still be changed. */
    val words: TextPost? = null,
    val topic: String? = null,
    val aiMade: Boolean = false,
    /** Set when the video was made from photos, so they can still be changed. */
    val photos: PhotoPost? = null,
    /** Recorded with Orbit's camera. */
    val recorded: Boolean = false
)

/**
 * Drafts keep their own copy of the video. The address a gallery hands out stops working once Orbit is closed,
 * so remembering only that left drafts that could never be opened again.
 */
internal object Drafts {
    private const val KEY = "drafts"
    private const val OLD_KEY = "video_drafts"

    private fun prefs(c: Context) = c.getSharedPreferences("orbit", Context.MODE_PRIVATE)
    private fun folder(c: Context) = File(c.filesDir, "drafts").apply { mkdirs() }
    private fun me(c: Context) = Session.userId(c).orEmpty()
    fun file(c: Context, draft: Draft) = File(folder(c), draft.fileName)

    fun encode(drafts: List<Draft>): String = JSONArray().apply {
        drafts.forEach {
            put(
                JSONObject().put("id", it.id).put("file", it.fileName).put("caption", it.caption)
                    .put("visibility", it.visibility).put("saved_at", it.savedAt).put("owner", it.owner).put("edit", it.edit.encode()).put("words", it.words?.encode())
                    .put("topic", it.topic).put("ai", it.aiMade).put("photos", it.photos?.encode()).put("recorded", it.recorded)
            )
        }
    }.toString()

    /** One damaged entry never costs someone the others. */
    fun decode(raw: String?): List<Draft> {
        val all = runCatching { JSONArray(raw ?: "[]") }.getOrNull() ?: return emptyList()
        return (0 until all.length()).mapNotNull { i ->
            runCatching {
                val o = all.getJSONObject(i)
                Draft(
                    o.getString("id"), o.getString("file").also { require('/' !in it) }, o.optString("caption"),
                    o.optString("visibility").takeIf { it in listOf("public", "friends", "orbit") } ?: "public",
                    o.optLong("saved_at"), o.optString("owner"), VideoEdit.decode(o.optString("edit")), TextPost.decode(o.optString("words")),
                    o.optString("topic").takeIf { it == Topic.NONE || Topic.of(it) != null }, o.optBoolean("ai"), PhotoPost.decode(o.optString("photos")), o.optBoolean("recorded")
                )
            }.getOrNull()
        }
    }

    /** Someone else signing in on this phone doesn't see them. */
    fun visibleTo(drafts: List<Draft>, user: String): List<Draft> =
        drafts.filter { it.owner.isBlank() || it.owner == user }.sortedByDescending { it.savedAt }

    fun list(c: Context): List<Draft> = visibleTo(decode(prefs(c).getString(KEY, null)), me(c)).filter { file(c, it).isFile }

    private fun write(c: Context, drafts: List<Draft>) = prefs(c).edit().putString(KEY, encode(drafts)).apply()

    /** Saves a new draft, or the new state of [editing]. Null when the video couldn't be copied; nothing changes then. */
    suspend fun save(c: Context, editing: Draft?, video: Uri, caption: String, visibility: String, edit: VideoEdit = VideoEdit(), words: TextPost? = null, topic: String? = null, aiMade: Boolean = false, photos: PhotoPost? = null, recorded: Boolean = false): Draft? = withContext(Dispatchers.IO) {
        val kept = editing?.takeIf { Uri.fromFile(file(c, it)) == video }
        val name = kept?.fileName ?: copyIn(c, video) ?: return@withContext null
        val draft = Draft(editing?.id ?: UUID.randomUUID().toString(), name, caption, visibility, System.currentTimeMillis(), me(c), edit, words, topic, aiMade, photos, recorded)
        write(c, decode(prefs(c).getString(KEY, null)).filter { it.id != draft.id } + draft)
        if (editing != null && kept == null) file(c, editing).delete()
        draft
    }

    private fun copyIn(c: Context, video: Uri): String? {
        val name = "${UUID.randomUUID()}.${extensionFor(videoMime(c.contentResolver, video))}"
        val target = File(folder(c), name)
        val copied = runCatching {
            c.contentResolver.openInputStream(video)?.use { from -> target.outputStream().use { from.copyTo(it) } } ?: 0L
        }.getOrDefault(0L)
        if (copied > 0L) return name
        target.delete()
        return null
    }

    fun delete(c: Context, draft: Draft) {
        write(c, decode(prefs(c).getString(KEY, null)).filter { it.id != draft.id })
        file(c, draft).delete()
    }

    /** Names of the added sounds that any draft on this phone still needs, whoever it belongs to. */
    fun everySound(c: Context): Set<String> = decode(prefs(c).getString(KEY, null)).flatMap { listOfNotNull(it.edit.track?.file, it.edit.sync?.song?.file) }.toSet()

    /** Names of the photos that any draft on this phone still needs. */
    fun everyPhoto(c: Context): Set<String> = decode(prefs(c).getString(KEY, null)).flatMap { it.photos?.photos.orEmpty() }.mapTo(HashSet()) { it.file }

    fun deleteAll(c: Context) {
        prefs(c).edit().remove(KEY).remove(OLD_KEY).apply()
        folder(c).deleteRecursively()
        AddedSounds.deleteAll(c)
        PhotoFiles.deleteAll(c)
    }

    /** Drafts from before they kept their own copy. The ones that still open are saved properly, once. */
    suspend fun rescueOld(c: Context) {
        val old = prefs(c).getString(OLD_KEY, null) ?: return
        val entries = runCatching { JSONArray(old) }.getOrDefault(JSONArray())
        for (i in entries.length() - 1 downTo 0) {
            val o = entries.optJSONObject(i) ?: continue
            save(c, null, Uri.parse(o.optString("uri")), o.optString("caption"), o.optString("visibility").ifBlank { "public" })
        }
        prefs(c).edit().remove(OLD_KEY).apply()
    }
}

/** Works for a gallery address and for one of Orbit's own files, which Android can't name the type of. */
internal fun videoMime(resolver: ContentResolver, uri: Uri): String =
    resolver.getType(uri)?.takeIf { it.startsWith("video/") }
        ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(uri.lastPathSegment.orEmpty().substringAfterLast('.', "").lowercase())
            ?.takeIf { it.startsWith("video/") }
        ?: "video/mp4"

internal fun videoSize(resolver: ContentResolver, uri: Uri): Long {
    if (uri.scheme == "file") return File(uri.path.orEmpty()).length().takeIf { it > 0L } ?: -1L
    return resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
        if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L
    } ?: -1L
}

internal fun extensionFor(mime: String): String = when (mime) {
    "video/quicktime" -> "mov"
    "video/webm" -> "webm"
    "video/3gpp" -> "3gp"
    "video/x-matroska" -> "mkv"
    else -> "mp4"
}

@Composable
internal fun DraftsScreen(onOpen: (Draft) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var drafts by remember { mutableStateOf<List<Draft>?>(null) }
    var deleting by remember { mutableStateOf<Draft?>(null) }
    LaunchedEffect(tick) {
        Drafts.rescueOld(context)
        drafts = withContext(Dispatchers.IO) { Drafts.list(context) }
    }
    DraftsPage(drafts, onOpen, onDelete = { deleting = it }, onClose)
    deleting?.let { draft ->
        AlertDialog(
            onDismissRequest = { deleting = null }, containerColor = OrbitVoid,
            title = { Text("Delete this draft?", color = OrbitBone, fontSize = OrbitType.section, fontWeight = FontWeight.Bold) },
            text = { Text("The copy saved in Orbit goes for good. A video in your gallery stays there.", color = OrbitBone.copy(alpha = OrbitAlpha.muted), fontSize = OrbitType.body) },
            confirmButton = {
                TextButton(onClick = { Drafts.delete(context, draft); deleting = null; tick++ }) { Text("Delete", color = OrbitClay, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Keep", color = OrbitBone, fontWeight = FontWeight.Bold) } }
        )
    }
}

@Composable
internal fun DraftsPage(drafts: List<Draft>?, onOpen: (Draft) -> Unit, onDelete: (Draft) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val muted = OrbitBone.copy(alpha = OrbitAlpha.muted)
    Column(Modifier.fillMaxSize().background(OrbitVoid)) {
        OrbitTopBar("Drafts", onClose)
        when {
            drafts == null -> SkeletonList("Loading drafts", ink = OrbitBone)
            drafts.isEmpty() -> EmptyState(
                "No drafts yet", "Record or import a video, then choose Save draft. It waits here, on this phone, until you post it.",
                ink = OrbitBone, mute = muted
            )
            else -> LazyColumn(contentPadding = PaddingValues(vertical = OrbitSpace.xs)) {
                items(drafts, key = { it.id }) { draft ->
                    Row(
                        Modifier.fillMaxWidth().noRippleClickable(onClickLabel = "Open draft", role = Role.Button) { onOpen(draft) }
                            .padding(start = OrbitSpace.gutter, end = OrbitSpace.xs, top = OrbitSpace.xs, bottom = OrbitSpace.xs),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)
                    ) {
                        val frame by produceState<Bitmap?>(null, draft.fileName, draft.edit.coverMs) {
                            value = withContext(Dispatchers.IO) { VideoThumbs.load(context.applicationContext, "file://" + Drafts.file(context, draft).path, draft.edit.coverMs?.toInt()) }
                        }
                        Box(Modifier.size(56.dp, 74.dp).clip(RoundedCornerShape(OrbitRadius.compact)).background(OrbitBone.copy(alpha = OrbitAlpha.fill))) {
                            frame?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                draft.caption.replace(Regex("\\s+"), " ").trim().ifBlank { "No caption yet" }, color = OrbitBone, fontSize = OrbitType.name,
                                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                            val who = when (draft.visibility) { "friends" -> "For friends"; "orbit" -> "Only you"; else -> "Public" }
                            Text("$who · ${InboxLogic.threadTime(LiveLogic.utcIso(draft.savedAt), System.currentTimeMillis())}", color = muted, fontSize = OrbitType.body, maxLines = 1)
                        }
                        Box(Modifier.size(OrbitSpace.touch).noRippleClickable(role = Role.Button) { onDelete(draft) }, contentAlignment = Alignment.Center) {
                            Icon(Ph.TrashBold, "Delete draft", tint = muted, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }
    }
}
