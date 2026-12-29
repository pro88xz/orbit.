package com.devbangs.orbit

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * What a video can be about, and the hashtags that say so. The server keeps the same list, in `known_topic` and
 * `topic_from_tags`, and DiscoverTest fails when they differ. Only add to it.
 */
internal enum class Topic(val label: String, private val tags: String) {
    Music("Music", "music,musica,song,songs,singer,singing,rap,hiphop,afrobeats,afrobeat,amapiano,gospelmusic,guitar,piano,drums,dj,cover,newmusic"),
    Football("Football", "football,soccer,futbol,footballer,goal,worldcup,afcon,premierleague,championsleague,freestylefootball,futsal"),
    Cooking("Food", "cooking,food,foodie,recipe,recipes,cook,chef,baking,kitchen,jollof,streetfood,foodtok"),
    Comedy("Comedy", "comedy,funny,joke,jokes,skit,skits,prank,standup,laugh,memes,meme"),
    Tech("Tech", "tech,technology,coding,programming,developer,software,gadgets,android,ai,computer,phones"),
    Nature("Nature", "nature,ocean,beach,mountains,sunset,sunrise,rain,forest,garden,gardening,farming"),
    Fashion("Fashion", "fashion,style,outfit,ootd,ankara,streetwear,model,sneakers,tailor,tailoring"),
    Faith("Faith", "faith,god,jesus,church,christian,gospel,bible,islam,muslim,quran,ramadan,prayer,worship"),
    Learning("Learning", "learning,learn,education,study,studytips,school,student,teacher,tutorial,howto,math,maths,physics,english,language"),
    News("News", "news,breaking,breakingnews,politics,currentaffairs"),
    Sports("Sports", "sports,sport,basketball,boxing,athletics,running,tennis,cricket,rugby,volleyball,wrestling,swimming"),
    Dance("Dance", "dance,dancer,dancing,choreography,breakdance,dancechallenge,ballet"),
    Fitness("Fitness", "fitness,gym,workout,training,calisthenics,bodybuilding,yoga,abs"),
    Gaming("Gaming", "gaming,gamer,games,game,gameplay,fifa,pubg,freefire,cod,codm,fortnite,minecraft,roblox,esports"),
    Beauty("Beauty", "beauty,makeup,skincare,hair,hairstyle,braids,nails,barber,wig"),
    Film("Film and TV", "film,movie,movies,cinema,series,anime,nollywood,acting,actor,tv"),
    Art("Art", "art,artist,drawing,painting,sketch,design,photography,digitalart,animation,sculpture"),
    Travel("Travel", "travel,traveling,travelling,trip,tourism,explore,adventure,vacation,holiday"),
    Animals("Animals", "animals,animal,pets,pet,dog,dogs,puppy,cat,cats,kitten,wildlife,birds"),
    Family("Family", "family,mom,mum,dad,baby,kids,parenting,marriage,wedding,couple,love,relationship,relationships"),
    Health("Health", "health,wellness,mentalhealth,nutrition,doctor,nurse,healthy"),
    Business("Business", "business,entrepreneur,smallbusiness,money,finance,hustle,marketing,sidehustle,investing,market"),
    Cars("Cars", "cars,car,bike,bikes,motorcycle,motorbike,okada,driving,racing,mechanic"),
    Science("Science", "science,stem,space,astronomy,chemistry,biology,engineering,experiment"),
    Diy("DIY", "diy,craft,crafts,handmade,woodwork,repair,lifehack,lifehacks,build"),
    Daily("Daily life", "dailylife,vlog,dayinmylife,lifestyle,minivlog,routine,life"),
    Motivation("Motivation", "motivation,inspiration,mindset,success,selfimprovement,discipline,quotes,girlpower"),
    Culture("Culture", "culture,tradition,traditional,heritage,history,africa,african,sierraleone,salone,festival,masquerade");

    val id: String get() = name.lowercase()

