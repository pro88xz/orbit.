package com.orbit.social

import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.graphics.vector.group
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.SolidColor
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
    FeedPost("first.light", "", "", "Use Add to orbit under any post to pull someone into your inner circle or outer ring.", "0", "0"),
    FeedPost("loop.notes", "", "", "Your Orbit shows people you chose, closest first. Discover shows everyone.", "0", "0")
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
    var showLaunch by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(1100)
        showLaunch = false
    }
    var onboarded by remember { mutableStateOf(prefs.getBoolean("onboarded", false)) }
    val barVisible = !state.searchOpen && !state.settingsOpen && !state.createOpen
    val immersive = barVisible && state.tab == 0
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
                            1 -> OrbitsScreen(state)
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
                    title = { Text("Put $handle in your orbit", color = White) },
                    text = {
                        Text(
                            "Inner circle is for the people you want to see first. Outer ring is for everyone else you like having around. Both show up in Your Orbit, inner circle on top.",
                            color = Muted
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = { state.orbit[handle] = RING_INNER; state.ringPickFor = null }) {
                            Text("Inner circle", color = Accent, fontWeight = FontWeight.Bold)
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
                                Text("Outer ring", color = White)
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
private val feedFilters = listOf("Your Orbit", "Nearby", "Discover")

@Composable
private fun HomeScreen(state: OrbitState) {
    // Your Orbit = only people you added, inner circle first. Discover = everyone.
    val shown = when (state.feed) {
        FEED_ORBIT -> state.posts.filter { it.handle in state.orbit }.sortedBy { state.orbit[it.handle] ?: RING_OUTER }
        FEED_NEARBY -> emptyList()
        else -> state.posts
    }
    Box(Modifier.fillMaxSize().background(Ink)) {
        if (state.feed == FEED_NEARBY) {
            NearbyNotLive(Modifier.fillMaxSize().statusBarsPadding().padding(top = 56.dp))
        } else if (shown.isEmpty()) {
            EmptyOrbitFeed(state, Modifier.fillMaxSize().statusBarsPadding().padding(top = 56.dp))
        } else {
            // Re-key on the tab so switching feeds starts again at the first card.
            key(state.feed) { FeedPager(state, shown, Modifier.fillMaxSize()) }
            // Soft shade so the header stays readable over bright video.
            if (state.commentsFor == null) Box(
                Modifier.fillMaxWidth().height(180.dp)
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .8f), Color.Black.copy(alpha = .55f), Color.Transparent)))
            )
        }
        if (state.commentsFor == null) HomeHeader(state, Modifier.align(Alignment.TopCenter).statusBarsPadding())
    }
}

/**
 * Posts are rounded, full-width cards you swipe up through. The card on screen plays; its actions
 * (Add to orbit, like, comment, save) sit in a horizontal row on the card itself.
 */
