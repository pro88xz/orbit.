package com.devbangs.orbit

import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.isCtrlPressed
import android.os.Bundle
import androidx.compose.ui.platform.LocalContext
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlin.random.Random
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import kotlin.math.cos
import kotlin.math.sin

private val Ink = OrbitVoid
private val Muted = OrbitBone.copy(alpha = OrbitAlpha.muted)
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
        Comfort.load(this)
        Net.watch(this)
        Alerts.load(this)
        Ages.load(this)
        if (savedInstanceState == null) follow(intent)
        // Finished videos and added sounds left by a run that was cut short. Only once, as Orbit starts: later on, this
        // screen can open again while one of them is in use.
        if (!tidied) {
            tidied = true
            Thread { VideoMaker.clear(applicationContext); AddedSounds.clearUnused(applicationContext) }.start()
        }
        setContent {
            CompositionLocalProvider(LocalOrbitWindow provides rememberOrbitWindow(), LocalCommentStage provides remember { CommentStage() }) {
                OrbitApp()
                SavedCopies.Host()
                Notice.Host()
            }
        }
    }

    /** This window's own state. A second window of Orbit has another. */
    internal var state: OrbitState? = null

    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent): Boolean =
        state?.let { OrbitKeys.press(this, it, keyCode, event) } == true || super.onKeyDown(keyCode, event)

    override fun onProvideKeyboardShortcuts(data: MutableList<android.view.KeyboardShortcutGroup>, menu: android.view.Menu?, deviceId: Int) {
        super.onProvideKeyboardShortcuts(data, menu, deviceId)
        data += OrbitKeys.help()
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        follow(intent)
    }

    /** Remembers where a tapped alert leads, once. Rebuilding this screen later must not go there again. */
    private fun follow(from: android.content.Intent?) {
        Alerts.tapped = Alerts.from(from) ?: return
        intent = android.content.Intent(this, MainActivity::class.java)
    }

    override fun onStart() {
        super.onStart()
        Alerts.inFront = true
    }

    override fun onStop() {
        Alerts.inFront = false
        super.onStop()
    }

    private companion object {
        var tidied = false
    }
}

