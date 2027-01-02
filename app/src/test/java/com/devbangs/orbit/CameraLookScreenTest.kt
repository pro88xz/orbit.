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
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertTrue
import androidx.compose.ui.test.onNodeWithText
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
        var started by mutableStateOf(false)
        rule.setContent {
            var selected by remember { mutableStateOf(CameraLook.Warm) }
            OrbitTheme(dark = true) {
                Box(Modifier.fillMaxSize().background(OrbitVoid)) {
                    Column(
                        Modifier.align(Alignment.CenterEnd).padding(end = 12.dp, bottom = 168.dp)
                            .clip(RoundedCornerShape(OrbitRadius.sheet)).background(OrbitVoid.copy(alpha = OrbitAlpha.control))
                            .border(1.dp, OrbitBone.copy(alpha = OrbitAlpha.fill), RoundedCornerShape(OrbitRadius.sheet))
                            .padding(horizontal = 3.dp, vertical = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        RailItem(Ph.TimerBold, "Timer", false) {}
                        RailItem(Ph.GridNineBold, "Grid", false) {}
                        RailItem(Ph.MagnifyingGlassPlusBold, "1x", false) {}
                        RailItem(Ph.CameraRotateBold, "Flip", false) {}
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
                        CameraShutterRow(
                            pick, selected, offers = true, isPhoto = false, recording = false, started = started, progress = 0f, busy = false,
                            onLook = { selected = it }, onShutter = {}, onUndo = {}, onDone = {}
                        ) { CameraButton(Ph.ImageBold, "Gallery", OrbitShutter.side) {} }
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
        }
        save("camera-effects-side-filter.png")
        rule.onNodeWithContentDescription("Black and white").performClick()
        rule.waitForIdle()
        assertEquals(CameraLook.Mono, pick.current)
        rule.onNodeWithText("Mono").assertExists()
        save("camera-effects-mono.png")
        started = true; rule.waitForIdle(); rule.onNodeWithContentDescription("Finish recording").assertExists(); save("camera-effects-filming.png")
    }

    /** On every width, with every look: a look and the button at the side never share a spot, and the ones beside the shutter can be pressed. */
    @Test
    fun noLookLiesUnderTheButtonsAtTheSides() {
        val pick = CameraLookPick(); var selected by mutableStateOf(CameraLook.None); var wide by mutableStateOf(393)
        RuntimeEnvironment.setQualifiers("+w900dp-h900dp-xhdpi")
        rule.setContent {
            OrbitTheme(dark = true) {
                Box(Modifier.width(wide.dp).height(160.dp).background(OrbitVoid).padding(horizontal = OrbitSpace.md), contentAlignment = Alignment.Center) {
                    CameraLookRow(pick, selected, onSelect = { selected = it }) { Box(Modifier.testTag("shutter")) { ShutterRing(isPhoto = false, recording = false, progress = 0f, look = selected) {} } }
                    Box(Modifier.align(Alignment.CenterStart).size(OrbitShutter.side).testTag("left")); Box(Modifier.align(Alignment.CenterEnd).size(OrbitShutter.side).testTag("right"))
                }
            }
        }
        for (w in listOf(320, 360, 393, 430, 673, 852)) for (look in CameraLook.pack) {
            wide = w; pick.select(look); selected = look; rule.waitForIdle()
            if (look == CameraLook.Mono && w <= 360) rule.onRoot().captureToImage().asAndroidBitmap().let { b -> File("build/screens").apply { mkdirs() }.resolve("camera-effects-w$w.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
            val left = rule.onNodeWithTag("left").fetchSemanticsNode().boundsInRoot; val right = rule.onNodeWithTag("right").fetchSemanticsNode().boundsInRoot; val ring = rule.onNodeWithTag("shutter").fetchSemanticsNode().boundsInRoot
            val place = CameraLook.pack.indexOf(look)
            for ((i, other) in CameraLook.pack.withIndex()) {
                val b = rule.onAllNodes(hasContentDescription(spoken[i]) and hasClickAction()).fetchSemanticsNodes().firstOrNull()?.boundsInRoot ?: continue
                if (b.width <= 0f) continue
                assertTrue("$w, ${look.id}: ${other.id} $b lies under a side button", b.left >= left.right - 1 && b.right <= right.left + 1)
                // The shutter's square has one empty dp at each side of what it draws.
                assertTrue("$w, ${look.id}: ${other.id} $b lies under the shutter $ring", b.right <= ring.left + 2 || b.left >= ring.right - 2)
                if (kotlin.math.abs(i - place) == 1) assertTrue("$w, ${look.id}: ${other.id} is ${b.width / 2} wide", b.width / 2 >= if (w >= 360) 44f else 36f)
            }
        }
    }

    @Test
    fun aSwipeMayStartOnTheShutter() {
        val pick = CameraLookPick(); var selected by mutableStateOf(CameraLook.None); var pressed = 0
        rule.setContent { OrbitTheme(dark = true) { Box(Modifier.width(393.dp).height(160.dp)) { CameraLookRow(pick, selected, onSelect = { selected = it }) { Box(Modifier.testTag("shutter")) { ShutterRing(isPhoto = false, recording = false, progress = 0f, look = selected) { pressed++ } } } } } }
        fun swipe(steps: Int) { rule.onNodeWithTag("shutter").performTouchInput { down(center); repeat(10) { moveBy(Offset(-steps * 8.4f * density, 0f), 30) }; advanceEventTime(200); up() }; rule.waitForIdle() }
        swipe(1); assertEquals("one to the left brings the next one", CameraLook.Warm, selected); assertEquals(selected, pick.current)
        swipe(-1); assertEquals("and back", CameraLook.None, selected); assertEquals("a swipe takes no picture", 0, pressed)
        rule.onNodeWithTag("shutter").performTouchInput { down(center); up() }; rule.waitForIdle(); assertEquals("a press does", 1, pressed)
    }

    private val spoken = listOf("No effect", "Warm colour", "Black and white", "Smooth skin", "Blur background", "Sunglasses")
}
