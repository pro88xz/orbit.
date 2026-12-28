package com.devbangs.orbit

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What a code from an email is for. [kind] is the sign-in service's own word. */
internal enum class CodeFor(val kind: String) { Reset("recovery"), Confirm("signup") }

internal const val CODE_LENGTH = 6
/** As long as the service lets a code live, set in supabase/emails/apply.sh. */
internal const val CODE_MINUTES = 15
private const val ASK_AGAIN_SECONDS = 60

/** Keeps the digits of whatever was typed or pasted, so "482 913" from an email works. */
internal fun codeDigits(typed: String): String = typed.filter { it in '0'..'9' }.take(CODE_LENGTH)

/**
 * A code from an email, instead of a link. It works when the email is read on another phone or a computer, and needs no web
 * page in between. For a forgotten password it asks for the new one on the same page. Ends signed in.
 */
@Composable
internal fun CodeSteps(startEmail: String, what: CodeFor, onSignedIn: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var email by rememberSaveable { mutableStateOf(startEmail) }
    var asked by rememberSaveable { mutableStateOf(what == CodeFor.Confirm) }
    var code by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var shown by remember { mutableStateOf(false) }
    // A code works once. If only saving the password fails after it, asking for the code again would be a dead end.
    var accepted by rememberSaveable { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var wait by rememberSaveable { mutableIntStateOf(if (what == CodeFor.Confirm) ASK_AGAIN_SECONDS else 0) }
    LaunchedEffect(wait > 0) { while (wait > 0) { delay(1000); wait-- } }

    fun ask() {
        if (busy) return
        if (!AuthValidation.emailOk(email)) { problem = "Enter a valid email address."; return }
        busy = true; problem = null
        scope.launch {
            problem = Auth.sendCode(email, what)
            busy = false
            if (problem == null) { if (asked) Notice.show("Sent again"); asked = true; wait = ASK_AGAIN_SECONDS }
        }
    }
    fun finish() {
        if (busy) return
        if (!accepted && code.length != CODE_LENGTH) { problem = "The code has $CODE_LENGTH digits."; return }
        if (what == CodeFor.Reset && password.length < 6) { problem = "Use at least 6 characters for your password."; return }
        busy = true; problem = null
        scope.launch {
            val said = (if (accepted) null else Auth.useCode(context, email, code, what)) ?: run {
                accepted = true
                if (what == CodeFor.Reset) Auth.updatePassword(context, password) else null
            }
            busy = false
            problem = said
            if (said == null) {
                if (what == CodeFor.Reset) Auth.savePassword(context, email, password)
                onSignedIn()
            }
        }
    }
    CodePage(
        email, asked, code, password, shown, accepted, what, wait, busy, problem,
        { email = it.trim(); problem = null }, { code = codeDigits(it); problem = null }, { password = it; problem = null }, { shown = !shown }, ::ask, ::finish,
        // Once the code was right they are signed in, whatever happened to the password.
        onBack = { if (accepted) onSignedIn() else if (asked && what == CodeFor.Reset) { asked = false; code = ""; problem = null } else onBack() }
    )
}

@Composable
internal fun CodePage(
    email: String, asked: Boolean, code: String, password: String, shown: Boolean, accepted: Boolean, what: CodeFor, wait: Int, busy: Boolean, problem: String?,
    onEmail: (String) -> Unit, onCode: (String) -> Unit, onPassword: (String) -> Unit, onShow: () -> Unit, onAsk: () -> Unit, onFinish: () -> Unit, onBack: () -> Unit
) {
    val c = OrbitTheme.colors
    AgePage(if (asked) "Check your\nemail." else "Reset your\npassword.", onBack) {
        Text(
            when {
                !asked -> "We send you a code. You choose a new password right here."
                what == CodeFor.Reset -> "If $email has an account, a $CODE_LENGTH-digit code is on its way. It works for $CODE_MINUTES minutes."
                else -> "We sent a $CODE_LENGTH-digit code to $email. It shows that the address is yours."
            }, color = c.muted, fontSize = OrbitType.body, lineHeight = 22.sp
        )
        Spacer(Modifier.height(OrbitSpace.lg))
        if (!asked) Line(email, "Email", KeyboardType.Email, onDone = onAsk, onValue = onEmail)
        else {
            if (!accepted) Line(code, "Code", KeyboardType.Number, big = true, onDone = if (what == CodeFor.Confirm) onFinish else null, onValue = onCode)
            if (what == CodeFor.Reset) Row(verticalAlignment = Alignment.CenterVertically) {
                Line(password, "New password, 6 or more", KeyboardType.Password, Modifier.weight(1f), hidden = !shown, onDone = onFinish, onValue = onPassword)
                Text(if (shown) "Hide" else "Show", color = c.ink, fontSize = OrbitType.label, fontWeight = FontWeight.Bold, modifier = Modifier.noRippleClickable(role = Role.Button, onClick = onShow).padding(OrbitSpace.sm))
            }
        }
        problem?.let { Text(it, color = c.clay, fontSize = OrbitType.body, modifier = Modifier.padding(top = OrbitSpace.sm)) }
        Spacer(Modifier.height(OrbitSpace.xl))
        if (!asked) TrustButton(if (busy) "Please wait" else "Send me a code", Modifier.fillMaxWidth(), enabled = !busy && email.isNotBlank(), onClick = onAsk)
        else {
            TrustButton(
                if (busy) "Please wait" else if (what == CodeFor.Reset) "Save and sign in" else "Confirm", Modifier.fillMaxWidth(),
                enabled = !busy && (accepted || code.length == CODE_LENGTH) && (what == CodeFor.Confirm || password.isNotEmpty()), onClick = onFinish
            )
            if (!accepted) {
                Spacer(Modifier.height(OrbitSpace.xs))
                TrustButton(if (wait > 0) "Send it again in $wait" else "Send it again", Modifier.fillMaxWidth(), filled = false, enabled = !busy && wait == 0, onClick = onAsk)
                Text("Nothing there? Look in spam, and check the address for typos.", color = c.muted, fontSize = OrbitType.label, modifier = Modifier.padding(top = OrbitSpace.md))
            }
        }
    }
}

@Composable
private fun Line(value: String, label: String, type: KeyboardType, modifier: Modifier = Modifier, hidden: Boolean = false, big: Boolean = false, onDone: (() -> Unit)? = null, onValue: (String) -> Unit) {
    val c = OrbitTheme.colors
    TextField(
        value, onValue, modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
        textStyle = if (big) OrbitType.tabular.copy(fontSize = OrbitType.display, fontWeight = FontWeight.Bold, letterSpacing = 6.sp) else TextStyle(fontSize = OrbitType.section),
        visualTransformation = if (hidden) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = type, imeAction = if (onDone == null) ImeAction.Next else ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        colors = TextFieldDefaults.colors(
            focusedTextColor = c.ink, unfocusedTextColor = c.ink, cursorColor = c.ink, focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
            focusedIndicatorColor = c.ink, unfocusedIndicatorColor = c.line, focusedLabelColor = c.muted, unfocusedLabelColor = c.muted
        )
    )
}
