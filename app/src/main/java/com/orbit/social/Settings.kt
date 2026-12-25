package com.orbit.social

import android.content.Context
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Accessibility
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.AlternateEmail
import androidx.compose.material.icons.outlined.MailOutline
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DataSaverOn
import androidx.compose.material.icons.outlined.SupportAgent
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Brightness6
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.offset
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.outlined.Search
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Settings. Privacy and security come first, then the account, and the destructive actions sit apart at the bottom.
 * Theme, sign in/out, Edit profile, search and the privacy controls below are real. Other rows stay placeholders.
 */
private enum class Kind { Nav, Toggle, Theme }

private data class SRow(
    val icon: ImageVector,
    val title: String,
    val kind: Kind = Kind.Nav,
    val value: String = "",
    val key: String = "",
    val default: Boolean = false,
    val onClick: () -> Unit = {}
)

private data class SSection(val title: String, val rows: List<SRow>)

private val OnGreen = Color(0xFF34C759)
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
            if (!SupabaseApi.savePrivacy(context, next)) {
                Toast.makeText(context, "Couldn't save privacy settings", Toast.LENGTH_SHORT).show()
            }
        }
    }
    fun soon(what: String) = Toast.makeText(context, "$what is coming soon", Toast.LENGTH_SHORT).show()
    fun nav(icon: ImageVector, title: String, value: String = "", onClick: (() -> Unit)? = null) =
        SRow(icon, title, Kind.Nav, value, onClick = onClick ?: { soon(title) })
    fun toggle(icon: ImageVector, title: String, key: String, default: Boolean) =
        SRow(icon, title, Kind.Toggle, key = key, default = default, onClick = { soon(title) })

    val sections = listOf(
        SSection("Privacy & security", listOf(
            nav(Icons.Filled.Key, "Password & security"),
            nav(Icons.Outlined.Block, "Blocked accounts", "0"),
            nav(Icons.Outlined.StarBorder, "Close Friends", "0"),
            toggle(Icons.Outlined.Download, "Allow downloads", "allow_downloads", true),
            nav(Icons.Outlined.Group, "Following list") { state.settingsOpen = false; state.followingListOpen = true },
            nav(Icons.Outlined.FavoriteBorder, "Liked videos"),
            nav(Icons.Outlined.Visibility, "Viewers")
        )),
        SSection("Account", listOf(
            nav(Icons.Filled.Person, "Edit profile") { state.settingsOpen = false; state.tab = 3 },
            nav(Icons.Outlined.Info, "Account information"),
            nav(Icons.Outlined.Link, "Linked accounts"),
            nav(Icons.Outlined.VideoLibrary, "Manage posts"),
            nav(Icons.Filled.Analytics, "Analytics"),
            nav(Icons.Outlined.SwapHoriz, "Switch account")
        )),
        SSection("Interactions", listOf(
            nav(Icons.Outlined.ChatBubbleOutline, "Comments"),
            nav(Icons.Outlined.AlternateEmail, "Mentions"),
            nav(Icons.Outlined.MailOutline, "Direct messages"),
            nav(Icons.Outlined.Repeat, "Reuse of content")
        )),
        SSection("Notifications", listOf(
            toggle(Icons.Outlined.Notifications, "Push notifications", "push", true),
            nav(Icons.Outlined.ChatBubbleOutline, "Comment alerts"),
            nav(Icons.Outlined.PersonAdd, "New follower alerts"),
            nav(Icons.Outlined.History, "Activity centre")
        )),
        SSection("Originality & content", listOf(
            nav(Icons.Outlined.VerifiedUser, "Originality protection"),
            nav(Icons.Outlined.AutoAwesome, "Content preferences"),
            nav(Icons.Outlined.Group, "Audience control"),
            toggle(Icons.Outlined.VerifiedUser, "Orbit watermark on saved videos", "mark_downloads", true)
        )),
        SSection("Appearance & playback", listOf(
            SRow(Icons.Outlined.Brightness6, "Theme", Kind.Theme),
            nav(Icons.Outlined.PlayCircleOutline, "Playback"),
            nav(Icons.Outlined.HighQuality, "Video quality"),
            nav(Icons.Outlined.Language, "Language"),
            nav(Icons.Outlined.Accessibility, "Accessibility")
        )),
        SSection("Data & storage", listOf(
            nav(Icons.Outlined.CloudDownload, "Offline videos & storage"),
            nav(Icons.Outlined.DeleteOutline, "Free up space"),
            nav(Icons.Outlined.DataSaverOn, "Data Saver")
        )),
        SSection("Time & safety", listOf(
            nav(Icons.Outlined.Timer, "Time and well-being"),
            nav(Icons.Outlined.Group, "Family Pairing"),
            nav(Icons.Outlined.LocationOn, "Contacts and location")
        )),
        SSection("Support & about", listOf(
            nav(Icons.Outlined.SupportAgent, "Help Centre"),
            nav(Icons.Outlined.Flag, "Report a problem"),
            nav(Icons.Outlined.PrivacyTip, "Privacy Centre"),
            nav(Icons.Outlined.Description, "Terms and policies")
        ))
    )

    Column(Modifier.fillMaxSize().background(c.bg)) {
        Box(Modifier.fillMaxWidth().height(56.dp)) {
            Icon(
                Icons.AutoMirrored.Outlined.ArrowBack, "Back", tint = c.ink,
                modifier = Modifier.align(Alignment.CenterStart).noRippleClickable { state.settingsOpen = false }.padding(16.dp).size(24.dp)
            )
            Text("Settings", color = c.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Center))
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            // Search: filters every row by name.
            Row(
                Modifier.padding(horizontal = 12.dp, vertical = 6.dp).fillMaxWidth().height(56.dp)
                    .shadow(6.dp, RoundedCornerShape(28.dp), ambientColor = Color(0x14000000), spotColor = Color(0x14000000))
                    .clip(RoundedCornerShape(28.dp)).background(settingsCard())
                    .border(1.dp, c.line, RoundedCornerShape(28.dp)).padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Outlined.Search, null, tint = c.muted, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(14.dp))
                BasicTextField(
                    query, { query = it }, singleLine = true,
                    textStyle = TextStyle(color = c.ink, fontSize = 17.sp),
                    cursorBrush = SolidColor(c.ink),
                    modifier = Modifier.weight(1f),
                    decorationBox = { field ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (query.isEmpty()) Text("Search settings", color = c.muted, fontSize = 17.sp)
                            field()
                        }
                    }
                )
            }

            val q = query.trim()
            if (q.isEmpty()) {
                SettingsSection("Privacy") {
                    PrivacyToggle("Private account", privacy.privateAccount) { persist(privacy.copy(privateAccount = it)) }
                    RowDivider()
                    PrivacyChoice("Who can message", privacy.whoCanMessage, audienceOptions) {
                        persist(privacy.copy(whoCanMessage = it))
                    }
                    RowDivider()
                    PrivacyChoice("Who can comment", privacy.whoCanComment, audienceOptions) {
                        persist(privacy.copy(whoCanComment = it))
                    }
                    RowDivider()
                    PrivacyToggle("Hide liked videos", privacy.hideLiked) { persist(privacy.copy(hideLiked = it)) }
                    RowDivider()
                    PrivacyToggle("Nearby location sharing", privacy.nearbyOptIn) { persist(privacy.copy(nearbyOptIn = it)) }
                }
            }
            if (q.isNotEmpty()) {
                val hits = sections.flatMap { sec -> sec.rows.filter { it.title.contains(q, true) || sec.title.contains(q, true) } }
                if (hits.isEmpty()) {
                    Text("Nothing matches \u201c$q\u201d", color = c.muted, fontSize = 16.sp, modifier = Modifier.padding(28.dp))
                } else SettingsSection("Results") { SettingsRows(hits, state, prefs) }
            } else {
                sections.forEach { sec -> SettingsSection(sec.title) { SettingsRows(sec.rows, state, prefs) } }

                // Danger zone: set apart and red. Sign out and deleting the account are not ordinary rows.
                Text(
                    "DANGER ZONE", color = Color(0xFFFF453A), fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 1.6.sp,
                    modifier = Modifier.padding(start = 28.dp, top = 40.dp, bottom = 10.dp)
                )
                Column(
                    Modifier.padding(horizontal = 12.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp))
                        .background(settingsCard()).border(1.dp, c.line, RoundedCornerShape(24.dp))
                ) {
                    if (email == null) {
                        RowShell(Icons.AutoMirrored.Outlined.Logout, "Sign in or create account", "", Color.Unspecified, false) { state.settingsOpen = false; state.authOpen = true }
                    } else {
                        RowShell(Icons.AutoMirrored.Outlined.Logout, "Sign out", "", DangerRed, true) { Auth.signOut(context); (context as ComponentActivity).recreate() }
                        RowDivider()
                    }
                    RowShell(Icons.Outlined.DeleteForever, "Delete or deactivate account", "", DangerRed, true) { soon("Deleting your account") }
                }
                val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty() }
                Text("Orbit $version", color = c.muted, fontSize = 13.sp, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 24.dp, bottom = 32.dp))
            }
        }
    }
}

