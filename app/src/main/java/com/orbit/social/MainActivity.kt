package com.orbit.social

import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.graphics.vector.group
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.SolidColor
import android.os.Bundle
import androidx.compose.ui.platform.LocalContext
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.foundation.layout.requiredSize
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
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import kotlinx.coroutines.flow.collectLatest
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
        setContent {
            OrbitApp()
            Notice.Host()
        }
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

private const val LOAD_LOADING = 0
private const val LOAD_FAILED = 1
private const val LOAD_READY = 2

/** Open the feed on one specific video (used by the profile grid). */
internal fun OrbitState.openInFeed(post: FeedPost) {
    startKey = post.key
    feed = FEED_DISCOVER
    tab = 0
}

class OrbitState {
    /** Real posts only. Empty until the first load finishes; see [loadState]. */
    var posts by mutableStateOf<List<FeedPost>>(emptyList())
    var loadState by mutableIntStateOf(LOAD_LOADING)
    var reloadTick by mutableIntStateOf(0)
    fun reload() { reloadTick++ }
    var tab by mutableIntStateOf(0)
    var unread by mutableIntStateOf(0)
    /** 0 = Your Orbit (only people you added), 1 = Nearby (not live yet), 2 = Discover (everyone). */
    var feed by mutableIntStateOf(2)
    /** Likes and saves are per post (keyed by [FeedPost.key]), never shared between posts. */
    val likedPosts = mutableStateListOf<String>()
    val savedPosts = mutableStateListOf<String>()
    /** The viewer's orbit: creator handle -> [RING_INNER] or [RING_OUTER]. */
    val orbit = mutableStateMapOf<String, Int>()
    /** + adds someone to your orbit, the tick takes them out again. No dialog. Returns true if now in orbit. */
    fun toggleOrbit(handle: String): Boolean =
        if (handle in orbit) { orbit.remove(handle); false } else { orbit[handle] = RING_OUTER; true }
    /** Post the feed should open on, set when you tap a video on the Orbit tab. */
    var startKey: String? = null
    /** Light / Dark / System, chosen in Settings and kept on this phone. */
    var themeMode by mutableStateOf(ThemeMode.System)
    var searchOpen by mutableStateOf(false)
    var authOpen by mutableStateOf(false)
    /** The full-screen profile editor hides the bottom bar. */
    var editingProfile by mutableStateOf(false)
    /** True while the profile cover sits under the status bar, so its icons stay light. */
    var coverUnderStatus by mutableStateOf(true)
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
    LaunchedEffect(state.reloadTick) {
        state.loadState = LOAD_LOADING
        try {
            state.posts = SupabaseApi.fetchPosts()
            state.loadState = LOAD_READY
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            state.loadState = LOAD_FAILED
        }
    }
    val context = LocalContext.current
    remember { state.themeMode = ThemeMode.load(context) }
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
    remember {
        state.likedPosts.addAll(prefs.getStringSet("liked", emptySet()).orEmpty())
        state.savedPosts.addAll(prefs.getStringSet("saved", emptySet()).orEmpty())
    }
    LaunchedEffect(Unit) {
        snapshotFlow { state.likedPosts.toSet() }.collect { prefs.edit().putStringSet("liked", it).apply() }
    }
    LaunchedEffect(Unit) {
        snapshotFlow { state.savedPosts.toSet() }.collect { prefs.edit().putStringSet("saved", it).apply() }
    }
    // Follows and likes also live on the server, so other people's counts move. This phone is the source of
    // truth for what you did: whenever it changes (and once at start-up) the difference is pushed. If the
    // phone is offline nothing is lost, because the next change or launch pushes it again.
    val myHandle = remember { deviceHandle(context) }
    LaunchedEffect(Unit) {
        var serverFollowing: Set<String>? = null
        var serverLikes: Set<String>? = null
        snapshotFlow { state.orbit.keys.toSet() to state.likedPosts.filter { it.startsWith("http") }.toSet() }
            .collectLatest { (following, likes) ->
                kotlinx.coroutines.delay(600)
                var f = serverFollowing ?: SupabaseApi.remoteFollowing(myHandle) ?: return@collectLatest
                for (h in following - f) if (SupabaseApi.setFollow(myHandle, h, true)) { f = f + h; serverFollowing = f }
                for (h in f - following) if (SupabaseApi.setFollow(myHandle, h, false)) { f = f - h; serverFollowing = f }
                serverFollowing = f
                var l = serverLikes ?: SupabaseApi.remoteLikes(myHandle) ?: return@collectLatest
                for (u in likes - l) if (SupabaseApi.setLike(u, myHandle, true)) { l = l + u; serverLikes = l }
                for (u in l - likes) if (SupabaseApi.setLike(u, myHandle, false)) { l = l - u; serverLikes = l }
                serverLikes = l
            }
    }
    var showLaunch by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(1100)
        showLaunch = false
    }
    var onboarded by remember { mutableStateOf(prefs.getBoolean("onboarded", false)) }
    val barVisible = !state.searchOpen && !state.settingsOpen && !state.createOpen && !state.editingProfile
    val immersive = barVisible && (state.tab == 0 || state.tab == 1)
    // The feed and the create studio are always black. Every other screen follows the chosen theme.
    val themedDark = resolveDark(state.themeMode)
    val alwaysDark = immersive || state.createOpen
    val screenDark = themedDark || alwaysDark
    val statusDark = screenDark || showLaunch || !onboarded || state.authOpen
    val navDark = if (state.commentsFor != null) themedDark else statusDark
    // The You tab runs its cover to the very top of the screen.
    val onProfile = barVisible && state.tab >= 3
    val topDark = statusDark || (onProfile && state.coverUnderStatus)
    val activity = context as ComponentActivity
    DisposableEffect(topDark, navDark) {
        activity.enableEdgeToEdge(
            statusBarStyle = if (topDark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = if (navDark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        )
        onDispose {}
    }
    OrbitTheme(screenDark) {
    MaterialTheme(colorScheme = orbitColorScheme(OrbitTheme.colors)) {
        Surface(Modifier.fillMaxSize(), color = OrbitTheme.colors.bg) {
            if (showLaunch) {
                LaunchScreen()
                return@Surface
            }
            if (state.authOpen) {
                androidx.activity.compose.BackHandler { state.authOpen = false }
                AuthScreen { signedIn -> state.authOpen = false; if (signedIn) activity.recreate() }
                return@Surface
            }
            if (onboarded && needsUsername(activity)) {
                UsernameScreen { activity.recreate() }
                return@Surface
            }
            if (!onboarded) {
                AuthScreen(state.posts.firstOrNull { it.videoUrl != null }?.videoUrl) { signedIn ->
                    prefs.edit().putBoolean("onboarded", true).apply()
                    onboarded = true
                    if (signedIn) activity.recreate()
                }
                return@Surface
            }
            Column(
                Modifier.fillMaxSize().then(if (immersive || state.createOpen || onProfile) Modifier else Modifier.statusBarsPadding())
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
                            2 -> InboxScreen(state, myHandle)
                            else -> ProfileScreen(state)
                        }
                    }
                }
                val commenting = state.commentsFor
                if (commenting != null) {
                    OrbitTheme(themedDark) { CommentsSheet(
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
                    ) }
                } else if (barVisible) BottomBar(state)
            }
        }
    }
    }
}

