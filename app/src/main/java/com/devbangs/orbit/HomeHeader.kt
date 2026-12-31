package com.devbangs.orbit

import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.foundation.border
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/** The feeds of Home, by their place in [OrbitNav.homeFilters]. */
internal const val FEED_ORBIT = 0
internal const val FEED_NEARBY = 1
internal const val FEED_DISCOVER = 2

/** The last line of the menu. It is no feed: it opens what somebody chose for Discover. */
private const val LINE_TUNE = 3

/** The menu under the word at the top of Home. */
@Stable
internal class FeedMenu {
    var open by mutableStateOf(false)
    /** The line under a finger that opened the menu and has not let go yet. */
    var over by mutableStateOf<Int?>(null)
    /** The menu draws its own word and arrow over the ones in the header, also while it is closing. */
    var covering by mutableStateOf(false)
    /** Opened with a key or by somebody who listens to the screen, so the first line has to be found for them. */
    var byKey = false
    /** How the word looks right now and how much room it takes. The panel starts as exactly that. */
    var text by mutableStateOf(OrbitText.title)
    var word by mutableStateOf(IntSize.Zero)
    private val lines = arrayOfNulls<LayoutCoordinates>(LINE_TUNE + 1)

    fun placed(line: Int, at: LayoutCoordinates) { lines[line] = at }
    fun lineAt(spot: Offset): Int? = lines.indexOfFirst { it != null && it.isAttached && it.boundsInRoot().contains(spot) }.takeIf { it >= 0 }
}

/** The word at the top of Home is the name of the page, so it is as large as a title while there is room for it. */
internal object HeaderWord {
    val sizes = listOf(OrbitText.title, OrbitText.section, OrbitText.name.copy(fontWeight = FontWeight.Bold), OrbitText.body.copy(fontWeight = FontWeight.Bold), OrbitText.label.copy(fontWeight = FontWeight.Bold))
    val edge = OrbitSpace.gutter - OrbitSpace.sm
    /** Everything else in the line but LIVE, which grows with the letters. */
    val others = edge + OrbitSpace.sm * 2 + OrbitSpace.xxs + OrbitIcon.button + OrbitSpace.touch + OrbitSpace.xs

    /** The largest that fits. [words] is the widest of the three words in each size, and its height, so every feed gets the same one. */
    fun fit(room: Float, words: List<Pair<Float, Float>>): Int = words.indexOfFirst { (wide, high) -> wide <= room && high <= OrbitSpace.touch.value }.let { if (it < 0) words.lastIndex else it }
}

private fun OrbitState.choose(line: Int) { if (line == LINE_TUNE) discover.tuning = true else feed = line }

/** The feed you are in, the way to LIVE, and search. One line, the same on every screen. */
@Composable
internal fun HomeHeader(state: OrbitState, menu: FeedMenu, modifier: Modifier = Modifier) {
    val measure = rememberTextMeasurer()
    val density = LocalDensity.current
    val words = remember(density, measure) {
        with(density) {
            HeaderWord.sizes.map { size ->
                val all = OrbitNav.homeFilters.map { measure.measure(it, size, softWrap = false, maxLines = 1).size }
                all.maxOf { it.width }.toDp().value to all.maxOf { it.height }.toDp().value
            }
        }
    }
    // LIVE is always there, so its room is always counted.
    val live = remember(density, measure) { with(density) { measure.measure("LIVE", LiveLetters).size.width.toDp() } + LiveSide * 2 }.coerceAtLeast(OrbitSpace.touch)
    val context = LocalContext.current
    val someoneLive = state.livesReachable && state.liveCatalog.any { it.live && !it.hostHandle.equals(deviceHandle(context), true) }
    BoxWithConstraints(modifier.fillMaxWidth().height(OrbitFrame.topBar)) {
        val text = HeaderWord.sizes[HeaderWord.fit((maxWidth - HeaderWord.others - live).value, words)]
        // The picture of search ends where the page's margin starts.
        Row(Modifier.fillMaxSize().padding(start = HeaderWord.edge, end = OrbitSpace.gutter - (OrbitSpace.touch - OrbitIcon.bar) / 2), verticalAlignment = Alignment.CenterVertically) {
            SideEffect { menu.text = text }
            Box(Modifier.weight(1f)) { FeedWord(state, menu, text) }
            LiveDoor(state, someoneLive)
            OrbitIconButton(Ph.MagnifyingGlassBold, "Search", style = DiscStyle.Shadowed) { state.searchOpen = true }
        }
    }
}