/** Goes where a tapped alert leads. */
private suspend fun followAlert(context: android.content.Context, state: OrbitState, alert: Alert) {
    // It was meant for an account that has since logged out here.
    if (alert.to != Session.userId(context)) return
    if (state.busy) { Notice.show(if (alert.kind == AlertKind.Live) "${alert.actor} is live" else "It's waiting in your Inbox"); return }
    when (alert.kind) {
        AlertKind.Message -> { state.clearTheWay(); state.tab = 2; state.pendingChatHandle = alert.actor }
        AlertKind.Comment -> {
            val post = SupabaseApi.fetchPostsById(context, listOf(alert.post!!))[alert.post]
            state.clearTheWay()
            if (post == null) { state.tab = 2; return }
            state.startKey = post.key
            state.profilePlayerKey = post.key
            state.profilePlayerPosts = listOf(post)
            state.commentsFor = post
        }
        AlertKind.Live -> {
            val stream = LiveRepository.fetchStream(context, alert.stream!!)
            state.clearTheWay()
            if (stream?.live == true) {
                state.liveCatalog = (listOf(stream) + state.liveCatalog).distinctBy { it.id }
                state.liveAsHost = false
                state.liveRoom = stream
            } else {
                state.liveDiscoveryOpen = true
                Notice.show("That live has ended")
            }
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
    val id: String? = null,
    val views: String = "0",
    val authorId: String? = null,
    /** draft, processing, published, or removed. Public feeds only show published. */
    val status: String = "published",
    val likeCount: Int = 0,
    val saveCount: Int = 0,
    /** How many people passed it on, counted by the server. */
    val shareCount: Int = 0,
    val viewCount: Int = 0,
    val width: Int = 0,
    val height: Int = 0,
    /** public, friends, or orbit for only the author. */
    val visibility: String = "public",
    /** Taken down by a reviewer. Only its author still sees it. */
    val removedByOrbit: Boolean = false,
    /** The moment of the video to show before it plays. Null is its opening. */
    val coverMs: Int? = null,
    /** What is said, for people to read or switch off. */
    val captions: List<CaptionLine> = emptyList(),
    /** What it is about, as its maker said. See [Topic]. */
    val topic: String? = null,
    /** Marked by its maker as made with AI. */
    val aiMade: Boolean = false,
    /** Why Discover picked it. See [Why]. */
    val reason: String? = null,
    /** When it was posted, as the server writes it. */
    val createdAt: String = "",
    /** Somebody promoted this one, and it came here because of that. Always marked. See [Launches]. */
    val launchId: String? = null,
    val launchGoal: LaunchGoal = LaunchGoal.Views,
) {
    /** Stable identity of one post, so a creator with several posts keeps separate like/save state. */
    val key: String get() = videoUrl ?: "$handle|$title"
}

private const val LOAD_LOADING = 0
private const val LOAD_FAILED = 1
private const val LOAD_READY = 2

/** Open the feed on one specific video (used by the profile grid). */
internal fun OrbitState.openInFeed(post: FeedPost) {
    // Discover holds a page at a time, so a video opened by name is often not in it yet.
    if (posts.none { it.key == post.key }) posts = listOf(post.copy(reason = "opened")) + posts
    startKey = post.key
    discover.at = post.key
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
    var startKey by mutableStateOf<String?>(null)
    internal val discover = DiscoverState()
    internal val discovering: Boolean get() = feed == FEED_DISCOVER
    /** Light / Dark / System, chosen in Settings and kept on this phone. */
    var themeMode by mutableStateOf(ThemeMode.System)
    var searchOpen by mutableStateOf(false)
    var authOpen by mutableStateOf(false)
    /** The full-screen profile editor hides the bottom bar. */
    var editingProfile by mutableStateOf(false)
    /** True while the profile cover sits under the status bar, so its icons stay light. */
    var coverUnderStatus by mutableStateOf(false)
    var settingsOpen by mutableStateOf(false)
    var createOpen by mutableStateOf(false)
    var liveDiscoveryOpen by mutableStateOf(false)
    var liveStudioOpen by mutableStateOf(false)
    var liveRoom by mutableStateOf<LiveStream?>(null)
    var liveAsHost by mutableStateOf(false)
    var liveCatalog by mutableStateOf<List<LiveStream>>(emptyList())
    /** False without a connection. The list is then old news, and nobody should be sent to a live they can't join. */
    var livesReachable by mutableStateOf(true)
    internal var liveHostDraft by mutableStateOf(LiveStudioDraft())
    /** A live this phone was hosting when Orbit stopped. It is still on, and waits for its host. */
    var liveLeft by mutableStateOf<LiveStream?>(null)
    /** Video chosen from the gallery and waiting on the "New video" screen. */
    var pickedVideo by mutableStateOf<android.net.Uri?>(null)
    /** The post whose comments are open, and this session's comments per post. */
    var commentsFor by mutableStateOf<FeedPost?>(null)
    /** The feed on screen, for a keyboard and the small window. Null when nothing is playing. */
    internal var controls by mutableStateOf<FeedControls?>(null)
    /** Orbit is the small window that floats over other apps. Only the video shows. */
    var floating by mutableStateOf(false)
    /** What the small window needs to know while a live is open. */
    internal var liveFloat by mutableStateOf<LiveFloat?>(null)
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
    /** The last try didn't reach Orbit, which is not the same as nobody posting nearby. */
    var nearbyFailed by mutableStateOf(false)
    var pendingChatHandle by mutableStateOf<String?>(null)
    /** The list of drafts, opened from the camera. */
    var draftsOpen by mutableStateOf(false)
    /** The draft on the "New video" screen, if that is where it came from. */
    internal var openDraft by mutableStateOf<Draft?>(null)
    /** What was changed about the picked video, and whether the editor is showing or the screen that posts it. */
    internal var edit by mutableStateOf(VideoEdit())
    var editing by mutableStateOf(false)
    /** Kept here so stepping back into the editor doesn't lose the caption. */
    var postCaption by mutableStateOf("")
    var postVisibility by mutableStateOf("public")
    var postTopic by mutableStateOf<String?>(null)
    var postAiMade by mutableStateOf(false)

    /** The words behind the picked video, when it is a text post, and whether they are being written now. */
    internal var words by mutableStateOf<TextPost?>(null)
    var writingPost by mutableStateOf(false)
    /** Writing captions for the picked video, or for one that is already posted. */
    var captionsOpen by mutableStateOf(false)
    var captioning by mutableStateOf<FeedPost?>(null)
    /** The clips behind the picked video, when it was put together from several, and whether that screen is open. */
    internal var layout by mutableStateOf<ClipLayout?>(null)
    var layoutOpen by mutableStateOf(false)
    /** The picked video, when Orbit made it here from words or clips. */
    private var ownFile: java.io.File? = null

    private fun forgetOwn() {
        ownFile?.delete()
        ownFile = null
        words = null
        writingPost = false
        layout = null
        layoutOpen = false
        captionsOpen = false
    }

    /** Words that became a video go straight to the screen that posts it. A sound or look added earlier stays. */
    internal fun useWords(post: TextPost, video: java.io.File) {
        val old = ownFile
        edit = if (words == null) VideoEdit() else edit.copy(startMs = 0L, endMs = 0L)
        words = post
        ownFile = video
        pickedVideo = android.net.Uri.fromFile(video)
        editing = false
        writingPost = false
        old?.delete()
    }

    /** Clips that became one video open in the editor, like any other video. */
    internal fun useLayout(from: ClipLayout, video: java.io.File) {
        val old = ownFile
        // Words and looks added earlier stay. Times that belonged to the last version don't.
        edit = if (layout == null) VideoEdit() else edit.copy(startMs = 0L, endMs = 0L, coverMs = null, captions = emptyList(), texts = edit.texts.filter { !it.timed })
        layout = from
        ownFile = video
        pickedVideo = android.net.Uri.fromFile(video)
        editing = true
        layoutOpen = false
        old?.delete()
    }

    /** One step back from the screen that posts a video. */
    fun backFromPost() {
        when {
            openDraft != null -> dropPicked()
            words != null -> writingPost = true
            else -> editing = true
        }
    }

    /** A new video from the camera or the gallery starts in the editor. */
    fun startEditing(uri: android.net.Uri) {
        forgetOwn()
        edit = VideoEdit()
        editing = true
        pickedVideo = uri
    }

    /** A draft opens where it was saved, ready to post, with its changes in place. */
    internal fun openDraft(draft: Draft, uri: android.net.Uri) {
        forgetOwn()
        openDraft = draft
        words = draft.words
        edit = draft.edit
        editing = false
        postCaption = draft.caption
        postVisibility = draft.visibility
        postTopic = draft.topic
        postAiMade = draft.aiMade
        pickedVideo = uri
    }

    /** Back to the camera or the list of drafts. */
    fun dropPicked() {
        forgetOwn()
        pickedVideo = null
        openDraft = null
        edit = VideoEdit()
        editing = false
        postCaption = ""
        postVisibility = "public"
        postTopic = null
        postAiMade = false
    }
    /** Where someone is in Promote and how they got there, the last one on top. Empty when it is closed. */
    internal var promoting by mutableStateOf<List<PromoteAt>>(emptyList())
    internal var launchPlan by mutableStateOf(LaunchPlan())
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

    /** Hosting a live, or making something. An alert never pulls anyone out of these. */
    val busy: Boolean get() = (liveRoom != null && liveAsHost) || liveStudioOpen || editingProfile || captioning != null ||
        (createOpen && (pickedVideo != null || writingPost || layoutOpen))

    /** Closes whatever covers the tabs. */
    fun clearTheWay() {
        searchOpen = false; settingsOpen = false; followingListOpen = false; authOpen = false; liveDiscoveryOpen = false
        publicProfileHandle = null; profilePlayerPosts = emptyList(); commentsFor = null; reporting = null; promoting = emptyList()
        liveRoom = null
        discover.tuning = false; discover.whyFor = null; discover.aboutFor = null; discover.forgetting = false
        dropPicked(); draftsOpen = false; createOpen = false
    }

    /** Puts the server's new version of a post everywhere this one is shown. */
    fun replacePost(post: FeedPost) {
        mapPosts { if (it.id == post.id) post.cameLike(it) else it }
        profilePlayerPosts = profilePlayerPosts.map { if (it.id == post.id) post else it }
    }

    fun bumpSaves(key: String, delta: Int) = mapPosts { p -> if (p.key != key) p else p.copy(saveCount = (p.saveCount + delta).coerceAtLeast(0)) }

    fun setShares(id: String, count: Int) = mapPosts { p -> if (p.id != id) p else p.copy(shareCount = count.coerceAtLeast(0)) }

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
    val context = LocalContext.current
    // Where you were survives Android closing Orbit to make room for something else.
    var place by rememberSaveable { mutableIntStateOf(0) }
    val state = remember { OrbitState().also { it.scope = appScope; it.tab = place; (context as? MainActivity)?.state = it } }
    LaunchedEffect(Unit) { snapshotFlow { state.tab }.collect { place = it } }
    Windows.Floating(state)
    val heroVideo = rememberHeroVideo(state.posts)
    // Asked again when the connection returns, so nobody has to find a button to press.
    LaunchedEffect(state.reloadTick, Net.returns) {
        state.loadState = LOAD_LOADING
        // Last time's feed first. It shows at once, and it is all there is without a connection.
        if (state.posts.isEmpty()) {
            Discover.open(context)
            val kept = SupabaseApi.keptPosts(context).filter(Discover.choices::allows)
            if (kept.isNotEmpty()) {
                state.posts = if (Net.offline) withContext(Dispatchers.IO) { FeedOrder.playableFirst(kept) { FeedCache.holdsAll(context, it) } } else kept
                state.loadState = LOAD_READY
            }
        }
        try {
            val fresh = Discover.first(context, state)
            state.posts = FeedOrder.merge(state.posts, fresh, state.discover.at)
            state.loadState = LOAD_READY
            // Discover sends some videos and not all of them, so a watched one that is missing may still be there. Ask.
            val unsure = state.posts.mapNotNull { it.id } - fresh.mapNotNull { it.id }.toSet()
            SupabaseApi.stillThere(context, unsure)?.let { there -> state.posts = state.posts.filter { it.id !in unsure || it.id in there || it.key == state.discover.at } }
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
    LaunchedEffect(Net.returns) {
        if (Auth.email(context) == null || (state.orbitReady && state.likesReady && state.savesReady && state.followingReady)) return@LaunchedEffect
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
        if (!state.orbitReady) SupabaseApi.remoteOrbit(context)?.let { remote ->
            if (remote.isNotEmpty() || state.orbit.isEmpty()) {
                state.orbit.clear()
                state.orbit.putAll(remote)
            } else {
                state.orbit.forEach { (h, ring) -> SupabaseApi.setOrbit(context, h, ring, true) }
            }
            state.orbitReady = true
        }
        if (!state.likesReady) SupabaseApi.remoteLikes(context)?.let { remote ->
            // Whatever was tapped without a connection is still here, and goes to the server next.
            val wanted = Pending.merge(state.likedPosts.toSet(), prefs.getStringSet("liked_known", null), remote)
            prefs.edit().putStringSet("liked_known", remote).apply()
            state.likedPosts.clear()
            state.likedPosts.addAll(wanted)
            state.likesReady = true
        }
        if (!state.savesReady) SupabaseApi.remoteSaves(context)?.let { remote ->
            // Whatever was tapped without a connection is still here, and goes to the server next.
            val wanted = Pending.merge(state.savedPosts.toSet(), prefs.getStringSet("saved_known", null), remote)
            prefs.edit().putStringSet("saved_known", remote).apply()
            state.savedPosts.clear()
            state.savedPosts.addAll(wanted)
            state.savesReady = true
        }
        if (!state.followingReady) SupabaseApi.remoteFollowing(context)?.let { remote ->
            // Anything followed while this was loading stays.
            val early = state.following.toList()
            state.following.clear()
            state.following.addAll((remote + early).distinct())
            state.followingReady = true
        }
        SupabaseApi.unreadCounts(context)?.let { (n, m) -> state.unread = n + m }
    }
    LaunchedEffect(Unit) {
        snapshotFlow { state.orbit.toMap() to (state.orbitReady && !Net.offline) }.collectLatest { (orbit, ready) ->
            prefs.edit().putStringSet("members", orbit.map { "${it.value}|${it.key}" }.toSet()).apply()
            if (!ready || Auth.email(context) == null) return@collectLatest
            kotlinx.coroutines.delay(400)
            val remote = SupabaseApi.remoteOrbit(context) ?: return@collectLatest
            for ((h, ring) in orbit) if (remote[h] != ring) SupabaseApi.setOrbit(context, h, ring, true)
            for (h in remote.keys - orbit.keys) SupabaseApi.setOrbit(context, h, remote[h] ?: RING_OUTER, false)
        }
    }
    LaunchedEffect(Unit) {
        snapshotFlow { state.likedPosts.filter { it.startsWith("http") }.toSet() to (state.likesReady && !Net.offline) }.collectLatest { (likes, ready) ->
            if (!ready || Auth.email(context) == null) return@collectLatest
            kotlinx.coroutines.delay(400)
            val remote = SupabaseApi.remoteLikes(context) ?: return@collectLatest
            for (u in likes - remote) SupabaseApi.setLike(context, u, true)
            for (u in remote - likes) SupabaseApi.setLike(context, u, false)
            SupabaseApi.remoteLikes(context)?.let { prefs.edit().putStringSet("liked_known", it).apply() }
        }
    }
    LaunchedEffect(Unit) {
        snapshotFlow { state.savedPosts.filter { it.startsWith("http") }.toSet() to (state.savesReady && !Net.offline) }.collectLatest { (saves, ready) ->
            if (!ready || Auth.email(context) == null) return@collectLatest
            kotlinx.coroutines.delay(400)
            val remote = SupabaseApi.remoteSaves(context) ?: return@collectLatest
            for (u in saves - remote) SupabaseApi.setSave(context, u, true)
            for (u in remote - saves) SupabaseApi.setSave(context, u, false)
            SupabaseApi.remoteSaves(context)?.let { prefs.edit().putStringSet("saved_known", it).apply() }
        }
    }
    LaunchedEffect(Unit) {
        snapshotFlow { state.following.toSet() to (state.followingReady && !Net.offline) }.collectLatest { (following, ready) ->
            // Until the server's list has loaded, "following" is empty, and syncing it would unfollow everyone.
            if (!ready || Auth.email(context) == null) return@collectLatest
            kotlinx.coroutines.delay(400)
            val remote = SupabaseApi.remoteFollowing(context) ?: return@collectLatest
            followInTurn((following - remote).toList()) { SupabaseApi.setFollow(context, it, true) }?.let { (why, left) ->
                // Nobody may look followed when they aren't.
                state.following.removeAll(left)
                Notice.show(why)
            }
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
    // Only while Orbit is on screen, and less often on a bad connection. Asking all day cost data and battery.
    LaunchedEffect(Unit) {
        (context as ComponentActivity).repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                if (Auth.email(context) != null && !Net.offline) {
                    SafetySync.flush(context)
                    Discover.sync(context)
                    Gravity.flush(context)
                    SupabaseApi.unreadCounts(context)?.let { (n, m) -> state.unread = n + m }
                }
                kotlinx.coroutines.delay(Net.pause(8000))
            }
        }
    }
    LaunchedEffect(Unit) { Alerts.keepFresh(context) }
    var ageAsked by remember { mutableStateOf(Ages.known(context)) }
    LaunchedEffect(Unit) {
        launch { kotlinx.coroutines.delay(5000); ageAsked = true }
        Ages.check(context)
        ageAsked = true
    }
    LaunchedEffect(Alerts.tapped) {
        val alert = Alerts.tapped ?: return@LaunchedEffect
        followAlert(context, state, alert)
        Alerts.tapped = null
    }
    LivePresenceTicker(state)
    var showLaunch by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(1100)
        showLaunch = false
    }
    var onboarded by remember { mutableStateOf(prefs.getBoolean("onboarded", false)) }
    // Inbox and your profile need an account.
    val signedIn = Auth.email(context) != null
    val themedDark = resolveDark(state.themeMode)
    val frame = state.frameOf(state.openRoutes().first(), signedIn, themedDark)
    // Pages before the app itself are always Void, whatever is open underneath and whichever theme is on.
    val gate = showLaunch || !onboarded || (signedIn && (Ages.asking || Ages.tellTeen || (Ages.mine == null && !ageAsked))) || needsUsername(context)
    val bars = state.barShades(signedIn, themedDark, commentsBeside = orbitWindow.sidePanel, gate = gate)
    val activity = context as ComponentActivity
    DisposableEffect(bars) {
        activity.enableEdgeToEdge(
            statusBarStyle = if (bars.top) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = if (bars.bottom) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        )
        onDispose {}
    }
    state.liveLeft?.takeIf { state.liveRoom == null && !state.liveStudioOpen && onboarded && !showLaunch }?.let { live ->
        LiveLeftDialog(
            live,
            onBack = {
                state.liveLeft = null
                state.liveHostDraft = LiveSetup.read(context)
                state.liveAsHost = true
                state.liveRoom = live
            },
            onEnd = {
                state.liveLeft = null
                LiveHosting.ending(context, live.id)
                state.scope?.launch { LiveHosting.endLeftover(context) }
            }
        )
    }
    state.reporting?.let { target -> Themed(themedDark) { ReportSheet(state, target) { state.reporting = null } } }
    Themed(frame.dark || gate) {
        Surface(Modifier.fillMaxSize(), color = OrbitTheme.colors.bg, tonalElevation = 0.dp, shadowElevation = 0.dp) {
            if (showLaunch) {
                LaunchScreen()
                return@Surface
            }
            if (onboarded && signedIn) {
                val age = Ages.mine
                // A new sign-in waits a moment for the server, so the question isn't dropped on top of the feed.
                if (age == null && !Ages.asking && !ageAsked) { LaunchScreen(); return@Surface }
                if (age?.group == "child") {
                    ClosedAccountScreen(age, { Auth.signOut(context); activity.recreate() }, { Auth.forget(context); activity.recreate() })
                    return@Surface
                }
                if (Ages.asking) {
                    OrbitTheme(true) { AgeSteps({ Ages.tell(context, it) }, null, null, "Log out") { Auth.signOut(context); activity.recreate() } }
                    return@Surface
                }
                if (Ages.tellTeen) {
                    OrbitTheme(true) { TeenPage { Ages.tellTeen = false } }
                    return@Surface
                }
            }
            if (onboarded && needsUsername(activity)) {
                Box(Modifier.fillMaxSize().safeDrawingPadding()) { UsernameScreen { activity.recreate() } }
                return@Surface
            }
            if (!onboarded) {
                Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                    AuthScreen(heroVideo) { signedIn ->
                        prefs.edit().putBoolean("onboarded", true).apply()
                        onboarded = true
                        if (signedIn) activity.recreate()
                    }
                }
                return@Surface
            }
            OrbitShell(state, signedIn, themedDark) { route -> OrbitScreen(state, route, signedIn) }
            DiscoverSheets(state)
            if (state.authOpen) LoginSheet(onClose = { state.authOpen = false }) {
                state.authOpen = false
                activity.recreate()
            }
        }
    }
    // Over everything, because people read these before they have an account too.
}

/** The screen behind each route. */
@Composable
internal fun OrbitScreen(state: OrbitState, route: Route, signedIn: Boolean) {
    val context = LocalContext.current
    when (route) {
        is Route.Captioning -> PostedCaptionsScreen(state, route.post)
        is Route.LiveRoom -> LiveText { LiveRoomScreen(
            start = route.stream,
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
                // A reviewer goes back to the report they came from.
                state.liveDiscoveryOpen = !state.settingsOpen
            },
            onNeedSignIn = { state.promptSignIn("Sign in to join live") },
            onReport = { state.reporting = it },
            onBlock = { handle ->
                SafetySync.setBlocked(context, state, handle, true)
                state.posts = state.posts.filter { !it.handle.equals(handle, true) }
                state.liveCatalog = state.liveCatalog.filter { !it.hostHandle.equals(handle, true) }
                Notice.show("Blocked @$handle")
            },
            hostDraft = state.liveHostDraft, friends = state.friends.mapTo(HashSet()) { it.username },
            floating = state.floating, onFloat = { state.liveFloat = it }
        ) }
        Route.LiveStudio -> LiveText { LiveStudioScreen(
            onClose = { state.liveStudioOpen = false; state.liveDiscoveryOpen = true },
            onLive = { stream, draft ->
                state.liveStudioOpen = false
                state.liveAsHost = true
                state.liveHostDraft = draft
                state.liveRoom = stream
                state.liveCatalog = listOf(stream) + state.liveCatalog.filter { it.id != stream.id }
            }
        ) }
        Route.LiveHub -> LiveDiscoverySheet(
            streams = state.liveCatalog,
            signedIn = signedIn,
            mayHost = !Ages.limited,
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
        is Route.Player -> ProfilePlayerScreen(state, route.posts)
        is Route.Profile -> PublicProfileScreen(state, route.handle)
        Route.Search -> SearchScreen(state)
        Route.Settings -> SettingsScreen(state)
        Route.Create -> CreateFlow(state)
        Route.Following -> FollowingListScreen(state)
        Route.Promote -> PromoteScreen(state)
        is Route.Tab -> when (route.index) {
            0 -> HomeScreen(state)
            1 -> if (signedIn) FriendsScreen(state) else SignedOutScreen("Friends", "Connect with friends to view their posts", Ph.UsersBold) { state.authOpen = true }
            2 -> if (signedIn) InboxScreen(state) else SignedOutScreen("Inbox", "Log in to see your messages and activity.", Ph.EnvelopeSimpleBold) { state.authOpen = true }
            else -> if (signedIn) ProfileScreen(state) else SignedOutScreen("Profile", "Log in to see your profile and videos.", Ph.UserBold) { state.authOpen = true }
        }
    }
}

// ───────────────────────────── Feed ─────────────────────────────

private const val FEED_ORBIT = 0
private const val FEED_NEARBY = 1
private const val FEED_DISCOVER = 2

@Composable
internal fun HomeScreen(state: OrbitState) {
    val context = LocalContext.current
    val signedIn = Auth.email(context) != null
    val shown = when (state.feed) {
        FEED_ORBIT -> state.yourOrbitPosts
        FEED_NEARBY -> state.nearbyPosts
        else -> state.posts.filter { it.status == "published" }
    }.filter { !SafetyStore.hiddenFromFeed(context, it.handle) }.distinctBy { it.key }
    LaunchedEffect(state.feed, state.reloadTick, signedIn) {
        if (state.feed == FEED_ORBIT && signedIn) {
            state.yourOrbitPosts = runCatching { SupabaseApi.fetchYourOrbit(context) }.getOrDefault(state.yourOrbitPosts)
            state.yourOrbitReady = true
        }
    }
    val stage = LocalCommentStage.current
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
            state.feed == FEED_DISCOVER && state.posts.isEmpty() && state.loadState == LOAD_READY && Discover.choices != DiscoverChoices() -> DiscoverEmpty(
                state, Modifier.fillMaxSize().statusBarsPadding().padding(top = 56.dp)
            )
            state.feed == FEED_DISCOVER && state.posts.isEmpty() -> FeedStatus(
                state, Modifier.fillMaxSize().statusBarsPadding().padding(top = 56.dp)
            )
            shown.isEmpty() -> FeedStatus(state, Modifier.fillMaxSize().statusBarsPadding().padding(top = 56.dp))
            else -> {
                key(state.feed) { FeedPager(state, shown, Modifier.fillMaxSize(), discover = state.feed == FEED_DISCOVER) }
            }
        }
        if (!state.floating) Box(Modifier.fillMaxSize().graphicsLayer { alpha = stage.chrome }) {
            HomeHeader(state, Modifier.align(Alignment.TopCenter).statusBarsPadding())
            if (state.feed == FEED_ORBIT && signedIn) {
                YourOrbitPrivacyChip(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 56.dp))
            }
            if (state.feed == FEED_NEARBY && !Ages.limited) {
                NearbyLoader(state)
                NearbyLocationPill(
                    state,
                    Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 58.dp)
                )
            }
        }
        if (state.nearbyControlsOpen) NearbyControlsSheet(state)
        if (state.inDiscover) DiscoverMore(state)
    }
}

