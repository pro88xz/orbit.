package com.devbangs.orbit

import android.content.Context
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.Flow

/** How a screen comes and goes. */
internal enum class Arrives {
    /** One of the five places in the bar. They sit side by side, so they fade through each other. */
    Beside,
    /** Opened from something. It comes in from the side it will leave by. */
    Forward,
    /** A job of its own, such as filming. It comes up from the bar and goes back down. */
    Up,
}

/**
 * Where you are. A route carries what its screen shows, because the screen you are leaving is still drawn while it
 * moves away and what it was about has been let go of by then.
 */
internal sealed class Route(val key: String, val arrives: Arrives, val order: Int) {
    class Captioning(val post: FeedPost) : Route("captioning", Arrives.Up, 9)
    class LiveRoom(val stream: LiveStream) : Route("room:${stream.id}", Arrives.Up, 8)
    data object LiveStudio : Route("studio", Arrives.Up, 7)
    data object LiveHub : Route("lives", Arrives.Up, 6)
    class Player(val posts: List<FeedPost>) : Route("player", Arrives.Forward, 5)
    class Profile(val handle: String) : Route("profile:${handle.lowercase()}", Arrives.Forward, 4)
    data object Search : Route("search", Arrives.Forward, 3)
    data object Settings : Route("settings", Arrives.Forward, 2)
    data object Create : Route("create", Arrives.Up, 3)
    data object Following : Route("following", Arrives.Forward, 1)
    data object Promote : Route("promote", Arrives.Forward, 1)
    class Tab(val index: Int) : Route("tab:$index", Arrives.Beside, 0)

    override fun equals(other: Any?) = other is Route && other.key == key
    override fun hashCode() = key.hashCode()

    /** Always Void, because a video or the camera fills it. */
    val alwaysDark: Boolean get() = this is Captioning || this is LiveRoom || this === LiveStudio || this === LiveHub || this is Player

    /** Navigation stays beside these on a wide screen. */
    val keepsRail: Boolean get() = arrives != Arrives.Up
}

/** Every screen that is open, the one on top first. The last is always a tab. */
internal fun OrbitState.openRoutes(): List<Route> = buildList {
    captioning?.let { add(Route.Captioning(it)) }
    liveRoom?.let { add(Route.LiveRoom(it)) }
    if (liveStudioOpen) add(Route.LiveStudio)
    if (liveDiscoveryOpen) add(Route.LiveHub)
    if (profilePlayerPosts.isNotEmpty()) add(Route.Player(profilePlayerPosts))
    publicProfileHandle?.let { add(Route.Profile(it)) }
    if (searchOpen) add(Route.Search)
    if (settingsOpen) add(Route.Settings)
    if (createOpen) add(Route.Create)
    if (followingListOpen) add(Route.Following)
    if (promoting.isNotEmpty()) add(Route.Promote)
    add(Route.Tab(tab))
}

/** Closes one screen that closes simply. The others look after their own way back. */
internal fun OrbitState.close(route: Route) {
    when (route) {
        is Route.Player -> { profilePlayerPosts = emptyList(); profilePlayerKey = null }
        is Route.Profile -> publicProfileHandle = null
        Route.Search -> searchOpen = false
        Route.Settings -> settingsOpen = false
        Route.Following -> followingListOpen = false
        Route.Promote -> promoting = emptyList()
        else -> Unit
    }
}

/** Goes to one of the five places. On a wide screen they can be reached from anywhere, so whatever is open is closed. */
internal fun OrbitState.go(place: Int) {
    profilePlayerPosts = emptyList(); profilePlayerKey = null; publicProfileHandle = null
    searchOpen = false; settingsOpen = false; followingListOpen = false; promoting = emptyList()
    tab = place
}

/** Plays [post] with the rest of [from] around it, and comes back to where it was opened. */
internal fun OrbitState.play(post: FeedPost, from: List<FeedPost>) {
    startKey = post.key
    profilePlayerKey = post.key
    profilePlayerPosts = from
}