    companion object {
        /** What a maker chooses to say a video has no topic. */
        const val NONE = "none"
        /** These say less than any other hashtag beside them. */
        const val BROAD = "sports,sport,stem,life,love,africa,african,cover,explore"
        private val byTag = entries.flatMap { t -> t.tags.split(",").map { it to t } }.toMap()
        private val broad = BROAD.split(",").toSet()
        private val hashtag = Regex("#([\\p{L}\\p{N}_]+)")

        /** Null for a topic newer than this version of Orbit, which then shows the video as one without a topic. */
        fun of(id: String?): Topic? = entries.firstOrNull { it.id == id }

        /** What a caption's hashtags point to. The server decides in the end, in the same way. */
        fun fromTags(caption: String): Topic? {
            val found = hashtag.findAll(caption.lowercase()).map { it.groupValues[1] }.filter { it in byTag }.toList()
            return (found.firstOrNull { it !in broad } ?: found.firstOrNull())?.let(byTag::get)
        }
    }
}

/** How much of a topic someone wants. [value] is what the server stores, [weight] how often its turn comes. */
internal enum class Level(val value: Int, val weight: Int) {
    Never(0, 0), Less(1, 1), Normal(2, 3), More(3, 7);

    companion object { fun of(value: Int): Level = entries.firstOrNull { it.value == value } ?: Normal }
}

/** One choice, in the words `discover_choose` understands. */
internal data class Choice(val kind: String, val id: String, val value: Int) {
    /** A later choice about the same thing replaces an earlier one. */
    val about: String get() = "$kind|$id"

    fun toJson(): JSONObject = JSONObject().put("k", kind).put("id", id).put("v", value)

    companion object {
        fun topic(topic: Topic, level: Level) = Choice("topic", topic.id, level.value)
        fun creator(handle: String, hidden: Boolean) = Choice("creator", handle.lowercase(), if (hidden) 1 else 0)
        fun video(id: String, hidden: Boolean) = Choice("video", id, if (hidden) 1 else 0)
        fun aiMade(on: Boolean) = Choice("ai", "", if (on) 1 else 0)
        fun newCreators(on: Boolean) = Choice("new", "", if (on) 1 else 0)
        fun gravity(on: Boolean) = Choice("gravity", "", if (on) 1 else 0)
        val reset = Choice("reset", "", 1)
        /** Drops what Gravity learned, and nothing anybody chose. */
        val forget = Choice("forget", "", 1)

        fun list(raw: String?): List<Choice> = runCatching {
            val all = JSONArray(raw ?: "[]")
            List(all.length()) { all.getJSONObject(it).run { Choice(getString("k"), optString("id"), getInt("v")) } }
        }.getOrDefault(emptyList())

        /** What to send. A reset makes what was chosen before it pointless, except asking for something to be deleted. */
        fun queue(waiting: List<Choice>, made: List<Choice>): List<Choice> = made.fold(waiting) { all, one ->
            if (one.kind == "reset") all.filter { it.kind == "forget" || it.kind == "gravity" } + one else all.filter { it.about != one.about } + one
        }
    }
}

