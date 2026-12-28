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

    BackHandler { state.publicProfileHandle = null }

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
        launch {
            SupabaseApi.profileStats(handle)?.let { (f, l, v) ->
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

    Box(Modifier.fillMaxSize().background(look.canvas)) {
        when {
            loading -> ProfileSkeleton { state.publicProfileHandle = null }
            offline -> Column(Modifier.fillMaxSize().statusBarsPadding()) {
                Box(Modifier.padding(start = 12.dp, top = 8.dp)) { HaloAction(Ph.ArrowLeftBold, "Back") { state.publicProfileHandle = null } }
                CenteredState { OfflineState(onRetry = { attempt++ }, ink = look.ink, mute = look.mute) }
            }
            missing -> Column(
                Modifier.fillMaxSize().statusBarsPadding().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                HaloAction(Ph.ArrowLeftBold, "Back") { state.publicProfileHandle = null }
                Spacer(Modifier.height(24.dp))
                Text("Couldn't find that account", color = look.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("This profile may have been removed.", color = look.mute, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
            }
            else -> {
                val p = profile ?: return@Box
                val friends = followingThem && theyFollowMe
                val shown = posts.sortedBy { it.videoUrl !in p.pinned }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 2.dp, end = 2.dp, bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Column(Modifier.fillMaxWidth()) {
                            Row(
                                Modifier.fillMaxWidth().statusBarsPadding().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                HaloAction(Ph.ArrowLeftBold, "Back") { state.publicProfileHandle = null }
                                Spacer(Modifier.weight(1f))
                                HaloAction(Ph.ExportBold, "Share profile") { share() }
                                if (signedIn && !p.username.equals(me, true)) {
                                    Spacer(Modifier.width(8.dp))
                                    Box {
                                        HaloAction(Ph.DotsThreeBold, "Report or block") { menu = true }
                                        androidx.compose.material3.DropdownMenu(menu, onDismissRequest = { menu = false }, containerColor = OrbitTheme.colors.panel, border = androidx.compose.foundation.BorderStroke(1.dp, OrbitTheme.colors.line)) {
                                            androidx.compose.material3.DropdownMenuItem(
                                                text = { Text("Report", color = OrbitTheme.colors.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
                                                onClick = { menu = false; state.reporting = ReportTarget("person", p.username, p.username) }
                                            )
                                            androidx.compose.material3.DropdownMenuItem(
                                                text = { Text("Block", color = OrbitTheme.colors.clay, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) },
                                                onClick = { menu = false; confirm = SafetyAction.Block }
                                            )
                                        }
                                    }
                                }
                            }
                            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                LiftedAvatar(p.username, p.avatarUrl) {}
                                Spacer(Modifier.height(14.dp))
                                Text(
                                    p.displayName.ifBlank { p.username }, color = look.ink, fontSize = 22.sp, lineHeight = 26.sp,
                                    fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                                Text("@${p.username}", color = look.mute, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                                if (p.bio.isNotBlank() && p.bio != "Original videos only.") {
                                    Box(Modifier.padding(top = 14.dp)) { ProfileBio(p.bio) }
                                }
                                if (p.link.isNotBlank()) {
                                    Text(
                                        p.link.substringAfter("://").trimEnd('/'),
                                        color = look.ink, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(top = 10.dp).noRippleClickable { runCatching { opener.openUri(p.link) } }
                                    )
                                }
                            }
                            Row(
                                Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 20.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Stat(SupabaseApi.compact(p.following), "Following", Modifier.weight(1f))
                                Stat(if (statsReady) SupabaseApi.compact(followers) else "–", "Followers", Modifier.weight(1f))
                                Stat(if (statsReady) SupabaseApi.compact(likes) else "–", "Likes", Modifier.weight(1f))
                            }
                            if (!p.username.equals(me, true)) {
                                Row(
                                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 20.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    FollowPill(
                                        label = when {
                                            asked -> "Requested"
                                            friends -> "Friends"
                                            followingThem -> "Following"
                                            else -> "Follow"
                                        },
                                        primary = !followingThem && !asked,
                                        checked = friends,
                                        modifier = Modifier.weight(1f)
                                    ) { toggleFollow() }
                                    FollowPill("Message", primary = false, checked = false, Modifier.weight(1f)) { message() }
                                }
                            }
                            Column(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Ph.SquaresFourBold, null, tint = look.ink, modifier = Modifier.size(16.dp))
                                    Text("Videos", color = look.ink, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 6.dp))
                                }
                                Box(Modifier.padding(top = 6.dp).size(28.dp, 2.dp).background(look.ink))
                            }
                        }
                    }
                    if (!p.canView) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Column(
                                Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text("This account is private", color = look.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    if (asked) "They'll decide whether to accept. Tap Requested to take it back." else "Ask to follow. They choose who sees their videos.",
                                    color = look.mute, fontSize = 14.sp, textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(top = 6.dp)
                                )
                            }
                        }
                    } else if (!postsReady) {
                        items(3) { Box(Modifier.aspectRatio(3f / 4f).clip(RoundedCornerShape(4.dp)).background(look.ink.copy(alpha = .07f))) }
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
                                Text("No public videos yet", color = look.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                Text("When they publish, their videos gather here.", color = look.mute, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
                            }
                        }
                    } else {
                        items(shown, key = { it.key }) { post ->
                            val url = post.videoUrl.orEmpty()
                            VideoTile(post, pinned = url in p.pinned, onLongClick = null) {
                                state.startKey = post.key
                                state.profilePlayerKey = post.key
                                state.profilePlayerPosts = shown
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The page's own shape while it loads, clear of the clock and with Back already working. */
@Composable
private fun ProfileSkeleton(onBack: () -> Unit) {
    val look = profileLook()
    val pulse by rememberLoop(.05f, .1f, 900, back = true, rest = .07f, label = "profile")
    val tone = look.ink.copy(alpha = pulse)
    @Composable
    fun bone(modifier: Modifier, radius: Int = 8) = Box(modifier.clip(RoundedCornerShape(radius.dp)).background(tone))

    Column(Modifier.fillMaxSize().statusBarsPadding().semantics { contentDescription = "Loading profile" }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 10.dp)) {
            HaloAction(Ph.ArrowLeftBold, "Back", onBack)
        }
        bone(Modifier.size(96.dp), 48)
        bone(Modifier.padding(top = 14.dp).size(170.dp, 22.dp))
        bone(Modifier.padding(top = 8.dp).size(110.dp, 12.dp))
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 24.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            repeat(3) { bone(Modifier.size(56.dp, 32.dp)) }
        }
        Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(2) { bone(Modifier.weight(1f).height(44.dp), 22) }
        }
        Row(Modifier.padding(start = 2.dp, end = 2.dp, top = 56.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            repeat(3) { bone(Modifier.weight(1f).aspectRatio(3f / 4f), 4) }
        }
    }
}

@Composable
private fun FollowPill(
    label: String,
    primary: Boolean,
    checked: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val look = profileLook()
    val shape = RoundedCornerShape(22.dp)
    val card = OrbitTheme.colors.panel
    Row(
        modifier.height(44.dp)
            .liftedProfile(shape, 22.dp, 18.dp, 6.dp, 0.14f, fill = if (primary) OrbitSignal else card, hairline = !primary)
            .noRippleClickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (checked) {
            Icon(Ph.CheckBold, null, tint = if (primary) OrbitVoid else look.secondaryInk, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(
            label,
            color = if (primary) OrbitVoid else look.secondaryInk,
            fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false
        )
    }
}

/** Full-bleed player for videos opened from a public profile. */
@Composable
internal fun ProfilePlayerScreen(state: OrbitState) {
    BackHandler {
        state.profilePlayerPosts = emptyList()
        state.profilePlayerKey = null
    }
    Box(Modifier.fillMaxSize().background(OrbitVoid)) {
        FeedPager(state, state.profilePlayerPosts, Modifier.fillMaxSize())
        Box(Modifier.statusBarsPadding().padding(12.dp)) {
            HaloAction(Ph.ArrowLeftBold, "Back") {
                state.profilePlayerPosts = emptyList()
                state.profilePlayerKey = null
            }
        }
    }
}