/** What the pages of the feed share. Each page reads only the part it needs, so a swipe never redraws the whole feed. */
@androidx.compose.runtime.Stable
private class FeedPlayback(val pool: FeedPlayerPool) {
    /** Applies to one page only, so every other page starts the way Settings says. */
    var touch by mutableStateOf(FeedTouch())
    /** The video that would not play, and nothing else. */
    var failed by mutableStateOf<String?>(null)
    var scrubbing by mutableStateOf(false)
}

/** One video fills the page. Swipe up for the next. Its actions sit in a column on the right. */
@Composable
internal fun FeedPager(state: OrbitState, posts: List<FeedPost>, modifier: Modifier = Modifier, discover: Boolean = false, headed: Dp = OrbitFrame.topBar) {
    val context = LocalContext.current
    val shown by rememberUpdatedState(posts)
    val pagerState = rememberPagerState(posts.indexOfFirst { it.key == state.startKey }.coerceAtLeast(0)) { shown.size }
    // The feed keeps its place. A video asked for by name still wins, also when the list changes in the same moment.
    LaunchedEffect(state.startKey, posts) {
        val key = state.startKey ?: return@LaunchedEffect
        val at = posts.indexOfFirst { it.key == key }
        if (at >= 0) {
            pagerState.requestScrollToPage(at)
            // Asking only counts the next time the feed is laid out. When nothing else makes that happen, go there.
            androidx.compose.runtime.withFrameNanos {}
            if (pagerState.currentPage != at) pagerState.scrollToPage(at)
        }
        state.startKey = null
    }
    // Discover goes on from the video on screen, and a choice never moves anyone to another one.
    if (discover) LaunchedEffect(pagerState) {
        snapshotFlow { if (state.startKey != null) null else shown.getOrNull(pagerState.currentPage.coerceAtMost(shown.lastIndex))?.key }
            .collect { if (it != null) state.discover.at = it }
    }
    val pool = rememberFeedPlayerPool()
    val playback = remember(pool) { FeedPlayback(pool) }
    val sessionKey = remember {
        context.getSharedPreferences("orbit", android.content.Context.MODE_PRIVATE).getString("view_session", null)
            ?: java.util.UUID.randomUUID().toString().also {
                context.getSharedPreferences("orbit", android.content.Context.MODE_PRIVATE).edit().putString("view_session", it).apply()
            }
    }
    var foreground by remember { mutableStateOf(true) }
    DisposableEffect(pool) {
        pool.onError = { playback.failed = it }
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
    // Everything that follows the finger is watched here and not read while composing. Reading the page number up
    // there rebuilt every page half way through each swipe, which is when it has to be smooth.
    LaunchedEffect(pool) {
        snapshotFlow {
            val page = pagerState.currentPage.coerceIn(0, (shown.size - 1).coerceAtLeast(0))
            val from = pagerState.currentPage + pagerState.currentPageOffsetFraction
            val seen = kotlin.math.floor(from + 0.001f).toInt()..kotlin.math.ceil(from - 0.001f).toInt()
            FeedMoment(shown.map { it.videoUrl }, page, minOf(seen.first, page)..maxOf(seen.last, page), feedShouldPlay(foreground, playback.touch.isPaused(page, Comfort.Autoplay.on)))
        }.distinctUntilChanged().collect { now ->
            pool.show(now.urls, now.page, now.visible, now.play)
            state.player = pool.playerFor(now.urls.getOrNull(now.page))
        }
    }
    LaunchedEffect(pool) {
        snapshotFlow { shown.getOrNull(pagerState.settledPage)?.videoUrl }.distinctUntilChanged().collect {
            playback.failed = null
            playback.scrubbing = false
        }
    }
    LaunchedEffect(Net.returns) { playback.failed = null }
    // Pictures for the next few pages, from what is already on the phone, so swiping faster than they load is never black.
    LaunchedEffect(pool) {
        snapshotFlow { shown.drop(pagerState.currentPage + 1).take(3) }.distinctUntilChanged().collectLatest { next ->
            withContext(Dispatchers.IO) { next.forEach { p -> kotlinx.coroutines.yield(); p.videoUrl?.let { Stills.load(context.applicationContext, it, p.coverMs) } } }
        }
    }
    val turnPages = rememberCoroutineScope()
    DisposableEffect(pool) {
        val mine = object : FeedControls {
            val page get() = pagerState.currentPage
            override val playing get() = !playback.touch.isPaused(page, Comfort.Autoplay.on)
            override fun move(by: Int) { turnPages.launch { pagerState.animateScrollToPage((page + by).coerceIn(0, (shown.size - 1).coerceAtLeast(0))) } }
            override fun toggle() { playback.touch = playback.touch.tap(page, Comfort.Autoplay.on) }
            override fun seek(byMs: Long) { state.player?.let { p -> p.seekTo((p.currentPosition + byMs).coerceIn(0L, p.duration.coerceAtLeast(0L))) } }
            override fun like() {
                val post = shown.getOrNull(page) ?: return
                if (Auth.email(context) == null) return state.promptSignIn("Sign in to like videos")
                if (post.key in state.likedPosts) { state.likedPosts.remove(post.key); state.bumpLikes(post.key, -1) } else { state.likedPosts.add(post.key); state.bumpLikes(post.key, 1) }
            }
            override fun comments() { state.commentsFor = shown.getOrNull(page) }
        }
        state.controls = mine
        onDispose { if (state.controls === mine) state.controls = null }
    }
    // A video that is standing still has not been watched.
    LaunchedEffect(pool) {
        snapshotFlow {
            val page = pagerState.settledPage
            shown.getOrNull(page)?.videoUrl.takeIf { foreground && !playback.touch.isPaused(page, Comfort.Autoplay.on) }
        }.distinctUntilChanged().collectLatest { url ->
            if (url == null) return@collectLatest
            kotlinx.coroutines.delay(1200)
            SupabaseApi.recordView(context, url, sessionKey)?.let { state.setViews(url, it) }
        }
    }
    if (discover) LaunchMeter({ shown.getOrNull(pagerState.settledPage)?.launchId }, { state.player }) { Launches.tell(context, state, it, "seen") }
    GravityMeter({ shown.getOrNull(pagerState.settledPage).takeIf { pagerState.currentPage == pagerState.settledPage } }, { state.player })
    var menuFor by remember { mutableStateOf<FeedPost?>(null) }
    menuFor?.let { post ->
        PostMenu(context, post.videoUrl, post.id, post.handle, state, captioned = post.captions.isNotEmpty(), onHide = { playback.touch = FeedTouch(); state.posts = state.posts.filter { it.key != post.key } }) { menuFor = null }
    }
    // Measured once for the feed and handed to each page. A page that measures itself is built in the middle of a swipe.
    BoxWithConstraints(modifier.fillMaxSize()) {
    val room = androidx.compose.ui.unit.DpSize(maxWidth, maxHeight)
    VerticalPager(
        state = pagerState,
        modifier = Modifier.fillMaxSize(),
        pageSpacing = 0.dp,
        userScrollEnabled = state.commentsFor == null,
        beyondViewportPageCount = 1,
        // The same video keeps its page when the list around it changes, so new posts never move what is playing.
        key = { posts.getOrNull(it)?.key ?: it }
    ) { page ->
        posts.getOrNull(page)?.let { p ->
            // On screen and at rest. The seek bar and captions wait for that, so nothing is built during a swipe.
            val settled by remember(page) { derivedStateOf { pagerState.settledPage == page } }
            val current by remember(page) { derivedStateOf { pagerState.currentPage == page } }
            FeedPage(state, p, page, playback, settled && current, room, discover, headed, onMenu = { menuFor = p })
        }
    }
    }
}

private data class FeedMoment(val urls: List<String?>, val page: Int, val visible: IntRange, val play: Boolean)

@Composable
private fun FeedPage(state: OrbitState, p: FeedPost, page: Int, playback: FeedPlayback, current: Boolean, room: androidx.compose.ui.unit.DpSize, discover: Boolean, headed: Dp, onMenu: () -> Unit) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val pool = playback.pool
    val hearts = remember(p.key) { mutableStateListOf<HeartBurst>() }
    val paused = playback.touch.isPaused(page, Comfort.Autoplay.on)
    val failed = p.videoUrl != null && playback.failed == p.videoUrl
    val zoom = remember(p.key) { Animatable(1f) }
    val zooming = rememberCoroutineScope()
    val chromeAlpha by animateFloatAsState(if (state.floating || zoom.value > 1.02f || (playback.scrubbing && current)) 0f else 1f, tween(OrbitMotion.COMPONENT_MS), label = "feedChrome")
    Box(
        // Full width, with all four corners rounded so the video meets the Void dock on a curve.
        Modifier.fillMaxSize()
            .clip(RoundedCornerShape(OrbitRadius.sheet))
            .background(Ink)
            .pointerInput(p.key, page) {
                detectTapGestures(
                    // Tap = play/pause, double-tap = like (never unlike), hold = options.
                    onTap = { if (p.videoUrl != null) playback.touch = playback.touch.tap(page, Comfort.Autoplay.on) },
                    onDoubleTap = { offset ->
                        if (Auth.email(context) == null) {
                            state.promptSignIn("Sign in to like videos")
                            return@detectTapGestures
                        }
                        if (p.key !in state.likedPosts) {
                            state.likedPosts.add(p.key)
                            state.bumpLikes(p.key, 1)
                        }
                        hearts.add(HeartBurst(id = System.nanoTime(), x = offset.x, y = offset.y, rotation = Random.nextFloat() * 36f - 18f))
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    },
                    onLongPress = { onMenu() }
                )
            }
            .rightClick(onMenu)
            // Two fingers, or Ctrl and the wheel, to look closer. Letting go of the fingers puts it back.
            .pointerInput(p.key) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var pinched = false
                    do {
                        val e = awaitPointerEvent()
                        if (e.changes.count { it.pressed } >= 2) {
                            pinched = true
                            val by = e.calculateZoom()
                            zooming.launch { zoom.snapTo((zoom.value * by).coerceIn(1f, 4f)) }
                            e.changes.forEach { it.consume() }
                        }
                    } while (e.changes.any { it.pressed })
                    if (pinched) zooming.launch { zoom.animateTo(1f, OrbitMotion.route()) }
                }
            }
            .pointerInput(p.key) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                        if (e.type != androidx.compose.ui.input.pointer.PointerEventType.Scroll || !e.keyboardModifiers.isCtrlPressed) continue
                        val by = if (e.changes.first().scrollDelta.y < 0) 1.15f else 1f / 1.15f
                        zooming.launch { zoom.snapTo((zoom.value * by).coerceIn(1f, 4f)) }
                        e.changes.forEach { it.consume() }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        val stage = LocalCommentStage.current
        var still by remember(p.key) { mutableStateOf(p.videoUrl?.let(Stills::ready)) }
        var wordsHigh by remember(p.key) { mutableIntStateOf(0) }
        val clock = WindowInsets.statusBars.getTop(androidx.compose.ui.platform.LocalDensity.current).toFloat()
        val screen = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height.toFloat()
        // On a wide screen an upright video keeps its shape in the middle, with the actions beside it instead of on it.
        // A wide video takes the width. Stretching either one to fill would cut most of the picture away.
        val upright = p.width <= 0 || p.height <= 0 || fillsPage(p.width, p.height)
        val framed = room.width > room.height * 0.75f
        val frameWidth = when {
            !framed -> room.width
            upright -> minOf(room.height * OrbitFrame.upright, room.width - OrbitFrame.feedActions * 2)
            else -> room.width - OrbitFrame.feedActions
        }
        val beside = framed
        // Half folded on a table: the video stands on the upper half and everything you touch lies on the lower one.
        val lap = orbitWindow.posture == Posture.Tabletop && orbitWindow.hinge > 0.dp
        Box(
            (if (lap) Modifier.align(Alignment.TopCenter).fillMaxWidth().height(orbitWindow.hinge) else Modifier.width(frameWidth).fillMaxHeight()).graphicsLayer {
                scaleX = zoom.value; scaleY = zoom.value
                if (stage.open <= 0f || lap) return@graphicsLayer
                val (scale, x, y) = stage.place(size.width, size.height, screen, clock)
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
                scaleX = scale; scaleY = scale; translationX = x; translationY = y
                clip = true; shape = RoundedCornerShape(OrbitRadius.sheet)
            },
            contentAlignment = Alignment.Center
        ) { if (p.videoUrl != null) FeedPicture(p, pool.slotFor(p.videoUrl), waiting = current && !paused && !failed) { still = it } }
        if (p.videoUrl != null && paused && current) {
            Box(
                Modifier.size(76.dp).graphicsLayer { alpha = chromeAlpha * stage.chrome }
                    .clip(CircleShape).background(OrbitVoid.copy(alpha = OrbitAlpha.control)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Ph.PlayFill, "Play", tint = White, modifier = Modifier.size(34.dp))
            }
        }
        // Always here, only see-through while comments are open. Taking it away and building it again was part of the jump.
        Box(Modifier.width(frameWidth).fillMaxHeight().graphicsLayer { alpha = chromeAlpha * stage.chrome }) {
            VideoShade(still, androidx.compose.ui.unit.DpSize(frameWidth, room.height), with(androidx.compose.ui.platform.LocalDensity.current) { clock.toDp() }, headed) { wordsHigh.toFloat() }
            Column(Modifier.align(Alignment.BottomStart).onSizeChanged { wordsHigh = it.height }.padding(start = OrbitSpace.gutter, end = if (beside) OrbitSpace.gutter else OrbitFrame.feedActions, bottom = OrbitSpace.xl)) {
                // Above the name, so a long description pushes them up and never covers them.
                if (current && Comfort.Captions.on) CaptionOverlay(pool.playerFor(p.videoUrl), p.captions, Modifier.padding(bottom = OrbitSpace.xs))
                if (p.aiMade) AiMadeMark(Modifier.padding(bottom = OrbitSpace.xs))
                if (discover && Why.worthSaying(p)) WhyLine(p, Modifier.closeSet(OrbitText.label.lineHeight)) { state.discover.whyFor = p }
                Box(Modifier.padding(top = OrbitSpace.xxs).closeSet(OrbitText.name.lineHeight).heightIn(min = 44.dp).noRippleClickable(onClickLabel = "Open ${p.handle}") { state.openMaker(context, p) }, contentAlignment = Alignment.CenterStart) {
                    Text(p.handle, color = White, style = OrbitText.name.copy(shadow = overVideoShadow()), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (p.description.isNotBlank()) Box(Modifier.padding(top = OrbitSpace.xxs)) { FeedCaption(state, p) }
                if (discover && p.launchId != null) LaunchAsk(state, p)
            }
            if (!beside) ActionRow(state, p, Modifier.align(Alignment.BottomEnd).padding(end = OrbitSpace.xs, bottom = OrbitSpace.md))
            if (p.status != "published") {
                Text(
                    when (p.status) {
                        "draft" -> "Draft"
                        "processing" -> "Processing"
                        "removed" -> "Removed from public"
                        else -> p.status.replaceFirstChar { it.uppercase() }
                    },
                    color = White,
                    fontSize = OrbitType.meta,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.align(Alignment.TopStart).padding(start = 16.dp, top = 108.dp)
                        .clip(RoundedCornerShape(OrbitRadius.input)).background(OrbitVoid.copy(alpha = OrbitAlpha.control))
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
            if (current) pool.playerFor(p.videoUrl)?.let { player ->
                SeekBar(
                    player,
                    Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp, vertical = 6.dp),
                    paused = paused,
                    onDragging = { playback.scrubbing = it }
                )
            }
        }
        if (beside) ActionRow(state, p, Modifier.align(Alignment.BottomCenter).offset(x = (frameWidth + OrbitFrame.feedActions) / 2).padding(bottom = OrbitSpace.md).graphicsLayer { alpha = chromeAlpha * stage.chrome; translationX = if (stage.beside) -stage.space / 2f * stage.open else 0f })
            if (failed && current) FeedTrouble(offline = Net.offline) {
                val url = p.videoUrl ?: return@FeedTrouble
                playback.failed = null
                pool.retry(url)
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

/** The video with its own still picture in front until it has drawn. Never black, and never the last video's frame. */
@Composable
private fun FeedPicture(p: FeedPost, slot: FeedPlayerPool.Slot?, waiting: Boolean, onStill: (android.graphics.Bitmap) -> Unit) {
    var drawn by remember(p.key) { mutableStateOf(false) }
    // The opening arrives a moment after the player takes the video on, and the picture can be made from it.
    var look by remember(p.key) { mutableIntStateOf(0) }
    val still = rememberStill(p.videoUrl, p.coverMs, look)
    LaunchedEffect(still) { still?.let(onStill) }
    LaunchedEffect(p.key, still == null, drawn) {
        while (still == null && !drawn && look < 20) { kotlinx.coroutines.delay(600); look++ }
    }
    var slow by remember(p.key) { mutableStateOf(false) }
    LaunchedEffect(p.key, drawn, waiting) {
        slow = false
        if (!drawn && waiting) { kotlinx.coroutines.delay(700); slow = true }
    }
    val cover by animateFloatAsState(if (drawn) 0f else 1f, tween(if (drawn) OrbitMotion.MICRO_MS else 0), label = "still")
    VideoPlayer(slot, Modifier.fillMaxSize()) { drawn = it }
    if (!drawn || cover > 0.01f) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = cover }.background(Ink), contentAlignment = Alignment.Center) {
            still?.let {
                val picture = remember(it) { it.asImageBitmap() }
                androidx.compose.foundation.Image(
                    picture, null, Modifier.fillMaxSize(),
                    contentScale = if (fillsPage(it.width, it.height)) androidx.compose.ui.layout.ContentScale.Crop else androidx.compose.ui.layout.ContentScale.Fit
                )
            }
        }
    }
    if (slow) OrbitBrokenRing(diameter = 40.dp, color = OrbitBone, overVideo = true)
}

/** Why a video isn't playing. Without a connection the way out is another video, not a button that can't work. */
@Composable
private fun FeedTrouble(offline: Boolean, onRetry: () -> Unit) {
    Column(
        Modifier.padding(horizontal = OrbitSpace.xxl).clip(RoundedCornerShape(OrbitRadius.sheet))
            .background(OrbitVoid.copy(alpha = OrbitAlpha.panel))
            .padding(horizontal = OrbitSpace.lg, vertical = OrbitSpace.md),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(if (offline) "You're offline" else "Couldn't load video", color = White, fontSize = OrbitType.name, fontWeight = FontWeight.Bold)
        if (offline) Text(
            "This one isn't on your phone yet. It starts by itself when you're connected again.",
            color = White.copy(alpha = OrbitAlpha.soft), fontSize = OrbitType.body, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp)
        ) else {
            Spacer(Modifier.height(12.dp))
            Text(
                "Try again",
                color = OrbitVoid,
                fontSize = OrbitType.body,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(OrbitRadius.pill)).background(OrbitBone)
                    .noRippleClickable(onClick = onRetry)
                    .padding(horizontal = 18.dp, vertical = 12.dp)
            )
        }
    }
}

