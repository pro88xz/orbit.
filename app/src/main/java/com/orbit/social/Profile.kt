package com.orbit.social

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.foundation.border
import androidx.compose.material.icons.outlined.Link
import androidx.compose.ui.text.style.TextDecoration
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
import androidx.compose.foundation.layout.fillMaxSize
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

    val signedInEarly = Auth.email(context) != null
    var likedRemote by remember { mutableStateOf<List<FeedPost>>(emptyList()) }
    var savedRemote by remember { mutableStateOf<List<FeedPost>>(emptyList()) }
    LaunchedEffect(handle, signedInEarly, state.reloadTick, state.likedPosts.toList(), state.savedPosts.toList()) {
        if (!signedInEarly) {
            likedRemote = emptyList()
            savedRemote = emptyList()
            return@LaunchedEffect
        }
        state.yourOrbitPosts = runCatching { SupabaseApi.fetchYourOrbit(context) }.getOrDefault(state.yourOrbitPosts)
        state.yourOrbitReady = true
        likedRemote = runCatching { SupabaseApi.fetchLikedPosts(context) }.getOrDefault(likedRemote)
        savedRemote = runCatching { SupabaseApi.fetchSavedPosts(context) }.getOrDefault(savedRemote)
    }
    val known = (state.yourOrbitPosts + state.posts + state.friendsPosts + state.nearbyPosts)
        .filter { it.videoUrl != null }
        .distinctBy { it.key }
    val mine = state.yourOrbitPosts.filter { it.videoUrl != null }.ifEmpty {
        known.filter { it.handle == handle }
    }
    val liked = mergeProfilePosts(likedRemote, known.filter { it.key in state.likedPosts })
    val saved = mergeProfilePosts(savedRemote, known.filter { it.key in state.savedPosts })

    // Server copy of the profile. Signed out, only the name and bio kept on this phone are used.
    val signedIn = signedInEarly
    val scope = rememberCoroutineScope()
    var link by remember { mutableStateOf(prefs.getString("profile_link", "").orEmpty()) }
    var avatar by remember { mutableStateOf(prefs.getString("profile_avatar", "").orEmpty()) }
    var cover by remember { mutableStateOf(prefs.getString("profile_cover", "").orEmpty()) }
    var pins by remember { mutableStateOf(emptyList<String>()) }
    fun say(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    LaunchedEffect(handle, signedIn, state.reloadTick) {
        if (!signedIn) { link = ""; avatar = ""; cover = ""; pins = emptyList(); return@LaunchedEffect }
        val p = ProfileData.fetchMine(context) ?: ProfileData.fetch(handle, Session.access(context)) ?: return@LaunchedEffect
        fun text(k: String) = if (p.isNull(k)) "" else p.optString(k)
        if (!p.isNull("display_name")) name = text("display_name")
        if (!p.isNull("bio")) bio = text("bio")
        link = text("link"); avatar = text("avatar_url"); cover = text("cover_url")
        if (avatar.isBlank()) ProfileData.adoptGooglePhoto(context)?.let { avatar = it }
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
    val shown = when (tab) { 0 -> mine.sortedBy { it.videoUrl !in pins }; 2 -> liked; 3 -> saved; else -> emptyList() }

    // Followers and likes come from the server. The last values are kept so they never flash back to 0.
    var followers by remember { mutableIntStateOf(prefs.getInt("stat_followers", 0)) }
    var likesReceived by remember { mutableIntStateOf(prefs.getInt("stat_likes", 0)) }
    var viewsReceived by remember { mutableIntStateOf(prefs.getInt("stat_views", 0)) }
    LaunchedEffect(handle, state.reloadTick) {
        SupabaseApi.profileStats(handle)?.let { (f, l, v) ->
            followers = f; likesReceived = l; viewsReceived = v
            prefs.edit().putInt("stat_followers", f).putInt("stat_likes", l).putInt("stat_views", v).apply()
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

    SideEffect { state.coverUnderStatus = cover.isNotBlank() && collapse < .5f }

    Box(Modifier.fillMaxSize().onSizeChanged { viewW = it.width; viewH = it.height }) {
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(3),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(0.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.fillMaxWidth().onSizeChanged { headerPx = it.height }) {
                Box(Modifier.fillMaxWidth()) {
                    // No cover picture: the banner is just the page colour, a short strip with the buttons on it.
                    val hasCover = cover.isNotBlank()
                    Box(
                        (if (hasCover) Modifier.fillMaxWidth().aspectRatio(2.35f).background(Color.Black)
                         else Modifier.fillMaxWidth().height(statusTop + 72.dp).background(colors.bg))
                            .noRippleClickable(onClickLabel = "Change cover") { pick("cover") }
                    ) {
                        if (hasCover) RemotePicture(cover, Modifier.fillMaxSize())
                    }
                    if (hasCover) Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = .6f), .4f to Color.Transparent, .55f to Color.Transparent, 1f to colors.bg)))
                    Box(Modifier.align(Alignment.TopStart).statusBarsPadding().padding(top = 8.dp, start = 12.dp)) {
                        RoundButton(Ph.PencilSimpleLineBold, "Edit profile", hasCover) { state.editingProfile = true }
                    }
                    Row(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 8.dp, end = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RoundButton(Ph.UserPlusBold, "Find people", hasCover) { state.tab = 1 }
                        RoundButton(Ph.ExportBold, "Share profile", hasCover) { shareProfile() }
                        RoundButton(Ph.DotsThreeBold, "Settings", hasCover) { state.settingsOpen = true }
                    }
                }
                // Name and numbers on the left, photo on the right. The name starts just under the banner edge;
                // the photo straddles that edge (about a third on the banner, the rest below it), as in the design.
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f).padding(top = 15.dp)) {
                        Text(name.ifBlank { handle }, color = colors.ink, fontSize = 24.sp, lineHeight = 28.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (uploading) "Uploading…" else "@$handle", color = colors.muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("Public profile", color = colors.muted, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 4.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Box(
                        Modifier
                            // Lift the photo 33 dp over the banner without moving the text beside it.
                            .layout { measurable, constraints ->
                                val placed = measurable.measure(constraints)
                                val lift = if (cover.isNotBlank()) 33.dp.roundToPx() else 0
                                layout(placed.width, placed.height - lift) { placed.place(0, -lift) }
                            }
                            .noRippleClickable(onClickLabel = "Change photo") { pick("avatar") },
                        contentAlignment = Alignment.BottomEnd
                    ) {
                        Box(
                            Modifier.size(104.dp).border(3.dp, colors.bg, CircleShape).padding(3.dp).clip(CircleShape).background(colors.tile),
                            contentAlignment = Alignment.Center
                        ) {
                            if (avatar.isNotBlank()) RemotePicture(avatar, Modifier.fillMaxSize())
                            else Icon(Ph.UserBold, null, tint = colors.muted, modifier = Modifier.size(46.dp))
                        }
                        Box(Modifier.size(30.dp).clip(CircleShape).background(colors.accent).border(2.dp, colors.bg, CircleShape), contentAlignment = Alignment.Center) {
                            Icon(Ph.PlusBold, null, tint = colors.onAccent, modifier = Modifier.size(15.dp))
                        }
                    }
                }
                // Full-width stats sit under the name and photo so Views is never squeezed beside the avatar.
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Stat(SupabaseApi.compact(state.following.size), "Following", Modifier.weight(1f)) { state.followingListOpen = true }
                    Stat(SupabaseApi.compact(followers), "Followers", Modifier.weight(1f))
                    Stat(SupabaseApi.compact(likesReceived), "Likes", Modifier.weight(1f))
                    Stat(SupabaseApi.compact(viewsReceived), "Views", Modifier.weight(1f))
                }
                Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp)) {
                    if (bio.isNotBlank() && bio != "Original videos only.") ProfileBio(bio)
                    else Row(
                        Modifier.clip(CircleShape).background(colors.tile).noRippleClickable { state.editingProfile = true }
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Ph.PlusBold, null, tint = colors.ink, modifier = Modifier.size(13.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add bio", color = colors.ink, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold)
                    }
                    if (link.isNotBlank()) {
                        val opener = LocalUriHandler.current
                        Row(
                            Modifier.padding(top = 8.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .noRippleClickable { runCatching { opener.openUri(link) } },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.Link, "Link", tint = colors.muted, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                link.substringAfter("://"), color = colors.ink, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                                textDecoration = TextDecoration.Underline, maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                }
                ProfileTabs(tab, tabsH) { tab = it }
            }
        }
        if (shown.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth().heightIn(min = with(density) { viewH.toDp() } - barH - tabsH).padding(start = 32.dp, end = 32.dp, top = 36.dp, bottom = 96.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_splash_icon), null, tint = OrbitTheme.colors.muted.copy(alpha = .55f), modifier = Modifier.size(88.dp))
                    Text(
                        when (tab) { 0 -> "Start your orbit"; 2 -> "Nothing liked yet"; 3 -> "Nothing saved yet"; else -> "Playlists are coming soon" },
                        color = OrbitTheme.colors.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold
                    )
                    Text(
                        when (tab) {
                            0 -> "Post something you made."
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
                        ) { Text("Upload", fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 12.dp)) }
                    }
                    if (tab == 1) {
                        Spacer(Modifier.height(20.dp))
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.tile)
                                .noRippleClickable { say("Playlists are coming soon") }.padding(vertical = 26.dp),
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
            item(span = { GridItemSpan(maxLineSpan) }) { Spacer(Modifier.height(10.dp)) }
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
            ProfileTabs(tab, tabsH, showLine = true) { tab = it }
        }
    }
    }

    if (state.editingProfile) {
        var draftName by remember { mutableStateOf(name) }
        var draftBio by remember { mutableStateOf(if (bio == "Original videos only.") "" else bio) }
        var draftLink by remember { mutableStateOf(link) }
        var draftUser by remember { mutableStateOf(handle) }
        var userHint by remember { mutableStateOf<String?>(null) }
        var saving by remember { mutableStateOf(false) }
        LaunchedEffect(draftUser) {
            if (!signedIn || draftUser == handle) { userHint = null; return@LaunchedEffect }
            userHint = usernameFormatError(draftUser)
            if (userHint != null) return@LaunchedEffect
            kotlinx.coroutines.delay(350)
            userHint = when (SupabaseApi.usernameAvailable(draftUser)) {
                true -> "Available"
                false -> "That username is taken."
                null -> null
            }
        }
        val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
        fun close() { state.editingProfile = false }
        fun save() {
            val n = draftName.trim(); val d = draftBio.trim()
            val l = draftLink.let { if (it.isBlank() || it.startsWith("http://") || it.startsWith("https://")) it else "https://$it" }
            if (l.isNotBlank() && !Regex("https?://[^ ]+\\.[^ ]+").matches(l)) return say("That link doesn't look right")
            saving = true
            scope.launch {
                if (signedIn && draftUser != handle) {
                    val userError = claimUsername(context, draftUser)
                    if (userError != null) {
                        saving = false
                        return@launch say(userError)
                    }
                }
                val ok = !signedIn || ProfileData.save(
                    context,
                    JSONObject().put("display_name", n).put("bio", d).put("link", if (l.isBlank()) JSONObject.NULL else l)
                )
                saving = false
                if (!ok) return@launch say("Couldn't save. Check your connection, or sign in again.")
                name = n; bio = d; if (signedIn) link = l
                prefs.edit().putString("profile_name", n).putString("profile_bio", d).putString("profile_link", link).apply()
                close()
                if (signedIn && draftUser != handle) (context as? android.app.Activity)?.recreate()
            }
        }
        androidx.activity.compose.BackHandler { close() }
        val c = OrbitTheme.colors
        Column(
            Modifier.fillMaxSize().background(c.bg)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("\u2190", color = c.ink, fontSize = 26.sp, modifier = Modifier.noRippleClickable { close() }.padding(end = 14.dp))
                Text("Edit profile", color = c.ink, fontSize = 22.sp, fontWeight = FontWeight.Black, letterSpacing = (-.6).sp, modifier = Modifier.weight(1f))
                Text(
                    if (saving) "Saving\u2026" else "Save", color = c.onAccent, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(c.accent)
                        .noRippleClickable(enabled = !saving) { save() }.padding(horizontal = 18.dp, vertical = 9.dp)
                )
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                Box(Modifier.fillMaxWidth().height(206.dp)) {
                    Box(
                        Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(18.dp)).background(if (cover.isNotBlank()) Color.Black else c.tile)
                            .noRippleClickable(onClickLabel = "Change cover") { pick("cover") }
                    ) {
                        if (cover.isNotBlank()) RemotePicture(cover, Modifier.fillMaxSize())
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
                    modifier = Modifier.align(Alignment.CenterHorizontally).noRippleClickable { pick("avatar") }.padding(10.dp)
                )
                EditCard("Identity") {
                    EditRow("Name") { EditField(draftName, { draftName = it.take(30) }, "Your name") }
                    EditRow("Username") {
                        if (signedIn) {
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("@", color = c.muted, fontSize = 15.sp)
                                    EditField(draftUser, { draftUser = cleanUsername(it) }, "username")
                                }
                                userHint?.let { Text(it, color = c.muted, fontSize = 12.sp) }
                            }
                        } else {
                            Text("@$handle", color = c.muted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        }
                        Text("Copy", color = c.ink, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.noRippleClickable {
                            clipboard.setText(androidx.compose.ui.text.AnnotatedString("@${if (signedIn) draftUser else handle}")); say("Copied")
                        }.padding(start = 10.dp))
                    }
                }
                EditCard("About") {
                    EditRow("Bio") { EditField(draftBio, { draftBio = it.take(150) }, "Say something about you", lines = 4) }
                    if (signedIn) EditRow("Link") { EditField(draftLink, { draftLink = it.trim().take(92) }, "Add a website") }
                }
                Text(
                    if (signedIn) "${draftBio.length}/150 \u00b7 Visible to everyone." else "Saved on this phone. Sign in to save it to your account.",
                    color = c.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp, bottom = 24.dp)
                )
            }
        }
    }
}

