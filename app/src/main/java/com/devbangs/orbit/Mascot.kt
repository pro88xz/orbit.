package com.devbangs.orbit

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

/** Width of the M2 mascot and its ledge, as drawn on empty screens. */
internal val MascotWidth = 180.dp
private val MascotHeight = 148.dp
private val MascotRise = 12.dp

/**
 * Empty Friends: a signed-in person with nobody who follows them back, so the feed has no videos.
 * [FriendsScreen] shows this once [OrbitState.friendsReady] and [OrbitState.friends] is empty.
 */
@Composable
internal fun FriendsMascotEmpty(onFindCreators: () -> Unit, modifier: Modifier = Modifier) {
    MascotEmptyState(
        title = stringResource(R.string.friends_empty_title),
        body = stringResource(R.string.friends_empty_body),
        action = stringResource(R.string.friends_empty_action),
        onAction = onFindCreators,
        modifier = modifier
    )
}

/** Centred mascot, headline, muted line, and one Signal button. */
@Composable
internal fun MascotEmptyState(
    title: String,
    body: String,
    action: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier.fillMaxSize().padding(horizontal = OrbitSpace.gutter),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        M2Mascot()
        Text(
            title, color = OrbitBone, style = OrbitText.title, textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = OrbitSpace.xl).column(OrbitFrame.buttonMax)
        )
        Text(
            body, color = OrbitBone.copy(alpha = OrbitAlpha.muted), style = OrbitText.body, textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = OrbitSpace.xs).column(OrbitFrame.buttonMax)
        )
        Spacer(Modifier.height(OrbitSpace.xl))
        OrbitButton(action, Modifier.column(OrbitFrame.buttonMax), ButtonRole.Signal, ButtonSize.Large, onClick = onAction)
    }
}

/**
 * M2: a round Void blob peeking over a Signal ledge, Bone eyes looking up, Clay beak, two small hands.
 * On first show the blob rises a few dp from behind the ledge, unless the phone asked for less movement.
 */
@Composable
internal fun M2Mascot(modifier: Modifier = Modifier) {
    val reduced = rememberReducedMotion()
    val hidden = remember { Animatable(if (reduced) 0f else 1f) }
    LaunchedEffect(reduced) {
        if (reduced) hidden.snapTo(0f)
        else hidden.animateTo(0f, tween(OrbitMotion.MEDIA_MS, easing = OrbitMotion.easeOut))
    }
    val label = stringResource(R.string.mascot_m2)
    Box(
        modifier.then(Modifier.width(MascotWidth).height(MascotHeight).semantics { contentDescription = label }),
        contentAlignment = Alignment.BottomCenter
    ) {
        Canvas(
            Modifier.fillMaxSize().graphicsLayer { translationY = hidden.value * MascotRise.toPx() }
        ) {
            val w = size.width
            val h = size.height
            val ledgeTop = h * 0.64f
            val bodyR = w * 0.40f
            val bodyC = Offset(w * 0.50f, ledgeTop - bodyR * 0.28f)
            clipRect(bottom = ledgeTop + 1.dp.toPx()) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(OrbitBone.copy(alpha = OrbitAlpha.fill), OrbitVoid),
                        center = Offset(bodyC.x - bodyR * 0.30f, bodyC.y - bodyR * 0.42f),
                        radius = bodyR * 1.40f
                    ),
                    radius = bodyR,
                    center = bodyC
                )
                drawCircle(
                    color = OrbitBone.copy(alpha = OrbitAlpha.edge),
                    radius = bodyR - 0.6.dp.toPx(),
                    center = bodyC,
                    style = Stroke(width = 1.6.dp.toPx())
                )
                val eyeR = bodyR * 0.32f
                val eyeY = bodyC.y - bodyR * 0.20f
                val leftEye = Offset(bodyC.x - bodyR * 0.36f, eyeY)
                val rightEye = Offset(bodyC.x + bodyR * 0.36f, eyeY)
                drawCircle(OrbitBone, eyeR, leftEye)
                drawCircle(OrbitBone, eyeR, rightEye)
                val pupilR = eyeR * 0.38f
                drawCircle(OrbitVoid, pupilR, Offset(leftEye.x - eyeR * 0.20f, leftEye.y - eyeR * 0.46f))
                drawCircle(OrbitVoid, pupilR, Offset(rightEye.x + eyeR * 0.20f, rightEye.y - eyeR * 0.46f))
                drawOval(
                    color = OrbitClay,
                    topLeft = Offset(bodyC.x - bodyR * 0.12f, bodyC.y + bodyR * 0.18f),
                    size = Size(bodyR * 0.24f, bodyR * 0.15f)
                )
            }
        }
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val ledgeTop = h * 0.64f
            val ledgeH = h * 0.30f
            val inset = w * 0.02f
            val round = OrbitRadius.sheet.toPx()
            drawRoundRect(
                color = OrbitSignal,
                topLeft = Offset(inset, ledgeTop),
                size = Size(w - inset * 2, ledgeH),
                cornerRadius = CornerRadius(round, round)
            )
        }
        Canvas(
            Modifier.fillMaxSize().graphicsLayer { translationY = hidden.value * MascotRise.toPx() }
        ) {
            val w = size.width
            val h = size.height
            val ledgeTop = h * 0.64f
            val handW = w * 0.16f
            val handH = h * 0.13f
            val handY = ledgeTop - handH * 0.38f
            drawOval(OrbitVoid, Offset(w * 0.18f, handY), Size(handW, handH))
            drawOval(OrbitVoid, Offset(w * 0.66f, handY), Size(handW, handH))
            drawOval(
                color = OrbitBone.copy(alpha = OrbitAlpha.line),
                topLeft = Offset(w * 0.18f, handY),
                size = Size(handW, handH),
                style = Stroke(width = 1.2.dp.toPx())
            )
            drawOval(
                color = OrbitBone.copy(alpha = OrbitAlpha.line),
                topLeft = Offset(w * 0.66f, handY),
                size = Size(handW, handH),
                style = Stroke(width = 1.2.dp.toPx())
            )
            drawOval(
                color = OrbitBone.copy(alpha = OrbitAlpha.wash),
                topLeft = Offset(w * 0.21f, handY + handH * 0.16f),
                size = Size(handW * 0.50f, handH * 0.26f)
            )
            drawOval(
                color = OrbitBone.copy(alpha = OrbitAlpha.wash),
                topLeft = Offset(w * 0.69f, handY + handH * 0.16f),
                size = Size(handW * 0.50f, handH * 0.26f)
            )
        }
    }
}

@Preview(name = "Friends empty", showBackground = true, backgroundColor = 0xFF0B0B0C, widthDp = 393, heightDp = 852)
@Composable
private fun FriendsMascotEmptyPreview() {
    Themed(true) {
        Box(Modifier.fillMaxSize().background(OrbitVoid)) {
            FriendsMascotEmpty(onFindCreators = {})
        }
    }
}
