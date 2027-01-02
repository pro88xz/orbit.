package com.devbangs.orbit

import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.foundation.border
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.layout.layout
import androidx.compose.runtime.SideEffect
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalUriHandler
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxHeight
import org.json.JSONArray
import org.json.JSONObject
import android.graphics.Bitmap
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
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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

private val profileTabs = listOf("Videos", "Liked", "Saved")
private val profileTabIcons get() = listOf(Ph.VideoBold to Ph.VideoFill, Ph.HeartBold to Ph.HeartFill, Ph.BookmarkSimpleBold to Ph.BookmarkSimpleFill)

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
        pillInk = c.bg,
        followFill = c.signal,
        followInk = c.onSignal,
        followBorder = c.signal,
        secondaryFill = c.bg,
        secondaryInk = c.ink,
        secondaryBorder = c.line,
    )
}

/** Your page: the head everyone's profile has, then your videos, what you liked and what you saved. */
@Composable
internal fun ProfileScreen(state: OrbitState) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("orbit", Context.MODE_PRIVATE) }
    val handle = remember { deviceHandle(context) }
    var name by remember { mutableStateOf(prefs.getString("profile_name", "").orEmpty()) }
    var bio by remember { mutableStateOf(prefs.getString("profile_bio", "").orEmpty()) }
    // No verification field exists yet, so the tick stays hidden. Flip this from the profile data once there is one.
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
        if (!Ages.limited) launch { Launches.refresh(context) }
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
    var knownAvatar by remember { mutableStateOf(prefs.getString("profile_avatar", "").orEmpty()) }
    var knownCover by remember { mutableStateOf(prefs.getString("profile_cover", "").orEmpty()) }
    val pictures = ProfilePictures.mine
    // Only for whoever is signed in: what somebody else chose on this phone is not theirs to see.
    val avatar = if (signedIn) pictures.shown(ProfilePictures.AVATAR, knownAvatar) else knownAvatar
    val cover = if (signedIn) pictures.shown(ProfilePictures.COVER, knownCover) else knownCover
    var pins by remember { mutableStateOf(emptyList<String>()) }
    fun say(text: String) = Notice.show(text)
    LaunchedEffect(handle, signedIn, state.reloadTick) {
        if (!signedIn) { link = ""; knownAvatar = ""; knownCover = ""; pins = emptyList(); return@LaunchedEffect }
        // Never call Session.ensure here: it can refresh over the network, and this effect runs on the main thread.
        val asked = System.currentTimeMillis()
        val p = ProfileData.fetchMineOrPublic(context, handle) ?: return@LaunchedEffect
        fun text(k: String) = if (p.isNull(k)) "" else p.optString(k)
        if (!p.isNull("display_name")) name = text("display_name")
        if (!p.isNull("bio")) bio = text("bio")
        link = text("link"); knownAvatar = text("avatar_url"); knownCover = text("cover_url")
        pictures.heard(asked)
        if (pictures.shown(ProfilePictures.AVATAR, knownAvatar).isBlank()) ProfileData.adoptGooglePhoto(context)?.let { knownAvatar = it }
        Avatars.set(handle, pictures.shown(ProfilePictures.AVATAR, knownAvatar))
        pins = p.optJSONArray("pinned")?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty()
        prefs.edit().putString("profile_link", link).putString("profile_avatar", knownAvatar).putString("profile_cover", knownCover)
            .putString("profile_name", name).putString("profile_bio", bio).apply()
    }
    var column by remember { mutableStateOf("avatar") }
    LaunchedEffect(handle, signedIn, Net.returns) {
        val account = withContext(Dispatchers.IO) { Session.userId(context) }
        if (signedIn && !account.isNullOrBlank()) pictures.resume(context, account, handle)
    }
    val pictureNote = when (if (signedIn) pictures.step else null) { ProfilePictures.Step.Saving -> "Saving"; ProfilePictures.Step.Waiting -> "Goes up when you're online"; null -> null }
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
        CropDialog(picture, if (round) 1f else OrbitFrame.coverRatio, round, if (round) 512 else 1280, { cropping = null }) { cut ->
            cropping = null
            scope.launch {
                val account = withContext(Dispatchers.IO) { Session.userId(context) }
                if (account.isNullOrBlank()) say("Sign in to add a photo") else pictures.choose(context, account, handle, target, cut)
            }
        }
    }
    fun pick(target: String) {
        if (!signedIn) say("Sign in to add a photo")
        else { column = target; picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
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
        SupabaseApi.profileStats(context, handle)?.let { (f, l, v) ->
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

    // The head is the first item and scrolls away. Once its tabs reach the top, a small bar with the photo, the name and
    // the same buttons takes over above them.
    val gridState = rememberLazyGridState()
    val density = LocalDensity.current
    val barH = OrbitFrame.topBar
    val tabsH = OrbitFrame.tab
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
    val columns = with(density) { orbitWindow.columns(viewW.toDp()) }

    // Light icons in the clock's row while a cover is behind it.
    SideEffect { state.coverUnderStatus = cover.isNotBlank() && collapse < 0.5f }
    val look = profileLook()
    val aboutMe = if (bio == "Original videos only.") "" else bio

    Box(Modifier.fillMaxSize().background(look.canvas).onSizeChanged { viewW = it.width; viewH = it.height }) {
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(columns),
        // Behind Edit profile there is nothing to see, and so nothing to read out to somebody who listens to the screen.
        modifier = Modifier.fillMaxSize().scrollMark(gridState).then(if (state.editingProfile) Modifier.clearAndSetSemantics {} else Modifier),
        contentPadding = PaddingValues(bottom = OrbitSpace.md),
        horizontalArrangement = Arrangement.spacedBy(OrbitFrame.gridGap),
        verticalArrangement = Arrangement.spacedBy(OrbitFrame.gridGap)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }, contentType = "head") {
            Column(Modifier.fillMaxWidth().onSizeChanged { headerPx = it.height }, horizontalAlignment = Alignment.CenterHorizontally) {
                val disc = if (cover.isBlank()) DiscStyle.Bare else DiscStyle.OverVideo
                ProfileHead(
                    handle, name, avatar, cover, aboutMe, link,
                    counts = listOf(
                        ProfileCount(SupabaseApi.compact(state.following.size), "Following") { state.followingListOpen = true },
                        ProfileCount(SupabaseApi.compact(followers), if (followers == 1) "Follower" else "Followers"),
                        ProfileCount(SupabaseApi.compact(likesReceived), "Likes")
                    ),
                    under = pictureNote ?: "@$handle",
                    onPhoto = { pick("avatar") }, onAddBio = { state.editingProfile = true },
                    // The cover is changed in Edit profile, with everything else about the profile.
                    left = {},
                    right = {
                        OrbitIconButton(Ph.UserPlusBold, "Add people", style = disc) { state.searchOpen = true }
                        OrbitIconButton(Ph.DotsThreeBold, "Settings", style = disc) { state.settingsOpen = true }
                    },
                    dock = {
                        // Promote is offered only with a video that can go, or one already out.
                        val out = Launches.out
                        val promotes = signedIn && !Ages.limited && (out.isNotEmpty() || sendable(mine).isNotEmpty())
                        ProfileDock(
                            DockSide(Ph.PencilSimpleBold, "Edit profile", if (promotes) "Edit" else "Edit profile") { state.editingProfile = true },
                            DockSide(Ph.ShareNetworkBold, "Share profile", if (promotes) "Share" else "Share profile") { shareProfile() },
                            third = if (!promotes) null else DockSide(Ph.TargetBold, if (out.isEmpty()) "Promote" else "Promoting") {
                                val launch = out.singleOrNull()
                                if (launch == null) state.promote(PromoteAt.Deck) else state.promote(PromoteAt.Deck, PromoteAt.Results(launch.id))
                            }
                        )
                    }
                )
                ProfileTabs(tab) { tab = it }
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
                    onAction = { state.reloadTick++ },
                    icon = Ph.PlanetBold
                )
            }
        } else if (shown.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                when (tab) {
                    0 -> Column(Modifier.fillMaxWidth().padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.lg), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Set up your profile", color = look.ink, style = OrbitText.section)
                        Text(
                            "Skip any of these. They only help people know you.",
                            color = look.mute, style = OrbitText.body, textAlign = TextAlign.Center, modifier = Modifier.padding(top = OrbitSpace.xxs, bottom = OrbitSpace.sm)
                        )
                        Column(Modifier.column(OrbitFrame.buttonMax)) {
                            SetupStep("Add a photo", avatar.isNotBlank()) { pick("avatar") }
                            SetupStep("Add a cover", cover.isNotBlank()) { pick("cover") }
                            SetupStep("Write a short bio", aboutMe.isNotBlank()) { state.editingProfile = true }
                        }
                        Spacer(Modifier.height(OrbitSpace.md))
                        OrbitButton("Make your first video", Modifier.column(OrbitFrame.buttonMax), ButtonRole.Signal, ButtonSize.Large) { state.createOpen = true }
                    }
                    1 -> EmptyState("Nothing liked yet", "Videos you like gather here.", icon = Ph.HeartBold)
                    else -> EmptyState("Nothing saved yet", "Saved videos stay private. Only you see them.", icon = Ph.BookmarkSimpleBold)
                }
            }
        } else {
            videoMosaic(shown, columns) { post, modifier, lead ->
                val url = post.videoUrl.orEmpty()
                VideoTile(post, pinned = tab == 0 && url in pins, onLongClick = if (tab == 0) ({ togglePin(url) }) else null, modifier = modifier, lead = lead) { state.play(post, shown) }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                val rows = VideoMosaic.rows(shown.size, columns)
                val used = rows * (viewW / columns.toFloat()) / OrbitFrame.tile
                val need = (viewH - with(density) { (barH + statusTop + tabsH).toPx() } - used).coerceAtLeast(0f)
                Spacer(Modifier.height(with(density) { need.toDp() }))
            }
        }
    }

    if (collapse > 0f) {
        Row(
            Modifier.align(Alignment.TopStart).fillMaxWidth().height(barH + statusTop)
                .graphicsLayer { alpha = collapse }.background(look.canvas).statusBarsPadding().padding(start = OrbitSpace.gutter, end = OrbitSpace.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OrbitAvatar(handle, OrbitPhoto.small, photo = avatar)
            Text(
                name.ifBlank { handle }, color = look.ink, style = OrbitText.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = OrbitSpace.sm)
            )
            OrbitIconButton(Ph.UserPlusBold, "Add people") { state.searchOpen = true }
            OrbitIconButton(Ph.DotsThreeBold, "Settings") { state.settingsOpen = true }
        }
    }
    if (tabsPinned) {
        Box(Modifier.align(Alignment.TopStart).offset(y = barH + statusTop).fillMaxWidth().background(look.canvas)) { ProfileTabs(tab) { tab = it } }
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
            OrbitTopBar("Edit profile", onBack = { close() }) {
                OrbitButton("Save", Modifier.padding(end = OrbitSpace.sm), ButtonRole.Signal, ButtonSize.Small, busy = saving) { save() }
            }
            Column(Modifier.align(Alignment.CenterHorizontally).weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = OrbitSpace.gutter).column()) {
                // Both pictures together, the way they sit on the profile. Tap either one to change it.
                Box(Modifier.fillMaxWidth().padding(bottom = OrbitPhoto.profile / 2)) {
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(OrbitFrame.coverRatio).clip(RoundedCornerShape(OrbitRadius.sheet)).background(OrbitVoid)
                            .noRippleClickable(onClickLabel = "Change cover") { pick("cover") },
                        // High enough that the photo never lies over it, however small the phone.
                        contentAlignment = Alignment.TopCenter
                    ) {
                        if (cover.isNotBlank()) RemotePicture(cover, Modifier.fillMaxSize(), widest = OrbitFrame.columnMax)
                        Row(
                            Modifier.padding(top = OrbitSpace.md).clip(RoundedCornerShape(OrbitRadius.pill)).background(OrbitVoid.copy(alpha = OrbitAlpha.control)).padding(horizontal = OrbitSpace.md, vertical = OrbitSpace.xs),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)
                        ) {
                            Icon(Ph.ImageBold, null, tint = OrbitBone, modifier = Modifier.size(OrbitIcon.button))
                            Text(if (cover.isBlank()) "Add a cover" else "Change cover", color = OrbitBone, style = OrbitText.label)
                        }
                    }
                    Box(Modifier.align(Alignment.BottomCenter).offset(y = OrbitPhoto.profile / 2).clip(CircleShape).background(look.canvas).padding(4.dp).noRippleClickable(onClickLabel = "Change photo") { pick("avatar") }) {
                        OrbitAvatar(handle, OrbitPhoto.profile, photo = avatar)
                    }
                    // Says that the photo can be changed. The tap belongs to the photo.
                    Box(
                        Modifier.align(Alignment.BottomCenter).offset(x = OrbitPhoto.profile * 0.36f, y = OrbitPhoto.profile / 2 - OrbitSpace.xxs).size(OrbitPhoto.small)
                            .clip(CircleShape).background(look.canvas).padding(3.dp).clip(CircleShape).background(look.ink.copy(alpha = OrbitAlpha.fill)),
                        contentAlignment = Alignment.Center
                    ) { Icon(Ph.CameraBold, null, tint = look.ink, modifier = Modifier.size(OrbitIcon.small)) }
                }
                pictureNote?.let { Text(it, color = look.mute, style = OrbitText.label, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = OrbitSpace.xs)) }
                EditCard("Identity") {
                    EditRow("Name") { EditField(draftName, { draftName = it.take(30) }, "Your name") }
                    EditRow("Username") {
                        if (signedIn) {
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("@", color = look.mute, fontSize = OrbitType.body)
                                    EditField(draftUser, { draftUser = cleanUsername(it) }, "username")
                                }
                                userHint?.let { Text(it, color = if (it == "Available") look.mute else OrbitClay, fontSize = OrbitType.meta, modifier = Modifier.padding(bottom = OrbitSpace.sm)) }
                            }
                        } else {
                            Text("@$handle", color = look.mute, fontSize = OrbitType.body, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(vertical = 14.dp))
                        }
                        Text("Copy", color = look.ink, fontSize = OrbitType.label, fontWeight = FontWeight.Bold, modifier = Modifier.noRippleClickable {
                            clipboard.setText(androidx.compose.ui.text.AnnotatedString("@${if (signedIn) draftUser else handle}")); say("Copied")
                        }.padding(start = OrbitSpace.md, top = 14.dp, bottom = 14.dp))
                    }
                }
                EditCard("About") {
                    EditRow("Bio") { EditField(draftBio, { draftBio = it.take(150) }, "Say something about you", lines = 4) }
                    if (signedIn) EditRow("Link") { EditField(draftLink, { draftLink = it.trim().take(92) }, "Add a website") }
                }
                Text(
                    if (signedIn) "${draftBio.length}/150 \u00b7 Visible to everyone." else "Saved on this phone. Sign in to save it to your account.",
                    color = look.mute, fontSize = OrbitType.meta, modifier = Modifier.padding(start = 4.dp, top = 16.dp, bottom = 28.dp)
                )
            }
        }
    }
}