// Design tokens: shape and type used across every screen.
private val ButtonShape = RoundedCornerShape(12.dp)
private val FieldShape = RoundedCornerShape(12.dp)
private val NavIconSize = 26.dp

@Composable
private fun accentButtonColors() = ButtonDefaults.buttonColors(containerColor = OrbitTheme.colors.accent, contentColor = OrbitTheme.colors.onAccent)

@Composable
private fun orbitFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = OrbitTheme.colors.ink, unfocusedTextColor = OrbitTheme.colors.ink,
    focusedBorderColor = OrbitTheme.colors.ink, unfocusedBorderColor = OrbitTheme.colors.line,
    cursorColor = OrbitTheme.colors.ink
)

/** Shared screen title: 28sp Bold. */
@Composable
private fun ScreenTitle(text: String) {
    Text(text, color = OrbitTheme.colors.ink, fontSize = 28.sp, fontWeight = FontWeight.Bold)
}

/** Shared top-right text action (Close / Done / Cancel). */
@Composable
private fun TitleAction(text: String, onClick: () -> Unit) {
    Text(text, color = OrbitTheme.colors.accent, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(onClick = onClick))
}

@Composable
private fun TopBar(title: String, onSearch: () -> Unit, onSettings: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ScreenTitle(title)
        Spacer(Modifier.weight(1f))
        Icon(Ph.MagnifyingGlassBold, "Search", tint = OrbitTheme.colors.ink, modifier = Modifier.size(NavIconSize).clickable { onSearch() })
        Spacer(Modifier.width(22.dp))
        Icon(Icons.Outlined.Tune, "Settings", tint = OrbitTheme.colors.ink, modifier = Modifier.size(NavIconSize).clickable { onSettings() })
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
        } else if (state.posts.isEmpty()) {
            FeedStatus(state, Modifier.fillMaxSize().statusBarsPadding().padding(top = 56.dp))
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

/** Videos from the people you added, closest first, under a simple title. */
@Composable
private fun FriendsScreen(state: OrbitState) {
    val videos = state.posts.filter { it.videoUrl != null }
    val mine = videos.filter { it.handle in state.orbit }.sortedBy { state.orbit[it.handle] }
    // With no friend videos yet, show everyone's so the screen is never empty.
    val shown = mine.ifEmpty { videos }.ifEmpty { state.posts }
    Box(Modifier.fillMaxSize().background(Ink)) {
        if (state.posts.isEmpty()) FeedStatus(state, Modifier.fillMaxSize().statusBarsPadding().padding(top = 56.dp))
        else key(mine.isEmpty()) { FeedPager(state, shown, Modifier.fillMaxSize()) }
        if (state.commentsFor == null) Box(
            Modifier.fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .8f), Color.Transparent)))
                .statusBarsPadding().height(56.dp).padding(horizontal = 22.dp)
        ) {
            Text("Friends", color = White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Center))
            Icon(
                Ph.MagnifyingGlassBold, "Search", tint = White,
                modifier = Modifier.align(Alignment.CenterEnd).size(NavIconSize).clickable { state.searchOpen = true }
            )
        }
    }
}

