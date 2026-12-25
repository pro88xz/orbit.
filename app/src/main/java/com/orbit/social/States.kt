package com.orbit.social

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
    Column(
        modifier.fillMaxWidth().padding(OrbitSpace.xxl).semantics { contentDescription = label },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (progress != null) {
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                color = OrbitSignal,
                trackColor = mute.copy(alpha = 0.24f)
            )
            Text(
                "${(progress.coerceIn(0f, 1f) * 100).toInt()}%",
                color = ink, fontSize = OrbitType.meta, fontWeight = FontWeight.SemiBold,
                style = OrbitType.tabular, modifier = Modifier.padding(top = OrbitSpace.xs)
            )
        } else {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                color = OrbitTheme.colors.ink,
                trackColor = mute.copy(alpha = 0.24f)
            )
        }
        Text(label, color = mute, fontSize = OrbitType.body, modifier = Modifier.padding(top = OrbitSpace.sm), textAlign = TextAlign.Center)
    }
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
