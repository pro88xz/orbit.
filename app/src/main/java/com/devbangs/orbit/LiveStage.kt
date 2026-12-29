package com.devbangs.orbit

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

// The stage: who stands on it, and where. The rules are in docs/LIVE.md, "The stage".

/** How the people on stage are laid out. The host picks one, and every phone shows the same. */
enum class LiveLayout(val wire: String, val label: String) {
    Spotlight("spotlight", "Spotlight"), Grid("grid", "Grid"), Side("side", "Side by side"), Full("full", "Full");
    companion object { fun parse(raw: String?): LiveLayout = entries.firstOrNull { it.wire == raw } ?: Spotlight }
}

/** Where one person stands, in parts of the stage: 0 is left or top, 1 is right or bottom. */
internal data class LiveSpot(val left: Float, val top: Float, val right: Float, val bottom: Float)

/** Someone the host could invite. [no] when they already said not now. */
internal data class LiveInvitee(val id: String, val handle: String, val friend: Boolean, val no: Boolean)

/** Where a face without a picture goes, clear of the name and of what covers the lower part of the screen. */
internal data class LiveFace(val size: Dp, val align: Alignment = Alignment.Center, val room: PaddingValues = PaddingValues())

/** What the Stage button opens for someone who isn't the host. */
internal enum class LiveStageDoor { Check, Waiting, Next, Stage }

internal object LiveStageLogic {
    /** Next to the host. More only after a test on a low-cost phone: every viewer receives every guest's picture. */
    const val GUESTS = 4
    const val ABOUT_MAX = 80
    /** Comments, when there are many, and the buttons cover what is lower than this. */
    private const val COVERED = 0.53f

    fun places(layout: LiveLayout, people: Int): List<LiveSpot> {
        val n = people.coerceIn(1, GUESTS + 1)
        if (n == 1 || layout == LiveLayout.Full) return listOf(LiveSpot(0f, 0f, 1f, 1f))
        return when (layout) {
            // The host large, the guests in a row below, and the rest left free for the comments.
            LiveLayout.Spotlight -> {
                val whole = 1.7f + 0.62f + 1f; val top = 1.7f / whole; val bottom = (1.7f + 0.62f) / whole
                val across = maxOf(2, n - 1)
                listOf(LiveSpot(0f, 0f, 1f, top)) + List(n - 1) { LiveSpot(it / across.toFloat(), top, (it + 1) / across.toFloat(), bottom) }
            }
            // Two next to each other. Everyone else shares a lower row, never two of them: the buttons would hide the second.
            LiveLayout.Side -> if (n == 2) row(2, 0f, 1f) else row(2, 0f, 0.6f) + row(n - 2, 0.6f, 1f)
            else -> { val above = if (n > 4) 3 else 2; if (n == 2) row(2, 0f, 1f) else row(above, 0f, 0.5f) + row(n - above, 0.5f, 1f) }
        }
    }

    /** A row always fills its width, so there is never a hole in the picture. */
    private fun row(people: Int, top: Float, bottom: Float) = List(people) { LiveSpot(it / people.toFloat(), top, (it + 1) / people.toFloat(), bottom) }

    /** Where someone's name goes, in parts of the stage, and whether it stands on that line or hangs from it. It stays clear of the comments. */
    fun name(spot: LiveSpot): Pair<Float, Boolean> = when {
        spot.bottom <= COVERED -> spot.bottom to true
        spot.top >= 0.4f -> spot.top to false
        else -> COVERED to true
    }

    /** Whether the middle of this place is under the comments and buttons. */
    fun low(spot: LiveSpot): Boolean = spot.top >= 0.4f && (spot.top + spot.bottom) / 2 > 0.65f

    /** For someone who can't see the picture. */
    fun said(seat: LiveSeat): String = "${seat.handle}, ${if (seat.host) "host" else "on stage"}${if (seat.micOff) ", muted" else ""}"

    fun door(role: LiveRole, seat: LiveGuestStatus?): LiveStageDoor = when {
        role != LiveRole.Viewer -> LiveStageDoor.Stage
        seat == LiveGuestStatus.Requested -> LiveStageDoor.Waiting
        seat == LiveGuestStatus.Approved -> LiveStageDoor.Next
        else -> LiveStageDoor.Check
    }

    /** "130 people will see and hear you". */
    fun audience(viewers: Int, camera: Boolean, mic: Boolean): String {
        val how = when { camera && mic -> "see and hear"; camera -> "see"; mic -> "hear"; else -> return "Your camera and microphone are off, so nobody sees or hears you yet." }
        return "${if (viewers > 1) "${LiveLogic.compactCount(viewers)} people" else "Everyone watching"} will $how you."
    }

    /** Invitations hold a place too, so that a yes always fits. */
    fun taken(guests: List<LiveGuest>): Int = guests.count { it.status == LiveGuestStatus.Approved || it.status == LiveGuestStatus.Invited }

    /** What became of the people the host invited: who came up, and who said not now. [takenBack] are the host's own doing. */
    fun answers(before: List<LiveGuest>, after: List<LiveGuest>, takenBack: Set<String>): List<String> =
        before.filter { it.status == LiveGuestStatus.Invited && it.userId !in takenBack }.mapNotNull { was ->
            when (after.firstOrNull { it.id == was.id }?.status) {
                LiveGuestStatus.Approved -> "${was.userHandle} said yes"
                null -> "${was.userHandle} said not now"
                else -> null
            }
        }
}

