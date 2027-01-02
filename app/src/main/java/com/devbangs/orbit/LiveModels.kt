package com.devbangs.orbit

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.max

val LIVE_TOPICS = listOf("General", "Music", "Gaming", "Tech", "Q&A", "IRL", "Art")
val LIVE_SLOW_MODES = listOf(0, 5, 15, 30)

/** Who can watch. [id] is what the server stores, and the server is what keeps the others out. */
internal enum class LiveAudience(val id: String, val label: String, val hint: String) {
    Public("public", "Public", "Anyone on Orbit"),
    Followers("followers", "Followers", "People who follow you"),
    Friends("friends", "Friends", "People you follow who follow you back"),
    Adults("adults", "Adults only", "People aged 18 or over");

    companion object { fun of(id: String): LiveAudience = entries.firstOrNull { it.id == id } ?: Public }
}

enum class LiveRole { Host, Cohost, Viewer;
    val wire: String get() = name.lowercase()
    companion object {
        fun parse(raw: String?): LiveRole = when (raw?.lowercase()) {
            "host" -> Host
            "cohost", "co-host" -> Cohost
            else -> Viewer
        }
    }
}

enum class LiveGuestStatus { Requested, Invited, Approved, Declined, Left, Removed;
    val wire: String get() = name.lowercase()
    companion object {
        fun parse(raw: String?): LiveGuestStatus = when (raw?.lowercase()) {
            "approved" -> Approved
            "invited" -> Invited
            "declined" -> Declined
            "left" -> Left
            "removed" -> Removed
            else -> Requested
        }
    }
}

enum class LiveQuality { Excellent, Good, Poor, Lost, Unknown }

enum class LiveLinkState { Idle, Connecting, Connected, Reconnecting, LocalPreview, Failed }

data class LiveStream(
    val id: String,
    val hostId: String,
    val hostHandle: String,
    val hostAvatarUrl: String,
    val roomName: String,
    val title: String,
    val topic: String,
    val visibility: String,
    val status: String,
    val allowGuests: Boolean,
    val slowModeSeconds: Int,
    val pinnedMessageId: String?,
    val pinnedMessageText: String?,
    val viewerCount: Int,
    val peakViewers: Int,
    val totalReactions: Int,
    val startedAt: String,
    val endedAt: String?,
    /** Why it ended: "host", "quiet" when the host was not heard from for two minutes, "replaced" by a newer one, "orbit" by a reviewer. */
    val endReason: String? = null,
    /** Off means only the host and moderators can comment. */
    val commentsOn: Boolean = true,
    /** Whether the host takes questions. Null when their app is an older one that keeps the questions itself. */
    val asksOpen: Boolean? = null,
    /** Where the cover is, see [LiveCover]. Blank without one. */
    val cover: String = "",
    /** A line people read once, when they come in. */
    val rules: String = "",
    val layout: LiveLayout = LiveLayout.Spotlight,
    /** What the host last said they heard of the quiet feedback, and when. */
    val heard: LiveNudge? = null,
    val heardAt: String = ""
) {
    val live: Boolean get() = status == "live"
}

internal data class LiveMessage(
    val id: String,
    val streamId: String,
    val userId: String,
    val authorHandle: String,
    val authorRole: String,
    val body: String,
    val createdAt: String,
    /** False once it was taken down. Then only the id still matters. */
    val shown: Boolean = true,
    /** Waiting for the host. Only whoever wrote it is ever sent one like this. */
    val held: Boolean = false
)

internal data class LivePoll(
    val id: String,
    val streamId: String,
    val hostId: String,
    val question: String,
    val options: List<String>,
    val isActive: Boolean,
    val createdAt: String,
    val closedAt: String?
)

internal data class LiveGuest(
    val id: String,
    val streamId: String,
    val userId: String,
    val userHandle: String,
    val userAvatarUrl: String,
    val status: LiveGuestStatus,
    val requestedAt: String,
    val updatedAt: String,
    /** What they want to talk about. Only the host gets it. */
    val about: String = ""
)

