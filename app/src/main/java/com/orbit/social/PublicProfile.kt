package com.orbit.social

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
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
import kotlin.math.cos
import kotlin.math.sin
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
    var cover by remember(handle) { mutableStateOf("") }
    var statsReady by remember(handle) { mutableStateOf(false) }
    var postsReady by remember(handle) { mutableStateOf(false) }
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
            val row = ProfileData.fetch(handle)
            cover = if (row == null || row.isNull("cover_url")) "" else row.optString("cover_url")
        }
        launch {
            SupabaseApi.profileStats(handle)?.let { (f, l, v) ->
                followers = f; likes = l; views = v
                statsReady = true
            }
        }
        posts = if (remote.canView) {
            runCatching { SupabaseApi.fetchPublicPosts(context, handle) }.getOrDefault(emptyList())
        } else emptyList()
        postsReady = true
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
            loading -> ProfileSkeleton { state.publicProfileHandle = null }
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
                    contentPadding = PaddingValues(bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Column(Modifier.fillMaxWidth()) {
                            BoxWithConstraints(Modifier.fillMaxWidth()) {
                                val coverHeight = maxWidth / 2.35f + 24.dp
                                Box(Modifier.fillMaxWidth().height(coverHeight)) {
                                    if (cover.isNotBlank()) RemotePicture(cover, Modifier.fillMaxSize()) else EclipseCover(Modifier.fillMaxSize())
                                    // Keeps the clock readable and lets the picture settle into the page.
                                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                                        0f to look.canvas.copy(alpha = .85f), .35f to Color.Transparent,
                                        .7f to Color.Transparent, 1f to look.canvas
                                    )))
                                }
                                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp)) {
                                    HaloAction(Icons.AutoMirrored.Outlined.ArrowBack, "Back") { state.publicProfileHandle = null }
                                    Spacer(Modifier.weight(1f))
                                    HaloAction(Ph.ExportBold, "Share profile") { share() }
                                }
                                Row(
                                    Modifier.fillMaxWidth().padding(start = 12.dp, end = 16.dp, top = coverHeight - 44.dp),
                                    verticalAlignment = Alignment.Bottom
                                ) {
                                    RingedAvatar(p.username, p.avatarUrl)
                                    Column(Modifier.weight(1f).padding(start = 8.dp, bottom = 10.dp)) {
                                        Text(
                                            p.displayName.ifBlank { p.username }, color = look.ink, fontSize = 22.sp, lineHeight = 26.sp,
                                            fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp,
                                            maxLines = 2, overflow = TextOverflow.Ellipsis
                                        )
                                        Text("@${p.username}", color = look.mute, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                                Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                                    Stat(SupabaseApi.compact(p.following), "Following", Modifier.weight(1f))
                                    Stat(if (statsReady) SupabaseApi.compact(followers) else "–", "Followers", Modifier.weight(1f))
                                    Stat(if (statsReady) SupabaseApi.compact(likes) else "–", "Likes", Modifier.weight(1f))
                                }
                                if (p.bio.isNotBlank() && p.bio != "Original videos only.") {
                                    Box(Modifier.padding(top = 10.dp)) { ProfileBio(p.bio) }
                                }
                                if (p.link.isNotBlank()) {
                                    Row(
                                        Modifier.padding(top = 8.dp).noRippleClickable { runCatching { opener.openUri(p.link) } },
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Outlined.Link, null, tint = look.mute, modifier = Modifier.size(16.dp))
                                        Text(
                                            p.link.substringAfter("://").trimEnd('/'),
                                            color = look.ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp)
                                        )
                                    }
                                }
                                if (!p.username.equals(me, true)) {
                                    Row(
                                        Modifier.fillMaxWidth().padding(top = 14.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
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
                            Spacer(Modifier.height(16.dp))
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
                    } else if (!postsReady) {
                        items(6) { Box(Modifier.aspectRatio(3f / 4f).clip(RoundedCornerShape(4.dp)).background(look.ink.copy(alpha = .07f))) }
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

/** Their photo inside Orbit's ring, with one planet on it. */
@Composable
private fun RingedAvatar(handle: String, photo: String) {
    val look = profileLook()
    Box(Modifier.size(104.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2f - 4.dp.toPx()
            drawCircle(look.canvas, r)
            drawCircle(look.ink.copy(alpha = .3f), r, style = Stroke(1.dp.toPx()))
            val a = Math.toRadians(-40.0)
            drawCircle(look.ink, 4.dp.toPx(), Offset(center.x + r * cos(a).toFloat(), center.y + r * sin(a).toFloat()))
        }
        Box(Modifier.size(86.dp).clip(CircleShape).background(look.ink.copy(alpha = .08f)), contentAlignment = Alignment.Center) {
            Text(handle.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?", color = look.ink, fontSize = 32.sp, fontWeight = FontWeight.Bold)
            if (photo.isNotBlank()) RemotePicture(photo, Modifier.fillMaxSize())
        }
    }
}

/** The page's own shape while it loads, with Back already working. */
@Composable
private fun ProfileSkeleton(onBack: () -> Unit) {
    val look = profileLook()
    val pulse by rememberInfiniteTransition(label = "profile").animateFloat(
        .05f, .11f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "profilePulse"
    )
    val tone = look.ink.copy(alpha = pulse)
    @Composable
    fun bone(modifier: Modifier, radius: Int = 8) = Box(modifier.clip(RoundedCornerShape(radius.dp)).background(tone))

    Box(Modifier.fillMaxSize().semantics { contentDescription = "Loading profile" }) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val coverHeight = maxWidth / 2.35f + 24.dp
            Box(Modifier.fillMaxWidth().height(coverHeight).background(tone))
            Column(Modifier.fillMaxWidth().padding(top = coverHeight - 44.dp)) {
                Row(Modifier.padding(start = 20.dp), verticalAlignment = Alignment.Bottom) {
                    Box(Modifier.size(88.dp).clip(CircleShape).background(look.canvas).background(tone))
                    Column(Modifier.padding(start = 16.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        bone(Modifier.width(150.dp).height(18.dp))
                        bone(Modifier.width(100.dp).height(12.dp))
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 18.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    repeat(3) { bone(Modifier.width(64.dp).height(30.dp)) }
                }
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(2) { bone(Modifier.weight(1f).height(40.dp), 20) }
                }
                Row(Modifier.padding(top = 16.dp, start = 2.dp, end = 2.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    repeat(3) { bone(Modifier.weight(1f).aspectRatio(3f / 4f), 4) }
                }
            }
        }
        Box(Modifier.statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp)) {
            HaloAction(Icons.AutoMirrored.Outlined.ArrowBack, "Back", onBack)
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
    val shape = RoundedCornerShape(20.dp)
    Row(
        modifier.height(40.dp)
            .clip(shape)
            .background(if (primary) look.ink else Color.Transparent)
            .border(1.dp, if (primary) look.ink else look.ink.copy(alpha = 0.28f), shape)
            .noRippleClickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (checked) {
            Icon(Ph.CheckBold, null, tint = if (primary) look.followInk else look.secondaryInk, modifier = Modifier.size(14.dp))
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
    Box(Modifier.fillMaxSize().background(OrbitVoid)) {
        FeedPager(state, state.profilePlayerPosts, Modifier.fillMaxSize())
        Box(Modifier.statusBarsPadding().padding(12.dp)) {
            HaloAction(Icons.AutoMirrored.Outlined.ArrowBack, "Back") {
                state.profilePlayerPosts = emptyList()
                state.profilePlayerKey = null
            }
        }
    }
}
