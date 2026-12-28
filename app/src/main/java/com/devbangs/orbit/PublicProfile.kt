package com.devbangs.orbit

import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/** Another person's public page, in the same signature profile language as Your profile. */
@Composable
internal fun PublicProfileScreen(state: OrbitState, handle: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val me = remember { deviceHandle(context) }
    val signedIn = Auth.email(context) != null
    var loading by remember(handle) { mutableStateOf(true) }
    var missing by remember(handle) { mutableStateOf(false) }
    var offline by remember(handle) { mutableStateOf(false) }
    var postsFailed by remember(handle) { mutableStateOf(false) }
    var attempt by remember(handle) { mutableIntStateOf(0) }
    var profile by remember(handle) { mutableStateOf<PublicProfile?>(null) }
    var posts by remember(handle) { mutableStateOf<List<FeedPost>>(emptyList()) }
    var cover by remember(handle) { mutableStateOf("") }
    var followers by remember(handle) { mutableIntStateOf(0) }
    var likes by remember(handle) { mutableIntStateOf(0) }
    var views by remember(handle) { mutableIntStateOf(0) }
    var followingThem by remember(handle) { mutableStateOf(handle in state.following) }
    var theyFollowMe by remember(handle) { mutableStateOf(false) }
    var asked by remember(handle, state.requested) { mutableStateOf(handle.lowercase() in state.requested) }
    var menu by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<SafetyAction?>(null) }
    var statsReady by remember(handle) { mutableStateOf(false) }
    var postsReady by remember(handle) { mutableStateOf(false) }
    val opener = LocalUriHandler.current
    val look = profileLook()

    LaunchedEffect(handle, state.reloadTick, signedIn, attempt) {
        loading = true
        missing = false
        offline = false
        val answer = runCatching { SupabaseApi.fetchPublicProfile(context, handle) }
        if (answer.isFailure) {
            offline = true
            loading = false
            return@LaunchedEffect
        }
        val remote = answer.getOrNull()
        if (remote == null) {
            missing = true
            loading = false
            return@LaunchedEffect
        }
        Avatars.set(remote.username, remote.avatarUrl)
        if (signedIn && remote.id.isNotBlank()) {
            val (iFollow, theyFollow) = runCatching { SupabaseApi.followRelation(context, remote.id) }.getOrDefault(false to false)
            followingThem = iFollow || handle in state.following
            theyFollowMe = theyFollow
        } else {
            followingThem = handle in state.following
            theyFollowMe = false
        }
        profile = remote
        loading = false
        launch { ProfileData.fetch(remote.username, c = context)?.let { cover = if (it.isNull("cover_url")) "" else it.optString("cover_url") } }
        launch {
            SupabaseApi.profileStats(context, handle)?.let { (f, l, v) ->
                followers = f; likes = l; views = v
                statsReady = true
            }
        }
        posts = if (remote.canView) {
            val found = runCatching { SupabaseApi.fetchPublicPosts(context, handle) }
            postsFailed = found.isFailure
            found.getOrDefault(posts)
        } else emptyList()
        postsReady = true
    }

    // The button changes at once, but the server can still refuse a follow. Then it changes back.
    LaunchedEffect(handle) {
        snapshotFlow { handle in state.following }.drop(1).collect { on ->
            if (!on && followingThem) {
                followingThem = false
                followers = (followers - 1).coerceAtLeast(0)
            }
        }
    }

    fun share() {
        val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(android.content.Intent.EXTRA_TEXT, "@$handle on Orbit.")
        }
        context.startActivity(android.content.Intent.createChooser(send, "Share profile").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun toggleFollow() {
        if (!signedIn) {
            state.promptSignIn("Sign in to follow people")
            return
        }
        if (asked) {
            asked = false
            state.requested = state.requested - handle.lowercase()
            state.scope?.launch { SupabaseApi.setFollow(context, handle, false) }
            return
        }
        val next = !followingThem
        if (next && profile?.privateAccount == true) {
            // They decide. Nothing changes here until they say yes.
            asked = true
            state.requested = state.requested + handle.lowercase()
            state.scope?.launch {
                val answer = SupabaseApi.setFollow(context, handle, true)
                if (answer.got == null) {
                    asked = false
                    state.requested = state.requested - handle.lowercase()
                    Notice.show(answer.refusal ?: "Couldn't send your request. Try again.")
                }
            }
            return
        }
        followingThem = next
        if (next) {
            if (handle !in state.following) state.following.add(handle)
        } else state.following.remove(handle)
        followers = (followers + if (next) 1 else -1).coerceAtLeast(0)
    }

    fun message() {
        if (!signedIn) {
            state.promptSignIn("Sign in to send messages")
            return
        }
        scope.launch {
            val otherId = profile?.id?.takeIf { it.isNotBlank() } ?: SupabaseApi.lookupUserId(handle, context)
            if (otherId.isNullOrBlank()) {
                Notice.show("Couldn't find that account")
                return@launch
            }
            val chat = SupabaseApi.openConversation(context, otherId)
            if (chat.got == null) {
                Notice.show(chat.refusal ?: "Couldn't open that chat. Try again.")
            } else {
                state.publicProfileHandle = null
                state.pendingChatHandle = handle
                state.tab = 2
            }
        }
    }

    confirm?.let { action ->
        SafetyConfirmDialog(action, handle, false, onConfirm = {
            confirm = null
            SafetySync.setBlocked(context, state, handle, true)
            state.posts = state.posts.filter { !it.handle.equals(handle, true) }
            state.publicProfileHandle = null
            Notice.show("Blocked @$handle")
        }, onDismiss = { confirm = null })
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(look.canvas)) {
        when {
            loading -> ProfileSkeleton { state.publicProfileHandle = null }
            offline -> Column(Modifier.fillMaxSize().statusBarsPadding()) {
                OrbitTopBar("", onBack = { state.publicProfileHandle = null })
                CenteredState { OfflineState(onRetry = { attempt++ }, ink = look.ink, mute = look.mute) }
            }
            missing -> Column(Modifier.fillMaxSize().statusBarsPadding()) {
                OrbitTopBar("", onBack = { state.publicProfileHandle = null })
                CenteredState { EmptyState("Couldn't find that account", "This profile may have been removed.", icon = Ph.UserBold) }
            }
            else -> {
                val p = profile ?: return@BoxWithConstraints
                val friends = followingThem && theyFollowMe
                val shown = posts.sortedBy { it.videoUrl !in p.pinned }
                val columns = orbitWindow.columns(maxWidth)
                val grid = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
                SideEffect { state.coverUnderStatus = cover.isNotBlank() }
                LazyVerticalGrid(
                    state = grid,
                    columns = GridCells.Fixed(columns),
                    modifier = Modifier.fillMaxSize().scrollMark(grid),
                    contentPadding = PaddingValues(bottom = OrbitSpace.xl),
                    horizontalArrangement = Arrangement.spacedBy(OrbitFrame.gridGap),
                    verticalArrangement = Arrangement.spacedBy(OrbitFrame.gridGap)
                ) {
                    item(span = { GridItemSpan(maxLineSpan) }, contentType = "head") {
                        Column(Modifier.fillMaxWidth()) {
                            val disc = if (cover.isBlank()) DiscStyle.Bare else DiscStyle.OverVideo
                            val other = !p.username.equals(me, true)
                            ProfileHead(
                                p.username, p.displayName, p.avatarUrl, cover, p.bio.takeIf { it != "Original videos only." }.orEmpty(), p.link, posts, p.pinned,
                                counts = listOf(
                                    ProfileCount(SupabaseApi.compact(p.following), "Following"),
                                    ProfileCount(if (statsReady) SupabaseApi.compact(followers) else "–", "Followers"),
                                    ProfileCount(if (statsReady) SupabaseApi.compact(likes) else "–", "Likes")
                                ),
                                turned = { if (grid.firstVisibleItemIndex == 0) grid.firstVisibleItemScrollOffset * 0.08f else 0f },
                                onPlay = { state.play(it, shown) },
                                left = { OrbitIconButton(Ph.ArrowLeftBold, "Back", style = disc) { state.publicProfileHandle = null } },
                                right = {
                                    if (signedIn && other) Box {
                                        OrbitIconButton(Ph.DotsThreeBold, "Report or block", style = disc) { menu = true }
                                        androidx.compose.material3.DropdownMenu(menu, onDismissRequest = { menu = false }, containerColor = OrbitTheme.colors.panel, border = androidx.compose.foundation.BorderStroke(1.dp, OrbitTheme.colors.line)) {
                                            androidx.compose.material3.DropdownMenuItem(
                                                text = { Text("Report", color = OrbitTheme.colors.ink, style = OrbitText.body) },
                                                onClick = { menu = false; state.reporting = ReportTarget("person", p.username, p.username) }
                                            )
                                            androidx.compose.material3.DropdownMenuItem(
                                                text = { Text("Block", color = OrbitTheme.colors.clay, style = OrbitText.body) },
                                                onClick = { menu = false; confirm = SafetyAction.Block }
                                            )
                                        }
                                    }
                                },
                                dock = {
                                    val follow = when {
                                        asked -> "Requested"
                                        friends -> "Friends"
                                        followingThem -> "Following"
                                        else -> "Follow"
                                    }
                                    if (other) {
                                        ProfileDock(DockSide(Ph.ChatCircleBold, "Message") { message() }, DockSide(Ph.ShareNetworkBold, "Share") { share() }) {
                                            FollowRing(follow, on = followingThem || asked) { toggleFollow() }
                                        }
                                        Text(follow, color = look.ink, style = OrbitText.label, modifier = Modifier.padding(top = OrbitSpace.xs))
                                    }
                                }
                            )
                            OrbitTabs(listOf("Videos"), 0, Modifier.fillMaxWidth(), even = true, icons = listOf(Ph.VideoBold to Ph.VideoFill)) {}
                        }
                    }
                    if (!p.canView) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Column(
                                Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text("This account is private", color = look.ink, fontSize = OrbitType.section, fontWeight = FontWeight.Bold)
                                Text(
                                    if (asked) "They'll decide whether to accept. Tap Requested to take it back." else "Ask to follow. They choose who sees their videos.",
                                    color = look.mute, fontSize = OrbitType.body, textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(top = 6.dp)
                                )
                            }
                        }
                    } else if (!postsReady) {
                        items(3) { Box(Modifier.aspectRatio(OrbitFrame.tile).clip(RoundedCornerShape(OrbitRadius.compact)).background(look.ink.copy(alpha = OrbitAlpha.wash))) }
                    } else if (postsFailed && shown.isEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            ErrorState("Videos didn't load", "Check your connection and try again.") { attempt++ }
                        }
                    } else if (shown.isEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Column(
                                Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text("No public videos yet", color = look.ink, fontSize = OrbitType.section, fontWeight = FontWeight.Bold)
                                Text("When they publish, their videos gather here.", color = look.mute, fontSize = OrbitType.body, modifier = Modifier.padding(top = 6.dp))
                            }
                        }
                    } else {
                        videoMosaic(shown, columns) { post, modifier, lead ->
                            VideoTile(post, pinned = post.videoUrl.orEmpty() in p.pinned, onLongClick = null, modifier = modifier, lead = lead) { state.play(post, shown) }
                        }
                    }
                }
            }
        }
    }
}

