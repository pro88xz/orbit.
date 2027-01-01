package com.devbangs.orbit

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * The shutter. It is the Create button at twice the size, so pressing Create and then filming feels like one part
 * growing. It waits with a plain Bone ring, for a video as for a photo. Filming brings the satellite out: it travels
 * round and leaves the ring lit behind it, and once around is the whole length. A photo has no length, so none comes.
 */
@Composable
internal fun ShutterRing(isPhoto: Boolean, recording: Boolean, paused: Boolean = false, progress: Float, look: CameraLook = CameraLook.None, onClick: () -> Unit) {
    val session = recording || paused
    val disc by animateDpAsState(if (recording) OrbitShutter.stop else if (paused) OrbitShutter.disc * 0.8f else OrbitShutter.disc, tween(OrbitMotion.COMPONENT_MS, easing = OrbitMotion.easeOut), label = "shutterDisc")
    val corner by animateDpAsState(if (recording) OrbitShutter.stopCorner else OrbitShutter.disc / 2, tween(OrbitMotion.COMPONENT_MS, easing = OrbitMotion.easeOut), label = "shutterCorner")
    val grown by animateFloatAsState(if (session) 1.2f else 1f, tween(OrbitMotion.ROUTE_MS, easing = OrbitMotion.easeOut), label = "shutterRing")
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    // A real shutter gives under the finger. This one moves further than other buttons because there is only one of it.
    val give by animateFloatAsState(if (pressed) 0.92f else 1f, tween(OrbitMotion.MICRO_MS), label = "shutterPress")
    Box(
        Modifier.size(OrbitShutter.ring * 1.2f + OrbitShutter.halo.dp * 2).graphicsLayer { scaleX = give; scaleY = give }
            .clickable(interaction, OrbitIndication, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = if (isPhoto) "Take a photo" else if (recording) "Pause" else if (paused) "Carry on filming" else "Film" },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = OrbitShutter.stroke.toPx()
            val radius = (OrbitShutter.ring.toPx() * grown - stroke) / 2f
            // So the ring can be found in front of a white wall.
            drawCircle(OrbitVoid.copy(alpha = OrbitAlpha.off), radius + stroke)
            val at = OrbitNav.CREATE_SATELLITE_DEG
            val turn = 360f * progress.coerceIn(0f, 1f)
            if (isPhoto || !session) drawCircle(OrbitBone, radius, style = Stroke(stroke))
            else {
                drawCircle(OrbitBone.copy(alpha = OrbitAlpha.edge), radius, style = Stroke(stroke))
                if (turn > 0f) drawArc(
                    OrbitSignal, at, turn, false, Offset(center.x - radius, center.y - radius), Size(radius * 2, radius * 2), style = Stroke(stroke * 1.5f, cap = StrokeCap.Round)
                )
                val (x, y) = orbitCreateSatelliteOffset(radius, at + turn)
                val satellite = Offset(center.x + x, center.y + y)
                drawCircle(OrbitVoid, OrbitShutter.halo.dp.toPx(), satellite)
                drawCircle(OrbitSignal, OrbitShutter.satellite.dp.toPx(), satellite)
            }
        }
        Box(Modifier.size(disc).clip(RoundedCornerShape(corner)).background(OrbitBone), contentAlignment = Alignment.Center) {
            // None stays a plain Bone disc. Any other look sits in the shutter as its own icon.
            if (look != CameraLook.None && !recording) Icon(look.icon, null, tint = OrbitVoid, modifier = Modifier.size(OrbitShutter.sideIcon))
        }
    }
}
