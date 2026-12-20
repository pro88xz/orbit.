package com.orbit.social

import android.os.Bundle
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

private val Ink = Color(0xFF101116)
private val Panel = Color(0xFF191A22)
private val Muted = Color(0xFF9699A6)
private val Violet = Color(0xFF8B6CFF)
private val White = Color.White

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, true)
        window.statusBarColor = android.graphics.Color.rgb(16, 17, 22)
        window.navigationBarColor = android.graphics.Color.rgb(23, 24, 31)
        setContent { OrbitApp() }
    }
}

private data class FeedPost(
    val handle: String,
    val subtitle: String,
    val title: String,
    val description: String,
    val likes: String,
    val comments: String
)

private val samplePosts = listOf(
    FeedPost("orbit.community", "A place for every perspective", "A new point\nof view.", "Your world, in motion. The conversation starts here.", "2.4k", "186"),
    FeedPost("the.daily.frame", "Ideas worth sharing", "See it\ndifferently.", "Every perspective adds something to the picture.", "986", "74"),
    FeedPost("create.with.us", "Creator community", "Make room\nfor more.", "Discover people, ideas and stories beyond your usual feed.", "1.8k", "123")
)

class OrbitState {
    var tab by mutableIntStateOf(0)
    var feed by mutableIntStateOf(0)
    var liked by mutableStateOf(false)
    var following by mutableStateOf(false)
    var searchOpen by mutableStateOf(false)
    var settingsOpen by mutableStateOf(false)
    var createOpen by mutableStateOf(false)
    var commentsOpen by mutableStateOf(false)
    var searchText by mutableStateOf("")
    var draft by mutableStateOf("")
}

@Composable
private fun OrbitApp() {
    val state = remember { OrbitState() }
    MaterialTheme {
        Surface(Modifier.fillMaxSize(), color = Ink) {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        state.searchOpen -> SearchScreen(state)
                        state.settingsOpen -> SettingsScreen(state)
                        state.createOpen -> CreateScreen(state)
                        else -> when (state.tab) {
                            0 -> HomeScreen(state)
                            1 -> ExploreScreen(state)
                            2 -> InboxScreen()
                            else -> ProfileScreen(state)
                        }
                    }
                }
                if (!state.searchOpen && !state.settingsOpen && !state.createOpen) {
                    BottomBar(state)
                }
            }
            if (state.commentsOpen) {
                AlertDialog(
                    onDismissRequest = { state.commentsOpen = false },
                    containerColor = Panel,
                    title = { Text("Comments", color = White) },
                    text = { Text("The conversation starts here. Comments will appear here as people respond.", color = Muted) },
                    confirmButton = {
                        TextButton(onClick = { state.commentsOpen = false }) { Text("Close", color = Violet) }
                    }
                )
            }
        }
    }
}

@Composable
private fun TopBar(title: String, onSearch: () -> Unit, onSettings: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = White, fontSize = 29.sp, fontWeight = FontWeight.Black, letterSpacing = (-1).sp)
        Spacer(Modifier.weight(1f))
        Icon(Icons.Default.Search, "Search", tint = White, modifier = Modifier.size(25.dp).clickable { onSearch() })
        Spacer(Modifier.width(22.dp))
        Icon(Icons.Default.Tune, "Settings", tint = White, modifier = Modifier.size(24.dp).clickable { onSettings() })
    }
}

