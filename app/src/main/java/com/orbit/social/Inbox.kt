package com.orbit.social

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun InboxScreen(state: OrbitState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(0) }
    var notices by remember { mutableStateOf<List<OrbitNotice>>(emptyList()) }
    var threads by remember { mutableStateOf<List<ConversationPreview>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var open by remember { mutableStateOf<ConversationPreview?>(null) }

    suspend fun reload() {
        notices = SupabaseApi.fetchNotifications(context).orEmpty()
        threads = SupabaseApi.fetchConversations(context).orEmpty()
        SupabaseApi.unreadCounts(context)?.let { (n, m) -> state.unread = n + m }
        loading = false
    }

    LaunchedEffect(Unit) {
        while (true) {
            reload()
            delay(4000)
        }
    }
    LaunchedEffect(state.pendingChatHandle, threads) {
        val handle = state.pendingChatHandle ?: return@LaunchedEffect
        val existing = threads.firstOrNull { it.otherHandle.equals(handle, true) }
        if (existing != null) {
            open = existing
            state.pendingChatHandle = null
            return@LaunchedEffect
        }
        val otherId = SupabaseApi.lookupUserId(handle, context)
        if (otherId.isNullOrBlank()) {
            Notice.show("Couldn't find that account")
            state.pendingChatHandle = null
            return@LaunchedEffect
        }
        val cid = SupabaseApi.openConversation(context, otherId)
        if (cid == null) {
            Notice.show("This person isn't accepting messages from you")
            state.pendingChatHandle = null
        } else {
            open = ConversationPreview(cid, otherId, handle, "", "", false)
            state.pendingChatHandle = null
        }
    }

    open?.let { thread ->
        ChatThread(
            thread,
            onBack = { open = null; scope.launch { reload() } },
            onOpenProfile = { state.openProfile(thread.otherHandle, deviceHandle(context)) }
        )
        return
    }

    Column(Modifier.fillMaxSize().background(OrbitTheme.colors.bg)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Inbox", color = OrbitTheme.colors.ink, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        }
        Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            listOf("Direct Messages", "Notifications").forEachIndexed { i, label ->
                Text(
                    label,
                    color = if (tab == i) OrbitTheme.colors.ink else OrbitTheme.colors.muted,
                    fontSize = 16.sp,
                    fontWeight = if (tab == i) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null
                    ) {
                        tab = i
                        if (i == 1) scope.launch {
                            SupabaseApi.markNotificationsRead(context)
                            reload()
                        }
                    }.padding(vertical = 8.dp)
                )
            }
        }
        if (loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { OrbitLoader(diameter = 56.dp) }
        } else if (tab == 0) {
            if (threads.isEmpty()) EmptyInbox("No messages yet", "Open a conversation from Friends or a profile. Direct messages stay in this tab.")
            else LazyColumn(Modifier.fillMaxSize()) {
                items(threads, key = { it.id }) { t ->
                    Row(
                        Modifier.fillMaxWidth().noRippleClickable { open = t }.padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier.size(48.dp).clip(CircleShape).background(OrbitTheme.colors.bg)
                                .border(1.dp, OrbitTheme.colors.line, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(t.otherHandle.take(1).uppercase(), color = OrbitTheme.colors.ink, fontWeight = FontWeight.Bold)
                            AvatarPhoto(t.otherHandle, Modifier.fillMaxSize().clip(CircleShape))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(t.otherHandle, color = OrbitTheme.colors.ink, fontSize = 16.sp, fontWeight = if (t.unread) FontWeight.Bold else FontWeight.SemiBold)
                            Text(t.preview.ifBlank { "New conversation" }, color = OrbitTheme.colors.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (t.unread) Box(Modifier.size(10.dp).clip(CircleShape).background(OrbitTheme.colors.accent))
                    }
                }
            }
        } else {
            if (notices.isEmpty()) EmptyInbox("Nothing new", "Likes, comments, follows and other activity land here, separate from Direct Messages.")
            else LazyColumn(Modifier.fillMaxSize()) {
                items(notices, key = { it.id }) { n ->
                    Row(
                        Modifier.fillMaxWidth().noRippleClickable {
                            when (n.kind) {
                                "message" -> {
                                    val thread = threads.firstOrNull { it.id == n.conversationId }
                                    if (thread != null) open = thread
                                    else tab = 0
                                }
                                "like", "comment", "comment_like", "save" -> {
                                    val post = state.posts.firstOrNull { it.id == n.postId }
                                    if (post != null) state.openInFeed(post)
                                }
                                else -> state.tab = 1
                            }
                        }.padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            Modifier.size(44.dp).clip(CircleShape).background(OrbitTheme.colors.bg)
                                .border(1.dp, OrbitTheme.colors.line, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(n.actorHandle.take(1).uppercase(), color = OrbitTheme.colors.ink, fontWeight = FontWeight.Bold)
                            AvatarPhoto(n.actorHandle, Modifier.fillMaxSize().clip(CircleShape))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("${n.actorHandle} ${n.body}", color = OrbitTheme.colors.ink, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(n.kind.replace('_', ' '), color = OrbitTheme.colors.muted, fontSize = 12.sp)
                        }
                        if (n.unread) Box(Modifier.size(8.dp).clip(CircleShape).background(OrbitTheme.colors.accent))
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyInbox(title: String, line: String) {
    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(Ph.EnvelopeSimpleBold, null, tint = OrbitTheme.colors.accent, modifier = Modifier.size(42.dp))
        Spacer(Modifier.height(14.dp))
        Text(title, color = OrbitTheme.colors.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(line, color = OrbitTheme.colors.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun ChatThread(thread: ConversationPreview, onBack: () -> Unit, onOpenProfile: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var messages by remember { mutableStateOf<List<ChatMessage>>(emptyList()) }
    var draft by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    BackHandler(onBack = onBack)

    LaunchedEffect(thread.id) {
        while (true) {
            SupabaseApi.fetchMessages(context, thread.id)?.let { messages = it }
            SupabaseApi.markConversationRead(context, thread.id)
            delay(3000)
        }
    }
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) list.animateScrollToItem(messages.lastIndex)
    }

    Column(Modifier.fillMaxSize().background(OrbitTheme.colors.bg).imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("←", color = OrbitTheme.colors.ink, fontSize = 26.sp, modifier = Modifier.noRippleClickable(onClick = onBack).padding(end = 12.dp))
            Row(
                Modifier.noRippleClickable(onClick = onOpenProfile),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(32.dp).clip(CircleShape).background(OrbitTheme.colors.bg)
                        .border(1.dp, OrbitTheme.colors.line, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(thread.otherHandle.take(1).uppercase(), color = OrbitTheme.colors.ink, fontWeight = FontWeight.Bold)
                    AvatarPhoto(thread.otherHandle, Modifier.fillMaxSize().clip(CircleShape))
                }
                Spacer(Modifier.width(10.dp))
                Text(thread.otherHandle, color = OrbitTheme.colors.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(messages, key = { it.id }) { m ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (m.mine) Arrangement.End else Arrangement.Start) {
                    Text(
                        m.body,
                        color = if (m.mine) OrbitTheme.colors.onAccent else OrbitTheme.colors.ink,
                        fontSize = 15.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(if (m.mine) OrbitTheme.colors.accent else OrbitTheme.colors.bg)
                            .then(if (m.mine) Modifier else Modifier.border(1.dp, OrbitTheme.colors.line, RoundedCornerShape(18.dp)))
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .widthIn(max = 280.dp)
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(
                value = draft,
                onValueChange = { draft = it.take(2000) },
                textStyle = TextStyle(color = OrbitTheme.colors.ink, fontSize = 15.sp),
                cursorBrush = SolidColor(OrbitTheme.colors.ink),
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(22.dp)).background(OrbitTheme.colors.bg)
                    .border(1.dp, OrbitTheme.colors.line, RoundedCornerShape(22.dp))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                decorationBox = { inner ->
                    Box {
                        if (draft.isEmpty()) Text("Message ${thread.otherHandle}", color = OrbitTheme.colors.muted, fontSize = 15.sp)
                        inner()
                    }
                }
            )
            Spacer(Modifier.width(10.dp))
            Text(
                if (sending) "…" else "Send",
                color = OrbitTheme.colors.accent,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.noRippleClickable(enabled = draft.isNotBlank() && !sending) {
                    val text = draft.trim()
                    draft = ""
                    sending = true
                    scope.launch {
                        val sent = SupabaseApi.sendMessage(context, thread.id, text)
                        sending = false
                        if (sent == null) {
                            draft = text
                            Notice.show("Couldn't send that message")
                        } else messages = messages + sent
                    }
                }.padding(8.dp)
            )
        }
    }
}
