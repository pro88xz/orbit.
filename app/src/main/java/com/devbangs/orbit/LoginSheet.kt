package com.devbangs.orbit

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
    var fieldErrors by remember { mutableStateOf(AuthFieldErrors()) }
    var resetMode by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var born by remember { mutableStateOf<Birthday?>(null) }
    val mode = create
    val c = OrbitTheme.colors
    if (mode == true && born == null) {
        AgeSteps({ born = it; null }, onClose, { create = null }, "Just watch") {}
        return
    }
    var confirming by remember { mutableStateOf(false) }
    var googleFailed by remember { mutableStateOf(false) }
    var showGoogleLog by remember { mutableStateOf(false) }
    if (resetMode || confirming) {
        CodeSteps(email, if (confirming) CodeFor.Confirm else CodeFor.Reset, onSignedIn) { resetMode = false; confirming = false }
        return
    }
    if (showGoogleLog) {
        GoogleSignInLogSheet { showGoogleLog = false }
        return
    }
    fun back() { if (mode == null) onClose() else { create = null; message = null; googleFailed = false; fieldErrors = AuthFieldErrors() } }
    BackHandler { back() }

    val ready = mode != null && !busy
    fun send() {
        if (mode == null || busy) return
        val errors = AuthValidation.validate(mode, email, password, username)
        fieldErrors = errors
        if (errors.any) return
        busy = true; message = null; googleFailed = false
        scope.launch {
            born?.takeIf { mode }?.let { Ages.wait(context, email, it) }
            message = Auth.submit(context, mode, email, password, username)
            busy = false
            if (message == AuthWords.CONFIRM) { message = null; confirming = true }
            else if (message == null) {
                Auth.savePassword(context, email, password)
                onSignedIn()
            }
        }
    }
    fun google() {
        if (busy) return
        busy = true; message = null; googleFailed = false
        scope.launch {
            val result = Auth.google(context)
            busy = false
            if (result == null) onSignedIn() else {
                message = result.ifEmpty { null }
                googleFailed = !result.isNullOrEmpty()
            }
        }
    }
    LaunchedEffect(mode) {
        if (mode == false) Auth.savedPassword(context)?.let { (e, p) -> email = e; password = p }
    }

    Box(Modifier.fillMaxSize().background(OrbitVoid.copy(alpha = OrbitAlpha.control)).noRippleClickable(onClick = onClose)) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().padding(top = 64.dp)
                .clip(RoundedCornerShape(topStart = OrbitRadius.sheet, topEnd = OrbitRadius.sheet)).background(c.bg)
                .noFeedbackClickable("Sign in") {}
                .navigationBarsPadding().imePadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            OrbitIconButton(Ph.ArrowLeftBold, "Back", Modifier.align(Alignment.Start).offset(x = -OrbitSpace.sm)) { back() }
            Spacer(Modifier.height(20.dp))
            OrbitWordmark(height = 44.dp, onDark = c.isDark)
            Text(
                when (mode) { null -> "Original videos only."; true -> "Create your account"; false -> "Log in" },
                color = c.muted, fontSize = OrbitType.body
            )
            Spacer(Modifier.height(40.dp))
            if (mode == null) {
                SheetButton("Continue with Google", filled = true, enabled = !busy) { google() }
                SheetButton("Log in with email", filled = false, enabled = !busy) { create = false; message = null; googleFailed = false }
            } else {
                if (mode) {
                    SheetField(username, { v -> username = v.lowercase().filter { it.isLetterOrDigit() || it == '.' || it == '_' }.take(24); fieldErrors = fieldErrors.copy(username = null) }, "Username")
                    fieldErrors.username?.let { Text(it, color = c.clay, fontSize = OrbitType.label, modifier = Modifier.align(Alignment.Start).padding(bottom = 8.dp)) }
                }
                SheetField(email, { email = it.trim(); fieldErrors = fieldErrors.copy(email = null) }, "Email", KeyboardType.Email)
                fieldErrors.email?.let { Text(it, color = c.clay, fontSize = OrbitType.label, modifier = Modifier.align(Alignment.Start).padding(bottom = 8.dp)) }
                SheetField(password, { password = it; fieldErrors = fieldErrors.copy(password = null) }, "Password, 6 or more", KeyboardType.Password)
                fieldErrors.password?.let { Text(it, color = c.clay, fontSize = OrbitType.label, modifier = Modifier.align(Alignment.Start).padding(bottom = 8.dp)) }
                Spacer(Modifier.height(8.dp))
                SheetButton(if (busy) "Please wait\u2026" else if (mode) "Create account" else "Log in", filled = true, enabled = ready) { send() }
                if (mode == false) {
                    Text("Forgot password", color = c.ink, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold, modifier = Modifier.noRippleClickable { resetMode = true; message = null }.padding(8.dp))
                }
            }
            message?.let { Text(it, color = c.clay, fontSize = OrbitType.body, modifier = Modifier.padding(top = 8.dp)) }
            if (googleFailed) GoogleSignInDetailsLink { showGoogleLog = true }
            Spacer(Modifier.height(40.dp))
            Text(
                if (mode == true) "I already have an account" else "Create an account",
                color = c.ink, fontSize = OrbitType.body, fontWeight = FontWeight.Bold,
                modifier = Modifier.noRippleClickable(enabled = !busy) { create = mode != true; message = null }.padding(12.dp)
            )
        }
    }
}

@Composable
private fun SheetButton(label: String, filled: Boolean, enabled: Boolean, onClick: () -> Unit) =
    OrbitButton(label, Modifier.padding(bottom = OrbitSpace.xs).column(OrbitFrame.buttonMax), if (filled) ButtonRole.Signal else ButtonRole.Quiet, ButtonSize.Large, enabled = enabled, onClick = onClick)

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
        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp).border(1.dp, c.line, CircleShape)
    )
}
