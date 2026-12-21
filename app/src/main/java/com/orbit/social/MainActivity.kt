package com.orbit.social

import android.os.Bundle
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.Spa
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState

private val Ink = Color.Black
private val Panel = Color(0xFF191A22)
private val Muted = Color(0xFF9699A6)
private val Violet = Color(0xFF8B6CFF)
private val White = Color.White

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        setContent { OrbitApp() }
    }
}

data class FeedPost(
    val handle: String,
    val subtitle: String,
    val title: String,
    val description: String,
    val likes: String,
    val comments: String,
    val videoUrl: String? = null
) {
    /** Stable identity of one post, so a creator with several posts keeps separate like/save state. */
    val key: String get() = videoUrl ?: "$handle|$title"
}

private val samplePosts = listOf(
    FeedPost("orbit.community", "A place for every perspective", "A new point\nof view.", "Your world, in motion. The conversation starts here.", "2.4k", "186"),
    FeedPost("the.daily.frame", "Ideas worth sharing", "See it\ndifferently.", "Every perspective adds something to the picture.", "986", "74"),
    FeedPost("create.with.us", "Creator community", "Make room\nfor more.", "Discover people, ideas and stories beyond your usual feed.", "1.8k", "123")
)

class OrbitState {
    var posts by mutableStateOf(samplePosts)
    var tab by mutableIntStateOf(0)
    var unread by mutableIntStateOf(3)
    var feed by mutableIntStateOf(2)
    /** Likes and saves are per post (keyed by [FeedPost.key]), never shared between posts. */
    val likedPosts = mutableStateListOf<String>()
    val savedPosts = mutableStateListOf<String>()
    /** Handles of the creators the user follows; follow state is per creator, not global. */
    val followed = mutableStateListOf<String>()
    var searchOpen by mutableStateOf(false)
    var settingsOpen by mutableStateOf(false)
    var createOpen by mutableStateOf(false)
    var createTab by mutableIntStateOf(0)
    var captureMode by mutableIntStateOf(3)
    var textOpen by mutableStateOf(false)
    /** Video chosen from the gallery and waiting on the "New post" screen. */
    var pickedVideo by mutableStateOf<android.net.Uri?>(null)
    var commentsOpen by mutableStateOf(false)
    var searchText by mutableStateOf("")
    var draft by mutableStateOf("")
}

