package com.orbit.social

import android.content.Context
import androidx.credentials.CreatePasswordRequest
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetPasswordOption
import androidx.credentials.PasswordCredential
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import java.security.MessageDigest
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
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
    suspend fun submit(c: Context, create: Boolean, email: String, password: String, username: String): String? {
        val body = JSONObject().put("email", email).put("password", password)
        if (create) body.put("data", JSONObject().put("username", username))
        return post(c, if (create) "signup" else "token?grant_type=password", body)
    }

    /** Shows Google's account sheet, then hands the token to Supabase. Null means signed in; "" means cancelled. */
    suspend fun google(c: Context): String? {
        if (BuildConfig.GOOGLE_CLIENT_ID.isBlank()) return "Google sign-in isn't set up yet."
        val nonce = UUID.randomUUID().toString()
        val hashed = MessageDigest.getInstance("SHA-256").digest(nonce.toByteArray()).joinToString("") { "%02x".format(it) }
        val token = try {
            val request = GetCredentialRequest.Builder()
                .addCredentialOption(GetSignInWithGoogleOption.Builder(BuildConfig.GOOGLE_CLIENT_ID).setNonce(hashed).build())
                .build()
            val credential = CredentialManager.create(c).getCredential(c, request).credential
            GoogleIdTokenCredential.createFrom(credential.data).idToken
        } catch (e: GetCredentialCancellationException) {
            return ""
        } catch (e: Exception) {
            return "Google sign-in didn't work on this phone. Use email instead."
        }
        return post(c, "token?grant_type=id_token", JSONObject().put("provider", "google").put("id_token", token).put("nonce", nonce))
    }

    /** Offers to keep the password in the phone's password manager. Declining is fine. */
    suspend fun savePassword(c: Context, email: String, password: String) {
        try {
            CredentialManager.create(c).createCredential(c, CreatePasswordRequest(email, password))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // No password manager, or the person said no.
        }
    }

    /** A saved email and password, if the person picks one. */
    suspend fun savedPassword(c: Context): Pair<String, String>? = try {
        val request = GetCredentialRequest.Builder().addCredentialOption(GetPasswordOption()).build()
        (CredentialManager.create(c).getCredential(c, request).credential as? PasswordCredential)?.let { it.id to it.password }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private suspend fun post(c: Context, path: String, body: JSONObject): String? =
        withContext(Dispatchers.IO) {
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
                    return@withContext if (why?.contains("Database error") == true) "Orbit couldn't set up your account. Try another username, or try again later." else why ?: "That didn't work. Try again."
                }
                if (json.optString("access_token").isBlank()) {
                    return@withContext "Check your email to confirm your account, then sign in."
                }
                val user = json.getJSONObject("user")
                val token = json.getString("access_token")
                prefs(c).edit().apply {
                    putString("auth_email", user.optString("email"))
                    putString("auth_access", token)
                    putString("auth_refresh", json.optString("refresh_token"))
                    putString("auth_uid", user.getString("id"))
                    putString("auth_name", user.optJSONObject("user_metadata")?.optString("full_name"))
                    remove("stat_followers"); remove("stat_likes")
                }.apply()
                val profile = runCatching {
                    val path = "rest/v1/orbit_profiles?id=eq.${user.getString("id")}&select=username,username_claimed"
                    val (code, text) = Session.call("GET", path, token)
                    if (code in 200..299) org.json.JSONArray(text).optJSONObject(0) else null
                }.getOrNull()
                val name = profile?.optString("username").orEmpty()
                    .ifBlank { user.optJSONObject("user_metadata")?.optString("username").orEmpty() }
                prefs(c).edit().apply {
                    if (name.isNotBlank()) putString("handle", name)
                    // The database always issues a unique temporary username, so a signed-in account has a name.
                    putBoolean("has_name", name.isNotBlank())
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
            listOf("has_name", "auth_name", "auth_email", "auth_access", "auth_refresh", "auth_uid", "handle", "members", "profile_name", "profile_bio", "profile_link", "profile_avatar", "profile_cover", "stat_followers", "stat_likes", "stat_views")
                .forEach { remove(it) }
        }.apply()
    }
}

private val Soft = Color.White.copy(alpha = 0.60f)

