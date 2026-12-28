package com.devbangs.orbit

import androidx.compose.runtime.produceState
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.Image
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
                val meta = user.optJSONObject("user_metadata")
                val photo = meta?.optString("avatar_url").orEmpty().ifBlank { meta?.optString("picture").orEmpty() }
                val expiresAt = json.optLong("expires_at").takeIf { it > 0L }
                    ?: Session.jwtExpiryMs(token)?.div(1000L)
                    ?: ((System.currentTimeMillis() / 1000L) + json.optLong("expires_in", 3600L))
                prefs(c).edit().apply {
                    putString("auth_email", user.optString("email"))
                    putString("auth_access", token)
                    putString("auth_refresh", json.optString("refresh_token"))
                    putString("auth_uid", user.getString("id"))
                    putString("auth_name", meta?.optString("full_name"))
                    putString("auth_photo", photo)
                    putString("auth_provider", user.optJSONObject("app_metadata")?.optString("provider"))
                    putLong("auth_expires", expiresAt)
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

    /** Sends a password-reset email. Null means the request was accepted. */
    suspend fun recover(c: Context, email: String): String? = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            conn = URL("${BuildConfig.SUPABASE_URL}/auth/v1/recover").openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.doOutput = true
            conn.setRequestProperty("apikey", BuildConfig.SUPABASE_KEY)
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(JSONObject().put("email", email).toString().toByteArray()) }
            if (conn.responseCode in 200..299) null
            else "Couldn't send a reset email. Try again."
        } catch (_: Exception) {
            "Can't reach Orbit. Check your connection."
        } finally {
            conn?.disconnect()
        }
    }

    /** Renews the access token when it is expired or close to expiry. */
    fun ensureSession(c: Context): Session.Info? = Session.ensure(c)

    /** Changes the signed-in password. Null means it saved. */
    suspend fun updatePassword(c: Context, password: String): String? = withContext(Dispatchers.IO) {
        val session = Session.ensure(c) ?: return@withContext "Sign in to change your password."
        var conn: HttpURLConnection? = null
        try {
            conn = URL("${BuildConfig.SUPABASE_URL}/auth/v1/user").openConnection() as HttpURLConnection
            conn.requestMethod = "PUT"
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.doOutput = true
            conn.setRequestProperty("apikey", BuildConfig.SUPABASE_KEY)
            Session.bearer(session.token)?.let { conn.setRequestProperty("Authorization", it) }
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(JSONObject().put("password", password).toString().toByteArray()) }
            if (conn.responseCode in 200..299) null
            else if (Session.authFailure(conn.responseCode, "")) {
                val renewed = Session.refresh(c, force = true) ?: return@withContext "Couldn't change the password. Try again."
                val retry = Session.call(
                    "PUT", "auth/v1/user", renewed.token, "application/json",
                    JSONObject().put("password", password).toString().toByteArray()
                )
                if (retry.first in 200..299) null else "Couldn't change the password. Try again."
            } else "Couldn't change the password. Try again."
        } catch (_: Exception) {
            "Can't reach Orbit. Check your connection."
        } finally {
            conn?.disconnect()
        }
    }

    /** Forgets the account and everything tied to it on this phone. */
    /** After deleting an account: nothing of it stays on this phone either. */
    fun forget(c: Context) {
        signOut(c)
        prefs(c).edit().remove("liked").remove("saved").apply()
        Drafts.deleteAll(c)
        listOf("orbit_inbox", "orbit_live").forEach { c.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().apply() }
        InboxCache.open(null)
    }

    fun signOut(c: Context) {
        // While the sign-in still works, so the server can take this phone off the list.
        Alerts.loggedOut(c)
        Ages.forget(c)
        Discover.forget(c)
        // The next person to sign in here has their own list.
        prefs(c).edit().remove("blocked").remove("muted").remove("blocks_waiting").apply()
        prefs(c).edit().apply {
            listOf("has_name", "auth_name", "auth_email", "auth_access", "auth_refresh", "auth_uid", "auth_photo", "auth_provider", "auth_expires", "handle", "members", "profile_name", "profile_bio", "profile_link", "profile_avatar", "profile_cover", "stat_followers", "stat_likes", "stat_views")
                .forEach { remove(it) }
        }.apply()
    }
}

