package com.devbangs.orbit

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Why someone reports something. [id] is what the server stores, so it must not change. */
internal enum class ReportReason(val id: String, val label: String) {
    MinorSafety("minor_safety", "Someone under 18 is at risk"),
    SelfHarm("self_harm", "Self-harm or suicide"),
    Violence("violence", "Violence or threats"),
    Sexual("sexual", "Nudity or sexual content"),
    Harassment("harassment", "Bullying, hate or harassment"),
    Scam("scam", "Scam or spam"),
    NotOriginal("not_original", "Not their own video"),
    UnlabelledAi("unlabelled_ai", "Made with AI and not marked"),
    Other("other", "Something else");

    companion object {
        fun of(id: String): ReportReason = entries.firstOrNull { it.id == id } ?: Other
    }
}

/** What is being reported. [target] is a username for a person, otherwise an id. */
internal data class ReportTarget(val kind: String, val target: String, val handle: String)

/** One decision about this account. */
internal data class Penalty(
    val id: String, val kind: String, val action: String, val rule: ReportReason, val note: String, val snapshot: String,
    val videoUrl: String?, val until: String?, val createdAt: String, val appeal: String?, val appealStatus: String?, val appealNote: String
)

internal data class ReviewItem(
    val kind: String, val id: String, val subject: String, val snapshot: String, val videoUrl: String?,
    val reasons: List<ReportReason>, val details: List<String>, val reports: Int, val firstAt: String, val pastActions: Int
)

internal data class AppealItem(
    val id: String, val subject: String, val kind: String, val action: String, val rule: ReportReason, val note: String,
    val snapshot: String, val videoUrl: String?, val appeal: String, val appealedAt: String
)

/** Null is success, otherwise what to tell the person. */
private typealias Problem = String?

internal object TrustApi {
    private const val OFFLINE = "Couldn't reach Orbit. Try again."

    private suspend fun rpc(c: Context, name: String, body: JSONObject = JSONObject()): Pair<Int, String> = withContext(Dispatchers.IO) {
        Session.authedCall(c, "POST", "rest/v1/rpc/$name", "application/json", body.toString().toByteArray())
    }

    private suspend fun act(c: Context, name: String, body: JSONObject): Problem = problem(rpc(c, name, body))

    /** The server's own sentences are written for people. Anything else is replaced. */
    fun problem(reply: Pair<Int, String>): Problem = when {
        reply.first in 200..299 -> null
        reply.first == 0 -> OFFLINE
        else -> refusal(reply) ?: "Something went wrong. Try again."
    }

    /** Why the server said no, in its own words. Null when it didn't: it worked, there was no connection, or something broke. */
    fun refusal(reply: Pair<Int, String>): String? =
        if (reply.first !in 200..299 && "\"P0001\"" in reply.second) Session.errorMessage(reply.second, OFFLINE) else null

    fun <T> rows(reply: Pair<Int, String>, parse: (JSONObject) -> T): List<T>? {
        if (reply.first !in 200..299) return null
        return runCatching { JSONArray(reply.second).let { a -> List(a.length()) { parse(a.getJSONObject(it)) } } }.getOrNull()
    }

    private fun JSONObject.text(name: String): String = optString(name).takeIf { it != "null" }.orEmpty()
    private fun JSONObject.textOrNull(name: String): String? = text(name).takeIf { it.isNotBlank() }
    private fun JSONObject.texts(name: String): List<String> = optJSONArray(name)?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty()

    suspend fun setBlocked(c: Context, handle: String, on: Boolean): Boolean =
        rpc(c, "block_user", JSONObject().put("p_handle", handle).put("p_on", on)).first in 200..299

    suspend fun myBlocks(c: Context): List<String>? = rows(rpc(c, "my_blocks")) { it.text("username") }

    suspend fun report(c: Context, target: ReportTarget, reason: ReportReason, details: String): Problem = act(
        c, "submit_report",
        JSONObject().put("p_kind", target.kind).put("p_target", target.target).put("p_reason", reason.id).put("p_details", details.take(500))
    )

    /** Private accounts this person has asked to follow and not heard from. */
    suspend fun outgoingRequests(c: Context): List<String>? = rows(rpc(c, "my_follow_requests")) { it.text("username") }

    suspend fun followRequests(c: Context): List<SocialPerson>? = rows(rpc(c, "follow_requests_inbox")) {
        SocialPerson(it.text("id"), it.text("username"), it.text("display_name"), it.text("avatar_url"))
    }

    suspend fun answerRequest(c: Context, requesterId: String, accept: Boolean): Problem =
        act(c, "answer_follow_request", JSONObject().put("p_requester", requesterId).put("p_accept", accept))

    suspend fun standing(c: Context): List<Penalty>? = rows(rpc(c, "my_standing"), ::parsePenalty)

