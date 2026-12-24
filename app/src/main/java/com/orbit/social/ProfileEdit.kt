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

/** One page: cover, photo, then every field editable in place with a single Save. */
@Composable
internal fun EditProfileScreen(
    handle: String, name: String, bio: String, link: String, photo: String,
    uploading: Boolean, signedIn: Boolean,
    cover: @Composable BoxScope.() -> Unit,
    onClose: () -> Unit, onPhoto: () -> Unit, onCover: () -> Unit,
    onSave: suspend (ProfileField, String) -> Boolean
) {
    val c = OrbitTheme.colors
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var n by androidx.compose.runtime.remember(name) { androidx.compose.runtime.mutableStateOf(name) }
    var b by androidx.compose.runtime.remember(bio) { androidx.compose.runtime.mutableStateOf(bio) }
    var l by androidx.compose.runtime.remember(link) { androidx.compose.runtime.mutableStateOf(link) }
    fun say(t: String) = android.widget.Toast.makeText(context, t, android.widget.Toast.LENGTH_SHORT).show()
    fun save() {
        val site = l.trim().let { if (it.isBlank() || it.startsWith("http://") || it.startsWith("https://")) it else "https://$it" }
        if (site.isNotBlank() && !Regex("https?://[^ ]+\\.[^ ]+").matches(site)) return say("That link doesn't look right")
        scope.launch {
            var ok = true
            if (n.trim() != name) ok = onSave(ProfileField.Name, n.trim())
            if (ok && b.trim() != bio) ok = onSave(ProfileField.Bio, b.trim())
            if (ok && site != link) ok = onSave(ProfileField.Link, site)
            if (ok) onClose() else say("Couldn't save. Check your connection.")
        }
    }
    androidx.activity.compose.BackHandler(onBack = onClose)
    Column(
        Modifier.fillMaxSize().background(c.bg).swallowTaps().statusBarsPadding().imePadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("←", color = c.ink, fontSize = 26.sp, modifier = Modifier.clickable(onClickLabel = "Back", onClick = onClose).padding(end = 20.dp))
            Text("Edit profile", color = c.ink, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
            Text("Save", color = c.onAccent, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(c.accent).clickable { save() }.padding(horizontal = 20.dp, vertical = 12.dp))
        }
        Box(Modifier.fillMaxWidth().padding(top = 10.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(COVER_ASPECT).clip(RoundedCornerShape(20.dp)).background(Color.Black)) { cover() }
            Text("Change cover", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopEnd).padding(10.dp).clip(RoundedCornerShape(12.dp))
                    .background(Color.Black.copy(alpha = .6f)).clickable(onClick = onCover).padding(horizontal = 12.dp, vertical = 10.dp))
        }
        Column(Modifier.fillMaxWidth().clickable(onClick = onPhoto).padding(top = 12.dp, bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(96.dp).clip(CircleShape).background(c.tile)) { if (photo.isNotBlank()) RemotePicture(photo, Modifier.fillMaxSize()) }
            Text(if (uploading) "Uploading…" else "Change photo", color = c.ink, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))
        }
        EditGroup("IDENTITY") {
            EditLine("Name", n, "Your name") { n = it.take(30) }
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Username", color = c.muted, modifier = Modifier.width(96.dp))
                Text("@$handle", color = c.muted, maxLines = 1, modifier = Modifier.weight(1f))
                val clip = androidx.compose.ui.platform.LocalClipboardManager.current
                Text("Copy", color = c.ink, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable { clip.setText(androidx.compose.ui.text.AnnotatedString("@$handle")); say("Copied") })
            }
        }
        EditGroup("ABOUT") {
            EditLine("Bio", b, "Say something about you", count = "${b.length}/150") { b = it.take(150) }
            if (signedIn) EditLine("Link", l, "Add a website") { l = it.trim().take(92) }
        }
        Text(if (signedIn) "Visible to everyone." else "Sign in to save this to your account.", color = c.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 12.dp))
    }
}

@Composable
private fun EditGroup(title: String, content: @Composable () -> Unit) {
    Text(title, color = OrbitTheme.colors.muted, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp, modifier = Modifier.padding(top = 8.dp, bottom = 8.dp))
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(OrbitTheme.colors.tile)) { content() }
}

@Composable
private fun EditLine(label: String, value: String, hint: String, count: String? = null, onChange: (String) -> Unit) {
    val c = OrbitTheme.colors
    Row(Modifier.fillMaxWidth().padding(16.dp)) {
        Column(Modifier.width(96.dp)) {
            Text(label, color = c.muted)
            if (count != null) Text(count, color = c.muted, fontSize = 11.sp)
        }
        androidx.compose.foundation.text.BasicTextField(
            value, onChange, modifier = Modifier.weight(1f),
            textStyle = androidx.compose.ui.text.TextStyle(color = c.ink, fontSize = 16.sp),
            cursorBrush = androidx.compose.ui.graphics.SolidColor(c.ink),
            decorationBox = { field -> Box { if (value.isEmpty()) Text(hint, color = c.muted); field() } }
        )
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
