package com.devbangs.orbit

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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

private val profileTabs = listOf("Videos" to Ph.SquaresFourBold, "Liked" to Ph.HeartBold, "Saved" to Ph.BookmarkSimpleBold)

internal data class ProfileLook(
    val canvas: Color,
    val raised: Color,
    val panel: Color,
    val chip: Color,
    val link: Color,
    val tile: Color,
    val hairline: Color,
    val hairlineStrong: Color,
    val tabHairline: Color,
    val ink: Color,
    val mute: Color,
    val bio: Color,
    val halo: Color,
    val pill: Color,
    val pillInk: Color,
    val followFill: Color,
    val followInk: Color,
    val followBorder: Color,
    val secondaryFill: Color,
    val secondaryInk: Color,
    val secondaryBorder: Color,
)

@Composable
internal fun profileLook(): ProfileLook {
    val c = OrbitTheme.colors
    return ProfileLook(
        canvas = c.bg,
        raised = c.bg,
        panel = c.bg,
        chip = c.bg,
        link = c.bg,
        tile = c.bg,
        hairline = c.line,
        hairlineStrong = c.line,
        tabHairline = c.line,
        ink = c.ink,
        mute = c.muted,
        bio = c.ink,
        halo = c.ink,
        pill = c.ink,
        pillInk = c.onAccent,
        followFill = c.accent,
        followInk = c.onAccent,
        followBorder = c.accent,
        secondaryFill = c.bg,
        secondaryInk = c.ink,
        secondaryBorder = c.line,
    )
}

/** Lifted card fill: pure white in Light, a hair above black in Dark. Page canvas stays pure. */
@Composable
internal fun profileCardFill(): Color = OrbitTheme.colors.bg

@Composable
internal fun profileHairline(): Color =
    if (OrbitTheme.colors.isDark) OrbitBone.copy(alpha = 0.14f) else OrbitVoid.copy(alpha = 0.06f)

@Composable
internal fun Modifier.liftedProfile(
    shape: Shape,
    radius: Dp,
    blurRadius: Dp,
    offsetY: Dp,
    shadowAlpha: Float,
    fill: Color = profileCardFill(),
    hairline: Boolean = true,
): Modifier {
    val line = profileHairline()
    var next = this
        .softDropShadow(
            color = OrbitVoid.copy(alpha = shadowAlpha),
            borderRadius = radius,
            blurRadius = blurRadius,
            offsetY = offsetY,
        )
        .clip(shape)
        .background(fill)
    if (hairline) next = next.border(0.8.dp, line, shape)
    return next
}