/** How one screen gives way to another. [back] is the way out of [Arrives.Forward] and [Arrives.Up]. */
internal fun routeMotion(from: Route, to: Route, reduced: Boolean, rich: Boolean): ContentTransform {
    val back = goesBack(from, to)
    val mover = if (back) from else to
    fun <T> move(ms: Int = OrbitMotion.MEDIA_MS): FiniteAnimationSpec<T> = tween(ms, easing = OrbitMotion.easeOut)
    // Whatever is underneath has to stay drawn until the screen above has covered it.
    val stay = fadeOut(tween(OrbitMotion.MEDIA_MS), targetAlpha = 0.99f)
    val (enter, exit) = when {
        reduced -> fadeIn(tween(OrbitMotion.MICRO_MS)) to fadeOut(tween(OrbitMotion.MICRO_MS))
        from.arrives == Arrives.Beside && to.arrives == Arrives.Beside -> fadeIn(tween(OrbitMotion.COMPONENT_MS, delayMillis = 60, easing = OrbitMotion.easeOut)) to fadeOut(tween(90))
        mover.arrives == Arrives.Up -> if (back) EnterTransition.None to slideOutVertically(move()) { it } else slideInVertically(move()) { it } to stay
        // The screen underneath moves a quarter as far, so it reads as further away. A cheap phone leaves it still.
        back -> (if (rich) slideInHorizontally(move()) { -it / 4 } else EnterTransition.None) to slideOutHorizontally(move()) { it }
        else -> slideInHorizontally(move()) { it } to (if (rich) slideOutHorizontally(move()) { -it / 4 } else stay)
    }
    return ContentTransform(enter, exit, targetContentZIndex = if (back) to.order - 100f else to.order.toFloat(), sizeTransform = null)
}

/** Going back uncovers what was there. Tabs are beside each other, so neither is behind. */
internal fun goesBack(from: Route, to: Route): Boolean = from.arrives != Arrives.Beside && from.order > to.order

/** What a route needs around it. The same screen can want different things as it changes, such as the camera and then the editor. */
internal data class RouteFrame(val bar: Boolean, val top: Boolean, val bottom: Boolean, val dark: Boolean)

/** Making a video is Void from the camera to the captions. Only the page that posts it follows the theme. */
internal val OrbitState.onPostPage: Boolean get() = pickedVideo != null && !editing && !captionsOpen && !writingPost && !layoutOpen

internal fun OrbitState.frameOf(route: Route, signedIn: Boolean, themedDark: Boolean): RouteFrame {
    val onTab = route is Route.Tab
    val index = (route as? Route.Tab)?.index ?: -1
    val feed = index == 0 || (index == 1 && signedIn)
    val picked = pickedVideo != null
    val bar = onTab && !(nearbyControlsOpen && index == 0) && !(inboxChatOpen && index == 2) && !(editingProfile && index == 3)
    val fills = feed || route.alwaysDark || route is Route.Profile || (index == 3 && signedIn) || route === Route.Create || route === Route.Promote
    return RouteFrame(
        bar = bar,
        top = !fills,
        bottom = !(bar || route.alwaysDark || route === Route.Promote || (index == 3 && editingProfile) || (route === Route.Create && picked)),
        dark = if (route === Route.Promote) false else themedDark || feed || route.alwaysDark || (route === Route.Create && !onPostPage)
    )
}

/** Whether the phone's own clock ([top]) and buttons ([bottom]) stand on something dark, and so have to be light. */
internal data class BarShades(val top: Boolean, val bottom: Boolean)

/**
 * One answer for the whole app. Dark buttons on Void can't be seen, and neither can light ones on Bone, so whatever covers
 * the edge of the screen has to be known here. SystemBarsTest holds it against pictures of every screen. [gate] is a dark
 * page before the app itself: the launch, signing up, or a question about age.
 */
