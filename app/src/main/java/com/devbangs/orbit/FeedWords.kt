package com.devbangs.orbit

import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp

/** The words and marks that lie on a video in the feed. */
internal object FeedWords {
    /** One tappable part of a caption: "#tech" or "@ama". */
    data class Link(val from: Int, val to: Int, val word: String)

    // Not inside a word or an address, so mail@example.com and page.com/#top stay plain.
    private val links = Regex("(?<![\\p{L}\\p{N}_./@#&])(#[\\p{L}\\p{N}_]+|@[A-Za-z0-9_](?:[A-Za-z0-9_.]*[A-Za-z0-9_])?)")

    fun links(caption: String): List<Link> = links.findAll(caption).map { Link(it.range.first, it.range.last + 1, it.value) }.toList()

    /** Under an action: the number, or what it does while there is none. A zero only says that nobody is here. */
    fun count(n: Int, word: String): String = if (n > 0) SupabaseApi.compact(n) else word

    /** Whether a caption carries exactly this hashtag, and not only a longer one that starts the same. */
    fun hasTag(caption: String, tag: String): Boolean = links(caption).any { it.word.equals(tag, true) }
}

/**
 * Takes the finger over at least [reach] and only as much room as one line of words, so two lines can stand close and
 * both still be easy to hit.
 */
internal fun Modifier.closeSet(line: TextUnit): Modifier = layout { measurable, constraints ->
    val whole = measurable.measure(constraints.copy(minHeight = 0))
    val room = line.toPx().toInt().coerceIn(0, whole.height)
    layout(whole.width, room) { whole.place(0, -(whole.height - room) / 2) }
}

/** What somebody wrote under their video. Hashtags open the videos that carry them, names open that person. */
@Composable
internal fun FeedCaption(state: OrbitState, post: FeedPost) {
    val context = LocalContext.current
    var expanded by remember(post.key) { mutableStateOf(false) }
    var long by remember(post.key) { mutableStateOf(false) }
    val open by rememberUpdatedState { word: String ->
        if (word.startsWith("@")) state.openProfile(word.drop(1), deviceHandle(context))
        else { state.searchText = word; state.searchOpen = true }
    }
    // Closed, line breaks become spaces, or a short second line is cut off with room to spare.
    val shown = if (expanded) post.description else post.description.replace(Regex("\\s*\\n\\s*"), " ")
    val words = remember(shown) { linked(shown) { open(it) } }
    // The whole of it opens and closes, not only the small word at the end.
    Column(if (long || expanded) Modifier.heightIn(min = 44.dp).noRippleClickable(onClickLabel = if (expanded) "Show less" else "Show more") { expanded = !expanded } else Modifier) {
        Text(
            words, color = OrbitBone, style = OrbitText.body.copy(shadow = overVideoShadow()),
            maxLines = if (expanded) 10 else 2, overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!expanded) long = it.hasVisualOverflow }
        )
        if (long || expanded) Text(if (expanded) "less" else "more", color = OrbitBone, style = OrbitText.label)
    }
}

private fun linked(caption: String, onOpen: (String) -> Unit): AnnotatedString = buildAnnotatedString {
    var at = 0
    for (link in FeedWords.links(caption)) {
        append(caption.substring(at, link.from))
        withLink(LinkAnnotation.Clickable(link.word, TextLinkStyles(SpanStyle(fontWeight = FontWeight.Bold))) { onOpen(link.word) }) { append(link.word) }
        at = link.to
    }
    append(caption.substring(at))
}

internal val LiveLetters = OrbitText.micro.copy(fontWeight = FontWeight.Bold)
internal val LiveSide = 6.dp

/** LIVE, on somebody's photo or in the top line of Home. Always Signal. */
@Composable
internal fun LiveMark(modifier: Modifier = Modifier) = Text(
    "LIVE", color = OrbitVoid, style = LiveLetters, maxLines = 1, softWrap = false,
    modifier = modifier.clip(CircleShape).background(OrbitSignal).padding(horizontal = LiveSide, vertical = 2.dp)
)