/** The page's own shape while it loads, with Back already working. */
@Composable
private fun ProfileSkeleton(onBack: () -> Unit) {
    val ink = OrbitTheme.colors.ink
    val pulse by rememberLoop(OrbitAlpha.wash, OrbitAlpha.fill, 900, back = true, rest = OrbitAlpha.wash, label = "profile")
    @Composable
    fun bone(modifier: Modifier) = Box(modifier.clip(CircleShape).background(ink.copy(alpha = pulse)))
    val clock = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Box(Modifier.fillMaxSize().semantics { contentDescription = "Loading profile" }) {
        Column(Modifier.fillMaxWidth().padding(top = clock + OrbitWorld.above - OrbitPhoto.profile / 2), horizontalAlignment = Alignment.CenterHorizontally) {
            bone(Modifier.size(OrbitPhoto.profile))
            bone(Modifier.padding(top = OrbitWorld.below - OrbitPhoto.profile / 2).size(150.dp, 24.dp))
            bone(Modifier.padding(top = OrbitSpace.xs).size(96.dp, 12.dp))
            bone(Modifier.padding(top = OrbitSpace.xl).size(240.dp, 16.dp))
            bone(Modifier.padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.xl).column(OrbitFrame.buttonMax).height(OrbitWorld.dock))
        }
        Box(Modifier.statusBarsPadding().padding(horizontal = OrbitSpace.xs, vertical = OrbitSpace.xxs)) { OrbitIconButton(Ph.ArrowLeftBold, "Back", onClick = onBack) }
    }
}

/** Full-bleed player for videos opened from a profile, search or the Inbox. */
@Composable
internal fun ProfilePlayerScreen(state: OrbitState, posts: List<FeedPost>) {
    val stage = LocalCommentStage.current
    Box(Modifier.fillMaxSize().background(OrbitVoid)) {
        FeedPager(state, posts, Modifier.fillMaxSize())
        Box(Modifier.statusBarsPadding().padding(OrbitSpace.xs).graphicsLayer { alpha = stage.chrome }) {
            OrbitIconButton(Ph.ArrowLeftBold, "Back", style = DiscStyle.OverVideo) { state.close(Route.Player(posts)) }
        }
    }
}
