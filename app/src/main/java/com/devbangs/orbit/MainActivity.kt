package com.devbangs.orbit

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
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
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
import androidx.compose.material.icons.outlined.Lock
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
import androidx.compose.material3.BadgedBox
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
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlin.random.Random
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState

import androidx.compose.foundation.pager.HorizontalPager
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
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

private val Ink = OrbitVoid
private val Muted = OrbitBone.copy(alpha = 0.60f)
private val White = OrbitBone
private val Accent = OrbitAccent
private val OnAccent = OrbitOnAccent
internal val LikeFill = OrbitHeartRed

/** The two rings around you. Inner circle posts come first in "Your Orbit". */
internal const val RING_INNER = 0
internal const val RING_OUTER = 1

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Hands off from the system launch screen (Void + wordmark) to LaunchScreen.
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
    val verified: Boolean = false,
    val id: String? = null,
    val views: String = "0",
    val authorId: String? = null,
    /** draft, processing, published, or removed. Public feeds only show published. */
    val status: String = "published",
    val likeCount: Int = 0,
    val viewCount: Int = 0,
    val width: Int = 0,
    val height: Int = 0,
    /** public, friends, or orbit for only the author. */
    val visibility: String = "public",
    /** Taken down by a reviewer. Only its author still sees it. */
    val removedByOrbit: Boolean = false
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
    /** 0 = Your Orbit (your own published videos, private), 1 = Nearby, 2 = Discover. */
    var feed by mutableIntStateOf(2)
    var yourOrbitPosts by mutableStateOf<List<FeedPost>>(emptyList())
    var yourOrbitReady by mutableStateOf(false)
    var friends by mutableStateOf<List<SocialPerson>>(emptyList())
    var friendsPosts by mutableStateOf<List<FeedPost>>(emptyList())
    var friendsReady by mutableStateOf(false)
    val following = mutableStateListOf<String>()
    /** True once [following] holds the server's list. Nothing may be unfollowed before that. */
    var followingReady by mutableStateOf(false)
    /** The same promise for the orbit, likes and saves: nothing is taken off the server before its list was read. */
    var orbitReady by mutableStateOf(false)
    var likesReady by mutableStateOf(false)
    var savesReady by mutableStateOf(false)
    /** Private accounts this person asked to follow, in lower case. */
    var requested by mutableStateOf<Set<String>>(emptySet())
    /** What is being reported. The sheet shows over whatever is open. */
    internal var reporting by mutableStateOf<ReportTarget?>(null)
    /** Outlives any one screen, for work that must finish after its screen has closed. */
    var scope: kotlinx.coroutines.CoroutineScope? = null
    /** Which Settings page to open on, set by a notification. */
    var settingsPage by mutableStateOf<String?>(null)
    var nearbyRegion by mutableStateOf<String?>(null)
    var nearbyControlsOpen by mutableStateOf(false)
    var followingListOpen by mutableStateOf(false)
    /** True while a DM thread is open, so the bottom bar can hide and the composer can sit on the keyboard. */
    var inboxChatOpen by mutableStateOf(false)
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
    var liveDiscoveryOpen by mutableStateOf(false)
    var liveStudioOpen by mutableStateOf(false)
    var liveRoom by mutableStateOf<LiveStream?>(null)
    var liveAsHost by mutableStateOf(false)
    var liveCatalog by mutableStateOf<List<LiveStream>>(emptyList())
    internal var liveHostDraft by mutableStateOf(LiveStudioDraft())
    /** Video chosen from the gallery and waiting on the "New video" screen. */
    var pickedVideo by mutableStateOf<android.net.Uri?>(null)
    /** The post whose comments are open, and this session's comments per post. */
    var commentsFor by mutableStateOf<FeedPost?>(null)
    /** The player on screen, for moment comments. */
    var player: androidx.media3.exoplayer.ExoPlayer? = null
    val comments = mutableStateMapOf<String, androidx.compose.runtime.snapshots.SnapshotStateList<OrbitComment>>()
    val commentCounts = mutableStateMapOf<String, Int>()
    var searchText by mutableStateOf("")
    var nearbyPosts by mutableStateOf<List<FeedPost>>(emptyList())
    var nearbyReady by mutableStateOf(false)
    var nearbyPrefix by mutableStateOf<String?>(null)
    var nearbyOptIn by mutableStateOf(false)
    /** True when Nearby is on and permitted, but no coarse fix arrived before the timeout. */
    var nearbyLocationMissing by mutableStateOf(false)
    var pendingChatHandle by mutableStateOf<String?>(null)
    /** Create hub: 0 = Camera, 1 = Templates, 2 = Live Studio. */
    var createTab by mutableIntStateOf(0)
    /** Text moment composer (placeholder: nothing is posted yet). */
    var textOpen by mutableStateOf(false)
    var draft by mutableStateOf("")
    /** Handle of another person's public profile, or null when that screen is closed. */
    var publicProfileHandle by mutableStateOf<String?>(null)
    var profilePlayerPosts by mutableStateOf<List<FeedPost>>(emptyList())
    var profilePlayerKey by mutableStateOf<String?>(null)

    fun openProfile(handle: String, myHandle: String) {
        if (handle.isBlank()) return
        commentsFor = null
        if (handle.equals(myHandle, ignoreCase = true)) {
            publicProfileHandle = null
            profilePlayerPosts = emptyList()
            tab = 3
        } else publicProfileHandle = handle
    }

    fun mapPosts(transform: (FeedPost) -> FeedPost) {
        posts = posts.map(transform)
        yourOrbitPosts = yourOrbitPosts.map(transform)
        friendsPosts = friendsPosts.map(transform)
        nearbyPosts = nearbyPosts.map(transform)
    }

    fun bumpLikes(key: String, delta: Int) {
        mapPosts { p ->
            if (p.key != key) p else {
                val n = (p.likeCount + delta).coerceAtLeast(0)
                p.copy(likeCount = n, likes = SupabaseApi.compact(n))
            }
        }
    }

    fun setViews(videoUrl: String, count: Int) {
        val n = count.coerceAtLeast(0)
        mapPosts { p ->
            if (p.videoUrl != videoUrl) p else p.copy(viewCount = n, views = SupabaseApi.compact(n))
        }
    }

    fun promptSignIn(message: String) {
        Notice.show(message)
        authOpen = true
    }
}

