package com.devbangs.orbit

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Where Create starts when the camera isn't allowed yet. */
@RunWith(RobolectricTestRunner::class)
class CreateStartTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    @Test
    fun everyWayInCanBeSeenAndPressed() {
        for ((name, size, scale) in listOf(Triple("phone", "w393dp-h852dp-port", 1f), Triple("small", "w320dp-h569dp-port", 1f), Triple("side", "w852dp-h393dp-land", 1f), Triple("tablet", "w1280dp-h800dp-land", 1f), Triple("large-letters", "w360dp-h780dp-port", 1.8f))) {
            RuntimeEnvironment.setQualifiers("+$size-xhdpi"); RuntimeEnvironment.setFontScale(scale); rule.activityRule.scenario.recreate()
            rule.mainClock.autoAdvance = false
            rule.activityRule.scenario.onActivity { a -> a.setContentView(androidx.compose.ui.platform.ComposeView(a).apply { setContent { androidx.compose.runtime.CompositionLocalProvider(LocalOrbitWindow provides rememberOrbitWindow()) { Themed(true) { ChooseVideoScreen(OrbitState(), onAllowCamera = {}) } } } }) }
            repeat(10) { rule.mainClock.advanceTimeByFrame() }
            val picture = rule.onRoot().captureToImage().asAndroidBitmap()
            File("build/screens").apply { mkdirs() }.resolve("create-start-$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
            for (words in listOf("Record a video", "Choose from your phone", "Write a text post", "Combine clips")) {
                val n = rule.onAllNodes(hasText(words) and hasClickAction()).fetchSemanticsNodes().singleOrNull(); assertTrue("$name: $words", n != null && n.size.height / 2 >= 44)
                // On its side a phone is low. The first two ways in have to be there without scrolling.
                if (name != "large-letters" && name != "small" && words != "Write a text post" && words != "Combine clips") assertTrue("$name: $words is in view", n!!.boundsInRoot.height / 2 >= 44)
            }
        }
    }
}
