package com.orbit.social

import androidx.activity.compose.BackHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.draw.shadow
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Notes
import androidx.compose.material.icons.outlined.AlternateEmail
import androidx.compose.material.icons.outlined.Person
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.geometry.Size
import androidx.compose.runtime.SideEffect
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.VerifiedUser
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxHeight
import org.json.JSONArray
import org.json.JSONObject
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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

/** Width to height of the cover, shared by the page, the editor and the crop screen. */
internal const val COVER_ASPECT = 2.35f

private val profileTabs = listOf("Videos" to Ph.SquaresFourBold, "Playlists" to Ph.CardsBold, "Liked" to Ph.HeartBold, "Saved" to Ph.BookmarkSimpleBold)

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
    var bio by remember { mutableStateOf(prefs.getString("profile_bio", "").orEmpty()) }
    // No verification field exists yet, so the tick stays hidden. Flip this from the profile data once there is one.
    val verified = false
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
        CropDialog(picture, if (round) 1f else COVER_ASPECT, round, if (round) 512 else 1280, { cropping = null }) { cut ->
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
    val shown = when (tab) { 0 -> mine.sortedBy { it.videoUrl !in pins }; 2 -> liked; 3 -> saved; else -> emptyList() }

    // Followers and likes come from the server. The last values are kept so they never flash back to 0.
    var followers by remember { mutableIntStateOf(prefs.getInt("stat_followers", 0)) }
    var likesReceived by remember { mutableIntStateOf(prefs.getInt("stat_likes", 0)) }
    LaunchedEffect(handle, state.reloadTick) {
        SupabaseApi.profileCounts(handle)?.let { (f, l) ->
            followers = f; likesReceived = l
            prefs.edit().putInt("stat_followers", f).putInt("stat_likes", l).apply()
        }
    }

    fun shareProfile() {
        val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(android.content.Intent.EXTRA_TEXT, "I'm @$handle on Orbit.")
        }
        context.startActivity(android.content.Intent.createChooser(send, "Share profile").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    // Collapsing header. The big header is the first grid item and scrolls away. Once its tabs reach the top,
    // the compact bar (small avatar, name, Edit, Share, more) fades in above them and the tabs stay pinned.
    val colors = OrbitTheme.colors
    val gridState = rememberLazyGridState()
    val density = LocalDensity.current
    val barH = 64.dp
    val tabsH = 52.dp
    var headerPx by remember { mutableIntStateOf(0) }
    var viewW by remember { mutableIntStateOf(0) }
    var viewH by remember { mutableIntStateOf(0) }
    val scrolled by remember {
        derivedStateOf { if (gridState.firstVisibleItemIndex == 0) gridState.firstVisibleItemScrollOffset.toFloat() else Float.MAX_VALUE }
    }
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val pinAt = with(density) { (headerPx - tabsH.toPx() - (barH + statusTop).toPx()).coerceAtLeast(1f) }
    val fade = with(density) { 90.dp.toPx() }
    val collapse = if (headerPx == 0) 0f else ((scrolled - (pinAt - fade)) / fade).coerceIn(0f, 1f)
    val tabsPinned = headerPx > 0 && scrolled >= pinAt

    SideEffect { state.coverUnderStatus = collapse < .5f }

    Box(Modifier.fillMaxSize().onSizeChanged { viewW = it.width; viewH = it.height }) {
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(3),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(1.5.dp),
        verticalArrangement = Arrangement.spacedBy(1.5.dp)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.fillMaxWidth().onSizeChanged { headerPx = it.height }) {
                Box(Modifier.fillMaxWidth()) {
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(COVER_ASPECT).background(Color.Black)
                            .clickable(onClickLabel = "Change cover") { pick("cover") },
                        contentAlignment = Alignment.Center
                    ) {
                        if (cover.isNotBlank()) RemotePicture(cover, Modifier.fillMaxSize())
                        else EclipseCover(Modifier.fillMaxSize())
                    }
                    Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = .8f), .5f to Color.Transparent, .8f to Color.Transparent, 1f to colors.bg)))
                    val onCoverText = androidx.compose.ui.text.TextStyle(
                        shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = .6f), Offset(0f, 2f), 6f)
                    )
                    Column(Modifier.align(Alignment.TopStart).statusBarsPadding().padding(start = 11.5.dp, top = 10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Ph.PlanetBold, null, tint = Color.White, modifier = Modifier.size(30.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("orbit", color = Color.White, style = onCoverText, fontSize = 26.sp, fontWeight = FontWeight.Black, letterSpacing = (-1).sp)
                        }
                        Text("VIDEO • ORIGINALS", color = Color.White.copy(alpha = .85f), style = onCoverText, fontSize = 8.sp, letterSpacing = 1.6.sp)
                    }
                    Row(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 8.dp, end = 13.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        RoundButton(Ph.ExportBold, "Share profile", true) { shareProfile() }
                        RoundButton(Ph.DotsThreeBold, "Settings", true) { state.settingsOpen = true }
                    }
                }
                Row(
                    Modifier.fillMaxWidth()
                        .layout { measurable, constraints ->
                            val placed = measurable.measure(constraints)
                            val pull = 18.dp.roundToPx()
                            layout(placed.width, placed.height - pull) { placed.place(0, -pull) }
                        }
                        // The ring sits 2.6 dp inside the picture's box, so 13.4 lines it up with the 16 dp margin below.
                        .padding(start = 9.dp, end = 13.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OrbitAvatar(handle, avatar, 112.dp) { pick("avatar") }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                name.ifBlank { handle }, color = colors.ink, fontSize = 22.sp, lineHeight = 26.sp, fontWeight = FontWeight.ExtraBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)
                            )
                            if (verified) {
                                Spacer(Modifier.width(8.dp))
                                Box(Modifier.size(22.dp).clip(CircleShape).background(colors.ink), contentAlignment = Alignment.Center) {
                                    Icon(Ph.CheckBold, "Verified", tint = colors.bg, modifier = Modifier.size(14.dp))
                                }
                            }
                        }
                        Text(if (uploading) "Uploading…" else "@$handle", color = colors.muted, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(
                            Modifier.padding(top = 6.dp).border(1.dp, colors.line, RoundedCornerShape(12.dp)).padding(horizontal = 9.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Ph.PlanetBold, null, tint = colors.muted, modifier = Modifier.size(13.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(if (followers < 100) "Creator • New Orbit" else "Creator", color = colors.muted, fontSize = 12.sp, lineHeight = 14.sp)
                        }
                    }
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 13.dp)) {
                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.offset(x = (-1.5).dp), verticalAlignment = Alignment.CenterVertically) {
                        Stat(SupabaseApi.compact(state.orbit.size), "Following")
                        StatDivider()
                        Stat(SupabaseApi.compact(followers), "Followers")
                        StatDivider()
                        Stat(SupabaseApi.compact(likesReceived), "Likes")
                    }
                    if (bio.isNotBlank() && bio != "Original videos only.") Text(bio, modifier = Modifier.offset(x = (-1.5).dp).padding(top = 12.dp), color = colors.ink.copy(alpha = .9f), fontSize = 17.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    if (link.isNotBlank()) {
                        val opener = LocalUriHandler.current
                        Row(
                            Modifier.padding(top = 10.dp).clickable { runCatching { opener.openUri(link) } },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.Link, null, tint = colors.muted, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                link.substringAfter("://"), color = colors.ink, fontSize = 15.sp, textDecoration = TextDecoration.Underline,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        PillButton(Ph.PencilSimpleLineBold, "Edit profile", true, Modifier.weight(1f).layout { m, k ->
                            // Reach 1 dp further left without moving the right edge.
                            val extra = 1.dp.roundToPx()
                            val placed = m.measure(k.copy(minWidth = k.maxWidth + extra, maxWidth = k.maxWidth + extra))
                            layout(k.maxWidth, placed.height) { placed.place(-extra, 0) }
                        }) { state.editingProfile = true }
                        Box(
                            Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, colors.line, RoundedCornerShape(12.dp))
                                .clickable(onClickLabel = "Find people") { state.tab = 1 },
                            contentAlignment = Alignment.Center
                        ) { Icon(Ph.UserPlusBold, "Find people", tint = colors.ink, modifier = Modifier.size(20.dp)) }
                    }
                    Spacer(Modifier.height(6.dp))
                }
                ProfileTabs(tab, tabsH) { tab = it }
            }
        }
        if (shown.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth().heightIn(min = with(density) { viewH.toDp() } - barH - tabsH).padding(start = 32.dp, end = 32.dp, top = 36.dp, bottom = 96.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        when (tab) { 0 -> "No videos yet"; 2 -> "Nothing liked yet"; 3 -> "Nothing saved yet"; else -> "Playlists are coming soon" },
                        color = OrbitTheme.colors.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold
                    )
                    Text(
                        when (tab) {
                            0 -> "Tap Create to post your first."
                            2 -> "Videos you like will gather here."
                            3 -> "Saved videos stay private. Only you see them."
                            else -> "Group your videos into playlists and pin your favourite one to the top."
                        },
                        color = OrbitTheme.colors.muted, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp)
                    )
                    if (tab == 0) {
                        Spacer(Modifier.height(18.dp))
                        Button(
                            onClick = { state.createOpen = true },
                            colors = ButtonDefaults.buttonColors(containerColor = OrbitTheme.colors.accent, contentColor = OrbitTheme.colors.onAccent),
                            shape = CircleShape
                        ) { Text("Create a video", fontWeight = FontWeight.Bold) }
                    }
                    if (tab == 1) {
                        Spacer(Modifier.height(20.dp))
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.tile)
                                .clickable { say("Playlists are coming soon") }.padding(vertical = 26.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(Ph.PlusBold, null, tint = colors.ink, modifier = Modifier.size(26.dp))
                            Spacer(Modifier.height(8.dp))
                            Text("New playlist", color = colors.ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                            Text("Your pinned playlist will show here", color = colors.muted, fontSize = 13.sp)
                        }
                    }
                }
            }
        } else {
            items(shown, key = { it.key }) { post ->
                val url = post.videoUrl.orEmpty()
                VideoTile(post, pinned = tab == 0 && url in pins, onLongClick = if (tab == 0) ({ togglePin(url) }) else null) { state.openInFeed(post) }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                val rows = (shown.size + 2) / 3
                val used = rows * (viewW / 3f) * 4f / 3f
                val need = (viewH - with(density) { (barH + statusTop + tabsH).toPx() } - used).coerceAtLeast(0f)
                Spacer(Modifier.height(with(density) { need.toDp() }))
            }
        }
    }

    if (collapse > 0f) {
        Row(
            Modifier.align(Alignment.TopStart).fillMaxWidth().height(barH + statusTop)
                .graphicsLayer { alpha = collapse }.background(colors.bg).statusBarsPadding().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OrbitAvatar(handle, avatar, 44.dp) { pick("avatar") }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(name.ifBlank { handle }, color = colors.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("@$handle", color = colors.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            PillButton(Ph.PencilSimpleLineBold, "Edit profile", true, compact = true) { state.editingProfile = true }
            Spacer(Modifier.width(6.dp))
            PillButton(Ph.ShareNetworkBold, "Share", false, compact = true) { shareProfile() }
            Spacer(Modifier.width(6.dp))
            RoundButton(Ph.DotsThreeBold, "Settings", false) { state.settingsOpen = true }
        }
    }
    if (tabsPinned) {
        Box(Modifier.align(Alignment.TopStart).offset(y = barH + statusTop).fillMaxWidth().background(colors.bg)) {
            ProfileTabs(tab, tabsH) { tab = it }
        }
    }
    }

    if (state.editingProfile) {
        var page by remember { mutableStateOf<ProfileField?>(null) }
        var showUsername by remember { mutableStateOf(false) }
        val about = if (bio == "Original videos only.") "" else bio
        fun close() { state.editingProfile = false }
        suspend fun saveField(field: ProfileField, value: String): Boolean {
            val key = when (field) { ProfileField.Name -> "display_name"; ProfileField.Bio -> "bio"; ProfileField.Link -> "link" }
            val sent: Any = if (field == ProfileField.Link && value.isBlank()) JSONObject.NULL else value
            if (signedIn && !ProfileData.save(context, JSONObject().put(key, sent))) return false
            when (field) { ProfileField.Name -> name = value; ProfileField.Bio -> bio = value; ProfileField.Link -> link = value }
            prefs.edit().putString("profile_name", name).putString("profile_bio", bio).putString("profile_link", link).apply()
            return true
        }
        androidx.activity.compose.BackHandler { close() }
        val c = OrbitTheme.colors
        Column(
            Modifier.fillMaxSize().background(c.bg)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("\u2190", color = c.ink, fontSize = 26.sp, modifier = Modifier.clickable { close() }.padding(end = 14.dp))
                Text("Edit profile", color = c.ink, fontSize = 22.sp, fontWeight = FontWeight.Black, letterSpacing = (-.6).sp, modifier = Modifier.weight(1f))
            }
            Column(Modifier.weight(1f).imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                Box(Modifier.fillMaxWidth().height(206.dp)) {
                    Box(
                        Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(18.dp)).background(Color.Black)
                            .clickable(onClickLabel = "Change cover") { pick("cover") }
                    ) {
                        if (cover.isNotBlank()) RemotePicture(cover, Modifier.fillMaxSize()) else EclipseCover(Modifier.fillMaxSize())
                        Text(
                            "Change cover", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.align(Alignment.TopEnd).padding(10.dp).clip(RoundedCornerShape(10.dp))
                                .background(Color.Black.copy(alpha = .6f)).padding(horizontal = 12.dp, vertical = 7.dp)
                        )
                    }
                    Box(Modifier.align(Alignment.BottomCenter)) { OrbitAvatar(handle, avatar, 112.dp) { pick("avatar") } }
                }
                Text(
                    if (uploading) "Uploading\u2026" else "Change photo", color = c.ink, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.CenterHorizontally).clickable { pick("avatar") }.padding(10.dp)
                )
                EditCard("Identity") {
                    EditRow(Icons.Outlined.Person, "Name", name, "Add your name") { page = ProfileField.Name }
                    RowLine()
                    EditRow(Icons.Outlined.AlternateEmail, "Username", "@$handle", "") { showUsername = true }
                }
                EditCard("About") {
                    EditRow(Icons.Outlined.Notes, "Bio", about, "Say something about you", lines = 3) { page = ProfileField.Bio }
                    RowLine()
                    EditRow(Icons.Outlined.Link, "Link", link.substringAfter("://"), if (signedIn) "Add a website" else "Sign in to add one") {
                        if (signedIn) page = ProfileField.Link else say("Sign in to add a link")
                    }
                }
                Text(
                    if (signedIn) "Visible to everyone." else "Saved on this phone. Sign in to save it to your account.",
                    color = c.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp, bottom = 24.dp)
                )
            }
        }
        page?.let { field ->
            val current = when (field) { ProfileField.Name -> name; ProfileField.Bio -> about; ProfileField.Link -> link }
            FieldPage(field, current, { saveField(field, it) }) { page = null }
        }
        if (showUsername) UsernamePage(handle) { showUsername = false }
    }
}