/**
 * Posts are rounded, full-width cards you swipe up through. The card on screen plays; its actions
 * (Add to orbit, like, comment, save) sit in a horizontal row on the card itself.
 */
@Composable
private fun FeedPager(state: OrbitState, posts: List<FeedPost>, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val pagerState = rememberPagerState(posts.indexOfFirst { it.key == state.startKey }.coerceAtLeast(0)) { posts.size }
    LaunchedEffect(Unit) { state.startKey = null }
    val currentPage = pagerState.currentPage.coerceIn(0, posts.lastIndex)
    val pool = rememberFeedPlayerPool()
    // The page the viewer paused. It only applies to that page, so every other page starts playing.
    var pausedPage by remember { mutableIntStateOf(-1) }
    val paused = pausedPage == currentPage
    var foreground by remember { mutableStateOf(true) }
    DisposableEffect(Unit) {
        pool.onError = { code -> Notice.show("Video error: $code") }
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
                Box(Modifier.fillMaxSize().background(Ink))
            }
            if (state.commentsFor == null) {
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(160.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .75f))))
            )
            Column(Modifier.align(Alignment.BottomStart).padding(start = 18.dp, end = 72.dp, top = 14.dp, bottom = 24.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            p.handle, color = White, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)
                        )
                        if (p.verified) {
                            Spacer(Modifier.width(6.dp))
                            Icon(Icons.Filled.Verified, "Verified", tint = White, modifier = Modifier.size(17.dp))
                        }
                    }
                }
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
            }
            ActionRow(state, p, Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = 24.dp))
            if (p.videoUrl != null && page == currentPage) {
                SeekBar(pool.playerFor(page), Modifier.align(Alignment.BottomCenter).padding(horizontal = 22.dp))
                BufferingSpinner(pool.playerFor(page))
            }
            if (heartOn == p.key) Icon(Ph.HeartFill, null, tint = White, modifier = Modifier.size(96.dp))
            }
        }
    }
}

