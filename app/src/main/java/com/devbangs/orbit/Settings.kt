package com.devbangs.orbit

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import java.io.File

@Composable
internal fun SettingsScreen(state: OrbitState) {
    val context = LocalContext.current
    val c = OrbitTheme.colors
    val prefs = remember { context.getSharedPreferences("orbit", Context.MODE_PRIVATE) }
    val email = Auth.email(context)
    val scope = rememberCoroutineScope()
    // The pages someone went through, so Back returns to the one they came from.
    var trail by remember { mutableStateOf(listOfNotNull(state.settingsPage)) }
    val page = trail.lastOrNull() ?: "main"
    fun go(to: String) { trail = trail + to }
    fun back() { trail = trail.dropLast(1) }
    var reviewing by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(Unit) { state.settingsPage = null }
    var query by remember { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(false) }
    // Null until the server has answered. Showing or saving a guess here could undo someone's choices.
    var privacy by remember { mutableStateOf<PrivacySettings?>(null) }
    var privacyFailed by remember { mutableStateOf(false) }
    var privacyTry by remember { mutableIntStateOf(0) }
    var passwordOpen by remember { mutableStateOf(false) }
    var signOutAsk by remember { mutableStateOf(false) }
    var cacheLabel by remember { mutableStateOf("") }
    LaunchedEffect(page) { if (page == "main") cacheLabel = formatCacheSize(OrbitStorage.look(context).clearable) }
    val blockedCount = SafetyStore.blocked(context).size + SafetyStore.muted(context).size
    val handle = remember { deviceHandle(context) }

    LaunchedEffect(email, privacyTry) {
        if (email == null) return@LaunchedEffect
        privacyFailed = false
        val loaded = SupabaseApi.loadPrivacy(context)
        privacyFailed = loaded == null
        if (loaded != null) {
            privacy = loaded
            state.nearbyOptIn = loaded.nearbyOptIn
        }
    }

    LaunchedEffect(email, page) { if (email != null && page == "main") reviewing = TrustApi.reviewerWaiting(context) }

    fun change(edit: (PrivacySettings) -> PrivacySettings) {
        val before = privacy ?: return
        privacy = edit(before)
        (state.scope ?: scope).launch {
            val saved = SupabaseApi.updatePrivacy(context, edit)
            if (saved == null) {
                // The switch goes back, so it never shows a choice the server doesn't have.
                privacy = before
                Notice.show("Couldn't save that. Try again.")
                return@launch
            }
            privacy = saved
            state.nearbyOptIn = saved.nearbyOptIn
            // The videos already posted have to follow the new choice, not only the next ones.
            if (saved.privateAccount != before.privateAccount) settleAndReload(context, state)
        }
    }

    fun openEntry(entry: SettingEntry) {
        when (entry.id) {
            "edit_profile" -> { state.settingsOpen = false; state.tab = 3; state.editingProfile = true }
            "share_profile" -> shareOwnProfile(context, handle)
            "logout" -> signOutAsk = true
            "signin" -> { state.settingsOpen = false; state.authOpen = true }
            "password" -> {
                go("account")
                if (email == null) {
                    state.settingsOpen = false
                    state.authOpen = true
                } else passwordOpen = true
            }
            "guidelines" -> OrbitWeb.open(context, OrbitWeb.GUIDELINES)
            "child_safety" -> OrbitWeb.open(context, OrbitWeb.CHILD_SAFETY)
            "privacy_policy" -> OrbitWeb.open(context, OrbitWeb.PRIVACY)
            "terms" -> OrbitWeb.open(context, OrbitWeb.TERMS)
            "deletion" -> OrbitWeb.open(context, OrbitWeb.DELETION)
            "discover" -> state.discover.tuning = true
            "delete" -> if (email == null) { state.settingsOpen = false; state.authOpen = true } else go("delete")
            else -> go(entry.destination)
        }
    }

    // From the first page the shell takes over, so the back gesture can carry the screen away.
    BackHandler(page != "main" || searchOpen) {
        if (page != "main") back() else { searchOpen = false; query = "" }
    }

    fun watch(url: String) {
        state.startKey = url
        state.profilePlayerKey = url
        state.settingsPage = page
        state.profilePlayerPosts = listOf(FeedPost("", "", "", "", "0", "0", videoUrl = url))
    }

    when (page) {
        "standing" -> { StandingScreen(onOpenVideo = ::watch, onBack = ::back); return }
        "fix_birthday" -> { FixBirthdayScreen(::back) { back() }; return }
        "review" -> {
            ReviewScreen(onOpenVideo = ::watch, onOpenLive = { state.settingsPage = page; state.liveAsHost = false; state.liveRoom = it }, onOpenProfile = { state.settingsPage = page; state.openProfile(it, handle) }, onBack = ::back)
            return
        }
        "delete" -> {
            DeleteAccountScreen(handle, onDeleted = {
                Auth.forget(context)
                Notice.show("Your account is deleted")
                (context as ComponentActivity).recreate()
            }, onBack = ::back)
            return
        }
    }

    if (page != "main") {
        SettingsDetail(
            page = page,
            state = state,
            email = email,
            privacy = privacy,
            privacyFailed = privacyFailed,
            onOpen = ::go,
            onBack = ::back,
            onRetry = { privacyTry++ },
            onSignIn = { state.settingsOpen = false; state.authOpen = true },
            onPrivacy = ::change,
            onPassword = {
                if (email == null) {
                    state.settingsOpen = false
                    state.authOpen = true
                } else passwordOpen = true
            },
            onDelete = { go("delete") },
            onBirthday = { go("birthday") },
            onFixBirthday = { go("fix_birthday") }
        )
    } else {
        SettingsHome(
            state = state,
            email = email,
            privacy = privacy,
            blockedCount = blockedCount,
            reviewing = reviewing,
            cacheLabel = cacheLabel,
            query = query,
            searchOpen = searchOpen,
            onQuery = { query = it },
            onToggleSearch = {
                searchOpen = !searchOpen
                if (!searchOpen) query = ""
            },
            onOpen = { openEntry(it) },
            onClose = { state.settingsOpen = false }
        )
    }

    if (passwordOpen) PasswordDialog(onClose = { passwordOpen = false })
    if (signOutAsk) {
        AlertDialog(
            onDismissRequest = { signOutAsk = false },
            containerColor = settingsCardColor(),
            title = { Text("Log out?", color = c.ink, fontWeight = FontWeight.Bold) },
            text = { Text("You'll leave this account on this phone. Your videos and messages stay on Orbit.", color = c.muted) },
            confirmButton = {
                TextButton(onClick = {
                    signOutAsk = false
                    Auth.signOut(context)
                    (context as ComponentActivity).recreate()
                }) { Text("Log out", color = c.ink, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { signOutAsk = false }) { Text("Cancel", color = c.muted) } }
        )
    }
}

@Composable
private fun SettingsHome(
    state: OrbitState,
    email: String?,
    privacy: PrivacySettings?,
    blockedCount: Int,
    reviewing: Int?,
    cacheLabel: String,
    query: String,
    searchOpen: Boolean,
    onQuery: (String) -> Unit,
    onToggleSearch: () -> Unit,
    onOpen: (SettingEntry) -> Unit,
    onClose: () -> Unit
) {
    val c = OrbitTheme.colors
    val scroll = rememberScrollState()
    val collapsed by remember { derivedStateOf { scroll.value > 36 } }
    val titleAlpha by animateFloatAsState(if (collapsed) 1f else 0f, tween(OrbitMotion.COMPONENT_MS), label = "settingsTitle")
    val hits = SettingsCatalog.search(query).filter { it.id != "review" || reviewing != null }
    val searchFocus = remember { FocusRequester() }

    LaunchedEffect(searchOpen) {
        if (searchOpen) searchFocus.requestFocus()
    }

    Column(Modifier.fillMaxSize().background(c.bg)) {
        Box(Modifier.fillMaxWidth().height(56.dp)) {
            Box(
                Modifier.align(Alignment.CenterStart).size(48.dp).noRippleClickable(onClick = onClose),
                contentAlignment = Alignment.Center
            ) {
                Icon(Ph.ArrowLeftBold, "Back", tint = c.ink, modifier = Modifier.size(24.dp))
            }
            Text(
                "Settings and privacy",
                color = c.ink,
                fontSize = OrbitType.name,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.Center).alpha(titleAlpha)
            )
            Box(
                Modifier.align(Alignment.CenterEnd).size(48.dp).noRippleClickable(onClick = onToggleSearch),
                contentAlignment = Alignment.Center
            ) {
                Icon(Ph.MagnifyingGlassBold, "Search settings", tint = c.ink, modifier = Modifier.size(22.dp))
            }
        }
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(bottom = 28.dp)) {
            Text(
                "Settings and privacy",
                color = c.ink,
                fontSize = OrbitType.display,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 18.dp)
            )
            if (searchOpen) {
                Row(
                    Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(48.dp)
                        .clip(RoundedCornerShape(OrbitRadius.input)).background(settingsCardColor()).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Ph.MagnifyingGlassBold, null, tint = c.muted, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    BasicTextField(
                        query, onQuery, singleLine = true,
                        textStyle = TextStyle(color = c.ink, fontSize = OrbitType.name),
                        cursorBrush = SolidColor(c.ink),
                        modifier = Modifier.weight(1f).focusRequester(searchFocus),
                        decorationBox = { field ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (query.isEmpty()) Text("Search settings", color = c.muted, fontSize = OrbitType.name)
                                field()
                            }
                        }
                    )
                }
                Spacer(Modifier.height(12.dp))
            }
            if (query.isNotBlank() && hits.isEmpty()) {
                EmptyState("No settings match", "Nothing in Settings matches “${query.trim()}”.", action = "Clear search", onAction = { onQuery("") })
            } else if (query.isNotBlank()) {
                SettingsGroupCard {
                    hits.forEachIndexed { index, entry ->
                        SettingsNavRow(
                            iconFor(entry.id),
                            entry.title,
                            valueFor(entry, state, privacy, blockedCount, cacheLabel, email),
                            web = entry.id in SettingsCatalog.onTheWeb
                        ) { onOpen(entry) }
                        if (index < hits.lastIndex) SettingsDivider()
                    }
                }
            } else {
                SettingsCatalog.groups.forEach { group ->
                    val rows = SettingsCatalog.entries.filter { it.group == group && it.id in SettingsCatalog.topLevelIds }
                        .filter { entry ->
                            when (entry.id) {
                                "logout" -> email != null
                                "signin" -> email == null
                                "standing" -> email != null
                                "review" -> reviewing != null
                                else -> true
                            }
                        }
                    if (rows.isEmpty()) return@forEach
                    Text(
                        group,
                        color = c.muted,
                        fontSize = OrbitType.label,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 8.dp)
                    )
                    SettingsGroupCard {
                        rows.forEachIndexed { index, entry ->
                            SettingsNavRow(
                                iconFor(entry.id),
                                if (entry.id == "signin") "Log in" else entry.title,
                                if (entry.id == "review") reviewing?.takeIf { it > 0 }?.toString().orEmpty()
                                else valueFor(entry, state, privacy, blockedCount, cacheLabel, email),
                                web = entry.id in SettingsCatalog.onTheWeb
                            ) { onOpen(entry) }
                            if (index < rows.lastIndex) SettingsDivider()
                        }
                    }
                }
            }
            Text(
                "Orbit ${BuildConfig.VERSION_NAME}" + BuildConfig.BUILD.let { if (it.isBlank()) "" else ", $it" },
                color = c.muted,
                fontSize = OrbitType.meta,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 28.dp)
            )
        }
    }
}