/** Everything you can do to a post, in a column down the right edge. Each step is the same size, so the thumb learns where they are. */
@Composable
private fun ActionRow(state: OrbitState, post: FeedPost, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val liked = post.key in state.likedPosts
    val saved = post.key in state.savedPosts
    Column(modifier.width(OrbitFrame.feedAction), horizontalAlignment = Alignment.CenterHorizontally) {
        val mine = post.handle == deviceHandle(context)
        val following = post.handle in state.following
        val live = if (mine) null else state.liveBy(post.handle)
        // One-way Follow. Friendship is mutual and lives on the Friends tab. The small mark is 24, and what takes the
        // tap for it is 44 and starts just under the middle of the photo.
        // While they are live the photo leads there, and following them is one step away on their profile.
        if (live != null) LivePhoto(post.handle, Modifier.padding(bottom = OrbitSpace.xs)) { state.watchLive(live) }
        else Box(Modifier.size(OrbitFrame.feedAction, if (mine) 56.dp else 80.dp)) {
            OrbitAvatar(post.handle, OrbitSpace.touch, Modifier.align(Alignment.TopCenter).background(OrbitVoid.copy(alpha = OrbitAlpha.control), CircleShape)) { state.openMaker(context, post) }
            if (!mine) Box(
                Modifier.align(Alignment.BottomCenter).size(44.dp).noRippleClickable(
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
                contentAlignment = Alignment.TopCenter
            ) {
                Box(Modifier.size(24.dp).clip(CircleShape).background(if (following) OrbitVoid else OrbitBone).border(2.dp, OrbitVoid, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(if (following) Ph.CheckBold else Ph.PlusBold, null, tint = if (following) OrbitBone else OrbitVoid, modifier = Modifier.size(12.dp))
                }
            }
        }
        DockAction(
            icon = Ph.HeartFill,
            label = FeedWords.count(post.likeCount, "Like"),
            says = if (liked) "Unlike" else "Like",
            tint = White,
            active = liked,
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
        DockAction(Ph.ChatCircleFill, if (count == "0") "Comment" else count, "Comments", White) { state.commentsFor = post }
        DockAction(Ph.PaperPlaneTiltFill, FeedWords.count(post.shareCount, "Share"), "Share", White) {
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
            Gravity.share(context, send, "Share", post.id) { id ->
                state.scope?.launch { SupabaseApi.recordShare(context, id)?.let { state.setShares(id, it) } }
            }
        }
        DockAction(
            icon = Ph.BookmarkSimpleFill,
            label = FeedWords.count(post.saveCount, if (saved) "Saved" else "Save"),
            says = if (saved) "Remove from saved" else "Save",
            tint = White,
            active = saved,
            activeTint = orbitSaveIconTint(true)
        ) {
            if (Auth.email(context) == null) {
                state.promptSignIn("Sign in to save videos")
                return@DockAction
            }
            if (saved) state.savedPosts.remove(post.key) else state.savedPosts.add(post.key)
            state.bumpSaves(post.key, if (saved) -1 else 1)
            Notice.show(if (saved) "Removed from saved" else "Saved")
        }
    }
}

/**
 * One action in the right-hand column. Always solid, because an outline is lost on a busy picture. Colour says that it
 * is on: Heart Red for a like, Signal for a save, with a short bounce.
 */
@Composable
private fun DockAction(
    icon: ImageVector,
    label: String,
    says: String,
    tint: Color,
    active: Boolean = false,
    activeTint: Color? = null,
    onClick: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val bounce = remember { Animatable(1f) }
    var seen by remember { mutableStateOf(false) }
    LaunchedEffect(active) {
        if (!seen) { seen = true; return@LaunchedEffect }
        bounce.snapTo(1f)
        bounce.animateTo(1.12f, tween(OrbitMotion.MICRO_MS))
        bounce.animateTo(1f, tween(OrbitMotion.MICRO_MS))
    }
    Column(
        Modifier.size(OrbitFrame.feedAction).noRippleClickable(onClickLabel = says, role = androidx.compose.ui.semantics.Role.Button) {
            if (activeTint != null && !active) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onClick()
        }.semantics { contentDescription = says },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
    ) {
        OverVideoIcon(
            icon, if (active && activeTint != null) activeTint else tint,
            Modifier.size(OrbitIcon.feed).graphicsLayer { scaleX = bounce.value; scaleY = bounce.value }
        )
        Spacer(Modifier.height(2.dp))
        Text(label, color = White, style = OrbitText.meta.merge(OrbitType.tabular).copy(shadow = overVideoShadow()), maxLines = 1, softWrap = false, overflow = TextOverflow.Visible, modifier = Modifier.wrapContentWidth(unbounded = true))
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
                        color = OrbitBone.copy(alpha = OrbitAlpha.soft * (1f - t)),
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

@Composable
private fun YourOrbitPrivacyChip(modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(RoundedCornerShape(OrbitRadius.pill))
            .background(OrbitVoid.copy(alpha = OrbitAlpha.control))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Ph.LockBold, null, tint = White.copy(alpha = OrbitAlpha.soft), modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            "Your Orbit · Only you can see this collection",
            color = White.copy(alpha = OrbitAlpha.soft),
            fontSize = OrbitType.meta,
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
        Icon(Ph.LockBold, null, tint = Accent, modifier = Modifier.size(42.dp))
        Spacer(Modifier.height(14.dp))
        Text("Sign in to view Your Orbit", color = White, fontSize = OrbitType.title, fontWeight = FontWeight.Bold)
        Text(
            "Your Orbit is your private collection of videos you published. Only you can see it.",
            color = Muted, fontSize = OrbitType.body, textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp, bottom = 18.dp)
        )
        OrbitButton("Log in", Modifier.column(OrbitFrame.buttonMax), ButtonRole.Signal, ButtonSize.Large, onClick = onSignIn)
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
        Text("Nothing published yet", color = White, fontSize = OrbitType.title, fontWeight = FontWeight.Bold)
        Text(
            "Videos you publish appear here privately, and go live in Discover for everyone else.",
            color = Muted, fontSize = OrbitType.body, textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp)
        )
        Spacer(Modifier.height(22.dp))
        OrbitButton("Create a video", Modifier.column(OrbitFrame.buttonMax), ButtonRole.Solid, ButtonSize.Large) { state.createOpen = true }
    }
}

/**
 * The wordmark, the three feeds and search. Everything sits on one centre line in a 56 bar, and all of it fits from 320
 * wide without scrolling. Where the wordmark is already in the side navigation the feeds stand in the middle.
 */
@Composable
private fun HomeHeader(state: OrbitState, modifier: Modifier = Modifier) {
    val rail = orbitWindow.rail && !orbitWindow.short
    val measure = androidx.compose.ui.text.rememberTextMeasurer()
    val density = androidx.compose.ui.platform.LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth().height(OrbitFrame.topBar)) {
        val someoneLive = state.livesReachable && state.liveCatalog.any { it.live && !it.hostHandle.equals(deviceHandle(LocalContext.current), true) }
        val choose = { i: Int -> if (i == FEED_DISCOVER && state.feed == i) state.discover.tuning = true else state.feed = i }
        if (rail) {
            // The wordmark is in the bar at the side here, so there is room at the start of the line.
            if (someoneLive) LiveDoor(state, Modifier.align(Alignment.CenterStart).padding(start = OrbitSpace.xs))
            // The words stand over the middle of the video, which is the middle of the page.
            OrbitTabs(OrbitNav.homeFilters, state.feed, Modifier.align(Alignment.Center), text = OrbitText.body, gap = OrbitSpace.xl, overVideo = true, onChoose = choose)
        } else {
            // As wide as each word is when it is chosen, which is when it is widest.
            fun set(text: TextStyle) = OrbitNav.homeFilters.map { measure.measure(it, text.copy(fontWeight = FontWeight.Bold), softWrap = false, maxLines = 1) }
            val body = remember(density, measure) { set(OrbitText.body) }; val label = remember(density, measure) { set(OrbitText.label) }
            fun wide(of: List<androidx.compose.ui.text.TextLayoutResult>) = with(density) { of.map { it.size.width.toDp().value } }
            val line = HeaderLine.fit(
                (maxWidth - OrbitSpace.gutter * 2).value, wide(body), wide(label),
                OrbitFrame.wordmarkInLine.value * ORBIT_WORDMARK_ASPECT, OrbitFrame.wordmarkInSmallLine.value * ORBIT_WORDMARK_ASPECT, OrbitIcon.bar.value
            )
            val words = if (line.small) label else body
            val whole = maxWidth
            Row(Modifier.fillMaxSize().padding(start = OrbitSpace.gutter), verticalAlignment = Alignment.CenterVertically) {
                if (line.mark) {
                    val high = if (line.small) OrbitFrame.wordmarkInSmallLine else OrbitFrame.wordmarkInLine
                    // Its letters stand on the line the words stand on.
                    val down = with(density) { ((OrbitFrame.topBar.toPx() - words[0].size.height) / 2 + words[0].firstBaseline).toDp() } - high * ORBIT_WORDMARK_BASE
                    // While somebody is live, the way to them stands where the wordmark is. Nothing else moves.
                    if (someoneLive) LiveDoor(state, Modifier.width(high * ORBIT_WORDMARK_ASPECT).wrapContentWidth(unbounded = true))
                    else OrbitWordmark(Modifier.align(Alignment.Top).offset(y = down), height = high, onDark = true)
                }
                // On a phone lying down the words stand over the middle of the video. Upright, the gaps are what counts.
                val before = OrbitSpace.gutter + (if (line.mark) (if (line.small) OrbitFrame.wordmarkInSmallLine else OrbitFrame.wordmarkInLine) * ORBIT_WORDMARK_ASPECT else 0.dp)
                val middle = (whole - (wide(words).sum() + line.between * words.size).dp) / 2 - before
                Spacer(Modifier.width(if (whole >= 600.dp) middle.coerceAtLeast(0.dp) else if (line.mark) (line.outside - line.between / 2).coerceAtLeast(0f).dp else 0.dp))
                // Letters set very large can still be wider than the phone, and then the words can be pushed along.
                Box(Modifier.weight(1f, fill = false).horizontalScroll(rememberScrollState())) {
                    OrbitTabs(
                        OrbitNav.homeFilters, state.feed, text = if (line.small) OrbitText.label else OrbitText.body, gap = 0.dp, overVideo = true,
                        widths = wide(words).map { it.dp + line.between.dp }, onChoose = choose
                    )
                }
            }
        }
        // Its picture ends where the page's margin starts.
        OrbitIconButton(Ph.MagnifyingGlassBold, "Search", Modifier.align(Alignment.CenterEnd).padding(end = OrbitSpace.gutter - (OrbitSpace.touch - OrbitIcon.bar) / 2), DiscStyle.Shadowed) { state.searchOpen = true }
    }
}

@Composable
private fun LivePresenceTicker(state: OrbitState) {
    LaunchedEffect(Unit) { snapshotFlow { Net.offline }.collect { state.livesReachable = !it } }
    val context = LocalContext.current
    val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        // Not while Orbit is in the background, and rarely inside a live, where the list only feeds the next swipe.
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                runCatching { LiveRepository.fetchLiveStreams(context) }.getOrNull()?.let { state.liveCatalog = it }
                // A live that a crash or a lost signal left open: tells the server it is over, or offers the way back in.
                if (state.liveRoom == null && !state.liveStudioOpen) state.liveLeft = runCatching { LiveHosting.leftBehind(context) }.getOrNull()
                kotlinx.coroutines.delay(if (state.liveRoom != null) 30_000 else 15_000)
            }
        }
    }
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

