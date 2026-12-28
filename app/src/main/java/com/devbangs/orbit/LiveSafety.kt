package com.devbangs.orbit

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** What someone may do in a live. The server decides. This only says which buttons are worth showing. */
internal enum class LivePower { None, Mod, Host }

internal data class LivePerson(val userId: String, val handle: String)
/** A comment that waits for a yes. [word] is the one it was held for. */
internal data class LiveHeld(val id: String, val userId: String, val handle: String, val body: String, val word: String)
internal data class LiveMuted(val userId: String, val handle: String, val until: Long)
/** One thing somebody did, for the record. */
internal data class LiveDeed(val id: Long, val by: String, val what: String, val who: String, val words: String, val amount: Int?, val at: String)

/** What the host and moderators of a live share, and nobody else is sent. */
internal data class LiveDesk(
    val held: List<LiveHeld> = emptyList(), val heldCount: Int = 0, val muted: List<LiveMuted> = emptyList(),
    val removed: List<LivePerson> = emptyList(), val mods: List<LivePerson> = emptyList(), val log: List<LiveDeed> = emptyList(),
    /** Questions that wait for a yes. */
    val asks: List<LiveHeld> = emptyList()
) {
    /** Everything that waits, comments and questions. */
    val waiting: Int get() = heldCount + asks.size
    fun mutedUntil(userId: String, now: Long): Long? = muted.firstOrNull { it.userId == userId && it.until > now }?.until
    fun without(messageId: String) = if (held.none { it.id == messageId }) this else copy(held = held.filter { it.id != messageId }, heldCount = (heldCount - 1).coerceAtLeast(0))
    fun withoutAsk(id: String) = copy(asks = asks.filter { it.id != id })
}

/** What a host set up once for all their lives. */
internal data class LiveRules(val words: List<String> = emptyList(), val mods: List<LivePerson> = emptyList())

internal object LiveSafetyLogic {
    const val WHOLE_LIVE = Long.MAX_VALUE
    const val MAX_WORDS = 200
    const val MAX_MODS = 30

    /** How long a mute can last, in minutes. Null is the rest of the live. */
    val MUTES: List<Pair<Int?, String>> = listOf(1 to "1 min", 5 to "5 min", 30 to "30 min", null to "This live")

    fun until(ms: Long, now: Long): Long = if (ms < 0) WHOLE_LIVE else now + ms

    private fun <T> JSONObject.each(name: String, read: (JSONObject) -> T): List<T> =
        optJSONArray(name)?.let { a: JSONArray -> List(a.length()) { a.optJSONObject(it) }.filterNotNull().map(read) }.orEmpty()

    private fun held(o: JSONObject) = LiveHeld(o.optString("id"), o.optString("user_id"), o.optString("handle"), o.optString("body"), o.optString("word").takeIf { it != "null" }.orEmpty())

    private fun person(o: JSONObject) = LivePerson(o.optString("user_id"), o.optString("handle"))

    fun parseDesk(o: JSONObject, now: Long) = LiveDesk(
        held = o.each("held", ::held), asks = o.each("asks", ::held),
        heldCount = o.optInt("held_count"),
        muted = o.each("muted") { LiveMuted(it.optString("user_id"), it.optString("handle"), if (it.isNull("ms")) WHOLE_LIVE else until(it.optLong("ms"), now)) },
        removed = o.each("removed", ::person), mods = o.each("mods", ::person),
        log = o.each("log") {
            LiveDeed(it.optLong("id"), it.optString("by"), it.optString("what"), it.optString("who"), it.optString("words"), if (it.has("amount")) it.optInt("amount") else null, it.optString("at"))
        }
    )

    fun parseRules(text: String): LiveRules = JSONObject(text).let { o ->
        LiveRules(o.optJSONArray("words")?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty(), o.each("mods", ::person))
    }

    /** "4:32", or "1:04:32". */
    fun clock(ms: Long): String {
        val s = (ms.coerceAtLeast(0) + 999) / 1000
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }

