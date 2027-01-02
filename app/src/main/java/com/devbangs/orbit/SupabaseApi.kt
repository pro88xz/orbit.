package com.devbangs.orbit

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/** An upload problem with a message that is safe to show to the person. */
open class UploadException(message: String) : Exception(message)

/** What the server gave back. When it said no, [refusal] is its reason in words for people, such as "Try again in 5 minutes." */
/** What the server keeps about somebody's Discover. */
internal class DiscoverReply(val choices: DiscoverChoices, val learned: Learned)

class Answer<T>(val got: T?, val refusal: String? = null)

data class PrivacySettings(
    val privateAccount: Boolean = false,
    val whoCanMessage: String = "everyone",
    val whoCanComment: String = "everyone",
    val hideLiked: Boolean = false,
    val nearbyOptIn: Boolean = false,
    /** Which alerts this person wants on their phones. */
    val alertMessages: Boolean = true,
    val alertComments: Boolean = true,
    val alertLives: Boolean = true
)

data class OrbitNotice(
    val id: String,
    val kind: String,
    val body: String,
    val actorHandle: String,
    val postId: String?,
    val conversationId: String?,
    val createdAt: String,
    val unread: Boolean
)

data class ConversationPreview(
    val id: String,
    val otherId: String,
    val otherHandle: String,
    val preview: String,
    val lastAt: String,
    val unread: Boolean
)

data class ChatMessage(
    val id: String,
    val senderId: String,
    val body: String,
    val createdAt: String,
    val mine: Boolean
)

data class PublicProfile(
    val id: String,
    val username: String,
    val displayName: String,
    val bio: String,
    val link: String,
    val avatarUrl: String,
    val pinned: List<String>,
    val privateAccount: Boolean,
    val canView: Boolean,
    val following: Int
)

data class SocialPerson(
    val id: String,
    val username: String,
    val displayName: String,
    val avatarUrl: String
)

object SupabaseApi {
    /** Must match the bucket limit set in supabase/schema.sql. */
    const val MAX_VIDEO_BYTES = 50L * 1024 * 1024

    private fun q(v: String) = java.net.URLEncoder.encode(v, "UTF-8")

    private fun token(c: Context?) = c?.let { Session.ensure(it)?.token }

    private fun rest(
        method: String,
        path: String,
        body: String? = null,
        token: String? = null,
        prefer: String? = null
    ): Pair<Int, String> {
        val headers = mutableMapOf<String, String>()
        if (prefer != null) headers["Prefer"] = prefer
        return Session.call(
            method, "rest/v1/$path", token, if (body != null) "application/json" else null,
            body?.toByteArray(), headers
        )
    }

    private fun ok(pair: Pair<Int, String>) = pair.first in 200..299

    /** The signed-in person. The token is null when it has run out and the server can't be reached to renew it. */
    private class Me(val id: String, val token: String?)

    private fun me(c: Context): Me? = Session.ensure(c)?.let { Me(it.id, it.token) }
        ?: Session.userId(c)?.takeIf { Net.offline || Session.unreachable }?.let { Me(it, null) }

    /**
     * For things that are only shown. The answer is kept, and when the server can't be reached the last one is used, so
     * a screen looks the way it did and never like an empty account. A "no" from the server is still a "no".
     *
     * Never use this for anything that is compared and sent back, such as likes, follows or privacy. Old news there
     * would undo what somebody chose since.
     */
    private fun shown(c: Context?, question: String, reachable: Boolean = true, ask: () -> Pair<Int, String>): Pair<Int, String> {
        val reply = if (!reachable || Net.offline) 0 to "" else ask()
        if (c == null) return reply
        val account = Session.userId(c)
        if (ok(reply)) Kept.keepAnswer(c, account, question, reply.second)
        else if (reply.first == 0) Kept.answer(c, account, question)?.let { return 200 to it }
        return reply
    }

    private fun shownRpc(c: Context, name: String, body: JSONObject): Pair<Int, String> =
        shown(c, "$name $body") { rpc(c, name, body) }

    private fun <T> answer(reply: Pair<Int, String>, read: (String) -> T): Answer<T> =
        if (ok(reply)) Answer(read(reply.second)) else Answer(null, TrustApi.refusal(reply))

    private fun rpc(c: Context, name: String, body: JSONObject, refresh: Boolean = true): Pair<Int, String> {
        if (!refresh) return rest("POST", "rpc/$name", body.toString(), Session.access(c))
        val session = Session.ensure(c)
            ?: return if (Session.unreachable) 0 to "" else 401 to """{"message":"Sign in to continue."}"""
        val first = rest("POST", "rpc/$name", body.toString(), session.token)
        if (!Session.authFailure(first.first, first.second)) return first
        val renewed = Session.refresh(c, force = true) ?: return first
        return rest("POST", "rpc/$name", body.toString(), renewed.token)
    }

    fun compact(n: Int) = if (n >= 1000) "%.1fk".format(n / 1000.0) else n.toString()

    /** Map leftover orbit / inner_circle privacy values onto Friends. */
    fun normalizeAudience(value: String) = when (value) {
        "orbit", "inner_circle" -> "friends"
        "friends", "none", "everyone" -> value
        else -> "everyone"
    }

    fun parsePost(o: JSONObject) = FeedPost(
        handle = o.getString("author_handle"),
        subtitle = "",
        title = "",
        description = o.optString("caption"),
        likes = compact(o.optInt("like_count")),
        comments = compact(o.optInt("comment_count")),
        videoUrl = o.getString("video_url"),
        id = o.optString("id").takeIf { it.isNotBlank() },
        views = compact(o.optInt("view_count")),
        authorId = o.optString("author_id").takeIf { it.isNotBlank() && it != "null" },
        status = o.optString("status").ifBlank { "published" },
        likeCount = o.optInt("like_count"),
        saveCount = o.optInt("save_count"),
        shareCount = o.optInt("share_count"),
        viewCount = o.optInt("view_count"),
        width = o.optInt("width"),
        height = o.optInt("height"),
        visibility = o.optString("visibility").ifBlank { "public" },
        removedByOrbit = o.optString("moderation_status") == "rejected",
        coverMs = if (o.isNull("cover_ms")) null else o.optInt("cover_ms"),
        captions = Captions.fromJson(o.optJSONArray("captions")),
        topic = if (o.isNull("topic")) null else o.optString("topic").ifBlank { null },
        aiMade = o.optBoolean("ai_made"),
        createdAt = o.optString("created_at")
    )

