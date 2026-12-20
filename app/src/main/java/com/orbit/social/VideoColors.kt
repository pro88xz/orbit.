package com.orbit.social

import android.graphics.Bitmap
import android.graphics.Color as AColor
import androidx.compose.ui.graphics.Color

/** Turns a tiny frame (already on screen) into a rich, dark-enough backdrop colour. No extra decoder. */
object VideoColors {
    fun fromBitmap(small: Bitmap): Color? {
        var r = 0f; var g = 0f; var b = 0f; var total = 0f
        val hsv = FloatArray(3)
        for (x in 0 until small.width) for (y in 0 until small.height) {
            val p = small.getPixel(x, y)
            AColor.colorToHSV(p, hsv)
            if (hsv[2] < 0.12f) continue            // ignore black bars
            val w = 0.3f + hsv[1]                   // favour colourful pixels
            r += AColor.red(p) * w; g += AColor.green(p) * w; b += AColor.blue(p) * w
            total += w
        }
        if (total <= 0f) return null
        AColor.colorToHSV(
            AColor.rgb((r / total).toInt().coerceIn(0, 255), (g / total).toInt().coerceIn(0, 255), (b / total).toInt().coerceIn(0, 255)),
            hsv
        )
        hsv[1] = (hsv[1] * 1.25f).coerceIn(0.25f, 0.75f)   // richer
        hsv[2] = hsv[2].coerceIn(0.38f, 0.62f)             // keep white text readable
        return Color(AColor.HSVToColor(hsv))
    }
}
