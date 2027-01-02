package com.devbangs.orbit

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What a phone shows has to be what Google Play shows. Android draws the launcher icon here itself, and it is laid over the Play icon. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "xxxhdpi")
class LauncherIconTest {
    private val app: android.content.Context get() = ApplicationProvider.getApplicationContext()
    private val root = listOf(File("."), File("..")).first { File(it, "brand/play-store-icon-512.png").isFile }

    /** The middle 72 of 108 is what a launcher shows. Its own mask only takes away corners. */
    private fun launcher(size: Int): Bitmap {
        val icon = app.getDrawable(R.mipmap.ic_launcher) as AdaptiveIconDrawable; val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888); val c = Canvas(b); val side = size / 4
        for (layer in listOf(icon.background, icon.foreground)) { layer.setBounds(-side, -side, size + side, size + side); layer.draw(c) }
        return b
    }

    @Test
    fun theLauncherShowsThePlayIcon() {
        val play = BitmapFactory.decodeFile(File(root, "brand/play-store-icon-512.png").path); val mine = launcher(512)
        File(if (File("src/main").isDirectory) "build/screens" else "app/build/screens").apply { mkdirs() }.let { File(it, "launcher.png").outputStream().use { o -> mine.compress(Bitmap.CompressFormat.PNG, 100, o) } }
        var wrong = 0
        for (y in 0 until 512) for (x in 0 until 512) { val a = play.getPixel(x, y); val b = mine.getPixel(x, y); if (max(abs(Color.red(a) - Color.red(b)), max(abs(Color.green(a) - Color.green(b)), abs(Color.blue(a) - Color.blue(b)))) > 40) wrong++ }
        assertTrue("$wrong of ${512 * 512} spots differ", wrong < 512 * 512 * 0.004)
    }
}