@Composable
private fun OrbitApp() {
    val appScope = rememberCoroutineScope()
    val state = remember { OrbitState().also { it.scope = appScope } }
    val context = LocalContext.current
    val heroVideo = rememberHeroVideo(state.posts)
    LaunchedEffect(state.reloadTick) {
        state.loadState = LOAD_LOADING
        try {
            state.posts = SupabaseApi.fetchPosts(context)
            state.loadState = LOAD_READY
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            state.loadState = LOAD_FAILED
        }
        if (Auth.email(context) != null) {
            state.yourOrbitPosts = runCatching { SupabaseApi.fetchYourOrbit(context) }.getOrDefault(state.yourOrbitPosts)
            state.yourOrbitReady = true
            state.friends = runCatching { SupabaseApi.fetchMutualFriends(context) }.getOrDefault(state.friends)
            state.friendsPosts = runCatching { SupabaseApi.fetchFriendsFeed(context) }.getOrDefault(state.friendsPosts)
            state.friendsReady = true
        } else {
            state.yourOrbitPosts = emptyList()
            state.yourOrbitReady = true
            state.friends = emptyList()
            state.friendsPosts = emptyList()
            state.friendsReady = true
        }
    }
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
    // Orbit, likes and saves live on the server when signed in. Local copies stay for instant UI.
    LaunchedEffect(Unit) {
        if (Auth.email(context) == null) return@LaunchedEffect
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Auth.ensureSession(context) }
        ProfileData.fetchMine(context)?.let { p ->
            val username = p.optString("username")
            if (username.isNotBlank()) {
                prefs.edit().putString("handle", username).putBoolean("has_name", true).apply()
            }
        }
        SupabaseApi.loadPrivacy(context)?.let { state.nearbyOptIn = it.nearbyOptIn }
        if (Auth.email(context) != null) {
            SafetySync.refresh(context)
            TrustApi.outgoingRequests(context)?.let { state.requested = it.mapTo(HashSet()) { h -> h.lowercase() } }
        }
        SupabaseApi.remoteOrbit(context)?.let { remote ->
            if (remote.isNotEmpty() || state.orbit.isEmpty()) {
                state.orbit.clear()
                state.orbit.putAll(remote)
            } else {
                state.orbit.forEach { (h, ring) -> SupabaseApi.setOrbit(context, h, ring, true) }
            }
            state.orbitReady = true
        }
        SupabaseApi.remoteLikes(context)?.let { remote ->
            state.likedPosts.clear()
            state.likedPosts.addAll(remote)
            state.likesReady = true
        }
        SupabaseApi.remoteSaves(context)?.let { remote ->
            state.savedPosts.clear()
            state.savedPosts.addAll(remote)
            state.savesReady = true
        }
        SupabaseApi.remoteFollowing(context)?.let { remote ->
            // Anything followed while this was loading stays.
            val early = state.following.toList()
            state.following.clear()
            state.following.addAll((remote + early).distinct())
            state.followingReady = true
        }
        SupabaseApi.unreadCounts(context)?.let { (n, m) -> state.unread = n + m }
    }
    LaunchedEffect(Unit) {
        snapshotFlow { state.orbit.toMap() to state.orbitReady }.collectLatest { (orbit, ready) ->
            prefs.edit().putStringSet("members", orbit.map { "${it.value}|${it.key}" }.toSet()).apply()
            if (!ready || Auth.email(context) == null) return@collectLatest
            kotlinx.coroutines.delay(400)
            val remote = SupabaseApi.remoteOrbit(context) ?: return@collectLatest
            for ((h, ring) in orbit) if (remote[h] != ring) SupabaseApi.setOrbit(context, h, ring, true)
            for (h in remote.keys - orbit.keys) SupabaseApi.setOrbit(context, h, remote[h] ?: RING_OUTER, false)
        }
    }
    LaunchedEffect(Unit) {
        snapshotFlow { state.likedPosts.filter { it.startsWith("http") }.toSet() to state.likesReady }.collectLatest { (likes, ready) ->
            if (!ready || Auth.email(context) == null) return@collectLatest
            kotlinx.coroutines.delay(400)
            val remote = SupabaseApi.remoteLikes(context) ?: return@collectLatest
            for (u in likes - remote) SupabaseApi.setLike(context, u, true)
            for (u in remote - likes) SupabaseApi.setLike(context, u, false)
        }
    }
    LaunchedEffect(Unit) {
        snapshotFlow { state.savedPosts.filter { it.startsWith("http") }.toSet() to state.savesReady }.collectLatest { (saves, ready) ->
            if (!ready || Auth.email(context) == null) return@collectLatest
            kotlinx.coroutines.delay(400)
            val remote = SupabaseApi.remoteSaves(context) ?: return@collectLatest
            for (u in saves - remote) SupabaseApi.setSave(context, u, true)
            for (u in remote - saves) SupabaseApi.setSave(context, u, false)
        }
    }
    LaunchedEffect(Unit) {
        snapshotFlow { state.following.toSet() to state.followingReady }.collectLatest { (following, ready) ->
            // Until the server's list has loaded, "following" is empty, and syncing it would unfollow everyone.
            if (!ready || Auth.email(context) == null) return@collectLatest
            kotlinx.coroutines.delay(400)
            val remote = SupabaseApi.remoteFollowing(context) ?: return@collectLatest
            for (h in following - remote) SupabaseApi.setFollow(context, h, true)
            for (h in remote - following) SupabaseApi.setFollow(context, h, false)
            // A private account answers later. Until then this person is asking, not following.
            TrustApi.outgoingRequests(context)?.let { asked ->
                state.requested = asked.mapTo(HashSet()) { it.lowercase() }
                state.following.removeAll { it.lowercase() in state.requested }
            }
            state.friends = runCatching { SupabaseApi.fetchMutualFriends(context) }.getOrDefault(state.friends)
            state.friendsPosts = runCatching { SupabaseApi.fetchFriendsFeed(context) }.getOrDefault(state.friendsPosts)
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            if (Auth.email(context) != null) {
                SafetySync.flush(context)
                SupabaseApi.unreadCounts(context)?.let { (n, m) -> state.unread = n + m }
            }
            kotlinx.coroutines.delay(8000)
        }
    }
    LivePresenceTicker(state)
    var showLaunch by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(1100)
        showLaunch = false
    }
    var onboarded by remember { mutableStateOf(prefs.getBoolean("onboarded", false)) }
    val viewingPublic = state.publicProfileHandle != null || state.profilePlayerPosts.isNotEmpty()
    val liveOpen = state.liveDiscoveryOpen || state.liveStudioOpen || state.liveRoom != null
    // Home / Friends stay edge-to-edge even when a sheet hides the bottom bar.
    val feedChrome = !state.searchOpen && !state.settingsOpen && !state.createOpen && !state.editingProfile && !state.followingListOpen && !viewingPublic && !liveOpen
    val nearbySheetOpen = state.nearbyControlsOpen && state.tab == 0
    val barVisible = feedChrome && !nearbySheetOpen && !state.inboxChatOpen
    // Inbox and your profile need an account.
    val signedIn = Auth.email(context) != null
    // Friends is only a full-bleed feed once there is an account; signed out it follows the theme.
    val immersive = feedChrome && (state.tab == 0 || (state.tab == 1 && signedIn))
    val onProfile = barVisible && state.tab >= 3 && signedIn
    val onYou = signedIn && state.tab >= 3 && !state.searchOpen && !state.settingsOpen && !state.createOpen && !state.followingListOpen
    // The feed, create studio, and profile video player stay dark over full-bleed video.
    // You, public profiles, and Edit profile follow Light / Dark / System.
    val themedDark = resolveDark(state.themeMode)
    val createCamera = state.createOpen && state.pickedVideo == null
    val alwaysDark = immersive || createCamera || state.profilePlayerPosts.isNotEmpty() || liveOpen
    val screenDark = themedDark || alwaysDark
    val statusDark = screenDark || showLaunch || !onboarded || state.authOpen
    val navDark = if (state.commentsFor != null || state.authOpen) themedDark else statusDark
    val topDark = statusDark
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
    state.reporting?.let { target ->
        OrbitTheme(themedDark) {
            MaterialTheme(colorScheme = orbitColorScheme(OrbitTheme.colors)) { ReportSheet(state, target) { state.reporting = null } }
        }
    }
    OrbitTheme(screenDark) {
    MaterialTheme(colorScheme = orbitColorScheme(OrbitTheme.colors)) {
        Surface(Modifier.fillMaxSize(), color = OrbitTheme.colors.bg, tonalElevation = 0.dp, shadowElevation = 0.dp) {
            if (showLaunch) {
                LaunchScreen()
                return@Surface
            }
            if (onboarded && needsUsername(activity)) {
                UsernameScreen { activity.recreate() }
                return@Surface
            }
            if (!onboarded) {
                AuthScreen(heroVideo) { signedIn ->
                    prefs.edit().putBoolean("onboarded", true).apply()
                    onboarded = true
                    if (signedIn) activity.recreate()
                }
                return@Surface
            }
            Column(
                Modifier.fillMaxSize().then(if (immersive || createCamera || onYou || viewingPublic || liveOpen || (state.createOpen && state.pickedVideo != null)) Modifier else Modifier.statusBarsPadding())
                    .then(if (state.commentsFor != null) Modifier.imePadding() else Modifier)
            ) {
                Box(
                    Modifier.weight(1f).fillMaxWidth().then(
                        // Comments own the bottom inset; the sibling sheet pads the nav bar and the
                        // root column pads the IME. Applying those here as well doubles the gap.
                        if (barVisible || state.editingProfile || (state.createOpen && state.pickedVideo != null) || state.commentsFor != null || liveOpen) Modifier
                        else Modifier.navigationBarsPadding().imePadding()
                    )
                ) {
                    when {
                        state.liveRoom != null -> OrbitTheme(true) {
                            LiveRoomScreen(
                                start = state.liveRoom!!,
                                catalog = state.liveCatalog,
                                asHost = state.liveAsHost,
                                following = state.following.toSet(),
                                onFollow = { handle, on ->
                                    if (on) { if (handle !in state.following) state.following.add(handle) }
                                    else state.following.remove(handle)
                                },
                                onOpenProfile = { handle ->
                                    // The live covers the profile, so leave it first.
                                    state.liveRoom = null
                                    state.openProfile(handle, deviceHandle(context))
                                },
                                onClose = {
                                    state.liveRoom = null
                                    state.liveAsHost = false
                                    state.liveDiscoveryOpen = true
                                },
                                onNeedSignIn = { state.promptSignIn("Sign in to join live") },
                                hostDraft = state.liveHostDraft
                            )
                        }
                        state.liveStudioOpen -> OrbitTheme(true) {
                            LiveStudioScreen(
                                onClose = { state.liveStudioOpen = false; state.liveDiscoveryOpen = true },
                                onWatchLive = { state.liveStudioOpen = false; state.liveDiscoveryOpen = true },
                                onLive = { stream, draft ->
                                    state.liveStudioOpen = false
                                    state.liveAsHost = true
                                    state.liveHostDraft = draft
                                    state.liveRoom = stream
                                    state.liveCatalog = listOf(stream) + state.liveCatalog.filter { it.id != stream.id }
                                }
                            )
                        }
                        state.liveDiscoveryOpen -> OrbitTheme(true) {
                            LiveDiscoverySheet(
                                streams = state.liveCatalog,
                                signedIn = signedIn,
                                onClose = { state.liveDiscoveryOpen = false },
                                onGoLive = { state.liveDiscoveryOpen = false; state.liveStudioOpen = true },
                                onOpen = { stream ->
                                    state.liveCatalog = (listOf(stream) + state.liveCatalog).distinctBy { it.id }
                                    state.liveAsHost = stream.hostId == Session.userId(context)
                                    state.liveRoom = stream
                                    state.liveDiscoveryOpen = false
                                },
                                onNeedSignIn = { state.promptSignIn("Sign in to go live") }
                            )
                        }
                        state.profilePlayerPosts.isNotEmpty() -> OrbitTheme(true) { ProfilePlayerScreen(state) }
                        state.publicProfileHandle != null -> PublicProfileScreen(state, state.publicProfileHandle!!)
                        state.searchOpen -> SearchScreen(state)
                        state.settingsOpen -> SettingsScreen(state)
                        state.createOpen -> CreateFlow(state)
                        state.followingListOpen -> FollowingListScreen(state)
                        else -> when (state.tab) {
                            0 -> HomeScreen(state)
                            1 -> if (signedIn) FriendsScreen(state) else SignedOutScreen("Friends", "Connect with friends to view their posts", Ph.UsersBold) { state.authOpen = true }
                            2 -> if (signedIn) InboxScreen(state) else SignedOutScreen("Inbox", "Log in to see your messages and activity.", Ph.EnvelopeSimpleBold) { state.authOpen = true }
                            else -> if (signedIn) ProfileScreen(state) else SignedOutScreen("Profile", "Log in to see your profile and videos.", Ph.UserBold) { state.authOpen = true }
                        }
                    }
                }
                val commenting = state.commentsFor
                if (commenting != null) {
                    OrbitTheme(themedDark) { CommentsSheet(
                        comments = state.comments.getOrPut(commenting.key) { mutableStateListOf() },
                        orbit = state.orbit,
                        creator = commenting.handle,
                        videoUrl = commenting.videoUrl,
                        onReport = { comment ->
                            if (Auth.email(context) == null) state.promptSignIn("Sign in to report")
                            else state.reporting = ReportTarget("comment", comment.id, comment.handle)
                        },
                        positionMs = { state.player?.currentPosition },
                        onSeek = { state.player?.seekTo(it) },
                        onDismiss = { state.commentsFor = null },
                        onCount = { state.commentCounts[commenting.key] = it },
                        onOpenProfile = { handle -> state.openProfile(handle, deviceHandle(context)) },
                        // Takes more of the space while the keyboard is up.
                        modifier = Modifier.weight(
                            if (WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0) 4f else 1.15f
                        )
                    ) }
                } else if (barVisible) BottomBar(state)
            }
            if (state.authOpen) LoginSheet(onClose = { state.authOpen = false }) {
                state.authOpen = false
                activity.recreate()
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
    Text(text, color = OrbitTheme.colors.accent, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.noRippleClickable(onClick = onClick))
}

@Composable
private fun TopBar(title: String, onSearch: () -> Unit, onSettings: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ScreenTitle(title)
        Spacer(Modifier.weight(1f))
        Icon(Ph.MagnifyingGlassBold, "Search", tint = OrbitTheme.colors.ink, modifier = Modifier.size(NavIconSize).noRippleClickable { onSearch() })
        Spacer(Modifier.width(22.dp))
        Icon(Icons.Outlined.Tune, "Settings", tint = OrbitTheme.colors.ink, modifier = Modifier.size(NavIconSize).noRippleClickable { onSettings() })
    }
}

// ───────────────────────────── Feed ─────────────────────────────

private const val FEED_ORBIT = 0
private const val FEED_NEARBY = 1
private const val FEED_DISCOVER = 2
private val feedFilters = listOf("Your Orbit", "Nearby", "Discover")

@Composable
private fun HomeScreen(state: OrbitState) {
    val context = LocalContext.current
    val signedIn = Auth.email(context) != null
    val shown = when (state.feed) {
        FEED_ORBIT -> state.yourOrbitPosts
        FEED_NEARBY -> state.nearbyPosts
        else -> state.posts.filter { it.status == "published" }
    }.filter { !SafetyStore.hiddenFromFeed(context, it.handle) }
    LaunchedEffect(state.feed, state.reloadTick, signedIn) {
        if (state.feed == FEED_ORBIT && signedIn) {
            state.yourOrbitPosts = runCatching { SupabaseApi.fetchYourOrbit(context) }.getOrDefault(state.yourOrbitPosts)
            state.yourOrbitReady = true
        }
    }
    Box(Modifier.fillMaxSize().background(Ink)) {
        when {
            state.feed == FEED_ORBIT && !signedIn -> YourOrbitSignedOut(
                onSignIn = { state.authOpen = true },
                modifier = Modifier.fillMaxSize().statusBarsPadding().padding(top = 56.dp)
            )
            state.feed == FEED_ORBIT && !state.yourOrbitReady -> Box(
                Modifier.fillMaxSize().statusBarsPadding().padding(top = 56.dp),
                contentAlignment = Alignment.Center
            ) { FeedLoadingState() }
            state.feed == FEED_ORBIT && shown.isEmpty() -> EmptyYourOrbit(
                state, Modifier.fillMaxSize().statusBarsPadding().padding(top = 56.dp)
            )
            state.feed == FEED_NEARBY && shown.isEmpty() -> NearbyGate(
                state,
                optedIn = state.nearbyOptIn,
                onNeedSignIn = { state.authOpen = true },
                onOpenSettings = { state.settingsOpen = true },
                modifier = Modifier.fillMaxSize().statusBarsPadding().padding(top = 56.dp)
            )
            state.feed == FEED_DISCOVER && state.posts.isEmpty() -> FeedStatus(
                state, Modifier.fillMaxSize().statusBarsPadding().padding(top = 56.dp)
            )
            shown.isEmpty() -> FeedStatus(state, Modifier.fillMaxSize().statusBarsPadding().padding(top = 56.dp))
            else -> {
                key(state.feed) { FeedPager(state, shown, Modifier.fillMaxSize()) }
                if (state.commentsFor == null) Box(
                    Modifier.fillMaxWidth().height(180.dp)
                        .background(Brush.verticalGradient(listOf(OrbitVoid.copy(alpha = .8f), OrbitVoid.copy(alpha = .55f), Color.Transparent)))
                )
            }
        }
        if (state.commentsFor == null) {
            HomeHeader(state, Modifier.align(Alignment.TopCenter).statusBarsPadding())
            if (state.feed == FEED_ORBIT && signedIn) {
                YourOrbitPrivacyChip(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 56.dp))
            }
            if (state.feed == FEED_NEARBY) {
                NearbyLoader(state)
                NearbyLocationPill(
                    state,
                    Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 58.dp)
                )
            }
        }
        if (state.nearbyControlsOpen) NearbyControlsSheet(state)
    }
}

