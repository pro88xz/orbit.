package com.devbangs.orbit

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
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

private val audienceOptions = listOf("everyone" to "Everyone", "friends" to "Friends", "none" to "No one")

@Composable
internal fun SettingsScreen(state: OrbitState) {
    val context = LocalContext.current
    val c = OrbitTheme.colors
    val prefs = remember { context.getSharedPreferences("orbit", Context.MODE_PRIVATE) }
    val email = Auth.email(context)
    val scope = rememberCoroutineScope()
    var page by remember { mutableStateOf(state.settingsPage ?: "main") }
    var reviewing by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(Unit) { state.settingsPage = null }
    var query by remember { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(false) }
    var privacy by remember { mutableStateOf(PrivacySettings()) }
    var passwordOpen by remember { mutableStateOf(false) }
    var signOutAsk by remember { mutableStateOf(false) }
    var activityOn by remember { mutableStateOf(prefs.getBoolean("activity_status", false)) }
    var pushOn by remember { mutableStateOf(prefs.getBoolean("setting_push", true)) }
    var commentAlerts by remember { mutableStateOf(prefs.getBoolean("setting_comment_alerts", true)) }
    var followAlerts by remember { mutableStateOf(prefs.getBoolean("setting_follow_alerts", true)) }
    var autoplay by remember { mutableStateOf(prefs.getBoolean("setting_autoplay", true)) }
    var startMuted by remember { mutableStateOf(prefs.getBoolean("setting_start_muted", false)) }
    var dataSaver by remember { mutableStateOf(prefs.getBoolean("setting_data_saver", false)) }
    var reduceMotion by remember { mutableStateOf(prefs.getBoolean("setting_reduce_motion", false)) }
    var captions by remember { mutableStateOf(prefs.getBoolean("setting_captions", true)) }
    var watermark by remember { mutableStateOf(prefs.getBoolean("setting_mark_downloads", true)) }
    var cacheTick by remember { mutableStateOf(0) }
    val cacheLabel = remember(cacheTick) { formatCacheSize(cacheSize(context.cacheDir)) }
    val blockedCount = SafetyStore.blocked(context).size + SafetyStore.muted(context).size
    val handle = remember { deviceHandle(context) }

    LaunchedEffect(email) {
        if (email != null) SupabaseApi.loadPrivacy(context)?.let {
            privacy = it
            state.nearbyOptIn = it.nearbyOptIn
        }
    }

    LaunchedEffect(email, page) { if (email != null && page == "main") reviewing = TrustApi.reviewerWaiting(context) }

    fun persist(next: PrivacySettings) {
        val audienceChanged = next.privateAccount != privacy.privateAccount
        privacy = next
        state.nearbyOptIn = next.nearbyOptIn
        if (email == null) {
            Notice.show("Sign in to save privacy settings")
            return
        }
        (state.scope ?: scope).launch {
            if (!SupabaseApi.savePrivacy(context, next)) Notice.show("Couldn't save that. Try again.")
            // The videos already posted have to follow the new choice, not only the next ones.
            else if (audienceChanged) settleAndReload(context, state)
        }
    }

    fun saveLocal(key: String, on: Boolean) {
        prefs.edit().putBoolean(key, on).apply()
    }

    fun openEntry(entry: SettingEntry) {
        when (entry.id) {
            "edit_profile" -> { state.settingsOpen = false; state.tab = 3; state.editingProfile = true }
            "share_profile" -> shareOwnProfile(context, handle)
            "logout" -> signOutAsk = true
            "signin" -> { state.settingsOpen = false; state.authOpen = true }
            "password" -> {
                page = "account"
                if (email == null) {
                    state.settingsOpen = false
                    state.authOpen = true
                } else passwordOpen = true
            }
            "sessions", "sign_in_methods" -> page = "account"
            "delete" -> if (email == null) { state.settingsOpen = false; state.authOpen = true } else page = "delete"
            else -> page = entry.destination
        }
    }

    BackHandler {
        when {
            page != "main" -> page = "main"
            searchOpen -> { searchOpen = false; query = "" }
            else -> state.settingsOpen = false
        }
    }

    fun watch(url: String) {
        state.startKey = url
        state.profilePlayerKey = url
        state.settingsPage = page
        state.profilePlayerPosts = listOf(FeedPost("", "", "", "", "0", "0", videoUrl = url))
    }

    when (page) {
        "standing" -> { StandingScreen(onOpenVideo = ::watch, onBack = { page = "main" }); return }
        "review" -> {
            ReviewScreen(onOpenVideo = ::watch, onOpenProfile = { state.settingsPage = page; state.openProfile(it, handle) }, onBack = { page = "main" })
            return
        }
        "delete" -> {
            DeleteAccountScreen(handle, onDeleted = {
                Auth.forget(context)
                Notice.show("Your account is deleted")
                (context as ComponentActivity).recreate()
            }, onBack = { page = "account" })
            return
        }
    }

    if (page != "main") {
        SettingsDetail(
            page = page,
            state = state,
            email = email,
            privacy = privacy,
            activityOn = activityOn,
            pushOn = pushOn,
            commentAlerts = commentAlerts,
            followAlerts = followAlerts,
            autoplay = autoplay,
            startMuted = startMuted,
            captions = captions,
            reduceMotion = reduceMotion,
            dataSaver = dataSaver,
            watermark = watermark,
            cacheLabel = cacheLabel,
            onBack = { page = "main" },
            onPrivacy = { persist(it) },
            onActivity = { activityOn = it; saveLocal("activity_status", it) },
            onPush = { pushOn = it; saveLocal("setting_push", it) },
            onCommentAlerts = { commentAlerts = it; saveLocal("setting_comment_alerts", it) },
            onFollowAlerts = { followAlerts = it; saveLocal("setting_follow_alerts", it) },
            onAutoplay = { autoplay = it; saveLocal("setting_autoplay", it) },
            onStartMuted = { startMuted = it; saveLocal("setting_start_muted", it) },
            onCaptions = { captions = it; saveLocal("setting_captions", it) },
            onReduceMotion = { reduceMotion = it; saveLocal("setting_reduce_motion", it) },
            onDataSaver = { dataSaver = it; saveLocal("setting_data_saver", it) },
            onWatermark = { watermark = it; saveLocal("setting_mark_downloads", it) },
            onPassword = {
                if (email == null) {
                    state.settingsOpen = false
                    state.authOpen = true
                } else passwordOpen = true
            },
            onDelete = { page = "delete" },
            onClearCache = {
                clearOrbitCache(context.cacheDir)
                cacheTick++
                Notice.show("Cache cleared")
            }
        )
    } else {
        SettingsHome(
            state = state,
            email = email,
            privacy = privacy,
            activityOn = activityOn,
            watermark = watermark,
            dataSaver = dataSaver,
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
    privacy: PrivacySettings,
    activityOn: Boolean,
    watermark: Boolean,
    dataSaver: Boolean,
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
                fontSize = 17.sp,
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
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 18.dp)
            )
            if (searchOpen) {
                Row(
                    Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(48.dp)
                        .clip(RoundedCornerShape(14.dp)).background(settingsCardColor()).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Ph.MagnifyingGlassBold, null, tint = c.muted, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    BasicTextField(
                        query, onQuery, singleLine = true,
                        textStyle = TextStyle(color = c.ink, fontSize = 16.sp),
                        cursorBrush = SolidColor(c.ink),
                        modifier = Modifier.weight(1f).focusRequester(searchFocus),
                        decorationBox = { field ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (query.isEmpty()) Text("Search settings", color = c.muted, fontSize = 16.sp)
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
                            valueFor(entry, state, privacy, activityOn, watermark, dataSaver, blockedCount, cacheLabel, email)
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
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 8.dp)
                    )
                    SettingsGroupCard {
                        rows.forEachIndexed { index, entry ->
                            SettingsNavRow(
                                iconFor(entry.id),
                                if (entry.id == "signin") "Log in" else entry.title,
                                if (entry.id == "review") reviewing?.takeIf { it > 0 }?.toString().orEmpty()
                                else valueFor(entry, state, privacy, activityOn, watermark, dataSaver, blockedCount, cacheLabel, email)
                            ) { onOpen(entry) }
                            if (index < rows.lastIndex) SettingsDivider()
                        }
                    }
                }
            }
            Text(
                "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                color = c.muted,
                fontSize = 12.sp,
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
    privacy: PrivacySettings,
    activityOn: Boolean,
    pushOn: Boolean,
    commentAlerts: Boolean,
    followAlerts: Boolean,
    autoplay: Boolean,
    startMuted: Boolean,
    captions: Boolean,
    reduceMotion: Boolean,
    dataSaver: Boolean,
    watermark: Boolean,
    cacheLabel: String,
    onBack: () -> Unit,
    onPrivacy: (PrivacySettings) -> Unit,
    onActivity: (Boolean) -> Unit,
    onPush: (Boolean) -> Unit,
    onCommentAlerts: (Boolean) -> Unit,
    onFollowAlerts: (Boolean) -> Unit,
    onAutoplay: (Boolean) -> Unit,
    onStartMuted: (Boolean) -> Unit,
    onCaptions: (Boolean) -> Unit,
    onReduceMotion: (Boolean) -> Unit,
    onDataSaver: (Boolean) -> Unit,
    onWatermark: (Boolean) -> Unit,
    onPassword: () -> Unit,
    onDelete: () -> Unit,
    onClearCache: () -> Unit
) {
    val context = LocalContext.current
    val c = OrbitTheme.colors
    if (page == "blocked") {
        BlockedAccountsScreen(state, onBack)
        return
    }
    val title = when (page) {
        "account" -> "Account"
        "security" -> "Security and permissions"
        "private_account" -> "Private account"
        "activity_status" -> "Activity status"
        "who_comment" -> "Comments"
        "who_message" -> "Direct messages"
        "downloads" -> "Downloads & watermark"
        "liked_visibility" -> "Liked videos"
        "notifications" -> "Notifications"
        "playback" -> "Playback"
        "display" -> "Display"
        "accessibility" -> "Accessibility"
        "location" -> "Contacts and location"
        "storage" -> "Free up space"
        "data_saver" -> "Data Saver"
        "help" -> "Help Centre"
        "privacy_policy" -> "Privacy Centre"
        "terms" -> "Terms and policies"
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
            Text(title, color = c.ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.align(Alignment.Center))
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 28.dp, top = 8.dp)) {
            when (page) {
                "account" -> {
                    SettingsGroupCard {
                        SettingsValueRow("Email", email ?: "Signed out")
                        SettingsDivider()
                        SettingsValueRow("Username", deviceHandle(context))
                        SettingsDivider()
                        SettingsNavRow(Ph.KeyBold, "Password", "") { onPassword() }
                        SettingsDivider()
                        SettingsValueRow("Active sessions", "This phone")
                        SettingsDivider()
                        SettingsValueRow("Sign-in methods", if (email != null) "Email" else "Signed out")
                    }
                    Spacer(Modifier.height(16.dp))
                    SettingsGroupCard {
                        SettingsNavRow(Ph.TrashBold, "Delete account", "", danger = true, onClick = onDelete)
                    }
                }
                "security" -> SettingsGroupCard {
                    SettingsValueRow("Camera", permissionLabel(context, Manifest.permission.CAMERA))
                    SettingsDivider()
                    SettingsValueRow("Microphone", permissionLabel(context, Manifest.permission.RECORD_AUDIO))
                    SettingsDivider()
                    SettingsValueRow("Location", permissionLabel(context, Manifest.permission.ACCESS_COARSE_LOCATION))
                    SettingsDivider()
                    SettingsNavRow(Ph.ShieldBold, "Open system settings", "") {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                                .setData(Uri.fromParts("package", context.packageName, null))
                        )
                    }
                }
                "private_account" -> ToggleDetail(
                    "Private account",
                    "People ask before they can follow you, and only followers see your videos. Your name, photo and bio stay visible. Anyone already following you keeps access until you remove them.",
                    privacy.privateAccount
                ) { onPrivacy(privacy.copy(privateAccount = it)) }
                "activity_status" -> ToggleDetail(
                    "Activity status",
                    "Show when you were last active. This stays off until you turn it on.",
                    activityOn,
                    onActivity
                )
                "who_comment" -> ChoiceDetail(
                    "Choose who can comment on your videos.",
                    privacy.whoCanComment,
                    audienceOptions
                ) { onPrivacy(privacy.copy(whoCanComment = it)) }
                "who_message" -> ChoiceDetail(
                    "Choose who can start a conversation with you.",
                    privacy.whoCanMessage,
                    audienceOptions
                ) { onPrivacy(privacy.copy(whoCanMessage = it)) }
                "downloads" -> ToggleDetail(
                    "Orbit watermark on saved videos",
                    "Saved copies can carry a small Orbit mark so the original stays identifiable. This does not change the video on Orbit.",
                    watermark,
                    onWatermark
                )
                "liked_visibility" -> ChoiceDetail(
                    "Choose who can see the videos you liked.",
                    if (privacy.hideLiked) "only_you" else "everyone",
                    listOf("everyone" to "Everyone", "only_you" to "Only you")
                ) { onPrivacy(privacy.copy(hideLiked = it == "only_you")) }
                "notifications" -> SettingsGroupCard {
                    SettingsToggleRow("Push notifications", pushOn, onPush)
                    SettingsDivider()
                    SettingsToggleRow("Comment alerts", commentAlerts, onCommentAlerts)
                    SettingsDivider()
                    SettingsToggleRow("New follower alerts", followAlerts, onFollowAlerts)
                }
                "playback" -> SettingsGroupCard {
                    SettingsToggleRow("Autoplay", autoplay, onAutoplay)
                    SettingsDivider()
                    SettingsToggleRow("Captions", captions, onCaptions)
                    SettingsDivider()
                    SettingsToggleRow("Start muted", startMuted, onStartMuted)
                }
                "display" -> ChoiceDetail(
                    "Light, Dark, or follow the system.",
                    state.themeMode.name.lowercase(),
                    ThemeMode.entries.map { it.name.lowercase() to it.label }
                ) { picked ->
                    val mode = ThemeMode.entries.first { it.name.equals(picked, true) }
                    state.themeMode = mode
                    ThemeMode.save(context, mode)
                }
                "accessibility" -> {
                    SettingsGroupCard {
                        SettingsToggleRow("Reduce motion", reduceMotion, onReduceMotion)
                        SettingsDivider()
                        SettingsToggleRow("Captions", captions, onCaptions)
                        SettingsDivider()
                        SettingsValueRow("Text size", "System")
                    }
                    Text(
                        "Orbit follows the system font size. Reduce motion uses fades instead of spatial transitions.",
                        color = c.muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
                    )
                }
                "location" -> ToggleDetail(
                    "Location sharing",
                    "Nearby stays off until you turn this on. Orbit uses a coarse area only, and you can turn it off at any time.",
                    privacy.nearbyOptIn
                ) { onPrivacy(privacy.copy(nearbyOptIn = it)) }
                "storage" -> {
                    SettingsGroupCard {
                        SettingsValueRow("Cache", cacheLabel)
                        SettingsDivider()
                        SettingsNavRow(Ph.HardDrivesBold, "Clear cache", "", onClick = onClearCache)
                    }
                    Text(
                        "Clearing cache removes thumbnail files stored on this phone. Your videos stay on Orbit.",
                        color = c.muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
                    )
                }
                "data_saver" -> ToggleDetail(
                    "Data Saver",
                    "Prefer a smaller stream on mobile data. Playback quality can drop while this is on.",
                    dataSaver,
                    onDataSaver
                )
                "help" -> InfoDetail("Orbit is for original videos. Use Search to find creators, Create to publish, and Settings to control privacy.")
                "privacy_policy" -> InfoDetail("Orbit stores your account, videos, and the privacy choices you save. Location for Nearby stays off until you turn it on.")
                "terms" -> InfoDetail("Post original videos only. Do not upload another app's watermarked export. You can log out without deleting the account.")
            }
        }
    }
}

