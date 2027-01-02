package com.devbangs.orbit

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * What is on each page of Settings. A page holds everything about one subject, so nobody opens one to find a single
 * switch in it. Every line says something that is true of the app today. If a feature changes, its line changes too.
 */

// ── The parts a page is made of ──

/** A heading with what belongs to it. */
@Composable
internal fun SettingsPart(title: String, note: String? = null, content: @Composable () -> Unit) {
    val c = OrbitTheme.colors
    Text(title, color = c.ink, style = OrbitText.section, modifier = Modifier.semantics { heading() }.padding(start = OrbitSpace.gutter, end = OrbitSpace.gutter, top = OrbitSpace.lg, bottom = OrbitSpace.xs))
    SettingsGroupCard(content)
    if (note != null) Text(note, color = c.muted, style = OrbitText.label.copy(fontWeight = OrbitText.body.fontWeight, lineHeight = OrbitText.body.lineHeight), modifier = Modifier.padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.xs))
}

/** Words on the left, what it is or does on the right, and one line under it that says what follows. */
@Composable
internal fun PageRow(title: String, hint: String?, modifier: Modifier = Modifier, icon: ImageVector? = null, danger: Boolean = false, end: @Composable () -> Unit = {}) {
    val c = OrbitTheme.colors
    Row(modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = OrbitSpace.md, vertical = OrbitSpace.sm), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Icon(icon, null, tint = if (danger) c.clay else c.muted, modifier = Modifier.size(OrbitIcon.button))
            Spacer(Modifier.width(OrbitSpace.sm))
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = if (danger) c.clay else c.ink, style = OrbitText.name)
            if (hint != null) Text(hint, color = c.muted, style = OrbitText.label.copy(fontWeight = OrbitText.body.fontWeight, lineHeight = OrbitText.body.lineHeight), modifier = Modifier.padding(top = 2.dp))
        }
        Spacer(Modifier.width(OrbitSpace.sm))
        end()
    }
}

@Composable
internal fun SwitchRow(title: String, hint: String?, on: Boolean, onChange: (Boolean) -> Unit) =
    PageRow(title, hint, Modifier.noRippleClickable(role = Role.Switch) { onChange(!on) }.semantics { stateDescription = if (on) "On" else "Off" }) { OrbitSwitch(on) }

/** Goes somewhere: another page, the phone's own settings, or with [web] a page on the web. */
@Composable
internal fun GoRow(title: String, hint: String?, icon: ImageVector? = null, value: String = "", web: Boolean = false, danger: Boolean = false, onClick: () -> Unit) {
    val c = OrbitTheme.colors
    PageRow(title, hint, Modifier.noRippleClickable(role = Role.Button, onClick = onClick), icon, danger) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (value.isNotEmpty()) Text(value, color = c.muted, style = OrbitText.body, modifier = Modifier.padding(end = OrbitSpace.xxs))
            Icon(if (web) Ph.ArrowSquareOutBold else Ph.CaretRightBold, if (web) "Opens the web page" else null, tint = c.muted, modifier = Modifier.size(OrbitIcon.small))
        }
    }
}

/** What happens, step by step, or what something means. */
@Composable
internal fun FactRow(icon: ImageVector, title: String, words: String) = PageRow(title, words, icon = icon)

/** Only tells. Nothing happens on a tap. */
@Composable
private fun TellRow(title: String, value: String, hint: String? = null) = PageRow(title, hint) { Text(value, color = OrbitTheme.colors.muted, style = OrbitText.body) }

