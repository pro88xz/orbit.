package com.devbangs.orbit

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** What a launched video asks people for. It is the button on the video, and what is counted first. */
enum class LaunchGoal(val id: String, val label: String, val button: String?, private val one: String, private val many: String) {
    Views("views", "Just watch", null, "person", "people"),
    Visits("visits", "See your profile", "See profile", "profile visit", "profile visits"),
    Follows("follows", "Follow you", "Follow", "new follower", "new followers");

    fun counted(n: Int) = if (n == 1) one else many

    companion object { fun of(id: String?) = entries.firstOrNull { it.id == id } ?: Views }
}

internal enum class LaunchState(val id: String) {
    Check("check"), Run("run"), Done("done"), Stopped("stopped"), Refused("refused");

    /** Still on its way: waiting for a reviewer, or out. */
    val out: Boolean get() = this == Check || this == Run

    companion object { fun of(id: String?) = entries.firstOrNull { it.id == id } ?: Stopped }
}

/** One launch and what came of it, all counted by the server. */
internal data class Launch(
    val id: String, val state: LaunchState, val goal: LaunchGoal, val country: String?, val days: Int, val day: Int, val post: FeedPost,
    /** Stopped: by its owner, or because of the video. Refused: the rule. */
    val why: String = "", val note: String = "",
    val people: Int = 0, val visits: Int = 0, val follows: Int = 0, val likes: Int = 0,
    /** Each day it has been out: people it reached, and views the video got by itself. */
    val byDay: List<Int> = emptyList(), val ownByDay: List<Int> = emptyList(),
    /** Null is everywhere that isn't named, because too few people were there. */
    val places: List<Pair<String?, Int>> = emptyList(),
    /** For a reviewer only. */
    val reports: Int = 0, val pastActions: Int = 0,
) {
    val gained: Int get() = when (goal) { LaunchGoal.Views -> people; LaunchGoal.Visits -> visits; LaunchGoal.Follows -> follows }

    companion object {
        private fun JSONArray?.numbers(): List<Int> = this?.let { a -> List(a.length()) { a.optInt(it) } }.orEmpty()
        private fun JSONObject.text(name: String) = if (isNull(name)) "" else optString(name)

        /** A row of my_launches or launch_queue. */
        fun from(row: JSONObject): Launch {
            val o = row.getJSONObject("launch")
            return Launch(
                o.getString("id"), if (o.has("state")) LaunchState.of(o.text("state")) else LaunchState.Check, LaunchGoal.of(o.text("goal")), o.text("country").ifBlank { null }, o.optInt("days"), o.optInt("day"),
                SupabaseApi.parsePost(row.getJSONObject("post")), o.text("why"), o.text("note"),
                o.optInt("people"), o.optInt("visits"), o.optInt("follows"), o.optInt("likes"), o.optJSONArray("by_day").numbers(), o.optJSONArray("own_by_day").numbers(),
                o.optJSONArray("places")?.let { a -> List(a.length()) { i -> a.getJSONObject(i).let { (if (it.isNull("c")) null else it.optString("c")) to it.optInt("n") } } }.orEmpty(),
                o.optInt("reports"), o.optInt("past_actions")
            )
        }
    }
}

/** What a launch of one video could do, counted by the server from who came to Discover. Index 0 is one day. */
internal data class LaunchRoom(val blocked: String?, val country: String?, val people: List<Int>, val here: List<Int>?, val busy: Int, val on: String?) {
    fun count(days: Int, everywhere: Boolean): Int = (if (everywhere) people else here.orEmpty()).getOrElse(days - 1) { 0 }

    companion object {
        fun from(o: JSONObject): LaunchRoom {
            fun numbers(name: String) = o.optJSONArray(name)?.let { a -> List(a.length()) { a.optInt(it) } }
            fun text(name: String) = if (o.isNull(name)) null else o.optString(name).ifBlank { null }
            return LaunchRoom(text("blocked"), text("country"), numbers("people").orEmpty(), numbers("here"), o.optInt("busy"), text("on"))
        }
    }
}

