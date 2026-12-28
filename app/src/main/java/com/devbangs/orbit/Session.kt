package com.devbangs.orbit

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Signed-in Supabase session. Access tokens last an hour, so callers refresh before writes. */
internal object Session {
    data class Info(val token: String, val id: String, val googlePhoto: String)

    /** Refresh a minute before the JWT expires so writes never leave as anon. */
    const val REFRESH_SKEW_MS = 60_000L

    private val refreshLock = Any()

    /** True when the last try to renew the sign-in never reached the server. That is a bad signal, not being signed out. */
    @Volatile var unreachable = false
        private set

    fun prefs(c: Context) = c.getSharedPreferences("orbit", Context.MODE_PRIVATE)

    fun access(c: Context): String? = prefs(c).getString("auth_access", null)?.takeIf { it.isNotBlank() }

    fun userId(c: Context): String? = prefs(c).getString("auth_uid", null)?.takeIf { it.isNotBlank() }

    fun signedIn(c: Context) = Auth.email(c) != null && !prefs(c).getString("auth_refresh", null).isNullOrBlank()

    fun bearer(token: String?): String? = token?.takeIf { it.isNotBlank() }?.let { "Bearer $it" }

    fun jwtExpiryMs(token: String): Long? {
        val payload = decodeJwtPayload(token) ?: return null
        val exp = runCatching { JSONObject(payload).optLong("exp") }.getOrDefault(0L)
        return exp.takeIf { it > 0L }?.times(1000L)
    }

    fun needsRefresh(
        token: String?,
        nowMs: Long = System.currentTimeMillis(),
        skewMs: Long = REFRESH_SKEW_MS
    ): Boolean {
        if (token.isNullOrBlank()) return true
        val exp = jwtExpiryMs(token) ?: return false
        return nowMs + skewMs >= exp
    }

    fun authFailure(code: Int, text: String): Boolean {
        if (code == 401 || code == 403) return true
        val lower = text.lowercase()
        return "permission denied" in lower || "jwt expired" in lower || "invalid jwt" in lower ||
            "not authenticated" in lower
    }

    /** REST object path for the profiles bucket: profiles/<uid>/<column>.jpg */
    fun profileStoragePath(uid: String, column: String) = "profiles/$uid/$column.jpg"

    /** Object path inside the videos bucket: uploads/<uid>/<file> */
    fun videoStoragePath(uid: String, fileName: String) = "uploads/$uid/$fileName"

