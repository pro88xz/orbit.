package com.devbangs.orbit

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** A comment from the server, shown immediately with optimistic updates. */
class OrbitComment(
    val id: String, val handle: String, val text: String,
    val parentId: String? = null, val momentMs: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    likeCount: Int = 0,
    val authorId: String? = null
) {
    var liked by mutableStateOf(false)
    var likeCount by mutableIntStateOf(likeCount)
}

private fun age(at: Long): String {
    val m = (System.currentTimeMillis() - at) / 60_000
    return if (m < 1) "now" else if (m < 60) "${m}m" else if (m < 1440) "${m / 60}h" else "${m / 1440}d"
}

private fun clock(ms: Long) = "%d:%02d".format(ms / 60_000, ms / 1000 % 60)

/**
 * One number moves the comments and the video together: 0 is closed and 1 is open. The finger, the back gesture and
 * the closing animation all change this number and nothing else does, so the two can never come apart or jump.
 *
 * The video is drawn smaller, not laid out smaller. Laying it out again on every frame is what used to stutter.
 */
internal class CommentStage {
    /** The movement itself, while comments are open. The sheet reads the same one, so neither is ever a frame behind. */
    var movement by mutableStateOf<Animatable<Float, androidx.compose.animation.core.AnimationVector1D>?>(null)
    val open: Float get() = movement?.value ?: 0f
    /** How much of the screen the comments take, in pixels: from the bottom, or from the right when [beside]. */
    var space by mutableFloatStateOf(0f)
    var beside by mutableStateOf(false)

    /** Buttons and words over the video are gone by the time the sheet is half way. */
    val chrome: Float get() = (1f - open * 2f).coerceIn(0f, 1f)

    /** Size and move of a video of [width] by [height] whose page starts at the top of the screen. [top] is the space for the clock. */
    fun place(width: Float, height: Float, screen: Float, top: Float): Triple<Float, Float, Float> {
        if (open <= 0f || height <= 0f) return Triple(1f, 0f, 0f)
        if (beside) return Triple(1f, -space / 2f * open, 0f)
        val room = (screen - space - top).coerceAtLeast(height * 0.2f)
        val small = (room / height).coerceAtMost(1f)
        return Triple(1f + (small - 1f) * open, 0f, top * open)
    }
}

internal val LocalCommentStage = compositionLocalOf { CommentStage() }

