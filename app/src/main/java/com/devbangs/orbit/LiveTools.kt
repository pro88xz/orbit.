package com.devbangs.orbit

import org.json.JSONArray
import org.json.JSONObject

/** A tool a host can use while live. Each live type offers the ones that suit it, see [LiveToolLogic.toolsFor]. */
internal enum class LiveTool(val label: String, val hint: String) {
    Screen("Share screen", "Show your game or app"),
    Score("Scoreboard", "Wins and losses"),
    Questions("Questions", "Viewers ask, you answer"),
    Requests("Requests", "Viewers ask for songs or ideas"),
    Song("Now playing", "Show the song"),
    Progress("Progress", "Show how far along you are"),
    Goal("Goal", "Something to reach together"),
    Timer("Timer", "Count down to a moment"),
    Card("On screen", "Pin words to the live"),
    Poll("Poll", "Let viewers choose")
}

internal enum class LiveGoalKind(val label: String) { Sparks("Sparks"), Viewers("Viewers"), Count("My own count") }

/** [start] is where the count stood when the goal was set, so a sparks goal starts at zero. */
internal data class LiveGoal(val title: String, val kind: LiveGoalKind, val target: Int, val start: Int = 0, val count: Int = 0)

/** Runs down to [endsAtMs] on this phone's clock, or stands still at [pausedMs]. */
internal data class LiveTimer(val label: String, val endsAtMs: Long, val pausedMs: Long? = null) {
    fun leftMs(now: Long): Long = (pausedMs ?: (endsAtMs - now)).coerceAtLeast(0L)
}

internal data class LiveScore(val wins: Int = 0, val losses: Int = 0)
internal data class LiveSong(val title: String, val artist: String)
internal data class LiveProgress(val label: String, val done: Int, val total: Int)

/** One question or request from a viewer. [voters] stays on the host's phone; viewers get the count. */
internal data class LiveAsk(
    val id: String, val userId: String, val handle: String, val text: String,
    val votes: Int = 0, val voters: Set<String> = emptySet(),
    /** It came without its words, because of someone in the room. See [LiveLine]. */
    val hush: Boolean = false
) {
    /** Older apps send a question through the host's phone, which can't prove who asked. */
    val by: String get() = if (handle.isBlank()) "Someone watching" else "$handle"
}

/** Everything the host has put on the live. The host's phone owns it and sends it to everyone. */
internal data class LiveToolState(
    val rev: Long = 0L,
    val card: String = "",
    val goal: LiveGoal? = null,
    val timer: LiveTimer? = null,
    val score: LiveScore? = null,
    val song: LiveSong? = null,
    val progress: LiveProgress? = null,
    val asksOpen: Boolean = false,
    val asks: List<LiveAsk> = emptyList(),
    val answering: LiveAsk? = null
) {
    val onStage: Boolean
        get() = card.isNotBlank() || goal != null || timer != null || score != null || song != null ||
            progress != null || answering != null
}

internal sealed class LiveToolAction {
    data class Card(val text: String) : LiveToolAction()
    data class Goal(val value: LiveGoal?) : LiveToolAction()
    data class GoalCount(val by: Int) : LiveToolAction()
    data class StartTimer(val label: String, val durationMs: Long) : LiveToolAction()
    data object ToggleTimer : LiveToolAction()
    data object ClearTimer : LiveToolAction()
    data class Score(val value: LiveScore?) : LiveToolAction()
    data class Song(val value: LiveSong?) : LiveToolAction()
    data class Progress(val value: LiveProgress?) : LiveToolAction()
    data class OpenAsks(val open: Boolean) : LiveToolAction()
    data class Ask(val ask: LiveAsk) : LiveToolAction()
    data class Vote(val id: String, val userId: String) : LiveToolAction()
    data class Answer(val id: String) : LiveToolAction()
    data object Answered : LiveToolAction()
    data class RemoveAsk(val id: String) : LiveToolAction()
}