internal data class LiveToken(
    val configured: Boolean,
    val url: String?,
    val token: String?,
    val roomName: String,
    val role: LiveRole,
    val missing: List<String>
)

/** What the server said when asked for a pass into a live. [retry] is false when asking again cannot help. */
internal data class LiveTokenReply(val token: LiveToken?, val error: String = "", val retry: Boolean = false)

internal data class LiveSeat(
    val identity: String,
    val handle: String,
    val host: Boolean,
    val cameraOff: Boolean,
    val micOff: Boolean,
    val speaking: Boolean
)

internal data class LiveStudioDraft(
    val title: String = "",
    val topic: String = "General",
    val visibility: String = "public",
    val allowGuests: Boolean = true,
    val slowModeSeconds: Int = 0,
    val frontCamera: Boolean = true,
    val torch: Boolean = false,
    val micOn: Boolean = true,
    val cameraOn: Boolean = true,
    /** Where the cover was uploaded to, or blank. */
    val cover: String = "",
    val plan: LivePlan = LivePlan(),
    val rules: String = "",
    val commentsOn: Boolean = true,
    val tellFollowers: Boolean = true
)

/** What a host got ready before going live. Each part starts with one tap. */
internal data class LivePlan(val question: String = "", val pollQuestion: String = "", val pollOptions: List<String> = emptyList()) {
    val hasPoll: Boolean get() = LiveLogic.validPoll(pollQuestion, pollOptions)
    val empty: Boolean get() = question.isBlank() && !hasPoll
}

internal data class LiveSummary(
    val durationMs: Long,
    val peakViewers: Int,
    val reactions: Int,
    val messages: Int,
    val endReason: String? = null
)

internal data class LiveRoomUi(
    val stream: LiveStream? = null,
    val role: LiveRole = LiveRole.Viewer,
    val cleanView: Boolean = false,
    val cameraOn: Boolean = true,
    val micOn: Boolean = true,
    val torch: Boolean = false,
    val frontCamera: Boolean = true,
    val quality: LiveQuality = LiveQuality.Unknown,
    val link: LiveLinkState = LiveLinkState.Idle,
    val localPreview: Boolean = false,
    val keysConfigured: Boolean = false,
    val previewBannerDismissed: Boolean = false,
    val messages: List<LiveMessage> = emptyList(),
    val guests: List<LiveGuest> = emptyList(),
    val poll: LivePoll? = null,
    val pollCounts: List<Int> = emptyList(),
    val myVote: Int? = null,
    val lastSentAtMs: Long = 0L,
    val nowMs: Long = 0L,
    val followingHost: Boolean = false,
    val banned: Boolean = false,
    val ended: Boolean = false,
    val summary: LiveSummary? = null,
    val error: String? = null
)

internal sealed class LiveRoomEvent {
    data class Stream(val value: LiveStream) : LiveRoomEvent()
    data class Feed(val value: LiveFeed) : LiveRoomEvent()
    data class Clean(val on: Boolean) : LiveRoomEvent()
    data class Camera(val on: Boolean) : LiveRoomEvent()
    data class Mic(val on: Boolean) : LiveRoomEvent()
    data class Torch(val on: Boolean) : LiveRoomEvent()
    data class Front(val on: Boolean) : LiveRoomEvent()
    data class Quality(val value: LiveQuality) : LiveRoomEvent()
    data class Link(val value: LiveLinkState, val localPreview: Boolean) : LiveRoomEvent()
    data class EngineSync(
        val link: LiveLinkState,
        val localPreview: Boolean,
        val quality: LiveQuality,
        val error: String?,
        val keysConfigured: Boolean
    ) : LiveRoomEvent()
    data class Sent(val atMs: Long) : LiveRoomEvent()
    data class Tick(val nowMs: Long) : LiveRoomEvent()
    data class Follow(val on: Boolean) : LiveRoomEvent()
    data class Banner(val dismissed: Boolean) : LiveRoomEvent()
    data class Ended(val summary: LiveSummary) : LiveRoomEvent()
    data class Fail(val message: String) : LiveRoomEvent()
    data object Banned : LiveRoomEvent()
}

