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
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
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
        CreateSwooshes()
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
            CreateHero(Modifier.fillMaxWidth().padding(top = OrbitSpace.xxs).aspectRatio(898f / 644f))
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
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OrbitSpace.sm)) {
                CreateHalfPill("Write a text post", Ph.PencilSimpleBold, Modifier.weight(1f)) { state.writingPost = true }
                CreateHalfPill("Combine clips", Ph.StackBold, Modifier.weight(1f)) { state.layoutOpen = true }
            }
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
private fun CreateSwooshes() {
    Canvas(Modifier.fillMaxSize()) {
        val lime = OrbitSignal
        fun glow(path: Path, width: Float) {
            drawPath(path, lime.copy(alpha = 0.10f), style = Stroke(width * 3.4f, cap = StrokeCap.Round))
            drawPath(path, lime.copy(alpha = 0.22f), style = Stroke(width * 1.8f, cap = StrokeCap.Round))
            drawPath(path, lime.copy(alpha = 0.85f), style = Stroke(width, cap = StrokeCap.Round))
        }
        val top = Path().apply {
            moveTo(size.width * 0.48f, -size.height * 0.06f)
            cubicTo(size.width * 0.70f, size.height * 0.00f, size.width * 0.92f, size.height * 0.04f, size.width * 1.12f, size.height * 0.11f)
        }
        glow(top, 8f)
        val left = Path().apply {
            moveTo(-size.width * 0.12f, size.height * 0.18f)
            cubicTo(size.width * 0.10f, size.height * 0.22f, size.width * 0.02f, size.height * 0.30f, size.width * 0.22f, size.height * 0.34f)
        }
        glow(left, 7f)
        val right = Path().apply {
            moveTo(size.width * 0.70f, size.height * 0.34f)
            cubicTo(size.width * 0.88f, size.height * 0.38f, size.width * 0.94f, size.height * 0.44f, size.width * 1.16f, size.height * 0.50f)
        }
        glow(right, 7f)
        val bottom = Path().apply {
            moveTo(-size.width * 0.12f, size.height * 0.90f)
            cubicTo(size.width * 0.24f, size.height * 0.84f, size.width * 0.58f, size.height * 0.96f, size.width * 1.14f, size.height * 0.88f)
        }
        glow(bottom, 9f)
        drawCircle(
            brush = Brush.radialGradient(listOf(lime.copy(alpha = 0.16f), Color.Transparent), center = Offset(size.width * 0.52f, size.height * 0.28f), radius = size.minDimension * 0.55f),
            radius = size.minDimension * 0.55f,
            center = Offset(size.width * 0.52f, size.height * 0.28f)
        )
    }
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
            .padding(horizontal = OrbitSpace.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(icon, null, Modifier.size(OrbitIcon.button), tint = OrbitBone)
        Text(label, color = OrbitBone, style = OrbitText.body.copy(fontWeight = FontWeight.SemiBold), textAlign = TextAlign.Center, modifier = Modifier.padding(start = OrbitSpace.xs), maxLines = 1)
    }
}
