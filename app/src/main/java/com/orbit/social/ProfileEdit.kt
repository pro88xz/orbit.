package com.orbit.social

import android.widget.Toast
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

internal enum class ProfileField(val label: String, val hint: String, val limit: Int) {
    Name("Name", "Your name", 30),
    Bio("Bio", "Say something about you", 150),
    Link("Link", "Add a website", 92)
}

/** Edit profile: cover, photo, then one row per field. Each row opens its own page and saves on its own. */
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
    val card = if (c.bg.luminance() > .5f) Color.White else c.panel
    BackHandler(onBack = onClose)

    BoxWithConstraints(Modifier.fillMaxSize().background(c.bg).swallowTaps()) {
        val coverHeight = maxWidth / COVER_ASPECT
        val sheetTop = coverHeight - 22.dp
        Box(Modifier.fillMaxWidth().height(coverHeight).background(Color.Black).clickable(onClickLabel = "Change cover", onClick = onCover)) {
            cover()
            Box(Modifier.fillMaxWidth().height(90.dp).background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .65f), Color.Transparent))))
        }
        Box(Modifier.statusBarsPadding().padding(start = 12.dp, top = 8.dp).size(38.dp).clip(CircleShape).background(Color.Black.copy(alpha = .5f)).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.ArrowBack, "Back", tint = Color.White, modifier = Modifier.size(22.dp))
        }
        Text(
            "Change cover", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(end = 12.dp, top = 9.dp)
                .clip(CircleShape).background(Color.Black.copy(alpha = .5f)).clickable(onClick = onCover)
                .padding(horizontal = 14.dp, vertical = 9.dp)
        )

        Box(Modifier.fillMaxSize().padding(top = sheetTop).clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(c.bg).swallowTaps()) {
            Column(Modifier.fillMaxSize().padding(top = 66.dp)) {
                Text(
                    if (uploading) "Uploading…" else "Change photo", color = c.ink, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.CenterHorizontally).clickable(onClick = onPhoto).padding(10.dp)
                )
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 12.dp).padding(bottom = 24.dp)) {
                    Spacer(Modifier.height(8.dp))
                    Card(card) {
                        Line("Name", name, "Add your name") { editing = ProfileField.Name }
                        Line("Username", handle, "", icon = Icons.Outlined.ContentCopy) {
                            clipboard.setText(AnnotatedString("@$handle")); say("Username copied")
                        }
                    }
                    Text("Basic info", color = c.muted, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, top = 18.dp, bottom = 8.dp))
                    Card(card) {
                        Line("Bio", bio, "Add a bio", lines = 5) { editing = ProfileField.Bio }
                        Line("Link", link.substringAfter("://"), if (signedIn) "Add a website" else "Sign in to add one") {
                            if (signedIn) editing = ProfileField.Link else say("Sign in to add a link")
                        }
                    }
                    Text(
                        if (signedIn) "Everyone can see your profile." else "Saved on this phone. Sign in to save it to your account.",
                        color = c.muted, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp, top = 12.dp)
                    )
                }
            }
        }

        // Drawn last so it sits over both the cover and the sheet.
        Box(
            Modifier.align(Alignment.TopCenter).offset(y = sheetTop - 48.dp).size(108.dp).clip(CircleShape)
                .background(c.tile).border(3.dp, c.bg, CircleShape).clickable(onClickLabel = "Change photo", onClick = onPhoto),
            contentAlignment = Alignment.Center
        ) {
            Text(handle.take(1).uppercase(), color = c.ink, fontSize = 34.sp, fontWeight = FontWeight.Bold)
            if (photo.isNotBlank()) RemotePicture(photo, Modifier.fillMaxSize().padding(3.dp).clip(CircleShape))
            Box(Modifier.fillMaxSize().padding(3.dp).clip(CircleShape).background(Color.Black.copy(alpha = .35f)), contentAlignment = Alignment.Center) {
                if (uploading) CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(30.dp))
                else Icon(Icons.Filled.PhotoCamera, null, tint = Color.White, modifier = Modifier.size(34.dp))
            }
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
private fun Card(color: Color, rows: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(color).padding(vertical = 4.dp), content = rows)
}

@Composable
private fun Line(label: String, value: String, hint: String, lines: Int = 1, icon: ImageVector = Icons.Filled.KeyboardArrowRight, onClick: () -> Unit) {
    val c = OrbitTheme.colors
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 50.dp).padding(horizontal = 16.dp, vertical = 14.dp)) {
        Text(label, color = c.muted, fontSize = 15.sp, modifier = Modifier.width(112.dp))
        Text(
            value.ifBlank { hint }, color = if (value.isBlank()) c.muted.copy(alpha = .7f) else c.ink,
            fontSize = 15.sp, lineHeight = 20.sp, fontWeight = if (value.isBlank()) FontWeight.Normal else FontWeight.SemiBold,
            maxLines = lines, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(8.dp))
        Icon(icon, null, tint = c.muted, modifier = Modifier.size(20.dp))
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