/**
 * Posts are rounded, full-width cards you swipe up through. The card on screen plays; its actions
 * (Add to orbit, like, comment, save) sit in a horizontal row on the card itself.
 */
@Composable
internal fun FeedPager(state: OrbitState, posts: List<FeedPost>, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val pagerState = rememberPagerState(posts.indexOfFirst { it.key == state.startKey }.coerceAtLeast(0)) { posts.size }
    LaunchedEffect(Unit) { state.startKey = null }
    val currentPage = pagerState.currentPage.coerceIn(0, posts.lastIndex)
    val pool = rememberFeedPlayerPool()
    val sessionKey = remember {
        context.getSharedPreferences("orbit", android.content.Context.MODE_PRIVATE).getString("view_session", null)
            ?: java.util.UUID.randomUUID().toString().also {
                context.getSharedPreferences("orbit", android.content.Context.MODE_PRIVATE).edit().putString("view_session", it).apply()
            }
    }
    LaunchedEffect(posts.getOrNull(currentPage)?.videoUrl, currentPage) {
        val url = posts.getOrNull(currentPage)?.videoUrl ?: return@LaunchedEffect
        kotlinx.coroutines.delay(1200)
        val counted = SupabaseApi.recordView(context, url, sessionKey) ?: return@LaunchedEffect
        state.setViews(url, counted)
    }
    // The page the viewer paused. It only applies to that page, so every other page starts playing.
    var pausedPage by remember { mutableIntStateOf(-1) }
    val paused = pausedPage == currentPage
    var foreground by remember { mutableStateOf(true) }
    var playbackError by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        pool.onError = { playbackError = true }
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
    // Plays the current page and warms only the next clip after the first frame.
    LaunchedEffect(posts, currentPage, foreground, paused) {
        playbackError = false
        pool.sync({ posts.getOrNull(it)?.videoUrl }, currentPage, feedShouldPlay(foreground, paused))
        state.player = if (posts.getOrNull(currentPage)?.videoUrl != null) pool.playerFor(currentPage) else null
    }
    var menuFor by remember { mutableStateOf<FeedPost?>(null) }
    var scrubbing by remember { mutableStateOf(false) }
    val chromeAlpha by animateFloatAsState(if (scrubbing) 0f else 1f, tween(OrbitMotion.COMPONENT_MS), label = "feedChrome")
    LaunchedEffect(currentPage) { scrubbing = false }
    val haptic = LocalHapticFeedback.current
    menuFor?.let { post ->
        PostMenu(context, post.videoUrl, post.id, post.handle, state, onHide = { pausedPage = -1; state.posts = state.posts.filter { it.key != post.key } }) { menuFor = null }
    }
    VerticalPager(
        state = pagerState,
        modifier = modifier.fillMaxSize(),
        pageSpacing = 0.dp,
        userScrollEnabled = state.commentsFor == null,
        beyondViewportPageCount = 1
    ) { page ->
        val p = posts[page]
        val inWindow = page == currentPage || page == currentPage + 1
        val hearts = remember(p.key) { mutableStateListOf<HeartBurst>() }
        Box(
            // Full width, with all four corners rounded so the video meets the Void dock on a curve.
            Modifier.fillMaxSize()
                .clip(RoundedCornerShape(28.dp))
                .background(Ink)
                .pointerInput(p.key, page == currentPage) {
                    detectTapGestures(
                        // Tap = play/pause, double-tap = like (never unlike), hold = options.
                        onTap = {
                            if (page == currentPage && p.videoUrl != null) pausedPage = if (pausedPage == page) -1 else page
                        },
                        onDoubleTap = { offset ->
                            if (Auth.email(context) == null) {
                                state.promptSignIn("Sign in to like videos")
                                return@detectTapGestures
                            }
                            if (p.key !in state.likedPosts) {
                                state.likedPosts.add(p.key)
                                state.bumpLikes(p.key, 1)
                            }
                            hearts.add(
                                HeartBurst(
                                    id = System.nanoTime(),
                                    x = offset.x,
                                    y = offset.y,
                                    rotation = Random.nextFloat() * 36f - 18f
                                )
                            )
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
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
                        Modifier.size(76.dp).graphicsLayer { alpha = chromeAlpha }
                            .clip(CircleShape).background(OrbitVoid.copy(alpha = .45f)),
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
                    .graphicsLayer { alpha = chromeAlpha }
                    .background(Brush.verticalGradient(listOf(Color.Transparent, OrbitVoid.copy(alpha = .75f))))
            )
            Column(
                Modifier.align(Alignment.BottomStart)
                    .graphicsLayer { alpha = chromeAlpha }
                    .padding(start = 18.dp, end = 72.dp, top = 14.dp, bottom = 24.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            p.handle, color = White, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false).noRippleClickable {
                                state.openProfile(p.handle, deviceHandle(context))
                            }
                        )
                        if (p.verified) {
                            Spacer(Modifier.width(6.dp))
                            Icon(Icons.Filled.Verified, "Verified", tint = White, modifier = Modifier.size(17.dp))
                        }
                        if (p.viewCount > 0 || (p.views.isNotBlank() && p.views != "0")) {
                            Spacer(Modifier.width(8.dp))
                            val viewsLabel = if (p.viewCount > 0) SupabaseApi.compact(p.viewCount) else p.views
                            Text(
                                if (viewsLabel == "1") "1 view" else "$viewsLabel views",
                                color = White.copy(alpha = .8f), fontSize = 12.sp
                            )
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
                        modifier = Modifier.noRippleClickable { expanded = !expanded }.padding(vertical = 2.dp)
                    )
                }
            }
            ActionRow(
                state, p,
                Modifier.align(Alignment.BottomEnd).graphicsLayer { alpha = chromeAlpha }
                    .padding(end = 14.dp, bottom = 24.dp)
            )
            if (p.status != "published") {
                Text(
                    when (p.status) {
                        "draft" -> "Draft"
                        "processing" -> "Processing"
                        "removed" -> "Removed from public"
                        else -> p.status.replaceFirstChar { it.uppercase() }
                    },
                    color = White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.align(Alignment.TopStart).padding(start = 16.dp, top = 108.dp)
                        .clip(RoundedCornerShape(12.dp)).background(OrbitVoid.copy(alpha = .55f))
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
            if (p.videoUrl != null && page == currentPage) {
                SeekBar(
                    pool.playerFor(page),
                    Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp, vertical = 6.dp),
                    paused = paused && page == currentPage,
                    onDragging = { scrubbing = it }
                )
            }
            if (playbackError && page == currentPage) {
                Column(
                    Modifier.align(Alignment.Center)
                        .clip(RoundedCornerShape(16.dp))
                        .background(OrbitVoid.copy(alpha = .72f))
                        .padding(horizontal = 22.dp, vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("Couldn't load video", color = White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "Retry",
                        color = OrbitVoid,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(OrbitBone)
                            .noRippleClickable {
                                val url = p.videoUrl ?: return@noRippleClickable
                                playbackError = false
                                pool.retry(url)
                            }
                            .padding(horizontal = 18.dp, vertical = 8.dp)
                    )
                }
            }
            Box(Modifier.fillMaxSize()) {
                hearts.forEach { burst ->
                    key(burst.id) {
                        DoubleTapHeart(burst) { hearts.removeAll { it.id == burst.id } }
                    }
                }
            }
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
        val mine = post.handle == deviceHandle(context)
        val following = post.handle in state.following
        // One-way Follow. Friendship is mutual and lives on the Friends tab.
        Box(
            Modifier.size(width = 46.dp, height = 55.dp).noRippleClickable(
                onClickLabel = "Open ${post.handle}"
            ) {
                state.openProfile(post.handle, deviceHandle(context))
            }
        ) {
            Box(
                Modifier.size(46.dp).clip(CircleShape).background(OrbitVoid.copy(alpha = .45f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    post.handle.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?",
                    color = White, fontSize = 17.sp, fontWeight = FontWeight.Bold
                )
                AvatarPhoto(post.handle, Modifier.fillMaxSize().clip(CircleShape))
            }
            if (!mine) Box(
                Modifier.align(Alignment.BottomCenter).size(20.dp).clip(CircleShape).background(Accent)
                    .noRippleClickable(
                        onClickLabel = if (following) "Unfollow ${post.handle}" else "Follow ${post.handle}"
                    ) {
                        if (Auth.email(context) == null) {
                            state.promptSignIn("Sign in to follow people")
                            return@noRippleClickable
                        }
                        val next = !following
                        if (next) state.following.add(post.handle) else state.following.remove(post.handle)
                        Notice.show(if (next) "Following ${post.handle}" else "Unfollowed ${post.handle}")
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(if (following) Ph.CheckBold else Ph.PlusBold, null, tint = OnAccent, modifier = Modifier.size(12.dp))
            }
        }
        DockAction(
            icon = Ph.HeartBold,
            label = if (post.likeCount > 0 || post.likes != "0") {
                if (post.likeCount > 0) SupabaseApi.compact(post.likeCount) else post.likes
            } else post.likes,
            tint = White,
            active = liked,
            fillIcon = Ph.HeartFill,
            activeTint = orbitLikeIconTint(true)
        ) {
            if (Auth.email(context) == null) {
                state.promptSignIn("Sign in to like videos")
                return@DockAction
            }
            if (liked) {
                state.likedPosts.remove(post.key)
                state.bumpLikes(post.key, -1)
            } else {
                state.likedPosts.add(post.key)
                state.bumpLikes(post.key, 1)
            }
        }
        val count = state.commentCounts[post.key]?.let { SupabaseApi.compact(it) } ?: post.comments
        DockAction(Ph.ChatCircleBold, count, White) { state.commentsFor = post }
        DockAction(Ph.PaperPlaneTiltBold, "", White) {
            if (MediaAccess.isPrivate(post.videoUrl)) {
                Notice.show("This video isn't public, so a link wouldn't open")
                return@DockAction
            }
            val text = listOfNotNull(
                post.description.takeIf { it.isNotBlank() }, MediaAccess.shareable(post.videoUrl), "On Orbit, by ${post.handle}"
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
            fillIcon = Ph.BookmarkSimpleFill,
            activeTint = orbitSaveIconTint(true)
        ) {
            if (Auth.email(context) == null) {
                state.promptSignIn("Sign in to save videos")
                return@DockAction
            }
            if (saved) state.savedPosts.remove(post.key) else state.savedPosts.add(post.key)
            Notice.show(if (saved) "Removed from saved" else "Saved")
        }
    }
}

/**
 * One action in the right-hand column. Like and save fill solid when they are on, with a short
 * spring bounce. The outline stays crisp white when they are off.
 */
@Composable
private fun DockAction(
    icon: ImageVector,
    label: String,
    tint: Color,
    active: Boolean = false,
    fillIcon: ImageVector? = null,
    activeTint: Color = tint,
    onClick: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val bounce = remember { Animatable(1f) }
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(if (pressed) OrbitMotion.PRESS_SCALE else 1f, label = "dockPress")
    var seen by remember { mutableStateOf(false) }
    LaunchedEffect(active) {
        if (!seen) { seen = true; return@LaunchedEffect }
        bounce.snapTo(1f)
        bounce.animateTo(1.06f, tween(OrbitMotion.MICRO_MS))
        bounce.animateTo(1f, tween(OrbitMotion.MICRO_MS))
    }
    val shown = if (active && fillIcon != null) fillIcon else icon
    val shownTint = if (active && fillIcon != null) activeTint else tint
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable(
            interactionSource = interaction,
            indication = null
        ) {
            if (fillIcon != null && !active) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onClick()
        }
    ) {
        Box(
            Modifier.size(34.dp).graphicsLayer {
                val s = bounce.value * pressScale
                scaleX = s
                scaleY = s
            },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                shown,
                label.ifBlank { if (icon == Ph.PaperPlaneTiltBold) "Share" else "Save" },
                tint = shownTint,
                modifier = Modifier.size(30.dp)
            )
        }
        if (label.isNotBlank()) {
            Spacer(Modifier.height(3.dp))
            Text(label, color = White, fontSize = 13.sp, fontWeight = if (active) FontWeight.ExtraBold else FontWeight.SemiBold, style = OrbitType.tabular)
        }
    }
}

private data class HeartBurst(val id: Long, val x: Float, val y: Float, val rotation: Float)

/** A coral heart that pops at the double-tap point, then drifts up and fades. */
@Composable
private fun BoxScope.DoubleTapHeart(burst: HeartBurst, onDone: () -> Unit) {
    val scale = remember { Animatable(0f) }
    val alpha = remember { Animatable(1f) }
    val drift = remember { Animatable(0f) }
    val ring = remember { Animatable(0f) }
    LaunchedEffect(burst.id) {
        ring.animateTo(1f, tween(420, easing = FastOutSlowInEasing))
    }
    LaunchedEffect(burst.id) {
        scale.animateTo(1.25f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow))
        scale.animateTo(1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow))
        kotlinx.coroutines.delay(160)
        coroutineScope {
            launch { drift.animateTo(-42f, tween(360, easing = FastOutSlowInEasing)) }
            launch { scale.animateTo(1.42f, tween(360, easing = FastOutSlowInEasing)) }
            alpha.animateTo(0f, tween(360, easing = FastOutSlowInEasing))
        }
        onDone()
    }
    Box(
        Modifier
            .align(Alignment.TopStart)
            .offset {
                IntOffset(
                    (burst.x - 48.dp.toPx()).roundToInt(),
                    (burst.y - 48.dp.toPx() + drift.value).roundToInt()
                )
            }
            .size(96.dp)
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                rotationZ = burst.rotation
                this.alpha = alpha.value
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(LikeFill.copy(alpha = .38f), Color.Transparent),
                    radius = size.minDimension * .48f
                )
            )
            val t = ring.value
            if (t < 1f) {
                drawCircle(
                    color = LikeFill.copy(alpha = .7f * (1f - t)),
                    radius = size.minDimension * (.16f + .38f * t),
                    style = Stroke(width = 3.dp.toPx() * (1f - .35f * t))
                )
                repeat(7) { i ->
                    val a = Math.toRadians((-90.0 + i * (360.0 / 7.0)))
                    val r = size.minDimension * (.18f + .40f * t)
                    drawCircle(
                        color = OrbitBone.copy(alpha = .85f * (1f - t)),
                        radius = 3.2.dp.toPx() * (1f - .4f * t),
                        center = Offset(
                            center.x + (r * cos(a)).toFloat(),
                            center.y + (r * sin(a)).toFloat()
                        )
                    )
                }
            }
        }
        Icon(Ph.HeartFill, null, tint = LikeFill, modifier = Modifier.size(78.dp))
    }
}