/** Create account, sign in, or skip. Always black, like the rest of onboarding. */
@Composable
internal fun AuthScreen(video: String? = null, onDone: (signedIn: Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var create by remember { mutableStateOf<Boolean?>(null) }
    var username by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val mode = create
    androidx.activity.compose.BackHandler(mode != null) { create = null; message = null }

    var reveal by remember { mutableStateOf(false) }
    val pool = rememberFeedPlayerPool()
    LaunchedEffect(video) {
        pool.sync({ page -> if (page == 0) video else null }, 0, true)
        pool.playerFor(0).volume = 0f
    }
    val ready = mode == null || (!busy && "@" in email && password.length >= 6 && (!mode || username.length >= 3))
    fun send() {
        if (mode == null || !ready) return
        busy = true; message = null
        scope.launch {
            message = Auth.submit(context, mode, email, password, username)
            busy = false
            if (message == null) {
                Auth.savePassword(context, email, password)
                onDone(true)
            }
        }
    }

    fun google() {
        if (busy) return
        busy = true; message = null
        scope.launch {
            val result = Auth.google(context)
            busy = false
            if (result == null) onDone(true) else message = result.ifEmpty { null }
        }
    }

    // On the sign-in form, offer a password the phone already has.
    LaunchedEffect(mode) {
        if (mode == false) Auth.savedPassword(context)?.let { (e, p) -> email = e; password = p }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val screen = maxHeight
        if (video != null) VideoPlayer(pool.playerFor(0), Modifier.fillMaxSize())
        // The same film carries on behind the forms, dimmed so the words lead.
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    if (mode == null) listOf(Color.Transparent, Color.Black.copy(alpha = .5f), Color.Black)
                    else listOf(Color.Black.copy(alpha = .45f), Color.Black.copy(alpha = .88f), Color.Black)
                )
            )
        )
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 16.dp),
            horizontalAlignment = if (mode == null) Alignment.CenterHorizontally else Alignment.Start
        ) {
            if (mode == null) {
                Spacer(Modifier.height(screen * .5f))
                Text("orbit", color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Black, letterSpacing = (-2.4).sp)
                Spacer(Modifier.height(8.dp))
                Text("Original videos only.", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(28.dp))
                Primary("Continue with Google", !busy) { google() }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { create = true; message = null }, modifier = Modifier.fillMaxWidth().height(54.dp),
                    shape = RoundedCornerShape(14.dp)
                ) { Text("Sign up with email", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold) }
                message?.let { Text(it, color = Color.White, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp)) }
                TextButton(onClick = { create = false; message = null }) { Text("I already have an account", color = Color.White) }
                TextButton(onClick = { onDone(false) }) { Text("Just watch", color = Soft) }
            } else {
                Text(
                    "\u2190", color = Color.White, fontSize = 26.sp,
                    modifier = Modifier.noRippleClickable(enabled = !busy) { create = null; message = null }.padding(vertical = 8.dp, horizontal = 2.dp)
                )
                Spacer(Modifier.height(screen * .12f))
                Text(
                    if (mode) "Claim your\nname." else "Welcome\nback.",
                    color = Color.White, fontSize = 44.sp, lineHeight = 46.sp,
                    fontWeight = FontWeight.Black, letterSpacing = (-1.8).sp
                )
                Spacer(Modifier.height(32.dp))
                if (mode) Field(username, { v -> username = v.lowercase().filter { it.isLetterOrDigit() || it == '.' || it == '_' }.take(24) }, "Username", prefix = "@")
                Field(email, { email = it.trim() }, "Email", KeyboardType.Email)
                Field(
                    password, { password = it }, if (mode) "Password, 6 or more" else "Password", KeyboardType.Password,
                    hidden = !reveal, done = { send() }, action = if (reveal) "Hide" else "Show", onAction = { reveal = !reveal }
                )
                message?.let { Text(it, color = Color.White, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp)) }
                Spacer(Modifier.height(28.dp))
                Primary(if (busy) "Please wait\u2026" else if (mode) "Create account" else "Sign in", ready) { send() }
                TextButton(
                    onClick = { create = !mode; message = null }, enabled = !busy,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) { Text(if (mode) "I already have an account" else "New here? Create account", color = Color.White) }
            }
        }
    }
}

@Composable
private fun Primary(label: String, enabled: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick, enabled = enabled,
        modifier = Modifier.fillMaxWidth().height(54.dp),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.White, contentColor = Color.Black,
            disabledContainerColor = Color.White.copy(alpha = .28f), disabledContentColor = Color.White.copy(alpha = .7f)
        )
    ) { Text(label, fontSize = 17.sp, fontWeight = FontWeight.Bold) }
}

/** A line to write on rather than a box. */
@Composable
private fun Field(
    value: String, onChange: (String) -> Unit, label: String, type: KeyboardType = KeyboardType.Ascii,
    prefix: String? = null, hidden: Boolean = false, done: (() -> Unit)? = null,
    action: String? = null, onAction: () -> Unit = {}
) {
    TextField(
        value, onChange, label = { Text(label) }, singleLine = true,
        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 19.sp),
        prefix = prefix?.let { p -> { Text(p, color = Soft, fontSize = 19.sp) } },
        trailingIcon = action?.let { a -> { TextButton(onClick = onAction) { Text(a, color = Color.White) } } },
        keyboardOptions = KeyboardOptions(keyboardType = type, imeAction = if (done == null) ImeAction.Next else ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { done?.invoke() }),
        visualTransformation = if (hidden) PasswordVisualTransformation() else VisualTransformation.None,
        colors = TextFieldDefaults.colors(
            focusedTextColor = Color.White, unfocusedTextColor = Color.White, cursorColor = Color.White,
            focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.White, unfocusedIndicatorColor = Color.White.copy(alpha = .3f),
            focusedLabelColor = Soft, unfocusedLabelColor = Soft
        ),
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
    )
}