/** What somebody is choosing. Kept while they look at the preview and come back. */
internal data class LaunchPlan(val days: Int = 3, val everywhere: Boolean = true, val goal: LaunchGoal = LaunchGoal.Views)

/** Where somebody is in Promote. */
internal sealed class PromoteAt {
    data object Deck : PromoteAt()
    data class Aim(val post: FeedPost) : PromoteAt()
    data class Look(val post: FeedPost) : PromoteAt()
    data class Sent(val launch: String) : PromoteAt()
    data class Results(val launch: String) : PromoteAt()
    data object Past : PromoteAt()
}

internal object LaunchWords {
    fun number(n: Int): String = "%,d".format(Locale.US, n)
    fun days(n: Int) = if (n == 1) "1 day" else "$n days"
    fun place(country: String?): String = country?.let { runCatching { Locale.Builder().setRegion(it).build().getDisplayCountry(Locale.ENGLISH) }.getOrNull()?.ifBlank { null } ?: it } ?: "Everywhere"
    /** Many videos have no words. */
    fun name(post: FeedPost): String = post.description.lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: "Your video"

    fun state(l: Launch): String = when (l.state) {
        LaunchState.Check -> "Being checked"
        LaunchState.Run -> "Day ${l.day.coerceAtLeast(1)} of ${l.days}"
        LaunchState.Done -> "Finished"
        LaunchState.Refused -> "Not promoted"
        LaunchState.Stopped -> if (l.day == 0) "Stopped" else "Stopped after ${days(l.day)}"
    }

    /** After a no, sending the same one again would only ask the same question. And it still has to be one everybody can see. */
    fun canGoAgain(l: Launch) = (l.state == LaunchState.Done || l.state == LaunchState.Stopped) && sendable(listOf(l.post)).isNotEmpty()

    /** Said to the person whose video it is. */
    fun refused(rule: String): String = when (ReportReason.of(rule)) {
        ReportReason.NotOriginal -> "It doesn't look like your own video."
        ReportReason.UnlabelledAi -> "It looks made with AI and isn't marked."
        ReportReason.Other -> "It isn't one for Promote."
        else -> "It goes against the rules on ${ReportReason.of(rule).label.replaceFirstChar { it.lowercase() }}."
    }

    /** Why this video can't go out. The server has the last word and uses the same ones. */
    fun blocked(code: String?): String? = when (code) {
        null -> null
        "age" -> "Promote is for people 18 and over."
        "paused" -> "Your account is paused. See Account standing in Settings."
        "private" -> "Your account is private, so only followers could see it. Make it public to promote a video."
        "friends" -> "Only the people you chose can see this video."
        else -> "This video can't be promoted."
    }

    /** Under the number. It never says more than was counted. */
    fun reach(n: Int, days: Int): String = when (n) {
        0 -> "Nobody new came to Discover in the last ${days(days)}. It goes out to whoever comes."
        1 -> "person could see it"
        else -> "people could see it"
    }
}

/** The colours a page takes from the video on it. Always dark enough for Bone words, whatever the video. LaunchTest measures it. */
internal data class VideoTint(val deep: Color, val glow: Color) {
    companion object {
        val None = VideoTint(OrbitVoid, OrbitVoid)
        const val DEEP = 0.13f
        const val GLOW = 0.35f

        fun of(picture: Bitmap): VideoTint = runCatching {
            val side = 12
            val small = Bitmap.createScaledBitmap(picture, side, side, true)
            val hsv = FloatArray(3)
            // Hues are angles, so they are added up as directions. Vivid spots count most for the glow and dark ones for the rest.
            val glow = FloatArray(3); val deep = FloatArray(3)
            fun add(to: FloatArray, weight: Float) { val a = Math.toRadians(hsv[0].toDouble()); to[0] += (cos(a) * weight).toFloat(); to[1] += (sin(a) * weight).toFloat(); to[2] += weight }
            for (y in 0 until side) for (x in 0 until side) {
                android.graphics.Color.colorToHSV(small.getPixel(x, y), hsv)
                add(glow, hsv[1] * hsv[1] * hsv[2]); add(deep, hsv[1] * (1.1f - hsv[2]))
            }
            fun color(from: FloatArray, value: Float, most: Float): Color {
                // A picture without colour, or with every colour, leaves the page grey.
                val strength = if (from[2] < 0.5f) 0f else (kotlin.math.hypot(from[0], from[1]) / from[2]).coerceIn(0f, 1f)
                val hue = ((Math.toDegrees(atan2(from[1], from[0]).toDouble()) + 360) % 360).toFloat()
                return Color.hsv(hue, strength * most, value)
            }
            VideoTint(color(deep, DEEP, 0.6f), color(glow, GLOW, 0.7f))
        }.getOrDefault(None)
    }
}

