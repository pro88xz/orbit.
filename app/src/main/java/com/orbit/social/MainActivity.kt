package com.orbit.social

import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.graphics.vector.group
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.SolidColor
import android.os.Bundle
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.outlined.Group
import androidx.compose.ui.platform.LocalContext
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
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
import androidx.compose.material.icons.outlined.Person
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

import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.ViewCarousel
import androidx.compose.material.icons.outlined.ViewCarousel
import androidx.compose.material.icons.outlined.Inbox
import kotlin.math.cos
import kotlin.math.sin

private val Ink = Color.Black
private val Panel = Color(0xFF16171C)
private val Muted = Color(0xFF9A9CA6)
private val White = Color.White
private val Accent = OrbitAccent
private val OnAccent = OrbitOnAccent

/** The two rings around you. Inner circle posts come first in "Your Orbit". */
internal const val RING_INNER = 0
internal const val RING_OUTER = 1

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Hands off from the system launch screen (black + ring icon) to LaunchScreen.
        installSplashScreen()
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
    val videoUrl: String? = null,
    /** Shows a verification badge next to the creator's name. Nothing sets this yet. */
    val verified: Boolean = false
) {
    /** Stable identity of one post, so a creator with several posts keeps separate like/save state. */
    val key: String get() = videoUrl ?: "$handle|$title"
}

// Shown only until real posts load (or if they can't). Counts are honest zeros, not invented numbers.
private val samplePosts = listOf(
    FeedPost("orbit.hq", "", "", "Welcome. Swipe up for the next one.", "0", "0"),
    FeedPost("first.light", "", "", "Tap + on any video to add a friend.", "0", "0"),
    FeedPost("loop.notes", "", "", "Friends shows people you added. For You shows everyone.", "0", "0")
)

class OrbitState {
    var posts by mutableStateOf(samplePosts)
    var tab by mutableIntStateOf(0)
    var unread by mutableIntStateOf(0)
    /** 0 = Your Orbit (only people you added), 1 = Nearby (not live yet), 2 = Discover (everyone). */
    var feed by mutableIntStateOf(2)
    /** Likes and saves are per post (keyed by [FeedPost.key]), never shared between posts. */
    val likedPosts = mutableStateListOf<String>()
    val savedPosts = mutableStateListOf<String>()
    /** The viewer's orbit: creator handle -> [RING_INNER] or [RING_OUTER]. */
    val orbit = mutableStateMapOf<String, Int>()
    /** Handle waiting on the "which ring?" dialog. */
    var ringPickFor by mutableStateOf<String?>(null)
    /** Post the feed should open on, set when you tap a video on the Orbit tab. */
    var startKey: String? = null
    var searchOpen by mutableStateOf(false)
    var settingsOpen by mutableStateOf(false)
    var createOpen by mutableStateOf(false)
    /** Video chosen from the gallery and waiting on the "New video" screen. */
    var pickedVideo by mutableStateOf<android.net.Uri?>(null)
    /** The post whose comments are open, and this session's comments per post. */
    var commentsFor by mutableStateOf<FeedPost?>(null)
    /** The player on screen, for moment comments. */
    var player: androidx.media3.exoplayer.ExoPlayer? = null
    val comments = mutableStateMapOf<String, androidx.compose.runtime.snapshots.SnapshotStateList<OrbitComment>>()
    var searchText by mutableStateOf("")
    /** Create hub: 0 = Camera, 1 = Templates (Live is a placeholder and never becomes a tab). */
    var createTab by mutableIntStateOf(0)
    /** Text moment composer (placeholder: nothing is posted yet). */
    var textOpen by mutableStateOf(false)
    var draft by mutableStateOf("")
}