@Composable
private fun Stat(value: String, label: String) {
    Column {
        Text(value, color = OrbitTheme.colors.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text(label, color = OrbitTheme.colors.muted, fontSize = 14.sp)
    }
}

@Composable
private fun StatDivider() {
    Box(Modifier.padding(horizontal = 22.dp).width(1.dp).height(34.dp).background(OrbitTheme.colors.line))
}

/** Round button on the cover (translucent black) or on the page (tile colour). */
@Composable
private fun RoundButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onCover: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(CircleShape)
            .background(if (onCover) Color.Black.copy(alpha = .45f) else OrbitTheme.colors.tile)
            .clickable(onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Icon(icon, label, tint = if (onCover) Color.White else OrbitTheme.colors.ink, modifier = Modifier.size(22.dp)) }
}

/** Pill with an icon and a label. Filled is the main action. */
@Composable
private fun PillButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, filled: Boolean,
    modifier: Modifier = Modifier, compact: Boolean = false, onClick: () -> Unit
) {
    val c = OrbitTheme.colors
    val h = if (compact) 36.dp else 42.dp
    Row(
        modifier.height(h).clip(RoundedCornerShape(12.dp))
            .background(if (filled) c.accent else Color.Transparent)
            .border(1.dp, if (filled) c.accent else c.line, RoundedCornerShape(12.dp))
            .clickable(onClickLabel = label, onClick = onClick)
            .padding(horizontal = if (compact) 14.dp else 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = if (filled) c.onAccent else c.ink, modifier = Modifier.size(if (compact) 17.dp else 18.dp))
        Spacer(Modifier.width(if (compact) 6.dp else 8.dp))
        Text(label, color = if (filled) c.onAccent else c.ink, fontSize = if (compact) 13.sp else 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** Videos / Liked / Saved. Used in the header and again, pinned, once the header has collapsed. */
@Composable
private fun ProfileTabs(tab: Int, height: Dp, onTab: (Int) -> Unit) {
    val c = OrbitTheme.colors
    Box(Modifier.fillMaxWidth().height(height)) {
        Row(Modifier.fillMaxSize().padding(start = 9.5.dp, end = 13.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            profileTabs.forEachIndexed { i, (label, icon) ->
                val on by animateFloatAsState(if (tab == i) 1f else 0f, label = "profileTab")
                Box(
                    Modifier.width(IntrinsicSize.Max).fillMaxHeight()
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onTab(i) },
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(icon, label, tint = lerp(c.muted, c.ink, on), modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(label, color = lerp(c.muted, c.ink, on), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                    }
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = if (i == 0) 2.5.dp else 0.dp).height(2.dp).background(c.ink.copy(alpha = on)))
                }
            }
        }
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(1.dp).background(c.line))
    }
}

/** Shown until you add your own cover: a crescent in eclipse with two orbits. */
@Composable
private fun EclipseCover(modifier: Modifier) {
    androidx.compose.foundation.Canvas(modifier) {
        val c = Offset(size.width * .72f, size.height * .5f)
        val r = size.height * .24f
        drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = .18f), Color.Transparent), c, r * 2.6f), r * 2.6f, c)
        drawCircle(Color.White, r, c)
        drawCircle(Color.Black, r, c + Offset(r * .18f, -r * .1f))
        rotate(-16f, c) {
            listOf(2.3f to .75f, 3.1f to 1.05f).forEachIndexed { i, (w, h) ->
                drawOval(Color.White.copy(alpha = if (i == 0) .5f else .25f), c - Offset(r * w, r * h), Size(r * w * 2, r * h * 2), style = Stroke(1.dp.toPx()))
            }
            drawCircle(Color.White, 3.dp.toPx(), c + Offset(-r * 2.3f, 0f))
        }
    }
}