internal object LiveLogic {
    /** Chat keeps the newest. A long live would otherwise fill the phone's memory. */
    const val MAX_MESSAGES = 200

    fun parseStream(o: JSONObject) = LiveStream(
        id = o.getString("id"),
        hostId = o.optString("host_id"),
        hostHandle = o.optString("host_handle").ifBlank { "orbit" },
        hostAvatarUrl = o.optString("host_avatar_url").takeIf { it.isNotBlank() && it != "null" }.orEmpty(),
        roomName = o.optString("room_name"),
        title = o.optString("title"),
        topic = o.optString("topic").ifBlank { "General" },
        visibility = o.optString("visibility").ifBlank { "public" },
        status = o.optString("status").ifBlank { "live" },
        allowGuests = o.optBoolean("allow_guests", true),
        slowModeSeconds = o.optInt("slow_mode_seconds"),
        pinnedMessageId = o.optString("pinned_message_id").takeIf { it.isNotBlank() && it != "null" },
        pinnedMessageText = o.optString("pinned_message_text").takeIf { it.isNotBlank() && it != "null" },
        viewerCount = o.optInt("viewer_count"),
        peakViewers = o.optInt("peak_viewers"),
        totalReactions = o.optInt("total_reactions"),
        startedAt = o.optString("started_at"),
        endedAt = o.optString("ended_at").takeIf { it.isNotBlank() && it != "null" },
        endReason = o.optString("end_reason").takeIf { it.isNotBlank() && it != "null" },
        commentsOn = o.optString("who_can_comment") != "none",
        asksOpen = if (o.isNull("asks_open")) null else o.optBoolean("asks_open"),
        cover = o.optString("cover").takeIf { it != "null" }.orEmpty(),
        rules = o.optString("rules").takeIf { it != "null" }.orEmpty(),
        layout = LiveLayout.parse(o.optString("layout")),
        heard = LiveNudge.parse(o.optString("heard")),
        heardAt = o.optString("heard_at").takeIf { it != "null" }.orEmpty()
    )

    fun parseMessage(o: JSONObject) = LiveMessage(
        id = o.getString("id"),
        streamId = o.optString("stream_id"),
        userId = o.optString("user_id"),
        authorHandle = o.optString("author_handle").ifBlank { "orbit" },
        authorRole = o.optString("author_role").ifBlank { "viewer" },
        body = o.optString("body"),
        createdAt = o.optString("created_at"),
        shown = o.optString("state") != "removed",
        held = o.optString("state") == "held"
    )

    fun parsePoll(o: JSONObject): LivePoll {
        val options = mutableListOf<String>()
        val raw = o.opt("options")
        val arr = when (raw) {
            is JSONArray -> raw
            is String -> runCatching { JSONArray(raw) }.getOrNull()
            else -> o.optJSONArray("options")
        }
        if (arr != null) for (i in 0 until arr.length()) options += arr.optString(i)
        return LivePoll(
            id = o.getString("id"),
            streamId = o.optString("stream_id"),
            hostId = o.optString("host_id"),
            question = o.optString("question"),
            options = options,
            isActive = o.optBoolean("is_active", true),
            createdAt = o.optString("created_at"),
            closedAt = o.optString("closed_at").takeIf { it.isNotBlank() && it != "null" }
        )
    }

    fun parseGuest(o: JSONObject) = LiveGuest(
        id = o.getString("id"),
        streamId = o.optString("stream_id"),
        userId = o.optString("user_id"),
        userHandle = o.optString("user_handle").ifBlank { "orbit" },
        userAvatarUrl = o.optString("user_avatar_url").takeIf { it.isNotBlank() && it != "null" }.orEmpty(),
        status = LiveGuestStatus.parse(o.optString("status")),
        requestedAt = o.optString("requested_at"),
        updatedAt = o.optString("updated_at"),
        about = o.optString("about").takeIf { it != "null" }.orEmpty()
    )

