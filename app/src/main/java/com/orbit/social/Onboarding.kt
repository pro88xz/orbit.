package com.orbit.social

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

private val OnbMuted = Color(0xFF9A9CA6)
private val OnbRing = Color(0xFF2E2F38)

private data class OnboardingPage(val title: String, val body: String)

private val onboardingPages = listOf(
    OnboardingPage(
        "Welcome to orbit",
        "Share original videos with the people you keep close."
    ),
    OnboardingPage(
        "Your people, in rings",
        "Put someone in your inner circle to see them first, or in your outer ring to keep them nearby. Your Orbit feed follows your rings."
    ),
    OnboardingPage(
        "Only the real thing",
        "Videos carrying another app's watermark are blocked when you share. Orbit is for what you actually made."
    )
)

/** Shown once, on first launch. [onDone] is called on Skip or on the last screen's button. */
@Composable
internal fun OnboardingScreen(onDone: () -> Unit) {
    val pagerState = rememberPagerState { onboardingPages.size }
    val scope = rememberCoroutineScope()
    val last = pagerState.currentPage == onboardingPages.lastIndex
    Column(
        Modifier.fillMaxSize().background(Color.Black)
            .statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 16.dp)
    ) {
        Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("orbit", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black, letterSpacing = (-1.4).sp)
            Spacer(Modifier.weight(1f))
            if (!last) {
                Text(
                    "Skip", color = OnbMuted, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.clickable { onDone() }.padding(8.dp)
                )
            }
        }
        HorizontalPager(state = pagerState, modifier = Modifier.weight(1f).fillMaxWidth()) { page ->
            Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                OnboardingArt(page, Modifier.size(280.dp))
                Spacer(Modifier.height(36.dp))
                Text(
                    onboardingPages[page].title, color = Color.White, fontSize = 28.sp,
                    fontWeight = FontWeight.Bold, textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    onboardingPages[page].body, color = OnbMuted, fontSize = 16.sp, lineHeight = 23.sp,
                    textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 8.dp)
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(vertical = 20.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            repeat(onboardingPages.size) { i ->
                val selected = pagerState.currentPage == i
                val w by animateDpAsState(if (selected) 26.dp else 8.dp, label = "dot")
                Box(
                    Modifier.padding(horizontal = 4.dp).height(8.dp).width(w).clip(CircleShape)
                        .background(if (selected) OrbitAccent else Color(0xFF3A3B44))
                )
            }
        }
        Button(
            onClick = {
                if (last) onDone()
                else scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
            },
            modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = OrbitAccent, contentColor = OrbitOnAccent)
        ) {
            Text(if (last) "Get started" else "Next", fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** Slowly turning rings. Each page changes who is on them. */
@Composable
private fun OnboardingArt(page: Int, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "orbit")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(16000, easing = LinearEasing)),
        label = "angle"
    )
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val c = center
            val r = size.minDimension / 2f
            val innerR = r * .42f
            val outerR = r * .82f
            val accentRing = if (page == 2) OnbRing else OrbitAccent.copy(alpha = .55f)
            drawCircle(OnbRing, outerR, c, style = Stroke(2.dp.toPx()))
            drawCircle(accentRing, innerR, c, style = Stroke(2.dp.toPx()))
            if (page != 2) drawCircle(OrbitAccent, 14.dp.toPx(), c)

            fun dots(count: Int, radius: Float, offsetDeg: Float, dotRadius: Float, color: Color) {
                for (i in 0 until count) {
                    val a = Math.toRadians((offsetDeg + i * 360f / count).toDouble())
                    drawCircle(
                        color, dotRadius,
                        Offset(c.x + (radius * cos(a)).toFloat(), c.y + (radius * sin(a)).toFloat())
                    )
                }
            }
            when (page) {
                0 -> {
                    dots(1, outerR, angle, 10.dp.toPx(), Color.White)
                    dots(1, innerR, -angle * 1.6f, 8.dp.toPx(), OrbitAccent)
                }
                1 -> {
                    dots(3, innerR, -angle * 1.6f, 9.dp.toPx(), OrbitAccent)
                    dots(5, outerR, angle, 9.dp.toPx(), Color.White)
                }
                else -> {
                    dots(1, outerR, angle, 7.dp.toPx(), OnbMuted)
                }
            }
        }
        if (page == 2) {
            Icon(Icons.Outlined.Videocam, null, tint = OrbitAccent, modifier = Modifier.size(64.dp))
        }
    }
}
