package com.devbangs.orbit

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.graphics.asAndroidBitmap
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

@RunWith(RobolectricTestRunner::class)
class CameraLookScreenTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    @Test
    fun effectRowSelectsALookAndKeepsABoneRing() {
        RuntimeEnvironment.setQualifiers("+w393dp-h852dp-port-xhdpi")
        val pick = CameraLookPick()
        rule.setContent {
            var selected by remember { mutableStateOf(pick.current) }
            OrbitTheme(dark = true) {
                Box(Modifier.fillMaxSize().background(OrbitVoid), contentAlignment = Alignment.BottomCenter) {
                    CameraLookRow(pick, selected) { selected = it }
                }
            }
        }
        rule.onNodeWithContentDescription("No effect").assertExists()
        rule.onNodeWithContentDescription("Sunglasses").assertExists()
        fun save(name: String) {
            val picture = rule.onRoot().captureToImage().asAndroidBitmap()
            val dir = File("build/screens").apply { mkdirs() }
            File(dir, name).outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
            File("/opt/cursor/artifacts").mkdirs()
            File("/opt/cursor/artifacts/$name").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        save("camera-looks-none-phone-dark.png")
        rule.onNodeWithContentDescription("Warm colour").performClick()
        rule.waitForIdle()
        assertEquals(CameraLook.Warm, pick.current)
        save("camera-looks-warm-phone-dark.png")
    }
}
