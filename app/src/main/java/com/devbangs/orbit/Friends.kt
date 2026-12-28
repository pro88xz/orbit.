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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val FriendsInk = OrbitVoid
private val FriendsMuted = OrbitBone.copy(alpha = 0.60f)

/** Mutual follows only: A follows B and B follows A. Distinct from one-way Following and Discover. */
@Composable
internal fun FriendsScreen(state: OrbitState) {
    val context = LocalContext.current
    LaunchedEffect(state.reloadTick) {
        state.friends = runCatching { SupabaseApi.fetchMutualFriends(context) }.getOrDefault(state.friends)
        state.friendsPosts = runCatching { SupabaseApi.fetchFriendsFeed(context) }.getOrDefault(state.friendsPosts)
        state.friendsReady = true
    }
    Box(Modifier.fillMaxSize().background(FriendsInk)) {
        when {
            !state.friendsReady -> FeedLoadingState()
            state.friends.isEmpty() -> FriendsEmpty(state)
            else -> {
                if (state.friendsPosts.isEmpty()) {
                    FriendsNoVideos(state)
                } else {
                    FeedPager(state, state.friendsPosts, Modifier.fillMaxSize())
                    if (state.commentsFor == null) Box(
                        Modifier.fillMaxWidth().height(180.dp)
                            .background(Brush.verticalGradient(listOf(OrbitVoid.copy(alpha = .8f), Color.Transparent)))
                    )
                }
                if (state.commentsFor == null) FriendsHeader(state, Modifier.align(Alignment.TopCenter).statusBarsPadding())
            }
        }
    }
}

@Composable
private fun FriendsHeader(state: OrbitState, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Column(modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 22.dp)) {
            Text("Friends", color = OrbitBone, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Center), maxLines = 1, softWrap = false)
            Icon(
                Ph.MagnifyingGlassBold, "Search", tint = OrbitBone,
                modifier = Modifier.align(Alignment.CenterEnd).size(26.dp).clickable(
                    interactionSource = androidx.compose.runtime.remember { MutableInteractionSource() },
                    indication = null
                ) { state.searchOpen = true }
            )
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            state.friends.forEach { person ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.width(72.dp).noRippleClickable { state.openProfile(person.username, deviceHandle(context)) }
                ) {
                    Box(
                        Modifier.size(52.dp).clip(CircleShape).background(OrbitVoid)
                            .border(1.dp, OrbitBone.copy(alpha = 0.14f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(person.username.take(1).uppercase(), color = OrbitBone, fontWeight = FontWeight.Bold)
                        AvatarPhoto(person.username, Modifier.fillMaxSize().clip(CircleShape))
                    }
                    Text(
                        person.username, color = OrbitBone, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 2.dp)) {
                        Text(
                            "Message", color = OrbitBone.copy(alpha = .85f), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false,
                            modifier = Modifier.clickable(
                                interactionSource = androidx.compose.runtime.remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                state.pendingChatHandle = person.username
                                state.tab = 2
                            }
                        )
                    }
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
        Text("Friends", color = OrbitBone, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp)) {
            Box(Modifier.size(width = 24.dp, height = 2.dp).background(OrbitSignal))
            Text("Find your friends", color = OrbitBone, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(top = 14.dp))
            Text("Follow each other to become friends.", color = FriendsMuted, fontSize = 15.sp, modifier = Modifier.padding(top = 6.dp, bottom = 20.dp))
            Box(
                Modifier.fillMaxWidth().height(52.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).background(OrbitSignal)
                    .noRippleClickable { state.tab = 0; state.feed = 2 },
                contentAlignment = Alignment.Center
            ) { Text("Find people", color = OrbitVoid, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
            Box(
                Modifier.padding(top = 12.dp).fillMaxWidth().height(52.dp)
                    .border(1.dp, OrbitBone.copy(alpha = .4f), androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                    .noRippleClickable { state.searchOpen = true },
                contentAlignment = Alignment.Center
            ) { Text("Search creators", color = OrbitBone, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
        }
        if (suggestions.isNotEmpty()) {
            Text("Suggested from Discover", color = OrbitBone, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            suggestions.forEach { post ->
                Row(
                    Modifier.fillMaxWidth().noRippleClickable { state.openProfile(post.handle, deviceHandle(context)) }
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).background(OrbitVoid)
                            .border(1.dp, OrbitBone.copy(alpha = 0.14f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(post.handle.take(1).uppercase(), color = OrbitBone, fontWeight = FontWeight.Bold)
                        AvatarPhoto(post.handle, Modifier.fillMaxSize().clip(CircleShape))
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(post.handle, color = OrbitBone, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text("From Discover", color = FriendsMuted, fontSize = 13.sp)
                    }
                    Text(
                        "Follow", color = OrbitBone, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.noRippleClickable {
                            if (Auth.email(context) == null) state.promptSignIn("Sign in to follow people")
                            else if (post.handle !in state.following) state.following.add(post.handle)
                        }.padding(8.dp)
                    )
                }
            }
        }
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
            Text("No videos from Friends yet", color = OrbitBone, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(
                "When a Friend publishes, their videos gather here. This feed never copies Discover.",
                color = FriendsMuted, fontSize = 14.sp, textAlign = TextAlign.Center,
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
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("←", color = OrbitTheme.colors.ink, fontSize = 26.sp, modifier = Modifier.noRippleClickable { state.followingListOpen = false }.padding(end = 12.dp))
            Text("Following", color = OrbitTheme.colors.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
        }
        Text(
            "Following is one-way. Friends are people who follow you back.",
            color = OrbitTheme.colors.muted, fontSize = 14.sp,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
        )
        if (people.isEmpty()) {
            Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text("Not following anyone yet", color = OrbitTheme.colors.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("Follow creators from Discover or Nearby. They do not need to follow you back.", color = OrbitTheme.colors.muted, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(people, key = { it }) { handle ->
                    Row(
                        Modifier.fillMaxWidth()
                            .noRippleClickable { state.openProfile(handle, deviceHandle(context)) }
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier.size(48.dp).clip(CircleShape).background(OrbitTheme.colors.bg)
                                .border(1.dp, OrbitTheme.colors.line, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(handle.take(1).uppercase(), color = OrbitTheme.colors.ink, fontWeight = FontWeight.Bold)
                            AvatarPhoto(handle, Modifier.fillMaxSize().clip(CircleShape))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(handle, color = OrbitTheme.colors.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("Following", color = OrbitTheme.colors.muted, fontSize = 13.sp, maxLines = 1, softWrap = false)
                        }
                        Text(
                            "Unfollow",
                            color = OrbitTheme.colors.accent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.noRippleClickable { state.following.remove(handle) }.padding(8.dp)
                        )
                    }
                }
            }
        }
    }
}