@Composable
private fun FeedPager(state: OrbitState, posts: List<FeedPost>, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val pagerState = rememberPagerState { posts.size }
    val currentPage = pagerState.currentPage.coerceIn(0, posts.lastIndex)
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
        modifier = modifier.fillMaxSize().padding(bottom = 4.dp),
        pageSpacing = 0.dp,
        userScrollEnabled = state.commentsFor == null,
        beyondViewportPageCount = 1
    ) { page ->
        val p = posts[page]
        val inWindow = kotlin.math.abs(page - currentPage) <= 1
        Box(
            // Full width, left edge to right edge, with all four corners rounded.
            Modifier.fillMaxSize()
                .clip(RoundedCornerShape(28.dp))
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
            Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 18.dp, vertical = 14.dp)) {
                // Creator row: the name (tap to add to your orbit or change ring). Avatar and Share sit in the stack on the right.
                Row(
                    Modifier.padding(end = 56.dp).clickable { state.ringPickFor = p.handle },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        p.handle, color = White, fontSize = 17.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (p.verified) {
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.Filled.Verified, "Verified", tint = White, modifier = Modifier.size(17.dp))
                    }
                }
                if (p.description.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    var expanded by remember(p.key) { mutableStateOf(false) }
                    var long by remember(p.key) { mutableStateOf(false) }
                    Text(
                        p.description, color = White.copy(alpha = .9f), fontSize = 15.sp, lineHeight = 19.sp,
                        maxLines = if (expanded) 10 else 2, overflow = TextOverflow.Ellipsis,
                        onTextLayout = { if (!expanded) long = it.hasVisualOverflow },
                        modifier = Modifier.padding(end = 56.dp)
                    )
                    if (long) Text(
                        if (expanded) "less" else "more", color = White, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable { expanded = !expanded }.padding(vertical = 2.dp)
                    )
                }
                Spacer(Modifier.height(4.dp))
                // Posts carry no music data yet, so every clip is credited to its creator.
                Text("♪ Original sound · ${p.handle}", color = White.copy(alpha = .8f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(10.dp))
                ActionRow(state, p)
            }
            if (p.videoUrl != null && page == currentPage) {
                SeekBar(pool.playerFor(page), Modifier.align(Alignment.BottomCenter).padding(horizontal = 22.dp))
                BufferingSpinner(pool.playerFor(page))
            }
            if (heartOn == p.key) Icon(Ph.HeartFill, null, tint = White, modifier = Modifier.size(96.dp))
            // Right-hand stack: the creator's avatar on top, Share to your people underneath.
            Column(
                Modifier.align(Alignment.BottomEnd).padding(end = 9.dp, bottom = 66.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    Modifier.size(42.dp).clip(CircleShape)
                        .background(Color.Black.copy(alpha = .45f))
                        .border(1.5.dp, Accent.copy(alpha = .8f), CircleShape)
                        .clickable { state.ringPickFor = p.handle },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        p.handle.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?",
                        color = White, fontSize = 17.sp, fontWeight = FontWeight.Bold
                    )
                }
                Spacer(Modifier.height(16.dp))
                Icon(
                    Ph.PaperPlaneTiltBold, "Share", tint = White,
                    modifier = Modifier.size(28.dp).clickable {
                        val text = listOfNotNull(
                            p.description.takeIf { it.isNotBlank() }, p.videoUrl, "On Orbit, by ${p.handle}"
                        ).joinToString("\n")
                        val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(android.content.Intent.EXTRA_TEXT, text)
                        }
                        context.startActivity(
                            android.content.Intent.createChooser(send, "Share")
                                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                )
            }
            }
        }
    }
}

/** Everything you can do to a post, in one row on the card itself. */
@Composable
private fun ActionRow(state: OrbitState, post: FeedPost) {
    val context = LocalContext.current
    val liked = post.key in state.likedPosts
    val saved = post.key in state.savedPosts
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OrbitChip(state.orbit[post.handle]) { state.ringPickFor = post.handle }
        Spacer(Modifier.weight(1f))
        DockAction(
            icon = if (liked) Ph.HeartFill else Ph.HeartBold,
            label = post.likes,
            tint = if (liked) Accent else White
        ) { if (liked) state.likedPosts.remove(post.key) else state.likedPosts.add(post.key) }
        Spacer(Modifier.width(18.dp))
        val added = state.comments[post.key]?.size ?: 0
        val count = post.comments.toIntOrNull()?.let { (it + added).toString() } ?: post.comments
        DockAction(Ph.ChatCircleBold, count, White) { state.commentsFor = post }
        Spacer(Modifier.width(18.dp))
        DockAction(
            icon = if (saved) Ph.BookmarkSimpleFill else Ph.BookmarkSimpleBold,
            label = "",
            tint = if (saved) Accent else White
        ) {
            if (saved) state.savedPosts.remove(post.key) else state.savedPosts.add(post.key)
            Toast.makeText(context, if (saved) "Removed from saved" else "Saved", Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
private fun DockAction(icon: ImageVector, label: String, tint: Color, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { onClick() }) {
        Icon(icon, label.ifBlank { null }, tint = tint, modifier = Modifier.size(24.dp))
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
            .then(
                if (inOrbit) Modifier.background(Accent)
                else Modifier.border(1.5.dp, Accent, RoundedCornerShape(20.dp))
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            if (inOrbit) Ph.PlanetFill else Ph.PlanetBold,
            null,
            tint = if (inOrbit) OnAccent else Accent,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            when (ring) {
                RING_INNER -> "Inner circle"
                RING_OUTER -> "Outer ring"
                else -> "Add to orbit"
            },
            color = if (inOrbit) OnAccent else Accent,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

/** Nearby needs location on posts and an opt-in flow, neither of which exists yet, so it says so. */
@Composable
private fun NearbyNotLive(modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Ph.PlanetBold, null, tint = Accent, modifier = Modifier.size(42.dp))
        Spacer(Modifier.height(14.dp))
        Text("Nearby isn't live yet", color = White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(
            "Videos from people around you will show up here once location is added. It will always be opt-in.",
            color = Muted, fontSize = 14.sp, textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp)
        )
    }
}

@Composable
private fun EmptyOrbitFeed(state: OrbitState, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        OrbitDiagram(emptyList(), emptyList(), {}, Modifier.size(230.dp))
        Spacer(Modifier.height(26.dp))
        Text("Your orbit is empty", color = White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(
            "Add people from Discover and their posts will gather here, inner circle first.",
            color = Muted, fontSize = 14.sp, textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp)
        )
        Spacer(Modifier.height(22.dp))
        Button(onClick = { state.feed = FEED_DISCOVER }, colors = accentButtonColors(), shape = ButtonShape) { Text("Go to Discover") }
    }
}

@Composable
private fun HomeHeader(state: OrbitState, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().height(56.dp).padding(horizontal = 22.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Inner row so the wordmark and tabs share a baseline while staying centred in the header.
        Row(Modifier.weight(1f)) {
            Text(
                "orbit",
                modifier = Modifier.alignByBaseline(),
                color = White,
                fontSize = 24.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = (-1.4).sp,
                style = androidx.compose.ui.text.TextStyle(
                    shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = .55f), Offset(0f, 2f), 6f)
                )
            )
            Spacer(Modifier.width(22.dp))
            Row(
                Modifier.weight(1f).alignByBaseline().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                feedFilters.forEachIndexed { i, label -> FeedTab(label, state.feed == i) { state.feed = i } }
            }
        }
        Icon(
            Ph.MagnifyingGlassBold, "Search", tint = White,
            modifier = Modifier.size(NavIconSize).clickable { state.searchOpen = true }
        )
    }
}

