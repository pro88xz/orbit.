package com.orbit.social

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Link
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    var profile by remember(handle) { mutableStateOf<PublicProfile?>(null) }
    var posts by remember(handle) { mutableStateOf<List<FeedPost>>(emptyList()) }
    var followers by remember(handle) { mutableIntStateOf(0) }
    var likes by remember(handle) { mutableIntStateOf(0) }
    var views by remember(handle) { mutableIntStateOf(0) }
    var followingThem by remember(handle) { mutableStateOf(handle in state.following) }
    var theyFollowMe by remember(handle) { mutableStateOf(false) }
    val opener = LocalUriHandler.current
    val look = profileLook()

    BackHandler { state.publicProfileHandle = null }

    LaunchedEffect(handle, state.reloadTick, signedIn) {
        loading = true
        missing = false
        val remote = runCatching { SupabaseApi.fetchPublicProfile(context, handle) }.getOrNull()
        if (remote == null) {
            missing = true
            loading = false
            return@LaunchedEffect
        }
        profile = remote
        Avatars.set(remote.username, remote.avatarUrl)
        SupabaseApi.profileStats(handle)?.let { (f, l, v) ->
            followers = f; likes = l; views = v
        }
        posts = if (remote.canView) {
            runCatching { SupabaseApi.fetchPublicPosts(context, handle) }.getOrDefault(emptyList())
        } else emptyList()
        if (signedIn && remote.id.isNotBlank()) {
            val (iFollow, theyFollow) = runCatching { SupabaseApi.followRelation(context, remote.id) }.getOrDefault(false to false)
            followingThem = iFollow || handle in state.following
            theyFollowMe = theyFollow
        } else {
            followingThem = handle in state.following
            theyFollowMe = false
        }
        loading = false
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
        val next = !followingThem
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
            val cid = SupabaseApi.openConversation(context, otherId)
            if (cid == null) {
                Notice.show("This person isn't accepting messages from you")
            } else {
                state.publicProfileHandle = null
                state.pendingChatHandle = handle
                state.tab = 2
            }
        }
    }

    Box(Modifier.fillMaxSize().background(look.canvas)) {
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { OrbitLoader(diameter = 72.dp) }
            missing -> Column(
                Modifier.fillMaxSize().statusBarsPadding().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                HaloAction(Icons.AutoMirrored.Outlined.ArrowBack, "Back") { state.publicProfileHandle = null }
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
                                HaloAction(Icons.AutoMirrored.Outlined.ArrowBack, "Back") { state.publicProfileHandle = null }
                                Text(
                                    "@${p.username}",
                                    color = look.mute, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                                    modifier = Modifier.weight(1f)
                                )
                                HaloAction(Ph.ExportBold, "Share profile") { share() }
                            }
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                HaloAvatar(p.username, p.avatarUrl, 78.dp, showBadge = false) {}
                                Spacer(Modifier.width(14.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        p.displayName.ifBlank { p.username }, color = look.ink, fontSize = 22.sp, lineHeight = 26.sp,
                                        fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis
                                    )
                                    Text("@${p.username}", color = look.mute, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
                                if (p.bio.isNotBlank() && p.bio != "Original videos only.") ProfileBio(p.bio)
                                if (p.link.isNotBlank()) {
                                    Row(
                                        Modifier.padding(top = 10.dp)
                                            .liftedProfile(RoundedCornerShape(20.dp), 20.dp, 10.dp, 3.dp, 0.08f)
                                            .noRippleClickable { runCatching { opener.openUri(p.link) } }
                                            .padding(horizontal = 12.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Outlined.Link, "Link", tint = look.ink, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            p.link.substringAfter("://").trimEnd('/') + " ↗",
                                            color = look.ink, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                if (!p.username.equals(me, true)) {
                                    Row(
                                        Modifier.fillMaxWidth().padding(top = 14.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        FollowPill(
                                            label = when {
                                                friends -> "Friends"
                                                followingThem -> "Following"
                                                else -> "Follow"
                                            },
                                            primary = !followingThem,
                                            checked = friends,
                                            modifier = Modifier.weight(1f)
                                        ) { toggleFollow() }
                                        FollowPill("Message", primary = false, checked = false, Modifier.weight(1f)) { message() }
                                    }
                                }
                            }
                            Row(
                                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp)
                                    .liftedProfile(RoundedCornerShape(18.dp), 18.dp, 20.dp, 6.dp, 0.10f)
                                    .padding(vertical = 16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Stat(SupabaseApi.compact(p.following), "FOLLOWING", Modifier.weight(1f))
                                Box(Modifier.width(1.dp).height(28.dp).background(look.hairline))
                                Stat(SupabaseApi.compact(followers), "FOLLOWERS", Modifier.weight(1f))
                                Box(Modifier.width(1.dp).height(28.dp).background(look.hairline))
                                Stat(SupabaseApi.compact(likes), "LIKES", Modifier.weight(1f))
                                Box(Modifier.width(1.dp).height(28.dp).background(look.hairline))
                                Stat(SupabaseApi.compact(views), "VIEWS", Modifier.weight(1f))
                            }
                            Spacer(Modifier.height(14.dp))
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
                                    "Follow this account to see their videos.",
                                    color = look.mute, fontSize = 14.sp, textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(top = 6.dp)
                                )
                            }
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

@Composable
private fun FollowPill(
    label: String,
    primary: Boolean,
    checked: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val look = profileLook()
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier.height(42.dp)
            .then(
                if (primary) Modifier.softDropShadow(
                    color = Color.Black.copy(alpha = 0.24f),
                    borderRadius = 12.dp,
                    blurRadius = 14.dp,
                    offsetY = 5.dp,
                ) else Modifier.liftedProfile(shape, 12.dp, 10.dp, 3.dp, 0.08f, hairline = false)
            )
            .clip(shape)
            .background(if (primary) look.followFill else look.secondaryFill)
            .border(if (primary) 1.dp else 0.8.dp, if (primary) look.followBorder else profileHairline(), shape)
            .noRippleClickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (checked) {
            Icon(Ph.CheckBold, null, tint = look.secondaryInk, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(
            label,
            color = if (primary) look.followInk else look.secondaryInk,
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
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        FeedPager(state, state.profilePlayerPosts, Modifier.fillMaxSize())
        Box(Modifier.statusBarsPadding().padding(12.dp)) {
            HaloAction(Icons.AutoMirrored.Outlined.ArrowBack, "Back") {
                state.profilePlayerPosts = emptyList()
                state.profilePlayerKey = null
            }
        }
    }
}
