package com.orbit.social

import android.content.Context
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private val audienceOptions = listOf("everyone" to "Everyone", "friends" to "Friends", "none" to "No one")

@Composable
internal fun SettingsScreen(state: OrbitState) {
    val context = LocalContext.current
    val c = OrbitTheme.colors
    val prefs = remember { context.getSharedPreferences("orbit", Context.MODE_PRIVATE) }
    val email = Auth.email(context)
    var query by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    var privacy by remember { mutableStateOf(PrivacySettings()) }
    var savedNote by remember { mutableStateOf<String?>(null) }
    var blockedOpen by remember { mutableStateOf(false) }
    var passwordOpen by remember { mutableStateOf(false) }
    var signOutAsk by remember { mutableStateOf(false) }
    var deleteAsk by remember { mutableStateOf(false) }
    var activityOn by remember { mutableStateOf(prefs.getBoolean("activity_status", false)) }
    var pushOn by remember { mutableStateOf(prefs.getBoolean("setting_push", true)) }
    var commentAlerts by remember { mutableStateOf(prefs.getBoolean("setting_comment_alerts", true)) }
    var followAlerts by remember { mutableStateOf(prefs.getBoolean("setting_follow_alerts", true)) }
    var autoplay by remember { mutableStateOf(prefs.getBoolean("setting_autoplay", true)) }
    var dataSaver by remember { mutableStateOf(prefs.getBoolean("setting_data_saver", false)) }
    var reduceMotion by remember { mutableStateOf(prefs.getBoolean("setting_reduce_motion", false)) }
    var captions by remember { mutableStateOf(prefs.getBoolean("setting_captions", true)) }

    LaunchedEffect(email) {
        if (email != null) SupabaseApi.loadPrivacy(context)?.let {
            privacy = it
            state.nearbyOptIn = it.nearbyOptIn
        }
    }

    fun persist(next: PrivacySettings) {
        privacy = next
        state.nearbyOptIn = next.nearbyOptIn
        if (email == null) {
            Toast.makeText(context, "Sign in to save privacy settings", Toast.LENGTH_SHORT).show()
            return
        }
        scope.launch {
            savedNote = if (SupabaseApi.savePrivacy(context, next)) "Saved" else "Couldn't save"
        }
    }

    fun saveLocal(key: String, on: Boolean) {
        prefs.edit().putBoolean(key, on).apply()
        savedNote = "Saved"
    }

    if (blockedOpen) {
        BlockedAccountsScreen { blockedOpen = false }
        return
    }

    val hits = SettingsCatalog.search(query)
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
    }

    Column(Modifier.fillMaxSize().background(c.bg)) {
        Box(Modifier.fillMaxWidth().height(56.dp)) {
            Icon(
                Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = c.ink,
                modifier = Modifier.align(Alignment.CenterStart).noRippleClickable { state.settingsOpen = false }
                    .padding(16.dp).size(24.dp)
            )
            Text("Settings", color = c.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Center))
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            Row(
                Modifier.padding(horizontal = OrbitSpace.gutter, vertical = 8.dp).fillMaxWidth().height(48.dp)
                    .clip(RoundedCornerShape(OrbitRadius.input)).background(c.tile)
                    .border(1.dp, c.line, RoundedCornerShape(OrbitRadius.input)).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Outlined.Search, "Search settings", tint = c.muted, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                BasicTextField(
                    query, { query = it }, singleLine = true,
                    textStyle = TextStyle(color = c.ink, fontSize = 16.sp),
                    cursorBrush = SolidColor(c.ink),
                    modifier = Modifier.weight(1f),
                    decorationBox = { field ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (query.isEmpty()) Text("Search settings", color = c.muted, fontSize = 16.sp)
                            field()
                        }
                    }
                )
            }
            savedNote?.let {
                Text(it, color = if (it == "Saved") c.muted else OrbitClay, fontSize = 13.sp, modifier = Modifier.padding(horizontal = OrbitSpace.gutter, vertical = 4.dp))
            }

            if (query.isNotBlank() && hits.isEmpty()) {
                EmptyState("No settings match", "Nothing in Settings matches “${query.trim()}”.", action = "Clear search", onAction = { query = "" })
            } else {
                val visible = if (query.isBlank()) SettingsCatalog.entries else hits
                SettingsCatalog.groups.forEach { group ->
                    val rows = visible.filter { it.group == group }
                    if (rows.isEmpty()) return@forEach
                    Text(
                        group, color = c.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = OrbitSpace.gutter, top = 22.dp, bottom = 6.dp)
                    )
                    rows.forEach { entry ->
                        when (entry.id) {
                            "private_account" -> PrefToggle(entry, privacy.privateAccount) { persist(privacy.copy(privateAccount = it)) }
                            "who_message" -> PrefChoice(entry, privacy.whoCanMessage) { persist(privacy.copy(whoCanMessage = it)) }
                            "who_comment" -> PrefChoice(entry, privacy.whoCanComment) { persist(privacy.copy(whoCanComment = it)) }
                            "liked_visibility" -> PrefToggle(entry, privacy.hideLiked) { persist(privacy.copy(hideLiked = it)) }
                            "activity_status" -> PrefToggle(entry, activityOn) { activityOn = it; saveLocal("activity_status", it) }
                            "location" -> PrefToggle(entry, privacy.nearbyOptIn) { persist(privacy.copy(nearbyOptIn = it)) }
                            "push" -> PrefToggle(entry, pushOn) { pushOn = it; saveLocal("setting_push", it) }
                            "comment_alerts" -> PrefToggle(entry, commentAlerts) { commentAlerts = it; saveLocal("setting_comment_alerts", it) }
                            "follow_alerts" -> PrefToggle(entry, followAlerts) { followAlerts = it; saveLocal("setting_follow_alerts", it) }
                            "autoplay" -> PrefToggle(entry, autoplay) { autoplay = it; saveLocal("setting_autoplay", it) }
                            "data_saver" -> PrefToggle(entry, dataSaver) { dataSaver = it; saveLocal("setting_data_saver", it) }
                            "reduce_motion" -> PrefToggle(entry, reduceMotion) { reduceMotion = it; saveLocal("setting_reduce_motion", it) }
                            "captions" -> PrefToggle(entry, captions) { captions = it; saveLocal("setting_captions", it) }
                            "theme" -> ThemePref(entry, state, context)
                            "edit_profile" -> PrefNav(entry) { state.settingsOpen = false; state.tab = 3; state.editingProfile = true }
                            "blocked" -> PrefNav(entry, "${SafetyStore.blocked(context).size}") { blockedOpen = true }
                            "password" -> PrefNav(entry) {
                                if (email == null) { state.settingsOpen = false; state.authOpen = true }
                                else passwordOpen = true
                            }
                            "account_info" -> PrefNav(entry, email ?: "Signed out") {}
                            "sessions" -> PrefNav(entry, "This phone") {}
                            "sign_in_methods" -> PrefNav(entry, if (email != null) "Email" else "Signed out") {}
                            "storage" -> PrefNav(entry) {
                                context.cacheDir.resolve("thumbs").deleteRecursively()
                                savedNote = "Saved"
                                Notice.show("Cleared cached thumbnails")
                            }
                            "version" -> PrefNav(entry, version) {}
                            else -> PrefNav(entry) {}
                        }
                    }
                }
            }

            Text(
                "Account actions", color = c.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = OrbitSpace.gutter, top = 28.dp, bottom = 6.dp)
            )
            if (email == null) {
                PrefNav(SettingEntry("signin", "Account", "Sign in or create account", "Return to the screen you were on after signing in.")) {
                    state.settingsOpen = false
                    state.authOpen = true
                }
            } else {
                PrefNav(SettingEntry("signout", "Account", "Sign out", "Leaves this account on this phone. Your videos stay on Orbit."), danger = true) {
                    signOutAsk = true
                }
            }
            PrefNav(
                SettingEntry("delete", "Account", "Delete account", "Permanently removes the account. This is separate from signing out."),
                danger = true
            ) { deleteAsk = true }
        }
    }

    if (passwordOpen) PasswordDialog(onClose = { passwordOpen = false })
    if (signOutAsk) {
        AlertDialog(
            onDismissRequest = { signOutAsk = false },
            containerColor = c.panel,
            title = { Text("Sign out?", color = c.ink, fontWeight = FontWeight.Bold) },
            text = { Text("You'll leave this account on this phone. Your videos and messages stay on Orbit.", color = c.muted) },
            confirmButton = {
                TextButton(onClick = {
                    signOutAsk = false
                    Auth.signOut(context)
                    (context as ComponentActivity).recreate()
                }) { Text("Sign out", color = OrbitClay, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { signOutAsk = false }) { Text("Cancel", color = c.muted) } }
        )
    }
    if (deleteAsk) {
        AlertDialog(
            onDismissRequest = { deleteAsk = false },
            containerColor = c.panel,
            title = { Text("Delete this account?", color = c.ink, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Deleting removes your profile, videos and messages. This cannot be undone, and it is not the same as signing out. Orbit can't finish deletion from the app yet, so nothing has been removed.",
                    color = c.muted
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    deleteAsk = false
                    Notice.show("Account deletion isn't available in the app yet. Nothing was removed.")
                }) { Text("I understand", color = OrbitClay, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { deleteAsk = false }) { Text("Cancel", color = c.muted) } }
        )
    }
}

