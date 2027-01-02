package com.devbangs.orbit

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

// Watching a live with friends. The rules are in docs/LIVE.md, "Watching with friends".

/** Friends who opened this here too, and what they wrote since. */
internal data class LiveFriends(val here: List<LivePerson> = emptyList(), val notes: List<LiveMessage> = emptyList())

internal object LiveTogetherLogic {
    fun note(o: JSONObject, stream: String) = LiveMessage(o.getString("id"), stream, o.getString("user_id"), o.optString("handle"), "viewer", o.optString("body"), o.optString("at"))

    /** Null for whoever hasn't opened it, or once the server has closed it. */
    fun parse(o: JSONObject?, stream: String): LiveFriends? = o?.let {
        LiveFriends(
            it.optJSONArray("here")?.let { a -> List(a.length()) { i -> a.getJSONObject(i).run { LivePerson(getString("id"), optString("handle")) } } }.orEmpty(),
            it.optJSONArray("notes")?.let { a -> List(a.length()) { i -> note(a.getJSONObject(i), stream) } }.orEmpty()
        )
    }

    /** What was just sent shows at once, and only once when the server's answer has it too. */
    fun with(f: LiveFriends?, sent: LiveMessage): LiveFriends? = f?.let { if (it.notes.any { n -> n.id == sent.id }) it else it.copy(notes = it.notes + sent) }

    /** Words from friends that haven't been on the screen yet. */
    fun news(f: LiveFriends?, me: String?, read: Set<String>): Int = f?.notes.orEmpty().count { it.userId != me && it.id !in read }
}

internal object LiveTogetherApi {
    /** Null when it worked. */
    suspend fun open(c: Context, stream: String, on: Boolean): String? = withContext(Dispatchers.IO) {
        TrustApi.problem(LiveRepository.authed(c, "live_watch_together", JSONObject().put("p_stream", stream).put("p_on", on)))
    }

    suspend fun say(c: Context, stream: String, id: String, body: String): Answer<LiveMessage> = withContext(Dispatchers.IO) {
        val reply = LiveRepository.authed(c, "live_friend_say", JSONObject().put("p_stream", stream).put("p_id", id).put("p_body", body))
        if (reply.first in 200..299) Answer(runCatching { LiveTogetherLogic.note(JSONObject(reply.second), stream) }.getOrNull()) else Answer(null, TrustApi.refusal(reply))
    }
}

internal fun LiveRoom.watchTogether(on: Boolean) {
    if (friendsBusy) return
    friendsBusy = true
    scope.launch {
        val problem = LiveTogetherApi.open(context, current.id, on)
        friendsBusy = false
        if (problem != null) { Notice.show(problem); return@launch }
        if (on) follower.soon() else { friendsOnly = false; follower.mine { it.copy(friends = null) } }
    }
}

/** Sends what is in the box to friends. The words come back when that didn't work. */
internal fun LiveRoom.sayToFriends() {
    val body = friendDraft.trim()
    if (body.isEmpty()) return
    friendDraft = ""
    scope.launch {
        val id = friendUnsent?.takeIf { it.first == body }?.second ?: UUID.randomUUID().toString()
        val answer = LiveTogetherApi.say(context, current.id, id, body); val sent = answer.got
        if (sent != null) { friendUnsent = null; follower.mine { it.copy(friends = LiveTogetherLogic.with(it.friends, sent)) } }
        else { friendUnsent = body to id; if (friendDraft.isEmpty()) friendDraft = body; Notice.show(answer.refusal ?: "Couldn't send. Try again.") }
    }
}

/** Who of their friends is here, and the way into a chat with only them. */
@Composable
internal fun LiveTogetherSheet(friends: LiveFriends?, only: Boolean, busy: Boolean, onOpen: (Boolean) -> Unit, onOnly: (Boolean) -> Unit, onClose: () -> Unit) = LiveSheet("Watch with friends", onClose) {
    val quiet = OrbitBone.copy(alpha = 0.60f); val on = friends != null
    Text("A chat for you and your friends in this live. The host can't read it, and it's deleted when the live ends.", color = quiet, fontSize = OrbitType.label, modifier = Modifier.padding(bottom = OrbitSpace.sm))
    LiveToggle("Show me to friends here", if (on) "Friends who turned this on see that you're watching" else "Until then nobody sees that you're watching", on) { if (!busy) onOpen(it) }
    if (friends == null) return@LiveSheet
    if (friends.here.isEmpty()) Text("No friends here yet. They show up once they turn this on in this live.", color = quiet, fontSize = OrbitType.label, modifier = Modifier.padding(vertical = OrbitSpace.sm))
    else Column {
        friends.here.forEach { f ->
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(vertical = OrbitSpace.xs), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)) {
                LivePhoto(f.handle)
                Column { Text(f.handle, color = OrbitBone, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold); Text("Watching now", color = quiet, fontSize = OrbitType.label) }
            }
        }
    }
    if (friends.here.isNotEmpty() || friends.notes.isNotEmpty() || only) {
        Spacer(Modifier.height(OrbitSpace.xs))
        LiveButton(if (only) "Go back to everyone's chat" else "Chat with friends only", Modifier.fillMaxWidth(), quiet = only) { onOnly(!only) }
    }
}
