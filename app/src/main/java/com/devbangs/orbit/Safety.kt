package com.devbangs.orbit

import android.content.Context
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * What this phone hides. Blocks are a copy of the account's list on the server, kept here so feeds can check
 * it instantly and offline. [SafetySync] keeps the two the same. Mutes only ever live on this phone.
 */
internal object SafetyStore {
    private fun prefs(c: Context) = c.getSharedPreferences("orbit", Context.MODE_PRIVATE)

    fun blocked(c: Context): Set<String> = prefs(c).getStringSet("blocked", emptySet()).orEmpty()
    fun muted(c: Context): Set<String> = prefs(c).getStringSet("muted", emptySet()).orEmpty()

    fun isBlocked(c: Context, handle: String) = handle.lowercase() in blocked(c)
    fun isMuted(c: Context, handle: String) = handle.lowercase() in muted(c)

    fun block(c: Context, handle: String) = put(c, "blocked", handle, true)
    fun unblock(c: Context, handle: String) = put(c, "blocked", handle, false)
    fun mute(c: Context, handle: String) = put(c, "muted", handle, true)
    fun unmute(c: Context, handle: String) = put(c, "muted", handle, false)
    fun replaceBlocked(c: Context, handles: Collection<String>) =
        prefs(c).edit().putStringSet("blocked", handles.mapTo(HashSet()) { it.lowercase() }).apply()

    fun hiddenFromFeed(c: Context, handle: String) = isBlocked(c, handle) || isMuted(c, handle)

    private fun put(c: Context, key: String, handle: String, on: Boolean) {
        val next = prefs(c).getStringSet(key, emptySet()).orEmpty().toMutableSet()
        if (on) next.add(handle.lowercase()) else next.remove(handle.lowercase())
        prefs(c).edit().putStringSet(key, next).apply()
    }
}

/**
 * Sends blocks to the account, so they hold on every phone and the server enforces them. A choice made with no
 * signal is queued and sent later; it already applies on this phone.
 */
internal object SafetySync {
    private const val QUEUE = "blocks_waiting"
    private const val UPLOADED = "blocks_uploaded"
    private fun prefs(c: Context) = c.getSharedPreferences("orbit", Context.MODE_PRIVATE)

    /** The newest choice for each person: "+name" to block, "-name" to unblock. */
    fun enqueue(queue: Set<String>, handle: String, on: Boolean): Set<String> {
        val h = handle.lowercase()
        return queue - "+$h" - "-$h" + if (on) "+$h" else "-$h"
    }

    fun setBlocked(c: Context, state: OrbitState, handle: String, on: Boolean) {
        if (on) SafetyStore.block(c, handle) else SafetyStore.unblock(c, handle)
        prefs(c).edit().putStringSet(QUEUE, enqueue(waiting(c), handle, on)).apply()
        if (on) {
            state.following.removeAll { it.equals(handle, true) }
            state.orbit.keys.filter { it.equals(handle, true) }.forEach { state.orbit.remove(it) }
            state.friends = state.friends.filter { !it.username.equals(handle, true) }
            state.friendsPosts = state.friendsPosts.filter { !it.handle.equals(handle, true) }
        }
        state.scope?.launch { flush(c) }
    }

    private fun waiting(c: Context): Set<String> = prefs(c).getStringSet(QUEUE, emptySet()).orEmpty().toSet()

    /** True when nothing is left to send. */
    suspend fun flush(c: Context): Boolean {
        if (Auth.email(c) == null) return false
        for (item in waiting(c)) {
            if (!TrustApi.setBlocked(c, item.drop(1), item.startsWith("+"))) return false
            // Read again: the person may have changed their mind while this was being sent.
            prefs(c).edit().putStringSet(QUEUE, waiting(c) - item).apply()
        }
        return waiting(c).isEmpty()
    }

    suspend fun refresh(c: Context) {
        // Blocks made before Orbit kept them on the account. They go up once.
        if (!prefs(c).getBoolean(UPLOADED, false)) {
            val all = SafetyStore.blocked(c).fold(waiting(c)) { q, h -> enqueue(q, h, true) }
            prefs(c).edit().putStringSet(QUEUE, all).putBoolean(UPLOADED, true).apply()
        }
        if (flush(c)) TrustApi.myBlocks(c)?.let { SafetyStore.replaceBlocked(c, it) }
    }
}

