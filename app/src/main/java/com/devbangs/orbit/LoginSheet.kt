package com.devbangs.orbit

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Sign-in questions that match what this sheet actually does. */
internal data class LoginFaqItem(val ask: Int, val answer: Int)

internal object LoginFaq {
    val items = listOf(
        LoginFaqItem(R.string.login_faq_google_q, R.string.login_faq_google_a),
        LoginFaqItem(R.string.login_faq_email_q, R.string.login_faq_email_a),
        LoginFaqItem(R.string.login_faq_create_q, R.string.login_faq_create_a),
        LoginFaqItem(R.string.login_faq_reset_q, R.string.login_faq_reset_a),
        LoginFaqItem(R.string.login_faq_watch_q, R.string.login_faq_watch_a),
    )
}

/** Google's G, drawn in one colour so it stays on the six. */
internal val GoogleG: ImageVector by lazy {
    ImageVector.Builder("GoogleG", 24.dp, 24.dp, 24f, 24f).addPath(
        addPathNodes(
            "M22.56,12.25c0,-0.78 -0.07,-1.53 -0.2,-2.25H12v4.26h5.92c-0.26,1.37 -1.04,2.53 -2.21,3.31v2.77h3.57c2.08,-1.92 3.28,-4.74 3.28,-8.09z" +
                "M12,23c2.97,0 5.46,-0.98 7.28,-2.66l-3.57,-2.77c-0.98,0.66 -2.23,1.06 -3.71,1.06 -2.86,0 -5.29,-1.93 -6.16,-4.53H2.18v2.84C3.99,20.53 7.7,23 12,23z" +
                "M5.84,14.09c-0.22,-0.66 -0.35,-1.36 -0.35,-2.09s0.13,-1.43 0.35,-2.09V7.07H2.18C1.43,8.55 1,10.22 1,12s0.43,3.45 1.18,4.93l2.85,-2.22 0.81,-0.62z" +
                "M12,5.38c1.62,0 3.06,0.56 4.21,1.64l3.15,-3.15C17.45,2.09 14.97,1 12,1 7.7,1 3.99,3.47 2.18,7.07l3.66,2.84c0.87,-2.6 3.3,-4.53 6.16,-4.53z"
        ),
        fill = SolidColor(OrbitVoid)
    ).build()
}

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
    var faq by remember { mutableStateOf(false) }
    val mode = create
    val c = OrbitTheme.colors
    if (mode == true && born == null) {
        AgeSteps({ born = it; null }, onClose, { create = null }, "Just watch") {}
        return
    }
    var confirming by remember { mutableStateOf(false) }
    if (resetMode || confirming) {
        CodeSteps(email, if (confirming) CodeFor.Confirm else CodeFor.Reset, onSignedIn) { resetMode = false; confirming = false }
        return
    }
    fun back() {
        when {
            faq -> faq = false
            mode == null -> onClose()
            else -> { create = null; message = null; fieldErrors = AuthFieldErrors() }
        }
    }
    BackHandler { back() }

    val ready = mode != null && !busy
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
            if (message == AuthWords.CONFIRM) { message = null; confirming = true }
            else if (message == null) {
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

    Box(Modifier.fillMaxSize().background(OrbitVoid.copy(alpha = OrbitAlpha.control)).noRippleClickable(onClick = onClose)) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().padding(top = 64.dp)
                .clip(RoundedCornerShape(topStart = OrbitRadius.sheet, topEnd = OrbitRadius.sheet)).background(c.bg)
                .noFeedbackClickable("Sign in") {}
                .navigationBarsPadding().imePadding()
        ) {
            if (faq) {
                LoginFaqPage(onBack = { faq = false })
            } else {
                LoginSheetBody(
                    mode = mode,
                    username = username,
                    email = email,
                    password = password,
                    message = message,
                    fieldErrors = fieldErrors,
                    busy = busy,
                    ready = ready,
                    onBack = { back() },
                    onFaq = { faq = true },
                    onGoogle = { google() },
                    onEmail = { create = false; message = null },
                    onUsername = { v -> username = v.lowercase().filter { it.isLetterOrDigit() || it == '.' || it == '_' }.take(24); fieldErrors = fieldErrors.copy(username = null) },
                    onEmailChange = { email = it.trim(); fieldErrors = fieldErrors.copy(email = null) },
                    onPassword = { password = it; fieldErrors = fieldErrors.copy(password = null) },
                    onSend = { send() },
                    onForgot = { resetMode = true; message = null },
                    onSignUp = { create = true; message = null },
                    onHaveAccount = { create = false; message = null },
                )
            }
        }
    }
}

