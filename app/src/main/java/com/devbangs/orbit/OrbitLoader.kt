package com.devbangs.orbit

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp


/**
 * Orbit's loader: a grey planet that fills with light, like a moon going from new to full.
 * [progress] fills it for real (0..1); with null it loops while we wait.
 */
@Composable
internal fun OrbitLoader(modifier: Modifier = Modifier, diameter: Dp = 48.dp, progress: Float? = null) {
    val loop by rememberInfiniteTransition(label = "orbitLoader").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1900, easing = LinearEasing), RepeatMode.Restart),
        label = "phase"
    )
    // Indeterminate: sweep the light in over most of the loop, then let it fade before starting again.
    val fill = progress?.coerceIn(0f, 1f) ?: FastOutSlowInEasing.transform((loop / 0.85f).coerceIn(0f, 1f))
    val lit = if (progress != null) 1f else 1f - ((loop - 0.88f) / 0.12f).coerceIn(0f, 1f)
    val shade = OrbitTheme.colors.muted
    val litColor = OrbitTheme.colors.ink
    Canvas(modifier.size(diameter)) {
        val c = center
        val r = this.size.minDimension * 0.38f
        drawCircle(shade, radius = r, center = c)
        val planet = Path().apply { addOval(Rect(c, r)) }
        clipPath(planet) {
            drawCircle(litColor.copy(alpha = lit), radius = r, center = c)
            // A muted disc slides off to the right and uncovers the ink behind it.
            drawCircle(shade, radius = r, center = c + Offset(fill * 2.05f * r, 0f))
        }
    }
}