@Composable
private fun Stat(value: String, label: String, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    Column(
        modifier.then(
            if (onClick != null) Modifier.clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ) else Modifier
        ),
        horizontalAlignment = Alignment.Start
    ) {
        Text(
            value, color = OrbitTheme.colors.ink, fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis
        )
        Text(
            label, color = OrbitTheme.colors.muted, fontSize = 13.sp, lineHeight = 16.sp,
            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis
        )
    }
}

/** Two lines, then "… more". Tap to read it all. */
@Composable
private fun ProfileBio(bio: String) {
    val c = OrbitTheme.colors
    var expanded by remember(bio) { mutableStateOf(false) }
    // -1 = not measured yet. Once the bio is known to overflow, this is how many characters we keep before "… more".
    var keep by remember(bio) { mutableIntStateOf(-1) }
    val more = SpanStyle(color = c.muted, fontWeight = FontWeight.SemiBold)
    val tap = Modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { expanded = !expanded }
    when {
        expanded -> Text(
            buildAnnotatedString { append(bio); append("  "); withStyle(more) { append("less") } },
            color = c.ink, fontSize = 14.sp, lineHeight = 19.sp, modifier = tap
        )
        keep >= 0 -> Text(
            buildAnnotatedString { append(bio.take(keep).trimEnd()); append("… "); withStyle(more) { append("more") } },
            color = c.ink, fontSize = 14.sp, lineHeight = 19.sp, maxLines = 2, modifier = tap,
            // Too long still? Take one more character off until "… more" fits the second line.
            onTextLayout = { r -> if (r.hasVisualOverflow && keep > 1) keep -= 1 }
        )
        else -> Text(
            bio, color = c.ink, fontSize = 14.sp, lineHeight = 19.sp, maxLines = 2,
            onTextLayout = { r -> if (r.hasVisualOverflow) keep = (r.getLineEnd(1, visibleEnd = true) - 2).coerceAtLeast(1) }
        )
    }
}

