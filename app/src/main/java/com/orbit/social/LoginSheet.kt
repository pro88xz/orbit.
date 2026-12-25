package com.orbit.social

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** Log in or sign up from inside the app: a sheet over the tab you were on, in the current theme. */
@Composable
internal fun LoginSheet(onClose: () -> Unit, onSignedIn: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // null: choose how. false: log in with email. true: create an account.
    var create by remember { mutableStateOf<Boolean?>(null) }
    var username by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val mode = create
    val c = OrbitTheme.colors
    fun back() { if (mode == null) onClose() else { create = null; message = null } }
    BackHandler { back() }

    val ready = mode != null && !busy && "@" in email && password.length >= 6 && (!mode || username.length >= 3)
    fun send() {
        if (mode == null || !ready) return
        busy = true; message = null
        scope.launch {
            message = Auth.submit(context, mode, email, password, username)
            busy = false
            if (message == null) {
                Auth.savePassword(context, email, password)
                onSignedIn()
            }
        }
    }
    fun google() {
        if (busy) return
        busy = true; message = null
        scope.launch {
            val result = Auth.google(context)
            busy = false
            if (result == null) onSignedIn() else message = result.ifEmpty { null }
        }
    }
    LaunchedEffect(mode) {
        if (mode == false) Auth.savedPassword(context)?.let { (e, p) -> email = e; password = p }
    }

    val none = remember { MutableInteractionSource() }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .5f)).clickable(none, null, onClick = onClose)) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().padding(top = 36.dp)
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(c.bg)
                .clickable(none, null) {}
                .navigationBarsPadding().imePadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("\u2190", color = c.ink, fontSize = 26.sp, modifier = Modifier.align(Alignment.Start).clickable { back() }.padding(4.dp))
            Spacer(Modifier.height(20.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_splash_icon), null, tint = c.ink, modifier = Modifier.size(60.dp))
                Text("orbit", color = c.ink, fontSize = 40.sp, fontWeight = FontWeight.Black, letterSpacing = (-2).sp)
            }
            Text(
                when (mode) { null -> "Original videos only."; true -> "Create your account"; false -> "Log in" },
                color = c.muted, fontSize = 15.sp
            )
            Spacer(Modifier.height(32.dp))
            if (mode == null) {
                SheetButton("Continue with Google", filled = true, enabled = !busy) { google() }
                SheetButton("Log in with email", filled = false, enabled = !busy) { create = false; message = null }
            } else {
                if (mode) SheetField(username, { v -> username = v.lowercase().filter { it.isLetterOrDigit() || it == '.' || it == '_' }.take(24) }, "Username")
                SheetField(email, { email = it.trim() }, "Email", KeyboardType.Email)
                SheetField(password, { password = it }, "Password, 6 or more", KeyboardType.Password)
                Spacer(Modifier.height(8.dp))
                SheetButton(if (busy) "Please wait\u2026" else if (mode) "Create account" else "Log in", filled = true, enabled = ready) { send() }
            }
            message?.let { Text(it, color = c.ink, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp)) }
            Spacer(Modifier.height(40.dp))
            Text(
                if (mode == true) "I already have an account" else "Create an account",
                color = c.ink, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clickable(enabled = !busy) { create = mode != true; message = null }.padding(12.dp)
            )
        }
    }
}

@Composable
private fun SheetButton(label: String, filled: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val c = OrbitTheme.colors
    Box(
        Modifier.padding(bottom = 10.dp).fillMaxWidth().height(52.dp).clip(CircleShape)
            .background(if (filled) c.accent.copy(alpha = if (enabled) 1f else .3f) else Color.Transparent)
            .border(1.dp, if (filled) Color.Transparent else c.line, CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Text(label, color = if (filled) c.onAccent else c.ink, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
}

@Composable
private fun SheetField(value: String, onChange: (String) -> Unit, label: String, type: KeyboardType = KeyboardType.Ascii) {
    val c = OrbitTheme.colors
    TextField(
        value, onChange, singleLine = true, placeholder = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = type),
        visualTransformation = if (type == KeyboardType.Password) PasswordVisualTransformation() else VisualTransformation.None,
        shape = CircleShape,
        colors = TextFieldDefaults.colors(
            focusedTextColor = c.ink, unfocusedTextColor = c.ink, cursorColor = c.ink,
            focusedContainerColor = c.tile, unfocusedContainerColor = c.tile,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
            focusedPlaceholderColor = c.muted, unfocusedPlaceholderColor = c.muted
        ),
        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
    )
}