    /** Why this person can't comment right now, or null when they can. Host and moderators are never stopped by "off". */
    fun silence(me: LiveMe, power: LivePower, commentsOn: Boolean, now: Long): String? = when {
        power == LivePower.Host -> null
        me.mutedUntil == WHOLE_LIVE -> "You can't comment in this live"
        me.mutedUntil != null && me.mutedUntil > now -> "You can comment in ${clock(me.mutedUntil - now)}"
        !commentsOn && power == LivePower.None -> "Comments are off"
        else -> null
    }

    /** Whether [power] may act on someone. A moderator can't touch the host or another moderator, and nobody acts on themselves. */
    fun canActOn(power: LivePower, userId: String, me: String?, hostId: String, desk: LiveDesk?): Boolean = when (power) {
        LivePower.None -> false
        LivePower.Host -> userId != me
        LivePower.Mod -> userId != me && userId != hostId && desk?.mods.orEmpty().none { it.userId == userId }
    }

    fun deed(d: LiveDeed): String {
        val by = if (d.by.isBlank()) "Someone who left Orbit" else "${d.by}"
        val who = if (d.who.isBlank()) "someone" else "${d.who}"
        val quote = if (d.words.isBlank()) "" else ": \u201C${d.words}\u201D"
        return by + " " + when (d.what) {
            "let_through" -> "let $who's comment through$quote"
            "turned_down" -> "turned down $who's comment$quote"
            "took_down" -> "took down $who's comment$quote"
            "ask_let" -> "let $who's question through$quote"
            "ask_no" -> "turned down $who's question$quote"
            "ask_down" -> "took down $who's question$quote"
            "mute" -> "muted $who " + when (d.amount) { null -> "for the rest of the live"; 1 -> "for 1 minute"; else -> "for ${d.amount} minutes" }
            "unmute" -> "let $who comment again"
            "remove" -> "removed $who"
            "let_back" -> "let $who back in"
            "slow" -> if ((d.amount ?: 0) == 0) "turned slow mode off" else "set slow mode to ${d.amount} seconds"
            "comments_on" -> "turned comments on"
            "comments_off" -> "turned comments off"
            "mod_on" -> "made $who a moderator"
            "mod_off" -> if (d.by == d.who) "stopped moderating" else "took $who off the moderators"
            else -> "changed something"
        }
    }
}

internal object LiveSafetyApi {
    private suspend fun act(c: Context, name: String, body: JSONObject): String? = withContext(Dispatchers.IO) { TrustApi.problem(LiveRepository.authed(c, name, body)) }

    private suspend fun rules(c: Context, name: String, body: JSONObject): Answer<LiveRules> = withContext(Dispatchers.IO) {
        val reply = LiveRepository.authed(c, name, body)
        val got = if (reply.first in 200..299) runCatching { LiveSafetyLogic.parseRules(reply.second) }.getOrNull() else null
        Answer(got, if (got == null) TrustApi.problem(reply) else null)
    }

    suspend fun judge(c: Context, message: String, show: Boolean) = act(c, "live_judge", JSONObject().put("p_message", message).put("p_show", show))
    suspend fun mute(c: Context, stream: String, user: String, minutes: Int?) =
        act(c, "live_mute", JSONObject().put("p_stream", stream).put("p_user", user).put("p_minutes", minutes ?: JSONObject.NULL))
    suspend fun remove(c: Context, stream: String, user: String, on: Boolean) = act(c, "live_remove", JSONObject().put("p_stream", stream).put("p_user", user).put("p_on", on))
    suspend fun slow(c: Context, stream: String, seconds: Int) = act(c, "live_room_set", JSONObject().put("p_stream", stream).put("p_slow", seconds))
    suspend fun comments(c: Context, stream: String, on: Boolean) = act(c, "live_room_set", JSONObject().put("p_stream", stream).put("p_comments", if (on) "everyone" else "none"))
    suspend fun stopHelping(c: Context, stream: String) = act(c, "live_stop_helping", JSONObject().put("p_stream", stream))

    suspend fun rules(c: Context) = rules(c, "my_live_rules", JSONObject())
    suspend fun word(c: Context, word: String, on: Boolean) = rules(c, "live_word", JSONObject().put("p_word", word).put("p_on", on))
    suspend fun mod(c: Context, handle: String, on: Boolean) = rules(c, "live_mod", JSONObject().put("p_handle", handle).put("p_on", on))
}