@Composable
private fun HomeScreen(state: OrbitState) {
    val context = LocalContext.current
    val post = samplePosts[state.feed.coerceIn(0, 2)]
    Box(Modifier.fillMaxSize().background(Ink)) {
        // Main media canvas: a calm visual placeholder until real post media is connected.
        Box(
            Modifier.fillMaxSize().padding(bottom = 4.dp)
                .background(Brush.verticalGradient(listOf(Color(0xFFB7AAA8), Color(0xFF574747), Color(0xFF17171C), Ink)))
        ) {
            Box(
                Modifier.align(Alignment.Center).size(184.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF7C9BA8), Color(0xFF526C72), Color(0xFF344B45)))),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Image, contentDescription = "Post media preview", tint = White.copy(alpha = .8f), modifier = Modifier.size(52.dp))
            }
        }

        Row(
            Modifier.align(Alignment.TopStart).fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(48.dp).clip(CircleShape).background(White).clickable { state.settingsOpen = true }, contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Menu, "Menu", tint = Ink, modifier = Modifier.size(26.dp))
            }
            Spacer(Modifier.weight(1f))
            Row(
                Modifier.clip(RoundedCornerShape(30.dp)).background(White).padding(horizontal = 17.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Edit, "Create post", tint = Ink, modifier = Modifier.size(24.dp).clickable { state.createOpen = true })
                Spacer(Modifier.width(20.dp))
                Icon(Icons.Default.MoreHoriz, "More options", tint = Ink, modifier = Modifier.size(25.dp).clickable { state.settingsOpen = true })
            }
        }

        Column(
            Modifier.align(Alignment.CenterEnd).padding(end = 17.dp, top = 65.dp, bottom = 150.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(25.dp)
        ) {
            Engagement(icon = if (state.liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder, label = if (state.liked) "1,205" else "1,204", onClick = { state.liked = !state.liked })
            Engagement(icon = Icons.Default.ChatBubbleOutline, label = post.comments, onClick = { state.commentsOpen = true })
            Engagement(icon = Icons.Default.Share, label = "Share", onClick = { Toast.makeText(context, "Share link coming soon", Toast.LENGTH_SHORT).show() })
            Engagement(icon = Icons.Default.BookmarkBorder, label = "Save", onClick = { Toast.makeText(context, "Saved", Toast.LENGTH_SHORT).show() })
        }

        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 20.dp, end = 94.dp, bottom = 22.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(40)
                Spacer(Modifier.width(10.dp))
                Text("@${post.handle}", color = White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(10.dp))
                Button(
                    onClick = { state.following = !state.following },
                    colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = White),
                    shape = RoundedCornerShape(10.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, White.copy(alpha = .8f)),
                    contentPadding = PaddingValues(horizontal = 13.dp, vertical = 4.dp)
                ) { Text(if (state.following) "Following" else "Follow", fontSize = 12.sp) }
            }
            Spacer(Modifier.height(15.dp))
            Text(post.description, color = White, fontSize = 15.sp, lineHeight = 21.sp)
            Text("🌍  #community  #discover", color = White, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 13.dp)) {
                Icon(Icons.Default.MusicNote, null, tint = White, modifier = Modifier.size(16.dp))
                Text("  Original sound · ${post.handle}", color = White.copy(alpha = .9f), fontSize = 12.sp)
            }
        }

        Box(
            Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 28.dp)
                .size(46.dp).clip(CircleShape).background(Color(0xFFE7C29A)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.MusicNote, "Original sound", tint = Ink, modifier = Modifier.size(23.dp))
        }
    }
}