@Composable
private fun FeedWord(state: OrbitState, menu: FeedMenu, text: TextStyle) {
    val haptic = LocalHapticFeedback.current
    val reduced = rememberReducedMotion()
    var here by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val shadow = overVideoShadow()
    Box(
        Modifier.heightIn(min = OrbitSpace.touch).onPlaced { here = it }
            .semantics { if (menu.open) collapse { menu.open = false; true } else expand { menu.byKey = true; menu.open = true; true } }
            // For keys and for people who listen to the screen. A finger is taken care of below, before it gets here.
            .noRippleClickable(onClickLabel = "Choose a feed", role = Role.DropdownList) { menu.byKey = true; menu.open = !menu.open }
            .pointerInput(state, menu) {
                pressSlideLetGo(menu, { here?.takeIf { it.isAttached }?.localToRoot(it) }, { haptic.performHapticFeedback(HapticFeedbackType.SegmentTick) }) { state.choose(it) }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        Row(
            Modifier.onSizeChanged { menu.word = it }.heightIn(min = OrbitSpace.touch).padding(horizontal = OrbitSpace.sm),
            horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xxs), verticalAlignment = Alignment.CenterVertically
        ) {
            AnimatedContent(
                state.feed, Modifier.weight(1f, fill = false), label = "feed", contentAlignment = Alignment.CenterStart,
                transitionSpec = {
                    val still = tween<Float>(if (reduced) 0 else OrbitMotion.COMPONENT_MS)
                    (fadeIn(still) + slideInVertically(tween(if (reduced) 0 else OrbitMotion.COMPONENT_MS, easing = OrbitMotion.easeOut)) { it / 4 }) togetherWith fadeOut(tween(0)) using SizeTransform(clip = false)
                }
            ) { feed -> Text(OrbitNav.homeFilters[feed], color = OrbitBone, style = text.copy(shadow = shadow), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }
            // Hidden under the open menu, or the two arrows show as one diamond.
            OverVideoIcon(Ph.CaretDownBold, OrbitBone, Modifier.size(OrbitIcon.button).graphicsLayer { alpha = if (menu.covering) 0f else 1f })
        }
    }
}

/** A tap opens the menu. Press, slide to a line and let go is one movement, so a menu costs no more than the words side by side did. */
private suspend fun PointerInputScope.pressSlideLetGo(menu: FeedMenu, inRoot: (Offset) -> Offset?, onLine: () -> Unit, onPick: (Int) -> Unit) = awaitEachGesture {
    val down = awaitFirstDown()
    down.consume()
    menu.byKey = false
    menu.open = true
    var slid = false
    try {
        while (true) {
            val finger = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
            if ((finger.position - down.position).getDistance() > viewConfiguration.touchSlop) slid = true
            val line = if (slid) inRoot(finger.position)?.let(menu::lineAt) else null
            if (finger.pressed) {
                if (line != menu.over) { menu.over = line; if (line != null) onLine() }
                finger.consume()
                continue
            }
            // Android takes the finger away for its own gestures. That is not letting go.
            val taken = finger.isConsumed
            finger.consume()
            val onTheWord = finger.position.x in 0f..size.width.toFloat() && finger.position.y in 0f..size.height.toFloat()
            if (line != null && !taken) { menu.open = false; onPick(line) } else if (slid && !onTheWord) menu.open = false
            break
        }
    } finally { menu.over = null }
}

/** The menu itself. It lies over all of Home, so a touch anywhere else closes it and does nothing more. */
@Composable
internal fun FeedMenuLayer(state: OrbitState, menu: FeedMenu) {
    val reduced = rememberReducedMotion()
    val shown by animateFloatAsState(if (menu.open) 1f else 0f, if (menu.open) OrbitMotion.component() else OrbitMotion.micro(), label = "feedMenu")
    LaunchedEffect(state.tab) { menu.open = false }
    BackHandler(menu.open) { menu.open = false }
    val covering = menu.open || shown != 0f
    SideEffect { menu.covering = covering }
    if (!covering) return
    Box(Modifier.fillMaxSize().then(if (!menu.open) Modifier else Modifier.semantics { onClick("Close") { menu.open = false; true } }.pointerInput(menu) { awaitEachGesture { awaitFirstDown().consume(); menu.open = false } })) {
        Column(
            Modifier.statusBarsPadding().padding(start = HeaderWord.edge, top = (OrbitFrame.topBar - OrbitSpace.touch) / 2, end = HeaderWord.edge, bottom = OrbitSpace.xs)
                .pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume() } }
                .semantics { paneTitle = "Feeds" }
                .verticalScroll(rememberScrollState())
        ) {
            // The word again in the same place, so its arrow turns. The one underneath is the one that is read out.
            Row(
                Modifier.clearAndSetSemantics {}.noFeedbackClickable("Close") { menu.open = false }.heightIn(min = OrbitSpace.touch).padding(horizontal = OrbitSpace.sm),
                horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xxs), verticalAlignment = Alignment.CenterVertically
            ) {
                Text(OrbitNav.homeFilters[state.feed], color = OrbitBone, style = menu.text.copy(shadow = overVideoShadow()), maxLines = 1, softWrap = false)
                Icon(Ph.CaretDownBold, null, tint = OrbitBone, modifier = Modifier.size(OrbitIcon.button).graphicsLayer { rotationZ = 180f * shown })
            }
            // A glass card that grows out of the word, with the video still showing through it.
            val shape = RoundedCornerShape(OrbitRadius.sheet)
            Column(
                Modifier.padding(top = OrbitSpace.xxs)
                    .graphicsLayer {
                        alpha = shown
                        val grow = if (reduced) 1f else 0.9f + 0.1f * shown
                        scaleX = grow; scaleY = grow
                        transformOrigin = TransformOrigin(0.15f, 0f)
                    }
                    .clip(shape).background(OrbitVoid.copy(alpha = 0.84f)).border(1.dp, OrbitBone.copy(alpha = OrbitAlpha.line), shape)
                    .width(IntrinsicSize.Max).widthIn(min = OrbitFrame.menuMin)
                    .padding(vertical = OrbitSpace.xs)
            ) {
                FeedLine(state, menu, FEED_ORBIT, Ph.PlanetBold)
                FeedLine(state, menu, FEED_NEARBY, Ph.MapPinBold)
                FeedLine(state, menu, FEED_DISCOVER, Ph.CompassBold)
                Spacer(Modifier.height(OrbitSpace.xs))
                FeedLine(state, menu, LINE_TUNE, Ph.SlidersHorizontalBold)
            }
        }
    }
}