/** One question with all its answers in view, so the choice is one tap and never a page of its own. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PickRow(title: String, hint: String, value: String, options: List<Pair<String, String>>, onPick: (String) -> Unit) {
    val c = OrbitTheme.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = OrbitSpace.md, vertical = OrbitSpace.sm)) {
        Text(title, color = c.ink, style = OrbitText.name)
        Text(hint, color = c.muted, style = OrbitText.label.copy(fontWeight = OrbitText.body.fontWeight, lineHeight = OrbitText.body.lineHeight), modifier = Modifier.padding(top = 2.dp, bottom = OrbitSpace.xs))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
            options.forEach { (id, label) -> OrbitChip(label, id == value) { if (id != value) onPick(id) } }
        }
    }
}

@Composable
internal fun Line() = Box(Modifier.fillMaxWidth().padding(start = OrbitSpace.md).height(1.dp).background(OrbitTheme.colors.line))

// ── Account ──

@Composable
internal fun AccountPage(email: String?, handle: String, signedInWith: String?, onPassword: () -> Unit, onBirthday: () -> Unit, onStanding: () -> Unit, onDelete: () -> Unit, onSignIn: () -> Unit) {
    val context = LocalContext.current
    if (email == null) {
        EmptyState("You're not logged in", "Log in to post, follow, comment and send messages. You can watch public videos without an account.", action = "Log in", onAction = onSignIn, icon = Ph.UserBold)
        SettingsPart("Had an account?") { GoRow("How deleting an account works", "Also for when you can't open the app any more", web = true) { OrbitWeb.open(context, OrbitWeb.DELETION) } }
        return
    }
    SettingsPart("How you log in", "Your email address is only for logging in and for hearing from us. Nobody on Orbit can see it.") {
        TellRow("Email", email); Line()
        TellRow("Username", "@$handle", "Change it in Edit profile"); Line()
        if (signedInWith != null) { TellRow("Signed in with", signedInWith); Line() }
        GoRow("Password", if (signedInWith == "Google") "Add one, and you can also log in without Google" else "Change it here. You stay logged in on this phone.", onClick = onPassword)
    }
    SettingsPart("About you") {
        GoRow("Date of birth", "Decides what is right for your age. Nobody else can see it.", onClick = onBirthday); Line()
        GoRow("Account standing", "Anything a reviewer decided about your videos or comments, and how to ask again", onClick = onStanding)
    }
    SettingsPart("Leaving") {
        GoRow("How deleting works", "What goes, what stays, and how long it takes", web = true) { OrbitWeb.open(context, OrbitWeb.DELETION) }; Line()
        GoRow("Delete account", "Removes everything at once, and nobody can bring it back", danger = true, onClick = onDelete)
    }
}

// ── Privacy and safety ──

private val WHO = listOf("everyone" to "Everyone", "friends" to "Friends", "none" to "No one")

@Composable
internal fun PrivacyPage(p: PrivacySettings, limited: Boolean, blocked: Int, onPrivacy: ((PrivacySettings) -> PrivacySettings) -> Unit, onBlocked: () -> Unit, onPermissions: () -> Unit) {
    SettingsPart("Who sees you") {
        SwitchRow("Private account", if (p.privateAccount) "People ask before they can follow you, and only followers see your videos." else "Anyone can follow you and see your public videos.", p.privateAccount) { on -> onPrivacy { it.copy(privateAccount = on) } }; Line()
        PickRow("Videos you liked", "Who can see them on your profile.", if (p.hideLiked) "only_you" else "everyone", listOf("everyone" to "Everyone", "only_you" to "Only you")) { who -> onPrivacy { it.copy(hideLiked = who == "only_you") } }
    }
    Text(
        "Your name, photo and bio always show. People who already follow you keep access until you remove them.",
        color = OrbitTheme.colors.muted, style = OrbitText.label.copy(fontWeight = OrbitText.body.fontWeight, lineHeight = OrbitText.body.lineHeight), modifier = Modifier.padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.xs)
    )
    SettingsPart("Who can reach you", "Friends are people you follow who follow you back.") {
        PickRow("Comments", "Who can comment on your videos.", SupabaseApi.normalizeAudience(p.whoCanComment), WHO) { who -> onPrivacy { it.copy(whoCanComment = who) } }; Line()
        PickRow(
            "Messages", if (limited) "Until you are $GROWN_UP, only friends can message you." else "Who can start a conversation with you.",
            SupabaseApi.normalizeAudience(p.whoCanMessage), if (limited) WHO.filter { it.first != "everyone" } else WHO
        ) { who -> onPrivacy { it.copy(whoCanMessage = who) } }
    }
    SettingsPart("Where you are") {
        if (limited) PageRow("Nearby", "For people $GROWN_UP and over. It is off, and your videos never show a place.")
        else SwitchRow("Nearby", "Shows videos from around you, and yours to people around you. Orbit uses an area of about 5 km, never your exact place, and doesn't show it on your videos.", p.nearbyOptIn) { on -> onPrivacy { it.copy(nearbyOptIn = on) } }
    }
    SettingsPart("Keeping people out") {
        GoRow("Blocked and muted", if (blocked == 0) "Nobody right now" else "See who, and let them back", value = if (blocked == 0) "" else "$blocked", onClick = onBlocked); Line()
        GoRow("Permissions", "What your phone lets Orbit use, and why", onClick = onPermissions)
    }
}

// ── Permissions ──

@Composable
internal fun PermissionsPage() {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    // They can change while Orbit is in the background, and usually do: that is where the switch is.
    LifecycleResumeEffect(Unit) { tick++; onPauseOrDispose { } }
    fun phone() = context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
    @Composable fun one(icon: ImageVector, title: String, why: String, permission: String) {
        val on = remember(tick) { ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED }
        GoRow(title, why, icon, if (on) "Allowed" else "Off") { phone() }
    }
    SettingsPart("What Orbit may use", "Tap one to change it in your phone's settings. Orbit asks the first time you need one, never before.") {
        one(Ph.VideoCameraBold, "Camera", "To record videos and to show yourself in a live", Manifest.permission.CAMERA); Line()
        one(Ph.MicrophoneBold, "Microphone", "For the sound of your videos and lives", Manifest.permission.RECORD_AUDIO); Line()
        one(Ph.MusicNotesBold, "Music", "To list your songs when you add a sound. The list stays on this phone.", Songs.permission); Line()
        one(Ph.MapPinBold, "Location", "Only for Nearby, and only roughly", Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) { Line(); one(Ph.BellBold, "Notifications", "For the alerts you turn on", Manifest.permission.POST_NOTIFICATIONS) }
    }
    SettingsPart("What Orbit never asks for") {
        // Before Android 13 the phone has one question for songs and pictures together.
        PageRow("Your whole gallery", if (Build.VERSION.SDK_INT >= 33) "You pick each video or picture yourself, and Orbit gets only that one." else "You pick each video or picture yourself. Your phone counts pictures as part of Music, but Orbit never looks at them.", icon = Ph.ImageBold); Line()
        PageRow("Contacts, calls and text messages", "Orbit has no way to read them.", icon = Ph.LockBold)
    }
}

// ── Notifications ──

@Composable
internal fun InboxCountPart() {
    val context = LocalContext.current
    SettingsPart("Inside Orbit") {
        SwitchRow("Unread counts", "The number on Inbox. Without it everything still waits for you inside.", Comfort.UnreadCounts.on) { Comfort.UnreadCounts.set(context, it) }
    }
}

// ── Watching ──

@Composable
internal fun WatchingPage(onDiscover: () -> Unit) {
    val context = LocalContext.current
    SettingsPart("When a video opens") {
        SwitchRow("Autoplay", if (Comfort.Autoplay.on) "Videos start by themselves." else "A video waits until you tap it.", Comfort.Autoplay.on) { Comfort.Autoplay.set(context, it) }; Line()
        SwitchRow("Start muted", if (Comfort.StartMuted.on) "Silent until you turn the sound on." else "With sound, at your phone's volume.", Comfort.StartMuted.on) { Comfort.StartMuted.set(context, it) }; Line()
        SwitchRow("Captions", "Shown on videos whose maker wrote them.", Comfort.Captions.on) { Comfort.Captions.set(context, it) }
    }
    SettingsPart("On mobile data") {
        SwitchRow("Data Saver", "Loads only the video you're watching and never the next one, so swiping can take a moment longer. On Wi-Fi nothing changes.", Comfort.DataSaver.on) { Comfort.DataSaver.set(context, it) }
    }
    SettingsPart("What you see") { GoRow("Tune Discover", "See what Gravity learned from what you watch, make it forget, turn it off, or choose subjects yourself", Ph.CompassBold, onClick = onDiscover) }
    SettingsPart("Videos you save", "Copies of other people's videos always carry the mark and their name, so they get the credit.") {
        SwitchRow("Orbit mark on my videos", if (Comfort.MarkMyCopies.on) "Copies of your own videos carry the mark and your name." else "Copies of your own videos are clean.", Comfort.MarkMyCopies.on) { Comfort.MarkMyCopies.set(context, it) }
    }
}

// ── Look and feel ──

@Composable
internal fun LookPage(mode: ThemeMode, onMode: (ThemeMode) -> Unit) {
    val context = LocalContext.current
    val c = OrbitTheme.colors
    SettingsPart("Colours", "Videos, the camera and lives are always dark, so the picture is what you look at.") {
        Row(Modifier.fillMaxWidth().padding(OrbitSpace.md), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)) {
            ThemeMode.entries.forEach { m ->
                Column(Modifier.weight(1f).semantics { selected = m == mode }.noRippleClickable(role = Role.RadioButton) { onMode(m) }, horizontalAlignment = Alignment.CenterHorizontally) {
                    val shape = RoundedCornerShape(OrbitRadius.input)
                    Row(Modifier.fillMaxWidth().height(120.dp).clip(shape).border(if (m == mode) 2.dp else 1.dp, if (m == mode) c.signalText else c.line, shape)) {
                        if (m != ThemeMode.Dark) SmallPage(OrbitLightColors, Modifier.weight(1f))
                        if (m != ThemeMode.Light) SmallPage(OrbitDarkColors, Modifier.weight(1f))
                    }
                    Text(if (m == ThemeMode.System) "Like my phone" else m.label, color = if (m == mode) c.ink else c.muted, style = OrbitText.label, modifier = Modifier.padding(top = OrbitSpace.xs))
                }
            }
        }
    }
    SettingsPart("Movement") {
        SwitchRow("Reduce motion", "Stops things that pulse or loop. The ring that shows Orbit is loading still turns.", Comfort.ReduceMotion.on) { Comfort.ReduceMotion.set(context, it) }
    }
    SettingsPart("Text") {
        GoRow("Text size", "Orbit follows your phone. Change it there and every app changes with it.", Ph.TextAaBold) { context.startActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS)) }
    }
}

/** Orbit in small, in the colours it would have. */
@Composable
private fun SmallPage(c: OrbitColors, modifier: Modifier) = Column(modifier.fillMaxHeight().background(c.bg).padding(OrbitSpace.sm), verticalArrangement = Arrangement.spacedBy(OrbitSpace.xs)) {
    Box(Modifier.size(OrbitIcon.bar).clip(CircleShape).background(c.ink))
    Box(Modifier.fillMaxWidth(0.9f).height(OrbitSpace.xs).clip(CircleShape).background(c.ink))
    Box(Modifier.fillMaxWidth(0.6f).height(OrbitSpace.xs).clip(CircleShape).background(c.muted))
    Spacer(Modifier.weight(1f))
    Box(Modifier.fillMaxWidth().height(OrbitSpace.md).clip(CircleShape).background(OrbitSignal))
}

