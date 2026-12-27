package com.devbangs.orbit

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun EmptyState(
    title: String,
    body: String,
    action: String? = null,
    onAction: (() -> Unit)? = null,
    secondary: String? = null,
    onSecondary: (() -> Unit)? = null,
    ink: Color = OrbitTheme.colors.ink,
    mute: Color = OrbitTheme.colors.muted,
    modifier: Modifier = Modifier
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = OrbitSpace.xxl, vertical = OrbitSpace.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(title, color = ink, fontSize = OrbitType.section, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(
            body, color = mute, fontSize = OrbitType.body, textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = OrbitSpace.xs)
        )
        if (action != null && onAction != null) {
            Spacer(Modifier.height(OrbitSpace.lg))
            StateAction(action, filled = true, ink = ink, onClick = onAction)
        }
        if (secondary != null && onSecondary != null) {
            Spacer(Modifier.height(OrbitSpace.xs))
            StateAction(secondary, filled = false, ink = ink, onClick = onSecondary)
        }
    }
}

@Composable
internal fun LoadingState(
    label: String,
    progress: Float? = null,
    ink: Color = OrbitTheme.colors.ink,
    mute: Color = OrbitTheme.colors.muted,
    modifier: Modifier = Modifier
) {
    SkeletonList(label = label, ink = ink, modifier = modifier)
}

/** Quiet list placeholders. No loading sentence and no horizontal bar. */
@Composable
internal fun SkeletonList(
    label: String,
    ink: Color = OrbitTheme.colors.ink,
    rows: Int = 6,
    modifier: Modifier = Modifier
) {
    val pulse = rememberShimmer()
    Column(
        modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)
            .semantics { contentDescription = label },
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        repeat(rows) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).clip(CircleShape).background(ink.copy(alpha = 0.08f + 0.06f * pulse)))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.fillMaxWidth(0.46f).height(12.dp).clip(RoundedCornerShape(6.dp)).background(ink.copy(alpha = 0.10f + 0.06f * pulse)))
                    Box(Modifier.fillMaxWidth(0.72f).height(10.dp).clip(RoundedCornerShape(6.dp)).background(ink.copy(alpha = 0.07f + 0.05f * pulse)))
                }
            }
        }
    }
}

@Composable
internal fun SkeletonGrid(label: String, ink: Color = OrbitTheme.colors.ink, modifier: Modifier = Modifier) {
    val pulse = rememberShimmer()
    Column(
        modifier.fillMaxWidth().padding(2.dp).semantics { contentDescription = label },
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        repeat(3) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                repeat(3) {
                    Box(
                        Modifier.weight(1f).height(148.dp)
                            .background(ink.copy(alpha = 0.08f + 0.06f * pulse))
                    )
                }
            }
        }
    }
}

/** Feed launch/loading is an Orbit-owned moment: broken ring, no caption, quiet chrome skeletons. */
@Composable
internal fun FeedLoadingState(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().background(OrbitVoid).semantics { contentDescription = "Loading feed" }) {
        OrbitBrokenRing(Modifier.align(Alignment.Center), diameter = 56.dp, color = OrbitBone)
        Column(
            Modifier.align(Alignment.BottomStart).padding(start = 18.dp, end = 72.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SkeletonBone(width = 120.dp, height = 12.dp)
            SkeletonBone(width = 196.dp, height = 10.dp)
            SkeletonBone(width = 148.dp, height = 10.dp)
        }
        Column(
            Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            repeat(4) { Box(Modifier.size(36.dp).clip(CircleShape).background(OrbitBone.copy(alpha = 0.10f))) }
        }
    }
}

@Composable
internal fun OrbitBrokenRing(
    modifier: Modifier = Modifier,
    diameter: Dp = 56.dp,
    color: Color = OrbitBone
) {
    val reduced = rememberReducedMotion()
    val spin by rememberInfiniteTransition(label = "orbitRing").animateFloat(
        0f, 360f, infiniteRepeatable(tween(if (reduced) 1 else 1400, easing = LinearEasing)),
        label = "orbitRingSpin"
    )
    val pulse by rememberInfiniteTransition(label = "orbitRingPulse").animateFloat(
        0.72f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse),
        label = "orbitRingAlpha"
    )
    Canvas(
        modifier.size(diameter).graphicsLayer { rotationZ = if (reduced) 0f else spin }
    ) {
        val stroke = size.minDimension * 0.16f
        val inset = stroke / 2f + 1.dp.toPx()
        drawArc(
            color = color.copy(alpha = if (reduced) 0.88f else pulse),
            startAngle = -48f,
            sweepAngle = 286f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = Size(size.width - inset * 2, size.height - inset * 2),
            style = Stroke(width = stroke, cap = StrokeCap.Butt)
        )
    }
}

@Composable
private fun SkeletonBone(width: Dp, height: Dp) {
    val pulse = rememberShimmer()
    Box(
        Modifier.width(width).height(height).clip(RoundedCornerShape(6.dp))
            .background(OrbitBone.copy(alpha = 0.10f + 0.06f * pulse))
    )
}

@Composable
private fun rememberShimmer(): Float {
    if (rememberReducedMotion()) return 0.5f
    val pulse by rememberInfiniteTransition(label = "skeleton").animateFloat(
        0f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse),
        label = "skeletonPulse"
    )
    return pulse
}

@Composable
internal fun ErrorState(
    title: String,
    body: String,
    ink: Color = OrbitTheme.colors.ink,
    mute: Color = OrbitTheme.colors.muted,
    modifier: Modifier = Modifier,
    onRetry: () -> Unit
) {
    EmptyState(
        title = title,
        body = body,
        action = "Try again",
        onAction = onRetry,
        ink = ink,
        mute = mute,
        modifier = modifier
    )
}

@Composable
internal fun OfflineState(
    onRetry: () -> Unit,
    ink: Color = OrbitTheme.colors.ink,
    mute: Color = OrbitTheme.colors.muted,
    modifier: Modifier = Modifier
) {
    EmptyState(
        title = "You're offline",
        body = "Orbit can't reach the network. Cached videos stay on this phone until you reconnect.",
        action = "Try again",
        onAction = onRetry,
        ink = ink,
        mute = mute,
        modifier = modifier
    )
}

@Composable
internal fun PermissionState(
    title: String,
    body: String,
    action: String,
    onAction: () -> Unit,
    secondary: String? = null,
    onSecondary: (() -> Unit)? = null,
    ink: Color = OrbitTheme.colors.ink,
    mute: Color = OrbitTheme.colors.muted,
    modifier: Modifier = Modifier
) {
    EmptyState(
        title = title,
        body = body,
        action = action,
        onAction = onAction,
        secondary = secondary,
        onSecondary = onSecondary,
        ink = ink,
        mute = mute,
        modifier = modifier
    )
}

@Composable
internal fun CenteredState(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun StateAction(label: String, filled: Boolean, ink: Color, onClick: () -> Unit) {
    val c = OrbitTheme.colors
    Box(
        Modifier.fillMaxWidth().height(OrbitSpace.touch)
            .clip(RoundedCornerShape(OrbitRadius.input))
            .background(if (filled) c.accent else Color.Transparent)
            .border(1.dp, if (filled) Color.Transparent else c.line, RoundedCornerShape(OrbitRadius.input))
            .noRippleClickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (filled) c.onAccent else ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}