@Composable
private fun SettingsDetail(
    page: String,
    state: OrbitState,
    email: String?,
    privacy: PrivacySettings?,
    privacyFailed: Boolean,
    onOpen: (String) -> Unit,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onSignIn: () -> Unit,
    onPrivacy: ((PrivacySettings) -> PrivacySettings) -> Unit,
    onPassword: () -> Unit,
    onDelete: () -> Unit,
    onBirthday: () -> Unit,
    onFixBirthday: () -> Unit
) {
    val context = LocalContext.current
    val c = OrbitTheme.colors
    if (page == "blocked") {
        BlockedAccountsScreen(state, onBack)
        return
    }
    val title = when (page) {
        "account" -> "Account"
        "privacy" -> "Privacy and safety"
        "permissions" -> "Permissions"
        "notifications" -> "Notifications"
        "watching" -> "Watching"
        "look" -> "Look and feel"
        "storage" -> "Storage"
        "birthday" -> "Date of birth"
        "help" -> "Help Centre"
        else -> "Settings"
    }
    Column(Modifier.fillMaxSize().background(c.bg)) {
        Box(Modifier.fillMaxWidth().height(56.dp)) {
            Box(
                Modifier.align(Alignment.CenterStart).size(48.dp).noRippleClickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(Ph.ArrowLeftBold, "Back", tint = c.ink, modifier = Modifier.size(24.dp))
            }
            Text(title, color = c.ink, fontSize = OrbitType.name, fontWeight = FontWeight.SemiBold, modifier = Modifier.align(Alignment.Center))
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 28.dp, top = 8.dp)) {
            when (page) {
                "account" -> AccountPage(email, deviceHandle(context), signInMethod(context), onPassword, onBirthday, { onOpen("standing") }, onDelete, onSignIn)
                "privacy" -> NeedsPrivacy(email, privacy, privacyFailed, onRetry, onSignIn) { p ->
                    PrivacyPage(p, Ages.limited, SafetyStore.blocked(context).size + SafetyStore.muted(context).size, onPrivacy, { onOpen("blocked") }, { onOpen("permissions") })
                }
                "permissions" -> PermissionsPage()
                "notifications" -> {
                    NeedsPrivacy(email, privacy, privacyFailed, onRetry, onSignIn) { p -> PhoneAlerts(p, onPrivacy) }
                    InboxCountPart()
                }
                "watching" -> WatchingPage { state.discover.tuning = true }
                "look" -> LookPage(state.themeMode) { state.themeMode = it; ThemeMode.save(context, it) }
                "storage" -> StoragePage()
                "help" -> HelpPage(onOpen)
                "birthday" -> BirthdayDetail(email, onSignIn, onFixBirthday)
            }
        }
    }
}