@Composable
private fun OrbitApp() {
    val state = remember { OrbitState() }
    LaunchedEffect(Unit) {
        runCatching { SupabaseApi.fetchPosts() }
            .onSuccess { if (it.isNotEmpty()) state.posts = it }
    }
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("orbit", android.content.Context.MODE_PRIVATE) }
    // Your orbit survives restarts. Stored as "ring|handle".
    remember {
        prefs.getStringSet("members", emptySet()).orEmpty().forEach {
            state.orbit[it.substringAfter('|')] = it.substringBefore('|').toIntOrNull() ?: RING_OUTER
        }
    }
    LaunchedEffect(Unit) {
        snapshotFlow { state.orbit.map { "${it.value}|${it.key}" }.toSet() }
            .collect { prefs.edit().putStringSet("members", it).apply() }
    }
    var showLaunch by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(1100)
        showLaunch = false
    }
    var onboarded by remember { mutableStateOf(prefs.getBoolean("onboarded", false)) }
    val barVisible = !state.searchOpen && !state.settingsOpen && !state.createOpen
    val immersive = barVisible && state.tab <= 1
    MaterialTheme {
        Surface(Modifier.fillMaxSize(), color = Ink) {
            if (showLaunch) {
                LaunchScreen()
                return@Surface
            }
            if (!onboarded) {
                OnboardingScreen {
                    prefs.edit().putBoolean("onboarded", true).apply()
                    onboarded = true
                }
                return@Surface
            }
            Column(
                Modifier.fillMaxSize().then(if (immersive) Modifier else Modifier.statusBarsPadding())
                    .then(if (state.commentsFor != null) Modifier.imePadding() else Modifier)
            ) {
                Box(
                    Modifier.weight(1f).fillMaxWidth().then(
                        if (barVisible) Modifier else Modifier.navigationBarsPadding().imePadding()
                    )
                ) {
                    when {
                        state.searchOpen -> SearchScreen(state)
                        state.settingsOpen -> SettingsScreen(state)
                        state.createOpen -> CreateFlow(state)
                        else -> when (state.tab) {
                            0 -> HomeScreen(state)
                            1 -> FriendsScreen(state)
                            2 -> InboxScreen()
                            else -> ProfileScreen(state)
                        }
                    }
                }
                val commenting = state.commentsFor
                if (commenting != null) {
                    CommentsSheet(
                        comments = state.comments.getOrPut(commenting.key) { mutableStateListOf() },
                        orbit = state.orbit,
                        creator = commenting.handle,
                        positionMs = { state.player?.currentPosition },
                        onSeek = { state.player?.seekTo(it) },
                        onDismiss = { state.commentsFor = null },
                        // Takes more of the space while the keyboard is up.
                        modifier = Modifier.weight(
                            if (WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0) 4f else 1.15f
                        )
                    )
                } else if (barVisible) BottomBar(state)
            }
            state.ringPickFor?.let { handle ->
                AlertDialog(
                    onDismissRequest = { state.ringPickFor = null },
                    containerColor = Panel,
                    title = { Text(if (handle in state.orbit) handle else "Add $handle", color = White) },
                    text = {
                        Text(
                            "Friends show up in your Friends feed. Close friends come first.",
                            color = Muted
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = { state.orbit[handle] = RING_INNER; state.ringPickFor = null }) {
                            Text("Close friend", color = Accent, fontWeight = FontWeight.Bold)
                        }
                    },
                    dismissButton = {
                        Row {
                            if (handle in state.orbit) {
                                TextButton(onClick = { state.orbit.remove(handle); state.ringPickFor = null }) {
                                    Text("Remove", color = Muted)
                                }
                            }
                            TextButton(onClick = { state.orbit[handle] = RING_OUTER; state.ringPickFor = null }) {
                                Text("Friend", color = White)
                            }
                        }
                    }
                )
            }
        }
    }
}

// Design tokens: shape and type used across every screen.
private val ButtonShape = RoundedCornerShape(12.dp)
private val FieldShape = RoundedCornerShape(12.dp)
private val NavIconSize = 26.dp

@Composable
private fun accentButtonColors() = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent)

