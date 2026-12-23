package com.orbit.social

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalUriHandler
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

private val profileTabs = listOf("Videos" to Icons.Outlined.GridView, "Liked" to Icons.Outlined.FavoriteBorder, "Saved" to Icons.Outlined.BookmarkBorder)

/**
 * Your page. It follows the chosen theme (the feed is the stage and stays black; this is your room). Everything on it is real: your videos, what you liked, what you saved, how many
 * people are in your orbit. Name and bio are kept on this phone until accounts exist.
 */
@Composable
internal fun ProfileScreen(state: OrbitState) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("orbit", Context.MODE_PRIVATE) }
    val handle = remember { deviceHandle(context) }
    var name by remember { mutableStateOf(prefs.getString("profile_name", "").orEmpty()) }
    var bio by remember { mutableStateOf(prefs.getString("profile_bio", "Original videos only.").orEmpty()) }
    var editing by remember { mutableStateOf(false) }
    var tab by remember { mutableIntStateOf(0) }

    val videos = state.posts.filter { it.videoUrl != null }
    val mine = videos.filter { it.handle == handle }
    val liked = videos.filter { it.key in state.likedPosts }
    val saved = videos.filter { it.key in state.savedPosts }

    // Server copy of the profile. Signed out, only the name and bio kept on this phone are used.
    val signedIn = Auth.email(context) != null
    val scope = rememberCoroutineScope()
    var link by remember { mutableStateOf(prefs.getString("profile_link", "").orEmpty()) }
    var avatar by remember { mutableStateOf(prefs.getString("profile_avatar", "").orEmpty()) }
    var cover by remember { mutableStateOf(prefs.getString("profile_cover", "").orEmpty()) }
    var pins by remember { mutableStateOf(emptyList<String>()) }
    fun say(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    LaunchedEffect(handle, signedIn, state.reloadTick) {
        if (!signedIn) { link = ""; avatar = ""; cover = ""; pins = emptyList(); return@LaunchedEffect }
        val p = ProfileData.fetch(handle) ?: return@LaunchedEffect
        fun text(k: String) = if (p.isNull(k)) "" else p.optString(k)
        if (!p.isNull("display_name")) name = text("display_name")
        if (!p.isNull("bio")) bio = text("bio")
        link = text("link"); avatar = text("avatar_url"); cover = text("cover_url")
        Avatars.set(handle, avatar)
        pins = p.optJSONArray("pinned")?.let { a -> List(a.length()) { a.getString(it) } }.orEmpty()
        prefs.edit().putString("profile_link", link).putString("profile_avatar", avatar).putString("profile_cover", cover).apply()
    }
    var column by remember { mutableStateOf("avatar") }
    var uploading by remember { mutableStateOf(false) }
    var cropping by remember { mutableStateOf<Bitmap?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            // Large enough that zooming in still looks sharp.
            val picture = ProfileData.load(context, uri, 2048)
            if (picture == null) say("Couldn't open that picture") else cropping = picture
        }
    }
    cropping?.let { picture ->
        val target = column
        val round = target == "avatar"
        CropDialog(picture, if (round) 1f else 3f, round, if (round) 512 else 1280, { cropping = null }) { cut ->
            cropping = null
            scope.launch {
                uploading = true
                val url = ProfileData.upload(context, cut, target)
                uploading = false
                if (url == null) say("Couldn't upload. Check your connection, or sign in again.")
                else {
                    if (round) { avatar = url; Avatars.set(handle, url) } else cover = url
                    prefs.edit().putString("profile_$target", url).apply()
                }
            }
        }
    }
    fun pick(target: String) {
        if (!signedIn) say("Sign in to add a photo")
        else if (!uploading) { column = target; picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    }
    fun togglePin(url: String) {
        if (!signedIn) return say("Sign in to pin videos")
        if (url !in pins && pins.size >= 3) return say("You can pin up to 3 videos")
        val next = if (url in pins) pins - url else pins + url
        scope.launch {
            if (ProfileData.save(context, JSONObject().put("pinned", JSONArray(next)))) {
                pins = next; say(if (url in next) "Pinned" else "Unpinned")
            } else say("Couldn't save. Try again.")
        }
    }
    val shown = when (tab) { 0 -> mine.sortedBy { it.videoUrl !in pins }; 1 -> liked; else -> saved }

    // Followers and likes come from the server. The last values are kept so they never flash back to 0.
    var followers by remember { mutableIntStateOf(prefs.getInt("stat_followers", 0)) }
    var likesReceived by remember { mutableIntStateOf(prefs.getInt("stat_likes", 0)) }
    LaunchedEffect(handle, state.reloadTick) {
        SupabaseApi.profileCounts(handle)?.let { (f, l) ->
            followers = f; likesReceived = l
            prefs.edit().putInt("stat_followers", f).putInt("stat_likes", l).apply()
        }
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(1.5.dp),
        verticalArrangement = Arrangement.spacedBy(1.5.dp)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.fillMaxWidth()) {
                Box(
                    Modifier.fillMaxWidth().aspectRatio(3f).background(OrbitTheme.colors.tile)
                        .clickable(onClickLabel = "Change cover") { pick("cover") },
                    contentAlignment = Alignment.Center
                ) {
                    if (cover.isNotBlank()) RemotePicture(cover, Modifier.fillMaxSize())
                    else Text("Add a cover", color = OrbitTheme.colors.muted, fontSize = 13.sp)
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("@$handle", color = OrbitTheme.colors.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Spacer(Modifier.weight(1f))
                    Icon(Ph.MagnifyingGlassBold, "Search", tint = OrbitTheme.colors.ink, modifier = Modifier.size(26.dp).clickable { state.searchOpen = true })
                    Spacer(Modifier.width(22.dp))
                    Icon(Icons.Outlined.Tune, "Settings", tint = OrbitTheme.colors.ink, modifier = Modifier.size(26.dp).clickable { state.settingsOpen = true })
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(Modifier.height(8.dp))
                    OrbitAvatar(handle, avatar) { pick("avatar") }
                    Text(
                        if (uploading) "Uploading…" else "Change photo", color = OrbitTheme.colors.muted, fontSize = 12.sp,
                        modifier = Modifier.clickable { pick("avatar") }.padding(6.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(name.ifBlank { handle }, color = OrbitTheme.colors.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    if (name.isNotBlank()) Text("@$handle", color = OrbitTheme.colors.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 2.dp))
                    if (bio.isNotBlank()) {
                        Text(bio, color = OrbitTheme.colors.ink.copy(alpha = .85f), fontSize = 14.sp, textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp))
                    }
                    if (link.isNotBlank()) {
                        val opener = LocalUriHandler.current
                        Text(
                            link.substringAfter("://"), color = OrbitTheme.colors.ink, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable { runCatching { opener.openUri(link) } }.padding(top = 8.dp)
                        )
                    }
                    Spacer(Modifier.height(20.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        Stat(SupabaseApi.compact(state.orbit.size), "Following")
                        Stat(SupabaseApi.compact(followers), "Followers")
                        Stat(SupabaseApi.compact(likesReceived), "Likes")
                    }
                    Spacer(Modifier.height(20.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { editing = true },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = OrbitTheme.colors.accent, contentColor = OrbitTheme.colors.onAccent),
                            shape = RoundedCornerShape(12.dp)
                        ) { Text("Edit profile", fontWeight = FontWeight.Bold) }
                        OutlinedButton(
                            onClick = {
                                val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(android.content.Intent.EXTRA_TEXT, "I'm @$handle on Orbit.")
                                }
                                context.startActivity(android.content.Intent.createChooser(send, "Share profile").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, OrbitTheme.colors.line),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = OrbitTheme.colors.ink)
                        ) { Text("Share profile", fontWeight = FontWeight.Bold) }
                    }
                }
                Spacer(Modifier.height(22.dp))
                Row(Modifier.fillMaxWidth()) {
                    profileTabs.forEachIndexed { i, (label, icon) ->
                        val on by animateFloatAsState(if (tab == i) 1f else 0f, label = "tab")
                        Column(
                            Modifier.weight(1f).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { tab = i }.padding(vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(icon, label, tint = if (tab == i) OrbitTheme.colors.ink else OrbitTheme.colors.muted, modifier = Modifier.size(24.dp))
                            Spacer(Modifier.height(6.dp))
                            // The planet: a single dot marks where you are.
                            Box(Modifier.size(6.dp).clip(CircleShape).background(OrbitTheme.colors.ink.copy(alpha = on)))
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
            }
        }
        if (shown.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 44.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        when (tab) { 0 -> "No videos yet"; 1 -> "Nothing liked yet"; else -> "Nothing saved yet" },
                        color = OrbitTheme.colors.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold
                    )
                    Text(
                        when (tab) {
                            0 -> "Original videos only. Tap Create to post your first."
                            1 -> "Videos you like will gather here."
                            else -> "Saved videos stay private. Only you see them."
                        },
                        color = OrbitTheme.colors.muted, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp)
                    )
                    if (tab == 0) {
                        Spacer(Modifier.height(18.dp))
                        Button(
                            onClick = { state.createOpen = true },
                            colors = ButtonDefaults.buttonColors(containerColor = OrbitTheme.colors.accent, contentColor = OrbitTheme.colors.onAccent),
                            shape = RoundedCornerShape(12.dp)
                        ) { Text("Create a video", fontWeight = FontWeight.Bold) }
                    }
                }
            }
        } else {
            items(shown, key = { it.key }) { post ->
                val url = post.videoUrl.orEmpty()
                VideoTile(post, pinned = tab == 0 && url in pins, onLongClick = if (tab == 0) ({ togglePin(url) }) else null) { state.openInFeed(post) }
            }
        }
    }

    if (editing) {
        var draftName by remember { mutableStateOf(name) }
        var draftBio by remember { mutableStateOf(bio) }
        var draftLink by remember { mutableStateOf(link) }
        val fieldColors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = OrbitTheme.colors.ink, unfocusedTextColor = OrbitTheme.colors.ink,
            focusedBorderColor = OrbitTheme.colors.ink, unfocusedBorderColor = OrbitTheme.colors.line,
            cursorColor = OrbitTheme.colors.ink, focusedLabelColor = OrbitTheme.colors.ink, unfocusedLabelColor = OrbitTheme.colors.muted
        )
        AlertDialog(
            onDismissRequest = { editing = false },
            containerColor = OrbitTheme.colors.panel,
            title = { Text("Edit profile", color = OrbitTheme.colors.ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(draftName, { draftName = it.take(30) }, label = { Text("Name") }, singleLine = true, colors = fieldColors)
                    OutlinedTextField(draftBio, { draftBio = it.take(150) }, label = { Text("Bio") }, maxLines = 4, colors = fieldColors)
                    if (signedIn) OutlinedTextField(draftLink, { draftLink = it.trim().take(92) }, label = { Text("Link") }, singleLine = true, colors = fieldColors)
                    Text(if (signedIn) "Visible to everyone." else "Saved on this phone. Sign in to save it to your account.", color = OrbitTheme.colors.muted, fontSize = 12.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val n = draftName.trim(); val d = draftBio.trim()
                    val l = draftLink.let { if (it.isBlank() || it.startsWith("http://") || it.startsWith("https://")) it else "https://$it" }
                    if (l.isNotBlank() && !Regex("https?://[^ ]+\\.[^ ]+").matches(l)) return@TextButton say("That link doesn't look right")
                    scope.launch {
                        val ok = !signedIn || ProfileData.save(
                            context,
                            JSONObject().put("display_name", n).put("bio", d).put("link", if (l.isBlank()) JSONObject.NULL else l)
                        )
                        if (!ok) return@launch say("Couldn't save. Check your connection, or sign in again.")
                        name = n; bio = d; if (signedIn) link = l
                        prefs.edit().putString("profile_name", n).putString("profile_bio", d).putString("profile_link", link).apply()
                        editing = false
                    }
                }) { Text("Save", color = OrbitTheme.colors.ink, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("Cancel", color = OrbitTheme.colors.muted) } }
        )
    }
}