@Composable
private fun FeedLine(state: OrbitState, menu: FeedMenu, line: Int, icon: ImageVector) {
    val feed = line != LINE_TUNE
    val on = feed && state.feed == line
    val focus = remember { FocusRequester() }
    if (on) LaunchedEffect(menu.open) { if (menu.open && menu.byKey) runCatching { focus.requestFocus() } }
    Row(
        Modifier.padding(horizontal = OrbitSpace.xs).fillMaxWidth().heightIn(min = OrbitSpace.touch).onPlaced { menu.placed(line, it) }
            .clip(CircleShape).background(if (on || menu.over == line) OrbitBone.copy(alpha = OrbitAlpha.line) else Color.Transparent)
            .focusRequester(focus)
            .noRippleClickable(role = if (feed) Role.RadioButton else Role.Button) { if (menu.open) { menu.open = false; state.choose(line) } }
            .then(if (feed) Modifier.semantics { selected = on } else Modifier)
            .padding(start = OrbitSpace.xxs, end = OrbitSpace.md),
        horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm), verticalAlignment = Alignment.CenterVertically
    ) {
        // Each choice is a small planet. The one you are on is lit.
        Box(Modifier.size(36.dp).background(if (on) OrbitSignal else OrbitBone.copy(alpha = OrbitAlpha.line), CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = if (on) OrbitVoid else OrbitBone, modifier = Modifier.size(20.dp))
        }
        Text(
            if (feed) OrbitNav.homeFilters[line] else "Tune Discover", color = OrbitBone, maxLines = 1, softWrap = false,
            style = OrbitText.body.copy(fontWeight = if (on) FontWeight.Bold else FontWeight.Medium), modifier = Modifier.weight(1f)
        )
    }
}