    private fun parsePeople(text: String): List<SocialPerson> {
        val arr = JSONArray(text)
        return List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            SocialPerson(
                id = o.optString("id"),
                username = o.optString("username"),
                displayName = o.optString("display_name").takeIf { it.isNotBlank() && it != "null" }.orEmpty(),
                avatarUrl = o.optString("avatar_url").takeIf { it.isNotBlank() && it != "null" }.orEmpty()
            )
        }
    }

    private fun parsePosts(text: String): List<FeedPost> {
        val arr = JSONArray(text)
        return List(arr.length()) { i -> parsePost(arr.getJSONObject(i)) }
    }

    /**
     * Uploads [uri] into the signed-in user's folder, then asks the publish-video Edge Function
     * to verify the file and insert the feed row. A modified client cannot insert posts directly.
     */
    suspend fun publishVideo(
        context: Context,
        resolver: ContentResolver,
        uri: Uri,
        caption: String,
        width: Int,
        height: Int,
        durationMs: Long,
        watermarkClear: Boolean,
        qualityOk: Boolean,
        geohash: String?,
        region: String?,
        visibility: String = "public",
        coverMs: Int? = null,
        captions: List<CaptionLine> = emptyList(),
        topic: String? = null,
        aiMade: Boolean = false,
        check: String? = null,
        mine: Boolean = false,
        onProgress: (Float) -> Unit
    ): FeedPost = withContext(Dispatchers.IO) {
        var session = Session.ensure(context) ?: throw UploadException("Sign in to share a video.")
        val mime = videoMime(resolver, uri)
        val ext = extensionFor(mime)
        val size = videoSize(resolver, uri)
        if (size > MAX_VIDEO_BYTES) {
            throw UploadException("That video is ${size / 1_048_576} MB. Orbit accepts videos up to 50 MB.")
        }

        val copied = File(context.cacheDir, "upload-${UUID.randomUUID()}.$ext")
        val ready = try {
            resolver.openInputStream(uri)?.use { input -> copied.outputStream().use { input.copyTo(it) } }
                ?: throw UploadException("Couldn't open that video.")
            if (ext == "mp4") Mp4FastStart.ensureFastStart(copied) else copied
        } catch (e: UploadException) {
            copied.delete()
            throw e
        } catch (e: Exception) {
            copied.delete()
            throw UploadException("Couldn't open that video.")
        }
        val uploadSize = ready.length()
        if (uploadSize > MAX_VIDEO_BYTES) {
            if (ready != copied) ready.delete()
            copied.delete()
            throw UploadException("That video is ${uploadSize / 1_048_576} MB. Orbit accepts videos up to 50 MB.")
        }

        val path = Session.videoStoragePath(session.id, "${UUID.randomUUID()}.$ext")
        // Anything not for everyone goes straight to the private folder, so it is never public, not even for a second.
        // When the account's own setting can't be read, private is the safe guess. The server moves it if that's wrong.
        val open = visibility == "public" && loadPrivacy(context)?.privateAccount == false
        val bucket = if (open) MediaAccess.PUBLIC_BUCKET else MediaAccess.PRIVATE_BUCKET
        fun uploadOnce(token: String): Pair<Int, String> {
            val conn = URL("${BuildConfig.SUPABASE_URL}/storage/v1/object/$bucket/$path").openConnection() as HttpURLConnection
            return try {
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.connectTimeout = 15_000
                conn.readTimeout = 60_000
                conn.setRequestProperty("apikey", BuildConfig.SUPABASE_KEY)
                Session.bearer(token)?.let { conn.setRequestProperty("Authorization", it) }
                conn.setRequestProperty("Content-Type", mime)
                conn.setRequestProperty("Cache-Control", if (open) "public, max-age=86400" else "private, no-store")
                conn.setRequestProperty("x-upsert", "false")
                if (uploadSize > 0) conn.setFixedLengthStreamingMode(uploadSize) else conn.setChunkedStreamingMode(64 * 1024)
                ready.inputStream().use { src ->
                    conn.outputStream.use { out ->
                        val buf = ByteArray(64 * 1024)
                        var sent = 0L
                        var lastReport = 0f
                        while (true) {
                            ensureActive()
                            val n = src.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            sent += n
                            if (uploadSize > 0) {
                                val p = (sent.toFloat() / uploadSize).coerceIn(0f, 1f)
                                if (p - lastReport >= 0.01f) { lastReport = p; onProgress(p) }
                            }
                        }
                    }
                }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                code to (stream?.bufferedReader()?.use { it.readText() }.orEmpty())
            } finally {
                conn.disconnect()
            }
        }
        try {
            var uploaded = uploadOnce(session.token)
            if (Session.authFailure(uploaded.first, uploaded.second)) {
                session = Session.refresh(context, force = true) ?: session
                uploaded = uploadOnce(session.token)
            }
            if (uploaded.first !in 200..299) {
                throw UploadException(describeUpload(uploaded.first))
            }
        } finally {
            if (ready != copied) ready.delete()
            copied.delete()
        }
        onProgress(1f)

        val payload = JSONObject()
            .put("path", path)
            .put("bucket", bucket)
            .put("caption", caption)
            .put("mime", mime)
            .put("size", size)
            .put("width", width)
            .put("height", height)
            .put("duration_ms", durationMs)
            .put("watermark_clear", watermarkClear)
            .put("quality_ok", qualityOk)
        if (!geohash.isNullOrBlank()) payload.put("geohash", geohash)
        if (!region.isNullOrBlank()) payload.put("region", region)
        coverMs?.let { payload.put("cover_ms", it) }
        if (captions.isNotEmpty()) payload.put("captions", Captions.toJson(captions))
        topic?.let { payload.put("topic", it) }
        if (aiMade) payload.put("ai_made", true)
        check?.let { payload.put("check", it).put("mine", mine) }
        payload.put("visibility", when (visibility) {
            "friends", "orbit" -> visibility
            else -> "public"
        })

        val fn = Session.authedCall(
            context, "POST", "functions/v1/publish-video", "application/json",
            payload.toString().toByteArray()
        )
        if (fn.first == 404 || fn.first == 0) {
            throw UploadException("Orbit can't post videos right now. Your video is still on this phone. Try again later.")
        }
        if (fn.first !in 200..299) {
            throw UploadException(Session.errorMessage(fn.second, "Couldn't post that video. Try again."))
        }
        val post = JSONObject(fn.second).optJSONObject("post")
            ?: throw UploadException("Publishing finished without a video row.")
        parsePost(post)
    }

    /** Whether posts are compared with the web now. No answer counts as no, because it must never stop a post. */
    suspend fun originalsOn(context: Context): Boolean = withContext(Dispatchers.IO) {
        try { rpc(context, "originals_on", JSONObject()).let { (code, text) -> code in 200..299 && text.trim() == "true" } } catch (e: CancellationException) { throw e } catch (_: Exception) { false }
    }

    /** The number of this check, and whether the pictures are stock. Null when nobody could say. */
    suspend fun checkOriginals(context: Context, stills: List<String>, visibility: String): Pair<String?, Boolean>? = withContext(Dispatchers.IO) {
        val (code, text) = try {
            Session.authedCall(context, "POST", "functions/v1/check-originals", "application/json", Originals.ask(stills, visibility).toString().toByteArray())
        } catch (e: CancellationException) { throw e } catch (_: Exception) { return@withContext null }
        if (code !in 200..299) return@withContext null
        runCatching { JSONObject(text).let { o -> o.optString("id").takeIf { it.length == 36 } to o.optBoolean("stock") } }.getOrNull()
    }

    private fun describeUpload(code: Int): String {
        return when (code) {
            401, 403 -> "Upload failed: sign in again and retry."
            413 -> "Upload failed: the video is too large (limit 50 MB)."
            415 -> "Upload failed: that video format isn't supported."
            else -> "Upload failed. Check your connection and try again."
        }
    }

    private const val FEED = "posts?select=*&status=eq.published&moderation_status=eq.published&visibility=eq.public&order=created_at.desc&limit=50"

    private const val DISCOVER = "discover_feed"
    private const val DISCOVER_KEPT = 60

    private fun parseDiscover(text: String): List<FeedPost> {
        val all = JSONArray(text)
        return List(all.length()) { i -> all.getJSONObject(i).let { parsePost(it.getJSONObject("post")).copy(reason = it.optString("reason")) } }
    }

    /** What Discover showed this time, page after page, for the next time there is no connection. */
    private fun keepDiscover(c: Context, text: String, first: Boolean) {
        val account = Session.userId(c)
        val all = (if (first) null else Kept.answer(c, account, DISCOVER))?.let { runCatching { JSONArray(it) }.getOrNull() } ?: JSONArray()
        val page = JSONArray(text)
        for (i in 0 until page.length()) if (all.length() < DISCOVER_KEPT) all.put(page.get(i))
        if (all.length() > 0) Kept.keepAnswer(c, account, DISCOVER, all.toString())
    }

    /** Which of these videos can still be watched. Null when the server didn't say, which is not the same as none. */
    internal suspend fun stillThere(context: Context, ids: List<String>): Set<String>? = withContext(Dispatchers.IO) {
        if (ids.isEmpty() || Net.offline) return@withContext null
        val (code, text) = rest("GET", "posts?id=in.(${ids.takeLast(200).joinToString(",") { q(it) }})&status=eq.published&select=id", token = token(context))
        if (code !in 200..299) return@withContext null
        val here = rows(text)?.mapTo(HashSet()) { it.getString("id") } ?: return@withContext null
        // Older than what was asked about. Nothing is known about those, so they stay.
        here + ids.dropLast(200)
    }

    /** Discover as it was last time, at once and without the network. Empty the first time Orbit is opened. */
    suspend fun keptPosts(context: Context): List<FeedPost> = withContext(Dispatchers.IO) {
        Kept.answer(context, Session.userId(context), DISCOVER)?.let { kept -> runCatching { parseDiscover(kept) }.getOrNull() }
            ?.distinctBy { it.key }?.takeIf { it.isNotEmpty() }?.let { return@withContext it }
        val text = Kept.answer(context, Session.userId(context), FEED) ?: return@withContext emptyList()
        runCatching { parsePosts(text).filter { it.status == "published" } }.getOrDefault(emptyList())
    }

    suspend fun fetchPosts(context: Context? = null): List<FeedPost> = withContext(Dispatchers.IO) {
        val published = shown(context, FEED) { rest("GET", FEED, token = token(context)) }
        val (code, text) = if (published.first in 200..299 || published.first == 0) published else rest(
            "GET",
            "posts?select=*&order=created_at.desc&limit=50",
            token = token(context)
        )
        if (code !in 200..299) error("HTTP $code")
        parsePosts(text).filter { it.status == "published" }
    }

    /** The next videos for Discover, each with its reason. Null when this server can't pick them yet. Works signed out. */
    internal suspend fun fetchDiscover(context: Context, limit: Int, seen: List<String>, choices: DiscoverChoices): List<FeedPost>? = withContext(Dispatchers.IO) {
        val body = JSONObject().put("p_limit", limit).put("p_seen", JSONArray(seen.takeLast(1000)))
        val signedIn = Auth.email(context) != null
        if (!signedIn) body.put("p_choices", choices.toJson())
            .put("p_session", context.getSharedPreferences("orbit", Context.MODE_PRIVATE).getString("view_session", null) ?: JSONObject.NULL)
        val (code, text) = if (Net.offline) 0 to "" else if (signedIn) rpc(context, "discover_feed", body) else rest("POST", "rpc/discover_feed", body.toString())
        if (code == 404) return@withContext null
        if (code !in 200..299) error("HTTP $code")
        parseDiscover(text).also { keepDiscover(context, text, first = seen.isEmpty()) }
    }

    /** Your launches as they were last time when there is no connection. Null when nothing is known. */
    internal suspend fun myLaunches(context: Context): List<Launch>? = withContext(Dispatchers.IO) {
        TrustApi.rows(shownRpc(context, "my_launches", JSONObject()), Launch::from)
    }

    /** What the account chose for Discover, with the answer's code. */
    internal suspend fun myDiscover(context: Context): Pair<Int, DiscoverReply?> = withContext(Dispatchers.IO) {
        choicesIn(rpc(context, "my_discover", JSONObject()))
    }

    internal suspend fun discoverChoose(context: Context, made: List<Choice>): Pair<Int, DiscoverReply?> = withContext(Dispatchers.IO) {
        choicesIn(rpc(context, "discover_choose", JSONObject().put("p_choices", JSONArray().apply { made.forEach { put(it.toJson()) } })))
    }

    private fun choicesIn(reply: Pair<Int, String>): Pair<Int, DiscoverReply?> =
        reply.first to if (ok(reply)) runCatching { JSONObject(reply.second).let { DiscoverReply(DiscoverChoices.from(it), Learned.from(it)) } }.getOrNull() else null

    /** How one of your own videos did. Null when it couldn't be asked. */
    internal suspend fun videoReport(context: Context, postId: String): VideoReport? = withContext(Dispatchers.IO) {
        val reply = rpc(context, "video_report", JSONObject().put("p_post", postId))
        if (ok(reply)) runCatching { VideoReport.from(JSONObject(reply.second)) }.getOrNull() else null
    }

    /** Tells Gravity what was watched and shared. Gives the answer's code. */
    internal suspend fun gravityLearn(context: Context, seen: String): Int = withContext(Dispatchers.IO) {
        rpc(context, "gravity_learn", JSONObject().put("p_seen", JSONArray(seen))).first
    }

    /** Says what one of your posted videos is about. */
    internal suspend fun setPostAbout(context: Context, postId: String, topic: String?, aiMade: Boolean): Answer<FeedPost> = withContext(Dispatchers.IO) {
        answer(rpc(context, "set_post_about", JSONObject().put("p_post", postId).put("p_topic", topic ?: JSONObject.NULL).put("p_ai_made", aiMade))) { parsePost(JSONObject(it)) }
    }

    suspend fun fetchYourOrbit(context: Context): List<FeedPost> = withContext(Dispatchers.IO) {
        val rpcResult = shownRpc(context, "your_orbit_posts", JSONObject().put("p_limit", 50))
        if (rpcResult.first in 200..299) return@withContext parsePosts(rpcResult.second)
        // No usable session usually means offline with an expired token. Failing keeps the videos already on screen.
        val s = Session.ensure(context) ?: error("Couldn't load Your Orbit.")
        val fallback = rest(
            "GET",
            "posts?author_id=eq.${s.id}&select=*&order=created_at.desc&limit=50",
            token = s.token
        )
        if (fallback.first !in 200..299) error(Session.errorMessage(fallback.second, "Couldn't load Your Orbit."))
        parsePosts(fallback.second)
    }

    suspend fun setPostStatus(context: Context, postId: String, status: String): FeedPost? = withContext(Dispatchers.IO) {
        val (code, text) = rpc(
            context, "set_post_status",
            JSONObject().put("p_post", postId).put("p_status", status)
        )
        if (code !in 200..299) return@withContext null
        parsePost(JSONObject(text))
    }

    /** Adds, changes or takes away the captions of a posted video. Null when it didn't work. */
    suspend fun setCaptions(context: Context, postId: String, lines: List<CaptionLine>): FeedPost? = withContext(Dispatchers.IO) {
        val (code, text) = rpc(context, "set_captions", JSONObject().put("p_post", postId).put("p_captions", Captions.toJson(lines)))
        if (code !in 200..299) null else parsePost(JSONObject(text))
    }

    suspend fun fetchNearby(context: Context, prefix: String): List<FeedPost> = withContext(Dispatchers.IO) {
        val (code, text) = shownRpc(context, "nearby_posts", JSONObject().put("p_prefix", prefix).put("p_limit", 40))
        if (code !in 200..299) error(Session.errorMessage(text, "Couldn't load nearby videos."))
        parsePosts(text).filter { it.status == "published" }
    }

    suspend fun fetchMutualFriends(context: Context): List<SocialPerson> = withContext(Dispatchers.IO) {
        val (code, text) = shownRpc(context, "get_mutual_friends", JSONObject())
        // Failing keeps whoever is on screen. An empty list here used to make a weak signal look like having no friends.
        if (code !in 200..299) error("HTTP $code")
        parsePeople(text)
    }

    suspend fun fetchFriendsFeed(context: Context): List<FeedPost> = withContext(Dispatchers.IO) {
        val (code, text) = shownRpc(context, "mutual_friends_feed", JSONObject().put("p_limit", 40))
        if (code !in 200..299) error("HTTP $code")
        parsePosts(text).filter { it.status == "published" }
    }

    /** Null when the list could not be read. An empty set means "follows nobody" and must never stand for a failure. */
    suspend fun remoteFollowing(context: Context): Set<String>? = withContext(Dispatchers.IO) {
        val (code, text) = rpc(context, "following_list", JSONObject())
        if (code !in 200..299) return@withContext null
        runCatching { parsePeople(text).map { it.username }.filter { it.isNotBlank() }.toSet() }.getOrNull()
    }

    suspend fun setFollow(context: Context, other: String, on: Boolean): Answer<Unit> = withContext(Dispatchers.IO) {
        answer(rpc(context, "set_follow", JSONObject().put("p_followed", other).put("p_on", on))) { }
    }

    suspend fun setLike(context: Context, videoUrl: String, on: Boolean): Boolean = withContext(Dispatchers.IO) {
        ok(rpc(context, "set_like", JSONObject().put("p_video_url", videoUrl).put("p_on", on)))
    }

    suspend fun setSave(context: Context, videoUrl: String, on: Boolean): Boolean = withContext(Dispatchers.IO) {
        ok(rpc(context, "set_save", JSONObject().put("p_video_url", videoUrl).put("p_on", on)))
    }

    suspend fun setOrbit(context: Context, member: String, ring: Int, on: Boolean): Boolean = withContext(Dispatchers.IO) {
        ok(rpc(context, "set_orbit", JSONObject().put("p_member", member).put("p_ring", ring).put("p_on", on)))
    }

    suspend fun remoteOrbit(context: Context): Map<String, Int>? = withContext(Dispatchers.IO) {
        val s = Session.ensure(context) ?: return@withContext null
        val (code, text) = rest("GET", "orbit_rings?owner_id=eq.${s.id}&select=member_handle,ring", token = s.token)
        if (code !in 200..299) return@withContext null
        val a = JSONArray(text)
        (0 until a.length()).associate {
            val o = a.getJSONObject(it)
            o.getString("member_handle") to o.optInt("ring", RING_OUTER)
        }
    }

    suspend fun remoteLikes(context: Context): Set<String>? = withContext(Dispatchers.IO) {
        val s = Session.ensure(context) ?: return@withContext null
        val (code, text) = rest("GET", "post_likes?user_id=eq.${s.id}&select=posts(video_url)", token = s.token)
        if (code !in 200..299) return@withContext null
        val a = JSONArray(text)
        (0 until a.length()).mapNotNull { a.getJSONObject(it).optJSONObject("posts")?.optString("video_url") }.toSet()
    }

    suspend fun remoteSaves(context: Context): Set<String>? = withContext(Dispatchers.IO) {
        val s = Session.ensure(context) ?: return@withContext null
        val (code, text) = rest("GET", "post_saves?user_id=eq.${s.id}&select=posts(video_url)", token = s.token)
        if (code !in 200..299) return@withContext null
        val a = JSONArray(text)
        (0 until a.length()).mapNotNull { a.getJSONObject(it).optJSONObject("posts")?.optString("video_url") }.toSet()
    }

    /** Liked videos for the profile grid, including posts outside the latest Discover window. */
    suspend fun fetchLikedPosts(context: Context): List<FeedPost> = withContext(Dispatchers.IO) {
        fetchJoinedPosts(context, "post_likes")
    }

    /** Saved videos for the profile grid, including posts outside the latest Discover window. */
    suspend fun fetchSavedPosts(context: Context): List<FeedPost> = withContext(Dispatchers.IO) {
        fetchJoinedPosts(context, "post_saves")
    }

    private fun fetchJoinedPosts(context: Context, table: String): List<FeedPost> {
        val s = me(context) ?: error("Not signed in")
        val path = "$table?user_id=eq.${s.id}&select=created_at,posts(*)&order=created_at.desc"
        val (code, text) = shown(context, path, s.token != null) { rest("GET", path, token = s.token) }
        if (code !in 200..299) error("HTTP $code")
        val a = JSONArray(text)
        return (0 until a.length()).mapNotNull { i ->
            a.getJSONObject(i).optJSONObject("posts")?.let { parsePost(it) }
        }.filter { it.videoUrl != null }
    }

    private suspend fun profileCounts(handle: String): Pair<Int, Int>? = withContext(Dispatchers.IO) {
        val (code, text) = rest("POST", "rpc/profile_counts", JSONObject().put("p_handle", handle).toString())
        if (code !in 200..299) return@withContext null
        val o = JSONArray(text).getJSONObject(0)
        o.getInt("followers") to o.getInt("likes")
    }

    suspend fun profileStats(context: Context, handle: String): Triple<Int, Int, Int>? = withContext(Dispatchers.IO) {
        val (code, text) = shown(context, "profile_stats $handle") { rest("POST", "rpc/profile_stats", JSONObject().put("p_handle", handle).toString()) }
        if (code == 0) return@withContext null
        if (code !in 200..299) return@withContext profileCounts(handle)?.let { Triple(it.first, it.second, 0) }
        val o = runCatching { JSONArray(text).optJSONObject(0) }.getOrNull() ?: return@withContext null
        Triple(o.optInt("followers"), o.optInt("likes"), o.optInt("views"))
    }

    suspend fun fetchPublicProfile(context: Context?, handle: String): PublicProfile? = withContext(Dispatchers.IO) {
        val (code, text) = shown(context, "public_profile ${handle.lowercase()}") {
            rest("POST", "rpc/public_profile", JSONObject().put("p_handle", handle).toString(), token = token(context))
        }
        if (code == 0) error("HTTP 0")
        if (code in 200..299) {
            val o = JSONArray(text).optJSONObject(0) ?: return@withContext null
            return@withContext PublicProfile(
                id = o.optString("id"),
                username = o.optString("username").ifBlank { handle },
                displayName = o.optString("display_name").takeIf { it.isNotBlank() && it != "null" }.orEmpty(),
                bio = o.optString("bio").takeIf { it.isNotBlank() && it != "null" }.orEmpty(),
                link = o.optString("link").takeIf { it.isNotBlank() && it != "null" }.orEmpty(),
                avatarUrl = o.optString("avatar_url").takeIf { it.isNotBlank() && it != "null" }.orEmpty(),
                pinned = o.optJSONArray("pinned")?.let { a -> List(a.length()) { a.getString(it) } }.orEmpty(),
                privateAccount = o.optBoolean("private_account"),
                canView = o.optBoolean("can_view", true),
                following = o.optInt("following")
            )
        }
        // Not reaching the server is not the same as nobody having this name.
        val fallback = ProfileData.fetch(handle, token(context), context) ?: error("HTTP $code")
        PublicProfile(
            id = fallback.optString("id"),
            username = fallback.optString("username").ifBlank { handle },
            displayName = fallback.optString("display_name").takeIf { it.isNotBlank() && it != "null" }.orEmpty(),
            bio = fallback.optString("bio").takeIf { it.isNotBlank() && it != "null" }.orEmpty(),
            link = fallback.optString("link").takeIf { it.isNotBlank() && it != "null" }.orEmpty(),
            avatarUrl = fallback.optString("avatar_url").takeIf { it.isNotBlank() && it != "null" }.orEmpty(),
            pinned = fallback.optJSONArray("pinned")?.let { a -> List(a.length()) { a.getString(it) } }.orEmpty(),
            privateAccount = false,
            canView = true,
            following = followingCount(handle)
        )
    }

    suspend fun followingCount(handle: String): Int = withContext(Dispatchers.IO) {
        val (code, text) = rest("GET", "follows?follower_handle=eq.${q(handle)}&select=followed_id")
        if (code !in 200..299) return@withContext 0
        JSONArray(text).length()
    }

    suspend fun followRelation(context: Context, otherId: String): Pair<Boolean, Boolean> = withContext(Dispatchers.IO) {
        val s = Session.ensure(context) ?: return@withContext false to false
        fun linked(follower: String, followed: String): Boolean {
            val (code, text) = rest(
                "GET",
                "follows?follower_id=eq.$follower&followed_id=eq.$followed&select=follower_id",
                token = s.token
            )
            return code in 200..299 && JSONArray(text).length() > 0
        }
        linked(s.id, otherId) to linked(otherId, s.id)
    }

    suspend fun fetchPublicPosts(context: Context?, handle: String): List<FeedPost> = withContext(Dispatchers.IO) {
        val path = "posts?author_handle=eq.${q(handle)}&status=eq.published&moderation_status=eq.published&select=*&order=created_at.desc"
        val (code, text) = shown(context, path) { rest("GET", path, token = token(context)) }
        if (code !in 200..299) error("HTTP $code")
        parsePosts(text).filter { it.status == "published" && it.videoUrl != null }
    }

    /** Asked as the signed-in person, or their own current name comes back as taken. */
    suspend fun usernameAvailable(context: Context, name: String): Boolean? = withContext(Dispatchers.IO) {
        val (code, text) = rest("POST", "rpc/username_available", JSONObject().put("p_username", name).toString(), token(context))
        if (code !in 200..299) return@withContext null
        text.trim().equals("true", true)
    }

    suspend fun setUsername(context: Context, name: String): String? = withContext(Dispatchers.IO) {
        val (code, text) = rpc(context, "set_username", JSONObject().put("p_username", name))
        if (code in 200..299) null
        else Session.errorMessage(text, if (code == 409) "That username is taken." else "Couldn't save that username.")
    }

    suspend fun recordView(context: Context?, videoUrl: String, sessionKey: String): Int? = withContext(Dispatchers.IO) {
        val body = JSONObject().put("p_video_url", videoUrl).put("p_session", sessionKey).toString()
        val t = context?.let { Session.ensure(it)?.token }
        val (code, text) = rest("POST", "rpc/record_video_view", body, t)
        if (code !in 200..299) return@withContext null
        text.trim().toIntOrNull()
    }

    /** Counts that somebody sent a video on, and gives the new number. Null when it couldn't be counted. Works signed out. */
    suspend fun recordShare(context: Context, postId: String): Int? = withContext(Dispatchers.IO) {
        val session = context.getSharedPreferences("orbit", Context.MODE_PRIVATE).getString("view_session", null)
        val body = JSONObject().put("p_post", postId).put("p_session", session ?: JSONObject.NULL)
        val (code, text) = if (Auth.email(context) != null) rpc(context, "record_share", body) else rest("POST", "rpc/record_share", body.toString())
        if (code in 200..299) text.trim().toIntOrNull() else null
    }

    suspend fun fetchComments(context: Context?, videoUrl: String): List<OrbitComment>? = withContext(Dispatchers.IO) {
        val find = "posts?video_url=eq.${q(videoUrl)}&select=id"
        val posts = shown(context, find) { rest("GET", find, token = token(context)) }
        if (!ok(posts)) return@withContext null
        val postId = JSONArray(posts.second).optJSONObject(0)?.optString("id") ?: return@withContext emptyList()
        val path = "comments?post_id=eq.$postId&select=id,author_id,parent_id,body,moment_ms,like_count,created_at,orbit_profiles(username)&order=created_at.asc"
        val (code, text) = shown(context, path) { rest("GET", path, token = token(context)) }
        val payload = if (code in 200..299) text else if (code == 0) return@withContext null else {
            val fallback = rest(
                "GET",
                "comments?post_id=eq.$postId&select=id,author_id,parent_id,body,moment_ms,like_count,created_at&order=created_at.asc",
                token = token(context)
            )
            if (fallback.first !in 200..299) return@withContext null
            fallback.second
        }
        val liked = likedCommentIds(context)
        val arr = JSONArray(payload)
        List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            val handle = o.optJSONObject("orbit_profiles")?.optString("username").orEmpty().ifBlank {
                o.optString("author_id").take(8).ifBlank { "orbit" }
            }
            OrbitComment(
                id = o.getString("id"),
                handle = handle,
                text = o.optString("body"),
                parentId = o.optString("parent_id").takeIf { it.isNotBlank() && it != "null" },
                momentMs = if (o.isNull("moment_ms")) null else o.optLong("moment_ms"),
                createdAt = parseTime(o.optString("created_at")),
                likeCount = o.optInt("like_count"),
                authorId = o.optString("author_id")
            ).also { it.liked = it.id in liked }
        }
    }

    private fun likedCommentIds(context: Context?): Set<String> {
        val s = context?.let { me(it) } ?: return emptySet()
        val path = "comment_likes?user_id=eq.${s.id}&select=comment_id"
        val (code, text) = shown(context, path, s.token != null) { rest("GET", path, token = s.token) }
        if (code !in 200..299) return emptySet()
        val a = JSONArray(text)
        return (0 until a.length()).map { a.getJSONObject(it).getString("comment_id") }.toSet()
    }

    suspend fun postComment(
        context: Context, videoUrl: String, body: String, parentId: String?, momentMs: Long?
    ): Answer<OrbitComment> = withContext(Dispatchers.IO) {
        val payload = JSONObject().put("p_video_url", videoUrl).put("p_body", body)
        if (parentId != null) payload.put("p_parent", parentId) else payload.put("p_parent", JSONObject.NULL)
        if (momentMs != null) payload.put("p_moment_ms", momentMs) else payload.put("p_moment_ms", JSONObject.NULL)
        answer(rpc(context, "post_comment", payload)) { text ->
            val o = JSONObject(text)
            OrbitComment(
                id = o.getString("id"),
                handle = deviceHandle(context),
                text = o.optString("body"),
                parentId = o.optString("parent_id").takeIf { it.isNotBlank() && it != "null" },
                momentMs = if (o.isNull("moment_ms")) null else o.optLong("moment_ms"),
                createdAt = parseTime(o.optString("created_at")),
                authorId = o.optString("author_id")
            )
        }
    }

    suspend fun deleteComment(context: Context, id: String): Boolean = withContext(Dispatchers.IO) {
        ok(rpc(context, "delete_comment", JSONObject().put("p_comment", id)))
    }

    suspend fun setCommentLike(context: Context, id: String, on: Boolean): Boolean = withContext(Dispatchers.IO) {
        ok(rpc(context, "set_comment_like", JSONObject().put("p_comment", id).put("p_on", on)))
    }

    suspend fun loadPrivacy(context: Context): PrivacySettings? = withContext(Dispatchers.IO) {
        val s = Session.ensure(context) ?: return@withContext null
        val (code, text) = rest("GET", "user_privacy_settings?user_id=eq.${s.id}&select=*", token = s.token)
        if (code !in 200..299) return@withContext null
        val o = JSONArray(text).optJSONObject(0) ?: return@withContext PrivacySettings()
        PrivacySettings(
            privateAccount = o.optBoolean("private_account"),
            whoCanMessage = normalizeAudience(o.optString("who_can_message", "everyone")),
            whoCanComment = normalizeAudience(o.optString("who_can_comment", "everyone")),
            hideLiked = o.optBoolean("hide_liked"),
            nearbyOptIn = o.optBoolean("nearby_opt_in"),
            alertMessages = o.optBoolean("alert_messages", true),
            alertComments = o.optBoolean("alert_comments", true),
            alertLives = o.optBoolean("alert_lives", true)
        )
    }

    /** Only the settings that differ, named as the server names them. */
    internal fun privacyChanges(from: PrivacySettings, to: PrivacySettings): JSONObject = JSONObject().apply {
        if (from.privateAccount != to.privateAccount) put("private_account", to.privateAccount)
        if (from.whoCanMessage != to.whoCanMessage) put("who_can_message", normalizeAudience(to.whoCanMessage))
        if (from.whoCanComment != to.whoCanComment) put("who_can_comment", normalizeAudience(to.whoCanComment))
        if (from.hideLiked != to.hideLiked) put("hide_liked", to.hideLiked)
        if (from.nearbyOptIn != to.nearbyOptIn) put("nearby_opt_in", to.nearbyOptIn)
        if (from.alertMessages != to.alertMessages) put("alert_messages", to.alertMessages)
        if (from.alertComments != to.alertComments) put("alert_comments", to.alertComments)
        if (from.alertLives != to.alertLives) put("alert_lives", to.alertLives)
    }

    /**
     * Changes one thing about what the server has now, and sends only that. Null means nothing was saved.
     * It never falls back to defaults: saving those over settings that had failed to load could turn a private
     * account public.
     */
    suspend fun updatePrivacy(context: Context, edit: (PrivacySettings) -> PrivacySettings): PrivacySettings? = withContext(Dispatchers.IO) {
        val current = loadPrivacy(context) ?: return@withContext null
        val next = edit(current)
        val body = privacyChanges(current, next)
        if (body.length() == 0) return@withContext next
        val s = Session.ensure(context) ?: return@withContext null
        val patch = Session.authedCall(
            context, "PATCH", "rest/v1/user_privacy_settings?user_id=eq.${s.id}", "application/json",
            body.toString().toByteArray(), mapOf("Prefer" to "return=representation")
        )
        if (!ok(patch)) return@withContext null
        if (rows(patch.second)?.size == 1) return@withContext next
        // An account from before this table existed has no row to change yet.
        val made = Session.authedCall(
            context, "POST", "rest/v1/user_privacy_settings", "application/json",
            body.put("user_id", s.id).toString().toByteArray(), mapOf("Prefer" to "return=minimal")
        )
        if (ok(made)) next else null
    }

    suspend fun setNearbyLocation(context: Context, geohash: String, region: String?): Boolean = withContext(Dispatchers.IO) {
        val body = JSONObject().put("p_geohash", geohash)
        if (region.isNullOrBlank()) body.put("p_region", JSONObject.NULL) else body.put("p_region", region)
        ok(rpc(context, "set_nearby_location", body))
    }

    /**
     * New activity, then conversations with something unread. A message also leaves a notification behind, so
     * those are skipped or one message would count twice and stay counted after it was read.
     */
    suspend fun unreadCounts(context: Context): Pair<Int, Int>? = withContext(Dispatchers.IO) {
        val s = Session.ensure(context) ?: return@withContext null
        val (code, text) = rpc(context, "unread_counts", JSONObject())
        if (code !in 200..299) return@withContext null
        val o = rows(text)?.firstOrNull() ?: return@withContext null
        val activity = rest("GET", "notifications?recipient_id=eq.${s.id}&read_at=is.null&kind=neq.message&select=id&limit=20", token = s.token)
        val fresh = if (ok(activity)) rows(activity.second)?.size else null
        val followers = fetchFollowers(context).orEmpty().count { it.unread }
        (fresh ?: o.optInt("notifications")) + followers to o.optInt("messages")
    }

    /** Null when the answer isn't a list, such as an error message. */
    private fun rows(text: String): List<JSONObject>? =
        runCatching { JSONArray(text).let { a -> List(a.length()) { a.getJSONObject(it) } } }.getOrNull()

    /**
     * New followers, shaped like notifications. The server doesn't send one for a follow, but it does say who
     * follows you and since when. What has been seen is remembered on this phone.
     */
    suspend fun fetchFollowers(context: Context): List<OrbitNotice>? = withContext(Dispatchers.IO) {
        val s = me(context) ?: return@withContext null
        val path = "follows?followed_id=eq.${s.id}&select=follower_handle,created_at&order=created_at.desc&limit=50"
        val (code, text) = shown(context, path, s.token != null) { rest("GET", path, token = s.token) }
        if (code !in 200..299) return@withContext null
        val seen = followersSeen(context, s.id)
        rows(text)?.map { o ->
            val handle = o.optString("follower_handle")
            val at = o.optString("created_at")
            OrbitNotice("follow-$handle", "follow", "", handle, null, null, at, LiveLogic.parseTimeMs(at) > seen)
        }
    }

    private fun followersSeen(c: Context, userId: String): Long {
        val prefs = c.getSharedPreferences("orbit_inbox", Context.MODE_PRIVATE)
        val key = "followers_seen_$userId"
        // The first time, everyone who already follows is old news.
        if (!prefs.contains(key)) prefs.edit().putLong(key, System.currentTimeMillis()).apply()
        return prefs.getLong(key, 0L)
    }

    /** Videos behind a set of notifications, by id. The ones that can't be read are left out. */
    suspend fun fetchPostsById(context: Context, ids: Collection<String>): Map<String, FeedPost> = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext emptyMap()
        val token = Session.ensure(context)?.token
        val account = Session.userId(context)
        val (code, text) = if (Net.offline) 0 to "" else rest("GET", "posts?id=in.(${ids.joinToString(",") { q(it) }})&select=*", token = token)
        // Kept one by one, because the same set is hardly ever asked for twice.
        if (code == 0) return@withContext ids.mapNotNull { id ->
            Kept.answer(context, account, "post $id")?.let { runCatching { id to parsePost(JSONObject(it)) }.getOrNull() }
        }.toMap()
        if (code !in 200..299) return@withContext emptyMap()
        rows(text).orEmpty().mapNotNull { o ->
            runCatching { o.getString("id") to parsePost(o) }.getOrNull()?.also { Kept.keepAnswer(context, account, "post ${it.first}", o.toString()) }
        }.toMap()
    }

    suspend fun fetchNotifications(context: Context): List<OrbitNotice>? = withContext(Dispatchers.IO) {
        val s = me(context) ?: return@withContext null
        val path = "notifications?recipient_id=eq.${s.id}&select=id,kind,body,post_id,conversation_id,created_at,read_at,actor:orbit_profiles!notifications_actor_id_fkey(username)&order=created_at.desc&limit=50"
        val (code, text) = shown(context, path, s.token != null) { rest("GET", path, token = s.token) }
        if (code == 0) return@withContext null
        if (code !in 200..299) {
            // Embed name can differ; fall back to actor_id only.
            val fallback = rest(
                "GET",
                "notifications?recipient_id=eq.${s.id}&select=id,kind,body,actor_id,post_id,conversation_id,created_at,read_at&order=created_at.desc&limit=50",
                token = s.token
            )
            if (!ok(fallback)) return@withContext null
            return@withContext parseNotices(fallback.second, emptyMap())
        }
        parseNotices(text, emptyMap())
    }

    private fun parseNotices(text: String, handles: Map<String, String>): List<OrbitNotice> {
        return rows(text).orEmpty().map { o ->
            val actor = o.optJSONObject("actor")?.optString("username")
                ?: handles[o.optString("actor_id")].orEmpty()
            OrbitNotice(
                id = o.getString("id"),
                kind = o.optString("kind"),
                body = o.optString("body"),
                actorHandle = actor.ifBlank { "someone" },
                postId = o.optString("post_id").takeIf { it.isNotBlank() && it != "null" },
                conversationId = o.optString("conversation_id").takeIf { it.isNotBlank() && it != "null" },
                createdAt = o.optString("created_at"),
                unread = o.isNull("read_at")
            )
        }
    }

    /** Sends alerts for the signed-in person to this phone from now on. */
    suspend fun registerPhone(context: Context, address: String): Boolean = withContext(Dispatchers.IO) {
        ok(rpc(context, "register_phone", JSONObject().put("p_token", address)))
    }

    /** What someone wrote, for an alert that only said that they did. Null when it can't be read now. */
    suspend fun noticeWords(context: Context, id: String): String? = withContext(Dispatchers.IO) {
        val s = Session.ensure(context) ?: return@withContext null
        val got = rest("GET", "notifications?id=eq.${q(id)}&recipient_id=eq.${s.id}&select=body", token = s.token)
        if (!ok(got)) null else rows(got.second)?.firstOrNull()?.optString("body")?.replace(Regex("\\s+"), " ")?.trim()
    }

    suspend fun markNotificationsRead(context: Context): Boolean = withContext(Dispatchers.IO) {
        val done = ok(rpc(context, "mark_notifications_read", JSONObject().put("p_ids", JSONObject.NULL)))
        if (done) Session.userId(context)?.let { id ->
            context.getSharedPreferences("orbit_inbox", Context.MODE_PRIVATE).edit().putLong("followers_seen_$id", System.currentTimeMillis()).apply()
        }
        done
    }

    suspend fun fetchConversations(context: Context): List<ConversationPreview>? = withContext(Dispatchers.IO) {
        val s = me(context) ?: return@withContext null
        val minePath = "conversation_participants?user_id=eq.${s.id}&select=conversation_id,last_read_at,conversations(id,last_message_at,last_preview)"
        val mine = shown(context, minePath, s.token != null) { rest("GET", minePath, token = s.token) }
        if (!ok(mine)) return@withContext null
        val own = rows(mine.second) ?: return@withContext null
        if (own.isEmpty()) return@withContext emptyList()
        // One request for everyone's names. One per conversation made a full inbox slow, and a dropped one crashed it.
        val ids = own.joinToString(",") { it.optString("conversation_id") }
        val othersPath = "conversation_participants?conversation_id=in.($ids)&user_id=neq.${s.id}&select=conversation_id,user_id,orbit_profiles(username)"
        val others = shown(context, othersPath, s.token != null) { rest("GET", othersPath, token = s.token) }
        if (!ok(others)) return@withContext null
        val people = (rows(others.second) ?: return@withContext null).associateBy { it.optString("conversation_id") }
        own.map { row ->
            val cid = row.optString("conversation_id")
            val conv = row.optJSONObject("conversations")
            val other = people[cid]
            val lastAt = conv?.optString("last_message_at").orEmpty().takeIf { it != "null" }.orEmpty()
            ConversationPreview(
                id = cid,
                otherId = other?.optString("user_id").orEmpty(),
                otherHandle = other?.optJSONObject("orbit_profiles")?.optString("username").orEmpty().ifBlank { "orbit" },
                preview = conv?.optString("last_preview").orEmpty(),
                lastAt = lastAt,
                unread = lastAt.isNotBlank() && LiveLogic.parseTimeMs(lastAt) > LiveLogic.parseTimeMs(row.optString("last_read_at"))
            )
        }.sortedByDescending { LiveLogic.parseTimeMs(it.lastAt) }
    }

    suspend fun openConversation(context: Context, otherId: String): Answer<String> = withContext(Dispatchers.IO) {
        answer(rpc(context, "open_conversation", JSONObject().put("p_other", otherId))) { it.trim().trim('"') }
    }

    suspend fun fetchMessages(context: Context, conversationId: String): List<ChatMessage>? = withContext(Dispatchers.IO) {
        val s = me(context) ?: return@withContext null
        val path = "messages?conversation_id=eq.$conversationId&select=id,sender_id,body,created_at&order=created_at.desc&limit=200"
        val (code, text) = shown(context, path, s.token != null) { rest("GET", path, token = s.token) }
        if (code !in 200..299) return@withContext null
        // The newest 200, oldest first. Asking for the oldest left long chats stuck in the past.
        rows(text)?.asReversed()?.map { o ->
            ChatMessage(
                id = o.getString("id"),
                senderId = o.getString("sender_id"),
                body = o.optString("body"),
                createdAt = o.optString("created_at"),
                mine = o.getString("sender_id") == s.id
            )
        }
    }

    suspend fun sendMessage(context: Context, conversationId: String, body: String): Answer<ChatMessage> = withContext(Dispatchers.IO) {
        answer(rpc(context, "send_message", JSONObject().put("p_conversation", conversationId).put("p_body", body))) { text ->
            val o = JSONObject(text)
            ChatMessage(o.getString("id"), o.getString("sender_id"), o.optString("body"), o.optString("created_at"), true)
        }
    }

    suspend fun markConversationRead(context: Context, conversationId: String): Boolean = withContext(Dispatchers.IO) {
        ok(rpc(context, "mark_conversation_read", JSONObject().put("p_conversation", conversationId)))
    }

    internal suspend fun searchProfiles(context: Context?, query: String): List<SearchCreator> = withContext(Dispatchers.IO) {
        val qtext = query.trim().replace("%", "").replace("*", "")
        if (qtext.length < 2) return@withContext emptyList()
        val (code, text) = rest(
            "GET",
            "orbit_profiles?or=(username.ilike.*${q(qtext)}*,display_name.ilike.*${q(qtext)}*)&select=username,display_name,bio&limit=20",
            token = token(context)
        )
        if (code !in 200..299) error("HTTP $code")
        val arr = JSONArray(text)
        List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            SearchCreator(o.optString("username"), o.optString("display_name"), o.optString("bio"))
        }.filter { it.username.isNotBlank() }
    }

    internal suspend fun searchPosts(context: Context?, query: String): List<FeedPost> = withContext(Dispatchers.IO) {
        val qtext = query.trim().replace("%", "").replace("*", "")
        if (qtext.length < 2) return@withContext emptyList()
        val (code, text) = rest(
            "GET",
            "posts?select=*&status=eq.published&or=(caption.ilike.*${q(qtext)}*,author_handle.ilike.*${q(qtext)}*)&order=created_at.desc&limit=30",
            token = token(context)
        )
        if (code !in 200..299) error("HTTP $code")
        parsePosts(text).filter { it.status == "published" }
    }

    suspend fun lookupUserId(handle: String, context: Context? = null): String? = withContext(Dispatchers.IO) {
        val (code, text) = rest(
            "GET",
            "orbit_profiles?username=eq.${q(handle)}&select=id",
            token = token(context)
        )
        if (code !in 200..299) return@withContext null
        JSONArray(text).optJSONObject(0)?.optString("id")
    }

    private fun parseTime(raw: String): Long {
        if (raw.isBlank()) return System.currentTimeMillis()
        // Not java.time: it is missing on Android 7, where every comment looked brand new.
        return LiveLogic.parseTimeMs(raw).takeIf { it > 0L } ?: System.currentTimeMillis()
    }
}
