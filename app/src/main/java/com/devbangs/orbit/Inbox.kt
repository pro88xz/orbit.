package com.devbangs.orbit

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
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
    /** The conversations have been asked for, from the server or this phone. Until then, not finding one means nothing. */
    var threadsRead by remember { mutableStateOf(InboxCache.threads != null) }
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
        threadsRead = true
        InboxCache.keep(me, notices.takeIf { nextNotices != null }, threads.takeIf { nextThreads != null })
        loading = false
        val missing = notices.mapNotNull { it.postId }.toSet() - videos.keys
        if (missing.isNotEmpty()) videos = videos + SupabaseApi.fetchPostsById(context, missing)
        SupabaseApi.unreadCounts(context)?.let { (n, m) -> state.unread = n + m }
    }

    LaunchedEffect(Unit) {
        while (true) {
            reload()
            delay(Net.pause(5000))
        }
    }
    DisposableEffect(Unit) {
        onDispose { state.inboxChatOpen = false }
    }
    LaunchedEffect(open) {
        state.inboxChatOpen = open != null
    }
    LaunchedEffect(state.pendingChatHandle, threads, threadsRead) {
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
        if (!threadsRead) return@LaunchedEffect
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

    val twoPanes = orbitWindow.twoPanes
    @Composable
    fun Chat(thread: ConversationPreview, onBack: (() -> Unit)?) = key(thread.id) {
        ChatThread(
            state, thread,
            onBack = onBack,
            onOpenProfile = { state.openProfile(thread.otherHandle, deviceHandle(context)) }
        )
    }
    if (!twoPanes) open?.let { thread ->
        Chat(thread) { open = null; state.inboxChatOpen = false; scope.launch { reload() } }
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
    var filter by rememberSaveable { mutableStateOf(NoticeFilter.All) }
    val sections = remember(notices, filter, now / 60_000L) { InboxLogic.sections(notices.filter(filter::keeps), now).map { it.title to InboxLogic.together(it.notices) } }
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

    @Composable
    fun Everything(modifier: Modifier) = Column(modifier.background(c.bg)) {
        OrbitTopBar("Inbox", onBack = null) { OrbitIconButton(Ph.PencilSimpleLineBold, "New message") { state.searchOpen = true } }
        OrbitTabs(
            listOf("Messages", "Notifications"), tab, Modifier.padding(horizontal = OrbitSpace.gutter), OrbitText.name, gap = OrbitSpace.lg,
            counts = if (Comfort.UnreadCounts.on) listOf(threads.count { it.unread }, notices.count { it.unread }) else emptyList(), onChoose = ::openTab
        )
        if (Net.offline) OfflineLine()
        when {
            loading -> SkeletonList("Loading inbox")
            failed && (if (tab == 0) threads.isEmpty() else notices.isEmpty()) -> CenteredState {
                ErrorState("Inbox didn't load", "Check your connection and try again.") { scope.launch { loading = true; reload() } }
            }
            tab == 0 && threads.isEmpty() && friends.isEmpty() -> CenteredState {
                EmptyState(
                    "No messages yet",
                    "Find someone on Friends or Discover to start a conversation.",
                    action = "Find people",
                    onAction = { state.tab = 1 },
                    icon = Ph.ChatCircleBold
                )
            }
            tab == 0 -> LazyColumn(Modifier.fillMaxSize().scrollMark(dmScroll), state = dmScroll, contentPadding = PaddingValues(bottom = OrbitSpace.md)) {
                // Asked once, and only after somebody has written. Before that there is nothing to be alerted about.
                if (!Alerts.on && !Alerts.answered && threads.isNotEmpty() && query.isBlank()) item(key = "alerts") {
                    AlertsCard(Modifier.padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.sm))
                }
                if (threads.isNotEmpty()) item(key = "search") {
                    OrbitField(query, { query = it.take(60) }, "Search messages", Modifier.padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.xs), icon = Ph.MagnifyingGlassBold)
                }
                if (friends.isNotEmpty() && query.isBlank()) item(key = "friends") {
                    InboxFriends(friends) { state.pendingChatHandle = it }
                }
                items(shown, key = { it.id }) { t ->
                    ThreadRow(t, now, chosen = twoPanes && open?.id == t.id) { open = t; state.inboxChatOpen = true }
                }
                if (shown.isEmpty()) item(key = "none") {
                    Text(if (threads.isEmpty()) "Tap a friend to say hello." else "No conversations match.", color = c.muted, style = OrbitText.body, modifier = Modifier.padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.md))
                }
            }
            notices.isEmpty() && requests.isEmpty() -> CenteredState { EmptyState("No notifications yet", "Likes, comments and new followers show up here.", icon = Ph.BellBold) }
            else -> LazyColumn(Modifier.fillMaxSize().scrollMark(noticeScroll), state = noticeScroll, contentPadding = PaddingValues(bottom = OrbitSpace.md)) {
                item(key = "filter") {
                    LazyRow(contentPadding = PaddingValues(horizontal = OrbitSpace.gutter), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs), modifier = Modifier.padding(top = OrbitSpace.xxs)) {
                        items(NoticeFilter.entries) { f -> OrbitChip(f.label, on = f == filter) { filter = f } }
                    }
                }
                if (requests.isNotEmpty() && filter != NoticeFilter.Likes && filter != NoticeFilter.Comments) item(key = "requests") {
                    FollowRequestsRow(requests.size, requests.first().username) { requestsOpen = true }
                }
                if (sections.isEmpty()) item(key = "none") {
                    Text("Nothing here yet.", color = c.muted, style = OrbitText.body, modifier = Modifier.padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.md))
                }
                sections.forEach { (title, groups) ->
                    item(key = "day-$title") {
                        Text(title, color = c.muted, style = OrbitText.label, modifier = Modifier.padding(start = OrbitSpace.gutter, top = OrbitSpace.md, bottom = OrbitSpace.xxs).semantics { heading() })
                    }
                    items(groups, key = { it.first.id }) { g ->
                        val n = g.first
                        val post = n.postId?.let { videos[it] }
                        val following = state.following.any { it.equals(n.actorHandle, true) }
                        NoticeRow(
                            g, now, post?.videoUrl, post?.coverMs, following,
                            onOpen = {
                                if (n.kind == "penalty") { state.settingsPage = "standing"; state.settingsOpen = true }
                                else if (n.kind == "age") { state.settingsPage = "birthday"; state.settingsOpen = true }
                                else if (n.kind == "report") Unit
                                else if (n.kind == "launch") scope.launch {
                                    Launches.refresh(context)
                                    val launch = Launches.mine?.firstOrNull { it.post.id == n.postId }
                                    if (launch == null) state.promote(PromoteAt.Deck) else state.promote(PromoteAt.Deck, PromoteAt.Results(launch.id))
                                }
                                else if (post != null) state.play(post, listOf(post)) else state.openProfile(n.actorHandle, deviceHandle(context))
                            },
                            onProfile = { if (n.fromOrbit) return@NoticeRow state.openProfile(n.actorHandle, deviceHandle(context)) },
                            onFollow = { if (!following) state.following.add(n.actorHandle) }
                        )
                    }
                }
            }
        }
    }

    if (!twoPanes) Everything(Modifier.fillMaxSize())
    else TwoPanes(
        list = { Everything(it) },
        detail = { modifier ->
            Box(modifier) {
                val thread = open
                if (thread != null) Chat(thread, onBack = null)
                else CenteredState { EmptyState("Your messages", "Pick a conversation to read it here.", icon = Ph.ChatCircleBold) }
            }
        }
    )
}