@Composable
private fun SettingsGroupCard(content: @Composable () -> Unit) {
    Column(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(settingsCardColor())
    ) { content() }
}

@Composable
private fun SettingsNavRow(
    icon: ImageVector,
    title: String,
    value: String,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    val c = OrbitTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 54.dp).noRippleClickable(onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = c.ink.copy(alpha = 0.60f), modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Text(title, color = if (danger) OrbitClay else c.ink, fontSize = 16.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        if (value.isNotEmpty()) {
            Text(value, color = c.muted, fontSize = 14.sp, modifier = Modifier.padding(end = 4.dp), style = OrbitType.tabular)
        }
        Icon(Ph.CaretRightBold, null, tint = c.ink.copy(alpha = 0.40f), modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun SettingsValueRow(title: String, value: String) {
    val c = OrbitTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = c.ink, fontSize = 16.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        Text(value, color = c.muted, fontSize = 14.sp, style = OrbitType.tabular)
    }
}

@Composable
private fun SettingsToggleRow(title: String, on: Boolean, onChange: (Boolean) -> Unit) {
    val c = OrbitTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 54.dp).noRippleClickable { onChange(!on) }.padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = c.ink, fontSize = 16.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        Text(if (on) "On" else "Off", color = c.muted, fontSize = 14.sp, modifier = Modifier.padding(end = 10.dp))
        OrbitSwitch(on)
    }
}

