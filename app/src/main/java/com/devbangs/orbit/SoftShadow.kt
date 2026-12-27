package com.devbangs.orbit

import android.graphics.Paint as FrameworkPaint
import android.os.Build
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Soft drop shadow that stays visible on a pure white canvas.
 * [android.graphics.Paint.setShadowLayer] is used on API 28+ hardware canvases; older
 * devices get a short stack of expanding rounded rects so the lift still reads.
 */
fun Modifier.softDropShadow(
    color: Color,
    borderRadius: Dp,
    blurRadius: Dp,
    offsetY: Dp,
    spread: Dp = 0.dp,
): Modifier = drawBehind {
    val radius = borderRadius.toPx()
    val blur = blurRadius.toPx().coerceAtLeast(0.1f)
    val dy = offsetY.toPx()
    val spreadPx = spread.toPx()
    val shadow = color.toArgb()
    drawIntoCanvas { canvas ->
        val paint = FrameworkPaint(FrameworkPaint.ANTI_ALIAS_FLAG).apply {
            this.color = android.graphics.Color.TRANSPARENT
        }
        val left = -spreadPx
        val top = -spreadPx
        val right = size.width + spreadPx
        val bottom = size.height + spreadPx
        if (Build.VERSION.SDK_INT >= 28) {
            paint.setShadowLayer(blur, 0f, dy, shadow)
            canvas.nativeCanvas.drawRoundRect(left, top, right, bottom, radius, radius, paint)
        } else {
            val steps = 7
            for (i in steps downTo 1) {
                val t = i / steps.toFloat()
                val inflate = blur * t
                paint.color = color.copy(alpha = color.alpha * (1f - t + 0.12f) * 0.55f).toArgb()
                canvas.nativeCanvas.drawRoundRect(
                    left - inflate,
                    top - inflate + dy,
                    right + inflate,
                    bottom + inflate + dy,
                    radius + inflate,
                    radius + inflate,
                    paint
                )
            }
        }
    }
}