/** Puts comments over what is playing, or beside it on a wide screen. */
@Composable
internal fun BoxScope.CommentsHost(state: OrbitState, post: FeedPost, themedDark: Boolean) {
    val context = LocalContext.current
    val stage = LocalCommentStage.current
    val window = orbitWindow
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val reduced = rememberReducedMotion()
    val beside = window.sidePanel
    val progress = remember(post.key) { Animatable(0f) }
    var closing by remember(post.key) { mutableStateOf(false) }
    val glide = if (reduced) tween<Float>(0) else spring(Spring.DampingRatioNoBouncy, 420f)
    fun close(speed: Float = 0f) {
        if (closing) return
        closing = true
        scope.launch {
            progress.animateTo(0f, glide, speed)
            state.commentsFor = null
        }
    }
    DisposableEffect(progress) {
        stage.movement = progress
        onDispose { if (stage.movement === progress) stage.movement = null }
    }
    LaunchedEffect(post.key) { progress.animateTo(1f, glide) }
    BackHandler { close() }

    BoxWithConstraints(Modifier.matchParentSize()) {
        val screen = constraints.maxHeight.toFloat()
        val clock = WindowInsets.statusBars.getTop(density).toFloat()
        val keyboard = WindowInsets.ime.getBottom(density).toFloat()
        val wide = with(density) { 400.dp.toPx() }.coerceAtMost(constraints.maxWidth * 0.5f)
        // On top of the keyboard there has to be room for a comment and the field. The video keeps at least a fifth.
        val tall = maxOf(screen * 0.62f, if (keyboard > 0f) keyboard + with(density) { 320.dp.toPx() } else 0f).coerceAtMost((screen - clock) * 0.8f)
        // A fold across the middle decides it instead: the video above, the words on the half that lies flat.
        val folded = if (window.posture == Posture.Tabletop) screen - with(density) { window.hinge.toPx() } else 0f
        val space = if (beside) wide else if (folded > 0f) maxOf(folded, if (keyboard > 0f) tall else 0f) else tall
        SideEffect { stage.space = space; stage.beside = beside }

        // The part of the video you can still see. A tap there closes the comments.
        Box(Modifier.fillMaxSize().noFeedbackClickable("Close comments") { close() })

        fun drag(by: Float) { scope.launch { progress.snapTo((progress.value - by / space).coerceIn(0f, 1f)) } }
        fun settle(speed: Float) {
            if (speed > 900f || (progress.value < 0.65f && speed > -300f)) close(-speed / space) else scope.launch { progress.animateTo(1f, glide, -speed / space) }
        }
        val pull = remember(space) {
            object : NestedScrollConnection {
                // Pulling down at the top of the list pulls the sheet. Pushing back up returns it before the list moves.
                override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
                    if (!beside && available.y < 0 && progress.value < 1f) { drag(available.y); Offset(0f, available.y) } else Offset.Zero
                override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
                    if (!beside && available.y > 0 && source == NestedScrollSource.UserInput) { drag(available.y); Offset(0f, available.y) } else Offset.Zero
                override suspend fun onPreFling(available: Velocity): Velocity =
                    if (!beside && progress.value < 1f) { settle(available.y); available } else Velocity.Zero
            }
        }
        Box(
            Modifier.align(if (beside) Alignment.CenterEnd else Alignment.BottomCenter)
                .then(
                    if (beside) Modifier.width(with(density) { wide.toDp() }).fillMaxHeight()
                    else Modifier.widthIn(max = OrbitFrame.sheetMax).fillMaxWidth().height(with(density) { space.toDp() })
                )
                .graphicsLayer { if (beside) translationX = size.width * (1f - progress.value) else translationY = size.height * (1f - progress.value) }
                .nestedScroll(pull)
                .semantics { paneTitle = "Comments" }
        ) {
            Themed(themedDark) {
                CommentsSheet(
                    comments = state.comments.getOrPut(post.key) { mutableStateListOf() },
                    orbit = state.orbit,
                    creator = post.handle,
                    videoUrl = post.videoUrl,
                    onReport = { comment ->
                        if (Auth.email(context) == null) state.promptSignIn("Sign in to report")
                        else state.reporting = ReportTarget("comment", comment.id, comment.handle)
                    },
                    positionMs = { state.player?.currentPosition },
                    onSeek = { state.player?.seekTo(it) },
                    onDismiss = { close() },
                    onCount = { state.commentCounts[post.key] = it },
                    onOpenProfile = { handle -> state.openProfile(handle, deviceHandle(context)) },
                    beside = beside,
                    grip = Modifier.draggable(rememberDraggableState { drag(it) }, Orientation.Vertical, enabled = !beside, onDragStopped = { settle(it) })
                )
            }
        }
    }
}

private val quickWords = listOf("🔥", "😂", "😍", "👏", "🙌", "💫")