internal fun OrbitState.barShades(signedIn: Boolean, themedDark: Boolean, commentsBeside: Boolean, gate: Boolean): BarShades {
    val route = openRoutes().first()
    val dark = gate || frameOf(route, signedIn, themedDark).dark
    val cover = coverUnderStatus && ((route is Route.Tab && route.index == 3 && signedIn && !editingProfile) || route is Route.Profile)
    val sheet = authOpen || (commentsFor != null && !commentsBeside && !floating)
    return BarShades(top = dark || cover || authOpen, bottom = if (sheet && !gate) themedDark else dark)
}

/**
 * The frame around every screen: navigation, the way screens come and go, and comments over whatever is playing.
 * Each screen gets its own theme and its own space for the system bars, so nothing shifts while two of them are moving.
 */
@Composable
internal fun OrbitShell(state: OrbitState, signedIn: Boolean, themedDark: Boolean, screen: @Composable (Route) -> Unit) {
    val context = LocalContext.current
    val window = orbitWindow
    val routes = state.openRoutes()
    val route = routes.first()
    val reduced = rememberReducedMotion()
    val rich = remember { PhoneTier.of(context).richMotion }
    val held = rememberSaveableStateHolder()
    val seek = remember { SeekableTransitionState(route) }
    val moving = rememberTransition(seek, label = "route")
    var pulling by remember { mutableStateOf(false) }

    LaunchedEffect(route.key) {
        if (seek.currentState != route || seek.targetState != route) seek.animateTo(route)
    }
    // The back gesture carries the screen with it. Letting go early puts it back.
    val simple = route is Route.Player || route is Route.Profile || route === Route.Search || route === Route.Following || route === Route.Settings
    val under = routes.getOrNull(1)
    PredictiveBackHandler(enabled = simple && under != null && state.commentsFor == null) { events: Flow<BackEventCompat> ->
        try {
            events.collect { pulling = true; if (!reduced) seek.seekTo(it.progress * 0.35f, under!!) }
            pulling = false
            state.close(route)
        } catch (e: CancellationException) {
            pulling = false
            seek.animateTo(route)
            throw e
        }
    }

    val frame = state.frameOf(route, signedIn, themedDark)
    val barShows = frame.bar && !window.rail && !state.floating
    val railShows = !state.floating && window.rail && route.keepsRail && !(state.editingProfile && !window.twoPanes)
    Row(Modifier.fillMaxSize().background(OrbitTheme(frame.dark).bg).takesVideos(state)) {
        if (railShows) Themed(frame.dark) { OrbitRail(state, window.wideRail) }
        Box(Modifier.weight(1f).fillMaxHeight()) {
            moving.AnimatedContent(
                Modifier.fillMaxSize(),
                transitionSpec = { routeMotion(initialState, targetState, reduced, rich) },
                contentKey = { it.key }
            ) { shown ->
                // What a route shows can change while it stays put, such as a new caption on the video in the player.
                val now = routes.firstOrNull { it.key == shown.key } ?: shown
                val mine = remember(shown.key, state.frameOf(now, signedIn, themedDark)) { state.frameOf(now, signedIn, themedDark) }
                held.SaveableStateProvider(shown.key) {
                    Themed(mine.dark) {
                        Box(
                            Modifier.fillMaxSize().background(OrbitTheme.colors.bg)
                                .then(if (mine.top) Modifier.statusBarsPadding() else Modifier)
                                .then(if (mine.bottom && !(window.rail && now is Route.Tab)) Modifier.navigationBarsPadding().imePadding() else Modifier)
                                // A camera cut-out on the side of a phone lying down. Videos run under it, words don't.
                                .then(if (mine.top && !railShows) Modifier.windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)) else Modifier)
                                .then(if (mine.bar && !window.rail && !state.floating) Modifier.navigationBarsPadding().padding(bottom = OrbitNav.BAR_CONTENT_DP.dp) else Modifier)
                        ) { screen(now) }
                    }
                }
            }
            androidx.compose.animation.AnimatedVisibility(
                barShows, Modifier.align(Alignment.BottomCenter),
                enter = if (reduced) fadeIn(tween(0)) else slideInVertically(tween(OrbitMotion.ROUTE_MS, easing = OrbitMotion.easeOut)) { it },
                exit = if (reduced) fadeOut(tween(0)) else slideOutVertically(tween(OrbitMotion.ROUTE_MS, easing = OrbitMotion.easeOut)) { it }
            ) { Themed(frame.dark) { BottomBar(state) } }
            if (!state.floating) state.commentsFor?.let { post -> CommentsHost(state, post, themedDark) }
        }
    }
}