// ── Storage ──

/** What Orbit has on this phone, in bytes. [mine] is what only exists here, and is never cleared. */
internal data class KeptHere(val videos: Long, val pictures: Long, val other: Long, val mine: Long, val free: Long) {
    val clearable: Long get() = videos + pictures + other
}

internal object OrbitStorage {
    private fun size(f: File): Long = if (!f.exists()) 0L else f.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    private fun pictures(c: Context) = listOf(File(c.cacheDir, "thumbs"), File(c.noBackupFilesDir, "kept/pictures"))

    suspend fun look(c: Context): KeptHere = withContext(Dispatchers.IO) {
        val videos = size(File(c.cacheDir, "feed_video")); val thumbs = size(File(c.cacheDir, "thumbs"))
        KeptHere(videos, pictures(c).sumOf(::size), (size(c.cacheDir) - videos - thumbs).coerceAtLeast(0), size(File(c.filesDir, "drafts")) + size(File(c.filesDir, "sounds")), c.filesDir.usableSpace)
    }

    /** Videos go through the player's own store. Taking its files away under it would break the one that is playing. */
    suspend fun clear(c: Context) = withContext(Dispatchers.IO) {
        FeedCache.clear(c)
        pictures(c).forEach { it.deleteRecursively() }
        c.cacheDir.listFiles()?.filter { it.name != "feed_video" }?.forEach { it.deleteRecursively() }
    }
}

