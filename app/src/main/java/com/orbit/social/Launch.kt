package com.orbit.social

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Orbit's launch screen: pure black, the app icon's ring in the centre, the wordmark at the bottom.
 * The ring is drawn at the same size and place as the system launch screen's icon (a 288dp canvas
 * with the icon's own proportions), so the hand-off between the two doesn't jump.
 */
@Composable
internal fun LaunchScreen() {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val wordmarkAlpha by animateFloatAsState(if (shown) 1f else 0f, tween(500), label = "wordmark")
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Canvas(Modifier.align(Alignment.Center).size(288.dp)) {
            val scale = size.width / 108f
            drawCircle(
                Color.White,
                radius = 21.92f * scale,
                center = center,
                style = Stroke(10.46f * scale)
            )
        }
        Text(
            "orbit",
            color = Color.White,
            fontSize = 30.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = (-1.8).sp,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 48.dp).alpha(wordmarkAlpha)
        )
    }
}