/**
 * Your page. Closed-ring halo and a compact telemetry header so two rows of video sit on screen.
 * Dark mode is pure black; light mode is pure white. Everything on it is real:
 * your videos, what you liked, what you saved.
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
    /** Your videos could not be loaded, so an empty grid must not read as a brand-new account. */
    var orbitFailed by remember { mutableStateOf(false) }
    LaunchedEffect(handle, signedInEarly, state.reloadTick, state.likedPosts.toList(), state.savedPosts.toList()) {
        if (!signedInEarly) {
            likedRemote = emptyList()
            savedRemote = emptyList()
            return@LaunchedEffect
        }
        val orbitResult = runCatching { SupabaseApi.fetchYourOrbit(context) }
        orbitResult.getOrNull()?.let { state.yourOrbitPosts = it }
        orbitFailed = orbitResult.isFailure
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
        // Never call Session.ensure here: it can refresh over the network, and this effect runs on the main thread.
        val p = ProfileData.fetchMineOrPublic(context, handle) ?: return@LaunchedEffect
        fun text(k: String) = if (p.isNull(k)) "" else p.optString(k)
        if (!p.isNull("display_name")) name = text("display_name")
        if (!p.isNull("bio")) bio = text("bio")
        link = text("link"); avatar = text("avatar_url"); cover = text("cover_url")
        if (avatar.isBlank()) ProfileData.adoptGooglePhoto(context)?.let { avatar = it }
        Avatars.set(handle, avatar)
        pins = p.optJSONArray("pinned")?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty()
        prefs.edit().putString("profile_link", link).putString("profile_avatar", avatar).putString("profile_cover", cover)
            .putString("profile_name", name).putString("profile_bio", bio).apply()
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
    val shown = when (tab) { 0 -> mine.sortedBy { it.videoUrl !in pins }; 1 -> liked; 2 -> saved; else -> emptyList() }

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
    val gridState = rememberLazyGridState()
    val density = LocalDensity.current
    val barH = 56.dp
    val tabsH = 50.dp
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

    SideEffect { state.coverUnderStatus = false }
    val look = profileLook()

    Box(Modifier.fillMaxSize().background(look.canvas).onSizeChanged { viewW = it.width; viewH = it.height }) {
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(3),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 2.dp, end = 2.dp, bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.fillMaxWidth().onSizeChanged { headerPx = it.height }) {
                Row(
                    Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Spacer(Modifier.weight(1f))
                    HaloAction(Ph.UserPlusBold, "Add people") { state.searchOpen = true }
                    HaloAction(Ph.DotsThreeBold, "Settings") { state.settingsOpen = true }
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    LiftedAvatar(handle, avatar) { pick("avatar") }
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            name.ifBlank { handle }, color = look.ink, fontSize = 22.sp, lineHeight = 26.sp,
                            fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                        if (verified) {
                            Spacer(Modifier.width(6.dp))
                            Icon(Icons.Outlined.VerifiedUser, "Verified", tint = look.ink, modifier = Modifier.size(16.dp))
                        }
                    }
                    Text(
                        if (uploading) "Uploading…" else "@$handle",
                        color = look.mute, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                    if (bio.isNotBlank() && bio != "Original videos only.") {
                        Box(Modifier.padding(top = 14.dp), contentAlignment = Alignment.Center) { ProfileBio(bio) }
                    } else {
                        Text(
                            "Add bio", color = look.mute, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(top = 8.dp).noRippleClickable { state.editingProfile = true }
                        )
                    }
                    if (link.isNotBlank()) {
                        val opener = LocalUriHandler.current
                        Text(
                            link.substringAfter("://").trimEnd('/'),
                            color = look.ink, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 10.dp).noRippleClickable { runCatching { opener.openUri(link) } }
                        )
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Stat(SupabaseApi.compact(state.following.size), "Following", Modifier.weight(1f)) { state.followingListOpen = true }
                    Stat(SupabaseApi.compact(followers), "Followers", Modifier.weight(1f))
                    Stat(SupabaseApi.compact(likesReceived), "Likes", Modifier.weight(1f))
                }
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ProfileOutlinePill("Edit profile", Modifier.weight(1f)) { state.editingProfile = true }
                    ProfileOutlinePill("Share profile", Modifier.weight(1f)) { shareProfile() }
                    ProfilePublishPill(Modifier.weight(1f)) { state.createOpen = true }
                }
                Spacer(Modifier.height(12.dp))
                ProfileTabs(tab, tabsH) { tab = it }
            }
        }
        if (shown.isEmpty() && signedIn && !state.yourOrbitReady) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                SkeletonGrid("Loading profile", ink = look.ink)
            }
        } else if (shown.isEmpty() && orbitFailed) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                EmptyState(
                    title = "You're offline",
                    body = "Your videos will show here when you're connected again.",
                    action = "Try again",
                    onAction = { state.reloadTick++ }
                )
            }
        } else if (shown.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 96.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (tab == 0) {
                        Text("Set up your profile", color = look.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "A few steps make a new account feel finished. You can skip any of them.",
                            color = look.mute, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp, bottom = 14.dp)
                        )
                        SetupStep("Add a photo", avatar.isNotBlank()) { state.editingProfile = true }
                        SetupStep("Write a short bio", bio.isNotBlank() && bio != "Original videos only.") { state.editingProfile = true }
                        SetupStep("Publish your first original video", false) { state.createOpen = true }
                        Spacer(Modifier.height(16.dp))
                        ProfilePublishPill { state.createOpen = true }
                    } else {
                        Text(
                            if (tab == 1) "Nothing liked yet" else "Nothing saved yet",
                            color = look.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold
                        )
                        Text(
                            if (tab == 1) "Videos you like will gather here." else "Saved videos stay private. Only you see them.",
                            color = look.mute, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp)
                        )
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
                .graphicsLayer { alpha = collapse }.background(look.canvas).statusBarsPadding().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HaloAvatar(handle, avatar, 36.dp, showBadge = false) { pick("avatar") }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(name.ifBlank { handle }, color = look.ink, fontSize = 16.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("@$handle", color = look.mute, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            HaloAction(Ph.PencilSimpleLineBold, "Edit profile") { state.editingProfile = true }
            Spacer(Modifier.width(12.dp))
            HaloAction(Ph.UserPlusBold, "Add people") { state.searchOpen = true }
            Spacer(Modifier.width(12.dp))
            HaloAction(Ph.DotsThreeBold, "Settings") { state.settingsOpen = true }
        }
    }
    if (tabsPinned) {
        Box(Modifier.align(Alignment.TopStart).offset(y = barH + statusTop).fillMaxWidth().background(look.canvas).padding(bottom = 8.dp)) {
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
            userHint = when (SupabaseApi.usernameAvailable(context, draftUser)) {
                true -> "Available"
                false -> "That username is taken."
                null -> null
            }
        }
        val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
        fun close() { state.editingProfile = false }
        fun save() {
            val n = draftName.trim(); val d = draftBio.trim()
            val l = normalizedProfileLink(draftLink)
            if (!profileLinkLooksValid(l)) return say("That link doesn't look right")
            saving = true
            scope.launch {
                if (signedIn && draftUser != handle) {
                    val userError = claimUsername(context, draftUser)
                    if (userError != null) {
                        saving = false
                        return@launch say(userError)
                    }
                }
                val ok = !signedIn || ProfileData.save(context, profileDetailsPayload(n, d, l))
                saving = false
                if (!ok) return@launch say("Couldn't save. Check your connection, or sign in again.")
                name = n; bio = d; if (signedIn) link = l
                prefs.edit().putString("profile_name", n).putString("profile_bio", d).putString("profile_link", link).apply()
                close()
                if (signedIn && draftUser != handle) (context as? android.app.Activity)?.recreate()
            }
        }
        androidx.activity.compose.BackHandler { close() }
        Column(
            Modifier.fillMaxSize().background(look.canvas)
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("\u2190", color = look.ink, fontSize = 26.sp, modifier = Modifier.noRippleClickable { close() }.padding(end = 14.dp))
                Text("Edit profile", color = look.ink, fontSize = 22.sp, fontWeight = FontWeight.Black, letterSpacing = (-.6).sp, modifier = Modifier.weight(1f))
                Text(
                    if (saving) "Saving\u2026" else "Save", color = look.followInk, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .softDropShadow(OrbitVoid.copy(alpha = 0.24f), 12.dp, 14.dp, 5.dp)
                        .clip(RoundedCornerShape(12.dp)).background(look.followFill)
                        .noRippleClickable(enabled = !saving) { save() }.padding(horizontal = 18.dp, vertical = 9.dp)
                )
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                    HaloAvatar(handle, avatar, 88.dp, showBadge = false) { pick("avatar") }
                }
                Text(
                    if (uploading) "Uploading\u2026" else "Change photo", color = look.ink, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.CenterHorizontally).noRippleClickable { pick("avatar") }.padding(10.dp)
                )
                EditCard("Identity") {
                    EditRow("Name") { EditField(draftName, { draftName = it.take(30) }, "Your name") }
                    EditRow("Username") {
                        if (signedIn) {
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("@", color = look.mute, fontSize = 15.sp)
                                    EditField(draftUser, { draftUser = cleanUsername(it) }, "username")
                                }
                                userHint?.let { Text(it, color = if (it == "Available") look.mute else OrbitClay, fontSize = 12.sp) }
                            }
                        } else {
                            Text("@$handle", color = look.mute, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        }
                        Text("Copy", color = look.ink, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.noRippleClickable {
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
                    color = look.mute, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp, top = 16.dp, bottom = 28.dp)
                )
            }
        }
    }
}