/** Round button on the cover (translucent black) or on the page (tile colour). */
@Composable
private fun RoundButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onCover: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(CircleShape)
            .background(if (onCover) Color.Black.copy(alpha = .45f) else Color.Transparent)
            .noRippleClickable(onClickLabel = label, onClick = onClick),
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
            .noRippleClickable(onClickLabel = label, onClick = onClick)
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
private fun ProfileTabs(tab: Int, height: Dp, showLine: Boolean = false, onTab: (Int) -> Unit) {
    val c = OrbitTheme.colors
    Box(Modifier.fillMaxWidth().height(height)) {
        Row(Modifier.fillMaxSize()) {
            profileTabs.forEachIndexed { i, (label, icon) ->
                val on by animateFloatAsState(if (tab == i) 1f else 0f, label = "profileTab")
                Box(
                    Modifier.weight(1f).fillMaxHeight()
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onTab(i) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, label, tint = lerp(c.muted, c.ink, on), modifier = Modifier.size(24.dp))
                    Box(Modifier.align(Alignment.BottomCenter).width(26.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(c.ink.copy(alpha = on)))
                }
            }
        }
        if (showLine) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(1.dp).background(c.line))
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
            Modifier.fillMaxSize().clip(CircleShape).background(colors.bg).noRippleClickable(onClickLabel = "Change photo", onClick = onClick),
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
    val shadow = androidx.compose.ui.text.TextStyle(
        shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = .7f), androidx.compose.ui.geometry.Offset(0f, 1f), 5f)
    )
    // 3:4, square corners, a 1 dp gap: the grid reads as one block of video, not a set of cards.
    Box(
        Modifier.padding(.5.dp).aspectRatio(.75f)
            .background(OrbitTheme.colors.tile).noRippleCombinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Icon(Icons.Filled.PlayArrow, null, tint = OrbitTheme.colors.ink.copy(alpha = .25f), modifier = Modifier.align(Alignment.Center).size(34.dp))
        post.videoUrl?.let { VideoThumb(it, Modifier.fillMaxSize()) }
        val badge = when {
            post.views.isNotBlank() && post.views != "0" -> post.views to false
            post.likes.isNotBlank() && post.likes != "0" -> post.likes to true
            else -> null
        }
        badge?.let { (label, liked) ->
            Row(Modifier.align(Alignment.BottomStart).padding(horizontal = 8.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (liked) Ph.HeartBold else Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, style = shadow)
            }
        }
        // Pinned is a small glass badge with a pin, not a text label.
        if (pinned) Box(
            Modifier.align(Alignment.TopStart).padding(7.dp).size(24.dp).clip(CircleShape)
                .background(Color.Black.copy(alpha = .72f)).border(1.dp, Color.White.copy(alpha = .4f), CircleShape),
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Filled.PushPin, "Pinned", tint = Color.White, modifier = Modifier.size(13.dp)) }
    }
}