/** For settings kept on the account: shows them once they are really known, and never a guess. */
@Composable
private fun NeedsPrivacy(
    email: String?, privacy: PrivacySettings?, failed: Boolean, onRetry: () -> Unit, onSignIn: () -> Unit,
    content: @Composable (PrivacySettings) -> Unit
) {
    when {
        email == null -> EmptyState("Log in to choose this", "It's saved on your account, so it's the same on every phone.", action = "Log in", onAction = onSignIn)
        privacy != null -> content(privacy)
        failed -> OfflineState(onRetry)
        else -> SkeletonList("Loading your settings", rows = 1)
    }
}

/** What Orbit has, what follows from it, and how to correct it. */
@Composable
internal fun BirthdayDetail(email: String?, onSignIn: () -> Unit, onFix: () -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { Ages.check(context) }
    val age = Ages.mine
    when {
        email == null -> EmptyState("Log in to see this", "Your date of birth is saved on your account.", action = "Log in", onAction = onSignIn)
        age == null -> SkeletonList("Loading your date of birth", rows = 1)
        else -> BirthdayPage(age, onFix)
    }
}

@Composable
internal fun BirthdayPage(age: MyAge, onFix: () -> Unit) {
    SettingsGroupCard {
        SettingsValueRow("Date of birth", age.born?.words.orEmpty())
        if (age.wanted == null) {
            SettingsDivider()
            SettingsNavRow(Ph.PencilSimpleLineBold, "Correct it", "", onClick = onFix)
        }
    }
    SettingsNote(if (age.wanted != null) "You asked to change this to ${age.wanted.words}. A person is looking at it." else "Nobody else on Orbit can see this.")
    if (age.group == "adult") SettingsPart("What it opens for you", "If the date is wrong, correct it. A person may need to look at the change first.") {
        FactRow(Ph.VideoCameraBold, "Lives", "You can host one, join one on camera, and watch lives for adults only."); Line()
        FactRow(Ph.EnvelopeSimpleBold, "Messages", "You choose who can write to you, everyone included."); Line()
        FactRow(Ph.MapPinBold, "Nearby", "You can turn it on in Privacy and safety.")
    }
    else Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
        Text("Until you are $GROWN_UP", color = OrbitTheme.colors.ink, fontSize = OrbitType.section, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 12.dp))
        TEEN_LIMITS.forEach { LimitLine(it) }
    }
}

