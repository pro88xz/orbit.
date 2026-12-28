package com.devbangs.orbit

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun InboxScreen(state: OrbitState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val me = remember { Session.userId(context).also { InboxCache.open(it) } }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var notices by remember { mutableStateOf(InboxCache.notices.orEmpty()) }
    var threads by remember { mutableStateOf(InboxCache.threads.orEmpty()) }
    var videos by remember { mutableStateOf<Map<String, FeedPost>>(emptyMap()) }
    var requests by remember { mutableStateOf<List<SocialPerson>>(emptyList()) }
    var requestsOpen by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(InboxCache.notices == null && InboxCache.threads == null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var failed by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf<ConversationPreview?>(null) }
    val dmScroll = rememberLazyListState()
    val noticeScroll = rememberLazyListState()

    suspend fun reload() {
        val nextNotices = SupabaseApi.fetchNotifications(context)
        val nextFollowers = SupabaseApi.fetchFollowers(context)
        val nextThreads = SupabaseApi.fetchConversations(context)
        TrustApi.followRequests(context)?.let { requests = it }
        now = System.currentTimeMillis()
        failed = nextNotices == null && nextThreads == null
        // What can't be read right now stays as it was. A weak signal must not empty the inbox.
        if (nextNotices != null) notices = InboxLogic.activity(nextNotices, nextFollowers ?: notices.filter { it.id.startsWith("follow-") })
            .filter { !SafetyStore.isBlocked(context, it.actorHandle) }
        if (nextThreads != null) threads = nextThreads.filter { !SafetyStore.isBlocked(context, it.otherHandle) }
        InboxCache.keep(me, notices.takeIf { nextNotices != null }, threads.takeIf { nextThreads != null })
        loading = false
        val missing = notices.mapNotNull { it.postId }.toSet() - videos.keys
        if (missing.isNotEmpty()) videos = videos + SupabaseApi.fetchPostsById(context, missing)
        SupabaseApi.unreadCounts(context)?.let { (n, m) -> state.unread = n + m }
    }

    LaunchedEffect(Unit) {
        while (true) {
            reload()
            delay(5000)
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
        val chat = SupabaseApi.openConversation(context, otherId)
        val cid = chat.got
        if (cid == null) {
            Notice.show(chat.refusal ?: "Couldn't open that chat. Try again.")
            state.pendingChatHandle = null
        } else {
            open = ConversationPreview(cid, otherId, handle, "", "", false)
            state.inboxChatOpen = true
            state.pendingChatHandle = null
        }
    }

    open?.let { thread ->
        ChatThread(
            state, thread,
            onBack = { open = null; state.inboxChatOpen = false; scope.launch { reload() } },
            onOpenProfile = { state.openProfile(thread.otherHandle, deviceHandle(context)) }
        )
        return
    }

    if (requestsOpen) {
        FollowRequestsScreen(
            requests, onProfile = { state.openProfile(it, deviceHandle(context)) },
            onAnswer = { person, yes ->
                requests = requests.filter { it.id != person.id }
                scope.launch {
                    val problem = TrustApi.answerRequest(context, person.id, yes)
                    if (problem != null) { Notice.show(problem); reload() }
                }
            },
            onBack = { requestsOpen = false }
        )
        return
    }

    val c = OrbitTheme.colors
    val sections = remember(notices, now / 60_000L) { InboxLogic.sections(notices, now) }
    val shown = remember(threads, query) { InboxLogic.search(threads, query) }
    val friends = remember(state.friends, threads) {
        InboxLogic.friendsFirst(state.friends.filter { !SafetyStore.isBlocked(context, it.username) }, threads)
    }

    fun openTab(i: Int) {
        tab = i
        // Reading them clears the count. The rows keep their mark until the next refresh, so new ones can be spotted.
        if (i == 1) {
            Alerts.clear(context) { it.startsWith("post-") }
            scope.launch { SupabaseApi.markNotificationsRead(context) }
        }
    }

    fun openVideo(post: FeedPost) {
        state.startKey = post.key
        state.profilePlayerKey = post.key
        state.profilePlayerPosts = listOf(post)
    }

    Column(Modifier.fillMaxSize().background(c.bg)) {
        Row(
            Modifier.fillMaxWidth().padding(start = OrbitSpace.gutter, end = OrbitSpace.xs, top = OrbitSpace.sm).height(OrbitSpace.touch),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Inbox", color = c.ink, fontSize = OrbitType.display, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Box(
                Modifier.size(OrbitSpace.touch).noRippleClickable(role = Role.Button) { state.searchOpen = true },
                contentAlignment = Alignment.Center
            ) { Icon(Ph.PencilSimpleLineBold, "New message", tint = c.ink, modifier = Modifier.size(24.dp)) }
        }
        Row(Modifier.padding(horizontal = OrbitSpace.gutter), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.lg)) {
            InboxTab("Direct Messages", if (Comfort.UnreadCounts.on) threads.count { it.unread } else 0, tab == 0) { openTab(0) }
            InboxTab("Notifications", if (Comfort.UnreadCounts.on) notices.count { it.unread } else 0, tab == 1) { openTab(1) }
        }
        when {
            loading -> SkeletonList("Loading inbox")
            failed && (if (tab == 0) threads.isEmpty() else notices.isEmpty()) -> CenteredState {
                ErrorState("Inbox didn't load", "Check your connection and try again.") { scope.launch { loading = true; reload() } }
            }
            tab == 0 && threads.isEmpty() && friends.isEmpty() -> EmptyState(
                "No messages yet",
                "Find someone on Friends or Discover to start a conversation.",
                action = "Find people",
                onAction = { state.tab = 1 }
            )
            tab == 0 -> LazyColumn(Modifier.fillMaxSize(), state = dmScroll, contentPadding = PaddingValues(bottom = OrbitSpace.md)) {
                // Asked once, and only after somebody has written. Before that there is nothing to be alerted about.
                if (!Alerts.on && !Alerts.answered && threads.isNotEmpty() && query.isBlank()) item(key = "alerts") {
                    AlertsCard(Modifier.padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.sm))
                }
                if (friends.isNotEmpty() && query.isBlank()) item(key = "friends") {
                    InboxFriends(friends) { state.pendingChatHandle = it }
                }
                if (threads.isNotEmpty()) item(key = "search") { InboxSearch(query) { query = it } }
                items(shown, key = { it.id }) { t ->
                    ThreadRow(t, now) { open = t; state.inboxChatOpen = true }
                }
                if (shown.isEmpty()) item(key = "none") {
                    Text(if (threads.isEmpty()) "Tap a friend to say hello." else "No conversations match.", color = c.muted, fontSize = OrbitType.body, modifier = Modifier.padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.md))
                }
            }
            notices.isEmpty() && requests.isEmpty() -> EmptyState("No notifications yet", "Likes, comments and new followers show up here.")
            else -> LazyColumn(Modifier.fillMaxSize(), state = noticeScroll, contentPadding = PaddingValues(bottom = OrbitSpace.md)) {
                if (requests.isNotEmpty()) item(key = "requests") {
                    Spacer(Modifier.height(OrbitSpace.sm))
                    FollowRequestsRow(requests.size, requests.first().username) { requestsOpen = true }
                }
                sections.forEach { section ->
                    item(key = "day-${section.title}") {
                        Text(
                            section.title.uppercase(), color = c.muted, fontSize = OrbitType.meta, fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp,
                            modifier = Modifier.padding(start = OrbitSpace.gutter, top = OrbitSpace.lg, bottom = OrbitSpace.xs).semantics { heading() }
                        )
                    }
                    items(section.notices, key = { it.id }) { n ->
                        val post = n.postId?.let { videos[it] }
                        val following = state.following.any { it.equals(n.actorHandle, true) }
                        NoticeRow(
                            n, now, post?.videoUrl, post?.coverMs, following,
                            onOpen = {
                                if (n.kind == "penalty") { state.settingsPage = "standing"; state.settingsOpen = true }
                                else if (n.kind == "age") { state.settingsPage = "birthday"; state.settingsOpen = true }
                                else if (n.kind == "report") Unit
                                else if (post != null) openVideo(post) else state.openProfile(n.actorHandle, deviceHandle(context))
                            },
                            onProfile = { if (n.fromOrbit) return@NoticeRow state.openProfile(n.actorHandle, deviceHandle(context)) },
                            onFollow = { if (!following) state.following.add(n.actorHandle) }
                        )
                    }
                }
            }
        }
    }
}

