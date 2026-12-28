package com.devbangs.orbit

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import kotlin.math.roundToInt

/** Move and pinch the picture inside the frame; what is in the frame is what gets uploaded. */
@Composable
internal fun CropDialog(picture: Bitmap, aspect: Float, round: Boolean, outWidth: Int, onCancel: () -> Unit, onDone: (Bitmap) -> Unit) {
    var frame by remember(picture) { mutableStateOf(IntSize.Zero) }
    var zoom by remember(picture) { mutableFloatStateOf(1f) }
    var offset by remember(picture) { mutableStateOf(Offset.Zero) }

    // Screen pixels per picture pixel. At zoom 1 the picture just covers the frame.
    fun scale(z: Float) = maxOf(frame.width / picture.width.toFloat(), frame.height / picture.height.toFloat()) * z

    fun clamp(o: Offset, z: Float): Offset {
        val x = ((picture.width * scale(z) - frame.width) / 2f).coerceAtLeast(0f)
        val y = ((picture.height * scale(z) - frame.height) / 2f).coerceAtLeast(0f)
        return Offset(o.x.coerceIn(-x, x), o.y.coerceIn(-y, y))
    }

    /** The part of the picture inside the frame, in picture pixels. */
    fun window(): Rect {
        val s = scale(zoom)
        val w = frame.width / s
        val h = frame.height / s
        val left = ((picture.width - w) / 2f - offset.x / s).coerceIn(0f, (picture.width - w).coerceAtLeast(0f))
        val top = ((picture.height - h) / 2f - offset.y / s).coerceIn(0f, (picture.height - h).coerceAtLeast(0f))
        return Rect(left, top, left + w, top + h)
    }

    fun cut(): Bitmap {
        val r = window()
        val x = r.left.roundToInt().coerceIn(0, picture.width - 1)
        val y = r.top.roundToInt().coerceIn(0, picture.height - 1)
        val w = r.width.roundToInt().coerceIn(1, picture.width - x)
        val h = r.height.roundToInt().coerceIn(1, picture.height - y)
        val part = Bitmap.createBitmap(picture, x, y, w, h)
        val width = minOf(outWidth, w)
        return Bitmap.createScaledBitmap(part, width, (width / aspect).roundToInt().coerceAtLeast(1), true)
    }

    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        LightBarsInDialog()
        Column(Modifier.fillMaxSize().background(OrbitVoid).systemBarsPadding(), verticalArrangement = Arrangement.Center) {
            Text("Move and zoom", color = OrbitBone, fontSize = OrbitType.section, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 24.dp))
            Canvas(
                Modifier.fillMaxWidth().aspectRatio(aspect).clipToBounds().onSizeChanged { frame = it }
                    .pointerInput(picture) {
                        detectTransformGestures { _, pan, pinch, _ ->
                            if (frame.width == 0) return@detectTransformGestures
                            val next = (zoom * pinch).coerceIn(1f, 5f)
                            offset = clamp(offset * (next / zoom) + pan, next)
                            zoom = next
                        }
                    }
            ) {
                if (frame.width == 0) return@Canvas
                val s = scale(zoom)
                val r = window()
                drawImage(
                    picture.asImageBitmap(),
                    dstOffset = IntOffset((-r.left * s).roundToInt(), (-r.top * s).roundToInt()),
                    dstSize = IntSize((picture.width * s).roundToInt(), (picture.height * s).roundToInt())
                )
                // A profile photo is shown as a circle, so dim what falls outside it.
                if (round) {
                    val circle = Path().apply { addOval(Rect(0f, 0f, size.width, size.height)) }
                    clipPath(circle, ClipOp.Difference) { drawRect(OrbitVoid.copy(alpha = OrbitAlpha.control)) }
                }
            }
            Row(Modifier.fillMaxWidth().padding(20.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = onCancel) { Text("Cancel", color = OrbitBone) }
                TextButton(onClick = { if (frame.width > 0) onDone(cut()) }) { Text("Use photo", color = OrbitBone, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

/** A dialog is a window of its own, with its own clock and buttons. This one is Void, also over a light profile. */
@Composable
internal fun LightBarsInDialog() {
    val view = LocalView.current
    val window = (view.parent as? DialogWindowProvider)?.window ?: return
    SideEffect {
        WindowCompat.getInsetsController(window, view).apply { isAppearanceLightStatusBars = false; isAppearanceLightNavigationBars = false }
    }
}
