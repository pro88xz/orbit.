package com.orbit.social

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/** An upload problem with a message that is safe to show to the person. */
class UploadException(message: String) : Exception(message)

object SupabaseApi {
    /** Must match the bucket limit set in supabase/schema.sql. */
    const val MAX_VIDEO_BYTES = 50L * 1024 * 1024

    /**
     * Uploads [uri] to the public "videos" bucket under uploads/, then inserts the feed row so the
     * video is live straight away. [onProgress] gets 0f..1f while the bytes are sent.
     */
    suspend fun publishVideo(
        resolver: ContentResolver,
        uri: Uri,
        caption: String,
        handle: String,
        onProgress: (Float) -> Unit
    ): FeedPost = withContext(Dispatchers.IO) {
        val mime = resolver.getType(uri)?.takeIf { it.startsWith("video/") } ?: "video/mp4"
        val ext = when (mime) {
            "video/quicktime" -> "mov"
            "video/webm" -> "webm"
            "video/3gpp" -> "3gp"
            "video/x-matroska" -> "mkv"
            else -> "mp4"
        }
        val size = resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L
        } ?: -1L
        if (size > MAX_VIDEO_BYTES) {
            throw UploadException("That video is ${size / 1_048_576} MB. Orbit accepts videos up to 50 MB.")
        }

