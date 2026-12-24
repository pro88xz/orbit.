package com.orbit.social

import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.launch

internal enum class ProfileField(val label: String, val hint: String, val limit: Int) {
    Name("Name", "Your name", 30),
    Bio("Bio", "Say something about you", 150),
    Link("Link", "Add a website", 92)
}

/** Edit profile: cover, photo, then each field on the orbit line. Each one opens its own page and saves on its own. */
@Composable
internal fun EditProfileScreen(
    handle: String, name: String, bio: String, link: String, photo: String,
    uploading: Boolean, signedIn: Boolean,
    cover: @Composable BoxScope.() -> Unit,
    onClose: () -> Unit, onPhoto: () -> Unit, onCover: () -> Unit,
    onSave: suspend (ProfileField, String) -> Boolean
) {
    val c = OrbitTheme.colors
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    fun say(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    var editing by remember { mutableStateOf<ProfileField?>(null) }
    BackHandler(onBack = onClose)

    // Orbit's editor: your picture sits inside its rings, and each detail is a stop on one orbit line.
    Column(Modifier.fillMaxSize().background(c.bg).swallowTaps()) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val coverHeight = maxWidth / COVER_ASPECT
            Box(Modifier.fillMaxWidth().height(coverHeight).background(Color.Black).clickable(onClickLabel = "Change cover", onClick = onCover)) {
                cover()
                Box(Modifier.fillMaxWidth().height(90.dp).background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .65f), Color.Transparent))))
            }
            CircleIcon(Icons.Filled.ArrowBack, "Back", Modifier.statusBarsPadding().padding(start = 12.dp, top = 8.dp), onClose)
            CircleIcon(Icons.Filled.PhotoCamera, "Change cover", Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(end = 12.dp, top = 8.dp), onCover)

            Row(Modifier.padding(start = 12.dp, end = 16.dp, top = coverHeight - 56.dp), verticalAlignment = Alignment.Bottom) {
                Box(Modifier.size(128.dp).clickable(onClickLabel = "Change photo", onClick = onPhoto), contentAlignment = Alignment.Center) {
                    val ink = c.ink
                    val ground = c.bg
                    Canvas(Modifier.fillMaxSize()) {
                        val r = size.minDimension / 2f - 5.dp.toPx()
                        drawCircle(ground, r)
                        drawCircle(ink.copy(alpha = .35f), r, style = Stroke(1.2.dp.toPx()))
                        val a = Math.toRadians(-35.0)
                        drawCircle(ink, 5.dp.toPx(), Offset(center.x + r * cos(a).toFloat(), center.y + r * sin(a).toFloat()))
                    }
                    Box(Modifier.size(104.dp).clip(CircleShape).background(c.tile), contentAlignment = Alignment.Center) {
                        Text(handle.take(1).uppercase(), color = c.ink, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                        if (photo.isNotBlank()) RemotePicture(photo, Modifier.fillMaxSize())
                        if (uploading) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .5f)), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(30.dp))
                        }
                    }
                    Box(Modifier.align(Alignment.BottomEnd).padding(8.dp).size(30.dp).clip(CircleShape).background(c.accent), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.PhotoCamera, null, tint = c.onAccent, modifier = Modifier.size(16.dp))
                    }
                }
                Column(Modifier.padding(start = 6.dp, bottom = 14.dp)) {
                    Text("Your orbit", color = c.ink, fontSize = 22.sp, fontWeight = FontWeight.Black, letterSpacing = (-.6).sp)
                    Text("Tap anything to change it", color = c.muted, fontSize = 13.sp)
                }
            }
        }

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 20.dp).padding(top = 20.dp, bottom = 24.dp)) {
            Stop("Name", name, "Add your name") { editing = ProfileField.Name }
            Stop("Username", "@$handle", "", icon = Icons.Outlined.ContentCopy) {
                clipboard.setText(AnnotatedString("@$handle")); say("Username copied")
            }
            Stop("Bio", bio, "Add a bio", lines = 5) { editing = ProfileField.Bio }
            Stop("Link", link.substringAfter("://"), if (signedIn) "Add a website" else "Sign in to add one", last = true) {
                if (signedIn) editing = ProfileField.Link else say("Sign in to add a link")
            }
            Text(
                if (signedIn) "Everyone can see your profile." else "Saved on this phone. Sign in to save it to your account.",
                color = c.muted, fontSize = 12.sp, modifier = Modifier.padding(start = 38.dp, top = 14.dp)
            )
        }
    }

    editing?.let { field ->
        val current = when (field) { ProfileField.Name -> name; ProfileField.Bio -> bio; ProfileField.Link -> link }
        FieldPage(field, current, onSave) { editing = null }
    }
}

