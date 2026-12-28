package com.devbangs.orbit

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.UUID

/** What became of a question. [joined] means somebody had asked it already, and this became a vote for theirs. */
internal data class LiveAsked(val id: String, val state: String, val joined: Boolean)

/** The same shape as a comment, for the panel that says what can be done about it. */
internal fun LiveAsk.asMessage(stream: String) = LiveMessage(id, stream, userId, handle, "viewer", text, "")

internal object LiveQuestionLogic {
    /** What is on the live, with the questions the server keeps in place of the host's phone's own. */
    fun merge(tools: LiveToolState, asksOpen: Boolean?, line: LiveLine?): LiveToolState =
        if (asksOpen == null) tools else tools.copy(asksOpen = asksOpen, asks = line?.top.orEmpty(), answering = line?.on)

    fun ordinal(n: Int): String = "$n" + when {
        n % 100 in 11..13 -> "th"
        n % 10 == 1 -> "st"
        n % 10 == 2 -> "nd"
        n % 10 == 3 -> "rd"
        else -> "th"
    }

    fun place(n: Int): String = if (n == 1) "Your question is next" else "Your question is ${ordinal(n)} in line"

    /** One line about where this person's own questions are, the one furthest ahead first. Null when they have none. */
    fun mine(asks: List<LiveMyAsk>, line: LiveLine?): String? {
        if (asks.isEmpty()) return null
        if (line?.on != null && asks.any { it.id == line.on.id }) return "Your question is on screen"
        val best = asks.map { line?.place(it.id) ?: 0 }.filter { it > 0 }.minOrNull()
        return best?.let(::place) ?: if (asks.any { it.state == "held" }) "The host checks your question first" else null
    }

    /** What to tell someone who just asked. */
    fun said(a: LiveAsked): String? = when {
        a.joined -> "Someone asked that. We added your vote"
        a.state == "held" -> "The host checks this question first"
        else -> null
    }
}

/** One question that was answered, and how far into the live that was. */
internal data class LiveAnswered(val id: String, val text: String, val handle: String, val atMs: Long, val mine: Boolean = false)

/** What a live came to. [left] and [followers] are only told to its host. */
internal data class LiveStory(val answered: List<LiveAnswered> = emptyList(), val left: Int? = null, val followers: Int? = null)

internal object LiveQuestionsApi {
    suspend fun story(c: Context, stream: String): LiveStory? = withContext(Dispatchers.IO) {
        val reply = LiveRepository.authed(c, "live_story", JSONObject().put("p_stream", stream))
        if (reply.first in 200..299) runCatching { parseStory(reply.second) }.getOrNull() else null
    }

    fun parseStory(text: String): LiveStory = JSONObject(text).let { o ->
        val list = o.optJSONArray("answered") ?: JSONArray()
        LiveStory(
            List(list.length()) { i -> list.getJSONObject(i).let { LiveAnswered(it.getString("id"), it.optString("body"), it.optString("handle"), it.optLong("at") * 1000, it.optBoolean("mine")) } },
            if (o.has("left")) o.optInt("left") else null, if (o.has("followers")) o.optInt("followers") else null
        )
    }

    private suspend fun act(c: Context, name: String, body: JSONObject): String? = withContext(Dispatchers.IO) { TrustApi.problem(LiveRepository.authed(c, name, body)) }

    /** [id] is made by this phone. Sending again with the same one after a lost answer asks once. */
    suspend fun ask(c: Context, stream: String, id: String, text: String): Answer<LiveAsked> = withContext(Dispatchers.IO) {
        val reply = LiveRepository.authed(c, "live_ask", JSONObject().put("p_stream", stream).put("p_id", id).put("p_body", LiveToolLogic.clean(text, 140)))
        val got = if (reply.first in 200..299) runCatching { JSONObject(reply.second).let { LiveAsked(it.getString("id"), it.optString("state"), it.optBoolean("joined")) } }.getOrNull() else null
        Answer(got, if (got == null) TrustApi.problem(reply) else null)
    }

    suspend fun vote(c: Context, ask: String) = act(c, "live_ask_vote", JSONObject().put("p_ask", ask))
    /** [what] is "show", "done", "let" or "drop". */
    suspend fun set(c: Context, ask: String, what: String) = act(c, "live_ask_set", JSONObject().put("p_ask", ask).put("p_act", what))
    /** For a question an older app sent to this host's phone. */
    suspend fun relay(c: Context, stream: String, id: String, text: String) = act(c, "live_ask_relay", JSONObject().put("p_stream", stream).put("p_id", id).put("p_body", text))

