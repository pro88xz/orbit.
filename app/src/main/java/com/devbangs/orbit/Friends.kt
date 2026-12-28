package com.devbangs.orbit

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val FriendsInk = OrbitVoid
private val FriendsMuted = OrbitBone.copy(alpha = OrbitAlpha.muted)

/** Mutual follows only: A follows B and B follows A. Distinct from one-way Following and Discover. */
@Composable
internal fun FriendsScreen(state: OrbitState) {
    val context = LocalContext.current
    LaunchedEffect(state.reloadTick) {
        state.friends = runCatching { SupabaseApi.fetchMutualFriends(context) }.getOrDefault(state.friends)
        state.friendsPosts = runCatching { SupabaseApi.fetchFriendsFeed(context) }.getOrDefault(state.friendsPosts)
        state.friendsReady = true
    }
    val stage = LocalCommentStage.current
    Box(Modifier.fillMaxSize().background(FriendsInk)) {
        when {
            !state.friendsReady -> FeedLoadingState()
            state.friends.isEmpty() -> FriendsEmpty(state)
            else -> {
                if (state.friendsPosts.isEmpty()) {
                    FriendsNoVideos(state)
                } else {
                    FeedPager(state, state.friendsPosts, Modifier.fillMaxSize())
                    Box(
                        Modifier.fillMaxWidth().height(180.dp).graphicsLayer { alpha = stage.chrome }
                            .background(Brush.verticalGradient(listOf(OrbitVoid.copy(alpha = OrbitAlpha.cover), Color.Transparent)))
                    )
                }
                FriendsHeader(state, Modifier.align(Alignment.TopCenter).statusBarsPadding().graphicsLayer { alpha = stage.chrome })
            }
        }
    }
}

@Composable
private fun FriendsHeader(state: OrbitState, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(OrbitFrame.topBar).padding(start = OrbitSpace.gutter, end = OrbitSpace.xs), verticalAlignment = Alignment.CenterVertically) {
            Text("Friends", color = OrbitBone, style = OrbitText.section.copy(shadow = OverVideoShadow), modifier = Modifier.weight(1f))
            OrbitIconButton(Ph.MagnifyingGlassBold, "Search", tint = OrbitBone) { state.searchOpen = true }
        }
        // Tap somebody for their profile. The chat is one tap further, on it.
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = OrbitSpace.gutter - OrbitSpace.xxs),
            horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)
        ) {
            state.friends.forEach { person ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.width(OrbitPhoto.large + OrbitSpace.xs).noRippleClickable(onClickLabel = "Open ${person.username}") { state.openProfile(person.username, deviceHandle(context)) }
                ) {
                    OrbitAvatar(person.username, OrbitPhoto.large)
                    Text(
                        person.username, color = OrbitBone, style = OrbitText.meta.copy(shadow = OverVideoShadow), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = OrbitSpace.xxs)
                    )
                }
            }
        }
    }
}

@Composable
private fun FriendsEmpty(state: OrbitState) {
    val context = LocalContext.current
    val suggestions = state.posts
        .filter { it.videoUrl != null && it.handle !in state.following && !SafetyStore.hiddenFromFeed(context, it.handle) }
        .distinctBy { it.handle }
        .take(6)
    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())) {
        OrbitTopBar("Friends", onBack = null)
        Column(Modifier.fillMaxWidth().padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.lg), horizontalAlignment = Alignment.CenterHorizontally) {
            OrbitEmblem(Ph.UsersBold)
            Text("Find your friends", color = OrbitBone, style = OrbitText.title, modifier = Modifier.padding(top = OrbitSpace.lg))
            Text("Follow each other to become friends.", color = FriendsMuted, style = OrbitText.body, modifier = Modifier.padding(top = OrbitSpace.xxs, bottom = OrbitSpace.lg))
            OrbitButton("Find people", Modifier.column(OrbitFrame.buttonMax), ButtonRole.Solid, ButtonSize.Large) { state.tab = 0; state.feed = 2 }
            Spacer(Modifier.height(OrbitSpace.xs))
            OrbitButton("Search creators", Modifier.column(OrbitFrame.buttonMax), ButtonRole.Quiet, ButtonSize.Large) { state.searchOpen = true }
        }
        if (suggestions.isNotEmpty()) {
            Text("Suggested from Discover", color = OrbitBone, fontSize = OrbitType.name, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            suggestions.forEach { post ->
                PersonRow(post.handle, "From Discover", onOpen = { state.openProfile(post.handle, deviceHandle(context)) }) {
                    OrbitButton("Follow", role = ButtonRole.Solid, size = ButtonSize.Small) {
                        if (Auth.email(context) == null) state.promptSignIn("Sign in to follow people")
                        else if (post.handle !in state.following) state.following.add(post.handle)
                    }
                }
            }
        }
    }
}