/** Two lines, then "… more". Tap to read it all. */
@Composable
internal fun ProfileBio(bio: String) {
    val look = profileLook()
    var expanded by remember(bio) { mutableStateOf(false) }
    // -1 = not measured yet. Once the bio is known to overflow, this is how many characters we keep before "… more".
    var keep by remember(bio) { mutableIntStateOf(-1) }
    val more = SpanStyle(color = look.ink, fontWeight = FontWeight.Bold)
    val tap = Modifier.noRippleClickable { expanded = !expanded }
    val bioColor = look.bio
    when {
        expanded -> Text(
            buildAnnotatedString { append(bio); append("  "); withStyle(more) { append("less") } },
            color = bioColor, style = OrbitText.body.copy(textAlign = TextAlign.Center), modifier = tap
        )
        keep >= 0 -> Text(
            buildAnnotatedString { append(bio.take(keep).trimEnd()); append("… "); withStyle(more) { append("more") } },
            color = bioColor, style = OrbitText.body.copy(textAlign = TextAlign.Center), maxLines = 2, modifier = tap,
            onTextLayout = { r -> if (r.hasVisualOverflow && keep > 1) keep -= 1 }
        )
        else -> Text(
            bio, color = bioColor, style = OrbitText.body.copy(textAlign = TextAlign.Center), maxLines = 2,
            onTextLayout = { r -> if (r.hasVisualOverflow) keep = (r.getLineEnd(1, visibleEnd = true) - 2).coerceAtLeast(1) }
        )
    }
}