/** Everything someone asked Discover for. Topics hold only what differs from Normal, handles are lower case. */
internal data class DiscoverChoices(
    val topics: Map<String, Level> = emptyMap(),
    val aiMade: Boolean = true,
    val newCreators: Boolean = true,
    /** Whether Discover learns from what somebody does. Under 18 the server starts it off. */
    val gravity: Boolean = true,
    val creators: Set<String> = emptySet(),
    val videos: Set<String> = emptySet()
) {
    fun level(topic: Topic?): Level = topic?.let { topics[it.id] } ?: Level.Normal

    fun allows(post: FeedPost): Boolean = level(Topic.of(post.topic)) != Level.Never && (aiMade || !post.aiMade) &&
        post.handle.lowercase() !in creators && post.id !in videos

    fun with(c: Choice): DiscoverChoices = when (c.kind) {
        "topic" -> Level.of(c.value).let { copy(topics = if (it == Level.Normal) topics - c.id else topics + (c.id to it)) }
        "creator" -> copy(creators = if (c.value > 0) creators + c.id else creators - c.id)
        "video" -> copy(videos = if (c.value > 0) videos + c.id else videos - c.id)
        "ai" -> copy(aiMade = c.value > 0)
        "new" -> copy(newCreators = c.value > 0)
        "gravity" -> copy(gravity = c.value > 0)
        "reset" -> DiscoverChoices()
        else -> this
    }

    /** The choices that lead from this back to [other]. This is what Undo sends. */
    fun backTo(other: DiscoverChoices): List<Choice> = buildList {
        (topics.keys + other.topics.keys).filter { topics[it] != other.topics[it] }.forEach { add(Choice("topic", it, (other.topics[it] ?: Level.Normal).value)) }
        (creators - other.creators).forEach { add(Choice("creator", it, 0)) }
        (other.creators - creators).forEach { add(Choice("creator", it, 1)) }
        (videos - other.videos).forEach { add(Choice("video", it, 0)) }
        (other.videos - videos).forEach { add(Choice("video", it, 1)) }
        if (aiMade != other.aiMade) add(Choice.aiMade(other.aiMade))
        if (newCreators != other.newCreators) add(Choice.newCreators(other.newCreators))
        if (gravity != other.gravity) add(Choice.gravity(other.gravity))
    }

    fun toJson(): JSONObject = JSONObject().put("ai", aiMade).put("new", newCreators).put("gravity", gravity)
        .put("topics", JSONObject().apply { topics.forEach { (id, level) -> put(id, level.value) } })
        .put("creators", JSONArray(creators.toList())).put("videos", JSONArray(videos.toList()))

    companion object {
        fun from(o: JSONObject): DiscoverChoices {
            fun set(key: String) = o.optJSONArray(key)?.let { a -> (0 until a.length()).mapTo(LinkedHashSet()) { a.getString(it) } }.orEmpty()
            val levels = o.optJSONObject("topics") ?: JSONObject()
            return DiscoverChoices(
                levels.keys().asSequence().associateWith { Level.of(levels.optInt(it, 2)) }.filterValues { it != Level.Normal },
                o.optBoolean("ai", true), o.optBoolean("new", true), o.optBoolean("gravity", true), set("creators").mapTo(LinkedHashSet()) { it.lowercase() }, set("videos")
            )
        }
    }
}

/** What Gravity knows so far: how ready it is, from 0 to 100, and the topics that pull most. */
internal data class Learned(val ready: Int = 0, val pull: List<Topic> = emptyList()) {
    companion object {
        fun from(o: JSONObject) = Learned(o.optInt("ready"), o.optJSONArray("pull")?.let { a -> (0 until a.length()).mapNotNull { Topic.of(a.optString(it)) } }.orEmpty())
    }
}

/** Why a video is in Discover, in plain words. The server says which reason it really used. */
internal object Why {
    const val PROMOTED = "Promoted"
    private val telling = setOf("again", "new", "follow", "creator", "talk", "keep", "watch", "more", "less")

    /** Only a reason that says something about this person stands on the video. The rest is in the menu. A promoted video always says so. */
    fun worthSaying(post: FeedPost): Boolean = post.promoted || post.reason in telling

    fun words(post: FeedPost): String {
        val topic = Topic.of(post.topic)?.label
        // Said before anything else. A launched video never looks like one Discover picked.
        if (post.promoted) return "$PROMOTED by ${post.handle}"
        return when (post.reason) {
            "yours" -> "This is your video"
            "new" -> "New creator, finding first viewers"
            "follow" -> "You follow ${post.handle}"
            "again" -> "You've seen this one"
            "opened" -> "You opened this video"
            "more" -> topic?.let { "You asked for more $it" }
            "less" -> topic?.let { "A little $it, as you asked" }
            "talk" -> topic?.let { "You comment on $it" }
            "keep" -> topic?.let { "You save or share $it" }
            "watch" -> topic?.let { "You keep watching $it" }
            "creator" -> "You keep watching ${post.handle}"
            "topic" -> topic?.let { "Recent in $it" }
            else -> null
        } ?: "One of the latest videos"
    }
}