@Composable
private fun Stat(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = OrbitTheme.colors.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(label, color = OrbitTheme.colors.muted, fontSize = 12.sp)
    }
}

/** Your picture: your initial inside Orbit's ring, with one small planet on the ring. */
@Composable
private fun OrbitAvatar(handle: String, photo: String, onClick: () -> Unit) {
    Box(Modifier.size(124.dp).clip(CircleShape).clickable(onClickLabel = "Change photo", onClick = onClick), contentAlignment = Alignment.Center) {
        val ringInk = OrbitTheme.colors.ink
        Canvas(Modifier.size(124.dp)) {
            val r = size.minDimension / 2f - 2.dp.toPx()
            drawCircle(ringInk.copy(alpha = .22f), radius = r, style = Stroke(1.dp.toPx()))
            val a = Math.toRadians(-40.0)
            drawCircle(ringInk, radius = 4.dp.toPx(), center = Offset(center.x + r * cos(a).toFloat(), center.y + r * sin(a).toFloat()))
        }
        Box(
            Modifier.size(96.dp).clip(CircleShape).background(OrbitTheme.colors.tile).border(1.5.dp, OrbitTheme.colors.ink.copy(alpha = .6f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(handle.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?", color = OrbitTheme.colors.ink, fontSize = 38.sp, fontWeight = FontWeight.Bold)
            if (photo.isNotBlank()) RemotePicture(photo, Modifier.fillMaxSize())
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun VideoTile(post: FeedPost, pinned: Boolean, onLongClick: (() -> Unit)?, onClick: () -> Unit) {
    Box(Modifier.aspectRatio(3f / 4f).background(OrbitTheme.colors.tile).combinedClickable(onClick = onClick, onLongClick = onLongClick)) {
        Icon(Icons.Filled.PlayArrow, null, tint = OrbitTheme.colors.ink.copy(alpha = .25f), modifier = Modifier.align(Alignment.Center).size(34.dp))
        post.videoUrl?.let { VideoThumb(it, Modifier.fillMaxSize()) }
        if (pinned) Text(
            "Pinned", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.TopStart).padding(6.dp).clip(RoundedCornerShape(6.dp))
                .background(Color.Black.copy(alpha = .7f)).padding(horizontal = 6.dp, vertical = 2.dp)
        )
        Row(
            Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .7f))))
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Ph.HeartBold, null, tint = Color.White, modifier = Modifier.size(13.dp))
            Spacer(Modifier.width(4.dp))
            Text(post.likes, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

// A frame from the video itself, fetched a few at a time and kept in memory so scrolling doesn't re-download.
private val thumbCache = android.util.LruCache<String, Bitmap>(60)
private val thumbGate = Semaphore(3)

@Composable
private fun VideoThumb(url: String, modifier: Modifier = Modifier) {
    val frame by produceState<Bitmap?>(thumbCache.get(url), url) {
        if (value == null) {
            value = thumbGate.withPermit { withContext(Dispatchers.IO) { grabFrame(url) } }?.also { thumbCache.put(url, it) }
        }
    }
    frame?.let { Image(it.asImageBitmap(), null, modifier, contentScale = ContentScale.Crop) }
}

private fun grabFrame(url: String): Bitmap? {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(url, HashMap())
        val full = retriever.getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return null
        val w = 270
        val h = (full.height * w / full.width.toFloat()).toInt().coerceAtLeast(1)
        Bitmap.createScaledBitmap(full, w, h, true).also { if (it !== full) full.recycle() }
    } catch (e: Exception) {
        null
    } finally {
        runCatching { retriever.release() }
    }
}
