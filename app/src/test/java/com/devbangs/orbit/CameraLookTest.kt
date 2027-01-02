package com.devbangs.orbit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.geometry.Offset
import java.nio.ByteBuffer
import kotlin.math.cos
import kotlin.math.sin
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.junit.Test
import java.io.File

@RunWith(RobolectricTestRunner::class)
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

    /** What Android writes for a lens that is built in turned by [sensor], as CameraX itself works it out. */
    private fun matrix(sensor: Int, front: Boolean) = FloatArray(16).also { m ->
        android.opengl.Matrix.setIdentityM(m, 0); android.opengl.Matrix.translateM(m, 0, 0f, 1f, 0f); android.opengl.Matrix.scaleM(m, 0, 1f, -1f, 1f)
        android.opengl.Matrix.translateM(m, 0, 0.5f, 0.5f, 0f); android.opengl.Matrix.rotateM(m, 0, sensor.toFloat(), 0f, 0f, 1f); android.opengl.Matrix.translateM(m, 0, -0.5f, -0.5f, 0f)
        if (front) { android.opengl.Matrix.translateM(m, 0, 1f, 0f, 0f); android.opengl.Matrix.scaleM(m, 0, -1f, 1f, 1f) }
    }

    @Test
    fun aPhoneHeldUprightNeedsNoMoreTurning() {
        for (front in listOf(false, true)) for (sensor in listOf(0, 90, 180, 270)) for (held in listOf(0, 90, 180, 270)) {
            // How CameraX asks for it: the two lenses see the phone turn in opposite directions.
            val asked = if (front) (sensor + held) % 360 else (sensor - held + 360) % 360
            assertEquals("$front $sensor held $held", Standing(sensor % 180 != 0, (360 - held) % 360), CameraLookMath.standing(matrix(sensor, front), asked))
        }
        val plain = FloatArray(16).also { m -> android.opengl.Matrix.setIdentityM(m, 0); android.opengl.Matrix.translateM(m, 0, 0f, 1f, 0f); android.opengl.Matrix.scaleM(m, 0, 1f, -1f, 1f) }
        assertEquals("a picture nobody turned yet", Standing(false, 90), CameraLookMath.standing(plain, 90))
    }

    /** A spot painted in a picture, the picture turned by Android, the spot found in it, and put back: the same place. */
    @Test
    fun whatIsFoundGoesBackWhereItWas() {
        for (turn in listOf(0, 90, 180, 270)) {
            val w = 12; val h = 20; val x = 3; val y = 14
            val turned = Bitmap.createBitmap(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK); setPixel(x, y, Color.WHITE) }, 0, 0, w, h, android.graphics.Matrix().apply { postRotate(turn.toFloat()) }, false)
            var spot: Offset? = null; val numbers = FloatArray(turned.width * turned.height)
            for (j in 0 until turned.height) for (i in 0 until turned.width) if (Color.red(turned.getPixel(i, j)) > 128) { spot = Offset((i + 0.5f) / turned.width, (j + 0.5f) / turned.height); numbers[j * turned.width + i] = 1f }
            val back = CameraLookMath.turnBack(spot!!.x, spot.y, turn); assertEquals("$turn", (x + 0.5f) / w, back.x, 0.001f); assertEquals("$turn", (y + 0.5f) / h, back.y, 0.001f)
            val out = ByteBuffer.allocate(w * h); assertEquals(w to h, CameraLookMath.mask(numbers, turned.width, turned.height, turn, out))
            assertEquals("$turn: one spot, counted from the lowest row", listOf((h - 1 - y) * w + x), (0 until w * h).filter { out.get(it).toInt() != 0 })
        }
    }

    private fun face(tilt: Double, w: Int, h: Int): FaceSpot {
        fun at(across: Double, down: Double) = Offset(((w / 2 + across * cos(tilt) - down * sin(tilt)) / w).toFloat(), ((h / 2 + across * sin(tilt) + down * cos(tilt)) / h).toFloat())
        return FaceSpot(at(-100.0, 0.0), at(100.0, 0.0), at(0.0, -150.0), at(0.0, 210.0))
    }

    /** The shape is the same in a tall picture, a wide one and on a tilted head. */
    @Test
    fun glassesKeepTheirShape() {
        for ((w, h) in listOf(1080 to 1920, 1920 to 1080)) for (tilt in listOf(0.0, 0.5, -1.2)) {
            val shape = CameraLookMath.shape(face(tilt, w, h), w, h); assertEquals(200f, shape.span, 0.5f); assertTrue(shape.along > shape.across * 0.9f)
            val (a, b, c, d) = CameraLookMath.glasses(shape)
            assertEquals("as wide as a face", 370f, (b - a).getDistance(), 1f); assertEquals("and not stretched", 370f * 220 / 512, (c - a).getDistance(), 1f)
            val middle = (a + b + c + d) / 4f; assertEquals(w / 2f, middle.x, 0.5f); assertEquals(h / 2f, middle.y, 0.5f)
            val down = (c - a) / (c - a).getDistance(); assertEquals("they hang the way the chin is", cos(tilt).toFloat(), down.y, 0.01f); assertEquals(-sin(tilt).toFloat(), down.x, 0.01f)
        }
        assertNull(CameraLookMath.spot(List(10) { Offset.Zero }, 0)); assertNull("too small to be one", CameraLookMath.spot(List(478) { Offset(0.5f, 0.5f) }, 0))
    }

    @Test
    fun aSlowPhoneSearchesASmallerPicture() { assertEquals(listOf(256, 208, 160), listOf(12L, 40L, 90L).map(CameraLookMath::trackSide)) }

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
        // The looks are Bone. The one Signal thing on the row is the button that finishes the recording.
        assertFalse(row.substringAfter("internal fun CameraLookRow(").contains("OrbitSignal"))
        assertEquals(1, Regex("SessionSideButton\\(OrbitSignal").findAll(row).count())
        assertEquals(1, Regex("OrbitSignal").findAll(row.lines().filter { !it.startsWith("import") }.joinToString("\n")).count())
        assertTrue(source("CameraLookProcessor.kt").contains("PREVIEW or CameraEffect.VIDEO_CAPTURE") || source("CameraLookProcessor.kt").contains("PREVIEW or VIDEO_CAPTURE"))
        CameraLook.pack.forEach { assertNotNull(it.id) }
    }

    /** Without these the looks and the check for other apps' marks work in every test and do nothing in the version people get. */
    @Test
    fun theReleaseKeepsWhatTheModelsNeed() {
        val rules = listOf("proguard-rules.pro", "app/proguard-rules.pro").map(::File).first { it.isFile }.readText()
        for (name in listOf("com.google.mediapipe", "com.google.common.flogger")) assertTrue(name, rules.contains("-keep class $name.** { *; }"))
        assertTrue("and the reader of other apps' marks", rules.contains("-keepclassmembers class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }"))
    }
}