@Composable
internal fun LoginSheetBody(
    mode: Boolean?,
    username: String,
    email: String,
    password: String,
    message: String?,
    fieldErrors: AuthFieldErrors,
    busy: Boolean,
    ready: Boolean,
    onBack: () -> Unit,
    onFaq: () -> Unit,
    onGoogle: () -> Unit,
    onEmail: () -> Unit,
    onUsername: (String) -> Unit,
    onEmailChange: (String) -> Unit,
    onPassword: (String) -> Unit,
    onSend: () -> Unit,
    onForgot: () -> Unit,
    onSignUp: () -> Unit,
    onHaveAccount: () -> Unit,
) {
    val c = OrbitTheme.colors
    Column(Modifier.fillMaxSize()) {
        LoginHeader(onBack = onBack, onFaq = onFaq)
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = OrbitSpace.xl),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(OrbitSpace.md))
            NalipoMark()
            Spacer(Modifier.height(OrbitSpace.md))
            Text(
                stringResource(
                    when (mode) {
                        null -> R.string.login_title
                        true -> R.string.login_create_title
                        false -> R.string.login_email_title
                    }
                ),
                color = c.ink, style = OrbitText.title, textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() }
            )
            if (mode == null) {
                Spacer(Modifier.height(OrbitSpace.xs))
                Text(stringResource(R.string.login_tagline), color = c.muted, style = OrbitText.body, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(OrbitSpace.xxl))
            if (mode == null) {
                LoginChoiceButton(stringResource(R.string.login_continue_google), GoogleG, filled = true, enabled = !busy, onClick = onGoogle)
                Spacer(Modifier.height(OrbitSpace.sm))
                LoginChoiceButton(stringResource(R.string.login_continue_email), Ph.EnvelopeSimpleBold, filled = false, enabled = !busy, onClick = onEmail)
            } else {
                if (mode) {
                    SheetField(username, onUsername, stringResource(R.string.login_username))
                    fieldErrors.username?.let { Text(it, color = c.clay, fontSize = OrbitType.label, modifier = Modifier.align(Alignment.Start).padding(bottom = 8.dp)) }
                }
                SheetField(email, onEmailChange, stringResource(R.string.login_email), KeyboardType.Email)
                fieldErrors.email?.let { Text(it, color = c.clay, fontSize = OrbitType.label, modifier = Modifier.align(Alignment.Start).padding(bottom = 8.dp)) }
                SheetField(password, onPassword, stringResource(R.string.login_password), KeyboardType.Password)
                fieldErrors.password?.let { Text(it, color = c.clay, fontSize = OrbitType.label, modifier = Modifier.align(Alignment.Start).padding(bottom = 8.dp)) }
                Spacer(Modifier.height(OrbitSpace.xs))
                SheetButton(
                    if (busy) stringResource(R.string.login_please_wait) else if (mode) stringResource(R.string.login_create_account) else stringResource(R.string.login_email_title),
                    filled = true, enabled = ready, onClick = onSend
                )
                if (mode == false) {
                    Text(
                        "Forgot password", color = c.ink, fontSize = OrbitType.body, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.noRippleClickable { onForgot() }.padding(8.dp)
                    )
                }
            }
            message?.let { Text(it, color = c.clay, fontSize = OrbitType.body, modifier = Modifier.padding(top = 8.dp)) }
            Spacer(Modifier.height(OrbitSpace.xl))
        }
        LoginFooter(mode = mode, busy = busy, onSignUp = onSignUp, onHaveAccount = onHaveAccount)
    }
}

@Composable
internal fun LoginFaqPage(onBack: () -> Unit) {
    val c = OrbitTheme.colors
    Column(Modifier.fillMaxSize()) {
        LoginHeader(onBack = onBack, onFaq = null)
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = OrbitSpace.xl, vertical = OrbitSpace.xs)
        ) {
            Text(stringResource(R.string.login_faq_title), color = c.ink, style = OrbitText.title, modifier = Modifier.semantics { heading() })
            Spacer(Modifier.height(OrbitSpace.md))
            LoginFaq.items.forEachIndexed { i, item ->
                Text(stringResource(item.ask), color = c.ink, style = OrbitText.name)
                Spacer(Modifier.height(OrbitSpace.xs))
                Text(stringResource(item.answer), color = c.muted, style = OrbitText.body)
                if (i < LoginFaq.items.lastIndex) Spacer(Modifier.height(OrbitSpace.lg))
            }
            Spacer(Modifier.height(OrbitSpace.xl))
        }
    }
}