@Composable
internal fun Stat(value: String, label: String, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val look = profileLook()
    Column(
        modifier.then(
            if (onClick != null) Modifier.clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ) else Modifier
        ),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            value, color = look.ink, fontSize = 17.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
            style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum")
        )
        Spacer(Modifier.height(2.dp))
        Text(
            label, color = look.mute, fontSize = 10.sp, lineHeight = 12.sp,
            fontWeight = FontWeight.Medium, letterSpacing = 0.8.sp,
            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis
        )
    }
}

/** Two lines, then "… more". Tap to read it all. */
@Composable
internal fun ProfileBio(bio: String) {
    val look = profileLook()
    var expanded by remember(bio) { mutableStateOf(false) }
    // -1 = not measured yet. Once the bio is known to overflow, this is how many characters we keep before "… more".
    var keep by remember(bio) { mutableIntStateOf(-1) }
    val more = SpanStyle(color = look.mute, fontWeight = FontWeight.SemiBold)
    val tap = Modifier.noRippleClickable { expanded = !expanded }
    val bioColor = look.bio
    when {
        expanded -> Text(
            buildAnnotatedString { append(bio); append("  "); withStyle(more) { append("less") } },
            color = bioColor, fontSize = 14.sp, lineHeight = 21.sp, modifier = tap
        )
        keep >= 0 -> Text(
            buildAnnotatedString { append(bio.take(keep).trimEnd()); append("… "); withStyle(more) { append("more") } },
            color = bioColor, fontSize = 14.sp, lineHeight = 21.sp, maxLines = 2, modifier = tap,
            onTextLayout = { r -> if (r.hasVisualOverflow && keep > 1) keep -= 1 }
        )
        else -> Text(
            bio, color = bioColor, fontSize = 14.sp, lineHeight = 21.sp, maxLines = 2,
            onTextLayout = { r -> if (r.hasVisualOverflow) keep = (r.getLineEnd(1, visibleEnd = true) - 2).coerceAtLeast(1) }
        )
    }
}

