package com.devbangs.orbit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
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
    val words = remember(post.description) { linked(post.description) { open(it) } }
    // The whole of it opens and closes, not only the small word at the end.
    Column(if (long) Modifier.heightIn(min = 44.dp).noRippleClickable(onClickLabel = if (expanded) "Show less" else "Show more") { expanded = !expanded } else Modifier) {
        Text(
            words, color = OrbitBone, style = OrbitText.body.copy(shadow = overVideoShadow()),
            maxLines = if (expanded) 10 else 2, overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!expanded) long = it.hasVisualOverflow }
        )
        if (long) Text(if (expanded) "less" else "more", color = OrbitBone, style = OrbitText.label)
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

/** The way to everybody who is live, beside search in the top line of Home. Only there while somebody is. */
@Composable
internal fun LiveDoor(state: OrbitState, modifier: Modifier = Modifier) = Box(
    modifier.sizeIn(minWidth = OrbitSpace.touch, minHeight = OrbitSpace.touch).noRippleClickable(onClickLabel = "Who is live") { state.liveDiscoveryOpen = true }, contentAlignment = Alignment.Center
) { LiveMark() }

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

/** Goes into a live from the feed, as somebody watching. */
internal fun OrbitState.watchLive(stream: LiveStream) {
    liveAsHost = false
    liveRoom = stream
}

/** The live [handle] is doing now, if any. */
internal fun OrbitState.liveBy(handle: String): LiveStream? = if (!livesReachable) null else liveCatalog.firstOrNull { it.live && it.hostHandle.equals(handle, true) }
