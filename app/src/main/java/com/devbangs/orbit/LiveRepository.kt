package com.devbangs.orbit

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal object LiveRepository {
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
        return runCatching {
            Session.call(
                method, "rest/v1/$path", token, if (body != null) "application/json" else null,
                body?.toByteArray(), headers
            )
        }.getOrDefault(0 to "")
    }

    private fun ok(pair: Pair<Int, String>) = pair.first in 200..299

    private fun arr(text: String) = runCatching { JSONArray(text) }.getOrElse { JSONArray() }

    private fun <T> parseRows(text: String, parse: (JSONObject) -> T): List<T> {
        val a = arr(text)
        return List(a.length()) { i ->
            runCatching { a.optJSONObject(i)?.let(parse) }.getOrNull()
        }.filterNotNull()
    }

    private fun <T> parseFirst(text: String, parse: (JSONObject) -> T): T? =
        parseRows(text, parse).firstOrNull()

    private fun session(context: Context): Session.Info? =
        runCatching { Session.ensure(context) }.getOrNull()

    /** Null when the list could not be read, so a weak signal does not look like nobody being live. */
    suspend fun fetchLiveStreams(context: Context?): List<LiveStream>? = withContext(Dispatchers.IO) {
        val (code, text) = rest(
            "GET",
            "live_streams?status=eq.live&select=*&order=started_at.desc&limit=40",
            token = token(context)
        )
        if (code !in 200..299) return@withContext null
        parseRows(text, LiveLogic::parseStream).filter { it.live }
    }

    suspend fun fetchStream(context: Context?, id: String): LiveStream? = withContext(Dispatchers.IO) {
        val (code, text) = rest("GET", "live_streams?id=eq.${q(id)}&select=*", token = token(context))
        if (code !in 200..299) return@withContext null
        parseFirst(text, LiveLogic::parseStream)
    }

    suspend fun createStream(context: Context, draft: LiveStudioDraft): LiveStream? = withContext(Dispatchers.IO) {
        runCatching {
            val s = session(context) ?: return@runCatching null
            val profile = runCatching { ProfileData.fetchMine(context) }.getOrNull()
            val handle = profile?.optString("username")?.takeIf { it.isNotBlank() } ?: deviceHandle(context)
            val avatar = profile?.optString("avatar_url").orEmpty().takeIf { it.isNotBlank() && it != "null" }
            // One live per host. A crash can leave an old one behind that still says LIVE.
            rest(
                "PATCH", "live_streams?host_id=eq.${s.id}&status=eq.live",
                JSONObject().put("status", "ended").put("ended_at", LiveLogic.utcNowIso()).toString(), s.token, "return=minimal"
            )
            val room = "orbit-${UUID.randomUUID()}"
            val body = JSONObject()
                .put("host_id", s.id)
                .put("host_handle", handle)
                .put("room_name", room)
                .put("title", LiveLogic.sanitizeTitle(draft.title).ifBlank { "Live on Orbit" })
                .put("topic", draft.topic.ifBlank { "General" })
                .put("visibility", if (draft.visibility == "followers") "followers" else "public")
                .put("status", "live")
                .put("allow_guests", draft.allowGuests)
                .put("slow_mode_seconds", draft.slowModeSeconds.coerceIn(0, 60))
                .put("viewer_count", 1)
                .put("peak_viewers", 1)
            if (avatar != null) body.put("host_avatar_url", avatar)
            val (code, text) = rest("POST", "live_streams", body.toString(), s.token, "return=representation")
            if (code !in 200..299) return@runCatching null
            parseFirst(text, LiveLogic::parseStream)
        }.getOrNull()
    }

    suspend fun endStream(context: Context, streamId: String): LiveStream? = withContext(Dispatchers.IO) {
        val s = session(context) ?: return@withContext null
        val body = JSONObject()
            .put("status", "ended")
            .put("ended_at", LiveLogic.utcNowIso())
            .toString()
        val (code, text) = rest(
            "PATCH", "live_streams?id=eq.${q(streamId)}", body, s.token, "return=representation"
        )
        if (code !in 200..299) return@withContext fetchStream(context, streamId)
        parseFirst(text, LiveLogic::parseStream)
    }

    /** True once the server has it down as ended, or no longer has it at all. */
    suspend fun confirmEnded(context: Context, streamId: String): Boolean = withContext(Dispatchers.IO) {
        val s = session(context) ?: return@withContext false
        val body = JSONObject().put("status", "ended").put("ended_at", LiveLogic.utcNowIso()).toString()
        ok(rest("PATCH", "live_streams?id=eq.${q(streamId)}&status=eq.live", body, s.token, "return=minimal"))
    }

    /** The username behind an account, so nobody can send a question under someone else's name. */
    suspend fun handleOf(context: Context, userId: String): String? = withContext(Dispatchers.IO) {
        val (code, text) = rest("GET", "orbit_profiles?id=eq.${q(userId)}&select=username", token = session(context)?.token)
        if (code !in 200..299) return@withContext null
        parseFirst(text) { it.optString("username") }?.takeIf { it.isNotBlank() && it != "null" }
    }

    suspend fun pinMessage(context: Context, streamId: String, message: LiveMessage?): Boolean = withContext(Dispatchers.IO) {
        val s = session(context) ?: return@withContext false
        val body = JSONObject()
        if (message == null) {
            body.put("pinned_message_id", JSONObject.NULL).put("pinned_message_text", JSONObject.NULL)
        } else {
            body.put("pinned_message_id", message.id).put("pinned_message_text", message.body)
        }
        ok(rest("PATCH", "live_streams?id=eq.${q(streamId)}", body.toString(), s.token, "return=minimal"))
    }

    suspend fun updateViewerCount(context: Context, streamId: String, count: Int): Boolean = withContext(Dispatchers.IO) {
        val s = session(context) ?: return@withContext false
        val body = JSONObject().put("p_stream_id", streamId).put("p_count", count.coerceAtLeast(0))
        ok(rest("POST", "rpc/update_live_viewer_count", body.toString(), s.token))
    }

    suspend fun fetchMessages(context: Context?, streamId: String): List<LiveMessage> = withContext(Dispatchers.IO) {
        val (code, text) = rest(
            "GET",
            "live_messages?stream_id=eq.${q(streamId)}&select=*&order=created_at.desc&limit=100",
            token = token(context)
        )
        if (code !in 200..299) return@withContext emptyList()
        parseRows(text, LiveLogic::parseMessage)
    }

    suspend fun sendMessage(context: Context, stream: LiveStream, body: String, role: LiveRole): LiveMessage? =
        withContext(Dispatchers.IO) {
            val s = session(context) ?: return@withContext null
            val payload = JSONObject()
                .put("stream_id", stream.id)
                .put("user_id", s.id)
                .put("author_handle", deviceHandle(context))
                .put("author_role", when (role) {
                    LiveRole.Host -> "host"
                    LiveRole.Cohost -> "cohost"
                    LiveRole.Viewer -> "viewer"
                })
                .put("body", LiveLogic.sanitizeBody(body))
            val (code, text) = rest("POST", "live_messages", payload.toString(), s.token, "return=representation")
            if (code !in 200..299) return@withContext null
            parseFirst(text, LiveLogic::parseMessage)
        }

    suspend fun fetchActivePoll(context: Context?, streamId: String): LivePoll? = withContext(Dispatchers.IO) {
        val (code, text) = rest(
            "GET",
            "live_polls?stream_id=eq.${q(streamId)}&is_active=eq.true&select=*&order=created_at.desc&limit=1",
            token = token(context)
        )
        if (code !in 200..299) return@withContext null
        parseFirst(text, LiveLogic::parsePoll)
    }

    suspend fun fetchVotes(context: Context?, pollId: String): List<LivePollVote> = withContext(Dispatchers.IO) {
        val (code, text) = rest(
            "GET",
            "live_poll_votes?poll_id=eq.${q(pollId)}&select=poll_id,user_id,option_index",
            token = token(context)
        )
        if (code !in 200..299) return@withContext emptyList()
        parseRows(text, LiveLogic::parseVote)
    }

    suspend fun launchPoll(context: Context, streamId: String, question: String, options: List<String>): LivePoll? =
        withContext(Dispatchers.IO) {
            val s = session(context) ?: return@withContext null
            val opts = JSONArray()
            options.map { it.trim() }.filter { it.isNotEmpty() }.forEach { opts.put(it) }
            if (!LiveLogic.validPoll(question, options)) return@withContext null
            rest(
                "PATCH",
                "live_polls?stream_id=eq.${q(streamId)}&is_active=eq.true",
                JSONObject().put("is_active", false).put("closed_at", LiveLogic.utcNowIso()).toString(),
                s.token,
                "return=minimal"
            )
            val body = JSONObject()
                .put("stream_id", streamId)
                .put("host_id", s.id)
                .put("question", question.trim())
                .put("options", opts)
                .put("is_active", true)
            val (code, text) = rest("POST", "live_polls", body.toString(), s.token, "return=representation")
            if (code !in 200..299) return@withContext null
            parseFirst(text, LiveLogic::parsePoll)
        }

    suspend fun closePoll(context: Context, pollId: String): Boolean = withContext(Dispatchers.IO) {
        val s = session(context) ?: return@withContext false
        val body = JSONObject().put("is_active", false).put("closed_at", LiveLogic.utcNowIso())
        ok(rest("PATCH", "live_polls?id=eq.${q(pollId)}", body.toString(), s.token, "return=minimal"))
    }

    suspend fun vote(context: Context, pollId: String, optionIndex: Int): Boolean = withContext(Dispatchers.IO) {
        val s = session(context) ?: return@withContext false
        val body = JSONObject()
            .put("poll_id", pollId)
            .put("user_id", s.id)
            .put("option_index", optionIndex)
        val insert = rest("POST", "live_poll_votes", body.toString(), s.token, "return=minimal")
        if (ok(insert)) return@withContext true
        ok(
            rest(
                "PATCH",
                "live_poll_votes?poll_id=eq.${q(pollId)}&user_id=eq.${s.id}",
                JSONObject().put("option_index", optionIndex).toString(),
                s.token,
                "return=minimal"
            )
        )
    }

    /** Null when the list could not be read. An empty stage and a lost signal must not look the same. */
    suspend fun fetchGuests(context: Context, streamId: String): List<LiveGuest>? = withContext(Dispatchers.IO) {
        val t = session(context)?.token ?: return@withContext null
        val (code, text) = rest(
            "GET",
            "live_guests?stream_id=eq.${q(streamId)}&select=*&order=requested_at.asc",
            token = t
        )
        if (code !in 200..299) return@withContext null
        parseRows(text, LiveLogic::parseGuest)
    }

    suspend fun requestSeat(context: Context, streamId: String): LiveGuest? = withContext(Dispatchers.IO) {
        val s = session(context) ?: return@withContext null
        val profile = runCatching { ProfileData.fetchMine(context) }.getOrNull()
        val handle = profile?.optString("username")?.takeIf { it.isNotBlank() } ?: deviceHandle(context)
        val avatar = profile?.optString("avatar_url").orEmpty().takeIf { it.isNotBlank() && it != "null" }
        val body = JSONObject()
            .put("stream_id", streamId)
            .put("user_id", s.id)
            .put("user_handle", handle)
            .put("status", "requested")
        if (avatar != null) body.put("user_avatar_url", avatar)
        val insert = rest("POST", "live_guests", body.toString(), s.token, "return=representation")
        if (ok(insert)) return@withContext parseFirst(insert.second, LiveLogic::parseGuest)
        val patch = rest(
            "PATCH",
            "live_guests?stream_id=eq.${q(streamId)}&user_id=eq.${s.id}",
            JSONObject().put("status", "requested").put("updated_at", LiveLogic.utcNowIso()).toString(),
            s.token,
            "return=representation"
        )
        if (!ok(patch)) return@withContext null
        parseFirst(patch.second, LiveLogic::parseGuest)
    }

    suspend fun setGuestStatus(context: Context, guestId: String, status: LiveGuestStatus): Boolean =
        withContext(Dispatchers.IO) {
            val s = session(context) ?: return@withContext false
            val body = JSONObject()
                .put("status", status.wire)
                .put("updated_at", LiveLogic.utcNowIso())
            ok(rest("PATCH", "live_guests?id=eq.${q(guestId)}", body.toString(), s.token, "return=minimal"))
        }

    suspend fun banUser(context: Context, streamId: String, userId: String, reason: String?): Boolean =
        withContext(Dispatchers.IO) {
            val s = session(context) ?: return@withContext false
            val body = JSONObject()
                .put("stream_id", streamId)
                .put("user_id", userId)
                .put("banned_by", s.id)
            if (!reason.isNullOrBlank()) body.put("reason", reason)
            ok(rest("POST", "live_bans", body.toString(), s.token, "return=minimal"))
        }

    suspend fun isBanned(context: Context, streamId: String): Boolean = withContext(Dispatchers.IO) {
        val s = session(context) ?: return@withContext false
        val (code, text) = rest(
            "GET",
            "live_bans?stream_id=eq.${q(streamId)}&user_id=eq.${s.id}&select=user_id",
            token = s.token
        )
        code in 200..299 && arr(text).length() > 0
    }

    suspend fun incrementReactions(context: Context, streamId: String, delta: Int = 1): Int? =
        withContext(Dispatchers.IO) {
            val s = session(context) ?: return@withContext null
            val body = JSONObject().put("p_stream_id", streamId).put("p_delta", delta.coerceIn(1, 20))
            val (code, text) = rest("POST", "rpc/increment_live_reactions", body.toString(), s.token)
            if (code !in 200..299) return@withContext null
            text.trim().toIntOrNull()
        }

    suspend fun fetchToken(context: Context, streamId: String, role: LiveRole): LiveTokenReply =
        withContext(Dispatchers.IO) {
            val body = JSONObject().put("stream_id", streamId).put("role", role.wire)
            val (code, text) = runCatching {
                Session.authedCall(
                    context, "POST", "functions/v1/live-token", "application/json",
                    body.toString().toByteArray()
                )
            }.getOrDefault(0 to "")
            LiveLogic.tokenReply(code, text, role)
        }

    suspend fun myGuestRow(context: Context, streamId: String): LiveGuest? = withContext(Dispatchers.IO) {
        val s = session(context) ?: return@withContext null
        val (code, text) = rest(
            "GET",
            "live_guests?stream_id=eq.${q(streamId)}&user_id=eq.${s.id}&select=*",
            token = s.token
        )
        if (code !in 200..299) return@withContext null
        parseFirst(text, LiveLogic::parseGuest)
    }
}