/** One person in a list: photo, name over a line about them, and at most one button. */
@Composable
internal fun PersonRow(handle: String, about: String, onOpen: () -> Unit, action: @Composable () -> Unit = {}) {
    val c = OrbitTheme.colors
    Row(
        Modifier.fillMaxWidth().noRippleClickable(onClick = onOpen).padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.xs),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)
    ) {
        OrbitAvatar(handle, OrbitPhoto.row)
        Column(Modifier.weight(1f)) {
            Text(handle, color = c.ink, style = OrbitText.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (about.isNotBlank()) Text(about, color = c.muted, style = OrbitText.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        action()
    }
}

@Composable
private fun FriendsNoVideos(state: OrbitState) {
    Column(Modifier.fillMaxSize()) {
        FriendsHeader(state, Modifier.statusBarsPadding())
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text("No videos from Friends yet", color = OrbitBone, fontSize = OrbitType.title, fontWeight = FontWeight.Bold)
            Text(
                "When a Friend publishes, their videos gather here. This feed never copies Discover.",
                color = FriendsMuted, fontSize = OrbitType.body, textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    }
}

/**
 * Sends new follows one by one. Stops when the server refuses one, because its reason holds for the rest too: too many
 * at once, or a paused account. Returns the reason and everyone who isn't followed because of it.
 */
internal suspend fun followInTurn(people: List<String>, follow: suspend (String) -> Answer<Unit>): Pair<String, Set<String>>? {
    people.forEachIndexed { i, handle -> follow(handle).refusal?.let { return it to people.drop(i).toSet() } }
    return null
}

@Composable
internal fun FollowingListScreen(state: OrbitState) {
    val context = LocalContext.current
    androidx.compose.runtime.LaunchedEffect(Unit) {
        // Null means it could not be read. Clearing on failure would make the sync unfollow everyone.
        val people = SupabaseApi.remoteFollowing(context) ?: return@LaunchedEffect
        state.following.clear()
        state.following.addAll(people)
        state.followingReady = true
    }
    val people = androidx.compose.runtime.remember(state.following.toList()) { state.following.toList() }
    Column(Modifier.fillMaxSize().background(OrbitTheme.colors.bg)) {
        OrbitTopBar("Following", onBack = { state.followingListOpen = false })
        if (people.isEmpty()) CenteredState { EmptyState("Not following anyone yet", "Follow creators from Discover or Nearby. They don't need to follow you back.", icon = Ph.UserPlusBold) }
        else LazyColumn(Modifier.fillMaxSize()) {
            item {
                Text(
                    "Friends are people who follow you back.", color = OrbitTheme.colors.muted, style = OrbitText.body,
                    modifier = Modifier.padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.xs)
                )
            }
            items(people, key = { it }) { handle ->
                PersonRow(handle, "", onOpen = { state.openProfile(handle, deviceHandle(context)) }) {
                    OrbitButton("Following", role = ButtonRole.Outline, size = ButtonSize.Small, modifier = Modifier.semantics { contentDescription = "Unfollow $handle" }) { state.following.remove(handle) }
                }
            }
        }
    }
}