@Composable
private fun OrbitApp() {
    val state = remember { OrbitState() }
    LaunchedEffect(Unit) {
        runCatching { SupabaseApi.fetchPosts() }
            .onSuccess { if (it.isNotEmpty()) state.posts = it }
    }
    val barVisible = !state.searchOpen && !state.settingsOpen && !state.createOpen
    val onHomeFeed = barVisible && state.tab == 0
    MaterialTheme {
        Surface(Modifier.fillMaxSize(), color = Ink) {
            if (onHomeFeed) {
                Column(Modifier.fillMaxSize().background(Color.Black)) {
                    // Video lives only between the black status-bar strip and the black nav bar.
                    Box(Modifier.weight(1f).fillMaxWidth().statusBarsPadding()) { HomeScreen(state) }
                    BottomBar(state, Modifier.background(Color.Black))
                }
            } else Column(
                Modifier.fillMaxSize().statusBarsPadding()
            ) {
                Box(
                    Modifier.weight(1f).fillMaxWidth().then(
                        if (barVisible) Modifier else Modifier.navigationBarsPadding().imePadding()
                    )
                ) {
                    when {
                        state.searchOpen -> SearchScreen(state)
                        state.settingsOpen -> SettingsScreen(state)
                        state.createOpen -> if (state.textOpen) CreateScreen(state) else CreateFlow(state)
                        else -> when (state.tab) {
                            0 -> HomeScreen(state)
                            1 -> ExploreScreen(state)
                            2 -> InboxScreen()
                            else -> ProfileScreen(state)
                        }
                    }
                }
                if (barVisible) {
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

// Design tokens: shape and type used across every screen.
private val ButtonShape = RoundedCornerShape(12.dp)
private val FieldShape = RoundedCornerShape(12.dp)

/** Shared screen title: 28sp Bold. */
@Composable
private fun ScreenTitle(text: String) {
    Text(text, color = White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
}

/** Shared top-right text action (Close / Done / Cancel). */
@Composable
private fun TitleAction(text: String, onClick: () -> Unit) {
    Text(text, color = Violet, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(onClick = onClick))
}

@Composable
private fun TopBar(title: String, onSearch: () -> Unit, onSettings: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ScreenTitle(title)
        Spacer(Modifier.weight(1f))
        Icon(Icons.Outlined.Search, "Search", tint = White, modifier = Modifier.size(NavIconSize).clickable { onSearch() })
        Spacer(Modifier.width(22.dp))
        Icon(Icons.Outlined.Tune, "Settings", tint = White, modifier = Modifier.size(NavIconSize).clickable { onSettings() })
    }
}

@Composable
private fun HomeScreen(state: OrbitState) {
    val context = LocalContext.current
    val posts = state.posts
    val pagerState = rememberPagerState { posts.size }
    val currentPage = pagerState.currentPage.coerceIn(0, posts.lastIndex)
    val post = posts[currentPage]
    val pool = rememberFeedPlayerPool()
    // The page the viewer paused. It only applies to that page, so every other page starts playing.
    var pausedPage by remember { mutableIntStateOf(-1) }
    val paused = pausedPage == currentPage
    var foreground by remember { mutableStateOf(true) }
    // Caption expansion belongs to the page on screen; swiping to another video collapses it.
    var captionExpanded by remember(currentPage) { mutableStateOf(false) }
    DisposableEffect(Unit) {
        pool.onError = { code -> Toast.makeText(context, "Video error: $code", Toast.LENGTH_LONG).show() }
        val lifecycle = (context as? ComponentActivity)?.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> foreground = false
                Lifecycle.Event.ON_START -> foreground = true
                else -> Unit
            }
        }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer) }
    }
    // Keeps previous/current/next prepared; only the current page plays.
    LaunchedEffect(posts, currentPage, foreground, paused) {
        pool.sync({ posts.getOrNull(it)?.videoUrl }, currentPage, foreground && !paused)
    }
    // Solid black behind every video: maximum contrast, nothing that changes per clip.
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        BoxWithConstraints(Modifier.fillMaxSize()) {

            // Post media: centred horizontally and vertically in the feed area.
            val artSize = minOf(maxWidth * 0.32f, maxHeight * 0.4f, 220.dp)
            VerticalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                beyondViewportPageCount = 1
            ) { page ->
                val p = posts[page]
                val inWindow = kotlin.math.abs(page - currentPage) <= 1
                Box(
                    Modifier.fillMaxSize().clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null
                    ) {
                        // Tap = play/pause on the video that is on screen.
                        if (page == currentPage && p.videoUrl != null) {
                            pausedPage = if (paused) -1 else page
                        }
                    },
                    contentAlignment = Alignment.Center
                ) {
                    if (p.videoUrl != null) {
                        VideoPlayer(
                            player = if (inWindow) pool.playerFor(page) else null,
                            modifier = Modifier.fillMaxSize()
                        )
                        AnimatedVisibility(
                            visible = paused && page == currentPage,
                            enter = fadeIn(tween(120)),
                            exit = fadeOut(tween(160))
                        ) {
                            Box(
                                Modifier.size(76.dp).clip(CircleShape).background(Color.Black.copy(alpha = .45f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.PlayArrow, "Paused", tint = White, modifier = Modifier.size(44.dp))
                            }
                        }
                    } else {
                        ScenicArtwork(Modifier.size(artSize))
                    }
                }
            }

            val scrimHeight by animateDpAsState(if (captionExpanded) 420.dp else 200.dp, tween(220), label = "scrimH")
            val scrimAlpha by animateFloatAsState(if (captionExpanded) .8f else .55f, tween(220), label = "scrimA")
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(scrimHeight)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = scrimAlpha))))
            )

            Column(
                Modifier.align(Alignment.BottomEnd).padding(end = 17.dp, bottom = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                FollowAvatar(following = post.handle in state.followed) {
                    if (post.handle !in state.followed) state.followed.add(post.handle)
                }
                val liked = post.key in state.likedPosts
                val saved = post.key in state.savedPosts
                Engagement(
                    icon = if (liked) Icons.Default.Favorite else Icons.Outlined.FavoriteBorder,
                    label = post.likes,
                    tint = if (liked) LikeRed else White,
                    onClick = { if (liked) state.likedPosts.remove(post.key) else state.likedPosts.add(post.key) }
                )
                Engagement(Icons.Outlined.ChatBubbleOutline, post.comments) { state.commentsOpen = true }
                Engagement(Icons.Outlined.Share, "Share") {
                    Toast.makeText(context, "Share link coming soon", Toast.LENGTH_SHORT).show()
                }
                Engagement(
                    icon = if (saved) Icons.Default.Bookmark else Icons.Outlined.BookmarkBorder,
                    label = "Save",
                    onClick = {
                        if (saved) state.savedPosts.remove(post.key) else state.savedPosts.add(post.key)
                        Toast.makeText(context, if (saved) "Removed from saved" else "Saved", Toast.LENGTH_SHORT).show()
                    }
                )
            }

            Column(
                Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .padding(start = 16.dp, end = 84.dp, bottom = 12.dp)
                    .animateContentSize(tween(220))
            ) {
                Text(post.handle, color = White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                CaptionText(
                    text = "${post.description}  #community  #discover",
                    expanded = captionExpanded,
                    onToggle = { captionExpanded = !captionExpanded }
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 11.dp)
                ) {
                    Icon(Icons.Default.MusicNote, null, tint = White, modifier = Modifier.size(16.dp))
                    Text(
                        "  Original sound · ${post.handle}",
                        color = White.copy(alpha = .9f),
                        fontSize = 12.sp
                    )
                }
            }
        }
        HomeHeader(state, Modifier.align(Alignment.TopCenter))
    }
}

