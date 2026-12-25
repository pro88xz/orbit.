package com.orbit.social

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun cleanUsername(raw: String) = raw.lowercase().filter { it in 'a'..'z' || it in '0'..'9' || it == '.' || it == '_' }.take(24)

internal fun usernameFormatError(name: String): String? = when {
    name.length < 3 -> "Usernames need at least 3 characters."
    !name.matches(Regex("^[a-z0-9][a-z0-9._]{1,22}[a-z0-9]$")) || ".." in name ->
        "Use letters, numbers, dots and underscores. Start and end with a letter or number."
    else -> null
}

/** Signed in, but still under a made-up handle. */
internal fun needsUsername(c: Context): Boolean {
    val p = c.getSharedPreferences("orbit", Context.MODE_PRIVATE)
    return p.getString("auth_email", null) != null && !p.getBoolean("has_name", false)
}

/** Saves the username to the account. Returns null on success, otherwise what to tell the person. */
internal suspend fun claimUsername(c: Context, name: String): String? = withContext(Dispatchers.IO) {
    usernameFormatError(name)?.let { return@withContext it }
    val available = SupabaseApi.usernameAvailable(name)
    if (available == false) return@withContext "That username is taken."
    val error = SupabaseApi.setUsername(c, name) ?: run {
        c.getSharedPreferences("orbit", Context.MODE_PRIVATE).edit()
            .putString("handle", name).putBoolean("has_name", true).apply()
        Session.call(
            "PUT", "auth/v1/user", Session.access(c), "application/json",
            org.json.JSONObject().put("data", org.json.JSONObject().put("username", name)).toString().toByteArray()
        )
        return@withContext null
    }
    error
}

@Composable
internal fun UsernameScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember {
        val p = context.getSharedPreferences("orbit", Context.MODE_PRIVATE)
        val handle = deviceHandle(context)
        val from = p.getString("auth_name", null)?.takeIf { it.isNotBlank() } ?: p.getString("auth_email", "").orEmpty().substringBefore('@')
        mutableStateOf(if (handle.startsWith("creator") || handle.startsWith("orbit_")) cleanUsername(from.trim().replace(' ', '.')) else handle)
    }
    var message by remember { mutableStateOf<String?>(null) }
    var hint by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(name) {
        hint = usernameFormatError(name)
        if (hint != null) return@LaunchedEffect
        delay(350)
        hint = when (SupabaseApi.usernameAvailable(name)) {
            true -> "Available"
            false -> "That username is taken."
            null -> null
        }
    }
    Column(
        Modifier.fillMaxSize().background(OrbitVoid)
            .statusBarsPadding().navigationBarsPadding().imePadding()
            .verticalScroll(rememberScrollState())
            .padding(28.dp)
    ) {
        Spacer(Modifier.height(64.dp))
        Text("Pick your\nusername.", color = OrbitBone, fontSize = 44.sp, lineHeight = 46.sp, fontWeight = FontWeight.Black, letterSpacing = (-1.8).sp)
        Spacer(Modifier.height(32.dp))
        TextField(
            name, { name = cleanUsername(it); message = null }, singleLine = true, label = { Text("Username") },
            prefix = { Text("@", fontSize = 22.sp) }, textStyle = TextStyle(fontSize = 22.sp),
            colors = TextFieldDefaults.colors(
                focusedTextColor = OrbitBone, unfocusedTextColor = OrbitBone, cursorColor = OrbitBone,
                focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                focusedIndicatorColor = OrbitBone, unfocusedIndicatorColor = OrbitBone.copy(alpha = .3f)
            ),
            modifier = Modifier.fillMaxWidth()
        )
        (message ?: hint)?.let { Text(it, color = OrbitBone, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp)) }
        Spacer(Modifier.height(28.dp))
        Button(
            onClick = {
                busy = true
                scope.launch {
                    message = claimUsername(context, name)
                    busy = false
                    if (message == null) onDone()
                }
            },
            enabled = !busy && name.length >= 3,
            modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = OrbitBone, contentColor = OrbitVoid)
        ) { Text(if (busy) "Please wait…" else "Continue", fontSize = 17.sp, fontWeight = FontWeight.Bold) }
    }
}