/** The comments themselves. [grip] goes on the part that can be pulled. */
@Composable
internal fun CommentsSheet(
    comments: MutableList<OrbitComment>,
    orbit: Map<String, Int>,
    creator: String,
    videoUrl: String?,
    onReport: (OrbitComment) -> Unit,
    positionMs: () -> Long?,
    onSeek: (Long) -> Unit,
    onDismiss: () -> Unit,
    onCount: (Int) -> Unit = {},
    onOpenProfile: (String) -> Unit = {},
    beside: Boolean = false,
    grip: Modifier = Modifier,
    modifier: Modifier = Modifier
) {
    val c = OrbitTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val me = remember { deviceHandle(context) }
    val signedIn = Auth.email(context) != null
    var draft by rememberSaveable { mutableStateOf("") }
    var replyTo by remember { mutableStateOf<OrbitComment?>(null) }
    var moment by remember { mutableStateOf<Long?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var posting by remember { mutableStateOf(false) }
    val open = remember { mutableStateMapOf<String, Boolean>() }
    val list = rememberLazyListState()

    LaunchedEffect(videoUrl, Net.returns) {
        loading = comments.isEmpty()
        error = null
        val url = videoUrl
        if (url.isNullOrBlank()) {
            loading = false
            return@LaunchedEffect
        }
        val remote = SupabaseApi.fetchComments(context, url)
        if (remote == null) error = if (Net.offline) "They'll load when you're connected again." else "Check your connection, then open them again."
        else {
            val waiting = comments.filter { it.id.startsWith("local-") }
            comments.clear()
            comments.addAll(remote + waiting)
            onCount(comments.size)
        }
        loading = false
    }

    fun post() {
        if (draft.isBlank() || posting) return
        if (!signedIn) { Notice.show("Sign in to comment"); return }
        val url = videoUrl ?: return
        val answering = replyTo
        val parent = answering?.let { it.parentId ?: it.id }
        val text = draft.trim()
        val pending = OrbitComment("local-${System.nanoTime()}", me, text, parent, moment)
        comments.add(pending)
        if (parent != null) open[parent] = true
        draft = ""; replyTo = null; moment = null
        onCount(comments.size)
        posting = true
        scope.launch {
            val answer = SupabaseApi.postComment(context, url, text, parent, pending.momentMs)
            val saved = answer.got
            posting = false
            comments.removeAll { it.id == pending.id }
            if (saved == null) {
                onCount(comments.size)
                // Their words go back in the box, unless they have started on something else.
                if (draft.isBlank()) { draft = text; replyTo = answering; moment = pending.momentMs }
                Notice.show(answer.refusal ?: if (Net.offline) "You're offline. Your comment is still here." else "Couldn't post that comment")
            } else {
                comments.add(saved)
                onCount(comments.size)
            }
        }
    }

    val top = comments.filter { it.parentId == null }
        .sortedWith(compareBy<OrbitComment> { orbit[it.handle] ?: Int.MAX_VALUE }.thenByDescending { it.createdAt })
    val rows = top.flatMap { p ->
        listOf(p) + if (open[p.id] == true) comments.filter { it.parentId == p.id }.sortedBy { it.createdAt } else emptyList()
    }

    val shape = if (beside) androidx.compose.ui.graphics.RectangleShape else RoundedCornerShape(topStart = OrbitRadius.sheet, topEnd = OrbitRadius.sheet)
    Column(
        modifier.fillMaxSize().clip(shape).background(c.bg)
            // Comes to an end just above the keyboard, which already covers the space for the gesture bar.
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime).only(WindowInsetsSides.Bottom))
            .then(if (beside) Modifier.statusBarsPadding() else Modifier)
    ) {
        Column(grip.fillMaxWidth()) {
            if (!beside) SheetHandle()
            Row(Modifier.fillMaxWidth().height(OrbitSpace.touch).padding(start = OrbitSpace.gutter, end = OrbitSpace.xs), verticalAlignment = Alignment.CenterVertically) {
                Text("Comments", color = c.ink, style = OrbitText.section, modifier = Modifier.semantics { heading() })
                if (comments.isNotEmpty()) Text(
                    SupabaseApi.compact(comments.size), color = c.muted, style = OrbitText.body.merge(OrbitType.tabular), modifier = Modifier.padding(start = OrbitSpace.xs)
                )
                Spacer(Modifier.weight(1f))
                OrbitIconButton(Ph.XBold, "Close comments", glyph = OrbitIcon.button, tint = c.muted, onClick = onDismiss)
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
        }

        when {
            loading -> Box(Modifier.weight(1f).fillMaxWidth()) { SkeletonList("Loading comments", rows = 4) }
            rows.isEmpty() -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = OrbitSpace.xxl)) {
                    Text(if (error != null) "Comments didn't load" else "Start the conversation", color = c.ink, style = OrbitText.section, textAlign = TextAlign.Center)
                    Text(
                        error ?: "Say what you think, or pin your words to a moment in the video.",
                        color = c.muted, style = OrbitText.body, textAlign = TextAlign.Center, modifier = Modifier.padding(top = OrbitSpace.xxs)
                    )
                }
            }
            else -> LazyColumn(Modifier.weight(1f).fillMaxWidth().scrollMark(list), state = list, contentPadding = PaddingValues(vertical = OrbitSpace.xs)) {
                items(rows, key = { it.id }) { comment ->
                    CommentRow(
                        comment, isCreator = comment.handle == creator,
                        replies = if (comment.parentId == null) comments.count { it.parentId == comment.id } else 0,
                        expanded = open[comment.id] == true,
                        mine = comment.handle == me,
                        modifier = Modifier.animateItem(),
                        onToggle = { open[comment.id] = open[comment.id] != true },
                        onReply = { replyTo = comment; if (comment.parentId != null && draft.isBlank()) draft = "@${comment.handle} " },
                        onSeek = onSeek,
                        onOpenProfile = { onOpenProfile(comment.handle) },
                        onLike = {
                            if (!signedIn) { Notice.show("Sign in to like comments"); return@CommentRow }
                            val next = !comment.liked
                            val previous = comment.likeCount
                            comment.liked = next
                            comment.likeCount = (previous + if (next) 1 else -1).coerceAtLeast(0)
                            scope.launch {
                                if (!SupabaseApi.setCommentLike(context, comment.id, next)) {
                                    comment.liked = !next
                                    comment.likeCount = previous
                                    Notice.show("Couldn't update that like")
                                }
                            }
                        },
                        onReport = { onReport(comment) },
                        onDelete = {
                            val snapshot = comments.filter { it.id == comment.id || it.parentId == comment.id }
                            comments.removeAll { it.id == comment.id || it.parentId == comment.id }
                            if (replyTo?.id == comment.id || replyTo?.parentId == comment.id) replyTo = null
                            onCount(comments.size)
                            scope.launch {
                                if (!SupabaseApi.deleteComment(context, comment.id)) {
                                    comments.addAll(snapshot)
                                    onCount(comments.size)
                                    Notice.show("Couldn't delete that comment")
                                }
                            }
                        }
                    )
                }
            }
        }

        Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
        AboutToSay(replyTo != null) { replyTo?.let { r -> Said("Replying to ${r.handle}", "Stop replying") { replyTo = null } } }
        AboutToSay(moment != null) { moment?.let { m -> Said("Pinned at ${clock(m)}", "Remove the pin") { moment = null } } }
        val word = draft.substringAfterLast(' ')
        if (word.startsWith("@")) {
            val names = (listOf(creator) + orbit.keys + comments.map { it.handle }).distinct().filter { it != me && it.startsWith(word.drop(1), ignoreCase = true) }.take(8)
            if (names.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = OrbitSpace.md), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
                names.forEach { h -> OrbitChip("@$h", on = false) { draft = draft.dropLast(word.length) + "@$h " } }
            }
        } else Row(Modifier.fillMaxWidth().padding(horizontal = OrbitSpace.sm), horizontalArrangement = Arrangement.SpaceBetween) {
            quickWords.forEach { e ->
                Box(Modifier.size(OrbitSpace.touch).noRippleClickable(onClickLabel = "Add $e") { draft += e }, contentAlignment = Alignment.Center) { Text(e, style = OrbitText.title) }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(start = OrbitSpace.md, end = OrbitSpace.md, bottom = OrbitSpace.xs),
            verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)
        ) {
            Box(Modifier.height(OrbitFrame.field), contentAlignment = Alignment.Center) { OrbitAvatar(me, OrbitPhoto.small) }
            OrbitField(
                draft, { draft = it.take(300) }, "Add a comment", Modifier.weight(1f).animateContentSize(tween(OrbitMotion.MICRO_MS)).sendsOnEnter { post() }, lines = 4,
                options = KeyboardOptions(imeAction = ImeAction.Send), actions = KeyboardActions(onSend = { post() }),
                trailing = {
                    // Ties the words to what is on screen now. Anyone who taps the time is taken there.
                    if (moment == null) OrbitIconButton(Ph.TimerBold, "Pin to this moment", glyph = OrbitIcon.button, tint = c.muted) { moment = positionMs() }
                }
            )
            AnimatedVisibility(draft.isNotBlank(), enter = fadeIn(tween(OrbitMotion.MICRO_MS)), exit = fadeOut(tween(OrbitMotion.MICRO_MS))) {
                OrbitIconButton(Ph.PaperPlaneTiltFill, "Post comment", style = DiscStyle.Signal, glyph = OrbitIcon.button, enabled = !posting) { post() }
            }
        }
    }
}