/** "Add to orbit" until the creator is in a ring; then it shows which ring and reopens the picker. */
@Composable
private fun OrbitChip(ring: Int?, onClick: () -> Unit) {
    val inOrbit = ring != null
    Row(
        Modifier.clip(RoundedCornerShape(20.dp))
            .border(1.dp, OrbitTheme.colors.accent.copy(alpha = .8f), RoundedCornerShape(20.dp))
            .noRippleClickable(onClick = onClick)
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
private fun YourOrbitPrivacyChip(modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(RoundedCornerShape(20.dp))
            .background(OrbitVoid.copy(alpha = .45f))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Outlined.Lock, null, tint = White.copy(alpha = .9f), modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            "Your Orbit · Only you can see this collection",
            color = White.copy(alpha = .9f),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun YourOrbitSignedOut(onSignIn: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Icons.Outlined.Lock, null, tint = Accent, modifier = Modifier.size(42.dp))
        Spacer(Modifier.height(14.dp))
        Text("Sign in to view Your Orbit", color = White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(
            "Your Orbit is your private collection of videos you published. Only you can see it.",
            color = Muted, fontSize = 14.sp, textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp, bottom = 18.dp)
        )
        Button(onClick = onSignIn, colors = accentButtonColors(), shape = ButtonShape) { Text("Log in") }
    }
}

@Composable
private fun EmptyYourOrbit(state: OrbitState, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(Ph.PlanetBold, null, tint = Accent, modifier = Modifier.size(42.dp))
        Spacer(Modifier.height(14.dp))
        Text("Nothing published yet", color = White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(
            "Videos you publish appear here privately, and go live in Discover for everyone else.",
            color = Muted, fontSize = 14.sp, textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp)
        )
        Spacer(Modifier.height(22.dp))
        Button(onClick = { state.createOpen = true }, colors = accentButtonColors(), shape = ButtonShape) { Text("Create a video") }
    }
}