    suspend fun open(c: Context, stream: String, on: Boolean): Boolean = withContext(Dispatchers.IO) {
        runCatching { Session.authedCall(c, "PATCH", "rest/v1/live_streams?id=eq.$stream", "application/json", JSONObject().put("asks_open", on).toString().toByteArray()) }.getOrDefault(0 to "").first in 200..299
    }

    /** Puts up a question the host got ready. Null when it is on the screen, or why it isn't. */
    suspend fun showOwn(c: Context, stream: String, text: String): String? {
        val asked = ask(c, stream, UUID.randomUUID().toString(), text)
        return asked.got?.let { set(c, it.id, "show") } ?: asked.refusal
    }
}

/** The picture people see before they come in. It lives in the host's own folder, and only its place there is saved. */
internal object LiveCover {
    private const val WIDTH = 720
    private const val HEIGHT = 960

    fun url(place: String): String = if (place.isBlank()) "" else "${BuildConfig.SUPABASE_URL}/storage/v1/object/public/profiles/$place"

    /** Shrinks the picture, keeps the middle in the shape of the live list, and uploads it. Null when that didn't work. */
    suspend fun upload(c: Context, picked: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            val whole = ProfileData.load(c, picked, 1600) ?: return@runCatching null
            val (left, top, width, height) = middle(whole.width, whole.height)
            val part = Bitmap.createBitmap(whole, left, top, width, height)
            val small = Bitmap.createScaledBitmap(part, WIDTH, HEIGHT, true)
            val jpeg = ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
            val s = Session.ensure(c) ?: return@runCatching null
            val place = "${s.id}/live-${UUID.randomUUID()}.jpg"
            place.takeIf { Session.authedCall(c, "POST", "storage/v1/object/profiles/$place", "image/jpeg", jpeg).first in 200..299 }
        }.getOrNull()
    }

    /** Left, top, width and height of the largest 3 by 4 piece from the middle. */
    fun middle(w: Int, h: Int): List<Int> {
        val width = minOf(w, h * 3 / 4).coerceAtLeast(1)
        val height = minOf(h, width * 4 / 3).coerceAtLeast(1)
        return listOf((w - width) / 2, (h - height) / 2, width, height)
    }

    suspend fun remove(c: Context, place: String) = withContext(Dispatchers.IO) {
        if (place.isNotBlank()) runCatching { Session.authedCall(c, "DELETE", "storage/v1/object/profiles/$place", null, null) }
        Unit
    }
}

/** What a host chose last time, for each account on this phone, so going live again takes two taps. */
internal object LiveSetup {
    private fun prefs(c: Context) = c.getSharedPreferences("orbit_live", Context.MODE_PRIVATE)

    fun read(c: Context): LiveStudioDraft = Session.userId(c)?.let { prefs(c).getString("setup_$it", null) }?.let(::decode) ?: LiveStudioDraft()

    fun save(c: Context, d: LiveStudioDraft) { Session.userId(c)?.let { prefs(c).edit().putString("setup_$it", encode(d)).apply() } }

    // The title is about one live. A light left on, or a microphone left off, would surprise people. Those are not kept.
    fun encode(d: LiveStudioDraft): String = JSONObject().put("topic", d.topic).put("visibility", d.visibility).put("guests", d.allowGuests).put("slow", d.slowModeSeconds)
        .put("front", d.frontCamera).put("camera", d.cameraOn).put("cover", d.cover).put("rules", d.rules).put("comments", d.commentsOn).put("tell", d.tellFollowers)
        .put("question", d.plan.question).put("poll", d.plan.pollQuestion).put("options", JSONArray(d.plan.pollOptions)).toString()

    fun decode(text: String): LiveStudioDraft? = runCatching {
        val o = JSONObject(text)
        LiveStudioDraft(
            topic = o.optString("topic").takeIf { it in LIVE_TOPICS } ?: "General", visibility = LiveAudience.of(o.optString("visibility")).id,
            allowGuests = o.optBoolean("guests", true), slowModeSeconds = o.optInt("slow").coerceIn(0, 60),
            frontCamera = o.optBoolean("front", true), cameraOn = o.optBoolean("camera", true), cover = o.optString("cover"), rules = o.optString("rules").take(120), commentsOn = o.optBoolean("comments", true), tellFollowers = o.optBoolean("tell", true),
            plan = LivePlan(o.optString("question").take(140), o.optString("poll").take(140), o.optJSONArray("options")?.let { a -> List(minOf(a.length(), 4)) { a.optString(it).take(40) } }.orEmpty())
        )
    }.getOrNull()
}