@Composable
internal fun StoragePage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var kept by remember { mutableStateOf<KeptHere?>(null) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { kept = OrbitStorage.look(context) }
    StorageParts(kept, busy) {
        busy = true
        scope.launch {
            val before = OrbitStorage.look(context).clearable
            OrbitStorage.clear(context)
            val now = OrbitStorage.look(context)
            kept = now; busy = false
            Notice.show("${formatCacheSize((before - now.clearable).coerceAtLeast(0))} freed")
        }
    }
}

@Composable
internal fun StorageParts(kept: KeptHere?, busy: Boolean, onClear: () -> Unit) {
    if (kept == null) { SkeletonList("Looking at what is kept", rows = 3); return }
    SettingsPart("Kept to open faster", "Videos you watched play again without a connection for as long as they are here. Orbit clears the oldest by itself when it needs the room.") {
        TellRow("Videos", formatCacheSize(kept.videos)); Line()
        TellRow("Pictures", formatCacheSize(kept.pictures)); Line()
        TellRow("Other files", formatCacheSize(kept.other), "Copies Orbit made while posting or saving")
    }
    Box(Modifier.padding(horizontal = OrbitSpace.gutter, vertical = OrbitSpace.xs)) {
        OrbitButton(if (busy) "Clearing" else "Clear ${formatCacheSize(kept.clearable)}", Modifier.fillMaxWidth(), ButtonRole.Quiet, ButtonSize.Large, enabled = !busy && kept.clearable > 0, onClick = onClear)
    }
    SettingsPart("Only on this phone", "Clearing never touches these. They go if you delete the app, so post or save what matters to you.") {
        TellRow("Drafts and sounds you added", formatCacheSize(kept.mine), "Open Create, then Drafts, to look through them")
    }
    SettingsPart("This phone") { TellRow("Free space", formatCacheSize(kept.free)) }
}