@Composable
private fun HomeHeader(state: OrbitState, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().height(56.dp).padding(horizontal = 22.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Inner row so the wordmark and tabs stay centred in the header.
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            OrbitWordmark(height = 28.dp, onDark = true)
            Spacer(Modifier.width(22.dp))
            Row(
                Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                feedFilters.forEachIndexed { i, label -> FeedTab(label, state.feed == i) { state.feed = i } }
            }
        }
        Icon(
            Ph.MagnifyingGlassBold, "Search", tint = White,
            modifier = Modifier.size(NavIconSize).noRippleClickable { state.searchOpen = true }
        )
    }
}

@Composable
private fun LivePresenceTicker(state: OrbitState) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        while (true) {
            runCatching { LiveRepository.fetchLiveStreams(context) }.getOrNull()?.let { state.liveCatalog = it }
            // Finishes ending a live that a crash or a lost signal left open.
            if (state.liveRoom == null && !state.liveStudioOpen) runCatching { LiveHosting.endLeftover(context) }
            kotlinx.coroutines.delay(5000)
        }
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
            shadow = androidx.compose.ui.graphics.Shadow(OrbitVoid.copy(alpha = .55f), Offset(0f, 2f), 6f)
        ),
        modifier = Modifier.noRippleClickable(onClick = onClick).padding(vertical = 12.dp)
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
            LOAD_FAILED -> ErrorState(
                "Can't load videos",
                "Check your connection and try again.",
                ink = White,
                mute = Muted
            ) { state.reload() }
            LOAD_READY -> EmptyState(
                "No videos yet",
                "Tap Create to post the first original video.",
                action = "Create a video",
                onAction = { state.createOpen = true },
                ink = White,
                mute = Muted
            )
            else -> FeedLoadingState(Modifier.fillMaxSize())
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
    Row(Modifier.fillMaxWidth().noRippleClickable(onClick = onClick).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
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
    OrbitSearchScreen(state)
}