// A frame from the video itself, fetched a few at a time and kept in memory so scrolling doesn't re-download.
// Sized by bytes, not by count, so sharper previews can't push the app out of memory.
private val thumbCache = object : android.util.LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8).toInt().coerceAtMost(96 * 1024 * 1024)) {
    override fun sizeOf(key: String, value: Bitmap) = value.byteCount
}
private val thumbGate = Semaphore(3)

@Composable
private fun VideoThumb(url: String, modifier: Modifier = Modifier) {
    val frame by produceState<Bitmap?>(thumbCache.get(url), url) {
        if (value == null) {
            value = thumbGate.withPermit { withContext(Dispatchers.IO) { grabFrame(url) } }?.also { thumbCache.put(url, it) }
        }
    }
    frame?.let { Image(it.asImageBitmap(), null, modifier, contentScale = ContentScale.Crop, filterQuality = androidx.compose.ui.graphics.FilterQuality.High) }
}

private fun grabFrame(url: String): Bitmap? {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(url, HashMap())
        val durationUs = (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) * 1000
        // A few candidates through the clip (the first second is often shaky or dark); keep the sharpest, best-lit one.
        val times = if (durationUs > 4_000_000) listOf(.15, .35, .55).map { (durationUs * it).toLong() } else listOf(1_000_000L)
        var best: Bitmap? = null
        var bestScore = -1.0
        for (t in times) {
            val f = retriever.getFrameAtTime(t, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: continue
            val score = frameScore(f)
            if (score > bestScore) { best?.recycle(); best = f; bestScore = score } else f.recycle()
        }
        val full = best ?: return null
        val w = minOf(full.width, 540)
        val h = (full.height * w / full.width.toFloat()).toInt().coerceAtLeast(1)
        Bitmap.createScaledBitmap(full, w, h, true).also { if (it !== full) full.recycle() }
    } catch (e: Exception) {
        null
    } finally {
        runCatching { retriever.release() }
    }
}

