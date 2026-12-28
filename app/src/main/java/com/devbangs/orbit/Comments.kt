package com.devbangs.orbit

import androidx.compose.foundation.layout.fillMaxSize
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

/** Sits under the video, in the same window, so the clip keeps playing fully visible above it. */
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
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val me = remember { deviceHandle(context) }
    val signedIn = Auth.email(context) != null
    var draft by remember { mutableStateOf("") }
    var replyTo by remember { mutableStateOf<OrbitComment?>(null) }
    var moment by remember { mutableStateOf<Long?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var posting by remember { mutableStateOf(false) }
    val open = remember { mutableStateMapOf<String, Boolean>() }
    val list = rememberLazyListState()
    BackHandler(onBack = onDismiss)

    LaunchedEffect(videoUrl) {
        loading = true
        error = null
        val url = videoUrl
        if (url.isNullOrBlank()) {
            loading = false
            return@LaunchedEffect
        }
        val remote = SupabaseApi.fetchComments(context, url)
        if (remote == null) error = "Check your connection, then open them again."
        else {
            comments.clear()
            comments.addAll(remote)
            onCount(remote.size)
        }
        loading = false
    }

    val top = comments.filter { it.parentId == null }
        .sortedWith(compareBy<OrbitComment> { orbit[it.handle] ?: Int.MAX_VALUE }.thenByDescending { it.createdAt })
    val rows = top.flatMap { p ->
        listOf(p) + if (open[p.id] == true) comments.filter { it.parentId == p.id }.sortedBy { it.createdAt } else emptyList()
    }

    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(OrbitTheme.colors.bg).navigationBarsPadding()) {
        Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Ph.PlanetBold, null, tint = OrbitTheme.colors.accent, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Comments", color = OrbitTheme.colors.accent, fontSize = 18.sp, fontWeight = FontWeight.Black)
            if (comments.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                Text("${comments.size}", color = OrbitTheme.colors.muted, fontSize = 14.sp)
            }
            Spacer(Modifier.weight(1f))
            Text("✕", color = OrbitTheme.colors.muted, fontSize = 18.sp, modifier = Modifier.noRippleClickable(onClickLabel = "Close comments", onClick = onDismiss).padding(12.dp))
        }

        when {
            loading -> Box(Modifier.weight(1f).fillMaxWidth()) { SkeletonList("Loading comments", rows = 4) }
            rows.isEmpty() -> {
                Column(
                    Modifier.weight(1f).fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(if (error != null) "Comments didn't load" else "Start the conversation", color = OrbitTheme.colors.accent, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text(error ?: "Comments are saved to your account.", color = OrbitTheme.colors.muted, fontSize = 13.sp)
                }
            }
            else -> {
                LazyColumn(Modifier.weight(1f), state = list) {
                    items(rows, key = { it.id }) { c ->
                        val replies = comments.count { it.parentId == c.id }
                        CommentRow(
                            c, orbit[c.handle], c.handle == creator,
                            replies = replies, expanded = open[c.id] == true,
                            mine = c.handle == me,
                            onToggle = { open[c.id] = open[c.id] != true },
                            onReply = { replyTo = c; draft = if (c.parentId != null) "@${c.handle} " else "" },
                            onSeek = onSeek,
                            onOpenProfile = { onOpenProfile(c.handle) },
                            onLike = {
                                if (!signedIn) { Notice.show("Sign in to like comments"); return@CommentRow }
                                val next = !c.liked
                                val previous = c.likeCount
                                c.liked = next
                                c.likeCount = (previous + if (next) 1 else -1).coerceAtLeast(0)
                                scope.launch {
                                    if (!SupabaseApi.setCommentLike(context, c.id, next)) {
                                        c.liked = !next
                                        c.likeCount = previous
                                        Notice.show("Couldn't update that like")
                                    }
                                }
                            },
                            onReport = { onReport(c) },
                            onDelete = {
                                val snapshot = comments.filter { it.id == c.id || it.parentId == c.id }
                                comments.removeAll { it.id == c.id || it.parentId == c.id }
                                if (replyTo?.id == c.id || replyTo?.parentId == c.id) replyTo = null
                                onCount(comments.size)
                                scope.launch {
                                    if (!SupabaseApi.deleteComment(context, c.id)) {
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
        }

        replyTo?.let { r ->
            Text("Replying to ${r.handle}  ✕", color = OrbitTheme.colors.muted, fontSize = 12.sp,
                modifier = Modifier.noRippleClickable { replyTo = null }.padding(horizontal = 20.dp, vertical = 4.dp))
        }
        val word = draft.substringAfterLast(' ')
        if (word.startsWith("@")) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
                (listOf(creator) + orbit.keys + comments.map { it.handle }).distinct()
                    .filter { it != "you" && it.startsWith(word.drop(1), ignoreCase = true) }
                    .forEach { h ->
                        Text("@$h", color = OrbitTheme.colors.accent, fontSize = 13.sp,
                            modifier = Modifier.noRippleClickable { draft = draft.dropLast(word.length) + "@$h " }.padding(6.dp))
                    }
            }
        }
        Text(
            moment?.let { "Pinned at ${clock(it)}  ✕" } ?: "Pin to this moment",
            color = if (moment != null) OrbitTheme.colors.accent else OrbitTheme.colors.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.noRippleClickable { moment = if (moment == null) positionMs() else null }.padding(horizontal = 20.dp, vertical = 6.dp)
        )
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf("🔥", "😂", "😍", "👏", "🙌", "💫").forEach { e ->
                    Text(e, fontSize = 22.sp, modifier = Modifier.noRippleClickable { draft += e }.padding(6.dp))
                }
            }
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Bottom) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape).background(OrbitTheme.colors.bg)
                        .border(1.dp, OrbitTheme.colors.line, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(me.take(1).uppercase(), color = OrbitTheme.colors.accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(10.dp))
                BasicTextField(
                    value = draft,
                    onValueChange = { draft = it.take(300) },
                    textStyle = TextStyle(color = OrbitTheme.colors.accent, fontSize = 15.sp),
                    cursorBrush = SolidColor(OrbitTheme.colors.accent),
                    maxLines = 4,
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(22.dp)).background(OrbitTheme.colors.bg)
                        .border(1.dp, OrbitTheme.colors.line, RoundedCornerShape(22.dp))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    decorationBox = { inner ->
                        Box {
                            if (draft.isEmpty()) Text("Add to the orbit…", color = OrbitTheme.colors.muted, fontSize = 15.sp)
                            inner()
                        }
                    }
                )
                Spacer(Modifier.width(10.dp))
                Box(
                    Modifier.size(44.dp).alpha(if (draft.isBlank() || posting) .35f else 1f)
                        .border(1.5.dp, OrbitTheme.colors.accent, CircleShape).padding(5.dp)
                        .clip(CircleShape).background(OrbitTheme.colors.accent)
                        .noRippleClickable(enabled = draft.isNotBlank() && !posting, onClickLabel = "Post comment") {
                            if (!signedIn) { Notice.show("Sign in to comment"); return@noRippleClickable }
                            val url = videoUrl ?: return@noRippleClickable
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
                                    Notice.show(answer.refusal ?: "Couldn't post that comment")
                                } else {
                                    comments.add(saved)
                                    onCount(comments.size)
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) { Icon(Ph.PaperPlaneTiltFill, "Post comment", tint = OrbitTheme.colors.onAccent, modifier = Modifier.size(18.dp)) }
            }
    }
}

@Composable
private fun CommentRow(
    c: OrbitComment, ring: Int?, isCreator: Boolean, replies: Int, expanded: Boolean, mine: Boolean,
    onToggle: () -> Unit, onReply: () -> Unit, onSeek: (Long) -> Unit, onLike: () -> Unit, onDelete: () -> Unit, onReport: () -> Unit,
    onOpenProfile: () -> Unit = {}
) {
    Row(Modifier.fillMaxWidth().padding(start = if (c.parentId == null) 20.dp else 72.dp, end = 20.dp, top = 8.dp, bottom = 8.dp)) {
        Box(
            Modifier.size(40.dp)
                .clip(CircleShape).background(OrbitTheme.colors.bg)
                .noRippleClickable(onClick = onOpenProfile),
            contentAlignment = Alignment.Center
        ) {
            Text(c.handle.take(1).uppercase(), color = OrbitTheme.colors.accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            AvatarPhoto(c.handle, Modifier.fillMaxSize().clip(CircleShape))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                if (isCreator) "${c.handle} · creator" else c.handle,
                color = OrbitTheme.colors.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.noRippleClickable(onClick = onOpenProfile)
            )
            Text(c.text, color = OrbitTheme.colors.accent, fontSize = 15.sp, lineHeight = 20.sp)
            c.momentMs?.let {
                Text("▶ ${clock(it)}", color = OrbitTheme.colors.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.noRippleClickable { onSeek(it) }.padding(vertical = 4.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Text(age(c.createdAt), color = OrbitTheme.colors.muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 4.dp))
                Text("Reply", color = OrbitTheme.colors.muted, fontSize = 12.sp, modifier = Modifier.noRippleClickable(onClick = onReply).padding(vertical = 4.dp))
                if (!mine && !c.id.startsWith("local-")) Text("Report", color = OrbitTheme.colors.muted, fontSize = 12.sp, modifier = Modifier.noRippleClickable(onClick = onReport).padding(vertical = 4.dp))
                if (mine) Text("Delete", color = OrbitTheme.colors.muted, fontSize = 12.sp, modifier = Modifier.noRippleClickable(onClick = onDelete).padding(vertical = 4.dp))
            }
            if (replies > 0) {
                Text(if (expanded) "Hide replies" else "View $replies ${if (replies == 1) "reply" else "replies"}",
                    color = OrbitTheme.colors.muted, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.noRippleClickable(onClick = onToggle).padding(vertical = 6.dp))
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(
            if (c.liked) Ph.HeartFill else Ph.HeartBold, "Like comment",
            tint = if (c.liked) OrbitTheme.colors.accent else OrbitTheme.colors.muted,
            modifier = Modifier.size(32.dp).noRippleClickable(onClick = onLike).padding(7.dp)
        )
            if (c.likeCount > 0) Text("${c.likeCount}", color = OrbitTheme.colors.muted, fontSize = 11.sp)
        }
    }
}
