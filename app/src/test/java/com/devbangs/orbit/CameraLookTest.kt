package com.devbangs.orbit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CameraLookTest {
    @Test
    fun packStartsOnNoneAndHasSixLooks() {
        val pick = CameraLookPick()
        assertEquals(CameraLook.None, pick.current)
        assertEquals(listOf("none", "warm", "mono", "smooth", "blur", "shades"), CameraLook.pack.map { it.id })
        assertEquals(6, CameraLook.pack.size)
        assertEquals(CameraLook.None, CameraLook.pack.first())
    }

    @Test
    fun selectingAndSwipingStayInsideThePack() {
        val pick = CameraLookPick()
        pick.select(CameraLook.Warm)
        assertEquals(CameraLook.Warm, pick.current)
        pick.swipe(1)
        assertEquals(CameraLook.Mono, pick.current)
        pick.swipe(-2)
        assertEquals(CameraLook.None, pick.current)
        pick.swipe(-1)
        assertEquals(CameraLook.Shades, pick.current)
        pick.swipe(1)
        assertEquals(CameraLook.None, pick.current)
        pick.select(CameraLook.fromId("missing"))
        assertEquals(CameraLook.None, pick.current)
        pick.swipe(0)
        assertEquals(CameraLook.None, pick.current)
    }

    @Test
    fun onlySmoothAndShadesNeedAFaceAndBlurNeedsAPerson() {
        assertTrue(CameraLook.Smooth.needsFace)
        assertTrue(CameraLook.Shades.needsFace)
        assertFalse(CameraLook.Warm.needsFace)
        assertTrue(CameraLook.BlurBg.needsPerson)
        assertFalse(CameraLook.Mono.needsPerson)
        assertFalse(CameraLook.None.needsFace || CameraLook.None.needsPerson)
    }

    @Test
    fun sunglassesSitOnTheOuterEyeCorners() {
        val points = MutableList(478) { 0.5f to 0.5f }
        points[CameraLookMath.LEFT_EYE] = 0.40f to 0.42f
        points[CameraLookMath.RIGHT_EYE] = 0.60f to 0.46f
        val anchor = CameraLookMath.sunglasses(points)!!
        assertEquals(0.50f, anchor.midX, 0.0001f)
        assertEquals(0.44f, anchor.midY, 0.0001f)
        assertTrue(anchor.span > 0.20f)
        assertTrue(anchor.angleDeg > 5f)
        assertNull(CameraLookMath.sunglasses(List(10) { 0f to 0f }))
        points[CameraLookMath.RIGHT_EYE] = 0.405f to 0.42f
        assertNull(CameraLookMath.sunglasses(points))
    }

    @Test
    fun faceOvalCoversForeheadAndChin() {
        val points = MutableList(478) { 0.5f to 0.5f }
        points[CameraLookMath.LEFT_EYE] = 0.40f to 0.40f
        points[CameraLookMath.RIGHT_EYE] = 0.60f to 0.40f
        points[CameraLookMath.FOREHEAD] = 0.50f to 0.22f
        points[CameraLookMath.CHIN] = 0.50f to 0.70f
        val oval = CameraLookMath.faceOval(points)!!
        assertEquals(4, oval.size)
        assertTrue(oval[2] > 0.15f)
        assertTrue(oval[3] > 0.20f)
        assertNull(CameraLookMath.faceOval(emptyList()))
    }

    @Test
    fun trackingShrinksWhenFramesRunLate() {
        assertEquals(192, CameraLookMath.trackSide(12))
        assertEquals(160, CameraLookMath.trackSide(30))
        assertEquals(128, CameraLookMath.trackSide(40))
        assertEquals(2, CameraLookMath.segmentEvery(10))
        assertEquals(3, CameraLookMath.segmentEvery(32))
    }

    @Test
    fun skinAndRotationRoundTrip() {
        assertTrue(CameraLookMath.skin(194, 142, 120))
        assertFalse(CameraLookMath.skin(20, 80, 200))
        val (x, y) = CameraLookMath.rotate(0.2f, 0.3f, 90)
        val back = CameraLookMath.unrotate(x, y, 90)
        assertEquals(0.2f, back.first, 0.0001f)
        assertEquals(0.3f, back.second, 0.0001f)
        assertEquals(0.2f to 0.3f, CameraLookMath.rotate(0.2f, 0.3f, 0))
    }

    @Test
    fun cameraBindsTheLookOntoPreviewAndVideo() {
        fun source(name: String) = listOf("src", "app/src").map { File("$it/main/java/com/devbangs/orbit/$name") }.first { it.isFile }.readText()
        val quality = source("CameraQuality.kt")
        val camera = source("CreateFlow.kt").substringAfter("private fun CameraCapture")
        val row = source("CameraLookRow.kt")
        assertTrue(quality.contains("addEffect"))
        assertTrue(quality.contains("effect: CameraEffect?"))
        assertTrue(camera.contains("CameraLookSession"))
        assertTrue(camera.contains("CameraShutterRow"))
        assertTrue(camera.contains("looks.effect("))
        assertTrue(camera.contains("R.string.camera_flip"))
        assertFalse(camera.contains("Flip camera"))
        assertTrue(row.contains("OrbitBone"))
        assertTrue(row.contains("shutter()"))
        assertFalse(row.contains("OrbitSignal"))
        assertTrue(source("CameraLookProcessor.kt").contains("PREVIEW or CameraEffect.VIDEO_CAPTURE") || source("CameraLookProcessor.kt").contains("PREVIEW or VIDEO_CAPTURE"))
        CameraLook.pack.forEach { assertNotNull(it.id) }
    }
}