/** Higher is a better cover: sharp edges, and neither near-black nor blown out. */
private fun frameScore(frame: Bitmap): Double {
    val w = 48
    val h = (frame.height * w / frame.width.toFloat()).toInt().coerceIn(8, 128)
    val small = Bitmap.createScaledBitmap(frame, w, h, true)
    val px = IntArray(w * h)
    small.getPixels(px, 0, w, 0, 0, w, h)
    if (small !== frame) small.recycle()
    val luma = DoubleArray(w * h) { i ->
        val c = px[i]
        0.299 * ((c shr 16) and 0xFF) + 0.587 * ((c shr 8) and 0xFF) + 0.114 * (c and 0xFF)
    }
    var edges = 0.0
    for (y in 0 until h - 1) for (x in 0 until w - 1) {
        val i = y * w + x
        edges += Math.abs(luma[i] - luma[i + 1]) + Math.abs(luma[i] - luma[i + w])
    }
    edges /= (w * h)
    val mean = luma.average()
    val light = (1.0 - Math.abs(mean - 120.0) / 160.0).coerceIn(0.2, 1.0)
    return edges * light
}

@Composable
private fun EditCard(title: String, rows: @Composable () -> Unit) {
    val c = OrbitTheme.colors
    Text(title.uppercase(), color = c.muted, fontSize = 11.sp, letterSpacing = 1.6.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.panel).padding(horizontal = 16.dp, vertical = 4.dp)) { rows() }
}