/** Videos, liked and saved, the same on the page and in the bar at the top of it. */
@Composable
private fun ProfileTabs(tab: Int, onTab: (Int) -> Unit) {
    OrbitTabs(profileTabs, tab, Modifier.fillMaxWidth(), OrbitText.body, even = true, icons = profileTabIcons, onChoose = onTab)
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun VideoTile(post: FeedPost, pinned: Boolean, onLongClick: (() -> Unit)?, modifier: Modifier = Modifier.aspectRatio(OrbitFrame.tile), lead: Boolean = false, onClick: () -> Unit) {
    val shadow = androidx.compose.ui.text.TextStyle(
        shadow = androidx.compose.ui.graphics.Shadow(OrbitVoid.copy(alpha = OrbitAlpha.panel), androidx.compose.ui.geometry.Offset(0f, 1f), 5f)
    )
    val placeholder = OrbitTheme.colors.ink.copy(alpha = OrbitAlpha.wash)
    Box(
        modifier.clip(RoundedCornerShape(OrbitRadius.compact))
            .background(placeholder).noRippleCombinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        post.videoUrl?.let { VideoThumb(it, Modifier.fillMaxSize(), post.coverMs) }
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(if (lead) 96.dp else 44.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, OrbitVoid.copy(alpha = OrbitAlpha.panel))))
        )
        val viewsLabel = when {
            post.viewCount > 0 -> SupabaseApi.compact(post.viewCount)
            post.views.isNotBlank() -> post.views
            else -> "0"
        }
        // The lead of a block has room to say what it is.
        if (lead && post.description.isNotBlank()) Text(
            post.description, color = OrbitBone, style = OrbitText.label.copy(shadow = overVideoShadow()), maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).padding(start = OrbitSpace.xs, end = OrbitSpace.xs, bottom = 28.dp)
        )
        Row(Modifier.align(Alignment.BottomStart).padding(horizontal = 8.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Ph.PlayFill, null, tint = OrbitBone, modifier = Modifier.size(12.dp))
            Spacer(Modifier.width(4.dp))
            Text(
                viewsLabel, color = OrbitBone, fontSize = OrbitType.meta, fontWeight = FontWeight.SemiBold, style = shadow.copy(fontFeatureSettings = "tnum")
            )
        }
        if (pinned) Box(
            Modifier.align(Alignment.TopStart).padding(7.dp).size(22.dp).clip(CircleShape)
                .background(OrbitVoid.copy(alpha = OrbitAlpha.control)).border(1.dp, OrbitBone.copy(alpha = OrbitAlpha.edge), CircleShape),
            contentAlignment = Alignment.Center
        ) { Icon(Ph.PushPinFill, "Pinned", tint = OrbitBone, modifier = Modifier.size(12.dp)) }
    }
}

