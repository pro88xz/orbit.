package com.devbangs.orbit

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyFactory
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import kotlin.random.Random

/** Where this person stands in a live, as the server sees it. */
internal data class LiveMe(
    val banned: Boolean = false, val seat: LiveGuestStatus? = null, val seatId: String? = null, val vote: Int? = null,
    val mod: Boolean = false,
    /** When they may comment again, on this phone's clock. [LiveSafetyLogic.WHOLE_LIVE] for the rest of the live. */
    val mutedUntil: Long? = null,
    /** Their own questions that aren't finished yet, and the ones they voted for. */
    val asks: List<LiveMyAsk> = emptyList(), val asked: Set<String> = emptySet(),
    /** What they told the host quietly, in the last two minutes. */
    val nudged: Set<LiveNudge> = emptySet()
)

/** [state] is "waiting", "held" until the host has checked it, or "on" while it is on the screen. */
internal data class LiveMyAsk(val id: String, val text: String, val state: String)

/**
 * The questions in a live. [top] is the start of the line with its words. [order] is the whole line as the first letters
 * of each id, so a phone always knows its own place in it.
 *
 * Two people who blocked each other never receive each other's words, so a question can come without them. [unsaid] are
 * those this phone hasn't seen before and still has to ask about, once.
 */
internal data class LiveLine(val on: LiveAsk? = null, val top: List<LiveAsk> = emptyList(), val order: List<String> = emptyList(), val unsaid: Set<String> = emptySet()) {
    /** 1 is next, 0 is not in line. */
    fun place(id: String): Int = order.indexOf(id.take(ORDER_LETTERS)) + 1
    val all: List<LiveAsk> get() = listOfNotNull(on) + top
    /** How it looks once the server has agreed to [what], so a tap shows at once. The real line follows in a moment. */
    fun after(id: String, what: String): LiveLine = when (what) {
        "show" -> top.firstOrNull { it.id == id }?.let { copy(on = it, top = top - it, order = order - id.take(ORDER_LETTERS)) } ?: this
        "done" -> if (on?.id == id) copy(on = null) else this
        "drop" -> copy(on = on?.takeIf { it.id != id }, top = top.filter { it.id != id }, order = order - id.take(ORDER_LETTERS))
        else -> this
    }
    companion object { const val ORDER_LETTERS = 8 }
}

/** The parts of a room that everyone sees, apart from chat. Always whole, so the newest one simply wins. */
internal data class LiveDoc(val stream: LiveStream, val poll: LivePoll?, val counts: List<Int>, val stage: List<LiveGuest>, val line: LiveLine? = null)

/**
 * What this phone knows about a live. The server's clock numbers every change to a room: [seq] for chat and [rev] for
 * the rest. That is how a phone can tell that something is missing, and ask for exactly that. See docs/LIVE.md.
 */
internal data class LiveFeed(
    val seq: Long = NONE, val rev: Long = NONE,
    val doc: LiveDoc? = null,
    /** People asking to come on stage. Only the host is ever sent these. */
    val asking: List<LiveGuest> = emptyList(),
    /** What waits for a yes and who did what. Only the host and moderators are ever sent this. */
    val desk: LiveDesk? = null,
    val deskRev: Long = NONE,
    /** How many people watching asked for something. Only the host is sent this. See [LiveWatchLogic.told]. */
    val nudges: Map<LiveNudge, Int> = emptyMap(),
    /** Friends who watch together with them. Null until they open that themselves. */
    val friends: LiveFriends? = null,
    val messages: List<LiveMessage> = emptyList(),
    val me: LiveMe = LiveMe(),
    /** Proves that a packet came from Orbit. Null until the server has told us. */
    val key: String? = null,
    val everyMs: Long = LiveFeedLogic.CALM_MS,
    /** Questions the server won't say the words of, because of a block. */
    val withheld: Set<String> = emptySet(),
    /** Chat that arrived before what came ahead of it. */
    val parked: List<LiveNews> = emptyList(),
    /** Set when the server won't show this live to this person. */
    val refusal: String? = null
) {
    val behind: Boolean get() = parked.isNotEmpty()
    companion object { const val NONE = -1L }
}

/** One packet from the server. [from] and [to] are the chat ticks it covers. */
internal data class LiveNews(
    val from: Long? = null, val to: Long = 0L, val chat: List<LiveMessage> = emptyList(),
    val rev: Long = LiveFeed.NONE, val doc: LiveDoc? = null, val asking: List<LiveGuest>? = null, val desk: LiveDesk? = null,
    /** Ask the server yourself, within this many milliseconds. */
    val askWithinMs: Long? = null
)