@Composable
private fun PrefNav(entry: SettingEntry, value: String = "", danger: Boolean = false, onClick: () -> Unit) {
    val c = OrbitTheme.colors
    Column(
        Modifier.fillMaxWidth().noRippleClickable(onClick = onClick).padding(horizontal = OrbitSpace.gutter, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(entry.title, color = if (danger) OrbitClay else c.ink, fontSize = 16.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            if (value.isNotEmpty()) Text(value, color = c.muted, fontSize = 13.sp, style = OrbitType.tabular)
        }
        Text(entry.description, color = c.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
private fun PrefToggle(entry: SettingEntry, on: Boolean, onChange: (Boolean) -> Unit) {
    val c = OrbitTheme.colors
    Row(
        Modifier.fillMaxWidth().noRippleToggleable(value = on, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = OrbitSpace.gutter, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(entry.title, color = c.ink, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text(entry.description, color = c.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
            Text(if (on) "On" else "Off", color = c.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 2.dp))
        }
        OrbitSwitch(on)
    }
}

@Composable
private fun PrefChoice(entry: SettingEntry, value: String, onPick: (String) -> Unit) {
    val c = OrbitTheme.colors
    val selectedValue = SupabaseApi.normalizeAudience(value)
    Column(Modifier.fillMaxWidth().padding(horizontal = OrbitSpace.gutter, vertical = 12.dp)) {
        Text(entry.title, color = c.ink, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        Text(entry.description, color = c.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp, bottom = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            audienceOptions.forEach { (option, label) ->
                val selected = option == selectedValue
                Text(
                    label,
                    color = if (selected) c.onAccent else c.ink,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(OrbitRadius.compact))
                        .background(if (selected) c.accent else c.bg)
                        .border(1.dp, if (selected) c.accent else c.line, RoundedCornerShape(OrbitRadius.compact))
                        .noRippleClickable { onPick(option) }
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun ThemePref(entry: SettingEntry, state: OrbitState, context: Context) {
    val c = OrbitTheme.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = OrbitSpace.gutter, vertical = 12.dp)) {
        Text(entry.title, color = c.ink, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        Text(entry.description, color = c.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp, bottom = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeMode.entries.forEach { mode ->
                val on = state.themeMode == mode
                Box(
                    Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(OrbitRadius.compact))
                        .background(if (on) c.ink else c.bg)
                        .border(1.dp, if (on) c.ink else c.line, RoundedCornerShape(OrbitRadius.compact))
                        .noRippleClickable { state.themeMode = mode; ThemeMode.save(context, mode) },
                    contentAlignment = Alignment.Center
                ) { Text(mode.label, color = if (on) c.bg else c.ink, fontWeight = FontWeight.SemiBold, fontSize = 14.sp) }
            }
        }
    }
}

@Composable
private fun OrbitSwitch(on: Boolean) {
    val c = OrbitTheme.colors
    Box(
        Modifier.width(50.dp).height(30.dp).clip(RoundedCornerShape(15.dp)).background(if (on) c.ink else c.line).padding(2.dp)
    ) {
        Box(
            Modifier.align(if (on) Alignment.CenterEnd else Alignment.CenterStart).size(26.dp)
                .clip(androidx.compose.foundation.shape.CircleShape).background(c.bg)
        )
    }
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
        containerColor = c.panel,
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
                    modifier = Modifier.fillMaxWidth().border(1.dp, c.line, RoundedCornerShape(OrbitRadius.input)).padding(12.dp)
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