/**
 * Your picture. It fills its circle, with a margin in the page colour so it stands clear of the cover,
 * and Orbit's thin ring (with one small planet) runs in that margin.
 */
@Composable
private fun OrbitAvatar(handle: String, photo: String, diameter: Dp = 124.dp, onClick: () -> Unit) {
    val colors = OrbitTheme.colors
    val margin = (diameter.value * 0.05f).dp
    Box(Modifier.size(diameter)) {
        Box(
            Modifier.fillMaxSize().clip(CircleShape).background(colors.bg).clickable(onClickLabel = "Change photo", onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Box(Modifier.size(diameter - margin * 2).clip(CircleShape).background(colors.tile), contentAlignment = Alignment.Center) {
                Text(
                    handle.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?",
                    color = colors.ink, fontSize = (diameter.value * 0.34f).sp, fontWeight = FontWeight.Bold
                )
                if (photo.isNotBlank()) RemotePicture(photo, Modifier.fillMaxSize())
            }
        }
        val ink = colors.ink
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2f - margin.toPx() * 0.6f
            drawCircle(ink.copy(alpha = .45f), radius = r, style = Stroke(1.5.dp.toPx()))
            val a = Math.toRadians(-40.0)
            drawCircle(ink, radius = margin.toPx() * 0.6f, center = Offset(center.x + r * cos(a).toFloat(), center.y + r * sin(a).toFloat()))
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

@Composable
private fun EditCard(title: String, rows: @Composable () -> Unit) {
    val c = OrbitTheme.colors
    val shape = RoundedCornerShape(22.dp)
    val surface = if (c.bg.luminance() > .5f) Color.White else c.panel
    Text(title.uppercase(), color = c.muted, fontSize = 11.sp, letterSpacing = 1.6.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 4.dp, top = 18.dp, bottom = 10.dp))
    Column(
        Modifier.fillMaxWidth().shadow(10.dp, shape, ambientColor = Color.Black.copy(alpha = .35f), spotColor = Color.Black.copy(alpha = .35f))
            .clip(shape).background(surface).border(1.dp, c.line.copy(alpha = .5f), shape).padding(vertical = 4.dp)
    ) { rows() }
}

@Composable
private fun RowLine() {
    Box(Modifier.padding(start = 68.dp, end = 14.dp).fillMaxWidth().height(1.dp).background(OrbitTheme.colors.line.copy(alpha = .6f)))
}

/** One detail on the editor. Tapping it opens that detail's own screen. */
@Composable
private fun EditRow(icon: ImageVector, label: String, value: String, hint: String, lines: Int = 1, onClick: () -> Unit) {
    val c = OrbitTheme.colors
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(c.ink.copy(alpha = .07f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = c.ink, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(label, color = c.muted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Text(
                value.ifBlank { hint }, color = if (value.isBlank()) c.muted.copy(alpha = .7f) else c.ink, fontSize = 16.sp,
                fontWeight = if (value.isBlank()) FontWeight.Normal else FontWeight.SemiBold,
                maxLines = lines, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp)
            )
        }
        Icon(Icons.Filled.KeyboardArrowRight, null, tint = c.muted, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun FieldPage(field: ProfileField, current: String, onSave: suspend (String) -> Boolean, onDone: () -> Unit) {
    val c = OrbitTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf(current) }
    var saving by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    BackHandler(onBack = onDone)
    fun say(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    fun save() {
        var value = draft.trim()
        if (field == ProfileField.Link && value.isNotBlank()) {
            if (!value.startsWith("http://") && !value.startsWith("https://")) value = "https://$value"
            if (!Regex("https?://[^ ]+\\.[^ ]+").matches(value)) return say("That link doesn't look right")
        }
        saving = true
        scope.launch {
            val ok = onSave(value)
            saving = false
            if (ok) onDone() else say("Couldn't save. Check your connection, or sign in again.")
        }
    }
    Column(Modifier.fillMaxSize().background(c.bg).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}.statusBarsPadding().imePadding()) {
        Box(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 16.dp)) {
            Text("Cancel", color = c.ink, fontSize = 15.sp, modifier = Modifier.align(Alignment.CenterStart).clickable(onClick = onDone).padding(vertical = 10.dp))
            Text(field.label, color = c.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Center))
            Text(
                if (saving) "Saving…" else "Save", color = if (draft.trim() == current) c.muted else c.ink, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.CenterEnd).clickable(enabled = !saving && draft.trim() != current) { save() }.padding(vertical = 10.dp)
            )
        }
        Column(Modifier.padding(horizontal = 16.dp, vertical = 16.dp)) {
            BasicTextField(
                draft, { draft = it.take(field.limit) }, singleLine = field != ProfileField.Bio,
                textStyle = TextStyle(color = c.ink, fontSize = 16.sp), cursorBrush = SolidColor(c.ink),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                decorationBox = { input ->
                    Box {
                        if (draft.isEmpty()) Text(field.hint, color = c.muted.copy(alpha = .7f), fontSize = 16.sp)
                        input()
                    }
                }
            )
            Box(Modifier.padding(top = 10.dp).fillMaxWidth().height(1.dp).background(c.line))
            Text("${draft.length}/${field.limit}", color = c.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun UsernamePage(handle: String, onDone: () -> Unit) {
    val c = OrbitTheme.colors
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    androidx.activity.compose.BackHandler(onBack = onDone)
    Column(Modifier.fillMaxSize().background(c.bg).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}.statusBarsPadding().padding(horizontal = 16.dp)) {
        Box(Modifier.fillMaxWidth().height(52.dp)) {
            Text("Back", color = c.ink, fontSize = 15.sp, modifier = Modifier.align(Alignment.CenterStart).clickable(onClick = onDone).padding(vertical = 10.dp))
            Text("Username", color = c.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Center))
        }
        Text("@$handle", color = c.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 20.dp))
        Text("Changing your username isn't available yet.", color = c.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp, bottom = 20.dp))
        Button(
            onClick = { clipboard.setText(AnnotatedString("@$handle")); Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show() },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = c.accent, contentColor = c.onAccent)
        ) { Text("Copy username", fontWeight = FontWeight.Bold) }
    }
}

internal enum class ProfileField(val label: String, val hint: String, val limit: Int) {
    Name("Name", "Your name", 30),
    Bio("Bio", "Say something about you", 150),
    Link("Link", "Add a website", 92)
}