/** The mark sits centred under the word and is as wide as part of it, like the one on your profile. */
@Composable
private fun InboxTab(label: String, unread: Int, on: Boolean, onClick: () -> Unit) {
    val c = OrbitTheme.colors
    Column(
        Modifier.height(OrbitSpace.touch).noRippleClickable(role = Role.Tab, onClick = onClick).semantics { selected = on },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = if (on) c.ink else c.muted, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
            if (unread > 0) {
                Text(
                    if (unread > 9) "9+" else "$unread", color = if (on) c.ink else c.muted, fontSize = OrbitType.meta, fontWeight = FontWeight.Bold,
                    style = OrbitType.tabular, modifier = Modifier.padding(start = 6.dp)
                )
            }
        }
        Spacer(Modifier.height(OrbitSpace.xs))
        Box(Modifier.width(48.dp).height(3.dp).clip(CircleShape).background(if (on) c.ink else Color.Transparent))
    }
}

@Composable
private fun InboxAvatar(handle: String, size: Dp, modifier: Modifier = Modifier) {
    val c = OrbitTheme.colors
    Box(
        modifier.size(size).clip(CircleShape).background(c.ink.copy(alpha = 0.06f)).border(1.dp, c.line, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(handle.take(1).uppercase(), color = c.ink, fontSize = OrbitType.body, fontWeight = FontWeight.Bold)
        AvatarPhoto(handle, Modifier.fillMaxSize().clip(CircleShape))
    }
}

/** Second line of a row: the words shorten when there isn't room, the time never does. */
@Composable
private fun RowDetail(text: String, time: String, strong: Boolean) {
    val c = OrbitTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text, color = if (strong) c.ink else c.muted, fontSize = 14.sp, fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)
        )
        if (time.isNotEmpty()) Text(" · $time", color = c.muted, fontSize = 14.sp, maxLines = 1, softWrap = false, style = OrbitType.tabular)
    }
}