@Composable
private fun Modifier.swallowTaps() = clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}

@Composable
private fun CircleIcon(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.size(38.dp).clip(CircleShape).background(Color.Black.copy(alpha = .5f)).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = Color.White, modifier = Modifier.size(20.dp))
    }
}

/** One detail on the orbit line: a planet (filled once set), its name above, its value below. */
@Composable
private fun Stop(label: String, value: String, hint: String, lines: Int = 1, last: Boolean = false, icon: ImageVector = Icons.Filled.KeyboardArrowRight, onClick: () -> Unit) {
    val c = OrbitTheme.colors
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).clickable(onClick = onClick)) {
        Canvas(Modifier.width(18.dp).fillMaxHeight()) {
            val dot = Offset(size.width / 2f, 17.dp.toPx())
            if (!last) drawLine(c.line, Offset(dot.x, dot.y + 11.dp.toPx()), Offset(dot.x, size.height + 6.dp.toPx()), 1.5.dp.toPx())
            if (value.isBlank()) drawCircle(c.muted, 5.dp.toPx(), dot, style = Stroke(1.5.dp.toPx()))
            else drawCircle(c.ink, 6.dp.toPx(), dot)
        }
        Column(Modifier.weight(1f).padding(start = 20.dp, top = 6.dp, bottom = 18.dp)) {
            Text(label.uppercase(), color = c.muted, fontSize = 11.sp, letterSpacing = 1.6.sp, fontWeight = FontWeight.Bold)
            Text(
                value.ifBlank { hint }, color = if (value.isBlank()) c.muted else c.ink, fontSize = 17.sp, lineHeight = 22.sp,
                fontWeight = if (value.isBlank()) FontWeight.Normal else FontWeight.SemiBold,
                maxLines = lines, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp)
            )
        }
        Icon(icon, null, tint = c.muted, modifier = Modifier.padding(top = 18.dp).size(20.dp))
    }
}

@Composable
private fun FieldPage(field: ProfileField, current: String, onSave: suspend (ProfileField, String) -> Boolean, onDone: () -> Unit) {
    val c = OrbitTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf(current) }
    var saving by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    BackHandler(onBack = onDone)
    fun say(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    fun save() {
        var value = draft.trim()
        if (field == ProfileField.Link && value.isNotBlank()) {
            if (!value.startsWith("http://") && !value.startsWith("https://")) value = "https://$value"
            if (!Regex("https?://[^ ]+\\.[^ ]+").matches(value)) return say("That link doesn't look right")
        }
        saving = true
        scope.launch {
            val ok = onSave(field, value)
            saving = false
            if (ok) onDone() else say("Couldn't save. Check your connection, or sign in again.")
        }
    }
    Column(Modifier.fillMaxSize().background(c.bg).swallowTaps().statusBarsPadding().imePadding()) {
        Box(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 16.dp)) {
            Text("Cancel", color = c.ink, fontSize = 15.sp, modifier = Modifier.align(Alignment.CenterStart).clickable(onClick = onDone).padding(vertical = 10.dp))
            Text(field.label, color = c.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Center))
            Text(
                if (saving) "Saving…" else "Save", color = if (draft.trim() == current) c.muted else c.ink, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.CenterEnd).clickable(enabled = !saving && draft.trim() != current) { save() }.padding(vertical = 10.dp)
            )
        }
        Column(Modifier.padding(horizontal = 16.dp, vertical = 16.dp)) {
            BasicTextField(
                draft, { draft = it.take(field.limit) }, singleLine = field != ProfileField.Bio,
                textStyle = TextStyle(color = c.ink, fontSize = 16.sp), cursorBrush = SolidColor(c.ink),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                decorationBox = { input ->
                    Box {
                        if (draft.isEmpty()) Text(field.hint, color = c.muted.copy(alpha = .7f), fontSize = 16.sp)
                        input()
                    }
                }
            )
            Box(Modifier.padding(top = 10.dp).fillMaxWidth().height(1.dp).background(c.line))
            Text("${draft.length}/${field.limit}", color = c.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
        }
    }
}
