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
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
 * Settings. Theme, sign in/out and "Edit profile" are real. Everything else is a placeholder row:
 * switches remember their position on this phone but change nothing yet, other rows say they're coming soon.
 */
@Composable
internal fun SettingsScreen(state: OrbitState) {
    val context = LocalContext.current
    val c = OrbitTheme.colors
    val prefs = remember { context.getSharedPreferences("orbit", Context.MODE_PRIVATE) }
    val email = Auth.email(context)
    val handle = remember { deviceHandle(context) }
    val name = remember { prefs.getString("profile_name", "").orEmpty().ifBlank { handle } }
    fun soon(what: String) = Toast.makeText(context, "$what is coming soon", Toast.LENGTH_SHORT).show()

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Settings", color = c.ink, fontSize = 32.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.weight(1f))
            Text("Done", color = c.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable { state.settingsOpen = false }.padding(8.dp))
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            // Who you are. Tapping it opens your profile.
            Row(
                Modifier.fillMaxWidth().background(c.panel).clickable { state.settingsOpen = false; state.tab = 3 }.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(64.dp).clip(CircleShape).background(c.tile), contentAlignment = Alignment.Center) {
                    Text(handle.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?", color = c.ink, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    AvatarPhoto(handle, Modifier.fillMaxSize().clip(CircleShape))
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(name, color = c.ink, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("@$handle", color = c.muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(
                        Modifier.padding(top = 8.dp).clip(RoundedCornerShape(14.dp)).border(1.dp, c.line, RoundedCornerShape(14.dp))
                            .clickable { soon("Originality proof") }.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.VerifiedUser, null, tint = c.ink, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Originality proof", color = c.ink, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                }
                Icon(Icons.Outlined.ChevronRight, null, tint = c.muted)
            }

            SettingsSection("Appearance") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Brightness6, null, tint = c.ink, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Theme", color = c.ink, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                        Text("Feed stays black so video looks its best.", color = c.muted, fontSize = 13.sp)
                    }
                }
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        val on = state.themeMode == mode
                        Box(
                            Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(12.dp))
                                .background(if (on) c.accent else Color.Transparent)
                                .border(1.dp, if (on) c.accent else c.line, RoundedCornerShape(12.dp))
                                .clickable { state.themeMode = mode; ThemeMode.save(context, mode) },
                            contentAlignment = Alignment.Center
                        ) { Text(mode.label, color = if (on) c.onAccent else c.ink, fontWeight = FontWeight.SemiBold, fontSize = 14.sp) }
                    }
                }
                SettingsDivider()
                SettingsRow(Icons.Outlined.PlayCircleOutline, "Playback", "Autoplay and captions") { soon("Playback") }
                SettingsDivider()
                SettingsRow(Icons.Outlined.HighQuality, "Video quality", "Auto, adapts to your connection") { soon("Video quality") }
                SettingsDivider()
                SettingsRow(Icons.Outlined.Language, "Language", "App language") { soon("Language") }
                SettingsDivider()
                SettingsRow(Icons.Outlined.Accessibility, "Accessibility", "Text size, motion, captions") { soon("Accessibility") }
            }

            SettingsSection("Account") {
                SettingsRow(Icons.Outlined.Person, "Edit profile", "Name, photo and bio") { state.settingsOpen = false; state.tab = 3 }
                SettingsDivider()
                SettingsRow(Icons.Outlined.Info, "Account information", email ?: "Username, email, phone") { soon("Account information") }
                SettingsDivider()
                SettingsRow(Icons.Outlined.Link, "Linked accounts", "Google, Apple") { soon("Linked accounts") }
                SettingsDivider()
                SettingsRow(Icons.Outlined.Key, "Password & security", "Change password, two-factor") { soon("Password and security") }
                SettingsDivider()
                SettingsRow(Icons.Outlined.VideoLibrary, "Manage posts", "Edit, hide or delete your videos") { soon("Manage posts") }
                SettingsDivider()
                SettingsRow(Icons.Outlined.Analytics, "Analytics", "Views, followers and reach") { soon("Analytics") }
            }

            SettingsSection("Privacy") {
                SettingsSwitch(prefs, "private", false, Icons.Outlined.Lock, "Private account", "Only approved followers can see your videos") { soon("Private accounts") }
                SettingsDivider()
                SettingsRow(Icons.Outlined.StarBorder, "Close Friends", "Share with a smaller circle") { soon("Close Friends") }
                SettingsDivider()
                SettingsRow(Icons.Outlined.Block, "Blocked accounts", "People you've blocked") { soon("Blocked accounts") }
                SettingsDivider()
                SettingsRow(Icons.Outlined.Download, "Downloads", "Who can save your videos") { soon("Download controls") }
                SettingsDivider()
                SettingsRow(Icons.Outlined.Group, "Following list", "Who can see who you follow") { soon("Following list privacy") }
                SettingsDivider()
                SettingsRow(Icons.Outlined.FavoriteBorder, "Liked videos", "Who can see what you like") { soon("Liked videos privacy") }
                SettingsDivider()
                SettingsRow(Icons.Outlined.Visibility, "Viewers", "Who viewed your profile") { soon("Viewers") }
            }

            SettingsSection("Interactions") {
                SettingsRow(Icons.Outlined.ChatBubbleOutline, "Comments", "Who can comment on your videos") { soon("Comment controls") }
                SettingsDivider()
                SettingsRow(Icons.Outlined.AlternateEmail, "Mentions", "Who can mention you") { soon("Mentions") }
                SettingsDivider()
                SettingsRow(Icons.Outlined.MailOutline, "Direct messages", "Who can message you") { soon("Direct message controls") }
                SettingsDivider()
                SettingsRow(Icons.Outlined.Repeat, "Reuse of content", "Duets and remixes of your videos") { soon("Reuse of content") }
            }

            SettingsSection("Notifications") {
                SettingsSwitch(prefs, "push", true, Icons.Outlined.Notifications, "Push notifications", "Likes, follows and mentions") { soon("Push notifications") }
                SettingsDivider()
                SettingsRow(Icons.Outlined.ChatBubbleOutline, "Comment notifications", "From people you follow") { soon("Comment notifications") }
                SettingsDivider()
                SettingsRow(Icons.Outlined.PersonAdd, "New followers", "When someone follows you") { soon("Follower notifications") }
                SettingsDivider()
                SettingsRow(Icons.Outlined.History, "Activity centre", "Your recent activity") { soon("Activity centre") }
            }

            SettingsSection("Originality & content") {
                SettingsRow(Icons.Outlined.VerifiedUser, "Originality protection", "Watermark and repost detection on your videos") { soon("Originality protection") }
                SettingsDivider()
                SettingsRow(Icons.Outlined.AutoAwesome, "Content preferences", "Not interested, sensitive content") { soon("Content preferences") }
                SettingsDivider()
                SettingsRow(Icons.Outlined.Group, "Audience control", "Who your videos are shown to") { soon("Audience control") }
                SettingsDivider()
                SettingsSwitch(prefs, "mark_downloads", true, Icons.Outlined.Download, "Watermark on downloads", "Your Orbit mark on saved videos") { soon("Download watermark") }
            }

            SettingsSection("Time & safety") {
                SettingsRow(Icons.Outlined.Timer, "Time and well-being", "Screen time and breaks") { soon("Time and well-being") }
                SettingsDivider()
                SettingsRow(Icons.Outlined.Group, "Family Pairing", "Link a parent and teen account") { soon("Family Pairing") }
                SettingsDivider()
                SettingsRow(Icons.Outlined.LocationOn, "Contacts and location", "Find friends, nearby") { soon("Contacts and location") }
            }

            SettingsSection("Data") {
                SettingsRow(Icons.Outlined.CloudDownload, "Offline videos", "Videos saved to watch without a connection") { soon("Offline videos") }
                SettingsDivider()
                SettingsRow(Icons.Outlined.Storage, "Storage & downloads", "Manage saved videos") { soon("Storage") }
                SettingsDivider()
                SettingsRow(Icons.Outlined.DeleteOutline, "Free up space", "Clear cache without losing your data") { soon("Free up space") }
                SettingsDivider()
                SettingsRow(Icons.Outlined.DataSaverOn, "Data Saver", "Use less mobile data") { soon("Data Saver") }
            }

            SettingsSection("Support & about") {
                SettingsRow(Icons.Outlined.SupportAgent, "Help Centre", "Answers and contact") { soon("Help Centre") }
                SettingsDivider()
                SettingsRow(Icons.Outlined.Flag, "Report a problem", "Tell us what's wrong") { soon("Report a problem") }
                SettingsDivider()
                SettingsRow(Icons.Outlined.PrivacyTip, "Privacy Centre", "How Orbit uses your data") { soon("Privacy Centre") }
                SettingsDivider()
                SettingsRow(Icons.Outlined.Description, "Terms and policies", "Terms of use, community guidelines") { soon("Terms and policies") }
            }

            SettingsSection("Login") {
                SettingsRow(Icons.Outlined.SwapHoriz, "Switch account", "Use another Orbit account") { soon("Switch account") }
                SettingsDivider()
                SettingsRow(Icons.Outlined.DeleteForever, "Delete or deactivate account", "Remove your account and videos") { soon("Deleting your account") }
            }

            Spacer(Modifier.height(24.dp))
            Row(
                Modifier.fillMaxWidth().height(54.dp).background(c.panel)
                    .clickable {
                        if (email == null) { state.settingsOpen = false; state.authOpen = true }
                        else { Auth.signOut(context); (context as ComponentActivity).recreate() }
                    },
                horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.AutoMirrored.Outlined.Logout, null, tint = if (email == null) c.ink else Color(0xFFFF453A), modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    if (email == null) "Sign in or create account" else "Sign out",
                    color = if (email == null) c.ink else Color(0xFFFF453A), fontSize = 16.sp, fontWeight = FontWeight.Bold
                )
            }
            val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty() }
            Text("Orbit $version", color = c.muted, fontSize = 13.sp, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 12.dp, bottom = 28.dp))
        }
    }
}

