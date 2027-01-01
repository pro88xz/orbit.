package com.devbangs.orbit

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
    fun shutterCarouselSelectsASideLook() {
        RuntimeEnvironment.setQualifiers("+w393dp-h852dp-port-xhdpi")
        val pick = CameraLookPick()
        rule.setContent {
            var selected by remember { mutableStateOf(CameraLook.Warm) }
            pick.select(CameraLook.Warm)
            OrbitTheme(dark = true) {
                Box(Modifier.fillMaxSize().background(OrbitVoid)) {
                    Column(
                        Modifier.align(Alignment.CenterEnd).padding(end = 12.dp, bottom = 168.dp)
                            .clip(RoundedCornerShape(OrbitRadius.sheet)).background(OrbitVoid.copy(alpha = OrbitAlpha.control))
                            .border(1.dp, OrbitBone.copy(alpha = OrbitAlpha.fill), RoundedCornerShape(OrbitRadius.sheet))
                            .padding(horizontal = 3.dp, vertical = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Ph.TimerBold, "Timer", tint = OrbitBone, modifier = Modifier.size(22.dp).padding(vertical = 8.dp))
                        Icon(Ph.GridNineBold, "Grid", tint = OrbitBone, modifier = Modifier.size(22.dp).padding(vertical = 8.dp))
                        Icon(Ph.MagnifyingGlassPlusBold, "1x", tint = OrbitBone, modifier = Modifier.size(22.dp).padding(vertical = 8.dp))
                        Icon(Ph.CameraRotateBold, "Flip", tint = OrbitBone, modifier = Modifier.size(22.dp).padding(vertical = 8.dp))
                    }
                    Column(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Row(
                            Modifier.clip(CircleShape).background(OrbitVoid.copy(alpha = OrbitAlpha.control)).padding(horizontal = 6.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf("15s", "60s", "3m", "Photo").forEach { label ->
                                Text(label, color = OrbitBone, style = OrbitText.name, modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
                            }
                        }
                        Spacer(Modifier.height(OrbitSpace.xs))
                        Text("Warm", color = OrbitBone, style = OrbitText.label)
                        Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                            CameraLookRow(pick, selected, onSelect = { selected = it }) {
                                ShutterRing(isPhoto = false, recording = false, progress = 0f, look = selected) {}
                            }
                            Column(Modifier.align(Alignment.CenterStart).padding(start = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(
                                    Modifier.size(OrbitShutter.side).clip(CircleShape).background(OrbitVoid.copy(alpha = OrbitAlpha.control)),
                                    contentAlignment = Alignment.Center
                                ) { Icon(Ph.ImageBold, "Gallery", tint = OrbitBone, modifier = Modifier.size(OrbitShutter.sideIcon)) }
                                Spacer(Modifier.height(4.dp))
                                Text("Upload", color = OrbitBone, style = OrbitText.meta, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }
        }
        rule.onNodeWithContentDescription("No effect").assertExists()
        rule.onNodeWithContentDescription("Film").assertExists()
        fun save(name: String) {
            val picture = rule.onRoot().captureToImage().asAndroidBitmap()
            val dir = File("build/screens").apply { mkdirs() }
            File(dir, name).outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
            File("/opt/cursor/artifacts").mkdirs()
            File("/opt/cursor/artifacts/$name").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        save("camera-effects-side-filter.png")
        rule.onNodeWithContentDescription("Black and white").performClick()
        rule.waitForIdle()
        assertEquals(CameraLook.Mono, pick.current)
    }
}