/** People who follow you back, one tap from a chat. */
@Composable
internal fun InboxFriends(friends: List<SocialPerson>, onOpen: (String) -> Unit) {
    val c = OrbitTheme.colors
    LazyRow(
        Modifier.fillMaxWidth().padding(top = OrbitSpace.md, bottom = OrbitSpace.xxs),
        contentPadding = PaddingValues(horizontal = OrbitSpace.gutter), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.md)
    ) {
        items(friends, key = { it.username }) { person ->
            Column(
                Modifier.width(64.dp).noRippleClickable(onClickLabel = "Message ${person.username}", role = Role.Button) { onOpen(person.username) },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                InboxAvatar(person.username, 64.dp)
                Text(
                    person.username, color = c.ink, fontSize = OrbitType.meta, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun UnreadDot() {
    Box(Modifier.size(8.dp).clip(CircleShape).background(OrbitTheme.colors.ink).semantics { contentDescription = "Unread" })
}

@Composable
private fun InboxSearch(value: String, onValue: (String) -> Unit) {
    val c = OrbitTheme.colors
    BasicTextField(
        value = value, onValueChange = { onValue(it.take(60)) }, singleLine = true, cursorBrush = SolidColor(c.ink),
        textStyle = TextStyle(color = c.ink, fontSize = OrbitType.body),
        modifier = Modifier.fillMaxWidth().padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.sm),
        decorationBox = { inner ->
            Row(
                Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(OrbitRadius.input)).background(c.ink.copy(alpha = 0.06f)).padding(horizontal = OrbitSpace.sm),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)
            ) {
                Icon(Ph.MagnifyingGlassBold, null, tint = c.muted, modifier = Modifier.size(18.dp))
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text("Search", color = c.muted, fontSize = OrbitType.body)
                    inner()
                }
            }
        }
    )
}

@Composable
internal fun ThreadRow(t: ConversationPreview, now: Long, onOpen: () -> Unit) {
    val c = OrbitTheme.colors
    Row(
        Modifier.fillMaxWidth().noRippleClickable(role = Role.Button, onClick = onOpen).padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.xs),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)
    ) {
        InboxAvatar(t.otherHandle, 56.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(t.otherHandle, color = c.ink, fontSize = 16.sp, fontWeight = if (t.unread) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            RowDetail(t.preview.replace(Regex("\\s+"), " ").ifBlank { "Say hello" }, InboxLogic.threadTime(t.lastAt, now), t.unread)
        }
        if (t.unread) UnreadDot()
    }
}