internal object LiveStageApi {
    /** Asks for a place. Asking again after leaving, or after a no, uses the same row. */
    suspend fun ask(c: Context, stream: String, about: String): Answer<LiveGuest> = withContext(Dispatchers.IO) {
        val me = Session.userId(c) ?: return@withContext Answer(null, null)
        val reply = LiveRepository.write(
            c, "POST", "live_guests?on_conflict=stream_id,user_id",
            JSONObject().put("stream_id", stream).put("user_id", me).put("user_handle", "").put("status", "requested").put("about", LiveToolLogic.clean(about, LiveStageLogic.ABOUT_MAX)),
            "resolution=merge-duplicates,return=representation"
        )
        val got = if (reply.first in 200..299) runCatching { LiveLogic.parseGuest(JSONArray(reply.second).getJSONObject(0)) }.getOrNull() else null
        Answer(got, if (got == null) TrustApi.problem(reply) else null)
    }

    /** "Go on stage", from the person who was invited. Null when it worked. */
    suspend fun goOn(c: Context, stream: String): String? = withContext(Dispatchers.IO) { TrustApi.problem(LiveRepository.authed(c, "live_go_on", JSONObject().put("p_stream", stream))) }

    suspend fun invite(c: Context, stream: String, user: String): Answer<LiveGuestStatus> = withContext(Dispatchers.IO) {
        val reply = LiveRepository.authed(c, "live_invite", JSONObject().put("p_stream", stream).put("p_user", user))
        val problem = TrustApi.problem(reply)
        Answer(if (problem == null) LiveGuestStatus.parse(reply.second.trim().trim('"')) else null, problem)
    }

    /** Null when it couldn't be asked, which is not the same as nobody. */
    suspend fun couldInvite(c: Context, stream: String, present: Set<String>): List<LiveInvitee>? = withContext(Dispatchers.IO) {
        TrustApi.rows(LiveRepository.authed(c, "live_could_invite", JSONObject().put("p_stream", stream).put("p_present", JSONArray(present.toList()))), ::parseInvitee)
    }

    fun parseInvitee(o: JSONObject) = LiveInvitee(o.getString("id"), o.optString("name").ifBlank { "orbit" }, o.optBoolean("friend"), o.optBoolean("no"))

    suspend fun layout(c: Context, stream: String, layout: LiveLayout): Boolean = change(c, stream, JSONObject().put("layout", layout.wire))
    suspend fun open(c: Context, stream: String, on: Boolean): Boolean = change(c, stream, JSONObject().put("allow_guests", on))

    private suspend fun change(c: Context, stream: String, what: JSONObject): Boolean = withContext(Dispatchers.IO) {
        LiveRepository.write(c, "PATCH", "live_streams?id=eq.$stream", what, "return=minimal").first in 200..299
    }
}

/**
 * Everyone on stage. Each picture keeps its own view when the layout changes or someone comes up, so nobody's picture
 * goes black for a moment. In Full only the host is drawn, and a picture that isn't drawn isn't received either.
 */
@Composable
internal fun LiveStage(seats: List<LiveSeat>, layout: LiveLayout, modifier: Modifier = Modifier, seatContent: @Composable (LiveSeat, LiveFace) -> Unit) {
    if (seats.isEmpty()) return
    val spots = LiveStageLogic.places(layout, seats.size)
    BoxWithConstraints(modifier.fillMaxSize().background(OrbitVoid).clipToBounds()) {
        val w = maxWidth; val h = maxHeight
        seats.zip(spots).forEach { (seat, spot) ->
            key(seat.identity) {
                // A thin gap, only where two people meet.
                val left = w * spot.left + if (spot.left > 0f) GAP / 2 else 0.dp; val top = h * spot.top + if (spot.top > 0f) GAP / 2 else 0.dp
                val right = w * spot.right - if (spot.right < 1f) GAP / 2 else 0.dp; val bottom = h * spot.bottom - if (spot.bottom < 1f) GAP / 2 else 0.dp
                Box(
                    // Said by the whole place and not by the small label, which the comments can lie over.
                    Modifier.offset(left, top).size(right - left, bottom - top).clipToBounds()
                        .semantics { if (seats.size > 1) contentDescription = LiveStageLogic.said(seat) }
                ) {
                    val low = LiveStageLogic.low(spot)
                    val face = min(if (low) LIVE_FACE * 0.7f else LIVE_FACE, min(right - left, bottom - top) * 0.6f)
                    // The name hangs at the top of a low place, and stands around the middle of a tall one.
                    val room = if (low) PaddingValues(top = OrbitSpace.xl) else if (seats.size > 1 && spot.bottom - spot.top > 0.8f) PaddingValues(bottom = h * 0.2f) else PaddingValues()
                    seatContent(seat, LiveFace(face, if (low) Alignment.TopCenter else Alignment.Center, room))
                    if (seats.size > 1) {
                        val (at, above) = LiveStageLogic.name(spot)
                        // The host's picture reaches the very top, where the buttons are.
                        LiveSeatName(seat, Modifier.align(if (above) Alignment.BottomStart else Alignment.TopStart).padding(8.dp).padding(bottom = if (above) (bottom - h * at).coerceAtLeast(0.dp) else 0.dp))
                        if (seat.speaking) Box(Modifier.matchParentSize().border(GAP, OrbitSignal))
                    }
                }
            }
        }
    }
}

private val GAP = 3.dp
private val LIVE_FACE = 104.dp

@Composable
private fun LiveSeatName(seat: LiveSeat, modifier: Modifier) = Row(
    modifier.clip(RoundedCornerShape(OrbitRadius.pill)).background(OrbitVoid.copy(alpha = 0.55f)).padding(horizontal = 9.dp, vertical = 3.dp).clearAndSetSemantics { },
    verticalAlignment = Alignment.CenterVertically
) {
    Text(seat.handle, color = OrbitBone, fontSize = OrbitType.meta, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
    if (seat.micOff) Icon(Ph.MicrophoneSlashBold, null, tint = OrbitClay, modifier = Modifier.padding(start = 6.dp).size(12.dp))
}