/** TikTok-style caption: two lines with "… more"; tap to grow upward, tap "less" to shrink back. */
@Composable
private fun CaptionText(text: String, expanded: Boolean, onToggle: () -> Unit) {
    val measurer = rememberTextMeasurer()
    val style = TextStyle(color = White, fontSize = 16.sp, lineHeight = 22.sp)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val widthPx = constraints.maxWidth
        // null = the whole caption fits in two lines, so there is nothing to expand.
        val cut: String? = remember(text, widthPx) {
            fun lines(t: String) = measurer.measure(
                AnnotatedString(t), style, constraints = Constraints(maxWidth = widthPx)
            ).lineCount
            if (lines(text) <= 2) null else {
                var end = text.length
                while (end > 0) {
                    if (end < text.length && Character.isLowSurrogate(text[end])) { end--; continue }
                    if (lines(text.substring(0, end).trimEnd() + "… more") <= 2) break
                    end -= 4
                }
                var out = text.substring(0, end.coerceAtLeast(0))
                // Never cut a word in half: back up to the previous space.
                if (end in 1 until text.length && !text[end - 1].isWhitespace() && !text[end].isWhitespace()) {
                    val sp = out.lastIndexOf(' ')
                    if (sp > 0) out = out.substring(0, sp)
                }
                out.trimEnd()
            }
        }
        val toggle = Modifier.clickable(
            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
            indication = null,
            onClick = onToggle
        )
        when {
            cut == null -> Text(text, style = style)
            expanded -> Text(
                buildAnnotatedString {
                    append(text)
                    append("  ")
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("less") }
                },
                style = style,
                modifier = toggle
            )
            else -> Text(
                buildAnnotatedString {
                    append(cut)
                    append("… ")
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("more") }
                },
                style = style,
                maxLines = 2,
                modifier = toggle
            )
        }
    }
}

// Feed tabs. Only "Discover" is wired to the feed today.
// TODO: "Your Orbit" = accounts you follow; "Nearby" = posts by location (placeholder for now).
private val feedFilters = listOf("Your Orbit", "Nearby", "Discover")
private const val NEARBY_TAB = 1