// ── Help ──

/** [go] is a page of Settings that the answer talks about, or an address in [OrbitWeb], and what its button says. */
internal data class Help(val ask: String, val answer: String, val go: Pair<String, String>? = null)

internal object HelpCentre {
    val parts: List<Pair<String, List<Help>>> = listOf(
        "Posting" to listOf(
            Help("Why can't I post this video?", "Orbit is for videos you made yourself. Before posting, your phone looks for another app's mark and for signs of stock photos and videos, and checks that the picture is sharp and at least 480p. Use the original from your gallery instead of a copy you saved from another app."),
            Help("How long can a video be?", "The camera records up to 15 seconds, 60 seconds or 3 minutes. Choose above the record button."),
            Help("Where are my drafts?", "Open Create and tap Drafts. They are only on this phone, so they don't follow you to another one, and they are gone if you delete the app.", "storage" to "See storage"),
            Help("Can I hide a video without losing it?", "Yes. Open your video, tap the three dots and choose Remove from public. Only you can see it then. Make public again brings it back. Delete video removes it for good.")
        ),
        "Discover and friends" to listOf(
            Help("Why am I seeing this video?", "Tap the three dots on the video and choose Why this video. There you can also ask for more or less of a subject. Not interested hides that one video for good.", "watching" to "Tune Discover"),
            Help("What is Gravity?", "It learns from how long you watch, and from what you like, save, share and comment on, so Discover shows more of what holds you. Nobody else can see it. In Tune Discover you can see what it learned, make it forget, or turn it off.", "watching" to "Tune Discover"),
            Help("What is a friend on Orbit?", "Someone you follow who follows you back. Some choices, like who can message you, use that.", "privacy" to "Who can reach you"),
            Help("Who can see my videos?", "You choose for each video when you post it. With a private account, only people you accepted as followers see any of them.", "privacy" to "Private account")
        ),
        "Live" to listOf(
            Help("Who can go live?", "People aged $GROWN_UP and over. Everyone else can watch, comment and ask questions."),
            Help("How do questions in a live work?", "Tap Ask in the live. The most wanted questions are answered first, votes are free, and you can see your place in line."),
            Help("Can I choose who watches my live?", "Yes. Before you go live, choose Public, Followers, Friends or Adults only. You can also add moderators and words to block.")
        ),
        "Staying safe" to listOf(
            Help("How do I report something?", "Choose Report on the video, comment, message, live or person. We never tell them who it was. A person looks at every report, and danger to children or to life goes first.", OrbitWeb.GUIDELINES to "Community guidelines"),
            Help("Someone under 18 is at risk", "Report it and choose Someone under 18 is at risk. A person looks at those before anything else. Don't save it or pass it on, not even to warn others. If a child is in danger right now, call your local emergency number first.", OrbitWeb.CHILD_SAFETY to "Child safety"),
            Help("What happens when I block someone?", "You can't see, follow, message or comment on each other any more, and they aren't told. Muting only hides them from you, on this phone.", "blocked" to "Blocked and muted"),
            Help("My video was removed. What now?", "Account standing shows which rule it was and why. If you think we got it wrong, ask there for another look. We aim to answer within 48 hours.", "standing" to "Account standing")
        ),
        "Your account" to listOf(
            Help("I forgot my password", "Log out, choose Log in, and tap Forgot password. We send a link to your email address."),
            Help("I don't get alerts", "Turn on alerts for this phone, and check that your phone lets Orbit send them.", "notifications" to "Notifications"),
            Help("Orbit uses too much data", "Turn on Data Saver. On mobile data Orbit then loads only the video you are watching.", "watching" to "Data Saver"),
            Help("How do I delete my account?", "Open Account, then Delete account, and type your username. Everything goes at once and can't be brought back.", "account" to "Account")
        )
    )