@Composable
private fun FeedTab(label: String, selected: Boolean, onClick: () -> Unit) {
    val t by animateFloatAsState(if (selected) 1f else 0f, label = "feedTab")
    Text(
        label,
        color = lerp(White.copy(alpha = .62f), Accent, t),
        fontSize = 15.sp,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        maxLines = 1,
        softWrap = false,
        style = androidx.compose.ui.text.TextStyle(
            shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = .55f), Offset(0f, 2f), 6f)
        ),
        modifier = Modifier.clickable { onClick() }.padding(vertical = 12.dp)
    )
}

/** Placeholder art for posts without a video: the app's own rings, not stock scenery. */
@Composable
private fun OrbitArtwork(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val c = center
        val base = size.minDimension
        for (i in 1..4) {
            drawCircle(
                if (i == 2) Accent.copy(alpha = .5f) else Color.White.copy(alpha = .08f),
                base * (0.12f * i + 0.02f), c, style = Stroke(1.5.dp.toPx())
            )
        }
        drawCircle(Accent, 10.dp.toPx(), c)
        drawCircle(Color.White.copy(alpha = .85f), 6.dp.toPx(), Offset(c.x + base * .26f, c.y - base * .09f))
    }
}

// ───────────────────────────── Orbits ─────────────────────────────

/** Most people drawn on each ring. The rest collapse into one "+N" dot so the diagram stays readable. */
private const val INNER_SHOWN = 8
private const val OUTER_SHOWN = 14

/**
 * You in the middle, your inner circle on the near ring, your outer ring around it. Every dot is a
 * real person (tap one to change their ring), and each ring is named and counted.
 */
@Composable
private fun OrbitDiagram(
    inner: List<String>, outer: List<String>,
    onPick: (String) -> Unit, modifier: Modifier = Modifier
) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val side = minOf(maxWidth, maxHeight)
        val innerR = side * .27f
        val outerR = side * .47f
        Canvas(Modifier.size(side)) {
            drawCircle(Color(0xFF3A3B45), outerR.toPx(), center, style = Stroke(1.5.dp.toPx()))
            drawCircle(Accent.copy(alpha = .7f), innerR.toPx(), center, style = Stroke(1.5.dp.toPx()))
        }
        Box(Modifier.size(46.dp).clip(CircleShape).background(Accent), Alignment.Center) {
            Text("You", color = OrbitOnAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        RingTag("INNER · ${inner.size}", Accent, Modifier.offset(y = innerR))
        RingTag("OUTER · ${outer.size}", Muted, Modifier.offset(y = outerR))
        RingMembers(inner, INNER_SHOWN, innerR, 36, onPick)
        RingMembers(outer, OUTER_SHOWN, outerR, 32, onPick)
    }
}