    fun parseToken(text: String): LiveToken {
        fun field(name: String) = Regex("\"$name\"\\s*:\\s*\"(.*?)\"")
            .find(text)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() && it != "null" }
        val configured = Regex("\"configured\"\\s*:\\s*(true|false)").find(text)?.groupValues?.get(1) == "true"
        val missing = Regex("\"missing\"\\s*:\\s*\\[(.*?)]", RegexOption.DOT_MATCHES_ALL)
            .find(text)?.groupValues?.getOrNull(1)
            ?.split(",")
            ?.map { it.trim().trim('"') }
            ?.filter { it.isNotBlank() && it != "null" }
            .orEmpty()
        return LiveToken(
            configured = configured,
            url = field("url"),
            token = field("token"),
            roomName = field("room_name").orEmpty(),
            role = LiveRole.parse(field("role")),
            missing = missing
        )
    }

    /** UTC ISO-8601 timestamp that works on API 24–25, where java.time is missing. */
    fun utcNowIso(): String = utcIso(System.currentTimeMillis())

    fun utcIso(ms: Long): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(Date(ms))
    }

    fun parseTimeMs(raw: String): Long {
        if (raw.isBlank()) return 0L
        val normalized = normalizeIsoTimestamp(raw) ?: return 0L
        val patterns = arrayOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSSX",
            "yyyy-MM-dd'T'HH:mm:ssX",
            "yyyy-MM-dd'T'HH:mm:ss.SSS",
            "yyyy-MM-dd'T'HH:mm:ss"
        )
        for (pattern in patterns) {
            val parsed = runCatching {
                val fmt = SimpleDateFormat(pattern, Locale.US)
                fmt.isLenient = false
                if (!pattern.endsWith("X")) fmt.timeZone = TimeZone.getTimeZone("UTC")
                fmt.parse(normalized)?.time
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return 0L
    }

    private fun normalizeIsoTimestamp(raw: String): String? {
        var s = raw.trim().replace(' ', 'T')
        if (s.isEmpty()) return null
        s = s.replace(Regex("""(\.\d{3})\d+"""), "$1")
        s = s.replace(Regex("""([+-]\d{2}):(\d{2})$"""), "$1$2")
        if (s.matches(Regex(""".*[+-]\d{2}$"""))) s += "00"
        val hasZone = s.endsWith("Z") || Regex("""[+-]\d{4}$""").containsMatchIn(s)
        if (!hasZone) s += "Z"
        return s
    }

    fun elapsedLabel(startedAt: String, nowMs: Long): String {
        val start = parseTimeMs(startedAt)
        val total = ((nowMs - start).coerceAtLeast(0L) / 1000L)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    fun compactCount(n: Int) = if (n >= 1000) "%.1fk".format(n / 1000.0) else n.toString()

    fun slowModeRemainingMs(slowModeSeconds: Int, lastSentAtMs: Long, nowMs: Long): Long {
        if (slowModeSeconds <= 0 || lastSentAtMs <= 0L) return 0L
        val wait = slowModeSeconds * 1000L
        return (lastSentAtMs + wait - nowMs).coerceAtLeast(0L)
    }

    fun canSendChat(slowModeSeconds: Int, lastSentAtMs: Long, nowMs: Long, body: String, banned: Boolean): Boolean {
        if (banned) return false
        val trimmed = body.trim()
        if (trimmed.isEmpty() || trimmed.length > 300) return false
        return slowModeRemainingMs(slowModeSeconds, lastSentAtMs, nowMs) == 0L
    }

    fun pollPercents(counts: IntArray): IntArray {
        val total = counts.sum()
        if (total <= 0) return IntArray(counts.size)
        val raw = counts.map { it * 100.0 / total }
        val floors = raw.map { it.toInt() }.toIntArray()
        var leftover = 100 - floors.sum()
        val order = raw.mapIndexed { i, v -> i to (v - floors[i]) }.sortedByDescending { it.second }
        var i = 0
        while (leftover > 0 && order.isNotEmpty()) {
            floors[order[i % order.size].first]++
            leftover--
            i++
        }
        return floors
    }

    fun validPoll(question: String, options: List<String>): Boolean {
        val q = question.trim()
        val opts = options.map { it.trim() }.filter { it.isNotEmpty() }
        return q.isNotEmpty() && q.length <= 140 && opts.size in 2..4 && opts.distinct().size == opts.size
    }

    fun approvedGuests(guests: List<LiveGuest>) = guests.filter { it.status == LiveGuestStatus.Approved }.take(LiveStageLogic.GUESTS)

    fun requestedGuests(guests: List<LiveGuest>) = guests.filter { it.status == LiveGuestStatus.Requested }

    fun mergeMessages(existing: List<LiveMessage>, incoming: List<LiveMessage>): List<LiveMessage> {
        val map = LinkedHashMap<String, LiveMessage>()
        fun keyOf(msg: LiveMessage, index: Int): String =
            msg.id.ifBlank { "msg-$index-${msg.userId}-${msg.createdAt}-${msg.body.hashCode()}" }
        existing.forEachIndexed { index, msg -> map[keyOf(msg, index)] = msg }
        incoming.forEachIndexed { index, msg ->
            val key = if (msg.id.isNotBlank()) msg.id else keyOf(msg, existing.size + index)
            map[key] = msg
        }
        return map.values.sortedBy { it.createdAt }.takeLast(MAX_MESSAGES)
    }

    fun reduce(state: LiveRoomUi, event: LiveRoomEvent): LiveRoomUi = when (event) {
        is LiveRoomEvent.Stream -> state.copy(
            stream = event.value,
            ended = !event.value.live,
            banned = state.banned
        )
        is LiveRoomEvent.Feed -> {
            val feed = event.value
            state.copy(
                stream = feed.doc?.stream ?: state.stream, ended = state.ended || feed.doc?.stream?.live == false,
                banned = state.banned || feed.me.banned || feed.refusal != null,
                messages = feed.messages, guests = feed.asking + feed.doc?.stage.orEmpty(),
                poll = feed.doc?.poll, pollCounts = feed.doc?.counts.orEmpty(), myVote = feed.me.vote
            )
        }
        is LiveRoomEvent.Clean -> state.copy(cleanView = event.on)
        is LiveRoomEvent.Camera -> state.copy(cameraOn = event.on)
        is LiveRoomEvent.Mic -> state.copy(micOn = event.on)
        is LiveRoomEvent.Torch -> state.copy(torch = event.on)
        is LiveRoomEvent.Front -> state.copy(frontCamera = event.on)
        is LiveRoomEvent.Quality -> state.copy(quality = event.value)
        is LiveRoomEvent.Link -> state.copy(link = event.value, localPreview = event.localPreview)
        is LiveRoomEvent.EngineSync -> state.copy(
            link = event.link,
            localPreview = event.localPreview,
            quality = event.quality,
            error = event.error,
            keysConfigured = event.keysConfigured
        )
        is LiveRoomEvent.Sent -> state.copy(lastSentAtMs = event.atMs)
        is LiveRoomEvent.Tick -> state.copy(nowMs = event.nowMs)
        is LiveRoomEvent.Follow -> state.copy(followingHost = event.on)
        is LiveRoomEvent.Banner -> state.copy(previewBannerDismissed = event.dismissed)
        is LiveRoomEvent.Ended -> state.copy(ended = true, summary = event.summary)
        is LiveRoomEvent.Fail -> state.copy(error = event.message, link = LiveLinkState.Failed)
        LiveRoomEvent.Banned -> state.copy(banned = true)
    }

    fun summaryOf(stream: LiveStream, messages: Int, nowMs: Long): LiveSummary {
        val start = parseTimeMs(stream.startedAt)
        val end = stream.endedAt?.let { parseTimeMs(it) }?.takeIf { it > 0 } ?: nowMs
        return LiveSummary(
            durationMs = max(0L, end - start),
            peakViewers = max(stream.peakViewers, stream.viewerCount),
            reactions = stream.totalReactions,
            messages = messages,
            endReason = stream.endReason
        )
    }

    fun connectionWords(quality: LiveQuality, reconnecting: Boolean, error: String?): String = when {
        reconnecting -> "Reconnecting"
        !error.isNullOrBlank() -> "Couldn't connect"
        quality == LiveQuality.Poor || quality == LiveQuality.Lost -> "Weak. Move closer to your Wi-Fi, or turn the camera off"
        else -> "Good"
    }

    /** What to weigh up before ending. */
    fun endWords(answered: Int, most: Int, watching: Int): String = when {
        answered > 0 -> "You answered ${if (answered == 1) "1 question" else "$answered questions"} with ${if (most == 1) "1 person" else "$most people"} watching at once."
        watching > 0 -> if (watching == 1) "1 person is with you." else "$watching people are with you."
        else -> "You can keep it open while people arrive."
    }

    /** A line for a live that didn't end the usual way. Null when there is nothing to explain. */
    fun endedBecause(reason: String?, host: Boolean): String? = when (reason) {
        "quiet" -> if (host) "Your phone lost its connection for two minutes, so the live closed." else "The host lost their connection."
        "replaced" -> if (host) "You started another live." else "The host started another live."
        "orbit" -> if (host) "Orbit ended this live. See why, and appeal, in Account standing." else "Orbit ended this live."
        else -> null
    }

    fun qualityFromLiveKit(name: String?): LiveQuality = when (name?.uppercase()) {
        "EXCELLENT" -> LiveQuality.Excellent
        "GOOD" -> LiveQuality.Good
        "POOR" -> LiveQuality.Poor
        "LOST" -> LiveQuality.Lost
        else -> LiveQuality.Unknown
    }

    fun sanitizeTitle(raw: String) = raw.trim().take(80)
    fun sanitizeBody(raw: String) = raw.trim().take(300)

    /**
     * LiveKit Android expects a websocket URL. Dashboard values are often stored as
     * https:// hosts, bare hosts, or values with trailing slashes and whitespace.
     */
    fun normalizeLiveKitUrl(raw: String?): String {
        var value = raw?.trim().orEmpty()
        if (value.isEmpty()) return ""
        while (value.endsWith("/")) value = value.dropLast(1).trimEnd()
        if (value.isEmpty()) return ""
        val lower = value.lowercase()
        return when {
            lower.startsWith("https://") -> "wss://" + value.substring(8)
            lower.startsWith("http://") -> "ws://" + value.substring(7)
            lower.startsWith("wss://") || lower.startsWith("ws://") -> value
            else -> "wss://$value"
        }
    }

    fun keysMissing(token: LiveToken?): Boolean =
        token == null || !token.configured || token.url.isNullOrBlank() || token.token.isNullOrBlank()

    fun previewBannerKind(
        keysConfigured: Boolean,
        link: LiveLinkState,
        localPreview: Boolean,
        localVideoPresent: Boolean,
        error: String?,
        dismissed: Boolean
    ): LivePreviewBannerKind {
        if (dismissed) return LivePreviewBannerKind.Hidden
        if (link == LiveLinkState.Idle || link == LiveLinkState.Connecting) return LivePreviewBannerKind.Hidden
        if (link == LiveLinkState.Connected && localVideoPresent && !localPreview) {
            return LivePreviewBannerKind.Hidden
        }
        if (link == LiveLinkState.Connected && !localPreview && error.isNullOrBlank()) {
            return LivePreviewBannerKind.Hidden
        }
        if (!keysConfigured) return LivePreviewBannerKind.KeysMissing
        if (!error.isNullOrBlank() ||
            link == LiveLinkState.Failed ||
            link == LiveLinkState.LocalPreview ||
            (link == LiveLinkState.Connected && localPreview)
        ) {
            return LivePreviewBannerKind.ConnectionError
        }
        return LivePreviewBannerKind.Hidden
    }

    fun previewBannerMessage(kind: LivePreviewBannerKind, error: String?): String? = when (kind) {
        LivePreviewBannerKind.Hidden -> null
        LivePreviewBannerKind.KeysMissing ->
            "Live isn't available right now. Only you can see this."
        LivePreviewBannerKind.ConnectionError -> {
            val short = shortenLiveError(error)
            if (short.isBlank()) "Couldn't connect — tap to retry"
            else "Couldn't connect — $short"
        }
    }

    fun shortenLiveError(error: String?, max: Int = 72): String {
        val text = error?.trim()?.replace('\n', ' ')?.replace(Regex("\\s+"), " ").orEmpty()
        if (text.length <= max) return text
        return text.take((max - 1).coerceAtLeast(1)) + "…"
    }

    fun localPreviewWhileConnecting(): Boolean = false

    /** How long to wait before the next try, or null when it is time to stop and show Retry. About two minutes in all. */
    fun reconnectDelayMs(attempt: Int): Long? =
        listOf(500L, 1_000L, 2_000L, 4_000L, 8_000L, 15_000L, 20_000L, 30_000L, 30_000L).getOrNull(attempt)

    /** Why a connection is over for good, or null when the live is worth rejoining. */
    fun finalDropMessage(reason: String): String? = when (reason) {
        "DUPLICATE_IDENTITY" -> "This account opened the live on another phone"
        "PARTICIPANT_REMOVED" -> "You were removed from this live"
        "ROOM_DELETED", "ROOM_CLOSED" -> "This live has ended"
        else -> null
    }

    /** Being offline is not the same as live not being set up, and the screen must not mix them up. */
    fun tokenReply(code: Int, text: String, role: LiveRole): LiveTokenReply {
        val said = Regex("\"error\"\\s*:\\s*\"(.*?)\"").find(text)?.groupValues?.get(1).orEmpty().trimEnd('.')
        return when {
            code in 200..299 -> runCatching { parseToken(text) }.getOrNull()
                ?.let { LiveTokenReply(it) } ?: LiveTokenReply(null, "The live didn't answer", retry = true)
            code == 404 && !said.contains("room", ignoreCase = true) ->
                LiveTokenReply(LiveToken(false, null, null, "", role, listOf("live-token")))
            // An expired sign-in that could not be renewed also comes back as 401, but without the live's own reason.
            code == 0 || (code == 401 && said.isBlank()) -> LiveTokenReply(null, "You're offline", retry = true)
            code == 408 || code == 429 || code >= 500 -> LiveTokenReply(null, "The live is busy", retry = true)
            else -> LiveTokenReply(null, said.ifBlank { "You can't join this live" })
        }
    }

    /** People watching: everyone connected who is not on stage. */
    fun audience(present: Set<String>, onStage: Set<String>): Int = (present - onStage).size

    /** Only what can be in a title or a name. The rest means something else in the address of the question. */
    fun searchWords(typed: String): String = typed.filter { it.isLetterOrDigit() || it in " ._'&-" }.trim().replace(Regex("\\s+"), " ").take(40)

    /** Every word somewhere in the title, the host's name or the kind of live. */
    fun matches(typed: String, vararg places: String): Boolean = searchWords(typed).lowercase().split(' ').all { w -> places.any { w in it.lowercase() } }

    /**
     * The order of lives while swiping. It must not change under the viewer's thumb: a refresh only adds new
     * lives at the end, and one that ended keeps its place.
     */
    fun extendRooms(rooms: List<LiveStream>, fresh: List<LiveStream>): List<LiveStream> {
        val known = rooms.mapTo(HashSet()) { it.id }
        return rooms + fresh.filter { it.live && it.id !in known }
    }
}

internal enum class LivePreviewBannerKind { Hidden, KeysMissing, ConnectionError }