/** This phone's own switch, then which alerts the account wants. The second part is the same on every phone. */
@Composable
internal fun PhoneAlerts(p: PrivacySettings, onPrivacy: ((PrivacySettings) -> PrivacySettings) -> Unit) {
    val context = LocalContext.current
    var busy by remember { mutableStateOf(false) }
    // Android's own switch can change while Orbit is in the background.
    var allowed by remember { mutableStateOf(Alerts.allowed(context)) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) { allowed = Alerts.allowed(context); onPauseOrDispose { } }
    val turnOn = rememberTurnOnAlerts { busy = it }
    val on = Alerts.on && allowed
    val blocked = Alerts.on && !allowed
    SettingsPart("Alerts on this phone", "Google delivers alerts to your phone. It is told that something happened and who did it, never what they wrote.") {
        SwitchRow(
            if (busy) "Turning on" else "Alerts",
            if (blocked) "Orbit is blocked in your phone's own notification settings. Turn it on there first." else if (on) "This phone tells you, also when Orbit is closed." else "Nothing reaches this phone while Orbit is closed.",
            on || busy
        ) {
            when {
                busy -> Unit
                it && blocked -> Alerts.systemSettings(context)
                it -> turnOn()
                else -> Alerts.turnOff(context)
            }
        }
    }
    SettingsPart("What to tell you about", "The same on every phone where you turn alerts on.") {
        SwitchRow("Messages", "When someone writes to you.", p.alertMessages) { v -> onPrivacy { it.copy(alertMessages = v) } }; Line()
        SwitchRow("Comments and replies", "On your videos, and answers to what you wrote.", p.alertComments) { v -> onPrivacy { it.copy(alertComments = v) } }; Line()
        SwitchRow("Lives", "When someone you follow goes live, if you can watch it.", p.alertLives) { v -> onPrivacy { it.copy(alertLives = v) } }
    }
}

