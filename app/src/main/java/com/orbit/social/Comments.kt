package com.orbit.social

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
class OrbitComment(val id: Long, val handle: String, val text: String) {
    var liked by mutableStateOf(false)
}

private val Sheet = Color(0xFF0C0C0E)
private val Field = Color(0xFF19191D)
private val Quiet = Color(0xFF9A9CA6)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CommentsSheet(
    comments: MutableList<OrbitComment>,
    orbit: Map<String, Int>,
    creator: String,
    onDismiss: () -> Unit
) {
    var draft by remember { mutableStateOf("") }
    val list = rememberLazyListState()
    LaunchedEffect(comments.size) { if (comments.isNotEmpty()) list.animateScrollToItem(0) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Sheet,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.72f).imePadding()) {
            Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Ph.PlanetBold, null, tint = OrbitAccent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Comments", color = OrbitAccent, fontSize = 18.sp, fontWeight = FontWeight.Black)
                if (comments.isNotEmpty()) {
                    Spacer(Modifier.width(8.dp))
                    Text("${comments.size}", color = Quiet, fontSize = 14.sp)
                }
            }
            Spacer(Modifier.height(12.dp))

            if (comments.isEmpty()) {
                Column(
                    Modifier.weight(1f).fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        Modifier.size(84.dp).border(1.dp, OrbitAccent.copy(alpha = .25f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) { Icon(Ph.ChatCircleBold, null, tint = OrbitAccent, modifier = Modifier.size(32.dp)) }
                    Spacer(Modifier.height(14.dp))
                    Text("Start the conversation", color = OrbitAccent, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text("Not synced yet: comments clear when you close Orbit.", color = Quiet, fontSize = 13.sp)
                }
            } else {
                LazyColumn(Modifier.weight(1f), state = list) {
                    items(comments, key = { it.id }) { c ->
                        CommentRow(c, orbit[c.handle], c.handle == creator) { draft = "@${c.handle} " }
                    }
                }
            }

            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf("🔥", "😂", "😍", "👏", "🙌", "💫").forEach { e ->
                    Text(e, fontSize = 22.sp, modifier = Modifier.clickable { draft += e }.padding(6.dp))
                }
            }
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Bottom) {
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
                            comments.add(0, OrbitComment(System.nanoTime(), "you", draft.trim()))
                            draft = ""
                        },
                    contentAlignment = Alignment.Center
                ) { Icon(Ph.PaperPlaneTiltFill, "Post comment", tint = OrbitOnAccent, modifier = Modifier.size(18.dp)) }
            }
        }
    }
}

/** The avatar ring shows how close the person is: double for inner circle, single for outer ring. */
@Composable
private fun CommentRow(c: OrbitComment, ring: Int?, isCreator: Boolean, onReply: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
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
            Text("Reply", color = Quiet, fontSize = 12.sp, modifier = Modifier.clickable(onClick = onReply).padding(vertical = 4.dp))
        }
        Icon(
            if (c.liked) Ph.HeartFill else Ph.HeartBold, "Like comment",
            tint = if (c.liked) OrbitAccent else Quiet,
            modifier = Modifier.size(32.dp).clickable { c.liked = !c.liked }.padding(7.dp)
        )
    }
}