@Composable
internal fun HaloAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    val look = profileLook()
    Box(
        Modifier.size(36.dp)
            .liftedProfile(CircleShape, 18.dp, 10.dp, 3.dp, 0.08f)
            .noRippleClickable(onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Icon(icon, label, tint = look.ink, modifier = Modifier.size(18.dp)) }
}

@Composable
internal fun HaloAvatar(handle: String, photo: String, diameter: Dp, showBadge: Boolean = true, onClick: () -> Unit) {
    val look = profileLook()
    Box(
        Modifier.size(diameter).clip(CircleShape).background(look.raised)
            .noRippleClickable(onClickLabel = "Change photo", onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            handle.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?",
            color = look.ink, fontSize = (diameter.value * 0.34f).sp, fontWeight = FontWeight.Bold
        )
        if (photo.isNotBlank()) RemotePicture(photo, Modifier.fillMaxSize())
    }
}

/** Round button on the cover (translucent black) or on the page (tile colour). */
@Composable
private fun RoundButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onCover: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(40.dp).clip(CircleShape)
            .background(if (onCover) OrbitVoid.copy(alpha = .45f) else Color.Transparent)
            .noRippleClickable(onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Icon(icon, label, tint = if (onCover) OrbitBone else OrbitTheme.colors.ink, modifier = Modifier.size(22.dp)) }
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

@Composable
internal fun ProfileOutlinePill(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val look = profileLook()
    Box(
        modifier.height(44.dp)
            .liftedProfile(RoundedCornerShape(22.dp), 22.dp, 18.dp, 6.dp, 0.14f, fill = if (OrbitTheme.colors.isDark) OrbitTheme.colors.panel else Color.White)
            .noRippleClickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label, color = look.ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center
        )
    }
}

@Composable
internal fun ProfilePublishPill(modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.height(44.dp).liftedProfile(RoundedCornerShape(22.dp), 22.dp, 18.dp, 6.dp, 0.14f, fill = OrbitSignal, hairline = false)
            .noRippleClickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Ph.PlusBold, null, tint = OrbitVoid, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text("Publish", color = OrbitVoid, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
    }
}

