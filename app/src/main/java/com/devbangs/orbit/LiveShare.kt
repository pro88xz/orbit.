package com.devbangs.orbit

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

// Bringing people into a live. The rules are in docs/LIVE.md, "Sharing a live".

/** The lasting address of whoever is hosting. It shows the live that is on, or the next one that is planned. */
internal object LiveLink {
    private val home = Uri.parse(OrbitWeb.LIVE)
    private val NAME = Regex("[A-Za-z0-9._]{1,40}")
    private val IN_WORDS = Regex(Regex.escape(OrbitWeb.LIVE) + "([A-Za-z0-9._]{1,40})(?![A-Za-z0-9._/])")

    fun of(handle: String): String = OrbitWeb.LIVE + handle.lowercase()

    /** Whose live a link is about. It comes from outside, so anything that isn't exactly ours is nobody's. */
    fun host(link: String?): String? = link?.let { runCatching { Uri.parse(it) }.getOrNull() }
        ?.takeIf { it.scheme == home.scheme && it.host == home.host && it.userInfo == null && it.port == -1 }?.pathSegments
        ?.takeIf { it.size == home.pathSegments.size + 1 && it.dropLast(1) == home.pathSegments }?.last()?.takeIf { NAME.matches(it) }

    /** A link inside a message. A full stop after it ends the sentence, not the name. */
    fun inWords(text: String): String? = IN_WORDS.find(text)?.groupValues?.get(1)?.trimEnd('.')?.takeIf { it.isNotEmpty() }

    /** Somebody opened a link, and the app hasn't gone there yet. */
    var tapped by mutableStateOf<String?>(null)

    fun words(title: String, host: String): String = "${title.ifBlank { "$host is live" }}\n${of(host)}"

    fun copy(c: Context, host: String) {
        runCatching { c.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Orbit live", of(host))) }
        // From Android 13 on the phone says so itself.
        if (Build.VERSION.SDK_INT < 33) Notice.show("Link copied")
    }

    fun elsewhere(c: Context, title: String, host: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, words(title, host))
        runCatching { c.startActivity(Intent.createChooser(send, "Share this live").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /** Sends it to each of them in Orbit. How many got it, and why the last one that failed did. */
    suspend fun send(c: Context, title: String, host: String, to: List<SocialPerson>): Pair<Int, String?> {
        var sent = 0; var why: String? = null
        for (p in to) {
            val chat = SupabaseApi.openConversation(c, p.id)
            val done = chat.got?.let { SupabaseApi.sendMessage(c, it, words(title, host)) }
            if (done?.got != null) sent++ else why = done?.refusal ?: chat.refusal ?: why
        }
        return sent to why
    }

    fun sentWords(sent: Int, of: Int, why: String?): String = when {
        sent == of -> if (sent == 1) "Sent" else "Sent to $sent friends"
        sent == 0 -> why ?: "Couldn't send that. Check your connection."
        else -> "Sent to $sent of $of. ${why ?: "The rest didn't get it."}"
    }
}

/** Goes to the live a link is about, or as close to it as there is. */
internal suspend fun followLink(context: Context, state: OrbitState, host: String) {
    if (state.busy) { Notice.show("Finish this first, then open the link again"); return }
    val lives = LiveRepository.fetchByHost(context, host)
    if (lives == null) { Notice.show("Couldn't open that link. Check your connection."); return }
    state.clearTheWay()
    val stream = lives.firstOrNull()
    if (stream != null) {
        state.liveCatalog = (listOf(stream) + state.liveCatalog).distinctBy { it.id }
        state.liveAsHost = stream.hostId == Session.userId(context)
        state.liveRoom = stream
        return
    }
    val plan = LiveRepository.anyone(context, "live_dates_near", org.json.JSONObject()).let { if (it.first in 200..299) LiveDateLogic.parse(it.second) else null }?.firstOrNull { it.host.equals(host, true) }
    if (plan != null) { state.liveDiscoveryOpen = true; Notice.show("$host goes live ${liveDateLabel(context, plan.at)}") }
    else { state.openProfile(host, deviceHandle(context)); Notice.show("$host isn't live right now") }
}

/** How a live is passed on. The three ways of the prototype. */
@Composable
internal fun LiveShareSheet(host: String, audience: LiveAudience, friends: List<SocialPerson>, onCopy: () -> Unit, onElsewhere: () -> Unit, onSend: (List<SocialPerson>) -> Unit, onClose: () -> Unit) {
    var picking by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf(emptySet<String>()) }
    if (!picking) LiveSheet("Share this live", onClose) {
        Text(LiveLink.of(host).removePrefix("https://"), color = OrbitBone.copy(alpha = 0.6f), fontSize = OrbitType.label)
        if (audience != LiveAudience.Public) Text("This live is for ${audience.label.lowercase()}. Nobody else gets in with the link.", color = OrbitBone.copy(alpha = 0.6f), fontSize = OrbitType.label, modifier = Modifier.padding(top = OrbitSpace.xxs))
        Spacer(Modifier.height(OrbitSpace.sm))
        LiveSheetRow(Ph.LinkBold, "Copy link", "Opens in Orbit, or on the web") { onCopy(); onClose() }
        if (friends.isNotEmpty()) LiveSheetRow(Ph.UsersBold, "Send to friends", "In Orbit messages", more = true) { picking = true }
        LiveSheetRow(Ph.PaperPlaneTiltBold, "Other apps") { onElsewhere(); onClose() }
    } else LiveSheet("Send to friends", onClose, onBack = { picking = false }) {
        val to = friends.filter { it.id in picked }
        LiveButton(if (to.isEmpty()) "Pick who to send it to" else "Send to ${to.size}", Modifier.fillMaxWidth(), enabled = to.isNotEmpty()) { onSend(to); onClose() }
        Spacer(Modifier.height(OrbitSpace.sm))
        friends.forEach { f ->
            val on = f.id in picked
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).noRippleClickable(role = Role.Checkbox) { if (on) picked = picked - f.id else if (picked.size < MOST) picked = picked + f.id else Notice.show("$MOST at a time") }.semantics { selected = on },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)
            ) {
                LivePhoto(f.username)
                Text(f.username, color = OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (on) Icon(Ph.CheckBold, null, tint = OrbitSignal, modifier = Modifier.size(21.dp))
            }
        }
    }
}

/** Passing it on to everybody at once is what spam looks like. */
private const val MOST = 10