private val DangerRed = Color(0xFFFF453A)

@Composable
private fun SettingsRows(rows: List<SRow>, state: OrbitState, prefs: android.content.SharedPreferences) {
    val context = LocalContext.current
    rows.forEachIndexed { i, r ->
        when (r.kind) {
            Kind.Nav -> RowShell(r.icon, r.title, r.value, Color.Unspecified, false, onClick = r.onClick)
            Kind.Toggle -> {
                var on by remember { mutableStateOf(prefs.getBoolean("setting_${r.key}", r.default)) }
                RowShell(r.icon, r.title, "", Color.Unspecified, false, toggle = {
                    OrbitToggle(on)
                }, onToggle = { on = !on; prefs.edit().putBoolean("setting_${r.key}", on).apply(); r.onClick() }, checked = on)
            }
            Kind.Theme -> ThemeRow(r, state, context)
        }
        if (i < rows.lastIndex) RowDivider()
    }
}

@Composable
private fun ThemeRow(r: SRow, state: OrbitState, context: Context) {
    val c = OrbitTheme.colors
    RowShell(r.icon, r.title, "", Color.Unspecified, false, chevron = false) {}
    Row(Modifier.fillMaxWidth().padding(start = 76.dp, end = 16.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ThemeMode.entries.forEach { mode ->
            val on = state.themeMode == mode
            Box(
                Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (on) c.ink else Color.Transparent)
                    .border(1.dp, if (on) c.ink else c.line, RoundedCornerShape(12.dp))
                    .noRippleClickable { state.themeMode = mode; ThemeMode.save(context, mode) },
                contentAlignment = Alignment.Center
            ) { Text(mode.label, color = if (on) c.bg else c.ink, fontWeight = FontWeight.SemiBold, fontSize = 14.sp) }
        }
    }
}