/**
 * Shares out videos already on the phone the way the server does: by level, never the same topic twice in a row
 * while another is waiting. Used without a signal, and until the server answers.
 */
internal object DiscoverMix {
    fun arrange(posts: List<FeedPost>, choices: DiscoverChoices, after: FeedPost? = null, mine: String? = null): List<FeedPost> {
        val waiting = posts.filter(choices::allows).groupByTo(LinkedHashMap()) { Topic.of(it.topic) }
        val credit = HashMap<Topic?, Int>()
        var last = after?.let { Topic.of(it.topic) }
        return buildList {
            while (waiting.isNotEmpty()) {
                waiting.keys.forEach { credit[it] = (credit[it] ?: 0) + choices.level(it).weight }
                val next = waiting.keys.filter { it == null || it != last || waiting.size == 1 }.maxBy { credit.getValue(it) }
                credit[next] = credit.getValue(next) - waiting.keys.sumOf { choices.level(it).weight }
                val group = waiting.getValue(next)
                val post = group.removeAt(0)
                if (group.isEmpty()) waiting.remove(next)
                last = next
                add(post.copy(reason = reason(post, next, choices.level(next), mine)))
            }
        }
    }

    /** Keeps the server's reason unless a choice made since then has overtaken it. */
    private fun reason(post: FeedPost, topic: Topic?, level: Level, mine: String?): String = when {
        post.promoted -> "launch"
        mine != null && post.handle.equals(mine, true) -> "yours"
        level == Level.More -> "more"
        level == Level.Less -> "less"
        post.reason != null && post.reason != "more" && post.reason != "less" -> post.reason
        topic != null -> "topic"
        else -> "latest"
    }
}

/** Where Discover stands on screen. */
internal class DiscoverState {
    /** The video being watched, so a choice never moves someone to a different one. */
    var at by mutableStateOf<String?>(null)
    /** False once the server has nothing else to give. */
    var more by mutableStateOf(false)
    /** What comes after the video on screen was picked before the latest choice, and is about to be replaced. */
    var stale by mutableStateOf(false)
    /** Counts choices and reloads, so an answer to an older question is thrown away. */
    var turn by mutableIntStateOf(0)
    var tuning by mutableStateOf(false)
    var whyFor by mutableStateOf<FeedPost?>(null)
    var aboutFor by mutableStateOf<FeedPost?>(null)
    var reachFor by mutableStateOf<FeedPost?>(null)
    var forgetting by mutableStateOf(false)
}

/**
 * What someone chose, kept on the phone so it works at once, offline and signed out, and on their account so it holds
 * on every phone. A choice made with no signal waits its turn. Signing in carries up what was chosen before.
 */
internal object Discover {
    private const val CHOICES = "discover_choices"
    private const val WAITING = "discover_waiting"
    private const val PAGE = 20
    private const val AHEAD = 6

    var choices by mutableStateOf(DiscoverChoices())
        private set
    var learned by mutableStateOf(Learned())
        private set
    private var loaded = false
    /** The account's own choices have been read since Orbit was opened. */
    var pulled by mutableStateOf(false)
        private set
    /** This server doesn't keep choices yet. Asking again every few seconds would only cost data. */
    private var unsupported = false
    private val sending = Mutex()

    private fun prefs(c: Context) = c.getSharedPreferences("orbit", Context.MODE_PRIVATE)

    @Synchronized
    fun open(c: Context) {
        if (loaded) return
        choices = prefs(c).getString(CHOICES, null)?.let { raw -> runCatching { DiscoverChoices.from(JSONObject(raw)) }.getOrNull() } ?: DiscoverChoices()
        loaded = true
    }

    private fun waiting(c: Context) = Choice.list(prefs(c).getString(WAITING, null))
    private fun keepWaiting(c: Context, all: List<Choice>) =
        prefs(c).edit().putString(WAITING, JSONArray().apply { all.forEach { put(it.toJson()) } }.toString()).apply()

    private fun adopt(c: Context, next: DiscoverChoices) {
        choices = next
        prefs(c).edit().putString(CHOICES, next.toJson().toString()).apply()
    }

