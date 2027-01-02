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
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.platform.LocalDensity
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
import androidx.compose.ui.unit.dp

/** Keeps the latest import or recording so the Create screen can show the user's own work. */
internal fun rememberLastVideo(context: Context, uri: Uri) {
    runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    context.getSharedPreferences("orbit", Context.MODE_PRIVATE).edit().putString("last_video", uri.toString()).apply()
}

@Composable
internal fun ChooseVideoScreen(state: OrbitState, onAllowCamera: (() -> Unit)? = null) {
    val context = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(PhotoPost.MOST)) { state.fromPhone(context, it) }
    val choose = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }
    val drafts = remember { Drafts.list(context).size }
    Box(Modifier.fillMaxSize().background(OrbitVoid)) {
        Box(
            Modifier.fillMaxWidth().height(360.dp).align(Alignment.TopCenter)
                .background(Brush.radialGradient(listOf(OrbitSignal.copy(alpha = OrbitAlpha.wash), OrbitVoid.copy(alpha = 0f))))
        )
        val beside = orbitWindow.size.width > orbitWindow.size.height && orbitWindow.size.width >= 560.dp
        // Next to each other on a screen that is wider than high: below it the picture would leave no room for a button.
        if (beside) Row(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = OrbitSpace.xl, vertical = OrbitSpace.sm), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.xl)) {
            Column(Modifier.weight(1f).fillMaxHeight()) {
                CreateTop(state, mark = false)
                CreateHero(Modifier.weight(1f).fillMaxWidth())
            }
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Column(Modifier.column(OrbitFrame.columnMax)) { CreateWays(state, drafts, onAllowCamera, choose) }
            }
        } else Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = OrbitSpace.xl, vertical = OrbitSpace.sm),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            CreateTop(state, mark = true)
            Column(Modifier.column(OrbitFrame.columnMax)) {
                CreateHero(Modifier.fillMaxWidth().padding(top = OrbitSpace.xxs).aspectRatio(835f / 608f))
                CreateWays(state, drafts, onAllowCamera, choose)
            }
        }
    }
}

@Composable
private fun CreateTop(state: OrbitState, mark: Boolean) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(OrbitSpace.touch).clip(CircleShape).background(OrbitBone.copy(alpha = OrbitAlpha.fill))
                .noRippleClickable(role = Role.Button, onClickLabel = "Close") { closeCreate(state) },
            contentAlignment = Alignment.Center
        ) { Icon(Ph.XBold, "Close", Modifier.size(OrbitIcon.button), tint = OrbitBone) }
        Spacer(Modifier.weight(1f))
        if (mark) NalipoMark(40.dp)
    }
}

/** What to make, and every way to begin. */
@Composable
private fun ColumnScope.CreateWays(state: OrbitState, drafts: Int, onAllowCamera: (() -> Unit)?, choose: () -> Unit) {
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
        "Record here, or choose photos or a video from your phone.",
        color = OrbitBone.copy(alpha = OrbitAlpha.muted),
        style = OrbitText.name,
        modifier = Modifier.padding(top = OrbitSpace.sm, bottom = OrbitSpace.xl)
    )
    if (onAllowCamera != null) {
        CreatePill("Record a video", Ph.VideoCameraBold, signal = true, onClick = onAllowCamera)
        Spacer(Modifier.height(OrbitSpace.sm))
    }
    CreatePill("Choose from your phone", Ph.UploadSimpleBold, signal = false, onClick = choose)
    Spacer(Modifier.height(OrbitSpace.sm))
    // Side by side where the words fit, and below each other when letters are set large.
    val halves: List<Triple<String, ImageVector, () -> Unit>> = listOf(Triple("Write a text post", Ph.PencilSimpleBold) { state.writingPost = true }, Triple("Combine clips", Ph.StackBold) { state.layoutOpen = true })
    if (LocalDensity.current.fontScale > 1.3f) Column(verticalArrangement = Arrangement.spacedBy(OrbitSpace.sm)) { halves.forEach { (label, icon, go) -> CreateHalfPill(label, icon, Modifier.fillMaxWidth(), go) } }
    else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)) { halves.forEach { (label, icon, go) -> CreateHalfPill(label, icon, Modifier.weight(1f), go) } }
    if (drafts > 0) Text(
        if (drafts == 1) "1 draft waiting" else "$drafts drafts waiting",
        color = OrbitBone, style = OrbitText.body.copy(fontWeight = FontWeight.SemiBold),
        modifier = Modifier.align(Alignment.CenterHorizontally).noRippleClickable { state.draftsOpen = true }.padding(horizontal = OrbitSpace.md, vertical = OrbitSpace.sm)
    )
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
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        if (signal) Box(
            Modifier.fillMaxWidth().height(72.dp).clip(shape)
                .background(Brush.verticalGradient(listOf(OrbitSignal.copy(alpha = OrbitAlpha.off), OrbitSignal.copy(alpha = OrbitAlpha.line), OrbitSignal.copy(alpha = 0f))))
        )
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

@Composable
private fun CreateHalfPill(label: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(OrbitRadius.pill)
    Row(
        modifier.height(52.dp).clip(shape).background(OrbitBone.copy(alpha = OrbitAlpha.wash))
            .border(1.dp, OrbitBone.copy(alpha = OrbitAlpha.edge), shape)
            .noRippleClickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = OrbitSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(icon, null, Modifier.size(OrbitIcon.small), tint = OrbitBone)
        Text(label, color = OrbitBone, style = OrbitText.label, textAlign = TextAlign.Center, modifier = Modifier.padding(start = OrbitSpace.xxs), maxLines = 1, softWrap = false)
    }
}