/** The answer to "what did I miss?" */
internal data class LiveCaughtUp(
    val seq: Long, val rev: Long, val reset: Boolean, val chat: List<LiveMessage>, val doc: LiveDoc?, val asking: List<LiveGuest>?,
    val me: LiveMe, val key: String?, val everyMs: Long, val desk: LiveDesk? = null,
    val nudges: Map<LiveNudge, Int>? = null, val friends: LiveFriends? = null
)

internal object LiveFeedLogic {
    /** Packets from the server carry this name. Older apps ignore it. */
    const val TOPIC = "orbit.room"
    const val CALM_MS = 25_000L
    private const val MAX_PARKED = 40

    fun parseDoc(o: JSONObject): LiveDoc = LiveDoc(
        LiveLogic.parseStream(o.getJSONObject("stream")),
        o.optJSONObject("poll")?.let(LiveLogic::parsePoll),
        o.optJSONObject("poll")?.optJSONArray("counts")?.let { a -> List(a.length()) { a.optInt(it) } }.orEmpty(),
        rows(o.optJSONArray("guests"), LiveLogic::parseGuest),
        o.optJSONObject("asks")?.let(::parseLine)
    )

    private fun parseLine(o: JSONObject) = LiveLine(
        o.optJSONObject("on")?.let(::parseAsk), rows(o.optJSONArray("top"), ::parseAsk),
        o.optJSONArray("line")?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty()
    )

    private fun parseAsk(o: JSONObject) = LiveAsk(o.getString("id"), o.optString("user_id"), o.optString("handle"), o.optString("body"), o.optInt("votes"), hush = o.optBoolean("hush"))

    /** Fills in the words of questions that came without them, from what this phone already knows. */
    fun mend(line: LiveLine?, before: LiveLine?, withheld: Set<String>): LiveLine? {
        if (line == null || line.all.none { it.hush }) return line
        val known = before?.all.orEmpty().associateBy { it.id }
        fun fill(a: LiveAsk): LiveAsk? = if (a.hush) known[a.id]?.copy(votes = a.votes) else a
        return line.copy(
            on = line.on?.let(::fill), top = line.top.mapNotNull(::fill),
            unsaid = line.all.filter { it.hush && it.id !in known && it.id !in withheld }.mapTo(HashSet()) { it.id }
        )
    }

    private fun <T> rows(a: JSONArray?, parse: (JSONObject) -> T): List<T> =
        if (a == null) emptyList() else List(a.length()) { i -> runCatching { a.optJSONObject(i)?.let(parse) }.getOrNull() }.filterNotNull()

    fun parseAnswer(text: String, now: Long = System.currentTimeMillis()): LiveCaughtUp {
        val o = JSONObject(text)
        val me = o.optJSONObject("me") ?: JSONObject()
        return LiveCaughtUp(
            seq = o.optLong("seq"), rev = o.optLong("rev"), reset = o.optBoolean("reset"),
            chat = rows(o.optJSONArray("chat"), LiveLogic::parseMessage),
            doc = o.optJSONObject("room")?.let(::parseDoc),
            asking = o.optJSONArray("asking")?.let { rows(it, LiveLogic::parseGuest) },
            me = LiveMe(
                me.optBoolean("banned"), me.optString("seat").takeIf { it.isNotBlank() }?.let(LiveGuestStatus::parse),
                me.optString("seat_id").takeIf { it.isNotBlank() }, if (me.has("vote")) me.optInt("vote") else null,
                me.optBoolean("mod"), if (me.has("muted")) LiveSafetyLogic.until(me.optLong("muted"), now) else null,
                rows(me.optJSONArray("asks")) { LiveMyAsk(it.getString("id"), it.optString("body"), it.optString("state")) },
                me.optJSONArray("asked")?.let { a -> List(a.length()) { a.optString(it) }.toSet() }.orEmpty(),
                me.optJSONArray("nudged")?.let { a -> List(a.length()) { LiveNudge.parse(a.optString(it)) }.filterNotNull().toSet() }.orEmpty()
            ),
            key = o.optString("key").takeIf { it.isNotBlank() },
            // The server sets the pace. Bounded, so a mistake there can't turn every phone into a flood.
            everyMs = o.optLong("every", CALM_MS).coerceIn(2_000L, 120_000L),
            desk = o.optJSONObject("desk")?.let { LiveSafetyLogic.parseDesk(it, now) }, nudges = LiveWatchLogic.parse(o.optJSONObject("nudges")),
            friends = LiveTogetherLogic.parse(o.optJSONObject("friends"), o.optJSONObject("room")?.optJSONObject("stream")?.optString("id").orEmpty())
        )
    }