/** Said once, quietly, above things that are being shown from last time. */
@Composable
internal fun OfflineLine(modifier: Modifier = Modifier) {
    Text(
        "You're offline. This is how it looked last time.", color = OrbitTheme.colors.muted, style = OrbitText.meta,
        modifier = modifier.fillMaxWidth().padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.xxs)
    )
}

/** People who follow you back, one tap from a chat. */
@Composable
internal fun InboxFriends(friends: List<SocialPerson>, onOpen: (String) -> Unit) {
    val c = OrbitTheme.colors
    LazyRow(
        Modifier.fillMaxWidth().padding(vertical = OrbitSpace.xs),
        contentPadding = PaddingValues(horizontal = OrbitSpace.gutter - OrbitSpace.xxs), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)
    ) {
        items(friends, key = { it.username }) { person ->
            Column(
                Modifier.width(OrbitPhoto.large + OrbitSpace.xs).noRippleClickable(onClickLabel = "Message ${person.username}", role = Role.Button) { onOpen(person.username) },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                OrbitAvatar(person.username, OrbitPhoto.large)
                Text(person.username, color = c.ink, style = OrbitText.meta, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = OrbitSpace.xxs))
            }
        }
    }
}

@Composable
private fun UnreadDot() {
    Box(Modifier.size(8.dp).clip(CircleShape).background(OrbitTheme.colors.ink).semantics { contentDescription = "Unread" })
}

