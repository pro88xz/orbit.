package com.devbangs.orbit

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Written by Orbit itself: a decision about your account, or an answer to your report. */
internal val OrbitNotice.fromOrbit: Boolean get() = kind == "penalty" || kind == "report" || kind == "age" || kind == "launch"

internal data class NoticeSection(val title: String, val notices: List<OrbitNotice>)

/** The same thing done by several people about one video, told once. */
internal data class NoticeGroup(val first: OrbitNotice, val others: List<OrbitNotice>) {
    val unread: Boolean get() = first.unread || others.any { it.unread }
    val who: String get() = when (others.size) {
        0 -> first.actorHandle
        1 -> "${first.actorHandle} and ${others[0].actorHandle}"
        else -> "${first.actorHandle} and ${others.size} others"
    }
}

/** What to show under Notifications. */
internal enum class NoticeFilter(val label: String, private val kinds: Set<String>) {
    All("All", emptySet()), Likes("Likes", setOf("like", "comment_like", "save")), Comments("Comments", setOf("comment")), Followers("Followers", setOf("follow", "follow_accepted"));

    fun keeps(n: OrbitNotice) = kinds.isEmpty() || n.kind in kinds
}

internal object InboxLogic {
    /** Everything that belongs under Notifications: no messages, newest first, and nobody's tap shown twice. */
    fun activity(notices: List<OrbitNotice>, followers: List<OrbitNotice>): List<OrbitNotice> {
        // If the server starts sending follows itself, its rows win over the ones built on the phone.
        val told = notices.filter { it.kind == "follow" }.mapTo(HashSet()) { it.actorHandle.lowercase() }
        return (notices.filter { it.kind != "message" && it.kind != "follow_request" } + followers.filter { it.actorHandle.lowercase() !in told })
            .sortedByDescending { LiveLogic.parseTimeMs(it.createdAt) }
            // Liking, unliking and liking again is one like. Every comment is its own.
            .distinctBy { if (it.kind == "comment" || it.fromOrbit) it.id else "${it.kind}|${it.actorHandle}|${it.postId ?: it.body}" }
    }

    /** Likes and saves of one video are told together. Comments say different things, so each is its own. */
    fun together(notices: List<OrbitNotice>): List<NoticeGroup> =
        notices.groupBy { if ((it.kind == "like" || it.kind == "save") && it.postId != null) "${it.kind}|${it.postId}" else it.id }
            .values.map { NoticeGroup(it.first(), it.drop(1)) }

    fun phrase(n: OrbitNotice): String = when (n.kind) {
        "like" -> "liked your video"
        "comment" -> "commented: ${n.body.replace(Regex("\\s+"), " ").trim()}"
        "comment_like" -> "liked your comment"
        "save" -> "saved your video"
        "follow" -> "followed you"
        "follow_accepted" -> "accepted your follow request"
        "penalty", "report", "age", "launch" -> n.body.trim()
        else -> n.body.trim().replaceFirstChar { it.lowercase() }
    }

    private fun day(ms: Long, zone: TimeZone): Calendar = Calendar.getInstance(zone).apply {
        timeInMillis = ms
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }

    /** Whole calendar days between then and now, counted by midnights and not by 24 hours. */
    fun daysAgo(ms: Long, now: Long, zone: TimeZone = TimeZone.getDefault()): Int =
        Math.round((day(now, zone).timeInMillis - day(ms, zone).timeInMillis) / 86_400_000.0).toInt().coerceAtLeast(0)

    fun sections(notices: List<OrbitNotice>, now: Long, zone: TimeZone = TimeZone.getDefault()): List<NoticeSection> =
        notices.groupBy {
            when (daysAgo(LiveLogic.parseTimeMs(it.createdAt), now, zone)) {
                0 -> "Today"
                1 -> "Yesterday"
                in 2..6 -> "This week"
                else -> "Earlier"
            }
        }.map { NoticeSection(it.key, it.value) }

    private fun format(pattern: String, ms: Long, zone: TimeZone, locale: Locale) =
        SimpleDateFormat(pattern, locale).apply { timeZone = zone }.format(Date(ms))

    /** Under a day heading the clock is enough. Further back it needs the day. */
    fun noticeTime(raw: String, now: Long, zone: TimeZone = TimeZone.getDefault(), locale: Locale = Locale.getDefault()): String {
        val ms = LiveLogic.parseTimeMs(raw)
        if (ms <= 0L) return ""
        return when (daysAgo(ms, now, zone)) {
            0, 1 -> format("HH:mm", ms, zone, locale)
            in 2..6 -> format("EEE HH:mm", ms, zone, locale)
            else -> format("d MMM", ms, zone, locale)
        }
    }

    fun threadTime(raw: String, now: Long, zone: TimeZone = TimeZone.getDefault(), locale: Locale = Locale.getDefault()): String {
        val ms = LiveLogic.parseTimeMs(raw)
        if (ms <= 0L) return ""
        val ago = now - ms
        return when (daysAgo(ms, now, zone)) {
            0 -> when {
                ago < 60_000L -> "now"
                ago < 3_600_000L -> "${ago / 60_000L}m"
                else -> format("HH:mm", ms, zone, locale)
            }
            1 -> "Yesterday"
            in 2..6 -> format("EEE", ms, zone, locale)
            else -> format("d MMM", ms, zone, locale)
        }
    }

    /** Friends you talk to most recently come first, then everyone else in the order they arrived. */
    fun friendsFirst(friends: List<SocialPerson>, threads: List<ConversationPreview>): List<SocialPerson> {
        val order = threads.withIndex().associate { (i, t) -> t.otherHandle.lowercase() to i }
        return friends.filter { it.username.isNotBlank() }.distinctBy { it.username.lowercase() }
            .sortedBy { order[it.username.lowercase()] ?: Int.MAX_VALUE }
    }

    /** Two messages from the same person within five minutes belong together. */
    fun sameTurn(a: ChatMessage, b: ChatMessage): Boolean =
        a.mine == b.mine && kotlin.math.abs(LiveLogic.parseTimeMs(b.createdAt) - LiveLogic.parseTimeMs(a.createdAt)) < 300_000L

    fun search(threads: List<ConversationPreview>, query: String): List<ConversationPreview> {
        val q = query.trim().removePrefix("@")
        return if (q.isEmpty()) threads else threads.filter { it.otherHandle.contains(q, true) || it.preview.contains(q, true) }
    }
}

/** The last Inbox seen, so coming back to the tab or losing signal doesn't start from nothing. */
internal object InboxCache {
    private var owner: String? = null
    var notices: List<OrbitNotice>? = null
        private set
    var threads: List<ConversationPreview>? = null
        private set

    /** Another account on the same phone must never see what the last one left here. */
    fun open(userId: String?) {
        if (owner == userId) return
        owner = userId; notices = null; threads = null
    }

    fun keep(userId: String?, notices: List<OrbitNotice>?, threads: List<ConversationPreview>?) {
        open(userId)
        notices?.let { this.notices = it }
        threads?.let { this.threads = it }
    }
}