/** What travels between phones in a live. */
internal sealed class LiveSignal {
    data class Tools(val state: LiveToolState) : LiveSignal()
    data class Ask(val id: String, val text: String) : LiveSignal()
    data class Vote(val id: String) : LiveSignal()
    data class Sparks(val count: Int) : LiveSignal()
}

internal object LiveToolLogic {
    const val TOPIC = "orbit.live"
    const val MAX_ASKS = 20
    const val MAX_ASKS_EACH = 3
    const val MAX_TARGET = 1_000_000
    /** The most sparks one message may add, so a changed app cannot flood the count. */
    const val MAX_SPARKS = 20

    fun toolsFor(topic: String): List<LiveTool> = when (topic) {
        "Gaming" -> listOf(LiveTool.Screen, LiveTool.Score, LiveTool.Questions, LiveTool.Goal, LiveTool.Poll, LiveTool.Timer, LiveTool.Card)
        "Music" -> listOf(LiveTool.Song, LiveTool.Requests, LiveTool.Goal, LiveTool.Poll, LiveTool.Timer, LiveTool.Card)
        "Tech" -> listOf(LiveTool.Screen, LiveTool.Questions, LiveTool.Card, LiveTool.Poll, LiveTool.Timer)
        "Q&A" -> listOf(LiveTool.Questions, LiveTool.Card, LiveTool.Poll, LiveTool.Timer, LiveTool.Goal)
        "IRL" -> listOf(LiveTool.Card, LiveTool.Goal, LiveTool.Questions, LiveTool.Poll, LiveTool.Timer)
        "Art" -> listOf(LiveTool.Progress, LiveTool.Requests, LiveTool.Timer, LiveTool.Goal, LiveTool.Poll, LiveTool.Card)
        else -> listOf(LiveTool.Goal, LiveTool.Poll, LiveTool.Questions, LiveTool.Timer, LiveTool.Card)
    }

    /** One line in the studio, so the host knows what a live type gives them before going live. */
    fun pitch(topic: String): String = when (topic) {
        "Gaming" -> "Share your screen, keep score, let viewers pick the next game."
        "Music" -> "Full-range sound, now playing, song requests."
        "Tech" -> "Share your screen and take questions."
        "Q&A" -> "Viewers send questions. Put one on screen and answer it."
        "IRL" -> "Say where you are, set a goal, take questions."
        "Art" -> "Show your progress and take ideas."
        else -> "Goals, polls, questions and a timer."
    }

    /** Every live takes questions. Music and art call them requests. */
    fun asksTool(topic: String): LiveTool =
        toolsFor(topic).firstOrNull { it == LiveTool.Questions || it == LiveTool.Requests } ?: LiveTool.Questions

    /** A live opens with its viewers able to take part, without the host hunting for a switch. */
    fun startState(topic: String): LiveToolState = LiveToolState(
        asksOpen = topic == "Q&A" || topic == "Music",
        score = if (topic == "Gaming") LiveScore() else null
    )

    /** One line, no control characters, no longer than [max]. */
    fun clean(raw: String, max: Int): String =
        raw.replace(Regex("[\\p{Cntrl}\\s]+"), " ").trim().take(max).trim()