/** Shared screen title: 28sp Bold. */
@Composable
private fun ScreenTitle(text: String) {
    Text(text, color = White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
}

/** Shared top-right text action (Close / Done / Cancel). */
@Composable
private fun TitleAction(text: String, onClick: () -> Unit) {
    Text(text, color = Accent, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(onClick = onClick))
}

@Composable
private fun TopBar(title: String, onSearch: () -> Unit, onSettings: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ScreenTitle(title)
        Spacer(Modifier.weight(1f))
        Icon(Ph.MagnifyingGlassBold, "Search", tint = White, modifier = Modifier.size(NavIconSize).clickable { onSearch() })
        Spacer(Modifier.width(22.dp))
        Icon(Icons.Outlined.Tune, "Settings", tint = White, modifier = Modifier.size(NavIconSize).clickable { onSettings() })
    }
}

// ───────────────────────────── Feed ─────────────────────────────

private const val FEED_ORBIT = 0
private const val FEED_NEARBY = 1
private const val FEED_DISCOVER = 2
@Composable
private fun HomeScreen(state: OrbitState) {
    Box(Modifier.fillMaxSize().background(Ink)) {
        FeedPager(state, state.posts, Modifier.fillMaxSize())
        if (state.commentsFor == null) Box(Modifier.statusBarsPadding()) { FeedHeader(state, "For You") }
    }
}

/**
 * Posts are rounded, full-width cards you swipe up through. The card on screen plays; its actions
 * (Add to orbit, like, comment, save) sit in a horizontal row on the card itself.
 */
@Composable
private fun FeedPager(state: OrbitState, posts: List<FeedPost>, modifier: Modifier = Modifier, onPage: (Int) -> Unit = {}) {
    if (posts.isEmpty()) return
    val context = LocalContext.current
    val pagerState = rememberPagerState(posts.indexOfFirst { it.key == state.startKey }.coerceAtLeast(0)) { posts.size }
    LaunchedEffect(Unit) { state.startKey = null }
    val currentPage = pagerState.currentPage.coerceIn(0, posts.lastIndex)
    LaunchedEffect(currentPage) { onPage(currentPage) }
    val pool = rememberFeedPlayerPool()
    // The page the viewer paused. It only applies to that page, so every other page starts playing.
    var pausedPage by remember { mutableIntStateOf(-1) }
    val paused = pausedPage == currentPage
    var foreground by remember { mutableStateOf(true) }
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
        state.player = if (posts.getOrNull(currentPage)?.videoUrl != null) pool.playerFor(currentPage) else null
    }
    var menuFor by remember { mutableStateOf<FeedPost?>(null) }
    var heartOn by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(heartOn) { if (heartOn != null) { kotlinx.coroutines.delay(700); heartOn = null } }
    menuFor?.let { post ->
        PostMenu(context, post.videoUrl, onHide = { pausedPage = -1; state.posts = state.posts.filter { it.key != post.key } }) { menuFor = null }
    }
    VerticalPager(
        state = pagerState,
        modifier = modifier.fillMaxSize(),
        pageSpacing = 0.dp,
        userScrollEnabled = state.commentsFor == null,
        beyondViewportPageCount = 1
    ) { page ->
        val p = posts[page]
        val inWindow = kotlin.math.abs(page - currentPage) <= 1
        Box(
            // Full width, left edge to right edge, with all four corners rounded.
            Modifier.fillMaxSize()
                .background(Ink)
                .pointerInput(p.key, page == currentPage) {
                    detectTapGestures(
                        // Tap = play/pause, double-tap = like (never unlike), hold = options.
                        onTap = {
                            if (page == currentPage && p.videoUrl != null) pausedPage = if (pausedPage == page) -1 else page
                        },
                        onDoubleTap = {
                            if (p.key !in state.likedPosts) state.likedPosts.add(p.key)
                            heartOn = p.key
                        },
                        onLongPress = { menuFor = p }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            if (p.videoUrl != null) {
                VideoPlayer(
                    player = if (inWindow) pool.playerFor(page) else null,
                    modifier = Modifier.fillMaxSize()
                )
                if (paused && page == currentPage) {
                    Box(
                        Modifier.size(76.dp).clip(CircleShape).background(Color.Black.copy(alpha = .45f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.PlayArrow, "Paused", tint = White, modifier = Modifier.size(44.dp))
                    }
                }
            } else {
                OrbitArtwork(Modifier.fillMaxSize())
            }
            if (state.commentsFor == null) {
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(160.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .75f))))
            )
            Column(Modifier.align(Alignment.BottomStart).padding(start = 16.dp, end = 84.dp, bottom = 24.dp)) {
                Text(p.handle, color = White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                if (p.description.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    var expanded by remember(p.key) { mutableStateOf(false) }
                    var long by remember(p.key) { mutableStateOf(false) }
                    Text(
                        p.description, color = White.copy(alpha = .9f), fontSize = 15.sp, lineHeight = 19.sp,
                        maxLines = if (expanded) 10 else 2, overflow = TextOverflow.Ellipsis,
                        onTextLayout = { if (!expanded) long = it.hasVisualOverflow }
                    )
                    if (long) Text(
                        if (expanded) "less" else "more", color = White, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable { expanded = !expanded }.padding(vertical = 2.dp)
                    )
                }
                Spacer(Modifier.height(4.dp))
            }
            ActionRail(state, p, Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 24.dp))
            if (p.videoUrl != null && page == currentPage) {
                SeekBar(pool.playerFor(page), Modifier.align(Alignment.BottomCenter).padding(horizontal = 22.dp))
                BufferingSpinner(pool.playerFor(page))
            }
            if (heartOn == p.key) Icon(Ph.HeartFill, null, tint = White, modifier = Modifier.size(96.dp))
            }
        }
    }
}

