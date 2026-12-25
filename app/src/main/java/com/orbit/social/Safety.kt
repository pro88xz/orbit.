package com.orbit.social

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Local, reversible safety lists. Blocks and mutes stay on this phone until a server list exists. */
internal object SafetyStore {
    private fun prefs(c: Context) = c.getSharedPreferences("orbit", Context.MODE_PRIVATE)

    fun blocked(c: Context): Set<String> = prefs(c).getStringSet("blocked", emptySet()).orEmpty()
    fun muted(c: Context): Set<String> = prefs(c).getStringSet("muted", emptySet()).orEmpty()
    fun reports(c: Context): Set<String> = prefs(c).getStringSet("reports", emptySet()).orEmpty()

    fun isBlocked(c: Context, handle: String) = handle.lowercase() in blocked(c)
    fun isMuted(c: Context, handle: String) = handle.lowercase() in muted(c)

    fun block(c: Context, handle: String) = put(c, "blocked", handle, true)
    fun unblock(c: Context, handle: String) = put(c, "blocked", handle, false)
    fun mute(c: Context, handle: String) = put(c, "muted", handle, true)
    fun unmute(c: Context, handle: String) = put(c, "muted", handle, false)
    fun report(c: Context, handle: String, reason: String) {
        val next = reports(c).toMutableSet()
        next.add("${handle.lowercase()}|$reason")
        prefs(c).edit().putStringSet("reports", next).apply()
    }

    fun hiddenFromFeed(c: Context, handle: String) = isBlocked(c, handle) || isMuted(c, handle)

    private fun put(c: Context, key: String, handle: String, on: Boolean) {
        val next = prefs(c).getStringSet(key, emptySet()).orEmpty().toMutableSet()
        if (on) next.add(handle.lowercase()) else next.remove(handle.lowercase())
        prefs(c).edit().putStringSet(key, next).apply()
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
        SafetyAction.Report -> "We'll hide this account on this phone and keep a report note. You can undo the hide from Settings."
        SafetyAction.Block -> if (alreadyOn) {
            "They can appear in your feeds again. Blocking is reversible."
        } else {
            "Their videos leave your feeds and they can't start a new conversation from this phone. You can unblock them in Settings."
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
        text = { Text(body, color = c.muted, fontSize = 14.sp) },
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
internal fun BlockedAccountsScreen(onBack: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val c = OrbitTheme.colors
    val blocked = SafetyStore.blocked(context).sorted()
    val muted = SafetyStore.muted(context).sorted()
    Column(Modifier.fillMaxSize().background(c.bg).verticalScroll(rememberScrollState()).padding(20.dp)) {
        Text("←", color = c.ink, fontSize = 26.sp, modifier = Modifier.noRippleClickable(onClick = onBack).padding(bottom = 12.dp))
        Text("Blocked and muted", color = c.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text(
            "These lists stay on this phone. Unblocking or unmuting takes effect immediately.",
            color = c.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp, bottom = 16.dp)
        )
        if (blocked.isEmpty() && muted.isEmpty()) {
            EmptyState("No blocked accounts", "People you block or mute appear here so you can reverse it.")
        } else {
            blocked.forEach { handle ->
                SafetyRow(handle, "Blocked") {
                    SafetyStore.unblock(context, handle)
                    Notice.show("Unblocked @$handle")
                    onBack()
                }
            }
            muted.forEach { handle ->
                SafetyRow(handle, "Muted") {
                    SafetyStore.unmute(context, handle)
                    Notice.show("Unmuted @$handle")
                    onBack()
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SafetyRow(handle: String, status: String, onUndo: () -> Unit) {
    val c = OrbitTheme.colors
    Column(
        Modifier.fillMaxWidth().padding(vertical = 10.dp)
            .clip(RoundedCornerShape(OrbitRadius.input))
            .background(c.bg)
    ) {
        Text("@$handle", color = c.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text(status, color = c.muted, fontSize = 13.sp)
        Text("Undo", color = c.ink, fontWeight = FontWeight.Bold, modifier = Modifier.noRippleClickable(onClick = onUndo).padding(top = 6.dp))
    }
}
