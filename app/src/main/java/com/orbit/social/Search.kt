package com.orbit.social

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

internal data class SearchCreator(val username: String, val displayName: String, val bio: String)

@Composable
internal fun OrbitSearchScreen(state: OrbitState) {
    val context = LocalContext.current
    val c = OrbitTheme.colors
    var query by remember { mutableStateOf(state.searchText) }
    var creators by remember { mutableStateOf<List<SearchCreator>>(emptyList()) }
    var remotePosts by remember { mutableStateOf<List<FeedPost>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    val recents = remember { recentQueries(context) }

    LaunchedEffect(query, retry) {
        state.searchText = query
        val q = query.trim()
        if (q.length < 2) {
            creators = emptyList()
            remotePosts = emptyList()
            loading = false
            failed = false
            return@LaunchedEffect
        }
        loading = true
        failed = false
        delay(220)
        val people = runCatching { SupabaseApi.searchProfiles(context, q) }.getOrNull()
        val videos = runCatching { SupabaseApi.searchPosts(context, q) }.getOrNull()
        if (people == null && videos == null) failed = true
        creators = people.orEmpty().filter { !SafetyStore.isBlocked(context, it.username) }
        remotePosts = videos.orEmpty().filter { !SafetyStore.hiddenFromFeed(context, it.handle) }
        loading = false
        if (q.length >= 2) saveRecent(context, q)
    }

    val localPosts = remember(query, state.posts, state.yourOrbitPosts, state.friendsPosts, state.nearbyPosts) {
        val q = query.trim()
        if (q.length < 2) emptyList()
        else (state.posts + state.yourOrbitPosts + state.friendsPosts + state.nearbyPosts)
            .distinctBy { it.key }
            .filter { post ->
                !SafetyStore.hiddenFromFeed(context, post.handle) &&
                    (post.handle.contains(q, true) || post.description.contains(q, true))
            }
    }
    val videos = (remotePosts + localPosts).distinctBy { it.key }
    val localCreators = remember(query, state.posts) {
        val q = query.trim()
        if (q.length < 2) emptyList()
        else state.posts.map { it.handle }.distinct()
            .filter { it.contains(q, true) && !SafetyStore.isBlocked(context, it) }
            .map { SearchCreator(it, it, "") }
    }
    val people = (creators + localCreators).distinctBy { it.username.lowercase() }

    Column(Modifier.fillMaxSize().background(c.bg).padding(horizontal = OrbitSpace.gutter)) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Search", color = c.ink, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("Cancel", color = c.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.noRippleClickable { state.searchOpen = false })
        }
        BasicTextField(
            value = query,
            onValueChange = { query = it.take(80) },
            singleLine = true,
            textStyle = TextStyle(color = c.ink, fontSize = 16.sp),
            cursorBrush = SolidColor(c.ink),
            modifier = Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(OrbitRadius.input))
                .background(c.tile).padding(horizontal = 14.dp, vertical = 12.dp),
            decorationBox = { field ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) Text("Creators, captions, hashtags", color = c.muted, fontSize = 16.sp)
                        field()
                    }
                    if (query.isNotEmpty()) {
                        Text("Clear", color = c.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.noRippleClickable { query = "" })
                    }
                }
            }
        )
        Spacer(Modifier.height(16.dp))
        when {
            query.trim().length < 2 -> {
                if (recents.isEmpty()) {
                    EmptyState(
                        "Search Orbit",
                        "Find creators and original videos. Recent searches stay on this phone.",
                        action = "Browse Discover",
                        onAction = { state.searchOpen = false; state.tab = 0; state.feed = 2 }
                    )
                } else {
                    Text("Recent", color = c.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    recents.forEach { item ->
                        Text(
                            item, color = c.ink, fontSize = 16.sp,
                            modifier = Modifier.fillMaxWidth().noRippleClickable { query = item }.padding(vertical = 12.dp)
                        )
                    }
                }
            }
            loading -> CenteredState { LoadingState("Searching") }
            failed && people.isEmpty() && videos.isEmpty() -> CenteredState {
                ErrorState("Search didn't load", "Check your connection and try again.") { retry++ }
            }
            people.isEmpty() && videos.isEmpty() -> EmptyState(
                "No results",
                "Nothing matches “${query.trim()}”. Try a creator name or a word from a caption.",
                action = "Clear search",
                onAction = { query = "" }
            )
            else -> LazyColumn(Modifier.fillMaxSize()) {
                if (people.isNotEmpty()) {
                    item { Text("Creators", color = c.ink, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp)) }
                    items(people, key = { "c" + it.username }) { person ->
                        Row(
                            Modifier.fillMaxWidth().noRippleClickable {
                                state.searchOpen = false
                                state.openProfile(person.username, deviceHandle(context))
                            }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            BoxAvatar(person.username)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(person.displayName.ifBlank { person.username }, color = c.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("@${person.username}", color = c.muted, fontSize = 13.sp, maxLines = 1)
                            }
                            val following = person.username in state.following
                            Text(
                                if (following) "Following" else "Follow",
                                color = c.ink, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.noRippleClickable {
                                    if (Auth.email(context) == null) state.promptSignIn("Sign in to follow people")
                                    else if (following) state.following.remove(person.username) else state.following.add(person.username)
                                }.padding(8.dp)
                            )
                        }
                    }
                }
                if (videos.isNotEmpty()) {
                    item { Text("Videos", color = c.ink, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp, bottom = 8.dp)) }
                    items(videos, key = { "v" + it.key }) { post ->
                        Column(
                            Modifier.fillMaxWidth().noRippleClickable {
                                state.searchOpen = false
                                state.openInFeed(post)
                            }.padding(vertical = 10.dp)
                        ) {
                            Text(post.handle, color = c.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Text(post.description.ifBlank { "Original video" }, color = c.muted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BoxAvatar(handle: String) {
    androidx.compose.foundation.layout.Box(
        Modifier.size(44.dp).clip(CircleShape).background(OrbitTheme.colors.tile),
        contentAlignment = Alignment.Center
    ) {
        Text(handle.take(1).uppercase(), color = OrbitTheme.colors.ink, fontWeight = FontWeight.Bold)
        AvatarPhoto(handle, Modifier.size(44.dp).clip(CircleShape))
    }
}

private fun recentQueries(context: Context): List<String> =
    context.getSharedPreferences("orbit", Context.MODE_PRIVATE).getString("search_recent", "").orEmpty()
        .split('\n').map { it.trim() }.filter { it.isNotEmpty() }.take(8)

private fun saveRecent(context: Context, query: String) {
    val next = (listOf(query) + recentQueries(context).filter { !it.equals(query, true) }).take(8)
    context.getSharedPreferences("orbit", Context.MODE_PRIVATE).edit().putString("search_recent", next.joinToString("\n")).apply()
}