/**
 * Where a launched video goes in Discover: never first, never right after the one on screen, and ten apart. Discover holds
 * many videos ahead, so the same one is often there already, further down. Then it comes up from there.
 */
internal object LaunchMix {
    const val APART = 10
    private const val FIRST = 4

    fun place(posts: List<FeedPost>, at: Int, launched: List<FeedPost>): List<FeedPost> {
        val out = posts.toMutableList()
        for (one in launched) {
            val last = out.indexOfLast { it.launchId != null }
            val spot = maxOf(FIRST, at + 2, if (last < 0) 0 else last + APART)
            val had = out.indexOfFirst { it.key == one.key }
            // They have just met it, or are about to, by itself.
            if (had >= 0 && (had < spot || out[had].launchId != null)) continue
            if (had >= 0) out.removeAt(had)
            if (spot > out.size) break
            out.add(spot, one)
        }
        return out
    }

    /** Whatever makes it worth looking again. Two that are equal need no second look. */
    data class Moment(val wants: Boolean, val stretch: Int, val turn: Int, val many: Int)

    fun moment(posts: List<FeedPost>, at: Int, turn: Int) = Moment(wants(posts, at), at / 5, turn, posts.size)

    /** Another one is only worth asking for when none is waiting further down. */
    fun wants(posts: List<FeedPost>, at: Int) = posts.size > FIRST && posts.withIndex().none { (i, p) -> i > at && p.launchId != null }
}

internal object LaunchApi {
    private suspend fun rpc(c: Context, name: String, body: JSONObject = JSONObject()): Pair<Int, String> = withContext(Dispatchers.IO) {
        if (Net.offline) 0 to "" else Session.authedCall(c, "POST", "rest/v1/rpc/$name", "application/json", body.toString().toByteArray())
    }

    /** Null when the server couldn't be asked. */
    suspend fun room(c: Context, post: FeedPost): LaunchRoom? {
        val (code, text) = rpc(c, "launch_options", JSONObject().put("p_post", post.id ?: return null))
        return if (code in 200..299) runCatching { LaunchRoom.from(JSONObject(text)) }.getOrNull()?.also { Launches.seenFrom(it.country) } else null
    }

    /** The new launch's id, or why not. */
    suspend fun start(c: Context, post: FeedPost, plan: LaunchPlan): Answer<String> {
        val reply = rpc(c, "launch_start", JSONObject().put("p_post", post.id).put("p_days", plan.days).put("p_reach", if (plan.everywhere) "all" else "country").put("p_goal", plan.goal.id))
        val id = if (reply.first in 200..299) runCatching { JSONObject(reply.second).getString("id") }.getOrNull() else null
        return Answer(id, if (id == null) TrustApi.problem(reply) ?: "Something went wrong. Try again." else null)
    }

    /** Null is success. */
    suspend fun stop(c: Context, id: String): String? = TrustApi.problem(rpc(c, "launch_stop", JSONObject().put("p_launch", id)))

    suspend fun queue(c: Context): List<Launch>? = TrustApi.rows(rpc(c, "launch_queue"), Launch::from)

    suspend fun decide(c: Context, id: String, ok: Boolean, rule: ReportReason, note: String): String? =
        TrustApi.problem(rpc(c, "launch_decide", JSONObject().put("p_launch", id).put("p_ok", ok).put("p_rule", rule.id).put("p_note", note.take(500))))