/** One row: icon in a soft disc, title, optional value, then a chevron or a switch. */
@Composable
private fun RowShell(
    icon: ImageVector, title: String, value: String, tint: Color, danger: Boolean,
    chevron: Boolean = true,
    toggle: (@Composable () -> Unit)? = null, onToggle: (() -> Unit)? = null, checked: Boolean = false,
    onClick: () -> Unit = {}
) {
    val c = OrbitTheme.colors
    val ink = if (tint == Color.Unspecified) c.ink else tint
    val base = Modifier.fillMaxWidth()
    val clickMod = if (toggle != null && onToggle != null)
        base.noRippleToggleable(value = checked, role = Role.Switch, onValueChange = { onToggle() })
    else base.noRippleClickable(onClick = onClick)
    Row(clickMod.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(if (danger) DangerRed.copy(alpha = .12f) else c.bg)
                .border(1.dp, if (danger) DangerRed.copy(alpha = .28f) else c.line, CircleShape),
            contentAlignment = Alignment.Center
        ) { Icon(icon, null, tint = ink, modifier = Modifier.size(22.dp)) }
        Spacer(Modifier.width(16.dp))
        Text(title, color = ink, fontSize = 17.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (toggle != null) toggle()
        else {
            if (value.isNotEmpty()) { Text(value, color = c.muted, fontSize = 17.sp); Spacer(Modifier.width(6.dp)) }
            if (chevron) Icon(Icons.Outlined.ChevronRight, null, tint = if (danger) DangerRed.copy(alpha = .7f) else c.muted, modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
private fun RowDivider() {
    Box(Modifier.fillMaxWidth().padding(start = 76.dp, end = 16.dp).height(1.dp).background(OrbitTheme.colors.line))
}

/** One switch style everywhere: green with the knob on the right is ON; grey with the knob on the left is OFF. */
@Composable
private fun OrbitToggle(on: Boolean) {
    val travel by animateDpAsState(if (on) 20.dp else 0.dp, label = "toggleKnob")
    val off = OrbitTheme.colors.line
    Box(
        Modifier.width(50.dp).height(30.dp).clip(RoundedCornerShape(15.dp)).background(if (on) OnGreen else off).padding(2.dp)
    ) {
        Box(Modifier.offset(x = travel).size(26.dp).shadow(2.dp, CircleShape).clip(CircleShape).background(Color.White))
    }
}

@Composable
private fun PrivacyToggle(title: String, on: Boolean, onChange: (Boolean) -> Unit) {
    RowShell(Icons.Filled.Lock, title, "", Color.Unspecified, false, toggle = { OrbitToggle(on) }, onToggle = { onChange(!on) }, checked = on)
}

@Composable
private fun PrivacyChoice(title: String, value: String, options: List<Pair<String, String>>, onPick: (String) -> Unit) {
    val c = OrbitTheme.colors
    val selectedValue = SupabaseApi.normalizeAudience(value)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(title, color = c.ink, fontSize = 17.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (option, label) ->
                val selected = option == selectedValue
                Text(
                    label,
                    color = if (selected) c.onAccent else c.ink,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp))
                        .background(if (selected) c.accent else c.bg)
                        .border(1.dp, if (selected) c.accent else c.line, RoundedCornerShape(12.dp))
                        .noRippleClickable { onPick(option) }
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                )
            }
        }
    }
}

@Composable
private fun SettingsSection(title: String, content: @Composable () -> Unit) {
    val c = OrbitTheme.colors
    Text(
        title.uppercase(), color = c.muted, fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 1.6.sp,
        modifier = Modifier.padding(start = 28.dp, top = 28.dp, bottom = 10.dp)
    )
    Column(
        Modifier.padding(horizontal = 12.dp).fillMaxWidth()
            .shadow(6.dp, RoundedCornerShape(24.dp), ambientColor = Color(0x10000000), spotColor = Color(0x10000000))
            .clip(RoundedCornerShape(24.dp)).background(settingsCard())
            .border(1.dp, OrbitTheme.colors.line, RoundedCornerShape(24.dp))
    ) { content() }
}

/** Settings groups sit on the same pure white or pure black as the page, separated by a hairline. */
@Composable
private fun settingsCard(): Color = OrbitTheme.colors.bg
