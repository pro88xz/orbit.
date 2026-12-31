package com.devbangs.orbit

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp

/** Keeps the latest import or recording so the Create screen can show the user's own work. */
internal fun rememberLastVideo(context: Context, uri: Uri) {
    runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    context.getSharedPreferences("orbit", Context.MODE_PRIVATE).edit().putString("last_video", uri.toString()).apply()
}

@Composable
internal fun ChooseVideoScreen(state: OrbitState, onAllowCamera: (() -> Unit)? = null) {
    val context = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) state.startEditing(uri)
    }
    val choose = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) }
    val drafts = remember { Drafts.list(context).size }
    Box(Modifier.fillMaxSize().background(OrbitVoid)) {
        Box(
            Modifier.fillMaxWidth().height(360.dp).align(Alignment.TopCenter)
                .background(Brush.radialGradient(listOf(OrbitSignal.copy(alpha = OrbitAlpha.wash), OrbitVoid.copy(alpha = 0f))))
        )
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = OrbitSpace.xl, vertical = OrbitSpace.sm)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(OrbitSpace.touch).clip(CircleShape).background(OrbitBone.copy(alpha = OrbitAlpha.fill))
                        .noRippleClickable(role = Role.Button, onClickLabel = "Close") { closeCreate(state) },
                    contentAlignment = Alignment.Center
                ) { Icon(Ph.XBold, "Close", Modifier.size(OrbitIcon.button), tint = OrbitBone) }
                Spacer(Modifier.weight(1f))
                OrbitWordmark(height = OrbitFrame.wordmark, onDark = true)
            }
            Box(Modifier.fillMaxWidth().padding(top = OrbitSpace.xxs)) {
                CreateHero(Modifier.fillMaxWidth().aspectRatio(835f / 608f))
                // Real buttons that do what they say, set around the picture.
                CreateTile(Ph.PencilSimpleBold, "Text post", "Write a text post", Modifier.align(Alignment.TopStart).padding(start = OrbitSpace.xxs, top = OrbitSpace.lg)) { state.writingPost = true }
                CreateTile(Ph.StackBold, "Combine", "Combine clips", Modifier.align(Alignment.TopEnd).padding(end = OrbitSpace.xxs, top = OrbitSpace.lg)) { state.layoutOpen = true }
                if (drafts > 0) CreateTile(
                    Ph.FileTextBold, "Drafts", if (drafts == 1) "1 draft waiting" else "$drafts drafts waiting",
                    Modifier.align(Alignment.BottomEnd).padding(end = OrbitSpace.xs, bottom = OrbitSpace.md), badge = drafts
                ) { state.draftsOpen = true }
            }
            Text(
                buildAnnotatedString {
                    append("Create an\n")
                    withStyle(SpanStyle(color = OrbitSignal)) { append("original") }
                    append(" video")
                },
                color = OrbitBone,
                style = OrbitText.display.copy(fontSize = OrbitType.count, lineHeight = OrbitText.poster.lineHeight, fontWeight = FontWeight.Bold),
                modifier = Modifier.padding(top = OrbitSpace.xs).semantics { heading() }
            )
            Text(
                "Record here, or import one you already made.",
                color = OrbitBone.copy(alpha = OrbitAlpha.muted),
                style = OrbitText.name,
                modifier = Modifier.padding(top = OrbitSpace.sm, bottom = OrbitSpace.xl)
            )
            if (onAllowCamera != null) {
                CreatePill("Record in Orbit", Ph.VideoCameraBold, signal = true, onClick = onAllowCamera)
                Spacer(Modifier.height(OrbitSpace.sm))
            }
            CreatePill("Import a video", Ph.UploadSimpleBold, signal = false, onClick = choose)
            Spacer(Modifier.height(OrbitSpace.sm))
            if (onAllowCamera != null) Row(
                Modifier.fillMaxWidth().padding(top = OrbitSpace.lg, bottom = OrbitSpace.sm),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Ph.LockBold, null, tint = OrbitBone.copy(alpha = OrbitAlpha.muted), modifier = Modifier.size(OrbitIcon.small))
                Text(
                    "Camera and mic are asked only if you record.",
                    color = OrbitBone.copy(alpha = OrbitAlpha.muted),
                    style = OrbitText.meta,
                    modifier = Modifier.padding(start = OrbitSpace.xs)
                )
            }
        }
    }
}