/** The way to everybody who is live, beside search in the top line of Home. Always there: an outline, and Signal while somebody is live. */
@Composable
internal fun LiveDoor(state: OrbitState, someoneLive: Boolean, modifier: Modifier = Modifier) = Box(
    modifier.sizeIn(minWidth = OrbitSpace.touch, minHeight = OrbitSpace.touch).noRippleClickable(onClickLabel = "Who is live") { state.liveDiscoveryOpen = true }, contentAlignment = Alignment.Center
) {
    if (someoneLive) LiveMark() else Text(
        "LIVE", color = OrbitBone, style = LiveLetters.copy(shadow = overVideoShadow()), maxLines = 1, softWrap = false,
        modifier = Modifier.border(1.5.dp, OrbitBone, CircleShape).padding(horizontal = LiveSide, vertical = 2.dp)
    )
}

/** The photo of somebody who is live right now. Tapping it goes there. */
@Composable
internal fun LivePhoto(handle: String, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    Box(modifier.size(OrbitFrame.feedAction, 72.dp).noRippleClickable(onClickLabel = "Watch $handle live", onClick = onOpen)) {
        Box(Modifier.size(OrbitFrame.feedAction).border(2.dp, OrbitSignal, CircleShape), contentAlignment = Alignment.Center) {
            OrbitAvatar(handle, OrbitSpace.touch, Modifier.background(OrbitVoid.copy(alpha = OrbitAlpha.control), CircleShape))
        }
        LiveMark(Modifier.align(Alignment.TopCenter).padding(top = 46.dp).border(2.dp, OrbitVoid, CircleShape))
    }
}

/**
 * One-way Follow, under somebody's photo in the feed. Signal, because it is the one thing to press there, and only there while
 * there is something to press: it goes once you follow them or have asked to. Until your list has loaded nobody knows, so it
 * waits instead of showing up on people you follow already. Unfollowing is on their profile.
 */
@Composable
internal fun FollowPlus(state: OrbitState, handle: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val signedIn = Auth.email(context) != null
    val there = !signedIn || (state.followingReady && handle !in state.following && handle.lowercase() !in state.requested)
    // A tap turns the plus into a tick for a moment, then it leaves. Someone you already follow shows neither.
    var tapped by remember(handle) { mutableStateOf(false) }
    val ticked = tapped && handle in state.following
    LaunchedEffect(tapped) { if (tapped) { kotlinx.coroutines.delay(900); tapped = false } }
    val size by animateFloatAsState(if (there || ticked) 1f else 0f, if (rememberReducedMotion()) snap() else OrbitMotion.component(), label = "follow")
    val turn by animateFloatAsState(if (ticked) 1f else 0f, if (rememberReducedMotion()) snap() else OrbitMotion.component(), label = "tick")
    if (!there && !ticked && size == 0f) return
    // The mark is 24. What takes the tap for it is 44 and starts just under the middle of the photo.
    Box(
        modifier.size(44.dp).then(if (!there) Modifier else Modifier.noRippleClickable(onClickLabel = "Follow $handle", role = Role.Button) {
            if (!signedIn) state.promptSignIn("Sign in to follow people")
            else {
                haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                state.following.add(handle)
                tapped = true
                Notice.show("Following $handle", "Undo") { state.following.remove(handle) }
            }
        }),
        contentAlignment = Alignment.TopCenter
    ) {
        Box(Modifier.size(24.dp).graphicsLayer { scaleX = size; scaleY = size; alpha = size }.background(OrbitVoid, CircleShape), contentAlignment = Alignment.Center) {
            Box(Modifier.size(20.dp).background(OrbitSignal, CircleShape), contentAlignment = Alignment.Center) { Icon(
                    if (turn < 0.5f) Ph.PlusBold else Ph.CheckBold, null, tint = OrbitVoid,
                    modifier = Modifier.size(12.dp).graphicsLayer { rotationZ = if (turn < 0.5f) turn * 180f else (turn - 1f) * 180f }
                ) }
        }
    }
}

/** Goes into a live from the feed, as somebody watching. */
internal fun OrbitState.watchLive(stream: LiveStream) {
    liveAsHost = false
    liveRoom = stream
}

/** The live [handle] is doing now, if any. */
internal fun OrbitState.liveBy(handle: String): LiveStream? = if (!livesReachable) null else liveCatalog.firstOrNull { it.live && it.hostHandle.equals(handle, true) }