@Composable
private fun SettingsDivider() {
    Box(Modifier.fillMaxWidth().padding(start = 50.dp).height(1.dp).background(OrbitTheme.colors.line))
}

@Composable
private fun ToggleDetail(title: String, body: String, on: Boolean, onChange: (Boolean) -> Unit) {
    val c = OrbitTheme.colors
    SettingsGroupCard { SettingsToggleRow(title, on, onChange) }
    Text(body, color = c.muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
}

@Composable
private fun ChoiceDetail(
    body: String,
    value: String,
    options: List<Pair<String, String>>,
    onPick: (String) -> Unit
) {
    val c = OrbitTheme.colors
    val selected = if (options.any { it.first == value }) value else SupabaseApi.normalizeAudience(value)
    SettingsGroupCard {
        options.forEachIndexed { index, (option, label) ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 54.dp).noRippleClickable { onPick(option) }.padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(label, color = c.ink, fontSize = 16.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                if (option == selected) Icon(Ph.CheckBold, "Selected", tint = c.ink, modifier = Modifier.size(18.dp))
            }
            if (index < options.lastIndex) SettingsDivider()
        }
    }
    Text(body, color = c.muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
}

@Composable
private fun InfoDetail(body: String) {
    Text(body, color = OrbitTheme.colors.ink, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
}

@Composable
private fun OrbitSwitch(on: Boolean) {
    val c = OrbitTheme.colors
    Box(Modifier.width(50.dp).height(30.dp).clip(RoundedCornerShape(15.dp)).background(if (on) c.ink else c.line).padding(2.dp)) {
        Box(
            Modifier.align(if (on) Alignment.CenterEnd else Alignment.CenterStart).size(26.dp)
                .clip(CircleShape).background(settingsCardColor())
        )
    }
}

@Composable
private fun settingsCardColor(): Color =
    if (OrbitTheme.colors.isDark) Color(0xFF161618) else Color(0xFFFAF8F4)

private fun iconFor(id: String): ImageVector = when (id) {
    "account", "signin" -> Ph.UserBold
    "standing" -> Ph.ScalesBold
    "review" -> Ph.FlagBold
    "edit_profile" -> Ph.PencilSimpleLineBold
    "share_profile" -> Ph.ShareNetworkBold
    "security" -> Ph.ShieldBold
    "password" -> Ph.KeyBold
    "sessions", "sign_in_methods" -> Ph.UserBold
    "delete" -> Ph.TrashBold
    "private_account" -> Ph.LockBold
    "activity_status" -> Ph.EyeBold
    "blocked" -> Ph.ProhibitBold
    "who_comment" -> Ph.ChatCircleBold
    "who_message" -> Ph.EnvelopeSimpleBold
    "downloads" -> Ph.DownloadSimpleBold
    "liked_visibility" -> Ph.HeartBold
    "notifications" -> Ph.BellBold
    "playback" -> Ph.PlayCircleBold
    "display" -> Ph.SunBold
    "accessibility" -> Ph.PersonSimpleBold
    "location" -> Ph.MapPinBold
    "storage" -> Ph.HardDrivesBold
    "data_saver" -> Ph.GaugeBold
    "help" -> Ph.QuestionBold
    "privacy_policy" -> Ph.ShieldCheckBold
    "terms" -> Ph.FileTextBold
    "logout" -> Ph.SignOutBold
    else -> Ph.UserBold
}

private fun valueFor(
    entry: SettingEntry,
    state: OrbitState,
    privacy: PrivacySettings,
    activityOn: Boolean,
    watermark: Boolean,
    dataSaver: Boolean,
    blockedCount: Int,
    cacheLabel: String,
    email: String?
): String = when (entry.id) {
    "private_account" -> if (privacy.privateAccount) "On" else "Off"
    "activity_status" -> if (activityOn) "On" else "Off"
    "blocked" -> if (blockedCount > 0) "$blockedCount" else ""
    "who_comment" -> audienceLabel(privacy.whoCanComment)
    "who_message" -> audienceLabel(privacy.whoCanMessage)
    "downloads" -> if (watermark) "On" else "Off"
    "liked_visibility" -> if (privacy.hideLiked) "Only you" else "Everyone"
    "display" -> state.themeMode.label
    "location" -> if (privacy.nearbyOptIn) "On" else "Off"
    "storage" -> cacheLabel
    "data_saver" -> if (dataSaver) "On" else "Off"
    "account" -> email?.substringBefore("@").orEmpty()
    else -> ""
}

private fun audienceLabel(value: String) = when (SupabaseApi.normalizeAudience(value)) {
    "friends" -> "Friends"
    "none" -> "No one"
    else -> "Everyone"
}

private fun permissionLabel(context: Context, permission: String): String =
    if (ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED) "Allowed" else "Off"

private fun shareOwnProfile(context: Context, handle: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, "I'm @$handle on Orbit.")
    }
    context.startActivity(Intent.createChooser(send, "Share profile").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

private fun cacheSize(dir: File): Long {
    if (!dir.exists()) return 0L
    return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
}

private fun clearOrbitCache(dir: File) {
    dir.resolve("thumbs").deleteRecursively()
    dir.listFiles()?.forEach { child ->
        if (child.name != "feed_video") child.deleteRecursively()
    }
}

internal fun formatCacheSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> "${bytes / (1024 * 1024)} MB"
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
                Text("Use at least 6 characters. Your current session stays signed in.", color = c.muted, fontSize = 14.sp)
                Spacer(Modifier.height(10.dp))
                BasicTextField(
                    password, { password = it; error = null },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    textStyle = TextStyle(color = c.ink, fontSize = 16.sp),
                    cursorBrush = SolidColor(c.ink),
                    modifier = Modifier.fillMaxWidth().padding(12.dp)
                )
                error?.let { Text(it, color = OrbitClay, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)) }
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