/**
 * What the buttons in a live's safety panels do. The server checks each one again and writes it down. The panel changes
 * once the server has said yes, and the server's own version of it follows in a moment.
 */
internal class LiveSafetyActions(private val context: Context, private val scope: CoroutineScope, private val stream: String, private val follower: LiveFollower) {
    private fun run(done: String?, call: suspend () -> String?, then: (LiveFeed) -> LiveFeed = { it }) {
        scope.launch {
            val problem = call()
            if (problem == null) follower.mine(then)
            (problem ?: done)?.let { Notice.show(it) }
        }
    }

    private fun desk(change: (LiveDesk) -> LiveDesk): (LiveFeed) -> LiveFeed = { it.copy(desk = it.desk?.let(change)) }

    fun letThrough(id: String) = run(null, { LiveSafetyApi.judge(context, id, true) }, desk { it.without(id) })
    fun turnDown(id: String) = run(null, { LiveSafetyApi.judge(context, id, false) }, desk { it.without(id) })
    fun takeDown(id: String) = run("Comment taken down", { LiveSafetyApi.judge(context, id, false) }) { feed -> feed.copy(messages = feed.messages.filter { it.id != id }, desk = feed.desk?.without(id)) }

    fun letAsk(id: String) = run(null, { LiveQuestionsApi.set(context, id, "let") }, desk { it.withoutAsk(id) })
    fun dropAsk(id: String) = run(null, { LiveQuestionsApi.set(context, id, "drop") }) { feed -> feed.copy(desk = feed.desk?.withoutAsk(id), doc = feed.doc?.let { it.copy(line = it.line?.after(id, "drop")) }, me = feed.me.copy(asks = feed.me.asks.filter { it.id != id })) }

    fun mute(who: LivePerson, minutes: Int?) = run(
        "${who.handle} can't comment " + if (minutes == null) "in this live" else if (minutes == 1) "for a minute" else "for $minutes minutes",
        { LiveSafetyApi.mute(context, stream, who.userId, minutes) },
        desk { d -> d.copy(muted = d.muted.filter { it.userId != who.userId } + LiveMuted(who.userId, who.handle, LiveSafetyLogic.until(minutes?.times(60_000L) ?: -1L, System.currentTimeMillis()))) }
    )
    fun unmute(who: LivePerson) = run("${who.handle} can comment again", { LiveSafetyApi.mute(context, stream, who.userId, 0) }, desk { d -> d.copy(muted = d.muted.filter { it.userId != who.userId }) })

    fun remove(who: LivePerson) = run("${who.handle} was removed", { LiveSafetyApi.remove(context, stream, who.userId, true) }, desk { d -> d.copy(removed = d.removed.filter { it.userId != who.userId } + who) })
    fun letBack(who: LivePerson) = run("${who.handle} can come back in", { LiveSafetyApi.remove(context, stream, who.userId, false) }, desk { d -> d.copy(removed = d.removed.filter { it.userId != who.userId }) })

    fun moderator(who: LivePerson, on: Boolean) = run(
        if (on) "${who.handle} is a moderator now, here and in your next lives" else "${who.handle} is no longer a moderator",
        { LiveSafetyApi.mod(context, who.handle, on).let { if (it.got != null) null else it.refusal ?: "Something went wrong. Try again." } },
        desk { d -> d.copy(mods = d.mods.filter { it.userId != who.userId } + listOf(who).filter { on }) }
    )

    fun slow(seconds: Int) = run(null, { LiveSafetyApi.slow(context, stream, seconds) }) { f -> f.copy(doc = f.doc?.let { it.copy(stream = it.stream.copy(slowModeSeconds = seconds)) }) }
    fun comments(on: Boolean) = run(null, { LiveSafetyApi.comments(context, stream, on) }) { f -> f.copy(doc = f.doc?.let { it.copy(stream = it.stream.copy(commentsOn = on)) }) }
    fun stopHelping() = run(null, { LiveSafetyApi.stopHelping(context, stream) }) { it.copy(desk = null, me = it.me.copy(mod = false)) }
}
