package com.orbit.social

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun InboxScreen(state: OrbitState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(0) }
    var notices by remember { mutableStateOf<List<OrbitNotice>>(emptyList()) }
    var threads by remember { mutableStateOf<List<ConversationPreview>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf<ConversationPreview?>(null) }
    val dmScroll = rememberLazyListState()
    val noticeScroll = rememberLazyListState()

    suspend fun reload() {
        val nextNotices = SupabaseApi.fetchNotifications(context)
        val nextThreads = SupabaseApi.fetchConversations(context)
        if (nextNotices == null && nextThreads == null) failed = true else failed = false
        notices = nextNotices.orEmpty().filter { !SafetyStore.isBlocked(context, it.actorHandle) }
        threads = nextThreads.orEmpty().filter { !SafetyStore.isBlocked(context, it.otherHandle) }
        SupabaseApi.unreadCounts(context)?.let { (n, m) -> state.unread = n + m }
        loading = false
    }

    LaunchedEffect(Unit) {
        while (true) {
            reload()
            delay(4000)
        }
    }
    DisposableEffect(Unit) {
        onDispose { state.inboxChatOpen = false }
    }
    LaunchedEffect(open) {
        state.inboxChatOpen = open != null
    }
    LaunchedEffect(state.pendingChatHandle, threads) {
        val handle = state.pendingChatHandle ?: return@LaunchedEffect
        if (SafetyStore.isBlocked(context, handle)) {
            Notice.show("Unblock @$handle to send a message")
            state.pendingChatHandle = null
            return@LaunchedEffect
        }
        val existing = threads.firstOrNull { it.otherHandle.equals(handle, true) }
        if (existing != null) {
            open = existing
            state.inboxChatOpen = true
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
            state.inboxChatOpen = true
            state.pendingChatHandle = null
        }
    }

    open?.let { thread ->
        ChatThread(
            thread,
            onBack = { open = null; state.inboxChatOpen = false; scope.launch { reload() } },
            onOpenProfile = { state.openProfile(thread.otherHandle, deviceHandle(context)) }
        )
        return
    }

    val unreadMessages = threads.count { it.unread }
    val unreadNotices = notices.count { it.unread }

    Column(Modifier.fillMaxSize().background(OrbitTheme.colors.bg)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = OrbitSpace.gutter, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Inbox", color = OrbitTheme.colors.ink, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        }
        Row(Modifier.padding(horizontal = OrbitSpace.gutter), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            listOf("Direct Messages" to unreadMessages, "Notifications" to unreadNotices).forEachIndexed { i, (label, unread) ->
                Column(
                    Modifier.noRippleClickable {
                        tab = i
                        if (i == 1) scope.launch {
                            SupabaseApi.markNotificationsRead(context)
                            reload()
                        }
                    }.padding(vertical = 8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            label,
                            color = if (tab == i) OrbitTheme.colors.ink else OrbitTheme.colors.muted,
                            fontSize = 16.sp,
                            fontWeight = if (tab == i) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false
                        )
                        if (unread > 0) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (unread > 9) "9+" else "$unread",
                                color = OrbitTheme.colors.ink,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                style = OrbitType.tabular
                            )
                        }
                    }
                    Box(
                        Modifier.padding(top = 6.dp).height(2.dp).width(28.dp)
                            .background(if (tab == i) OrbitTheme.colors.ink else androidx.compose.ui.graphics.Color.Transparent)
                    )
                }
            }
        }
        when {
            loading -> SkeletonList("Loading inbox")
            failed && threads.isEmpty() && notices.isEmpty() -> CenteredState {
                ErrorState("Inbox didn't load", "Check your connection and try again.") { scope.launch { loading = true; reload() } }
            }
            tab == 0 && threads.isEmpty() -> EmptyState(
                "No messages yet",
                "Direct messages stay in this tab. Find someone on Friends or Discover to start a conversation.",
                action = "Find people",
                onAction = { state.tab = 1 }
            )
            tab == 0 -> LazyColumn(Modifier.fillMaxSize(), state = dmScroll) {
                items(threads, key = { it.id }) { t ->
                    Row(
                        Modifier.fillMaxWidth().noRippleClickable { open = t; state.inboxChatOpen = true }.padding(horizontal = OrbitSpace.gutter, vertical = 12.dp),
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
                            Text(
                                t.preview.ifBlank { "New conversation" },
                                color = if (t.unread) OrbitTheme.colors.ink else OrbitTheme.colors.muted,
                                fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(shortTime(t.lastAt), color = OrbitTheme.colors.muted, fontSize = 12.sp, style = OrbitType.tabular)
                            if (t.unread) Text("Unread", color = OrbitTheme.colors.ink, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
            }
            notices.isEmpty() -> EmptyState(
                "No notifications yet",
                "Likes, comments and follows appear here. Messages stay in Direct Messages."
            )
            else -> LazyColumn(Modifier.fillMaxSize(), state = noticeScroll) {
                items(notices, key = { it.id }) { n ->
                    Row(
                        Modifier.fillMaxWidth().noRippleClickable {
                            when (n.kind) {
                                "message" -> {
                                    val thread = threads.firstOrNull { it.id == n.conversationId }
                                    if (thread != null) { open = thread; state.inboxChatOpen = true } else tab = 0
                                }
                                "like", "comment", "comment_like", "save" -> {
                                    val post = state.posts.firstOrNull { it.id == n.postId }
                                    if (post != null) state.openInFeed(post)
                                }
                                else -> state.openProfile(n.actorHandle, deviceHandle(context))
                            }
                        }.padding(horizontal = OrbitSpace.gutter, vertical = 12.dp),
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
                            Text("${n.actorHandle} ${n.body}", color = OrbitTheme.colors.ink, fontSize = 15.sp, fontWeight = if (n.unread) FontWeight.Bold else FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(n.kind.replace('_', ' '), color = OrbitTheme.colors.muted, fontSize = 12.sp)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(shortTime(n.createdAt), color = OrbitTheme.colors.muted, fontSize = 12.sp, style = OrbitType.tabular)
                            if (n.unread) Text("Unread", color = OrbitTheme.colors.ink, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatThread(thread: ConversationPreview, onBack: () -> Unit, onOpenProfile: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var messages by remember { mutableStateOf<List<ChatMessage>>(emptyList()) }
    var draft by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var failedText by remember { mutableStateOf<String?>(null) }
    var safety by remember { mutableStateOf<SafetyAction?>(null) }
    val list = rememberLazyListState()
    var stickToBottom by remember { mutableStateOf(true) }
    BackHandler(onBack = onBack)

    LaunchedEffect(thread.id) {
        while (true) {
            SupabaseApi.fetchMessages(context, thread.id)?.let { incoming ->
                val pending = messages.filter { it.id.startsWith("local-") }
                messages = incoming + pending.filter { local -> incoming.none { it.mine && it.body == local.body } }
            }
            SupabaseApi.markConversationRead(context, thread.id)
            delay(3000)
        }
    }
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty() && stickToBottom) list.animateScrollToItem(messages.lastIndex)
    }
    LaunchedEffect(list.firstVisibleItemIndex, messages.size) {
        stickToBottom = messages.isEmpty() || list.layoutInfo.visibleItemsInfo.lastOrNull()?.index == messages.lastIndex
    }

    fun send(text: String) {
        val local = ChatMessage("local-${System.currentTimeMillis()}", "me", text, Instant.now().toString(), true)
        messages = messages + local
        draft = ""
        sending = true
        failedText = null
        stickToBottom = true
        scope.launch {
            val sent = SupabaseApi.sendMessage(context, thread.id, text)
            sending = false
            if (sent == null) {
                messages = messages.filter { it.id != local.id }
                failedText = text
                Notice.show("Couldn't send that message")
            } else {
                messages = messages.map { if (it.id == local.id) sent else it }
            }
        }
    }

    Column(Modifier.fillMaxSize().background(OrbitTheme.colors.bg)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("←", color = OrbitTheme.colors.ink, fontSize = 26.sp, modifier = Modifier.noRippleClickable(onClick = onBack).padding(end = 12.dp))
            Row(Modifier.weight(1f).noRippleClickable(onClick = onOpenProfile), verticalAlignment = Alignment.CenterVertically) {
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
            Text("Safety", color = OrbitTheme.colors.ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.noRippleClickable { safety = SafetyAction.Report }.padding(8.dp))
        }
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Report", color = OrbitTheme.colors.muted, fontSize = 13.sp, modifier = Modifier.noRippleClickable { safety = SafetyAction.Report }.padding(vertical = 4.dp))
            Text(if (SafetyStore.isMuted(context, thread.otherHandle)) "Unmute" else "Mute", color = OrbitTheme.colors.muted, fontSize = 13.sp, modifier = Modifier.noRippleClickable { safety = SafetyAction.Mute }.padding(vertical = 4.dp))
            Text(if (SafetyStore.isBlocked(context, thread.otherHandle)) "Unblock" else "Block", color = OrbitClay, fontSize = 13.sp, modifier = Modifier.noRippleClickable { safety = SafetyAction.Block }.padding(vertical = 4.dp))
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(messages, key = { it.id }) { m ->
                Column(Modifier.fillMaxWidth(), horizontalAlignment = if (m.mine) Alignment.End else Alignment.Start) {
                    Text(
                        m.body,
                        color = if (m.mine) OrbitTheme.colors.onAccent else OrbitTheme.colors.ink,
                        fontSize = 15.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(OrbitRadius.sheet))
                            .background(if (m.mine) OrbitTheme.colors.accent else OrbitTheme.colors.bg)
                            .then(if (m.mine) Modifier else Modifier.border(1.dp, OrbitTheme.colors.line, RoundedCornerShape(OrbitRadius.sheet)))
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .widthIn(max = 280.dp)
                    )
                    Text(
                        if (m.id.startsWith("local-")) "Sending" else shortTime(m.createdAt),
                        color = OrbitTheme.colors.muted, fontSize = 11.sp, style = OrbitType.tabular,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
        }
        failedText?.let { text ->
            Text(
                "Not sent. Tap to retry.",
                color = OrbitClay, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 16.dp).noRippleClickable { send(text) }
            )
        }
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(
                value = draft,
                onValueChange = { draft = it.take(2000) },
                textStyle = TextStyle(color = OrbitTheme.colors.ink, fontSize = 15.sp),
                cursorBrush = SolidColor(OrbitTheme.colors.ink),
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(OrbitRadius.sheet)).background(OrbitTheme.colors.bg)
                    .border(1.dp, OrbitTheme.colors.line, RoundedCornerShape(OrbitRadius.sheet))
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
                if (sending) "Sending" else "Send",
                color = OrbitTheme.colors.accent,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.noRippleClickable(enabled = draft.isNotBlank() && !sending) { send(draft.trim()) }.padding(8.dp)
            )
        }
    }

    safety?.let { action ->
        val on = when (action) {
            SafetyAction.Block -> SafetyStore.isBlocked(context, thread.otherHandle)
            SafetyAction.Mute -> SafetyStore.isMuted(context, thread.otherHandle)
            SafetyAction.Report -> false
        }
        SafetyConfirmDialog(action, thread.otherHandle, on, onConfirm = {
            when (action) {
                SafetyAction.Report -> {
                    SafetyStore.report(context, thread.otherHandle, "conversation")
                    Notice.show("Report saved on this phone")
                }
                SafetyAction.Block -> {
                    if (on) SafetyStore.unblock(context, thread.otherHandle) else SafetyStore.block(context, thread.otherHandle)
                    Notice.show(if (on) "Unblocked @${thread.otherHandle}" else "Blocked @${thread.otherHandle}")
                    if (!on) onBack()
                }
                SafetyAction.Mute -> {
                    if (on) SafetyStore.unmute(context, thread.otherHandle) else SafetyStore.mute(context, thread.otherHandle)
                    Notice.show(if (on) "Unmuted @${thread.otherHandle}" else "Muted @${thread.otherHandle}")
                }
            }
            safety = null
        }, onDismiss = { safety = null })
    }
}

internal fun shortTime(raw: String): String {
    if (raw.isBlank()) return ""
    return runCatching {
        val instant = Instant.parse(raw.replace(" ", "T").let { if (it.endsWith("Z") || it.contains("+")) it else it + "Z" })
        DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault()).format(instant)
    }.getOrDefault("")
}