@Composable
private fun SearchScreen(state: OrbitState) {
    OrbitSearchScreen(state)
}

@Composable
internal fun BottomBar(state: OrbitState, modifier: Modifier = Modifier) {
    // The shell gives the bar the colours of the screen above it, so the two can't disagree.
    val barBg = OrbitTheme.colors.bg
    val barInk = OrbitTheme.colors.ink
    Column(modifier.fillMaxWidth().wrapContentHeight().background(barBg)) {
        // Pin the row height so a child cannot expand the bar and collapse the feed.
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().height(OrbitNav.BAR_CONTENT_DP.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val indicator = barInk
            NavItem(Ph.HouseFill, Ph.HouseBold, "Home", state.tab == 0, Modifier.weight(1f), indicator = indicator) { state.tab = 0 }
            NavItem(Ph.UsersFill, Ph.UsersBold, "Friends", state.tab == 1, Modifier.weight(1f), indicator = indicator) { state.tab = 1 }
            CreateNavItem(Modifier.weight(1f).height(OrbitNav.BAR_CONTENT_DP.dp)) { state.createOpen = true }
            NavItem(Ph.EnvelopeSimpleFill, Ph.EnvelopeSimpleBold, "Inbox", state.tab == 2, Modifier.weight(1f), badge = if (Comfort.UnreadCounts.on && Auth.email(androidx.compose.ui.platform.LocalContext.current) != null) state.unread else 0, indicator = indicator) {
                state.tab = 2
            }
            NavItem(Ph.UserFill, Ph.UserBold, "You", state.tab == 3, Modifier.weight(1f), indicator = indicator) { state.tab = 3 }
        }
    }
}