/** A plain circle with the person's photo, or the first letter of the handle. */
@Composable
private fun Avatar(handle: String, size: Int) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(OrbitTheme.colors.bg),
        contentAlignment = Alignment.Center
    ) {
        Text(handle.firstOrNull()?.uppercase() ?: "?", color = OrbitTheme.colors.ink, fontSize = (size * .4f).sp, fontWeight = FontWeight.Bold)
        AvatarPhoto(handle, Modifier.fillMaxSize().clip(CircleShape))
    }
}

@Composable
private fun BottomBar(state: OrbitState, modifier: Modifier = Modifier) {
    val onVideo = state.tab == 0 || state.tab == 1
    val barBg = if (onVideo || OrbitTheme.colors.isDark) OrbitVoid else OrbitBone
    val barInk = if (onVideo || OrbitTheme.colors.isDark) OrbitBone else OrbitVoid
    Column(modifier.fillMaxWidth().wrapContentHeight().background(barBg)) {
        // Pin the row height so a child cannot expand the bar and collapse the feed.
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().height(OrbitNav.BAR_CONTENT_DP.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val indicator = barInk
            NavItem(Ph.HouseFill, Ph.HouseBold, "Home", state.tab == 0, Modifier.weight(1f), indicator = indicator) { state.tab = 0 }
            NavItem(Ph.UsersFill, Ph.UsersBold, "Friends", state.tab == 1, Modifier.weight(1f), indicator = indicator) { state.tab = 1 }
            CreateNavItem(Modifier.weight(1f)) { state.createOpen = true }
            NavItem(Ph.EnvelopeSimpleFill, Ph.EnvelopeSimpleBold, "Inbox", state.tab == 2, Modifier.weight(1f), badge = if (Auth.email(androidx.compose.ui.platform.LocalContext.current) != null) state.unread else 0, indicator = indicator) {
                state.tab = 2
            }
            NavItem(Ph.UserFill, Ph.UserBold, "You", state.tab == 3, Modifier.weight(1f), indicator = indicator) { state.tab = 3 }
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
    indicator: Color = OrbitTheme.colors.ink,
    onClick: () -> Unit
) {
    val tint = indicator
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) OrbitMotion.PRESS_SCALE else 1f, label = "navScale")
    Column(
        modifier
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            )
            .padding(vertical = 4.dp)
            .semantics { contentDescription = label },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.graphicsLayer { scaleX = scale; scaleY = scale }) {
            val navIcon: @Composable () -> Unit = {
                Icon(
                    if (selected) selectedIcon else icon,
                    contentDescription = label,
                    tint = tint,
                    modifier = Modifier.size(OrbitNav.ICON_DP.dp)
                )
            }
            if (badge > 0) {
                // BadgedBox measures the badge inside the icon slot so an ancestor clip cannot cut it off.
                BadgedBox(
                    badge = {
                        Box(
                            Modifier.defaultMinSize(minWidth = 16.dp, minHeight = 16.dp)
                                .clip(CircleShape)
                                .background(indicator),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                if (badge > 9) "9+" else "$badge",
                                color = if (indicator == OrbitBone) OrbitVoid else OrbitBone,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                style = OrbitType.tabular,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                        }
                    }
                ) { navIcon() }
            } else navIcon()
        }
        Spacer(Modifier.height(OrbitNav.ICON_LABEL_GAP_DP.dp))
        Text(
            label,
            color = tint,
            fontSize = OrbitNav.LABEL_SP.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false
        )
    }
}