/** Names a ring where it sits. The black fill hides the ring line behind the text. */
@Composable
private fun RingTag(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text, color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
        modifier = modifier.background(Color.Black).padding(horizontal = 8.dp, vertical = 2.dp)
    )
}

/** People spread evenly around a ring, leaving the bottom free for the ring's name. */
@Composable
private fun RingMembers(handles: List<String>, shown: Int, radius: Dp, dot: Int, onPick: (String) -> Unit) {
    if (handles.isEmpty()) return
    val overflow = handles.size > shown
    val slots = if (overflow) shown else handles.size
    for (i in 0 until slots) {
        val a = Math.toRadians(118.0 + 304.0 * (i + .5) / slots)
        val pos = Modifier.offset(radius * cos(a).toFloat(), radius * sin(a).toFloat())
        if (overflow && i == slots - 1) {
            Box(
                pos.size(dot.dp).clip(CircleShape).background(Color(0xFF2B2B2D)),
                Alignment.Center
            ) {
                Text("+${handles.size - (slots - 1)}", color = White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        } else {
            val handle = handles[i]
            Box(pos.clickable { onPick(handle) }) { Avatar(handle, dot) }
        }
    }
}

/** One ring in the list: what it is, how many are on it, what it does, then its people. */
private fun androidx.compose.foundation.lazy.LazyListScope.ringSection(
    key: String, title: String, effect: String, accent: Color, handles: List<String>, onChange: (String) -> Unit
) {
    item(key = "h-$key") {
        Column(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 4.dp)) {
            Text("$title · ${handles.size}", color = accent, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(effect, color = Muted, fontSize = 13.sp)
        }
    }
    if (handles.isEmpty()) {
        item(key = "e-$key") {
            Text("Nobody here yet.", color = Muted, fontSize = 14.sp, modifier = Modifier.padding(vertical = 10.dp))
        }
    }
    items(handles, key = { "m-$it" }) { handle ->
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(handle, 44)
            Spacer(Modifier.width(14.dp))
            Text(handle, color = White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text("Change", color = Muted, fontSize = 14.sp, modifier = Modifier.clickable { onChange(handle) }.padding(8.dp))
        }
    }
}

@Composable
private fun OrbitsScreen(state: OrbitState) {
    val inner = state.orbit.filterValues { it == RING_INNER }.keys.sorted()
    val outer = state.orbit.filterValues { it != RING_INNER }.keys.sorted()
    Column(Modifier.fillMaxSize()) {
        TopBar("Your orbit", { state.searchOpen = true }, { state.settingsOpen = true })
        Text(
            "Inner circle posts come first in your Orbit feed, then the outer ring.",
            color = Muted, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
        )
        OrbitDiagram(
            inner, outer, { state.ringPickFor = it },
            Modifier.fillMaxWidth().height(320.dp).padding(vertical = 8.dp)
        )
        if (inner.isEmpty() && outer.isEmpty()) {
            Text(
                "Nobody yet. Tap Add to orbit under a post on Discover to put someone in your inner circle or outer ring.",
                color = Muted, fontSize = 14.sp, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 8.dp)
            )
        } else {
            LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(horizontal = 20.dp)) {
                ringSection("inner", "Inner circle", "Their posts come first in your Orbit feed.", Accent, inner) { state.ringPickFor = it }
                ringSection("outer", "Outer ring", "Their posts follow after the inner circle.", Muted, outer) { state.ringPickFor = it }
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
                ProfileStat(inner.toString(), "Inner circle")
                ProfileStat((state.orbit.size - inner).toString(), "Outer ring")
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
            NavItem(Ph.PlanetFill, Ph.PlanetBold, "Orbit", state.tab == 1, Modifier.weight(1f)) { state.tab = 1 }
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
