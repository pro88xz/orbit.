package com.orbit.social

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Email and password accounts through Supabase Auth. */
internal object Auth {
    private fun prefs(c: Context) = c.getSharedPreferences("orbit", Context.MODE_PRIVATE)

    fun email(c: Context): String? = prefs(c).getString("auth_email", null)

    /** Returns null when signed in, otherwise a message to show. [username] is only used for new accounts. */
    suspend fun submit(c: Context, create: Boolean, email: String, password: String, username: String): String? =
        withContext(Dispatchers.IO) {
            val body = JSONObject().put("email", email).put("password", password)
            if (create) body.put("data", JSONObject().put("username", username))
            val path = if (create) "signup" else "token?grant_type=password"
            var conn: HttpURLConnection? = null
            try {
                conn = URL("${BuildConfig.SUPABASE_URL}/auth/v1/$path").openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.connectTimeout = 10_000
                conn.readTimeout = 15_000
                conn.doOutput = true
                conn.setRequestProperty("apikey", BuildConfig.SUPABASE_KEY)
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toString().toByteArray()) }
                val ok = conn.responseCode in 200..299
                val json = JSONObject((if (ok) conn.inputStream else conn.errorStream).bufferedReader().use { it.readText() })
                if (!ok) {
                    val why = listOf("msg", "error_description", "message").map { json.optString(it) }.firstOrNull { it.isNotBlank() }
                    return@withContext if (why?.contains("Database error") == true) "That username is taken." else why ?: "That didn't work. Try again."
                }
                if (json.optString("access_token").isBlank()) {
                    return@withContext "Check your email to confirm your account, then sign in."
                }
                val name = json.getJSONObject("user").optJSONObject("user_metadata")?.optString("username").orEmpty()
                prefs(c).edit().apply {
                    putString("auth_email", email)
                    putString("auth_access", json.getString("access_token"))
                    putString("auth_refresh", json.optString("refresh_token"))
                    if (name.isNotBlank()) putString("handle", name)
                    remove("stat_followers"); remove("stat_likes")
                }.apply()
                null
            } catch (e: Exception) {
                "Can't reach Orbit. Check your connection."
            } finally {
                conn?.disconnect()
            }
        }

    /** Forgets the account and everything tied to it on this phone. */
    fun signOut(c: Context) {
        prefs(c).edit().apply {
            listOf("auth_email", "auth_access", "auth_refresh", "handle", "members", "profile_name", "profile_bio", "stat_followers", "stat_likes")
                .forEach { remove(it) }
        }.apply()
    }
}

private val Soft = Color(0xFF9A9CA6)

/** Create account, sign in, or skip. Always black, like the rest of onboarding. */
@Composable
internal fun AuthScreen(video: String? = null, onDone: (signedIn: Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var create by remember { mutableStateOf<Boolean?>(null) }
    var username by remember { mutableStateOf(deviceHandle(context)) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val mode = create
    androidx.activity.compose.BackHandler(mode != null) { create = null; message = null }

    val pool = rememberFeedPlayerPool()
    LaunchedEffect(video, mode) {
        pool.sync({ page -> if (page == 0) video else null }, 0, mode == null)
        pool.playerFor(0).volume = 0f
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
    val screen = maxHeight
    if (mode == null && video != null) {
        VideoPlayer(pool.playerFor(0), Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .5f), Color.Black))))
    }
    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()
            .verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // On the first screen the buttons sit low, so the video has the room.
        Spacer(Modifier.height(if (mode == null) screen * .5f else 48.dp))
        Text("orbit", color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Black, letterSpacing = (-2.4).sp)
        Spacer(Modifier.height(8.dp))
        Text(
            when (mode) { true -> "Create your account"; false -> "Welcome back"; null -> "Original videos only." },
            color = Color.White, fontSize = if (mode == null) 18.sp else 28.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(32.dp))
        if (mode != null) {
            if (mode) Field(username, { v -> username = v.lowercase().filter { it.isLetterOrDigit() || it == '.' || it == '_' }.take(24) }, "Username")
            Field(email, { email = it.trim() }, "Email", KeyboardType.Email)
            Field(password, { password = it }, "Password (6 or more)", KeyboardType.Password)
        }
        message?.let { Text(it, color = Color.White, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 8.dp)) }
        Spacer(Modifier.height(12.dp))
        val ready = mode == null || (!busy && "@" in email && password.length >= 6 && (!mode || username.length >= 3))
        Button(
            onClick = {
                if (mode == null) create = true
                else {
                    busy = true; message = null
                    scope.launch {
                        message = Auth.submit(context, mode, email, password, username)
                        busy = false
                        if (message == null) onDone(true)
                    }
                }
            },
            enabled = ready,
            modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Color.White, contentColor = Color.Black,
                disabledContainerColor = Color(0xFF3A3B44), disabledContentColor = Soft
            )
        ) { Text(if (busy) "Please wait…" else if (mode == false) "Sign in" else "Create account", fontSize = 17.sp, fontWeight = FontWeight.Bold) }
        TextButton(onClick = { create = mode == false; message = null }, enabled = !busy) {
            Text(if (mode == false) "New here? Create account" else "I already have an account", color = Color.White)
        }
        TextButton(onClick = { onDone(false) }, enabled = !busy) { Text("Just watch", color = Soft) }
    }
    }
}

@Composable
private fun Field(value: String, onChange: (String) -> Unit, label: String, type: KeyboardType = KeyboardType.Ascii) {
    OutlinedTextField(
        value, onChange, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = type),
        visualTransformation = if (type == KeyboardType.Password) PasswordVisualTransformation() else VisualTransformation.None,
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Color.White, unfocusedTextColor = Color.White, cursorColor = Color.White,
            focusedBorderColor = Color.White, unfocusedBorderColor = Color(0xFF48484A),
            focusedLabelColor = Color.White, unfocusedLabelColor = Soft
        ),
        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
    )
}