    fun reduce(s: LiveToolState, a: LiveToolAction, now: Long): LiveToolState {
        val next = when (a) {
            is LiveToolAction.Card -> s.copy(card = clean(a.text, 80))
            is LiveToolAction.Goal -> s.copy(goal = a.value?.let(::tidyGoal))
            is LiveToolAction.GoalCount -> s.goal?.takeIf { it.kind == LiveGoalKind.Count }
                ?.let { s.copy(goal = it.copy(count = (it.count + a.by).coerceIn(0, MAX_TARGET))) } ?: s
            is LiveToolAction.StartTimer ->
                s.copy(timer = LiveTimer(clean(a.label, 30), now + a.durationMs.coerceIn(1_000L, 6 * 3_600_000L)))
            LiveToolAction.ToggleTimer -> s.timer?.let { t ->
                val left = t.leftMs(now)
                s.copy(timer = if (t.pausedMs == null) t.copy(pausedMs = left) else t.copy(endsAtMs = now + left, pausedMs = null))
            } ?: s
            LiveToolAction.ClearTimer -> s.copy(timer = null)
            is LiveToolAction.Score -> s.copy(score = a.value?.let { LiveScore(it.wins.coerceIn(0, 999), it.losses.coerceIn(0, 999)) })
            is LiveToolAction.Song -> s.copy(
                song = a.value?.let { LiveSong(clean(it.title, 60), clean(it.artist, 40)) }?.takeIf { it.title.isNotEmpty() }
            )
            is LiveToolAction.Progress -> s.copy(progress = a.value?.let(::tidyProgress))
            is LiveToolAction.OpenAsks -> s.copy(asksOpen = a.open)
            is LiveToolAction.Ask -> addAsk(s, a.ask)
            is LiveToolAction.Vote -> s.copy(asks = s.asks.map {
                if (it.id != a.id || a.userId == it.userId || a.userId in it.voters) it
                else it.copy(votes = it.votes + 1, voters = it.voters + a.userId)
            }.sortedByDescending { it.votes })
            is LiveToolAction.Answer -> s.asks.firstOrNull { it.id == a.id }
                ?.let { ask -> s.copy(answering = ask, asks = s.asks.filter { it.id != a.id }) } ?: s
            LiveToolAction.Answered -> s.copy(answering = null)
            is LiveToolAction.RemoveAsk -> s.copy(asks = s.asks.filter { it.id != a.id })
        }
        if (next == s) return s
        // Clock based, so a host who rejoins on a fresh start still counts as newer.
        return next.copy(rev = maxOf(s.rev + 1, now))
    }

    private fun addAsk(s: LiveToolState, ask: LiveAsk): LiveToolState {
        val text = clean(ask.text, 140)
        val full = s.asks.size >= MAX_ASKS || s.asks.count { it.userId == ask.userId } >= MAX_ASKS_EACH
        val repeated = s.asks.any { it.id == ask.id || it.text.equals(text, ignoreCase = true) }
        if (!s.asksOpen || text.isEmpty() || ask.id.isBlank() || full || repeated) return s
        return s.copy(asks = s.asks + ask.copy(id = ask.id.take(40), text = text, handle = clean(ask.handle, 30), votes = 0, voters = emptySet()))
    }

    private fun tidyGoal(g: LiveGoal) = g.copy(title = clean(g.title, 40), target = g.target.coerceIn(1, MAX_TARGET), count = g.count.coerceIn(0, MAX_TARGET))

    private fun tidyProgress(p: LiveProgress): LiveProgress {
        val total = p.total.coerceIn(1, 100)
        return LiveProgress(clean(p.label, 40), p.done.coerceIn(0, total), total)
    }

    fun goalValue(goal: LiveGoal, sparks: Int, viewers: Int): Int = when (goal.kind) {
        LiveGoalKind.Sparks -> (sparks - goal.start).coerceAtLeast(0)
        LiveGoalKind.Viewers -> viewers.coerceAtLeast(0)
        LiveGoalKind.Count -> goal.count
    }

    fun timerLabel(leftMs: Long): String = formatLiveDuration(((leftMs + 999) / 1000) * 1000)

    // The wire. A timer is sent as time left, because two phones rarely agree on the time.

    fun encodeTools(s: LiveToolState, now: Long): String {
        val o = JSONObject().put("t", "tools").put("rev", s.rev).put("card", s.card).put("asksOpen", s.asksOpen)
        s.goal?.let {
            o.put("goal", JSONObject().put("title", it.title).put("kind", it.kind.name).put("target", it.target).put("start", it.start).put("count", it.count))
        }
        s.timer?.let { o.put("timer", JSONObject().put("label", it.label).put("left", it.leftMs(now)).put("paused", it.pausedMs != null)) }
        s.score?.let { o.put("score", JSONObject().put("w", it.wins).put("l", it.losses)) }
        s.song?.let { o.put("song", JSONObject().put("title", it.title).put("artist", it.artist)) }
        s.progress?.let { o.put("progress", JSONObject().put("label", it.label).put("done", it.done).put("total", it.total)) }
        o.put("asks", JSONArray().also { a -> s.asks.forEach { a.put(encodeAsk(it)) } })
        s.answering?.let { o.put("answering", encodeAsk(it)) }
        return o.toString()
    }