@Composable
private fun Engagement(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable { onClick() }) {
        Icon(icon, contentDescription = label, tint = White, modifier = Modifier.size(27.dp))
        Spacer(Modifier.height(5.dp))
        Text(label, color = White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ExploreScreen(state: OrbitState) {
    Column(Modifier.fillMaxSize()) {
        TopBar("Explore", { state.searchOpen = true }, { state.settingsOpen = true })
        Text("Find your next perspective.", color = Muted, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        OutlinedTextField(
            value = state.searchText, onValueChange = { state.searchText = it },
            placeholder = { Text("Search people, topics and ideas", color = Muted) },
            leadingIcon = { Icon(Icons.Default.Search, null, tint = Muted) },
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            singleLine = true
        )
        Text("TRENDING TOPICS", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        listOf("Photography", "Technology", "Culture", "Design", "Travel", "Music").chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { topic ->
                    Box(Modifier.weight(1f).padding(vertical = 5.dp).clip(RoundedCornerShape(16.dp)).background(Panel).clickable { state.searchText = topic }.padding(18.dp)) {
                        Text("# $topic", color = White, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchScreen(state: OrbitState) {
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Search", color = White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("Cancel", color = Violet, modifier = Modifier.clickable { state.searchOpen = false })
        }
        Spacer(Modifier.height(20.dp))
        OutlinedTextField(value = state.searchText, onValueChange = { state.searchText = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("People, topics, posts", color = Muted) })
        Text("Explore what people are talking about.", color = Muted, fontSize = 14.sp, modifier = Modifier.padding(top = 18.dp))
    }
}

@Composable
private fun InboxScreen() {
    Column(Modifier.fillMaxSize()) {
        TopBar("Inbox", {}, {})
        Text("Your conversations", color = Muted, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        Spacer(Modifier.height(24.dp))
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.ChatBubbleOutline, null, tint = Violet, modifier = Modifier.size(42.dp))
                Spacer(Modifier.height(14.dp))
                Text("Your inbox is quiet.", color = White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("When someone messages you, it will show up here.", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

@Composable
private fun ProfileScreen(state: OrbitState) {
    Column(Modifier.fillMaxSize()) {
        TopBar("Profile", { state.searchOpen = true }, { state.settingsOpen = true })
        Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Avatar(82)
            Spacer(Modifier.height(14.dp))
            Text("Your name", color = White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text("@yourhandle", color = Muted, fontSize = 14.sp)
            Spacer(Modifier.height(18.dp))
            Text("Share your perspective with the world.", color = Muted, fontSize = 14.sp)
            Spacer(Modifier.height(22.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                ProfileStat("0", "Posts")
                ProfileStat("0", "Followers")
                ProfileStat("0", "Following")
            }
            Spacer(Modifier.height(26.dp))
            Button(onClick = { state.createOpen = true }, colors = ButtonDefaults.buttonColors(containerColor = Violet)) { Text("Create your first post") }
        }
    }
}

@Composable
private fun ProfileStat(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text(label, color = Muted, fontSize = 12.sp)
    }
}

@Composable
private fun CreateScreen(state: OrbitState) {
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Create", color = White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("Close", color = Violet, modifier = Modifier.clickable { state.createOpen = false })
        }
        Spacer(Modifier.height(24.dp))
        Text("Share a thought or moment.", color = Muted, fontSize = 14.sp)
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(value = state.draft, onValueChange = { state.draft = it }, modifier = Modifier.fillMaxWidth().weight(1f), placeholder = { Text("What's happening?", color = Muted) })
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Image, null, tint = Violet)
            Text("  Add photo or video", color = Muted, fontSize = 13.sp)
            Spacer(Modifier.weight(1f))
            Button(onClick = { state.draft = ""; state.createOpen = false }, colors = ButtonDefaults.buttonColors(containerColor = Violet), enabled = state.draft.isNotBlank()) { Text("Post") }
        }
    }
}

@Composable
private fun SettingsScreen(state: OrbitState) {
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Settings", color = White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("Done", color = Violet, modifier = Modifier.clickable { state.settingsOpen = false })
        }
        Spacer(Modifier.height(24.dp))
        listOf("Account", "Privacy and safety", "Notifications", "Content preferences", "About ORBIT").forEach {
            Text(it, color = White, fontSize = 16.sp, modifier = Modifier.fillMaxWidth().clickable { }.padding(vertical = 18.dp))
        }
    }
}

@Composable
private fun Avatar(size: Int) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Violet, Color(0xFF4CC8C2)))))
}

@Composable
private fun BottomBar(state: OrbitState) {
    Row(
        Modifier.fillMaxWidth().background(Color(0xFF17181F)).padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        NavItem(Icons.Default.Home, "Home", state.tab == 0) { state.tab = 0 }
        NavItem(Icons.Default.Search, "Discover", state.tab == 1) { state.tab = 1 }
        Box(
            Modifier.size(width = 72.dp, height = 48.dp).clip(RoundedCornerShape(15.dp))
                .background(White).clickable { state.createOpen = true },
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.Add, "Create", tint = Ink, modifier = Modifier.size(31.dp))
        }
        NavItem(Icons.Default.Spa, "Inbox", state.tab == 2) { state.tab = 2 }
        NavItem(Icons.Default.RadioButtonUnchecked, "Profile", state.tab == 3) { state.tab = 3 }
    }
}

@Composable
private fun NavItem(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    Column(Modifier.clickable(onClick = onClick).padding(horizontal = 3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, contentDescription = label, tint = if (selected) White else Muted, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, color = if (selected) White else Muted, fontSize = 10.sp)
    }
}