    @Synchronized
    private fun record(c: Context, made: List<Choice>) {
        adopt(c, made.fold(choices) { all, one -> all.with(one) })
        keepWaiting(c, Choice.queue(waiting(c), made))
    }

    /** The next person to use this phone starts with a Discover of their own. */
    @Synchronized
    fun forget(c: Context) {
        prefs(c).edit().remove(CHOICES).remove(WAITING).apply()
        choices = DiscoverChoices()
        learned = Learned()
        pulled = false
        Gravity.signedOut(c)
    }

    /** Sends what is waiting, or reads the account's choices the first time. True when phone and account agree. */
    suspend fun sync(c: Context): Boolean = sending.withLock {
        open(c)
        if (Auth.email(c) == null || unsupported) return false
        while (true) {
            val batch = waiting(c).take(200)
            if (batch.isEmpty() && pulled) return true
            val (code, answer) = if (batch.isEmpty()) SupabaseApi.myDiscover(c) else SupabaseApi.discoverChoose(c, batch)
            if (code == 404) unsupported = true
            // 400 means it will never be accepted. Holding on to it would hold up every later choice too.
            if (answer == null && code != 400) return false
            synchronized(this) {
                // Someone may have logged out, or changed their mind, while this was being sent.
                if (Auth.email(c) == null) return false
                val left = waiting(c).filter { it !in batch }
                keepWaiting(c, left)
                if (answer != null) learned = answer.learned
                if (left.isEmpty() && answer != null) { adopt(c, answer.choices); pulled = true }
            }
            if (answer == null && waiting(c).isEmpty()) return false
        }
        @Suppress("UNREACHABLE_CODE") false
    }

    /** Reads the account again, for someone who wants to see what Gravity has learned. */
    suspend fun refresh(c: Context) { Gravity.flush(c); pulled = false; sync(c) }

    /** The first videos. Throws when there is no connection, so an empty Discover always means there is nothing. */
    suspend fun first(c: Context, state: OrbitState): List<FeedPost> {
        open(c)
        state.discover.turn++
        // Unsent choices go first, or the server would answer without them. Otherwise nobody waits for this.
        if (waiting(c).isNotEmpty()) sync(c) else if (!pulled) state.scope?.launch { runCatching { sync(c) }; tidy(state) }
        val found = pick(c, state, emptyList())
        state.discover.stale = false
        return found
    }

    private suspend fun pick(c: Context, state: OrbitState, after: List<FeedPost>): List<FeedPost> {
        val page = SupabaseApi.fetchDiscover(c, PAGE, after.mapNotNull { it.id }, choices)
        if (page != null) {
            state.discover.more = page.size == PAGE
            val had = after.mapTo(HashSet()) { it.key }
            return page.filter { it.key !in had && choices.allows(it) }
        }
        // A server that can't pick yet: the newest videos, shared out here.
        state.discover.more = false
        val had = after.mapTo(HashSet()) { it.key }
        val newest = SupabaseApi.fetchPosts(c).filter { it.key !in had }
        return DiscoverMix.arrange(newest, choices, after.lastOrNull(), deviceHandle(c))
    }

    /** True when there is something to fetch: the end is near, or what follows was picked before the latest choice. */
    fun wantsMore(state: OrbitState): Boolean {
        val d = state.discover
        val left = state.posts.size - 1 - state.posts.indexOfFirst { it.key == d.at }
        return d.stale || (left < AHEAD && (d.more || (state.discover.at != null && FeedRound.next(state.posts, d.at) != null)))
    }

