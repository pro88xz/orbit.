package com.orbit.social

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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A comment held in memory for this session. Nothing is saved or sent to a server yet. */
class OrbitComment(
    val id: Long, val handle: String, val text: String,
    val parentId: Long? = null, val momentMs: Long? = null
) {
    val createdAt = System.currentTimeMillis()
    var liked by mutableStateOf(false)
}

private fun age(at: Long): String {
    val m = (System.currentTimeMillis() - at) / 60_000
    return if (m < 1) "now" else if (m < 60) "${m}m" else if (m < 1440) "${m / 60}h" else "${m / 1440}d"
}

private fun clock(ms: Long) = "%d:%02d".format(ms / 60_000, ms / 1000 % 60)

private val Sheet = Color(0xFF0C0C0E)
private val Field = Color(0xFF19191D)
private val Quiet = Color(0xFF9A9CA6)

/** Sits under the video, in the same window, so the clip keeps playing fully visible above it. */
@Composable
internal fun CommentsSheet(
    comments: MutableList<OrbitComment>,
    orbit: Map<String, Int>,
    creator: String,
    positionMs: () -> Long?,
    onSeek: (Long) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    var draft by remember { mutableStateOf("") }
    var replyTo by remember { mutableStateOf<OrbitComment?>(null) }
    var moment by remember { mutableStateOf<Long?>(null) }
    val open = remember { mutableStateMapOf<Long, Boolean>() }
    val list = rememberLazyListState()
    BackHandler(onBack = onDismiss)

    // Your orbit first (inner circle, then outer ring), newest first within each.
    val top = comments.filter { it.parentId == null }
        .sortedWith(compareBy<OrbitComment> { orbit[it.handle] ?: Int.MAX_VALUE }.thenByDescending { it.createdAt })
    val rows = top.flatMap { p ->
        listOf(p) + if (open[p.id] == true) comments.filter { it.parentId == p.id }.sortedBy { it.createdAt } else emptyList()
    }

    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(Sheet).navigationBarsPadding()) {
        Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Ph.PlanetBold, null, tint = OrbitAccent, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Comments", color = OrbitAccent, fontSize = 18.sp, fontWeight = FontWeight.Black)
            if (comments.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                Text("${comments.size}", color = Quiet, fontSize = 14.sp)
            }
            Spacer(Modifier.weight(1f))
            Text("✕", color = Quiet, fontSize = 18.sp, modifier = Modifier.clickable(onClickLabel = "Close comments", onClick = onDismiss).padding(12.dp))
        }

        if (rows.isEmpty()) {
            Column(
                Modifier.weight(1f).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text("Start the conversation", color = OrbitAccent, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text("Not synced yet: comments clear when you close Orbit.", color = Quiet, fontSize = 13.sp)
            }
        } else {
            LazyColumn(Modifier.weight(1f), state = list) {
                items(rows, key = { it.id }) { c ->
                    val replies = comments.count { it.parentId == c.id }
                    CommentRow(
                        c, orbit[c.handle], c.handle == creator,
                        replies = replies, expanded = open[c.id] == true,
                        onToggle = { open[c.id] = open[c.id] != true },
                        onReply = { replyTo = c; draft = if (c.parentId != null) "@${c.handle} " else "" },
                        onSeek = onSeek,
                        onDelete = {
                            comments.removeAll { it.id == c.id || it.parentId == c.id }
                            if (replyTo?.id == c.id || replyTo?.parentId == c.id) replyTo = null
                        }
                    )
                }
            }
        }

        replyTo?.let { r ->
            Text("Replying to ${r.handle}  ✕", color = Quiet, fontSize = 12.sp,
                modifier = Modifier.clickable { replyTo = null }.padding(horizontal = 20.dp, vertical = 4.dp))
        }
        // Mention suggestions while the last word starts with @.
        val word = draft.substringAfterLast(' ')
        if (word.startsWith("@")) {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
                (listOf(creator) + orbit.keys + comments.map { it.handle }).distinct()
                    .filter { it != "you" && it.startsWith(word.drop(1), ignoreCase = true) }
                    .forEach { h ->
                        Text("@$h", color = OrbitAccent, fontSize = 13.sp,
                            modifier = Modifier.clickable { draft = draft.dropLast(word.length) + "@$h " }.padding(6.dp))
                    }
            }
        }
        Text(
            moment?.let { "Pinned at ${clock(it)}  ✕" } ?: "Pin to this moment",
            color = if (moment != null) OrbitAccent else Quiet, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clickable { moment = if (moment == null) positionMs() else null }.padding(horizontal = 20.dp, vertical = 6.dp)
        )
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf("🔥", "😂", "😍", "👏", "🙌", "💫").forEach { e ->
                    Text(e, fontSize = 22.sp, modifier = Modifier.clickable { draft += e }.padding(6.dp))
                }
            }
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Bottom) {
                Box(Modifier.size(44.dp).clip(CircleShape).background(Field), contentAlignment = Alignment.Center) {
                    Text("Y", color = OrbitAccent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(10.dp))
                BasicTextField(
                    value = draft,
                    onValueChange = { draft = it.take(300) },
                    textStyle = TextStyle(color = OrbitAccent, fontSize = 15.sp),
                    cursorBrush = SolidColor(OrbitAccent),
                    maxLines = 4,
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(22.dp)).background(Field)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    decorationBox = { inner ->
                        Box {
                            if (draft.isEmpty()) Text("Add to the orbit…", color = Quiet, fontSize = 15.sp)
                            inner()
                        }
                    }
                )
                Spacer(Modifier.width(10.dp))
                // Same disc-in-a-ring shape as the Create button.
                Box(
                    Modifier.size(44.dp).alpha(if (draft.isBlank()) .35f else 1f)
                        .border(1.5.dp, OrbitAccent, CircleShape).padding(5.dp)
                        .clip(CircleShape).background(OrbitAccent)
                        .clickable(enabled = draft.isNotBlank(), onClickLabel = "Post comment") {
                            val parent = replyTo?.let { it.parentId ?: it.id }
                            comments.add(OrbitComment(System.nanoTime(), "you", draft.trim(), parent, moment))
                            if (parent != null) open[parent] = true
                            draft = ""; replyTo = null; moment = null
                        },
                    contentAlignment = Alignment.Center
                ) { Icon(Ph.PaperPlaneTiltFill, "Post comment", tint = OrbitOnAccent, modifier = Modifier.size(18.dp)) }
            }
    }
}