/** Right-hand rail, thumb height: creator, like, comment, save, share. */
@Composable
private fun ActionRail(state: OrbitState, post: FeedPost, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val liked = post.key in state.likedPosts
    val saved = post.key in state.savedPosts
    val friend = post.handle in state.orbit
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier.padding(bottom = 6.dp).clickable {
                if (friend) state.ringPickFor = post.handle else state.orbit[post.handle] = RING_OUTER
            },
            contentAlignment = Alignment.BottomCenter
        ) {
            Box(Modifier.padding(bottom = 8.dp)) { Avatar(post.handle, 48) }
            Box(Modifier.size(20.dp).clip(CircleShape).background(Accent), contentAlignment = Alignment.Center) {
                Text(if (friend) "✓" else "+", color = OnAccent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
        DockAction(if (liked) Ph.HeartFill else Ph.HeartBold, post.likes, if (liked) Accent else White) {
            if (liked) state.likedPosts.remove(post.key) else state.likedPosts.add(post.key)
        }
        val added = state.comments[post.key]?.size ?: 0
        val count = post.comments.toIntOrNull()?.let { (it + added).toString() } ?: post.comments
        DockAction(Ph.ChatCircleBold, count, White) { state.commentsFor = post }
        DockAction(if (saved) Ph.BookmarkSimpleFill else Ph.BookmarkSimpleBold, "Save", if (saved) Accent else White) {
            if (saved) state.savedPosts.remove(post.key) else state.savedPosts.add(post.key)
        }
        DockAction(Ph.PaperPlaneTiltBold, "Share", White) {
            val text = listOfNotNull(post.description.takeIf { it.isNotBlank() }, post.videoUrl, "On Orbit, by ${post.handle}").joinToString("\n")
            val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(android.content.Intent.EXTRA_TEXT, text)
            }
            context.startActivity(android.content.Intent.createChooser(send, "Share"))
        }
    }
}