@Composable
private fun CreateHero(modifier: Modifier) {
    val reduced = rememberReducedMotion()
    val drift = if (reduced) 0f else {
        val t = rememberInfiniteTransition(label = "hero")
        val v by t.animateFloat(0f, 1f, infiniteRepeatable(tween(4_800, easing = LinearEasing), RepeatMode.Reverse), label = "float")
        v
    }
    Image(
        painter = painterResource(R.drawable.create_hero),
        contentDescription = null,
        contentScale = ContentScale.Fit,
        modifier = modifier.graphicsLayer { translationY = (drift - 0.5f) * 10f }
    )
}

@Composable
private fun CreatePill(label: String, icon: ImageVector, signal: Boolean, onClick: () -> Unit) {
    val fill = if (signal) OrbitSignal else OrbitVoid
    val ink = if (signal) OrbitVoid else OrbitBone
    val shape = RoundedCornerShape(OrbitRadius.pill)
    Box(
        Modifier.fillMaxWidth().then(
            if (!signal) Modifier else Modifier.drawBehind {
                // A few wider, fainter copies of the button's own shape make the light around it.
                for (i in 1..6) {
                    val grow = i * 3.dp.toPx()
                    drawRoundRect(
                        OrbitSignal.copy(alpha = 0.075f), androidx.compose.ui.geometry.Offset(-grow, -grow), androidx.compose.ui.geometry.Size(size.width + grow * 2, size.height + grow * 2),
                        androidx.compose.ui.geometry.CornerRadius(size.height / 2 + grow)
                    )
                }
            }
        ),
        contentAlignment = Alignment.Center
    ) {
        Row(
            Modifier.fillMaxWidth().height(56.dp).clip(shape).background(fill)
                .then(if (signal) Modifier else Modifier.border(1.dp, OrbitBone.copy(alpha = OrbitAlpha.edge), shape))
                .noRippleClickable(role = Role.Button, onClick = onClick)
                .padding(horizontal = OrbitSpace.lg),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(icon, null, Modifier.size(OrbitIcon.button), tint = ink)
            Box(Modifier.padding(horizontal = OrbitSpace.sm).width(1.dp).height(OrbitSpace.xl).background(ink.copy(alpha = OrbitAlpha.edge)))
            Text(label, color = ink, style = OrbitText.name.copy(fontWeight = FontWeight.Bold))
        }
    }
}

/** A button set beside the picture: an icon in a tile, its short name under it, and a count when something is waiting. */
@Composable
private fun CreateTile(icon: ImageVector, label: String, description: String, modifier: Modifier, badge: Int = 0, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier.noRippleClickable(role = Role.Button, onClickLabel = description, onClick = onClick).semantics(mergeDescendants = true) { contentDescription = description }.padding(OrbitSpace.xxs),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(60.dp).clip(shape)
                    .background(Brush.verticalGradient(listOf(OrbitBone.copy(alpha = OrbitAlpha.fill), OrbitBone.copy(alpha = OrbitAlpha.wash))))
                    .border(1.dp, OrbitBone.copy(alpha = OrbitAlpha.edge), shape),
                contentAlignment = Alignment.Center
            ) { Icon(icon, null, Modifier.size(OrbitIcon.button), tint = OrbitBone) }
            if (badge > 0) Box(
                Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-6).dp).defaultMinSize(minWidth = 22.dp, minHeight = 22.dp).clip(CircleShape).background(OrbitSignal).padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center
            ) { Text(if (badge > 99) "99+" else "$badge", color = OrbitVoid, style = OrbitText.micro.copy(fontWeight = FontWeight.Bold)) }
        }
        Text(label, color = OrbitBone.copy(alpha = OrbitAlpha.muted), style = OrbitText.meta, maxLines = 1, softWrap = false, modifier = Modifier.padding(top = OrbitSpace.xxs))
    }
}