/** The avatar ring shows how close the person is: double for inner circle, single for outer ring. */
@Composable
private fun CommentRow(
    c: OrbitComment, ring: Int?, isCreator: Boolean, replies: Int, expanded: Boolean,
    onToggle: () -> Unit, onReply: () -> Unit, onSeek: (Long) -> Unit, onDelete: () -> Unit
) {
    Row(Modifier.fillMaxWidth().padding(start = if (c.parentId == null) 20.dp else 72.dp, end = 20.dp, top = 8.dp, bottom = 8.dp)) {
        Box(
            Modifier.size(40.dp)
                .then(if (ring != null) Modifier.border(1.5.dp, OrbitAccent, CircleShape) else Modifier)
                .padding(3.dp)
                .then(if (ring == RING_INNER) Modifier.border(1.dp, OrbitAccent, CircleShape) else Modifier)
                .padding(2.dp).clip(CircleShape).background(Field),
            contentAlignment = Alignment.Center
        ) { Text(c.handle.take(1).uppercase(), color = OrbitAccent, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(if (isCreator) "${c.handle} · creator" else c.handle, color = Quiet, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(c.text, color = OrbitAccent, fontSize = 15.sp, lineHeight = 20.sp)
            c.momentMs?.let {
                Text("▶ ${clock(it)}", color = OrbitAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable { onSeek(it) }.padding(vertical = 4.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Text(age(c.createdAt), color = Quiet, fontSize = 12.sp, modifier = Modifier.padding(vertical = 4.dp))
                Text("Reply", color = Quiet, fontSize = 12.sp, modifier = Modifier.clickable(onClick = onReply).padding(vertical = 4.dp))
                if (c.handle == "you") Text("Delete", color = Quiet, fontSize = 12.sp, modifier = Modifier.clickable(onClick = onDelete).padding(vertical = 4.dp))
            }
            if (replies > 0) {
                Text(if (expanded) "Hide replies" else "View $replies ${if (replies == 1) "reply" else "replies"}",
                    color = Quiet, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable(onClick = onToggle).padding(vertical = 6.dp))
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(
            if (c.liked) Ph.HeartFill else Ph.HeartBold, "Like comment",
            tint = if (c.liked) OrbitAccent else Quiet,
            modifier = Modifier.size(32.dp).clickable { c.liked = !c.liked }.padding(7.dp)
        )
            if (c.liked) Text("1", color = Quiet, fontSize = 11.sp)
        }
    }
}