    private fun encodeAsk(a: LiveAsk) =
        JSONObject().put("id", a.id).put("user", a.userId).put("handle", a.handle).put("text", a.text).put("votes", a.votes)

    fun encodeAskMessage(id: String, text: String): String =
        JSONObject().put("t", "ask").put("id", id).put("text", clean(text, 140)).toString()

    fun encodeVote(id: String): String = JSONObject().put("t", "vote").put("id", id).toString()

    fun encodeSparks(count: Int): String = JSONObject().put("t", "spark").put("n", count.coerceIn(1, MAX_SPARKS)).toString()

    /** Null for anything unknown or broken: a message from another phone is never trusted to be well formed. */
    fun decode(text: String, now: Long): LiveSignal? = runCatching {
        val o = JSONObject(text)
        when (o.optString("t")) {
            "tools" -> LiveSignal.Tools(decodeTools(o, now))
            "ask" -> LiveSignal.Ask(o.optString("id").take(40), clean(o.optString("text"), 140))
                .takeIf { it.id.isNotBlank() && it.text.isNotEmpty() }
            "vote" -> LiveSignal.Vote(o.optString("id").take(40)).takeIf { it.id.isNotBlank() }
            "spark" -> LiveSignal.Sparks(o.optInt("n", 1).coerceIn(1, MAX_SPARKS))
            else -> null
        }
    }.getOrNull()

    private fun decodeTools(o: JSONObject, now: Long): LiveToolState = LiveToolState(
        rev = o.optLong("rev"),
        card = clean(o.optString("card"), 80),
        goal = o.optJSONObject("goal")?.let { g ->
            tidyGoal(LiveGoal(g.optString("title"), LiveGoalKind.entries.firstOrNull { it.name == g.optString("kind") } ?: LiveGoalKind.Count, g.optInt("target"), g.optInt("start"), g.optInt("count")))
        },
        timer = o.optJSONObject("timer")?.let { t ->
            val left = t.optLong("left").coerceIn(0L, 6 * 3_600_000L)
            LiveTimer(clean(t.optString("label"), 30), now + left, if (t.optBoolean("paused")) left else null)
        },
        score = o.optJSONObject("score")?.let { LiveScore(it.optInt("w").coerceIn(0, 999), it.optInt("l").coerceIn(0, 999)) },
        song = o.optJSONObject("song")?.let { LiveSong(clean(it.optString("title"), 60), clean(it.optString("artist"), 40)) }?.takeIf { it.title.isNotEmpty() },
        progress = o.optJSONObject("progress")?.let { tidyProgress(LiveProgress(it.optString("label"), it.optInt("done"), it.optInt("total"))) },
        asksOpen = o.optBoolean("asksOpen"),
        asks = o.optJSONArray("asks")?.let { a -> List(minOf(a.length(), MAX_ASKS)) { a.optJSONObject(it)?.let(::decodeAsk) }.filterNotNull() }.orEmpty(),
        answering = o.optJSONObject("answering")?.let(::decodeAsk)
    )

    private fun decodeAsk(o: JSONObject): LiveAsk? = LiveAsk(
        o.optString("id").take(40), o.optString("user").take(64), clean(o.optString("handle"), 30), clean(o.optString("text"), 140), o.optInt("votes").coerceAtLeast(0)
    ).takeIf { it.id.isNotBlank() && it.text.isNotEmpty() }

    /** Messages can arrive out of order. Only the host's newest word counts. */
    fun accept(current: LiveToolState, incoming: LiveToolState): LiveToolState = if (incoming.rev >= current.rev) incoming else current
}