@Composable
internal fun SafetyConfirmDialog(
    action: SafetyAction,
    handle: String,
    alreadyOn: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val c = OrbitTheme.colors
    val title = when (action) {
        SafetyAction.Report -> "Report @$handle?"
        SafetyAction.Block -> if (alreadyOn) "Unblock @$handle?" else "Block @$handle?"
        SafetyAction.Mute -> if (alreadyOn) "Unmute @$handle?" else "Mute @$handle?"
    }
    val body = when (action) {
        SafetyAction.Report -> "A person at Orbit looks at every report."
        SafetyAction.Block -> if (alreadyOn) {
            "They can see and follow you again. You won't be following each other until you both choose to."
        } else {
            "You won't see each other's videos, comments or profile, and they can't message or follow you. This works on every phone, and they aren't told."
        }
        SafetyAction.Mute -> if (alreadyOn) {
            "Their videos can appear in your feeds again."
        } else {
            "Their videos stay out of your feeds. They can still message you. You can unmute them in Settings."
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.panel,
        title = { Text(title, color = c.ink, fontWeight = FontWeight.Bold) },
        text = { Text(body, color = c.muted, fontSize = OrbitType.body) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    when (action) {
                        SafetyAction.Report -> "Report"
                        SafetyAction.Block -> if (alreadyOn) "Unblock" else "Block"
                        SafetyAction.Mute -> if (alreadyOn) "Unmute" else "Mute"
                    },
                    color = if (action == SafetyAction.Block && !alreadyOn) OrbitClay else c.ink,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = c.muted) } }
    )
}

@Composable
internal fun BlockedAccountsScreen(state: OrbitState, onBack: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val c = OrbitTheme.colors
    var tick by remember { mutableStateOf(0) }
    val blocked = remember(tick) { SafetyStore.blocked(context).sorted() }
    val muted = remember(tick) { SafetyStore.muted(context).sorted() }
    Column(Modifier.fillMaxSize().background(c.bg)) {
        Box(Modifier.fillMaxWidth().height(56.dp)) {
            Box(
                Modifier.align(Alignment.CenterStart).size(48.dp).noRippleClickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(Ph.ArrowLeftBold, "Back", tint = c.ink, modifier = Modifier.size(24.dp))
            }
            Text("Blocked and muted", color = c.ink, fontSize = OrbitType.name, fontWeight = FontWeight.SemiBold, modifier = Modifier.align(Alignment.Center))
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 28.dp)) {
            BlockedParts(blocked, muted, onUnblock = { handle ->
                SafetySync.setBlocked(context, state, handle, false)
                Notice.show("Unblocked @$handle")
                tick++
            }, onUnmute = { handle ->
                SafetyStore.unmute(context, handle)
                Notice.show("Unmuted @$handle")
                tick++
            })
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
internal fun BlockedParts(blocked: List<String>, muted: List<String>, onUnblock: (String) -> Unit, onUnmute: (String) -> Unit) {
    @Composable fun people(list: List<String>, nobody: String, undo: String, onUndo: (String) -> Unit) {
        val c = OrbitTheme.colors
        if (list.isEmpty()) Text(nobody, color = c.muted, style = OrbitText.body, modifier = Modifier.padding(OrbitSpace.md))
        list.forEach { handle ->
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = OrbitSpace.md, vertical = OrbitSpace.xs), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(OrbitPhoto.small).clip(CircleShape).background(c.ink), contentAlignment = Alignment.Center) {
                    Text(handle.take(1).uppercase(), color = c.bg, style = OrbitText.name)
                    AvatarPhoto(handle, Modifier.fillMaxSize().clip(CircleShape))
                }
                Text("@$handle", color = c.ink, style = OrbitText.name, modifier = Modifier.weight(1f).padding(horizontal = OrbitSpace.sm))
                OrbitButton(undo, role = ButtonRole.Quiet, size = ButtonSize.Small) { onUndo(handle) }
            }
        }
    }
    SettingsPart("Blocked", "You can't see, follow, message or comment on each other, and they aren't told. It follows your account to every phone.") {
        people(blocked, "Nobody. To block someone, open their profile and tap the three dots.", "Unblock", onUnblock)
    }
    SettingsPart("Muted", "You don't see their videos. They can still see yours and write to you. It stays on this phone.") {
        people(muted, "Nobody. To mute someone, tap the three dots on one of their videos.", "Unmute", onUnmute)
    }
}