@Composable
private fun AboutToSay(on: Boolean, content: @Composable () -> Unit) =
    AnimatedVisibility(on, enter = expandVertically(tween(OrbitMotion.COMPONENT_MS)) + fadeIn(), exit = shrinkVertically(tween(OrbitMotion.COMPONENT_MS)) + fadeOut()) { content() }

/** What the next comment is attached to, with a way to take it off. */
@Composable
private fun Said(words: String, undo: String, onUndo: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = OrbitSpace.gutter, end = OrbitSpace.xs), verticalAlignment = Alignment.CenterVertically) {
        Text(words, color = OrbitTheme.colors.muted, style = OrbitText.label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        OrbitIconButton(Ph.XBold, undo, glyph = OrbitIcon.small, tint = OrbitTheme.colors.muted, onClick = onUndo)
    }
}

@Composable
private fun CommentRow(
    comment: OrbitComment, isCreator: Boolean, replies: Int, expanded: Boolean, mine: Boolean, modifier: Modifier = Modifier,
    onToggle: () -> Unit, onReply: () -> Unit, onSeek: (Long) -> Unit, onLike: () -> Unit, onDelete: () -> Unit, onReport: () -> Unit,
    onOpenProfile: () -> Unit
) {
    val c = OrbitTheme.colors
    val reply = comment.parentId != null
    val waiting = comment.id.startsWith("local-")
    val photo = if (reply) OrbitPhoto.inline else OrbitPhoto.small
    var menu by remember { mutableStateOf(false) }
    // Hold, or right-click, for the rest. Answers line up under the words they answer.
    Row(
        modifier.fillMaxWidth().noRippleCombinedClickable(onLongClick = { if (!waiting) menu = true }, onClick = onReply, onClickLabel = "Reply to ${comment.handle}")
            .padding(start = OrbitSpace.gutter + if (reply) OrbitPhoto.small + OrbitSpace.sm else 0.dp, end = OrbitSpace.xs, top = OrbitSpace.xs)
    ) {
        // The photo and the gap after it take the tap together.
        Box(Modifier.size(photo + if (reply) OrbitSpace.md else OrbitSpace.sm, OrbitSpace.touch).noRippleClickable(onClickLabel = "Open ${comment.handle}", role = Role.Button, onClick = onOpenProfile)) { OrbitAvatar(comment.handle, photo) }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
                Text(
                    comment.handle, color = c.muted, style = OrbitText.label, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (isCreator) Text(
                    "Creator", color = c.ink, style = OrbitText.micro,
                    modifier = Modifier.clip(CircleShape).background(c.ink.copy(alpha = OrbitAlpha.fill)).padding(horizontal = OrbitSpace.xs)
                )
                Text(if (waiting) "Posting" else age(comment.createdAt), color = c.muted, style = OrbitText.meta.merge(OrbitType.tabular), maxLines = 1, softWrap = false)
            }
            Text(comment.text, color = c.ink, style = OrbitText.body, modifier = Modifier.padding(top = 2.dp))
            comment.momentMs?.let { OrbitButton(clock(it), size = ButtonSize.Small, icon = Ph.PlayFill, modifier = Modifier.semantics { contentDescription = "Go to ${clock(it)}" }) { onSeek(it) } }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.height(44.dp).defaultMinSize(minWidth = OrbitSpace.touch).noRippleClickable(role = Role.Button, onClick = onReply), contentAlignment = Alignment.CenterStart) { Text("Reply", color = c.muted, style = OrbitText.label) }
                if (replies > 0) Row(
                    Modifier.height(44.dp).noRippleClickable(role = Role.Button, onClick = onToggle), verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.width(OrbitSpace.md).height(1.dp).background(c.ink.copy(alpha = OrbitAlpha.edge)))
                    Text(if (expanded) "Hide replies" else "$replies ${if (replies == 1) "reply" else "replies"}", color = c.ink, style = OrbitText.label, modifier = Modifier.padding(start = OrbitSpace.xs))
                }
            }
        }
        Box {
            Column(
                Modifier.width(OrbitSpace.touch).heightIn(min = OrbitSpace.touch).noRippleClickable(onClickLabel = if (comment.liked) "Unlike" else "Like", role = Role.Button, enabled = !waiting, onClick = onLike),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
            ) {
                Icon(if (comment.liked) Ph.HeartFill else Ph.HeartBold, "Like comment", tint = if (comment.liked) OrbitHeartRed else c.muted, modifier = Modifier.size(OrbitIcon.button))
                if (comment.likeCount > 0) Text(SupabaseApi.compact(comment.likeCount), color = c.muted, style = OrbitText.micro.merge(OrbitType.tabular))
            }
            DropdownMenu(menu, onDismissRequest = { menu = false }, containerColor = c.panel, border = androidx.compose.foundation.BorderStroke(1.dp, c.line)) {
                DropdownMenuItem(text = { Text("Reply", color = c.ink, style = OrbitText.body) }, onClick = { menu = false; onReply() })
                if (mine) DropdownMenuItem(text = { Text("Delete", color = c.clay, style = OrbitText.body) }, onClick = { menu = false; onDelete() })
                else DropdownMenuItem(text = { Text("Report", color = c.ink, style = OrbitText.body) }, onClick = { menu = false; onReport() })
            }
        }
    }
}
