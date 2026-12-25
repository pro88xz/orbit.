package com.orbit.social

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Signed-in Supabase session. Access tokens last an hour, so callers refresh before writes. */
internal object Session {
    data class Info(val token: String, val id: String, val googlePhoto: String)

    fun prefs(c: Context) = c.getSharedPreferences("orbit", Context.MODE_PRIVATE)

    fun access(c: Context): String? = prefs(c).getString("auth_access", null)?.takeIf { it.isNotBlank() }

    fun userId(c: Context): String? = prefs(c).getString("auth_uid", null)?.takeIf { it.isNotBlank() }

    fun signedIn(c: Context) = Auth.email(c) != null && !prefs(c).getString("auth_refresh", null).isNullOrBlank()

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
            token?.let { conn.setRequestProperty("Authorization", "Bearer $it") }
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            if (body != null) {
                conn.doOutput = true
                if (type != null) conn.setRequestProperty("Content-Type", type)
                conn.outputStream.use { it.write(body) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            code to (stream?.bufferedReader()?.use { it.readText() }.orEmpty())
        } catch (e: java.io.IOException) {
            0 to ""
        } finally {
            conn?.disconnect()
        }
    }

    fun refresh(c: Context): Info? {
        val refresh = prefs(c).getString("auth_refresh", null)?.takeIf { it.isNotBlank() } ?: return null
        val (code, text) = call(
            "POST", "auth/v1/token?grant_type=refresh_token", null, "application/json",
            JSONObject().put("refresh_token", refresh).toString().toByteArray()
        )
        if (code !in 200..299) return null
        val json = JSONObject(text)
        val token = json.getString("access_token")
        val user = json.getJSONObject("user")
        val meta = user.optJSONObject("user_metadata")
        val photo = meta?.optString("avatar_url").orEmpty().ifBlank { meta?.optString("picture").orEmpty() }
        prefs(c).edit()
            .putString("auth_access", token)
            .putString("auth_refresh", json.optString("refresh_token").ifBlank { refresh })
            .putString("auth_uid", user.getString("id"))
            .apply()
        return Info(token, user.getString("id"), photo)
    }

    fun errorMessage(text: String, fallback: String): String {
        val json = runCatching { JSONObject(text) }.getOrNull()
        val raw = listOf("message", "error", "msg", "hint", "details")
            .mapNotNull { json?.optString(it)?.takeIf { s -> s.isNotBlank() && s != "null" } }
            .firstOrNull()
        return raw ?: fallback
    }
}
