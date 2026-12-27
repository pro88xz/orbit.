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
import androidx.compose.ui.graphics.Color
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
    var tick by remember { mutableStateOf(0) }
    val blocked = remember(tick) { SafetyStore.blocked(context).sorted() }
    val muted = remember(tick) { SafetyStore.muted(context).sorted() }
    val card = if (c.isDark) Color(0xFF161618) else Color(0xFFFAF8F4)
    Column(Modifier.fillMaxSize().background(c.bg)) {
        Box(Modifier.fillMaxWidth().height(56.dp)) {
            Box(
                Modifier.align(Alignment.CenterStart).size(48.dp).noRippleClickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(Ph.ArrowLeftBold, "Back", tint = c.ink, modifier = Modifier.size(24.dp))
            }
            Text("Blocked accounts", color = c.ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.align(Alignment.Center))
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 28.dp)) {
            Text(
                "These lists stay on this phone. Unblocking or unmuting takes effect immediately.",
                color = c.muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )
            if (blocked.isEmpty() && muted.isEmpty()) {
                EmptyState("No blocked accounts", "People you block or mute appear here so you can reverse it.")
            } else {
                Column(
                    Modifier.padding(horizontal = 16.dp).fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp)).background(card)
                ) {
                    blocked.forEach { handle ->
                        SafetyRow(handle, "Blocked") {
                            SafetyStore.unblock(context, handle)
                            Notice.show("Unblocked @$handle")
                            tick++
                        }
                    }
                    muted.forEach { handle ->
                        SafetyRow(handle, "Muted") {
                            SafetyStore.unmute(context, handle)
                            Notice.show("Unmuted @$handle")
                            tick++
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SafetyRow(handle: String, status: String, onUndo: () -> Unit) {
    val c = OrbitTheme.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text("@$handle", color = c.ink, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text(status, color = c.muted, fontSize = 13.sp)
        }
        Text("Undo", color = c.ink, fontWeight = FontWeight.SemiBold, modifier = Modifier.noRippleClickable(onClick = onUndo).padding(8.dp))
    }
}
