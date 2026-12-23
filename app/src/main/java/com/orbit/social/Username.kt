package com.orbit.social

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private fun clean(raw: String) = raw.lowercase().filter { it in 'a'..'z' || it in '0'..'9' || it == '.' || it == '_' }.take(24)

/** Signed in, but still under a made-up handle. */
internal fun needsUsername(c: Context): Boolean {
    val p = c.getSharedPreferences("orbit", Context.MODE_PRIVATE)
    return p.getString("auth_email", null) != null && !p.getBoolean("has_name", false)
}

private fun send(method: String, path: String, token: String?, body: JSONObject): Pair<Int, String> {
    val conn = URL(BuildConfig.SUPABASE_URL + path).openConnection() as HttpURLConnection
    try {
        if (method == "PATCH") {
            conn.requestMethod = "POST"
            conn.setRequestProperty("X-HTTP-Method-Override", "PATCH")
        } else conn.requestMethod = method
        conn.connectTimeout = 10_000
        conn.readTimeout = 15_000
        conn.doOutput = true
        conn.setRequestProperty("apikey", BuildConfig.SUPABASE_KEY)
        conn.setRequestProperty("Content-Type", "application/json")
        if (token != null) conn.setRequestProperty("Authorization", "Bearer $token")
        conn.outputStream.use { it.write(body.toString().toByteArray()) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        return code to (stream?.bufferedReader()?.use { it.readText() }.orEmpty())
    } finally {
        conn.disconnect()
    }
}

/** Saves the username to the account. Returns null on success, otherwise what to tell the person. */
private suspend fun claim(c: Context, name: String): String? = withContext(Dispatchers.IO) {
    val p = c.getSharedPreferences("orbit", Context.MODE_PRIVATE)
    try {
        // Access tokens last an hour, so get a fresh one first.
        val (code, text) = send("POST", "/auth/v1/token?grant_type=refresh_token", null, JSONObject().put("refresh_token", p.getString("auth_refresh", "")))
        if (code !in 200..299) return@withContext "Sign out in Settings, then sign in again."
        val session = JSONObject(text)
        val token = session.getString("access_token")
        p.edit().putString("auth_access", token).putString("auth_refresh", session.getString("refresh_token")).apply()
        val id = session.getJSONObject("user").getString("id")
        // The profiles table refuses a name somebody else holds.
        if (send("PATCH", "/rest/v1/profiles?id=eq.$id", token, JSONObject().put("username", name)).first == 409) {
            return@withContext "That username is taken."
        }
        val saved = send("PUT", "/auth/v1/user", token, JSONObject().put("data", JSONObject().put("username", name))).first
        if (saved !in 200..299) return@withContext "That didn't save. Try again."
        p.edit().putString("handle", name).putBoolean("has_name", true).apply()
        null
    } catch (e: Exception) {
        "Can't reach Orbit. Check your connection."
    }
}

@Composable
internal fun UsernameScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember {
        val p = context.getSharedPreferences("orbit", Context.MODE_PRIVATE)
        val handle = deviceHandle(context)
        val from = p.getString("auth_name", null)?.takeIf { it.isNotBlank() } ?: p.getString("auth_email", "").orEmpty().substringBefore('@')
        mutableStateOf(if (handle.startsWith("creator")) clean(from.trim().replace(' ', '.')) else handle)
    }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(Color.Black).statusBarsPadding().navigationBarsPadding().imePadding().padding(28.dp)) {
        Spacer(Modifier.height(64.dp))
        Text("Pick your\nusername.", color = Color.White, fontSize = 44.sp, lineHeight = 46.sp, fontWeight = FontWeight.Black, letterSpacing = (-1.8).sp)
        Spacer(Modifier.height(32.dp))
        TextField(
            name, { name = clean(it); message = null }, singleLine = true, label = { Text("Username") },
            prefix = { Text("@", fontSize = 22.sp) }, textStyle = TextStyle(fontSize = 22.sp),
            colors = TextFieldDefaults.colors(
                focusedTextColor = Color.White, unfocusedTextColor = Color.White, cursorColor = Color.White,
                focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.White, unfocusedIndicatorColor = Color.White.copy(alpha = .3f)
            ),
            modifier = Modifier.fillMaxWidth()
        )
        message?.let { Text(it, color = Color.White, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp)) }
        Spacer(Modifier.height(28.dp))
        Button(
            onClick = {
                busy = true
                scope.launch {
                    message = claim(context, name)
                    busy = false
                    if (message == null) onDone()
                }
            },
            enabled = !busy && name.length >= 3,
            modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)
        ) { Text(if (busy) "Please wait…" else "Continue", fontSize = 17.sp, fontWeight = FontWeight.Bold) }
    }
}