    fun parsePenalty(o: JSONObject) = Penalty(
        o.text("id"), o.text("target_kind"), o.text("action"), ReportReason.of(o.text("rule")), o.text("note"), o.text("snapshot"),
        o.textOrNull("video_url"), o.textOrNull("until_at"), o.text("created_at"), o.textOrNull("appeal"), o.textOrNull("appeal_status"), o.text("appeal_note")
    )

    suspend fun appeal(c: Context, id: String, text: String): Problem =
        act(c, "appeal_decision", JSONObject().put("p_action", id).put("p_text", text.take(1000)))

    /** How many things are waiting for a reviewer, or null for everyone who isn't one. */
    suspend fun reviewerWaiting(c: Context): Int? =
        rows(rpc(c, "am_i_staff")) { if (it.optBoolean("staff")) it.optInt("waiting") else -1 }?.firstOrNull()?.takeIf { it >= 0 }?.let { it + LaunchApi.queue(c).orEmpty().size }

    suspend fun reviewQueue(c: Context): List<ReviewItem>? = rows(rpc(c, "review_queue"), ::parseReview)

    fun parseReview(o: JSONObject) = ReviewItem(
        o.text("target_kind"), o.text("target_id"), o.text("subject").ifBlank { "deleted" }, o.text("snapshot"), o.textOrNull("video_url"),
        o.texts("reasons").map(ReportReason::of), o.texts("details"), o.optInt("reports"), o.text("first_at"), o.optInt("past_actions")
    )

    suspend fun decide(c: Context, item: ReviewItem, action: String, rule: ReportReason, note: String, days: Int?): Problem = act(
        c, "review_decide",
        JSONObject().put("p_kind", item.kind).put("p_target", item.id).put("p_action", action).put("p_rule", rule.id)
            .put("p_note", note.take(500)).put("p_days", days ?: JSONObject.NULL)
    )

    suspend fun appeals(c: Context): List<AppealItem>? = rows(rpc(c, "review_appeals")) { o ->
        AppealItem(
            o.text("id"), o.text("subject").ifBlank { "deleted" }, o.text("target_kind"), o.text("action"), ReportReason.of(o.text("rule")),
            o.text("note"), o.text("snapshot"), o.textOrNull("video_url"), o.text("appeal"), o.text("appealed_at")
        )
    }

    suspend fun answerAppeal(c: Context, id: String, overturn: Boolean, note: String): Problem =
        act(c, "review_answer_appeal", JSONObject().put("p_action", id).put("p_overturn", overturn).put("p_note", note.take(500)))

    /** Moves this person's files to match who may see them. True when nothing is left in the wrong place. */
    suspend fun settleMedia(c: Context): Boolean = withContext(Dispatchers.IO) {
        repeat(10) {
            val (code, text) = Session.authedCall(c, "POST", "functions/v1/secure-media", "application/json", "{}".toByteArray())
            val o = if (code in 200..299) runCatching { JSONObject(text) }.getOrNull() else null
            if (o == null || o.optInt("failed") > 0) return@withContext false
            if (!o.optBoolean("more")) return@withContext true
        }
        false
    }

    sealed interface AgeAnswer {
        /** The server has no date of birth for this account. */
        data object Open : AgeAnswer
        data class Told(val age: MyAge) : AgeAnswer
    }

    /** Null when the server couldn't be asked, which is never the same as not having answered. */
    suspend fun myAge(c: Context): AgeAnswer? = rows(rpc(c, "my_age"), ::parseAge)?.let { r -> r.firstOrNull()?.let { AgeAnswer.Told(it) } ?: AgeAnswer.Open }

    fun parseAge(o: JSONObject) = MyAge(Birthday.parse(o.textOrNull("born")), o.text("age_group"), Birthday.parse(o.textOrNull("wanted")), o.textOrNull("closes_at"))

    suspend fun setBirthDate(c: Context, born: Birthday): Problem = act(c, "set_birth_date", JSONObject().put("p_born", born.iso).put("p_rules", RULES_VERSION))

    suspend fun fixBirthDate(c: Context, born: Birthday, why: String): Problem = act(c, "fix_birth_date", JSONObject().put("p_born", born.iso).put("p_why", why.take(500)))

    suspend fun deleteVideo(c: Context, id: String): Problem = act(c, "delete_post", JSONObject().put("p_post", id))

    suspend fun deleteAccount(c: Context, username: String): Problem = withContext(Dispatchers.IO) {
        val reply = Session.authedCall(
            c, "POST", "functions/v1/orbit-delete-account", "application/json",
            JSONObject().put("username", username).toString().toByteArray()
        )
        when {
            reply.first in 200..299 -> null
            reply.first == 0 -> OFFLINE
            reply.first == 404 -> "Deleting an account isn't switched on yet. Nothing was removed."
            else -> Session.errorMessage(reply.second, "Couldn't delete your account. Nothing was removed.")
        }
    }
}
