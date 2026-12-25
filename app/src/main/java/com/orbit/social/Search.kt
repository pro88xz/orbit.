package com.orbit.social

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

internal data class SearchCreator(val username: String, val displayName: String, val bio: String)

internal val orbitSearchFallbacks = listOf(
    "original videos",
    "blender animation",
    "nearby creators",
    "short films",
    "discover originals",
    "first publish"
)

/** Build suggestion rows from live posts. Fallbacks appear only when the feed has nothing usable. */
internal fun searchSuggestions(posts: List<FeedPost>, seed: Int, limit: Int = 10): List<String> {
    val tags = LinkedHashSet<String>()
    val handles = LinkedHashSet<String>()
    val topics = LinkedHashSet<String>()
    posts.filter { it.status == "published" }.forEach { post ->
        Regex("#([A-Za-z0-9_]{2,32})").findAll(post.description).forEach { tags.add("#${it.groupValues[1]}") }
        if (post.handle.isNotBlank()) handles.add(post.handle)
        val topic = post.description.replace(Regex("#\\S+"), " ").replace(Regex("\\s+"), " ").trim()
        if (topic.length in 8..42) topics.add(topic)
    }
    val live = (tags + handles + topics).toList()
    val source = live.ifEmpty { orbitSearchFallbacks }
    if (source.isEmpty()) return emptyList()
    val start = seed.mod(source.size)
    return (source.drop(start) + source.take(start)).distinct().take(limit)
}

@Composable
internal fun OrbitSearchScreen(state: OrbitState) {
    val context = LocalContext.current
    val c = OrbitTheme.colors
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    var query by remember { mutableStateOf(state.searchText) }
    var creators by remember { mutableStateOf<List<SearchCreator>>(emptyList()) }
    var remotePosts by remember { mutableStateOf<List<FeedPost>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var recents by remember { mutableStateOf(recentQueries(context)) }
    var suggestSeed by remember { mutableIntStateOf(0) }
    val suggestions = remember(state.posts, state.nearbyPosts, suggestSeed) {
        searchSuggestions(state.posts + state.nearbyPosts, suggestSeed)
    }

    fun runSearch(raw: String) {
        val next = raw.trim().take(80)
        query = next
        keyboard?.hide()
    }

    BackHandler { state.searchOpen = false }
    LaunchedEffect(Unit) { focus.requestFocus() }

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
        delay(180)
        val people = runCatching { SupabaseApi.searchProfiles(context, q) }.getOrNull()
        val videos = runCatching { SupabaseApi.searchPosts(context, q) }.getOrNull()
        if (people == null && videos == null) failed = true
        creators = people.orEmpty().filter { !SafetyStore.isBlocked(context, it.username) }
        remotePosts = videos.orEmpty().filter { !SafetyStore.hiddenFromFeed(context, it.handle) }
        loading = false
        saveRecent(context, q)
        recents = recentQueries(context)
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
    val showingResults = query.trim().length >= 2

    Column(Modifier.fillMaxSize().background(c.bg)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 6.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(48.dp).noRippleClickable { state.searchOpen = false },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = c.ink, modifier = Modifier.size(24.dp))
            }
            Row(
                Modifier.weight(1f).height(44.dp)
                    .clip(RoundedCornerShape(OrbitRadius.input))
                    .background(c.ink.copy(alpha = if (c.isDark) 0.10f else 0.06f))
                    .border(1.dp, c.line, RoundedCornerShape(OrbitRadius.input))
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Outlined.Search, null, tint = c.muted, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                BasicTextField(
                    value = query,
                    onValueChange = { query = it.take(80) },
                    singleLine = true,
                    textStyle = TextStyle(color = c.ink, fontSize = 16.sp),
                    cursorBrush = SolidColor(c.ink),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { runSearch(query) }),
                    modifier = Modifier.weight(1f).focusRequester(focus),
                    decorationBox = { field ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (query.isEmpty()) Text("Search creators and videos", color = c.muted, fontSize = 15.sp)
                            field()
                        }
                    }
                )
                if (query.isNotEmpty()) {
                    Box(
                        Modifier.size(32.dp).noRippleClickable {
                            query = ""
                        },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Outlined.Close, "Clear search", tint = c.muted, modifier = Modifier.size(18.dp))
                    }
                }
            }
            Text(
                "Search",
                color = c.ink,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.noRippleClickable { runSearch(query) }.padding(start = 10.dp, top = 12.dp, bottom = 12.dp)
            )
        }

        when {
            !showingResults -> LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                if (recents.isNotEmpty()) {
                    item {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Recent", color = c.ink, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            Text(
                                "Clear",
                                color = c.muted,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.noRippleClickable {
                                    clearRecents(context)
                                    recents = emptyList()
                                }.padding(8.dp)
                            )
                        }
                    }
                    items(recents, key = { "r$it" }) { item ->
                        Row(
                            Modifier.fillMaxWidth().height(44.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.History, null, tint = c.muted, modifier = Modifier.size(18.dp))
                            Text(
                                item,
                                color = c.ink,
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).noRippleClickable { runSearch(item) }.padding(horizontal = 10.dp)
                            )
                            Box(
                                Modifier.size(36.dp).noRippleClickable {
                                    removeRecent(context, item)
                                    recents = recentQueries(context)
                                },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Outlined.Close, "Remove $item", tint = c.muted, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Suggested on Orbit", color = c.ink, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Row(
                            Modifier.noRippleClickable { suggestSeed++ }.padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.Refresh, "Refresh suggestions", tint = c.muted, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Refresh", color = c.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                itemsIndexed(suggestions, key = { _, item -> "s$item" }) { index, item ->
                    val hot = index < 2
                    Row(
                        Modifier.fillMaxWidth().height(44.dp).noRippleClickable { runSearch(item.removePrefix("#")) },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(if (hot) c.signalText else c.muted))
                        Spacer(Modifier.width(12.dp))
                        Text(
                            item,
                            color = if (hot) c.signalText else c.ink,
                            fontSize = 15.sp,
                            fontWeight = if (hot) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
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
            else -> LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                if (people.isNotEmpty()) {
                    item { Text("Creators", color = c.ink, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp, bottom = 8.dp)) }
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
    Box(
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

private fun removeRecent(context: Context, query: String) {
    val next = recentQueries(context).filter { !it.equals(query, true) }
    context.getSharedPreferences("orbit", Context.MODE_PRIVATE).edit().putString("search_recent", next.joinToString("\n")).apply()
}

private fun clearRecents(context: Context) {
    context.getSharedPreferences("orbit", Context.MODE_PRIVATE).edit().remove("search_recent").apply()
}