@Composable
private fun SettingsNote(text: String) {
    Text(text, color = OrbitTheme.colors.muted, fontSize = OrbitType.label, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
}

/** What the sign-in service told us. Null until it has, and then the row isn't shown. */
private fun signInMethod(context: Context): String? =
    when (context.getSharedPreferences("orbit", Context.MODE_PRIVATE).getString("auth_provider", null)) {
        "google" -> "Google"
        "email" -> "Email and password"
        else -> null
    }

@Composable
internal fun SettingsGroupCard(content: @Composable () -> Unit) {
    Column(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth()
            .clip(RoundedCornerShape(OrbitRadius.input))
            .background(settingsCardColor())
    ) { content() }
}

@Composable
private fun SettingsNavRow(
    icon: ImageVector,
    title: String,
    value: String,
    danger: Boolean = false,
    web: Boolean = false,
    onClick: () -> Unit
) {
    val c = OrbitTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 54.dp).noRippleClickable(onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = c.ink.copy(alpha = OrbitAlpha.muted), modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Text(title, color = if (danger) OrbitClay else c.ink, fontSize = OrbitType.name, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        if (value.isNotEmpty()) {
            Text(value, color = c.muted, fontSize = OrbitType.body, modifier = Modifier.padding(end = 4.dp), style = OrbitType.tabular)
        }
        Icon(if (web) Ph.ArrowSquareOutBold else Ph.CaretRightBold, if (web) "Opens the web page" else null, tint = c.ink.copy(alpha = OrbitAlpha.off), modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun SettingsValueRow(title: String, value: String) {
    val c = OrbitTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = c.ink, fontSize = OrbitType.name, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        Text(value, color = c.muted, fontSize = OrbitType.body, style = OrbitType.tabular)
    }
}

@Composable
private fun SettingsDivider() {
    Box(Modifier.fillMaxWidth().padding(start = 50.dp).height(1.dp).background(OrbitTheme.colors.line))
}

@Composable
internal fun OrbitSwitch(on: Boolean) {
    val c = OrbitTheme.colors
    Box(Modifier.width(50.dp).height(30.dp).clip(RoundedCornerShape(OrbitRadius.input)).background(if (on) c.ink else c.line).padding(2.dp)) {
        Box(
            Modifier.align(if (on) Alignment.CenterEnd else Alignment.CenterStart).size(26.dp)
                .clip(CircleShape).background(c.bg)
        )
    }
}

/** The page colour with a breath of ink, so a card shows without being a new colour. */
@Composable
private fun settingsCardColor(): Color = OrbitTheme.colors.let { it.ink.copy(alpha = OrbitAlpha.wash).compositeOver(it.bg) }

private fun iconFor(id: String): ImageVector = when (id) {
    "standing" -> Ph.ScalesBold
    "review" -> Ph.FlagBold
    "edit_profile" -> Ph.PencilSimpleLineBold
    "share_profile" -> Ph.ShareNetworkBold
    "permissions" -> Ph.ShieldBold
    "password" -> Ph.KeyBold
    "delete", "deletion" -> Ph.TrashBold
    "privacy", "private_account" -> Ph.LockBold
    "blocked" -> Ph.ProhibitBold
    "who_comment" -> Ph.ChatCircleBold
    "who_message" -> Ph.EnvelopeSimpleBold
    "liked_visibility" -> Ph.HeartBold
    "notifications" -> Ph.BellBold
    "watching", "autoplay" -> Ph.PlayCircleBold
    "captions" -> Ph.ChatCircleBold
    "discover" -> Ph.CompassBold
    "download_mark" -> Ph.DownloadSimpleBold
    "look" -> Ph.SunBold
    "reduce_motion" -> Ph.PersonSimpleBold
    "text_size" -> Ph.TextAaBold
    "location" -> Ph.MapPinBold
    "storage" -> Ph.HardDrivesBold
    "data_saver" -> Ph.GaugeBold
    "help" -> Ph.QuestionBold
    "guidelines" -> Ph.UsersThreeBold
    "child_safety" -> Ph.ShieldBold
    "privacy_policy" -> Ph.ShieldCheckBold
    "terms" -> Ph.FileTextBold
    "birthday" -> Ph.CakeBold
    "logout" -> Ph.SignOutBold
    else -> Ph.UserBold
}

private fun valueFor(
    entry: SettingEntry,
    state: OrbitState,
    privacy: PrivacySettings?,
    blockedCount: Int,
    cacheLabel: String,
    email: String?
): String = when (entry.id) {
    "privacy" -> if (privacy?.privateAccount == true) "Private" else ""
    "private_account" -> onOff(privacy?.privateAccount)
    "blocked" -> if (blockedCount > 0) "$blockedCount" else ""
    "who_comment" -> privacy?.let { audienceLabel(it.whoCanComment) }.orEmpty()
    "who_message" -> privacy?.let { audienceLabel(it.whoCanMessage) }.orEmpty()
    "liked_visibility" -> privacy?.let { if (it.hideLiked) "Only you" else "Everyone" }.orEmpty()
    "location" -> onOff(privacy?.nearbyOptIn)
    "look" -> state.themeMode.label
    "storage" -> cacheLabel
    "autoplay" -> onOff(Comfort.Autoplay.on)
    "captions" -> onOff(Comfort.Captions.on)
    "data_saver" -> onOff(Comfort.DataSaver.on)
    "reduce_motion" -> onOff(Comfort.ReduceMotion.on)
    "account" -> email?.substringBefore("@").orEmpty()
    else -> ""
}

/** Blank while it isn't known. */
private fun onOff(on: Boolean?): String = when (on) { true -> "On"; false -> "Off"; null -> "" }

private fun audienceLabel(value: String) = when (SupabaseApi.normalizeAudience(value)) {
    "friends" -> "Friends"
    "none" -> "No one"
    else -> "Everyone"
}

private fun shareOwnProfile(context: Context, handle: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, "I'm @$handle on Orbit.")
    }
    context.startActivity(Intent.createChooser(send, "Share profile").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

internal fun formatCacheSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    bytes < 1024L * 1024 * 1024 -> "${bytes / (1024 * 1024)} MB"
    else -> "${bytes * 10 / (1024L * 1024 * 1024) / 10.0} GB"
}

@Composable
private fun PasswordDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    val c = OrbitTheme.colors
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = settingsCardColor(),
        title = { Text("Change password", color = c.ink, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text("Use at least 6 characters. Your current session stays signed in.", color = c.muted, fontSize = OrbitType.body)
                Spacer(Modifier.height(10.dp))
                BasicTextField(
                    password, { password = it; error = null },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    textStyle = TextStyle(color = c.ink, fontSize = OrbitType.name),
                    cursorBrush = SolidColor(c.ink),
                    modifier = Modifier.fillMaxWidth().padding(12.dp)
                )
                error?.let { Text(it, color = OrbitClay, fontSize = OrbitType.label, modifier = Modifier.padding(top = 6.dp)) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                if (password.length < 6) {
                    error = "Use at least 6 characters."
                    return@TextButton
                }
                busy = true
                scope.launch {
                    val result = Auth.updatePassword(context, password)
                    busy = false
                    if (result == null) {
                        Notice.show("Password saved")
                        onClose()
                    } else error = result
                }
            }) { Text(if (busy) "Saving…" else "Save", color = c.ink, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel", color = c.muted) } }
    )
}