    /** Null when it is about another live, or broken. */
    fun parseNews(streamId: String, body: String): LiveNews? = runCatching {
        val o = JSONObject(body)
        if (o.optString("r") != streamId) return null
        LiveNews(
            from = if (o.has("f")) o.getLong("f") else null, to = o.optLong("t"), chat = rows(o.optJSONArray("c"), LiveLogic::parseMessage),
            rev = o.optLong("v", LiveFeed.NONE), doc = o.optJSONObject("d")?.let(::parseDoc),
            asking = o.optJSONArray("a")?.let { rows(it, LiveLogic::parseGuest) },
            desk = o.optJSONObject("g")?.let { LiveSafetyLogic.parseDesk(it, System.currentTimeMillis()) },
            askWithinMs = if (o.has("p")) o.optLong("p").coerceIn(0L, 10_000L) else null
        )
    }.getOrNull()

    /** The server's own answer. It is never older than what it was asked about, but a packet may have overtaken it. */
    fun caughtUp(feed: LiveFeed, answer: LiveCaughtUp): LiveFeed {
        if (answer.me.banned) return LiveFeed(me = answer.me, key = feed.key)
        val newer = answer.doc != null && answer.rev >= feed.rev
        // No desk in the answer means this person has no say here, or not any more.
        val desk = answer.desk == null || answer.rev >= feed.deskRev
        // Asked for, and still not told: it is from someone they blocked, or who blocked them.
        val unsaid = feed.doc?.line?.unsaid.orEmpty()
        val withheld = if (answer.doc == null || unsaid.isEmpty()) feed.withheld else feed.withheld + (unsaid - answer.doc.line?.all.orEmpty().mapTo(HashSet()) { it.id })
        return settle(
            feed.copy(
                seq = if (answer.reset) answer.seq else maxOf(feed.seq, answer.seq),
                rev = if (newer) answer.rev else feed.rev, doc = if (newer) answer.doc else feed.doc, withheld = withheld,
                asking = answer.asking ?: feed.asking, nudges = answer.nudges.orEmpty(), friends = answer.friends,
                desk = if (desk) answer.desk else feed.desk, deskRev = if (answer.desk == null) LiveFeed.NONE else if (desk) answer.rev else feed.deskRev,
                messages = mix(if (answer.reset) emptyList() else feed.messages, answer.chat),
                me = answer.me, key = answer.key ?: feed.key, everyMs = answer.everyMs, refusal = null
            )
        )
    }

    fun heard(feed: LiveFeed, news: LiveNews): LiveFeed {
        var next = feed
        if (news.doc != null && news.rev > feed.rev) {
            // A new poll is one this person hasn't answered yet.
            val same = news.doc.poll?.id == feed.doc?.poll?.id
            next = next.copy(rev = news.rev, doc = news.doc.copy(line = mend(news.doc.line, feed.doc?.line, feed.withheld)), me = if (same) feed.me else feed.me.copy(vote = null))
        }
        if (news.asking != null) next = next.copy(asking = news.asking)
        if (news.desk != null && news.rev >= feed.deskRev) next = next.copy(desk = news.desk, deskRev = news.rev)
        if (news.from != null) next = settle(next.copy(parked = (next.parked + news).takeLast(MAX_PARKED)))
        return next
    }

    /** Plays parked chat for as long as each packet joins on to what is already here. */
    private fun settle(feed: LiveFeed): LiveFeed {
        // Before the first answer there is nothing to join on to.
        if (feed.seq == LiveFeed.NONE) return feed
        var next = feed
        while (true) {
            val packet = next.parked.filter { it.from!! <= next.seq }.minByOrNull { it.from!! } ?: return next
            val rest = next.parked - packet
            next = if (packet.to <= next.seq) next.copy(parked = rest)
            else next.copy(seq = packet.to, messages = mix(next.messages, packet.chat), parked = rest)
        }
    }

    /** Adds what is new and drops what was taken down. */
    fun mix(have: List<LiveMessage>, more: List<LiveMessage>): List<LiveMessage> {
        if (more.isEmpty()) return have
        val gone = more.filterNot { it.shown }.mapTo(HashSet()) { it.id }
        return LiveLogic.mergeMessages(have.filterNot { it.id in gone }, more.filter { it.shown })
    }

    /** How long to wait after the [misses]th try in a row that got no answer. */
    fun retryMs(misses: Int): Long = longArrayOf(1_500, 3_000, 6_000, 12_000).getOrElse(misses - 1) { 20_000 }
}

/**
 * Opens packets that Orbit's server signed. Anyone in a live can send packets into it from a changed app, and the
 * streaming library can't always say who a packet came from, so only the signature counts.
 */