@Composable
private fun HomeHeader(state: OrbitState, modifier: Modifier = Modifier) {
    val scroll = rememberScrollState()
    val context = LocalContext.current
    Row(
        modifier.fillMaxWidth()
            .height(60.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "orbit",
            color = White,
            fontSize = 24.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = (-1.4).sp
        )
        Spacer(Modifier.width(12.dp))
        Row(
            Modifier.weight(1f)
                .horizontalScroll(scroll),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            feedFilters.forEachIndexed { i, label ->
                FeedTab(label, state.feed == i) {
                    if (i == NEARBY_TAB) {
                        Toast.makeText(context, "Nearby is coming soon", Toast.LENGTH_SHORT).show()
                    } else state.feed = i
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        ShadowIcon(
            Icons.Outlined.Search, "Search", White, NavIconSize,
            Modifier.clickable { state.tab = 1 }
        )
    }
}

@Composable
private fun FeedTab(label: String, selected: Boolean, onClick: () -> Unit) {
    val t by animateFloatAsState(if (selected) 1f else 0f, label = "feedTab")
    Text(
        label,
        color = lerp(White.copy(alpha = .6f), White, t),
        style = TextStyle(shadow = Shadow(Color.Black.copy(alpha = .45f), Offset(0f, 2f), 6f)),
        fontSize = 14.sp,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier.clickable { onClick() }.padding(vertical = 12.dp)
    )
}

@Composable
private fun ScenicArtwork(modifier: Modifier = Modifier) {
    Canvas(modifier.clip(RoundedCornerShape(12.dp))) {
        val w = size.width
        val h = size.height
        drawRect(
            brush = Brush.verticalGradient(
                listOf(Color(0xFF55B9E9), Color(0xFFB9E6E9), Color(0xFFDAE6C1))
            )
        )
        drawCircle(
            color = Color(0xFFFFE7A3),
            radius = w * .085f,
            center = Offset(w * .78f, h * .20f)
        )
        val farMountain = Path().apply {
            moveTo(0f, h * .62f)
            lineTo(w * .28f, h * .25f)
            lineTo(w * .48f, h * .55f)
            lineTo(w * .70f, h * .30f)
            lineTo(w, h * .66f)
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        drawPath(farMountain, Color(0xFF6D9292))
        val nearHill = Path().apply {
            moveTo(0f, h * .68f)
            quadraticTo(w * .36f, h * .49f, w * .57f, h * .70f)
            quadraticTo(w * .82f, h * .50f, w, h * .65f)
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        drawPath(nearHill, Color(0xFF347B59))
        val river = Path().apply {
            moveTo(w * .34f, h)
            quadraticTo(w * .56f, h * .78f, w * .46f, h * .66f)
            quadraticTo(w * .62f, h * .72f, w * .75f, h * .64f)
            lineTo(w * .64f, h)
            close()
        }
        drawPath(river, Color(0xFF61C5D7))
        for (i in 0..4) {
            val x = w * (0.08f + i * .19f)
            val y = h * (0.64f + (i % 2) * .07f)
            drawCircle(Color(0xFF1D6548), w * .085f, Offset(x, y))
            drawCircle(Color(0xFF2D8757), w * .062f, Offset(x, y - h * .07f))
        }
    }
}

// One icon language: outlined glyphs, filled only to show an active state (liked, saved, selected).
private val RailIconSize = 28.dp
private val NavIconSize = 26.dp // bottom nav + search
private val LikeRed = Color(0xFFFF3B5C)

/** Icon with a faint 1dp shadow so it stays readable on bright video. */
@Composable
private fun ShadowIcon(icon: ImageVector, description: String?, tint: Color, size: Dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size)) {
        Icon(icon, null, tint = Color.Black.copy(alpha = .35f), modifier = Modifier.size(size).offset(y = 1.dp))
        Icon(icon, description, tint = tint, modifier = Modifier.size(size))
    }
}

/**
 * TikTok-style creator button for the top of the right rail: the creator's avatar in a white ring
 * with a red "+" badge straddling its bottom edge. Tapping the badge follows; once following,
 * the badge turns into a check and fades away, leaving just the avatar.
 */
@Composable
private fun FollowAvatar(following: Boolean, onFollow: () -> Unit) {
    val badge = 22.dp
    var showCheck by remember { mutableStateOf(false) }
    LaunchedEffect(following) {
        if (following) { showCheck = true; kotlinx.coroutines.delay(700); showCheck = false }
    }
    Box(Modifier.size(width = 52.dp, height = 52.dp + badge / 2), contentAlignment = Alignment.TopCenter) {
        Box(
            Modifier.size(52.dp).clip(CircleShape).background(White).padding(2.dp).clip(CircleShape)
        ) { Avatar(48) }
        AnimatedVisibility(
            visible = !following || showCheck,
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(200)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Box(
                Modifier.size(badge).clip(CircleShape)
                    .background(if (following) White else LikeRed)
                    .clickable(enabled = !following) { onFollow() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (following) Icons.Default.Check else Icons.Default.Add,
                    if (following) "Following" else "Follow",
                    tint = if (following) LikeRed else White,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}

@Composable
private fun Engagement(icon: ImageVector, label: String, tint: Color = White, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable { onClick() }) {
        ShadowIcon(icon, label, tint, RailIconSize)
        Spacer(Modifier.height(4.dp))
        Text(label, color = White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ExploreScreen(state: OrbitState) {
    Column(Modifier.fillMaxSize()) {
        TopBar("Friends", { state.tab = 1 }, { state.settingsOpen = true })
        Text("Find people, topics and ideas.", color = Muted, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        OutlinedTextField(
            value = state.searchText, onValueChange = { state.searchText = it },
            placeholder = { Text("Search people, topics and ideas", color = Muted) },
            leadingIcon = { Icon(Icons.Outlined.Search, null, tint = Muted) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
            singleLine = true,
            shape = FieldShape
        )
        Text("TRENDING TOPICS", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        listOf("Photography", "Technology", "Culture", "Design", "Travel", "Music").chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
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
            ScreenTitle("Search")
            Spacer(Modifier.weight(1f))
            TitleAction("Cancel") { state.searchOpen = false }
        }
        Spacer(Modifier.height(20.dp))
        OutlinedTextField(value = state.searchText, onValueChange = { state.searchText = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, shape = FieldShape, placeholder = { Text("People, topics, posts", color = Muted) })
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
                Icon(Icons.Outlined.Spa, null, tint = Violet, modifier = Modifier.size(42.dp))
                Spacer(Modifier.height(14.dp))
                Text("Your inbox is quiet.", color = White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("When someone messages you, it will show up here.", color = Muted, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

@Composable
private fun ProfileScreen(state: OrbitState) {
    Column(Modifier.fillMaxSize()) {
        TopBar("Profile", { state.tab = 1 }, { state.settingsOpen = true })
        Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Avatar(82)
            Spacer(Modifier.height(14.dp))
            Text("Your name", color = White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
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
            Button(onClick = { state.createOpen = true }, colors = ButtonDefaults.buttonColors(containerColor = Violet), shape = ButtonShape) { Text("Create your first post") }
        }
    }
}

@Composable
private fun ProfileStat(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(label, color = Muted, fontSize = 12.sp)
    }
}

@Composable
private fun CreateScreen(state: OrbitState) {
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ScreenTitle("Create")
            Spacer(Modifier.weight(1f))
            TitleAction("Close") { state.textOpen = false }
        }
        Spacer(Modifier.height(24.dp))
        Text("Share a thought or moment.", color = Muted, fontSize = 14.sp)
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(value = state.draft, onValueChange = { state.draft = it }, modifier = Modifier.fillMaxWidth().weight(1f), shape = FieldShape, placeholder = { Text("What's happening?", color = Muted) })
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Image, null, tint = Violet)
            Text("  Add photo or video", color = Muted, fontSize = 14.sp)
            Spacer(Modifier.weight(1f))
            Button(onClick = { state.draft = ""; state.textOpen = false; state.createTab = 0; state.createOpen = false }, colors = ButtonDefaults.buttonColors(containerColor = Violet), enabled = state.draft.isNotBlank(), shape = ButtonShape) { Text("Post") }
        }
    }
}

@Composable
private fun SettingsScreen(state: OrbitState) {
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ScreenTitle("Settings")
            Spacer(Modifier.weight(1f))
            TitleAction("Done") { state.settingsOpen = false }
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
private fun BottomBar(state: OrbitState, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding()
                .padding(top = 4.dp, bottom = 0.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            NavItem(Icons.Default.Home, Icons.Outlined.Home, "Home", state.tab == 0, Modifier.weight(1f)) { state.tab = 0 }
            NavItem(Icons.Default.People, Icons.Outlined.People, "Friends", state.tab == 1, Modifier.weight(1f)) { state.tab = 1 }
            CreateNavItem(Modifier.weight(1f)) { state.createOpen = true }
            NavItem(Icons.Default.Spa, Icons.Outlined.Spa, "Inbox", state.tab == 2, Modifier.weight(1f), badge = state.unread) {
                state.tab = 2
                state.unread = 0
            }
            NavItem(Icons.Default.Person, Icons.Outlined.Person, "Profile", state.tab == 3, Modifier.weight(1f)) { state.tab = 3 }
        }
    }
}

@Composable
private fun NavItem(
    selectedIcon: ImageVector,
    icon: ImageVector,
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    badge: Int = 0,
    onClick: () -> Unit
) {
    val tint = White
    val scale by animateFloatAsState(if (selected) 1.1f else 1f, label = "navScale")
    Column(
        modifier.clickable(onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.graphicsLayer { scaleX = scale; scaleY = scale }) {
            Icon(
                if (selected) selectedIcon else icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(NavIconSize)
            )
            if (badge > 0) {
                Box(
                    Modifier.align(Alignment.TopEnd)
                        .offset(x = 9.dp, y = (-5).dp)
                        .defaultMinSize(minWidth = 16.dp, minHeight = 16.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFFF3B5C)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        if (badge > 9) "9+" else "$badge",
                        color = White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(label, color = tint, fontSize = 11.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
    }
}

@Composable
private fun CreateNavItem(modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier.clickable(onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier.size(width = 46.dp, height = 28.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(White),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.Add, null, tint = Ink, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.height(2.dp))
        Text("Create", color = White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}