private val Soft = OrbitBone.copy(alpha = 0.60f)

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
    var fieldErrors by remember { mutableStateOf(AuthFieldErrors()) }
    var resetMode by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var born by remember { mutableStateOf<Birthday?>(null) }
    val mode = create
    if (mode == true && born == null) {
        OrbitTheme(true) { AgeSteps({ born = it; null }, { onDone(false) }, { create = null }, "Just watch") {} }
        return
    }
    androidx.activity.compose.BackHandler(mode != null || resetMode) {
        if (resetMode) { resetMode = false; message = null } else { create = null; message = null; fieldErrors = AuthFieldErrors() }
    }

    var reveal by remember { mutableStateOf(false) }
    val pool = rememberFeedPlayerPool()
    LaunchedEffect(video) {
        pool.sync({ page -> if (page == 0) video else null }, 0, true)
        pool.setForceSilent(true)
    }
    val ready = mode == null || !busy
    fun send() {
        if (mode == null || busy) return
        val errors = AuthValidation.validate(mode, email, password, username)
        fieldErrors = errors
        if (errors.any) return
        busy = true; message = null
        scope.launch {
            born?.takeIf { mode }?.let { Ages.wait(context, email, it) }
            message = Auth.submit(context, mode, email, password, username)
            busy = false
            if (message == null) {
                Auth.savePassword(context, email, password)
                onDone(true)
            }
        }
    }
    fun sendReset() {
        if (!AuthValidation.emailOk(email)) {
            fieldErrors = AuthFieldErrors(email = "Enter a valid email address.")
            return
        }
        busy = true; message = null
        scope.launch {
            val result = Auth.recover(context, email)
            busy = false
            message = result ?: "Check your email for a reset link. Your other fields were kept."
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

    BoxWithConstraints(Modifier.fillMaxSize().background(OrbitVoid)) {
        val screen = maxHeight
        val poster by produceState<android.graphics.Bitmap?>(null, video) {
            value = video?.let { url -> withContext(Dispatchers.IO) { runCatching { VideoThumbs.load(context, url) }.getOrNull() } }
        }
        poster?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        if (video != null) VideoPlayer(pool.playerFor(0), Modifier.fillMaxSize())
        // The same film carries on behind the forms, dimmed so the words lead.
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    if (mode == null) listOf(Color.Transparent, OrbitVoid.copy(alpha = .5f), OrbitVoid)
                    else listOf(OrbitVoid.copy(alpha = .45f), OrbitVoid.copy(alpha = .88f), OrbitVoid)
                )
            )
        )
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 16.dp),
            horizontalAlignment = if (mode == null) Alignment.CenterHorizontally else Alignment.Start
        ) {
            if (mode == null) {
                Spacer(Modifier.height(screen * .4f))
                OrbitWordmark(height = 44.dp, onDark = true)
                Spacer(Modifier.height(8.dp))
                Text("Original videos only.", color = OrbitBone, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(28.dp))
                Primary("Continue with Google", !busy) { google() }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { create = true; message = null }, modifier = Modifier.fillMaxWidth().height(54.dp),
                    shape = RoundedCornerShape(14.dp)
                ) { Text("Sign up with email", color = OrbitBone, fontSize = 17.sp, fontWeight = FontWeight.Bold) }
                message?.let { Text(it, color = OrbitBone, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp)) }
                TextButton(onClick = { create = false; message = null }) { Text("I already have an account", color = OrbitBone) }
                TextButton(onClick = { onDone(false) }) { Text("Just watch", color = Soft) }
                OrbitTheme(true) { AgreeLine(Modifier.padding(top = 8.dp), TextAlign.Center) }
            } else if (resetMode) {
                Text(
                    "\u2190", color = OrbitBone, fontSize = 26.sp,
                    modifier = Modifier.noRippleClickable(enabled = !busy) { resetMode = false; message = null }.padding(vertical = 8.dp, horizontal = 2.dp)
                )
                Spacer(Modifier.height(screen * .12f))
                Text("Reset your\npassword.", color = OrbitBone, fontSize = 44.sp, lineHeight = 46.sp, fontWeight = FontWeight.Black, letterSpacing = (-1.8).sp)
                Spacer(Modifier.height(32.dp))
                Field(email, { email = it.trim(); fieldErrors = fieldErrors.copy(email = null) }, "Email", KeyboardType.Email)
                fieldErrors.email?.let { Text(it, color = OrbitClay, fontSize = 13.sp) }
                message?.let { Text(it, color = OrbitBone, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp)) }
                Spacer(Modifier.height(28.dp))
                Primary(if (busy) "Please wait\u2026" else "Send reset link", !busy) { sendReset() }
            } else {
                Text(
                    "\u2190", color = OrbitBone, fontSize = 26.sp,
                    modifier = Modifier.noRippleClickable(enabled = !busy) { create = null; message = null }.padding(vertical = 8.dp, horizontal = 2.dp)
                )
                Spacer(Modifier.height(screen * .12f))
                Text(
                    if (mode) "Claim your\nname." else "Welcome\nback.",
                    color = OrbitBone, fontSize = 44.sp, lineHeight = 46.sp,
                    fontWeight = FontWeight.Black, letterSpacing = (-1.8).sp
                )
                Spacer(Modifier.height(32.dp))
                if (mode) {
                    Field(username, { v -> username = v.lowercase().filter { it.isLetterOrDigit() || it == '.' || it == '_' }.take(24); fieldErrors = fieldErrors.copy(username = null) }, "Username", prefix = "@")
                    fieldErrors.username?.let { Text(it, color = OrbitClay, fontSize = 13.sp) }
                }
                Field(email, { email = it.trim(); fieldErrors = fieldErrors.copy(email = null) }, "Email", KeyboardType.Email)
                fieldErrors.email?.let { Text(it, color = OrbitClay, fontSize = 13.sp) }
                Field(
                    password, { password = it; fieldErrors = fieldErrors.copy(password = null) }, if (mode) "Password, 6 or more" else "Password", KeyboardType.Password,
                    hidden = !reveal, done = { send() }, action = if (reveal) "Hide" else "Show", onAction = { reveal = !reveal }
                )
                fieldErrors.password?.let { Text(it, color = OrbitClay, fontSize = 13.sp) }
                message?.let { Text(it, color = OrbitClay, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp)) }
                Spacer(Modifier.height(28.dp))
                Primary(if (busy) "Please wait\u2026" else if (mode) "Create account" else "Sign in", ready) { send() }
                if (mode == false) {
                    TextButton(onClick = { resetMode = true; message = null }, enabled = !busy, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                        Text("Forgot password", color = OrbitBone)
                    }
                }
                TextButton(
                    onClick = { create = !mode; message = null }, enabled = !busy,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) { Text(if (mode) "I already have an account" else "New here? Create account", color = OrbitBone) }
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
            containerColor = OrbitBone, contentColor = OrbitVoid,
            disabledContainerColor = OrbitBone.copy(alpha = .28f), disabledContentColor = OrbitBone.copy(alpha = .7f)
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
        trailingIcon = action?.let { a -> { TextButton(onClick = onAction) { Text(a, color = OrbitBone) } } },
        keyboardOptions = KeyboardOptions(keyboardType = type, imeAction = if (done == null) ImeAction.Next else ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { done?.invoke() }),
        visualTransformation = if (hidden) PasswordVisualTransformation() else VisualTransformation.None,
        colors = TextFieldDefaults.colors(
            focusedTextColor = OrbitBone, unfocusedTextColor = OrbitBone, cursorColor = OrbitBone,
            focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
            focusedIndicatorColor = OrbitBone, unfocusedIndicatorColor = OrbitBone.copy(alpha = .3f),
            focusedLabelColor = Soft, unfocusedLabelColor = Soft
        ),
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
    )
}