@Composable
internal fun NoticeRow(
    n: OrbitNotice, now: Long, videoUrl: String?, coverMs: Int?, following: Boolean,
    onOpen: () -> Unit, onProfile: () -> Unit, onFollow: () -> Unit
) {
    val c = OrbitTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).noRippleClickable(role = Role.Button, onClick = onOpen).padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.xs),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)
    ) {
        if (n.fromOrbit) Box(Modifier.size(44.dp).clip(CircleShape).background(OrbitVoid).border(1.dp, c.line, CircleShape), contentAlignment = Alignment.Center) {
            OrbitWordmark(Modifier.width(30.dp))
        } else InboxAvatar(n.actorHandle, 44.dp, Modifier.noRippleClickable(onClickLabel = "Open profile", onClick = onProfile))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(if (n.fromOrbit) "Orbit" else n.actorHandle, color = c.ink, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // News about your account is read in full, never cut short.
            if (n.fromOrbit) Text(InboxLogic.phrase(n) + " · " + InboxLogic.noticeTime(n.createdAt, now), color = c.muted, fontSize = 14.sp)
            else RowDetail(InboxLogic.phrase(n), InboxLogic.noticeTime(n.createdAt, now), strong = false)
        }
        if (n.unread) UnreadDot()
        when {
            n.kind == "follow" -> Box(
                // The outline is 36 tall, the part that takes the tap is 48.
                Modifier.height(OrbitSpace.touch).noRippleClickable(enabled = !following, role = Role.Button, onClick = onFollow),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    if (following) "Following" else "Follow back", color = if (following) c.muted else c.ink, fontSize = OrbitType.label, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, softWrap = false,
                    modifier = Modifier.border(1.dp, if (following) c.line else c.ink, RoundedCornerShape(OrbitRadius.compact)).padding(horizontal = OrbitSpace.sm, vertical = 9.dp)
                )
            }
            videoUrl != null -> Box(
                Modifier.size(width = 40.dp, height = 48.dp).clip(RoundedCornerShape(OrbitRadius.compact)).background(c.ink.copy(alpha = 0.06f))
            ) { VideoThumb(videoUrl, Modifier.fillMaxSize(), coverMs) }
        }
    }
}

@Composable
private fun ChatThread(state: OrbitState, thread: ConversationPreview, onBack: () -> Unit, onOpenProfile: () -> Unit) {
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
            Alerts.clear(context) { it == "chat-${thread.id}" }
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
        val local = ChatMessage("local-${System.currentTimeMillis()}", "me", text, LiveLogic.utcNowIso(), true)
        messages = messages + local
        draft = ""
        sending = true
        failedText = null
        stickToBottom = true
        scope.launch {
            val answer = SupabaseApi.sendMessage(context, thread.id, text)
            val sent = answer.got
            sending = false
            if (sent == null) {
                messages = messages.filter { it.id != local.id }
                failedText = text
                Notice.show(answer.refusal ?: "Couldn't send that message")
            } else {
                messages = messages.map { if (it.id == local.id) sent else it }
            }
        }
    }

    Column(Modifier.fillMaxSize().background(OrbitTheme.colors.bg)) {
        val c = OrbitTheme.colors
        var menu by remember { mutableStateOf(false) }
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = OrbitSpace.xs), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(OrbitSpace.touch).noRippleClickable(role = Role.Button, onClick = onBack), contentAlignment = Alignment.Center) {
                Icon(Ph.ArrowLeftBold, "Back", tint = c.ink, modifier = Modifier.size(24.dp))
            }
            Row(
                Modifier.weight(1f).noRippleClickable(onClickLabel = "Open profile", onClick = onOpenProfile),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)
            ) {
                InboxAvatar(thread.otherHandle, 36.dp)
                Text(thread.otherHandle, color = c.ink, fontSize = OrbitType.section, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box {
                Box(Modifier.size(OrbitSpace.touch).noRippleClickable(role = Role.Button) { menu = true }, contentAlignment = Alignment.Center) {
                    Icon(Ph.DotsThreeBold, "Mute, report or block", tint = c.ink, modifier = Modifier.size(24.dp))
                }
                DropdownMenu(menu, onDismissRequest = { menu = false }, containerColor = c.panel, border = androidx.compose.foundation.BorderStroke(1.dp, c.line)) {
                    listOf(
                        SafetyAction.Mute to if (SafetyStore.isMuted(context, thread.otherHandle)) "Unmute" else "Mute",
                        SafetyAction.Report to "Report",
                        SafetyAction.Block to if (SafetyStore.isBlocked(context, thread.otherHandle)) "Unblock" else "Block"
                    ).forEach { (action, label) ->
                        DropdownMenuItem(
                            text = { Text(label, color = if (action == SafetyAction.Block) c.clay else c.ink, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold) },
                            onClick = {
                                menu = false
                                // Their last message carries the evidence. With none, it is about the person.
                                val last = messages.lastOrNull { !it.mine }
                                if (action != SafetyAction.Report) safety = action
                                else state.reporting = if (last != null) ReportTarget("message", last.id, thread.otherHandle)
                                    else ReportTarget("person", thread.otherHandle, thread.otherHandle)
                            }
                        )
                    }
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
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
                SafetyAction.Report -> Unit
                SafetyAction.Block -> {
                    SafetySync.setBlocked(context, state, thread.otherHandle, !on)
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

internal fun shortTime(raw: String): String = InboxLogic.noticeTime(raw, System.currentTimeMillis())