/** Everything you can do to a post, in a column down the right edge. */
@Composable
private fun ActionRow(state: OrbitState, post: FeedPost, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val liked = post.key in state.likedPosts
    val saved = post.key in state.savedPosts
    Column(
        modifier,
        verticalArrangement = Arrangement.spacedBy(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        val inOrbit = post.handle in state.orbit
        // The badge hangs off the bottom of the avatar: + to add, a tick once they're in your orbit.
        Box(
            Modifier.size(width = 46.dp, height = 55.dp).clickable(
                onClickLabel = if (inOrbit) "Remove ${post.handle} from your orbit" else "Add ${post.handle} to your orbit"
            ) {
                val added = state.toggleOrbit(post.handle)
                Notice.show(if (added) "Added to your orbit" else "Removed from your orbit")
            }
        ) {
            Box(
                Modifier.size(46.dp).clip(CircleShape).background(Color.Black.copy(alpha = .45f))
                    .border(1.5.dp, Accent.copy(alpha = .8f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    post.handle.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?",
                    color = White, fontSize = 17.sp, fontWeight = FontWeight.Bold
                )
                AvatarPhoto(post.handle, Modifier.fillMaxSize().clip(CircleShape))
            }
            Box(
                Modifier.align(Alignment.BottomCenter).size(20.dp).clip(CircleShape).background(Accent),
                contentAlignment = Alignment.Center
            ) {
                Icon(if (inOrbit) Ph.CheckBold else Ph.PlusBold, null, tint = OnAccent, modifier = Modifier.size(12.dp))
            }
        }
        DockAction(
            icon = Ph.HeartBold,
            label = post.likes,
            tint = White,
            active = liked,
            fillIcon = Ph.HeartFill
        ) { if (liked) state.likedPosts.remove(post.key) else state.likedPosts.add(post.key) }
        val added = state.comments[post.key]?.size ?: 0
        val count = post.comments.toIntOrNull()?.let { (it + added).toString() } ?: post.comments
        DockAction(Ph.ChatCircleBold, count, White) { state.commentsFor = post }
        DockAction(Ph.PaperPlaneTiltBold, "", White) {
            val text = listOfNotNull(
                post.description.takeIf { it.isNotBlank() }, post.videoUrl, "On Orbit, by ${post.handle}"
            ).joinToString("\n")
            val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(android.content.Intent.EXTRA_TEXT, text)
            }
            context.startActivity(
                android.content.Intent.createChooser(send, "Share").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        DockAction(
            icon = Ph.BookmarkSimpleBold,
            label = "",
            tint = White,
            active = saved,
            fillIcon = Ph.BookmarkSimpleFill
        ) {
            if (saved) state.savedPosts.remove(post.key) else state.savedPosts.add(post.key)
            Notice.show(if (saved) "Removed from saved" else "Saved")
        }
    }
}

/**
 * One action in the right-hand column. Like and save have an "on" state that is Orbit's own: the icon
 * keeps its outline with a soft white fill, and a single ring ripples out from it once. Black and
 * white, and nothing lingers around the icon, so the column stays clean.
 */
@Composable
private fun DockAction(
    icon: ImageVector,
    label: String,
    tint: Color,
    active: Boolean = false,
    fillIcon: ImageVector? = null,
    onClick: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val amount by animateFloatAsState(if (active) 1f else 0f, tween(350), label = "dockActive")
    val pulse = remember { Animatable(1f) }
    var seen by remember { mutableStateOf(false) }
    LaunchedEffect(active) {
        // The first composition is not a tap: only animate when it flips on.
        if (!seen) { seen = true; return@LaunchedEffect }
        if (active) { pulse.snapTo(0f); pulse.animateTo(1f, tween(480, easing = FastOutSlowInEasing)) }
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable {
            if (fillIcon != null && !active) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onClick()
        }
    ) {
        Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
            if (fillIcon != null) {
                Icon(fillIcon, null, tint = White.copy(alpha = .4f * amount), modifier = Modifier.size(30.dp))
            }
            Icon(icon, label.ifBlank { if (icon == Ph.PaperPlaneTiltBold) "Share" else "Save" }, tint = tint, modifier = Modifier.size(30.dp))
            if (fillIcon != null) {
                // One quick ring that widens and fades the moment it turns on. Nothing stays on screen.
                Canvas(Modifier.requiredSize(48.dp)) {
                    val p = pulse.value
                    if (p < 1f) {
                        drawCircle(
                            color = White.copy(alpha = .7f * (1f - p)),
                            radius = (14.dp + 10.dp * p).toPx(),
                            style = Stroke(width = 1.5.dp.toPx())
                        )
                    }
                }
            }
        }
        if (label.isNotBlank()) {
            Spacer(Modifier.height(3.dp))
            Text(label, color = White, fontSize = 13.sp, fontWeight = if (active) FontWeight.ExtraBold else FontWeight.SemiBold)
        }
    }
}

/** "Add to orbit" until the creator is in a ring; then it shows which ring and reopens the picker. */
@Composable
private fun OrbitChip(ring: Int?, onClick: () -> Unit) {
    val inOrbit = ring != null
    Row(
        Modifier.clip(RoundedCornerShape(20.dp))
            .border(1.dp, OrbitTheme.colors.accent.copy(alpha = .8f), RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            if (inOrbit) Ph.PlanetFill else Ph.PlanetBold,
            null,
            tint = OrbitTheme.colors.accent,
            modifier = Modifier.size(14.dp)
        )
        Spacer(Modifier.width(5.dp))
        Text(
            when (ring) {
                RING_INNER -> "Close"
                RING_OUTER -> "In orbit"
                else -> "Add to orbit"
            },
            color = OrbitTheme.colors.accent,
            fontSize = 12.sp,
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
        OrbitSystem(emptyList(), emptyList(), {}, {}, Modifier.size(230.dp))
        Spacer(Modifier.height(26.dp))
        Text("Your orbit is empty", color = White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(
            "Add people from Discover and their posts will gather here, close friends first.",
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

/** What the feed shows when there are no posts yet: the planet loader, a retry, or an honest "nothing here". */
@Composable
private fun FeedStatus(state: OrbitState, modifier: Modifier = Modifier) {
    Column(
        modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        when (state.loadState) {
            LOAD_FAILED -> {
                Text("Can't load videos", color = White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Check your connection and try again.",
                    color = Muted, fontSize = 14.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 6.dp, bottom = 18.dp)
                )
                Button(onClick = { state.reload() }, colors = accentButtonColors(), shape = ButtonShape) {
                    Text("Try again", fontWeight = FontWeight.Bold)
                }
            }
            LOAD_READY -> {
                Text("No videos yet", color = White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Tap Create to post the first one.",
                    color = Muted, fontSize = 14.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
            else -> OrbitLoader(diameter = 80.dp)
        }
    }
}

// ───────────────────────────── Orbit ─────────────────────────────

/** Your people as planets circling you; close ones fly nearer. Tap to watch, hold to move or remove. */
@Composable
private fun OrbitSystem(
    close: List<String>, others: List<String>, onPlay: (String) -> Unit, onHold: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val spin by rememberInfiniteTransition(label = "sky").animateFloat(
        0f, 360f, infiniteRepeatable(tween(60_000, easing = LinearEasing)), label = "spin"
    )
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val side = minOf(maxWidth, maxHeight)
        val near = side * .26f
        val far = side * .43f
        val ringInk = OrbitTheme.colors.ink
        Canvas(Modifier.size(side)) {
            drawCircle(ringInk.copy(alpha = .22f), near.toPx(), center, style = Stroke(1.dp.toPx()))
            drawCircle(ringInk.copy(alpha = .10f), far.toPx(), center, style = Stroke(1.dp.toPx()))
        }
        Icon(Ph.PlanetFill, "You", tint = OrbitTheme.colors.ink, modifier = Modifier.size(52.dp))
        listOf(Triple(close.take(6), near, 44), Triple(others.take(10), far, 36)).forEachIndexed { ring, (people, radius, dot) ->
            people.forEachIndexed { i, handle ->
                val turn = if (ring == 0) spin else -spin
                val a = Math.toRadians((turn + 360f * i / people.size + ring * 40f).toDouble())
                Box(
                    Modifier.offset(radius * cos(a).toFloat(), radius * sin(a).toFloat())
                        .pointerInput(handle) { detectTapGestures(onTap = { onPlay(handle) }, onLongPress = { onHold(handle) }) }
                ) { Avatar(handle, dot) }
            }
        }
    }
}

@Composable
private fun OrbitsScreen(state: OrbitState) {
    val close = state.orbit.filterValues { it == RING_INNER }.keys.sorted()
    val others = state.orbit.filterValues { it != RING_INNER }.keys.sorted()
    val videos = state.posts.filter { it.videoUrl != null }
    val mine = videos.filter { it.handle in state.orbit }.sortedBy { state.orbit[it.handle] }
    val suggested = videos.filter { it.handle !in state.orbit }.distinctBy { it.handle }.take(6)
    fun play(post: FeedPost, feed: Int) {
        state.startKey = post.key
        state.feed = feed
        state.tab = 0
    }
    Column(Modifier.fillMaxSize()) {
        TopBar("Your orbit", { state.searchOpen = true }, { state.settingsOpen = true })
        LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(horizontal = 20.dp)) {
            item {
                Text("Your people. Their videos. Nothing else.", color = OrbitTheme.colors.muted, fontSize = 14.sp)
                OrbitSystem(
                    close, others,
                    { handle ->
                        val post = mine.firstOrNull { it.handle == handle }
                        if (post != null) play(post, FEED_ORBIT) else { state.toggleOrbit(handle) }
                    },
                    { state.toggleOrbit(it) },
                    Modifier.fillMaxWidth().height(280.dp)
                )
                Text(
                    if (state.orbit.isEmpty()) "Pull someone in" else "From your people",
                    color = OrbitTheme.colors.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
                if (state.orbit.isNotEmpty()) Text("Tap a planet to watch. Hold it to remove.", color = OrbitTheme.colors.muted, fontSize = 13.sp)
            }
            if (state.orbit.isNotEmpty()) {
                items(mine, key = { "v" + it.key }) { post ->
                    OrbitRow(post.handle, post.description.ifBlank { "New video" }, { play(post, FEED_ORBIT) }) {
                        Icon(Icons.Default.PlayArrow, "Play", tint = OrbitTheme.colors.ink, modifier = Modifier.size(30.dp))
                    }
                }
                if (suggested.isNotEmpty()) item {
                    Text("Pull in more", color = OrbitTheme.colors.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 20.dp, bottom = 4.dp))
                }
            }
            items(suggested, key = { "s" + it.handle }) { post ->
                OrbitRow(post.handle, post.description.ifBlank { "Tap to watch" }, { play(post, FEED_DISCOVER) }) {
                    OrbitChip(null) { state.toggleOrbit(post.handle) }
                }
            }
            if (videos.isEmpty()) item { Text("No videos loaded yet. Check your connection.", color = OrbitTheme.colors.muted, fontSize = 14.sp) }
        }
    }
}

@Composable
private fun OrbitRow(handle: String, line: String, onClick: () -> Unit, trailing: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(handle, 48)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(handle, color = OrbitTheme.colors.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(line, color = OrbitTheme.colors.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing()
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
            modifier = Modifier.fillMaxWidth(), singleLine = true, shape = FieldShape, colors = orbitFieldColors(),
            placeholder = { Text("Search isn't live yet", color = OrbitTheme.colors.muted) }
        )
        Text("Search is on the way. For now, add people from Discover to build your orbit.", color = OrbitTheme.colors.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 18.dp))
    }
}

@Composable
private fun InboxScreen(state: OrbitState, handle: String) {
    val c = OrbitTheme.colors
    val soon = { Notice.show("Coming soon") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Inbox", color = c.ink, fontSize = 32.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-.6).sp)
            Spacer(Modifier.weight(1f))
            Icon(Ph.MagnifyingGlassBold, "Search", tint = c.ink, modifier = Modifier.size(NavIconSize).clickable { soon() })
            Spacer(Modifier.width(22.dp))
            Icon(Icons.Outlined.Tune, "Filter", tint = c.ink, modifier = Modifier.size(NavIconSize).clickable { soon() })
        }
        // Your story slot, then two empty orbit slots.
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable(
                interactionSource = remember { MutableInteractionSource() }, indication = null
            ) { state.createOpen = true }) {
                Box(Modifier.size(78.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(72.dp).clip(CircleShape).background(c.tile), contentAlignment = Alignment.Center) {
                        Text(handle.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?", color = c.ink, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        AvatarPhoto(handle, Modifier.fillMaxSize().clip(CircleShape))
                    }
                    Box(
                        Modifier.align(Alignment.BottomEnd).size(26.dp).clip(CircleShape).background(c.bg)
                            .border(1.dp, c.line, CircleShape),
                        contentAlignment = Alignment.Center
                    ) { Icon(Ph.PlusBold, null, tint = c.ink, modifier = Modifier.size(14.dp)) }
                }
                Spacer(Modifier.height(6.dp))
                Text("Create", color = c.ink, fontSize = 14.sp)
            }
            repeat(2) {
                val dash = c.line
                val dot = c.muted.copy(alpha = .45f)
                Canvas(Modifier.size(80.dp).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { soon() }) {
                    val r = size.minDimension / 2f - 3.dp.toPx()
                    drawCircle(
                        dash, radius = r,
                        style = Stroke(1.5.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 7.dp.toPx())))
                    )
                    val a = Math.toRadians(-48.0)
                    drawCircle(dot, radius = 5.5.dp.toPx(), center = Offset(center.x + r * Math.cos(a).toFloat(), center.y + r * Math.sin(a).toFloat()))
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        InboxRow(leading = { Icon(Ph.LightningFill, null, tint = c.onAccent, modifier = Modifier.size(28.dp)) }, disc = c.accent, title = "Activity & new followers", subtitle = "Nothing new yet", onClick = soon)
        InboxRow(leading = { Icon(Icons.Filled.Inbox, null, tint = c.ink, modifier = Modifier.size(28.dp)) }, disc = c.tile, title = "System notifications", subtitle = "No system notifications", onClick = soon)
        Text("Messages", color = c.muted, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 20.dp, top = 22.dp))
        Column(Modifier.fillMaxWidth().padding(top = 56.dp, bottom = 56.dp, start = 32.dp, end = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val ink = c.ink
            val grey = c.muted.copy(alpha = .35f)
            Canvas(Modifier.size(width = 96.dp, height = 74.dp)) {
                val R = 33.dp.toPx()
                val ctr = Offset(R + 8.dp.toPx(), size.height / 2f + 2.dp.toPx())
                drawArc(ink, startAngle = -12f, sweepAngle = 290f, useCenter = false, topLeft = ctr - Offset(R, R), size = Size(R * 2, R * 2), style = Stroke(6.5.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
                val a = Math.toRadians(-46.0)
                drawCircle(ink, radius = 10.dp.toPx(), center = Offset(ctr.x + 27.dp.toPx() * Math.cos(a).toFloat(), ctr.y + 27.dp.toPx() * Math.sin(a).toFloat()))
                drawCircle(grey, radius = 10.dp.toPx(), center = Offset(ctr.x + R + 16.dp.toPx(), ctr.y - 6.dp.toPx()))
            }
            Spacer(Modifier.height(18.dp))
            Text("Messages aren't live yet.", color = c.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text(
                "When they are, replies from your orbit land here.",
                color = c.muted, fontSize = 16.sp, lineHeight = 22.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp)
            )
        }
    }
}

@Composable
private fun InboxRow(leading: @Composable () -> Unit, disc: Color, title: String, subtitle: String, onClick: () -> Unit) {
    val c = OrbitTheme.colors
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(56.dp).clip(CircleShape).background(disc), contentAlignment = Alignment.Center) { leading() }
            Spacer(Modifier.width(16.dp))
            Column {
                Text(title, color = c.ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text(subtitle, color = c.muted, fontSize = 15.sp, modifier = Modifier.padding(top = 2.dp))
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.line.copy(alpha = .5f)))
    }
}

/** A plain circle with the person's photo, or the first letter of the handle. */
@Composable
private fun Avatar(handle: String, size: Int) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(OrbitTheme.colors.tile).border(1.5.dp, OrbitTheme.colors.accent.copy(alpha = .6f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(handle.firstOrNull()?.uppercase() ?: "?", color = OrbitTheme.colors.ink, fontSize = (size * .4f).sp, fontWeight = FontWeight.Bold)
        AvatarPhoto(handle, Modifier.fillMaxSize().clip(CircleShape))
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
            NavItem(Ph.UsersFill, Ph.UsersBold, "Friends", state.tab == 1, Modifier.weight(1f)) { state.tab = 1 }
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
    val tint = OrbitTheme.colors.ink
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
                        .background(OrbitTheme.colors.accent),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        if (badge > 9) "9+" else "$badge",
                        color = OrbitTheme.colors.onAccent,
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
            val c = OrbitTheme.colors
            val glow = if (c.isDark) .26f else .10f
            Canvas(Modifier.requiredSize(64.dp)) {
                drawCircle(Brush.radialGradient(listOf(c.accent.copy(alpha = glow), Color.Transparent)))
            }
            Box(Modifier.requiredSize(36.dp).border(1.5.dp, c.accent.copy(alpha = .9f), CircleShape))
            Box(
                Modifier.requiredSize(27.dp).clip(CircleShape).background(c.accent),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Add, null, tint = c.onAccent, modifier = Modifier.size(20.dp))
            }
        }
        Spacer(Modifier.height(2.dp))
        Text("Create", color = OrbitTheme.colors.ink, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}