/** Videos / Liked / Saved. Active tab is a Void/Bone underline, never Signal. */
@Composable
private fun ProfileTabs(tab: Int, height: Dp, showLine: Boolean = false, onTab: (Int) -> Unit) {
    val look = profileLook()
    Row(Modifier.fillMaxWidth().height(height), verticalAlignment = Alignment.CenterVertically) {
        profileTabs.forEachIndexed { i, (label, icon) ->
            val active = tab == i
            Column(
                Modifier.weight(1f).fillMaxHeight().noRippleClickable { onTab(i) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon, label, tint = if (active) look.ink else look.mute, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        label, color = if (active) look.ink else look.mute, fontSize = 13.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1, softWrap = false
                    )
                }
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier.width(28.dp).height(2.dp)
                        .background(if (active) look.ink else Color.Transparent)
                )
            }
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun VideoTile(post: FeedPost, pinned: Boolean, onLongClick: (() -> Unit)?, onClick: () -> Unit) {
    val shadow = androidx.compose.ui.text.TextStyle(
        shadow = androidx.compose.ui.graphics.Shadow(OrbitVoid.copy(alpha = .7f), androidx.compose.ui.geometry.Offset(0f, 1f), 5f)
    )
    val placeholder = if (OrbitTheme.colors.isDark) OrbitVoid else OrbitBone.copy(alpha = 0.72f)
    Box(
        Modifier.aspectRatio(3f / 4f).clip(RoundedCornerShape(4.dp))
            .background(placeholder).noRippleCombinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        post.videoUrl?.let { VideoThumb(it, Modifier.fillMaxSize()) }
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(44.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, OrbitVoid.copy(alpha = .78f))))
        )
        val viewsLabel = when {
            post.viewCount > 0 -> SupabaseApi.compact(post.viewCount)
            post.views.isNotBlank() -> post.views
            else -> "0"
        }
        Row(Modifier.align(Alignment.BottomStart).padding(horizontal = 8.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.PlayArrow, null, tint = OrbitBone, modifier = Modifier.size(13.dp))
            Spacer(Modifier.width(4.dp))
            Text(
                viewsLabel, color = OrbitBone, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, style = shadow.copy(fontFeatureSettings = "tnum")
            )
        }
        if (pinned) Box(
            Modifier.align(Alignment.TopStart).padding(7.dp).size(22.dp).clip(CircleShape)
                .background(OrbitVoid.copy(alpha = .62f)).border(1.dp, OrbitBone.copy(alpha = .22f), CircleShape),
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Filled.PushPin, "Pinned", tint = OrbitBone, modifier = Modifier.size(12.dp)) }
    }
}

// A frame from the video itself, fetched a few at a time and kept in memory so scrolling doesn't re-download.
// Sized by bytes, not by count, so sharper previews can't push the app out of memory.
private val thumbCache = object : android.util.LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8).toInt().coerceAtMost(96 * 1024 * 1024)) {
    override fun sizeOf(key: String, value: Bitmap) = value.byteCount
}
private val thumbGate = Semaphore(3)

@Composable
internal fun VideoThumb(url: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val frame by produceState<Bitmap?>(thumbCache.get(url), url) {
        if (value == null) {
            value = thumbGate.withPermit {
                withContext(Dispatchers.IO) { VideoThumbs.load(context.applicationContext, url) }
            }?.also { thumbCache.put(url, it) }
        }
    }
    frame?.let { Image(it.asImageBitmap(), null, modifier, contentScale = ContentScale.Crop, filterQuality = androidx.compose.ui.graphics.FilterQuality.High) }
}

@Composable
private fun EditCard(title: String, rows: @Composable () -> Unit) {
    val look = profileLook()
    Text(title.uppercase(), color = look.mute, fontSize = 11.sp, letterSpacing = 1.6.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(look.panel)
            .border(1.dp, look.hairline, RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) { rows() }
}

@Composable
private fun EditRow(label: String, value: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    val look = profileLook()
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(vertical = 14.dp)) {
        Text(label, color = look.mute, fontSize = 15.sp, modifier = Modifier.width(92.dp))
        value()
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.EditField(value: String, onChange: (String) -> Unit, hint: String, lines: Int = 1) {
    val look = profileLook()
    androidx.compose.foundation.text.BasicTextField(
        value, onChange, singleLine = lines == 1, maxLines = lines,
        textStyle = androidx.compose.ui.text.TextStyle(color = look.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
        cursorBrush = androidx.compose.ui.graphics.SolidColor(look.ink),
        modifier = Modifier.weight(1f),
        decorationBox = { field ->
            Box {
                if (value.isEmpty()) Text(hint, color = look.mute.copy(alpha = .7f), fontSize = 15.sp)
                field()
            }
        }
    )
}

@Composable
private fun SetupStep(label: String, done: Boolean, onClick: () -> Unit) {
    val look = profileLook()
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp).noRippleClickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(if (done) "Done" else "Next", color = look.mute, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(44.dp))
        Text(label, color = look.ink, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
    }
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

/** The photo, or the first letter, raised off the page. Used on your profile and on other people's. */
@Composable
internal fun LiftedAvatar(handle: String, photo: String, onClick: () -> Unit) {
    val ink = OrbitTheme.colors.ink
    Box(Modifier.liftedProfile(CircleShape, 48.dp, 24.dp, 8.dp, 0.16f).noRippleClickable(onClick = onClick).padding(4.dp)) {
        Box(Modifier.size(88.dp).clip(CircleShape).background(ink.copy(alpha = .06f)), contentAlignment = Alignment.Center) {
            Text(handle.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?", color = ink, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            if (photo.isNotBlank()) RemotePicture(photo, Modifier.fillMaxSize())
        }
    }
}