    /** Launched videos for this person's Discover. Empty when there are none, or no connection: Discover does without. */
    suspend fun next(c: Context, seen: List<String>): List<FeedPost> =
        TrustApi.rows(rpc(c, "launches_next", JSONObject().put("p_seen", JSONArray(seen.takeLast(1000))))) { o ->
            SupabaseApi.parsePost(o.getJSONObject("post")).copy(reason = "launch", launchId = o.getString("launch"), launchGoal = LaunchGoal.of(o.optString("goal")))
        }.orEmpty()

    suspend fun did(c: Context, id: String, what: String): Boolean = rpc(c, "launch_did", JSONObject().put("p_launch", id).put("p_what", what)).first !in setOf(0, 429, 500, 502, 503, 504)
}

/** A person's own launches, and the launched videos that turn up in their Discover. */
internal object Launches {
    /** Null until they have been read. */
    var mine by mutableStateOf<List<Launch>?>(null)
        private set
    /** The last try didn't reach Orbit. */
    var failed by mutableStateOf(false)
        private set
    /** The country this phone is in as the server last saw it. Only for words on the page. */
    var homeCountry: String? = null
        private set
    private val told = HashSet<String>()

    val out: List<Launch> get() = mine.orEmpty().filter { it.state.out }
    fun find(id: String): Launch? = mine?.firstOrNull { it.id == id }
    fun of(post: FeedPost): Launch? = out.firstOrNull { it.post.id == post.id }

    suspend fun refresh(c: Context) {
        val account = Session.userId(c) ?: return
        val got = SupabaseApi.myLaunches(c)
        if (Session.userId(c) != account) return
        failed = got == null
        if (got != null) mine = got
    }

    /** The next person to use this phone starts without them. */
    fun forget() { mine = null; failed = false; synchronized(told) { told.clear() } }

    fun seenFrom(country: String?) { homeCountry = country }

    internal fun show(launches: List<Launch>?) { mine = launches }

    /** Puts launched videos into Discover further down than anyone has looked. */
    suspend fun bring(c: Context, state: OrbitState) {
        if (Auth.email(c) == null || Net.offline) return
        fun at() = state.posts.indexOfFirst { it.key == state.discover.at }.coerceAtLeast(0)
        if (!LaunchMix.wants(state.posts, at())) return
        val turn = state.discover.turn
        // Only what they have got to. Everything after that is on this phone but nobody has seen it.
        val found = LaunchApi.next(c, state.posts.take(at() + 2).mapNotNull { it.id }).filter { Discover.choices.allows(it) }
        // They may have swiped on, or changed what they want, while this was coming.
        if (found.isEmpty() || turn != state.discover.turn || !LaunchMix.wants(state.posts, at())) return
        state.posts = LaunchMix.place(state.posts, at(), found)
    }

    /** Tells the maker's count, once for each thing. Tried again when the signal drops, and then let go. */
    fun tell(c: Context, state: OrbitState, id: String, what: String) {
        val once = "$id $what"
        synchronized(told) { if (!told.add(once)) return }
        state.scope?.launch {
            var wait = 3_000L
            repeat(4) { if (LaunchApi.did(c, id, what)) return@launch; delay(wait); wait *= 3 }
            synchronized(told) { told.remove(once) }
        }
    }
}

/**
 * It is being promoted to the people here, and always says so. Either a launch brought it, and then it has a [FeedPost.launchId] and
 * counts for the maker, or Discover came to it by itself while it is out, and then it is marked and not counted.
 */
internal val FeedPost.promoted: Boolean get() = launchId != null || reason == "launch"

/** Newer news of a video somebody already has. Why it came to them, and that it was promoted, stay as they were. */
internal fun FeedPost.cameLike(old: FeedPost) = copy(reason = old.reason, launchId = old.launchId, launchGoal = old.launchGoal)

/** Opens who made a video. Coming from a launched one it counts as a visit. */
internal fun OrbitState.openMaker(c: Context, post: FeedPost) {
    post.launchId?.let { Launches.tell(c, this, it, "visit") }
    openProfile(post.handle, deviceHandle(c))
}

internal fun OrbitState.promote(first: PromoteAt, vararg then: PromoteAt) {
    launchPlan = LaunchPlan()
    promoting = listOf(first) + then
}