// A frame from the video itself, fetched a few at a time and kept in memory so scrolling doesn't re-download.
// Sized by bytes, not by count, so sharper previews can't push the app out of memory.
private val thumbCache = object : android.util.LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8).toInt().coerceAtMost(96 * 1024 * 1024)) {
    override fun sizeOf(key: String, value: Bitmap) = value.byteCount
}
private val thumbGate = Semaphore(3)

/** The picture of a video, shared by everything on screen that shows it. */
@Composable
internal fun rememberThumb(url: String, coverMs: Int? = null): Bitmap? {
    val context = LocalContext.current
    val key = VideoThumbs.key(url, coverMs)
    val frame by produceState<Bitmap?>(thumbCache.get(key), key) {
        if (value == null) {
            value = thumbGate.withPermit {
                withContext(Dispatchers.IO) { VideoThumbs.load(context.applicationContext, url, coverMs) }
            }?.also { thumbCache.put(key, it) }
        }
    }
    return frame
}

@Composable
internal fun VideoThumb(url: String, modifier: Modifier = Modifier, coverMs: Int? = null) {
    rememberThumb(url, coverMs)?.let { Image(it.asImageBitmap(), null, modifier, contentScale = ContentScale.Crop, filterQuality = androidx.compose.ui.graphics.FilterQuality.High) }
}