internal object LiveSeal {
    private var known: Pair<String, PublicKey>? = null

    @Synchronized
    private fun keyOf(text: String): PublicKey {
        known?.let { (from, key) -> if (from == text) return key }
        return KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Session.decodeBase64Url(text))).also { known = text to it }
    }

    /** What the packet says, or null when it wasn't signed by us. */
    fun open(key: String, packet: ByteArray): String? = runCatching {
        val o = JSONObject(String(packet, Charsets.UTF_8))
        val body = o.getString("b")
        val good = Signature.getInstance("SHA256withECDSA").run {
            initVerify(keyOf(key)); update(body.toByteArray(Charsets.UTF_8)); verify(Session.decodeBase64Url(o.getString("s")))
        }
        body.takeIf { good }
    }.getOrNull()
}

/** What the server should know about this phone when it asks. */
internal data class LiveAskFrom(val seq: Long?, val rev: Long?, val onAir: Boolean, val present: Int?)

/** This phone's side of the room right now. [connected] is the streaming connection, which is how news arrives. */
internal data class LiveSituation(val connected: Boolean, val onAir: Boolean = false, val present: Int? = null)

/**
 * Keeps [feed] up to date. News comes by itself over the streaming connection. This asks the server only on arrival,
 * now and then in case something got lost, and whenever a packet shows that something did.
 */
internal class LiveFollower(
    private val streamId: String,
    private val ask: suspend (LiveAskFrom) -> Answer<LiveCaughtUp>,
    private val now: () -> Long = System::currentTimeMillis,
    private val random: (Long) -> Long = { if (it <= 0) 0L else Random.nextLong(it) }
) {
    private val _feed = MutableStateFlow(LiveFeed())
    val feed: StateFlow<LiveFeed> = _feed

    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var askAt = 0L
    private var askedAt = 0L

    /** Asks within [ms], or sooner if that was already due. A little chance keeps a whole room from asking at once. */
    fun soon(ms: Long = 0L) {
        val at = maxOf(now() + if (ms > 0) random(ms) else 0L, askedAt + MIN_GAP_MS)
        if (at < askAt) {
            askAt = at
            wake.trySend(Unit)
        }
    }

    /** Something this phone did itself and the server has agreed to. */
    fun mine(change: (LiveFeed) -> LiveFeed) = _feed.update(change)

    suspend fun heard(packet: ByteArray) {
        // Without the key nothing can be checked, so nothing is believed.
        val key = _feed.value.key ?: return soon(400)
        val body = withContext(Dispatchers.Default) { LiveSeal.open(key, packet) } ?: return
        take(LiveFeedLogic.parseNews(streamId, body) ?: return)
    }

    fun take(news: LiveNews) {
        _feed.update { LiveFeedLogic.heard(it, news) }
        news.askWithinMs?.let(::soon)
        // Packets can overtake each other, so give the missing one a moment.
        if (_feed.value.behind) soon(1_200)
        if (!_feed.value.doc?.line?.unsaid.isNullOrEmpty()) soon(1_500)
    }

    /** Runs until the live is over or closed to this person. */
    suspend fun run(situation: () -> LiveSituation) {
        var misses = 0
        while (true) {
            askedAt = now()
            askAt = Long.MAX_VALUE
            val s = situation()
            val have = _feed.value
            val answer = try {
                // Words that are missing only come with the whole room.
                ask(LiveAskFrom(have.seq.takeIf { it >= 0 }, have.rev.takeIf { it >= 0 && have.doc?.line?.unsaid.isNullOrEmpty() }, s.onAir, s.present))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Answer(null)
            }
            val got = answer.got
            when {
                got != null -> {
                    misses = 0
                    _feed.update { LiveFeedLogic.caughtUp(it, got) }
                    if (got.me.banned || _feed.value.doc?.stream?.live == false) return
                }
                answer.refusal != null -> {
                    _feed.update { it.copy(refusal = answer.refusal) }
                    return
                }
                else -> misses++
            }
            val rest = when {
                misses > 0 -> LiveFeedLogic.retryMs(misses)
                // No streaming connection means no news, so ask the way Orbit used to until it is back.
                !situation().connected -> minOf(_feed.value.everyMs, ALONE_MS)
                else -> _feed.value.everyMs
            }
            // A tenth either way, so phones that arrived together drift apart.
            askAt = minOf(askAt, askedAt + rest * 9 / 10 + random(rest / 5))
            while (true) {
                val left = askAt - now()
                if (left <= 0) break
                withTimeoutOrNull(left) { wake.receive() }
            }
        }
    }

    private companion object {
        const val MIN_GAP_MS = 1_000L
        const val ALONE_MS = 4_000L
    }
}