    fun find(words: String): List<Pair<String, List<Help>>> {
        val q = words.trim(); if (q.isEmpty()) return parts
        return parts.map { (part, list) -> part to list.filter { it.ask.contains(q, true) || it.answer.contains(q, true) } }.filter { it.second.isNotEmpty() }
    }
}

@Composable
internal fun HelpPage(onGo: (String) -> Unit) {
    val context = LocalContext.current
    val c = OrbitTheme.colors
    var open by remember { mutableStateOf<String?>(null) }
    HelpCentre.parts.forEach { (part, list) ->
        SettingsPart(part) {
            list.forEachIndexed { i, h ->
                val here = open == h.ask
                Column(Modifier.noRippleClickable(role = Role.Button) { open = if (here) null else h.ask }.semantics { stateDescription = if (here) "Open" else "Closed" }) {
                    PageRow(h.ask, null) { Icon(Ph.CaretDownBold, null, tint = c.muted, modifier = Modifier.size(OrbitIcon.small).rotate(if (here) 180f else 0f)) }
                    AnimatedVisibility(here) {
                        Column(Modifier.padding(start = OrbitSpace.md, end = OrbitSpace.md, bottom = OrbitSpace.md)) {
                            Text(h.answer, color = c.muted, style = OrbitText.body)
                            h.go?.let { (page, label) -> OrbitButton(label, Modifier.padding(top = OrbitSpace.sm), ButtonRole.Quiet, ButtonSize.Small, if (page.startsWith("https://")) Ph.ArrowSquareOutBold else null) { if (page.startsWith("https://")) OrbitWeb.open(context, page) else onGo(page) } }
                        }
                    }
                }
                if (i < list.lastIndex) Line()
            }
        }
    }
    SettingsPart("Still stuck?", "Your letter starts with your Orbit version and phone model, because that helps us find the problem. You can take them out.") {
        GoRow("Write to us", OrbitWeb.WRITE_TO, Ph.EnvelopeSimpleBold) { OrbitWeb.write(context, "Help with Orbit") }
    }
}