@Composable
private fun SettingsSection(title: String, content: @Composable () -> Unit) {
    val c = OrbitTheme.colors
    Text(
        title.uppercase(), color = c.muted, fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 1.2.sp,
        modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 8.dp)
    )
    Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
    Column(Modifier.fillMaxWidth().background(c.panel)) { content() }
    Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
}

@Composable
private fun SettingsDivider() {
    Box(Modifier.fillMaxWidth().padding(start = 56.dp).height(1.dp).background(OrbitTheme.colors.line))
}

@Composable
private fun SettingsRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    val c = OrbitTheme.colors
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = c.ink, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = c.ink, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = c.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Outlined.ChevronRight, null, tint = c.muted)
    }
}

/** A switch that remembers its position on this phone. It doesn't change anything yet. */
@Composable
private fun SettingsSwitch(
    prefs: android.content.SharedPreferences, key: String, default: Boolean,
    icon: ImageVector, title: String, subtitle: String, onFlip: () -> Unit
) {
    val c = OrbitTheme.colors
    var on by remember { mutableStateOf(prefs.getBoolean("setting_$key", default)) }
    Row(
        Modifier.fillMaxWidth().clickable { on = !on; prefs.edit().putBoolean("setting_$key", on).apply(); onFlip() }.padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = c.ink, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = c.ink, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = c.muted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = on, onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = c.bg, checkedTrackColor = c.ink, checkedBorderColor = c.ink,
                uncheckedThumbColor = c.muted, uncheckedTrackColor = c.tile, uncheckedBorderColor = c.line
            )
        )
    }
}