@Composable
private fun OrbitTheme(dark: Boolean): OrbitColors = if (dark) OrbitDarkColors else OrbitLightColors

private val plainType = androidx.compose.material3.Typography().let { it.copy(bodyLarge = it.bodyLarge.copy(letterSpacing = 0.sp), bodyMedium = it.bodyMedium.copy(letterSpacing = 0.sp), labelLarge = it.labelLarge.copy(letterSpacing = 0.sp)) }

/** One screen's colours, for it and any stock part inside it. */
@Composable
internal fun Themed(dark: Boolean, content: @Composable () -> Unit) {
    // Google's own text style adds space between letters, and every word without a style of its own took it on.
    OrbitTheme(dark) { MaterialTheme(colorScheme = orbitColorScheme(OrbitTheme.colors), typography = plainType, content = content) }
}

/** The bottom bar turned on its side: the same five places in the same order. */
@Composable
internal fun OrbitRail(state: OrbitState, wide: Boolean) {
    val c = OrbitTheme.colors
    val context = LocalContext.current
    val unread = if (Comfort.UnreadCounts.on && Auth.email(context) != null) state.unread else 0
    Column(
        Modifier.width(if (wide) OrbitFrame.railWide else OrbitFrame.railNarrow).fillMaxHeight().background(c.bg)
            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Vertical + WindowInsetsSides.Start))
            .padding(vertical = OrbitSpace.sm),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (!orbitWindow.short) {
            OrbitWordmark(if (wide) Modifier.align(Alignment.Start).padding(start = OrbitSpace.xl) else Modifier, height = if (wide) OrbitFrame.wordmark else 24.dp)
            Spacer(Modifier.height(OrbitSpace.xl))
        }
        Column(
            Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (orbitWindow.short) 0.dp else OrbitSpace.xs, if (orbitWindow.short) Alignment.CenterVertically else Alignment.Top)
        ) {
            val item = Modifier.fillMaxWidth().padding(horizontal = OrbitSpace.xs)
            NavItem(Ph.HouseFill, Ph.HouseBold, "Home", state.tab == 0, item, indicator = c.ink, wide = wide) { state.go(0) }
            NavItem(Ph.UsersFill, Ph.UsersBold, "Friends", state.tab == 1, item, indicator = c.ink, wide = wide) { state.go(1) }
            // Beside names, its middle sits under the middle of the icons above it.
            CreateNavItem((if (wide) Modifier.align(Alignment.Start).width((OrbitSpace.xl + OrbitNav.ICON_DP.dp / 2) * 2) else Modifier.fillMaxWidth()).height(OrbitNav.BAR_CONTENT_DP.dp)) { state.createOpen = true }
            NavItem(Ph.EnvelopeSimpleFill, Ph.EnvelopeSimpleBold, "Inbox", state.tab == 2, item, badge = unread, indicator = c.ink, wide = wide) { state.go(2) }
            NavItem(Ph.UserFill, Ph.UserBold, "You", state.tab == 3, item, indicator = c.ink, wide = wide, face = yourFace()) { state.go(3) }
        }
    }
}