        val path = "uploads/${UUID.randomUUID()}.$ext"
        val conn = URL("${BuildConfig.SUPABASE_URL}/storage/v1/object/videos/$path").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = 15_000
            conn.readTimeout = 60_000
            conn.setRequestProperty("apikey", BuildConfig.SUPABASE_KEY)
            conn.setRequestProperty("Content-Type", mime)
            conn.setRequestProperty("x-upsert", "false")
            // Stream straight from the file so a large video never has to fit in memory.
            if (size > 0) conn.setFixedLengthStreamingMode(size) else conn.setChunkedStreamingMode(64 * 1024)
            val input = resolver.openInputStream(uri) ?: throw UploadException("Couldn't open that video.")
            input.use { src ->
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
                        if (size > 0) {
                            val p = (sent.toFloat() / size).coerceIn(0f, 1f)
                            if (p - lastReport >= 0.01f) { lastReport = p; onProgress(p) }
                        }
                    }
                }
            }
            if (conn.responseCode !in 200..299) throw UploadException(describe("Upload", conn))
        } finally {
            conn.disconnect()
        }
        onProgress(1f)

        val publicUrl = "${BuildConfig.SUPABASE_URL}/storage/v1/object/public/videos/$path"
        val body = JSONObject()
            .put("author_handle", handle)
            .put("caption", caption)
            .put("video_url", publicUrl)
            .toString()
        val post = URL("${BuildConfig.SUPABASE_URL}/rest/v1/posts").openConnection() as HttpURLConnection
        try {
            post.requestMethod = "POST"
            post.doOutput = true
            post.connectTimeout = 15_000
            post.readTimeout = 15_000
            post.setRequestProperty("apikey", BuildConfig.SUPABASE_KEY)
            post.setRequestProperty("Content-Type", "application/json")
            post.setRequestProperty("Prefer", "return=minimal")
            post.outputStream.use { it.write(body.toByteArray()) }
            if (post.responseCode !in 200..299) throw UploadException(describe("Publishing", post))
        } finally {
            post.disconnect()
        }
        FeedPost(
            handle = handle, subtitle = "", title = "", description = caption,
            likes = "0", comments = "0", videoUrl = publicUrl
        )
    }

    private fun describe(what: String, conn: HttpURLConnection): String {
        val raw = runCatching { conn.errorStream?.bufferedReader()?.use { it.readText() } }.getOrNull().orEmpty()
        val detail = runCatching { JSONObject(raw).optString("message").ifBlank { null } }.getOrNull()
        return when (conn.responseCode) {
            413 -> "$what failed: the video is too large (limit 50 MB)."
            415 -> "$what failed: that video format isn't supported."
            else -> "$what failed (HTTP ${conn.responseCode})" + (detail?.let { ": $it" } ?: ".")
        }
    }

    suspend fun fetchPosts(): List<FeedPost> = withContext(Dispatchers.IO) {
        val url = URL("${BuildConfig.SUPABASE_URL}/rest/v1/posts?select=*&order=created_at.desc&limit=50")
        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.setRequestProperty("apikey", BuildConfig.SUPABASE_KEY)
            conn.connectTimeout = 10_000
            conn.readTimeout = 10_000
            if (conn.responseCode !in 200..299) error("Supabase HTTP ${conn.responseCode}")
            val arr = JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
            List(arr.length()) { i ->
                val o = arr.getJSONObject(i)
                FeedPost(
                    handle = o.getString("author_handle"),
                    subtitle = "",
                    title = "",
                    description = o.optString("caption"),
                    likes = compact(o.optInt("like_count")),
                    comments = compact(o.optInt("comment_count")),
                    videoUrl = o.getString("video_url")
                )
            }
        } finally {
            conn.disconnect()
        }
    }

    fun compact(n: Int) = if (n >= 1000) "%.1fk".format(n / 1000.0) else n.toString()

    // ───────────── Follows, likes and profile counts ─────────────
    // Changes go through database functions (see supabase/schema.sql). They are safe to repeat.
    // Every call returns null/false when the phone is offline, so the caller simply tries again later.

    private fun send(method: String, path: String, body: String? = null): String? {
        val conn = URL("${BuildConfig.SUPABASE_URL}/rest/v1/$path").openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = method
            conn.setRequestProperty("apikey", BuildConfig.SUPABASE_KEY)
            conn.connectTimeout = 10_000
            conn.readTimeout = 10_000
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toByteArray()) }
            }
            if (conn.responseCode !in 200..299) null
            else conn.inputStream.bufferedReader().use { it.readText() }
        } catch (e: java.io.IOException) {
            null
        } finally {
            conn.disconnect()
        }
    }

    private fun q(v: String) = java.net.URLEncoder.encode(v, "UTF-8")

    suspend fun setFollow(me: String, other: String, on: Boolean): Boolean = withContext(Dispatchers.IO) {
        send("POST", "rpc/set_follow", JSONObject().put("p_follower", me).put("p_followed", other).put("p_on", on).toString()) != null
    }

    suspend fun setLike(videoUrl: String, me: String, on: Boolean): Boolean = withContext(Dispatchers.IO) {
        send("POST", "rpc/set_like", JSONObject().put("p_video_url", videoUrl).put("p_liker", me).put("p_on", on).toString()) != null
    }

    /** Handles this person follows, as the server has them. Null if the server could not be reached. */
    suspend fun remoteFollowing(me: String): Set<String>? = withContext(Dispatchers.IO) {
        send("GET", "follows?follower_handle=eq.${q(me)}&select=followed_handle")?.let { t ->
            val a = JSONArray(t); (0 until a.length()).map { a.getJSONObject(it).getString("followed_handle") }.toSet()
        }
    }

    /** Video URLs this person has liked, as the server has them. Null if the server could not be reached. */
    suspend fun remoteLikes(me: String): Set<String>? = withContext(Dispatchers.IO) {
        send("GET", "post_likes?liker_handle=eq.${q(me)}&select=posts(video_url)")?.let { t ->
            val a = JSONArray(t)
            (0 until a.length()).mapNotNull { a.getJSONObject(it).optJSONObject("posts")?.optString("video_url") }.toSet()
        }
    }

    /** (followers, likes received across all of this handle's videos), or null if offline. */
    suspend fun profileCounts(handle: String): Pair<Int, Int>? = withContext(Dispatchers.IO) {
        send("POST", "rpc/profile_counts", JSONObject().put("p_handle", handle).toString())?.let { t ->
            val o = JSONArray(t).getJSONObject(0); o.getInt("followers") to o.getInt("likes")
        }
    }
}