    fun call(
        method: String,
        path: String,
        token: String?,
        type: String? = null,
        body: ByteArray? = null,
        headers: Map<String, String> = emptyMap()
    ): Pair<Int, String> {
        var conn: HttpURLConnection? = null
        return try {
            conn = URL("${BuildConfig.SUPABASE_URL}/$path").openConnection() as HttpURLConnection
            conn.requestMethod = method
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.setRequestProperty("apikey", BuildConfig.SUPABASE_KEY)
            bearer(token)?.let { conn.setRequestProperty("Authorization", it) }
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            if (body != null) {
                conn.doOutput = true
                if (type != null) conn.setRequestProperty("Content-Type", type)
                conn.outputStream.use { it.write(body) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            normalizeResponse(code, stream?.bufferedReader()?.use { it.readText() }.orEmpty())
        } catch (e: java.io.IOException) {
            0 to ""
        } catch (e: RuntimeException) {
            // NetworkOnMainThreadException and SecurityException are not IOExceptions. A request that
            // cannot be made is a failed request, never a reason to close the app.
            0 to ""
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * A mobile-data or Wi-Fi sign-in page answers 200 with HTML. Orbit's API only ever sends JSON, so
     * that counts as offline. Otherwise the JSON parsers throw on it.
     */
    fun normalizeResponse(code: Int, text: String): Pair<Int, String> =
        if (code in 200..299 && text.trimStart().startsWith("<")) 0 to "" else code to text

    fun current(c: Context): Info? {
        val token = access(c) ?: return null
        val id = userId(c) ?: return null
        return Info(token, id, prefs(c).getString("auth_photo", "").orEmpty())
    }

    /**
     * Returns a usable session. Refreshes when the access token is missing, expired, or near expiry.
     * If refresh fails but the stored token is still unexpired, that token is reused.
     */
    fun ensure(c: Context, force: Boolean = false): Info? {
        val existing = current(c)
        if (!force && existing != null && !needsRefresh(existing.token)) return existing
        return refresh(c, force = force) ?: existing?.takeIf { !needsRefresh(it.token, skewMs = 0L) }
    }

    fun refresh(c: Context, force: Boolean = true): Info? = synchronized(refreshLock) {
        val existing = current(c)
        if (!force && existing != null && !needsRefresh(existing.token)) return existing
        val refresh = prefs(c).getString("auth_refresh", null)?.takeIf { it.isNotBlank() } ?: return existing
            ?.takeIf { !needsRefresh(it.token, skewMs = 0L) }
        val (code, text) = call(
            "POST", "auth/v1/token?grant_type=refresh_token", null, "application/json",
            JSONObject().put("refresh_token", refresh).toString().toByteArray()
        )
        unreachable = code == 0
        if (code !in 200..299) {
            return existing?.takeIf { !needsRefresh(it.token, skewMs = 0L) }
        }
        val json = runCatching { JSONObject(text) }.getOrNull()
        val token = json?.optString("access_token").orEmpty()
        val user = json?.optJSONObject("user")
        if (json == null || token.isBlank() || user == null) {
            return existing?.takeIf { !needsRefresh(it.token, skewMs = 0L) }
        }
        val meta = user.optJSONObject("user_metadata")
        val photo = meta?.optString("avatar_url").orEmpty().ifBlank { meta?.optString("picture").orEmpty() }
        val expiresAt = json.optLong("expires_at").takeIf { it > 0L }
            ?: jwtExpiryMs(token)?.div(1000L)
            ?: ((System.currentTimeMillis() / 1000L) + json.optLong("expires_in", 3600L))
        prefs(c).edit()
            .putString("auth_access", token)
            .putString("auth_refresh", json.optString("refresh_token").ifBlank { refresh })
            .putString("auth_uid", user.getString("id"))
            .putString("auth_photo", photo)
            .putString("auth_provider", user.optJSONObject("app_metadata")?.optString("provider"))
            .putLong("auth_expires", expiresAt)
            .apply()
        return Info(token, user.getString("id"), photo)
    }

    /** Authenticated request that refreshes first and retries once after 401/403/permission denied. */
    fun authedCall(
        c: Context,
        method: String,
        path: String,
        type: String? = null,
        body: ByteArray? = null,
        headers: Map<String, String> = emptyMap()
    ): Pair<Int, String> {
        val session = ensure(c) ?: return 401 to """{"message":"Sign in again."}"""
        val first = call(method, path, session.token, type, body, headers)
        if (!authFailure(first.first, first.second)) return first
        val renewed = refresh(c, force = true) ?: return first
        return call(method, path, renewed.token, type, body, headers)
    }

    fun errorMessage(text: String, fallback: String): String {
        val json = runCatching { JSONObject(text) }.getOrNull()
        val raw = listOf("message", "error", "msg", "hint", "details")
            .mapNotNull { json?.optString(it)?.takeIf { s -> s.isNotBlank() && s != "null" } }
            .firstOrNull()
        return raw ?: fallback
    }

    internal fun decodeJwtPayload(token: String): String? {
        val parts = token.split('.')
        if (parts.size < 2) return null
        return runCatching { String(decodeBase64Url(parts[1]), Charsets.UTF_8) }.getOrNull()
    }

    internal fun decodeBase64Url(raw: String): ByteArray {
        val cleaned = raw.replace('-', '+').replace('_', '/').filter { !it.isWhitespace() && it != '=' }
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val out = ArrayList<Byte>(cleaned.length)
        var buffer = 0
        var bits = 0
        for (ch in cleaned) {
            val value = alphabet.indexOf(ch)
            if (value < 0) continue
            buffer = (buffer shl 6) or value
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.add(((buffer shr bits) and 0xFF).toByte())
            }
        }
        return out.toByteArray()
    }
}