    /** Adds the next videos. False when it should be tried again later. */
    suspend fun fill(c: Context, state: OrbitState): Boolean {
        val d = state.discover
        val turn = d.turn
        val fresh = d.stale
        if (!fresh && !d.more) {
            // Everything has been shown. The oldest come round again, and then the server is asked if there is news.
            comeRound(state)
            return true
        }
        if (waiting(c).isNotEmpty()) sync(c)
        val asked = if (fresh) watched(state) else state.posts
        val next = try { pick(c, state, asked) } catch (e: CancellationException) { throw e } catch (_: Exception) { return false }
        if (turn != d.turn) return true
        // They may have swiped on while this was coming.
        val keep = if (fresh) watched(state) else state.posts
        val had = keep.mapTo(HashSet()) { it.key }
        // What is new goes before what has come round again.
        val news = next.filter { it.key !in had }
        val after = keep.indexOfFirst { it.key == d.at } + 1
        val again = keep.drop(after).takeLastWhile { it.reason == "again" }
        state.posts = keep.dropLast(again.size) + news + again
        d.stale = false
        // The last page can be nearly empty. Nobody would ask again, because the end was already near before it came.
        comeRound(state)
        return true
    }

    /** Near the end and nothing new to come: what was seen longest ago follows. After that the server is asked for news again. */
    internal fun comeRound(state: OrbitState) {
        val d = state.discover
        val here = state.posts.indexOfFirst { it.key == d.at }
        if (d.more || d.stale || here < 0 || state.posts.size - 1 - here >= AHEAD) return
        FeedRound.next(state.posts, d.at)?.let { state.posts = it; d.more = true }
    }

    private fun watched(state: OrbitState) = state.posts.take(state.posts.indexOfFirst { it.key == state.discover.at } + 1)

    /** Takes out what is no longer wanted and stays on the video being watched, or goes to the one after it. */
    private fun tidy(state: OrbitState) {
        val posts = state.posts
        val kept = posts.filter { choices.allows(it) || it.reason == "opened" }
        if (kept.size == posts.size) return
        val here = posts.indexOfFirst { it.key == state.discover.at }
        val stay = posts.drop(here.coerceAtLeast(0)).firstOrNull { it in kept } ?: kept.lastOrNull()
        state.startKey = stay?.key
        state.posts = kept
        state.discover.at = stay?.key
    }

    /** Applies choices at once and says so, with a way back. */
    fun choose(c: Context, state: OrbitState, say: String?, vararg made: Choice) {
        open(c)
        val before = choices
        val posts = state.posts
        val at = state.discover.at
        record(c, made.toList())
        if (made.any { it.kind == "forget" || (it.kind == "gravity" && it.value == 0) }) { Gravity.forget(c); learned = Learned() }
        if (choices == before) {
            // Nothing on this phone changes, but the server still has to be told.
            state.scope?.launch { sync(c); state.discover.turn++; state.discover.stale = state.discover.more }
            return
        }
        // Something the person turns off after opening it by hand goes too.
        state.posts = state.posts.map { if (it.reason == "opened" && before.allows(it) && !choices.allows(it)) it.copy(reason = null) else it }
        tidy(state)
        // Turning things off only takes videos away. Anything else changes what should come next.
        val onlyOff = made.all { (it.kind == "topic" && it.value == 0) || (it.kind in listOf("creator", "video") && it.value == 1) || (it.kind == "ai" && it.value == 0) }
        state.discover.turn++
        if (!onlyOff) {
            val seen = watched(state)
            // Launched ones further down are asked for again, so they keep their distance.
            state.posts = seen + DiscoverMix.arrange(state.posts.drop(seen.size).filter { it.launchId == null }, choices, seen.lastOrNull(), deviceHandle(c))
            state.discover.stale = true
        } else if (state.posts.size < posts.size) state.discover.more = true
        state.scope?.launch { sync(c) }
        val back = choices.backTo(before)
        val turn = state.discover.turn
        if (say != null) Notice.show(say, "Undo") {
            // Only this choice. Anything chosen since then stays.
            record(c, back)
            if (state.discover.turn == turn && state.posts.none { now -> posts.none { it.key == now.key } }) {
                state.posts = posts
                state.startKey = at
                state.discover.at = at
                state.discover.stale = false
            } else state.discover.stale = true
            state.discover.turn++
            state.scope?.launch { sync(c) }
        }
    }
}

/** Discover is the feed on screen, not one opened from a profile, an alert or the Inbox. */
internal val OrbitState.inDiscover: Boolean
    get() = tab == 0 && discovering && profilePlayerPosts.isEmpty() && publicProfileHandle == null