@Composable
private fun LoginHeader(onBack: () -> Unit, onFaq: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().height(OrbitFrame.topBar).padding(horizontal = OrbitSpace.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OrbitIconButton(Ph.ArrowLeftBold, stringResource(R.string.login_back), onClick = onBack)
        Spacer(Modifier.weight(1f))
        if (onFaq != null) {
            OrbitIconButton(Ph.QuestionBold, stringResource(R.string.login_faq), style = DiscStyle.Quiet, onClick = onFaq)
        }
    }
}

@Composable
private fun NalipoMark() {
    val tile = RoundedCornerShape(OrbitSpace.md)
    Box(
        Modifier.size(64.dp).clip(tile).background(colorResource(R.color.ic_launcher_background)),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(R.drawable.ic_launcher_foreground),
            contentDescription = stringResource(R.string.login_mark),
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
private fun LoginChoiceButton(label: String, icon: ImageVector, filled: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val c = OrbitTheme.colors
    val paint = if (enabled) buttonPaint(if (filled) ButtonRole.Signal else ButtonRole.Quiet, c)
    else ButtonPaint(c.ink.copy(alpha = OrbitAlpha.fill), c.ink.copy(alpha = OrbitAlpha.off), Color.Transparent)
    val shape = RoundedCornerShape(OrbitRadius.pill)
    Box(
        Modifier.fillMaxWidth().column(OrbitFrame.buttonMax).heightIn(min = OrbitSpace.touch)
            .noRippleClickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.fillMaxWidth().height(OrbitFrame.topBar)
                .then(if (paint.lift) Modifier.lifted(OrbitFrame.topBar / 2) else Modifier)
                .clip(shape).background(paint.fill)
                .then(if (paint.edge.alpha > 0f) Modifier.border(1.dp, paint.edge, shape) else Modifier)
        ) {
            Icon(icon, null, tint = paint.ink, modifier = Modifier.align(Alignment.CenterStart).padding(start = OrbitSpace.lg).size(OrbitIcon.button))
            Text(label, color = paint.ink, style = OrbitText.name.copy(fontWeight = FontWeight.Bold), modifier = Modifier.align(Alignment.Center))
        }
    }
}

@Composable
private fun LoginFooter(mode: Boolean?, busy: Boolean, onSignUp: () -> Unit, onHaveAccount: () -> Unit) {
    val c = OrbitTheme.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = OrbitSpace.xl).padding(bottom = OrbitSpace.sm)) {
        LoginAgreeLine(Modifier.fillMaxWidth().padding(bottom = OrbitSpace.sm), TextAlign.Center)
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
        Row(
            Modifier.fillMaxWidth().heightIn(min = OrbitSpace.touch),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (mode == true) {
                Text(
                    stringResource(R.string.login_have_account), color = c.ink, style = OrbitText.body.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.noRippleClickable(enabled = !busy, role = Role.Button, onClick = onHaveAccount).padding(OrbitSpace.sm)
                )
            } else {
                Text(stringResource(R.string.login_no_account), color = c.muted, style = OrbitText.body)
                Text(
                    stringResource(R.string.login_sign_up), color = c.ink, style = OrbitText.body.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.noRippleClickable(enabled = !busy, role = Role.Button, onClick = onSignUp).padding(OrbitSpace.sm)
                )
            }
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

@Preview(name = "Sign-in sheet", widthDp = 393, heightDp = 852, showBackground = true)
@Composable
private fun LoginSheetPreview() {
    Themed(false) {
        LoginSheetBody(
            mode = null, username = "", email = "", password = "", message = null, fieldErrors = AuthFieldErrors(),
            busy = false, ready = false, onBack = {}, onFaq = {}, onGoogle = {}, onEmail = {},
            onUsername = {}, onEmailChange = {}, onPassword = {}, onSend = {}, onForgot = {}, onSignUp = {}, onHaveAccount = {}
        )
    }
}

@Preview(name = "Sign-in FAQ", widthDp = 393, heightDp = 852, showBackground = true)
@Composable
private fun LoginFaqPreview() {
    Themed(false) { LoginFaqPage(onBack = {}) }
}