@Composable
private fun EditCard(title: String, rows: @Composable () -> Unit) {
    val look = profileLook()
    Text(title.uppercase(), color = look.mute, fontSize = OrbitType.micro, letterSpacing = 1.6.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(OrbitRadius.input)).background(look.panel)
            .border(1.dp, look.hairline, RoundedCornerShape(OrbitRadius.input))
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) { rows() }
}

@Composable
/** The whole height of a row belongs to its field, so a tap anywhere beside the words starts writing. */
private fun EditRow(label: String, value: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    val look = profileLook()
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
        Text(label, color = look.mute, fontSize = OrbitType.body, modifier = Modifier.padding(vertical = 14.dp).width(92.dp))
        value()
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.EditField(value: String, onChange: (String) -> Unit, hint: String, lines: Int = 1) {
    val look = profileLook()
    androidx.compose.foundation.text.BasicTextField(
        value, onChange, singleLine = lines == 1, maxLines = lines,
        textStyle = androidx.compose.ui.text.TextStyle(color = look.ink, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold),
        cursorBrush = androidx.compose.ui.graphics.SolidColor(look.ink),
        modifier = Modifier.weight(1f),
        decorationBox = { field ->
            Box(Modifier.padding(vertical = 14.dp)) {
                if (value.isEmpty()) Text(hint, color = look.mute.copy(alpha = .7f), fontSize = OrbitType.body)
                field()
            }
        }
    )
}

@Composable
private fun SetupStep(label: String, done: Boolean, onClick: () -> Unit) {
    val c = OrbitTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = OrbitSpace.touch).noRippleClickable(enabled = !done, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)
    ) {
        Box(
            Modifier.size(24.dp).clip(CircleShape).background(if (done) c.signal else Color.Transparent).border(1.dp, if (done) Color.Transparent else c.ink.copy(alpha = OrbitAlpha.edge), CircleShape),
            contentAlignment = Alignment.Center
        ) { if (done) Icon(Ph.CheckBold, "Done", tint = c.onSignal, modifier = Modifier.size(12.dp)) }
        Text(label, color = if (done) c.muted else c.ink, style = OrbitText.body, modifier = Modifier.weight(1f))
        if (!done) Icon(Ph.CaretRightBold, null, tint = c.muted, modifier = Modifier.size(OrbitIcon.small))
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