@Composable
private fun DockAction(icon: ImageVector, label: String, tint: Color, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { onClick() }) {
        Icon(icon, label.ifBlank { if (icon == Ph.PaperPlaneTiltBold) "Share" else "Save" }, tint = tint, modifier = Modifier.size(24.dp))
        if (label.isNotBlank()) {
            Spacer(Modifier.width(5.dp))
            Text(label, color = White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** "Add to orbit" until the creator is in a ring; then it shows which ring and reopens the picker. */
@Composable
private fun OrbitChip(ring: Int?, onClick: () -> Unit) {
    val inOrbit = ring != null
    Row(
        Modifier.clip(RoundedCornerShape(20.dp))
            .border(1.dp, Accent.copy(alpha = .8f), RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            if (inOrbit) Ph.PlanetFill else Ph.PlanetBold,
            null,
            tint = Accent,
            modifier = Modifier.size(14.dp)
        )
        Spacer(Modifier.width(5.dp))
        Text(
            when (ring) {
                RING_INNER -> "Close"
                RING_OUTER -> "In orbit"
                else -> "Add to orbit"
            },
            color = Accent,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

/** Backdrop for posts without a video. */
@Composable
private fun OrbitArtwork(modifier: Modifier = Modifier) {
    Box(modifier.background(Brush.verticalGradient(listOf(Color(0xFF23242B), Ink))))
}

// ───────────────────────────── Friends ─────────────────────────────

/** Stories-style row of people over a full-screen feed; the row slides away once you start swiping. */
@Composable
private fun FriendsScreen(state: OrbitState) {
    val videos = state.posts.filter { it.videoUrl != null }
    val mine = videos.filter { it.handle in state.orbit }.sortedBy { state.orbit[it.handle] }
    // With no friend videos yet, show everyone's so the screen is never empty.
    val shown = mine.ifEmpty { videos }.ifEmpty { state.posts }
    val people = (state.orbit.keys.sorted() + videos.map { it.handle }).distinct()
    var page by remember { mutableIntStateOf(0) }
    var jump by remember { mutableIntStateOf(0) }
    Box(Modifier.fillMaxSize().background(Ink)) {
        key(jump, mine.isEmpty()) { FeedPager(state, shown, Modifier.fillMaxSize()) { page = it } }
        if (state.commentsFor == null) Column(
            Modifier.fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .8f), Color.Transparent)))
                .statusBarsPadding()
        ) {
            FeedHeader(state, "Friends")
            AnimatedVisibility(page == 0) {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    items(people, key = { it }) { handle ->
                        val friend = handle in state.orbit
                        Column(
                            Modifier.width(72.dp).pointerInput(handle, friend) {
                                detectTapGestures(
                                    onTap = {
                                        val post = videos.firstOrNull { it.handle == handle }
                                        if (friend && post != null) { state.startKey = post.key; page = 0; jump++ }
                                        else if (friend) state.ringPickFor = handle
                                        else state.orbit[handle] = RING_OUTER
                                    },
                                    onLongPress = { state.ringPickFor = handle }
                                )
                            },
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Avatar(handle, 64)
                            Text(if (friend) handle else "+ Add", color = if (friend) White else Accent, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FeedHeader(state: OrbitState, title: String) {
    Box(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 18.dp)) {
        Text(title, color = White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Center))
        Icon(Ph.MagnifyingGlassBold, "Search", tint = White,
            modifier = Modifier.align(Alignment.CenterEnd).size(NavIconSize).clickable { state.searchOpen = true })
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
        OutlinedTextField(
            value = state.searchText, onValueChange = { state.searchText = it },
            modifier = Modifier.fillMaxWidth(), singleLine = true, shape = FieldShape,
            placeholder = { Text("Search isn't live yet", color = Muted) }
        )
        Text("Search is on the way. For now, add people from Discover to build your orbit.", color = Muted, fontSize = 14.sp, modifier = Modifier.padding(top = 18.dp))
    }
}

@Composable
private fun InboxScreen() {
    Column(Modifier.fillMaxSize()) {
        TopBar("Inbox", {}, {})
        Spacer(Modifier.height(24.dp))
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
                Icon(Icons.Outlined.Inbox, null, tint = Accent, modifier = Modifier.size(42.dp))
                Spacer(Modifier.height(14.dp))
                Text("Nothing here yet.", color = White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Messages aren't live yet. When they are, replies from your orbit land here.",
                    color = Muted, fontSize = 14.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun ProfileScreen(state: OrbitState) {
    val context = LocalContext.current
    val handle = remember { deviceHandle(context) }
    val inner = state.orbit.values.count { it == RING_INNER }
    Column(Modifier.fillMaxSize()) {
        TopBar("You", { state.searchOpen = true }, { state.settingsOpen = true })
        Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Avatar(handle, 82)
            Spacer(Modifier.height(14.dp))
            Text(handle, color = White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("Original videos only.", color = Muted, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(24.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                ProfileStat(inner.toString(), "Close")
                ProfileStat((state.orbit.size - inner).toString(), "In orbit")
                ProfileStat(state.savedPosts.size.toString(), "Saved")
            }
            Spacer(Modifier.height(26.dp))
            Button(onClick = { state.createOpen = true }, colors = accentButtonColors(), shape = ButtonShape) { Text("Create a video") }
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
private fun SettingsScreen(state: OrbitState) {
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ScreenTitle("Settings")
            Spacer(Modifier.weight(1f))
            TitleAction("Done") { state.settingsOpen = false }
        }
        Spacer(Modifier.height(24.dp))
        Text("Settings aren't live yet. Accounts, privacy controls and notifications are coming.", color = Muted, fontSize = 14.sp)
    }
}

/** A plain circle with the first letter of the handle; real photos arrive with accounts. */
@Composable
private fun Avatar(handle: String, size: Int) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(Color(0xFF2B2B2D)).border(1.5.dp, Accent.copy(alpha = .6f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(handle.firstOrNull()?.uppercase() ?: "?", color = White, fontSize = (size * .4f).sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun BottomBar(state: OrbitState, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            NavItem(Ph.HouseFill, Ph.HouseBold, "Home", state.tab == 0, Modifier.weight(1f)) { state.tab = 0 }
            NavItem(Icons.Filled.Group, Icons.Outlined.Group, "Friends", state.tab == 1, Modifier.weight(1f)) { state.tab = 1 }
            CreateNavItem(Modifier.weight(1f)) { state.createOpen = true }
            NavItem(Ph.EnvelopeSimpleFill, Ph.EnvelopeSimpleBold, "Inbox", state.tab == 2, Modifier.weight(1f), badge = state.unread) {
                state.tab = 2
                state.unread = 0
            }
            NavItem(Ph.UserFill, Ph.UserBold, "You", state.tab == 3, Modifier.weight(1f)) { state.tab = 3 }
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
                        .background(Accent),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        if (badge > 9) "9+" else "$badge",
                        color = OnAccent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(label, color = tint, fontSize = 12.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
    }
}

/**
 * The one solid thing in the nav: a white disc with a black plus, inside a thin ring with a gap,
 * lit by a soft glow. It is the same shape as the camera's shutter, so tapping it feels like stepping into it.
 */
@Composable
private fun CreateNavItem(modifier: Modifier = Modifier, onClick: () -> Unit) {
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .88f else 1f, label = "createPress")
    Column(
        modifier.clickable(interactionSource = interaction, indication = null, onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Laid out at icon size so the label lines up with the other tabs; the ring and glow overflow it.
        Box(
            Modifier.size(NavIconSize).graphicsLayer { scaleX = scale; scaleY = scale },
            contentAlignment = Alignment.Center
        ) {
            Canvas(Modifier.requiredSize(64.dp)) {
                drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = .26f), Color.Transparent)))
            }
            Box(Modifier.requiredSize(36.dp).border(1.5.dp, Color.White.copy(alpha = .9f), CircleShape))
            Box(
                Modifier.requiredSize(27.dp).clip(CircleShape).background(Color.White),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Add, null, tint = Color.Black, modifier = Modifier.size(20.dp))
            }
        }
        Spacer(Modifier.height(2.dp))
        Text("Create", color = White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}