/** One conversation. When it happened stands alone on the right, with the mark for something new under it. */
@Composable
internal fun ThreadRow(t: ConversationPreview, now: Long, chosen: Boolean = false, onOpen: () -> Unit) {
    val c = OrbitTheme.colors
    Row(
        Modifier.fillMaxWidth().noRippleClickable(role = Role.Button, onClick = onOpen).background(c.ink.copy(alpha = if (chosen) OrbitAlpha.fill else 0f))
            .padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.xs),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)
    ) {
        OrbitAvatar(t.otherHandle, OrbitPhoto.large)
        Column(Modifier.weight(1f)) {
            Text(t.otherHandle, color = c.ink, style = OrbitText.name.copy(fontWeight = if (t.unread) FontWeight.Bold else FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                t.preview.replace(Regex("\\s+"), " ").ifBlank { "Say hello" }, color = if (t.unread) c.ink else c.muted,
                style = OrbitText.body.copy(fontWeight = if (t.unread) FontWeight.SemiBold else FontWeight.Normal), maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        Column(Modifier.height(40.dp), horizontalAlignment = Alignment.End) {
            Text(InboxLogic.threadTime(t.lastAt, now), color = if (t.unread) c.ink else c.muted, style = OrbitText.meta.merge(OrbitType.tabular), maxLines = 1, softWrap = false)
            Spacer(Modifier.weight(1f))
            if (t.unread) UnreadDot()
            Spacer(Modifier.height(OrbitSpace.xxs))
        }
    }
}

/** What a kind of news looks like, in the corner of the person's photo. */
private fun noticeMark(kind: String): Pair<androidx.compose.ui.graphics.vector.ImageVector, Color>? = when (kind) {
    "like", "comment_like" -> Ph.HeartFill to OrbitHeartRed
    "comment" -> Ph.ChatCircleFill to Color.Unspecified
    "save" -> Ph.BookmarkSimpleFill to Color.Unspecified
    "follow", "follow_accepted" -> Ph.UserFill to Color.Unspecified
    else -> null
}

@Composable
internal fun NoticeRow(
    group: NoticeGroup, now: Long, videoUrl: String?, coverMs: Int?, following: Boolean,
    onOpen: () -> Unit, onProfile: () -> Unit, onFollow: () -> Unit
) {
    val c = OrbitTheme.colors
    val n = group.first
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).noRippleClickable(role = Role.Button, onClick = onOpen)
            .background(c.ink.copy(alpha = if (group.unread) OrbitAlpha.wash else 0f)).padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.xs),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)
    ) {
        Box(Modifier.size(OrbitSpace.touch)) {
            if (n.fromOrbit) Box(Modifier.size(OrbitPhoto.row).clip(CircleShape).background(OrbitVoid).border(1.dp, c.line, CircleShape), contentAlignment = Alignment.Center) {
                OrbitWordmark(Modifier.width(30.dp), onDark = true)
            } else if (group.others.isEmpty()) OrbitAvatar(n.actorHandle, OrbitPhoto.row, onClick = onProfile)
            else {
                OrbitAvatar(group.others.first().actorHandle, 32.dp, Modifier.align(Alignment.TopEnd))
                Box(Modifier.align(Alignment.BottomStart).clip(CircleShape).background(c.bg).padding(2.dp)) { OrbitAvatar(n.actorHandle, 32.dp, onClick = onProfile) }
            }
            noticeMark(n.kind)?.let { (icon, tint) ->
                Box(Modifier.align(Alignment.BottomEnd).size(20.dp).clip(CircleShape).background(c.bg).padding(2.dp), contentAlignment = Alignment.Center) {
                    Icon(icon, null, tint = if (tint == Color.Unspecified) c.ink else tint, modifier = Modifier.size(OrbitIcon.small))
                }
            }
        }
        Column(Modifier.weight(1f)) {
            Text(if (n.fromOrbit) "Orbit" else group.who, color = c.ink, style = OrbitText.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val time = InboxLogic.noticeTime(n.createdAt, now)
            // News about your account is read in full, never cut short.
            if (n.fromOrbit) Text(InboxLogic.phrase(n) + " · " + time, color = c.muted, style = OrbitText.body)
            else Row {
                Text(InboxLogic.phrase(n), color = c.muted, style = OrbitText.body, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (time.isNotEmpty()) Text(" · $time", color = c.muted, style = OrbitText.body.merge(OrbitType.tabular), maxLines = 1, softWrap = false)
            }
        }
        when {
            n.kind == "follow" -> OrbitButton(
                if (following) "Following" else "Follow back", role = if (following) ButtonRole.Outline else ButtonRole.Solid, size = ButtonSize.Small, enabled = !following, onClick = onFollow
            )
            videoUrl != null -> Box(
                Modifier.size(width = 40.dp, height = 48.dp).clip(RoundedCornerShape(OrbitRadius.compact)).background(c.ink.copy(alpha = OrbitAlpha.wash))
            ) { VideoThumb(videoUrl, Modifier.fillMaxSize(), coverMs) }
        }
    }
}

@Composable
private fun ChatThread(state: OrbitState, thread: ConversationPreview, onBack: (() -> Unit)?, onOpenProfile: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var messages by remember { mutableStateOf<List<ChatMessage>>(emptyList()) }
    var draft by rememberSaveable { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var failedText by remember { mutableStateOf<String?>(null) }
    var safety by remember { mutableStateOf<SafetyAction?>(null) }
    val list = rememberLazyListState()
    var stickToBottom by remember { mutableStateOf(true) }
    if (onBack != null) BackHandler(onBack = onBack)

    LaunchedEffect(thread.id) {
        while (true) {
            SupabaseApi.fetchMessages(context, thread.id)?.let { incoming ->
                val pending = messages.filter { it.id.startsWith("local-") }
                messages = incoming + pending.filter { local -> incoming.none { it.mine && it.body == local.body } }
            }
            if (!Net.offline) SupabaseApi.markConversationRead(context, thread.id)
            Alerts.clear(context) { it == "chat-${thread.id}" }
            delay(Net.pause(3000))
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
                Notice.show(answer.refusal ?: if (Net.offline) "You're offline. Tap it to send when you're back." else "Couldn't send that message")
            } else {
                messages = messages.map { if (it.id == local.id) sent else it }
            }
        }
    }

    Column(Modifier.fillMaxSize().background(OrbitTheme.colors.bg)) {
        val c = OrbitTheme.colors
        var menu by remember { mutableStateOf(false) }
        Row(Modifier.fillMaxWidth().height(OrbitFrame.topBar).padding(start = if (onBack == null) OrbitSpace.sm else OrbitSpace.xs, end = OrbitSpace.xs), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) OrbitIconButton(Ph.ArrowLeftBold, "Back", onClick = onBack)
            Row(
                Modifier.weight(1f).height(OrbitSpace.touch).noRippleClickable(onClickLabel = "Open profile", onClick = onOpenProfile).padding(horizontal = OrbitSpace.xs),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)
            ) {
                OrbitAvatar(thread.otherHandle, OrbitPhoto.small)
                Text(thread.otherHandle, color = c.ink, style = OrbitText.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box {
                OrbitIconButton(Ph.DotsThreeBold, "Mute, report or block") { menu = true }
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
        LazyColumn(Modifier.weight(1f).fillMaxWidth().scrollMark(list), state = list, contentPadding = PaddingValues(OrbitSpace.md)) {
            itemsIndexed(messages, key = { _, m -> m.id }) { i, m ->
                // Messages sent together sit close and share one time, so a conversation reads as turns.
                val before = messages.getOrNull(i - 1)
                val after = messages.getOrNull(i + 1)
                val starts = before == null || !InboxLogic.sameTurn(before, m)
                val ends = after == null || !InboxLogic.sameTurn(m, after)
                Column(
                    Modifier.fillMaxWidth().padding(top = if (i == 0) 0.dp else if (starts) OrbitSpace.sm else 2.dp),
                    horizontalAlignment = if (m.mine) Alignment.End else Alignment.Start
                ) {
                    val tight = OrbitSpace.xxs
                    val round = OrbitRadius.sheet
                    val shape = if (m.mine) RoundedCornerShape(round, if (starts) round else tight, if (ends) round else tight, round)
                        else RoundedCornerShape(if (starts) round else tight, round, round, if (ends) round else tight)
                    SelectionContainer {
                        Text(
                            m.body, color = if (m.mine) c.onAccent else c.ink, style = OrbitText.body,
                            modifier = Modifier.widthIn(max = 296.dp).clip(shape).background(if (m.mine) c.accent else c.ink.copy(alpha = OrbitAlpha.fill))
                                .padding(horizontal = OrbitSpace.md, vertical = OrbitSpace.xs)
                        )
                    }
                    LiveLink.inWords(m.body)?.let { host -> OrbitButton("Open the live", Modifier.padding(top = OrbitSpace.xxs), ButtonRole.Quiet, ButtonSize.Small, Ph.VideoCameraBold) { LiveLink.tapped = host } }
                    if (ends) Text(
                        if (m.id.startsWith("local-")) "Sending" else shortTime(m.createdAt), color = c.muted, style = OrbitText.micro.merge(OrbitType.tabular),
                        modifier = Modifier.padding(top = 2.dp, start = OrbitSpace.xxs, end = OrbitSpace.xxs)
                    )
                }
            }
        }
        failedText?.let { text ->
            OrbitButton("Not sent. Tap to try again", Modifier.padding(horizontal = OrbitSpace.md), ButtonRole.Danger, ButtonSize.Small) { send(text) }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = OrbitSpace.sm, vertical = OrbitSpace.xs), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
            val ready = draft.isNotBlank() && !sending
            OrbitField(
                draft, { draft = it.take(2000) }, "Message ${thread.otherHandle}", Modifier.weight(1f).sendsOnEnter { if (ready) send(draft.trim()) }, lines = 5
            )
            OrbitIconButton(Ph.PaperPlaneTiltFill, "Send", style = DiscStyle.Solid, glyph = OrbitIcon.button, enabled = ready) { send(draft.trim()) }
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
                    if (!on) onBack?.invoke()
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