@Composable
private fun EditRow(label: String, value: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(vertical = 14.dp)) {
        Text(label, color = OrbitTheme.colors.muted, fontSize = 15.sp, modifier = Modifier.width(92.dp))
        value()
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.EditField(value: String, onChange: (String) -> Unit, hint: String, lines: Int = 1) {
    val c = OrbitTheme.colors
    androidx.compose.foundation.text.BasicTextField(
        value, onChange, singleLine = lines == 1, maxLines = lines,
        textStyle = androidx.compose.ui.text.TextStyle(color = c.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
        cursorBrush = androidx.compose.ui.graphics.SolidColor(c.ink),
        modifier = Modifier.weight(1f),
        decorationBox = { field ->
            Box {
                if (value.isEmpty()) Text(hint, color = c.muted.copy(alpha = .7f), fontSize = 15.sp)
                field()
            }
        }
    )
}

/** Prefer freshly fetched posts, then fill any still-missing keys from feeds already in memory. */
private fun mergeProfilePosts(primary: List<FeedPost>, fallback: List<FeedPost>): List<FeedPost> {
    val seen = LinkedHashSet<String>()
    val out = ArrayList<FeedPost>()
    for (post in primary + fallback) {
        if (post.videoUrl == null || !seen.add(post.key)) continue
        out.add(post)
    }
    return out
}