/**
 * Orbit Ring Create. Dark mode keeps the Signal ring, Bone disc, Void plus, and Signal
 * satellite. Light mode draws a Void badge with an inset Signal ring and Bone plus so
 * the control stays high-contrast on Bone bars. Layout stays [OrbitNav.CREATE_RING_DP]
 * so the bar height and alignment do not change.
 */
@Composable
private fun CreateNavItem(
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val spec = orbitCreateButtonSpec(OrbitTheme.colors.isDark)
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) OrbitMotion.PRESS_SCALE else 1f, label = "createPress")
    Box(
        modifier
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .semantics { contentDescription = OrbitNav.CREATE_CONTENT_DESCRIPTION },
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.size(OrbitNav.CREATE_RING_DP.dp).graphicsLayer { scaleX = scale; scaleY = scale },
            contentAlignment = Alignment.Center
        ) {
            Canvas(Modifier.requiredSize(OrbitNav.CREATE_CANVAS_DP.dp)) {
                val stroke = OrbitNav.CREATE_RING_STROKE_DP.dp.toPx()
                val plus = OrbitNav.CREATE_PLUS_DP.dp.toPx()
                val plusStroke = OrbitNav.CREATE_PLUS_STROKE_DP.dp.toPx()
                if (spec.dark) {
                    val ringRadius = (OrbitNav.CREATE_RING_DP.dp.toPx() - stroke) / 2f
                    val discRadius = OrbitNav.CREATE_DISC_DP.dp.toPx() / 2f
                    val (satDx, satDy) = orbitCreateSatelliteOffset(ringRadius)
                    val satellite = Offset(center.x + satDx, center.y + satDy)

                    drawCircle(color = spec.ring, radius = ringRadius, style = Stroke(width = stroke))
                    drawCircle(color = spec.disc ?: OrbitBone, radius = discRadius)
                    drawLine(
                        color = spec.plus,
                        start = Offset(center.x - plus / 2f, center.y),
                        end = Offset(center.x + plus / 2f, center.y),
                        strokeWidth = plusStroke,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = spec.plus,
                        start = Offset(center.x, center.y - plus / 2f),
                        end = Offset(center.x, center.y + plus / 2f),
                        strokeWidth = plusStroke,
                        cap = StrokeCap.Round
                    )
                    drawCircle(
                        color = spec.halo,
                        radius = OrbitNav.CREATE_SATELLITE_HALO_DP.dp.toPx(),
                        center = satellite
                    )
                    drawCircle(
                        color = spec.satellite,
                        radius = OrbitNav.CREATE_SATELLITE_DOT_DP.dp.toPx(),
                        center = satellite
                    )
                } else {
                    val badgeRadius = OrbitNav.CREATE_LIGHT_BADGE_DP.dp.toPx() / 2f
                    val ringRadius = orbitCreateLightRingRadius(OrbitNav.CREATE_LIGHT_BADGE_DP.dp.toPx())
                    val (satDx, satDy) = orbitCreateSatelliteOffset(ringRadius)
                    val satellite = Offset(center.x + satDx, center.y + satDy)

                    drawCircle(color = spec.badge ?: OrbitVoid, radius = badgeRadius)
                    drawCircle(color = spec.ring, radius = ringRadius, style = Stroke(width = stroke))
                    drawLine(
                        color = spec.plus,
                        start = Offset(center.x - plus / 2f, center.y),
                        end = Offset(center.x + plus / 2f, center.y),
                        strokeWidth = plusStroke,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = spec.plus,
                        start = Offset(center.x, center.y - plus / 2f),
                        end = Offset(center.x, center.y + plus / 2f),
                        strokeWidth = plusStroke,
                        cap = StrokeCap.Round
                    )
                    drawCircle(
                        color = spec.halo,
                        radius = OrbitNav.CREATE_SATELLITE_HALO_DP.dp.toPx(),
                        center = satellite
                    )
                    drawCircle(
                        color = spec.satellite,
                        radius = OrbitNav.CREATE_SATELLITE_DOT_DP.dp.toPx(),
                        center = satellite
                    )
                }
            }
        }
    }
}