@Composable
internal fun NavItem(
    selectedIcon: ImageVector,
    icon: ImageVector,
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    badge: Int = 0,
    indicator: Color = OrbitTheme.colors.ink,
    wide: Boolean = false,
    onClick: () -> Unit
) {
    val glyph: @Composable () -> Unit = {
        Icon(
            if (selected) selectedIcon else icon,
            contentDescription = null,
            tint = indicator,
            modifier = Modifier.size(OrbitNav.ICON_DP.dp)
        )
    }
    val picture: @Composable () -> Unit = {
        // BadgedBox measures the badge inside the icon slot so an ancestor clip cannot cut it off.
        if (badge > 0) BadgedBox(
            badge = {
                Box(
                    Modifier.defaultMinSize(minWidth = 16.dp, minHeight = 16.dp).clip(CircleShape).background(indicator),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        if (badge > 9) "9+" else "$badge",
                        color = if (indicator == OrbitBone) OrbitVoid else OrbitBone,
                        style = OrbitText.micro.merge(OrbitType.tabular),
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }
        ) { glyph() } else glyph()
    }
    val words: @Composable () -> Unit = {
        // The size stays put when somebody uses large text: five names have to share the bar. The icon says it too.
        val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtMost(1.2f) / androidx.compose.ui.platform.LocalDensity.current.fontScale
        Text(
            label,
            color = indicator,
            fontSize = (OrbitNav.LABEL_SP * scale).sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false
        )
    }
    val place = modifier
        .noRippleClickable(role = androidx.compose.ui.semantics.Role.Tab, onClick = onClick)
        .semantics { contentDescription = if (badge > 0) "$label, $badge new" else label; this.selected = selected }
    if (wide) Row(
        place.height(OrbitSpace.touch).padding(horizontal = OrbitSpace.md),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.md)
    ) { picture(); words(); Spacer(Modifier.weight(1f)) }
    else Column(place.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        picture()
        Spacer(Modifier.height(OrbitNav.ICON_LABEL_GAP_DP.dp))
        words()
    }
}

/**
 * Orbit Ring Create. Dark mode keeps the Signal ring, Bone disc, Void plus, and Signal
 * satellite. Light mode draws a Void badge with an inset Signal ring and Bone plus so
 * the control stays high-contrast on Bone bars. Layout stays [OrbitNav.CREATE_RING_DP]
 * so the bar height and alignment do not change.
 */
@Composable
internal fun CreateNavItem(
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
