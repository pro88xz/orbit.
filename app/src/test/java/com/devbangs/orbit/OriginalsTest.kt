package com.devbangs.orbit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class OriginalsTest {
    private val app: Context get() = ApplicationProvider.getApplicationContext()
    private val uri = Uri.parse("file:///x.mp4")
    private var on = true
    private var answer: Pair<String?, Boolean>? = "a".repeat(36) to false
    private val sent = ArrayList<List<String>>()
    private val server = object : Originals.Server {
        override suspend fun on(c: Context) = on
        override suspend fun check(c: Context, stills: List<String>, visibility: String): Pair<String?, Boolean>? { sent += stills; return answer }
    }

    @Before fun told() { app.getSharedPreferences("orbit", Context.MODE_PRIVATE).edit().putBoolean("knows_web_check", true).commit() }

    private fun state(vararg taken: Boolean) = OrbitState().apply { createOpen = true; photos = Sample.photos(app).let { p -> p.copy(photos = p.photos.take(taken.size).mapIndexed { i, x -> x.copy(taken = taken[i]) }) } }

    @Test
    fun onlyWhatOrbitsCameraDidNotTakeIsSent() = runBlocking {
        Originals(server).pass(app, state(true, false, true), uri, "public"); assertEquals(listOf(1), sent.map { it.size })
        Originals(server).pass(app, state(true, true), uri, "public")
        Originals(server).pass(app, OrbitState().apply { startEditing(uri, recorded = true) }, uri, "public")
        on = false; Originals(server).pass(app, state(false), uri, "public")
        assertEquals("nothing more", 1, sent.size)
        assertTrue(Originals.needed(OrbitState().apply { startEditing(uri) })); assertFalse(Originals.needed(OrbitState().apply { useWords(TextPost("hi"), java.io.File(app.cacheDir, "w.mp4")) }))
        val s = OrbitState().apply { startEditing(uri, recorded = true); startEditing(uri) }; assertFalse("the next one is not", s.ownRecording)
    }

    @Test
    fun stockIsRefusedUntilItsMakerSaysItIsTheirs() = runBlocking {
        val o = Originals(server); val s = state(false); answer = "b".repeat(36) to true
        repeat(2) { try { o.pass(app, s, uri, "public"); fail("went through") } catch (_: StockFound) { assertTrue(o.canClaim) } }
        assertEquals("asked once, however often they press Post", 1, sent.size)
        o.claim(); assertFalse(o.canClaim); o.pass(app, s, uri, "public"); assertTrue(o.mine); assertEquals("b".repeat(36), o.check)
        s.photos = s.photos!!.copy(photos = Sample.photos(app).photos.takeLast(1)); answer = "c".repeat(36) to false
        o.pass(app, s, uri, "public"); assertEquals("other photos are asked about anew", 2, sent.size); assertFalse("and nobody said those are theirs", o.mine)
    }

    @Test
    fun aSilentServerNeverStopsAPost() = runBlocking {
        answer = null; val o = Originals(server); o.pass(app, state(false), uri, "public"); assertNull(o.check); assertFalse(o.canClaim)
        val broken = OrbitState().apply { startEditing(Uri.parse("file:///gone.mp4")) }; Originals(server).pass(app, broken, uri, "public"); assertEquals("a video that can't be read is not sent", 1, sent.size)
    }

    @Test
    fun peopleAreToldBeforeAnythingIsSent() = runBlocking {
        app.getSharedPreferences("orbit", Context.MODE_PRIVATE).edit().clear().commit()
        suspend fun answerWith(o: Originals, yes: Boolean) { while (o.telling == null) yield(); assertTrue(sent.isEmpty()); o.telling!!.complete(yes) }
        val no = Originals(server); val first = async { runCatching { no.pass(app, state(false), uri, "public") } }; answerWith(no, false)
        assertEquals("Nothing was posted.", first.await().exceptionOrNull()?.message); assertTrue(sent.isEmpty()); assertNull(no.telling)
        val yes = Originals(server); val second = async { yes.pass(app, state(false), uri, "public") }; answerWith(yes, true); second.await()
        assertEquals(1, sent.size); Originals(server).pass(app, state(false), uri, "public"); assertEquals("and only once", 2, sent.size)
    }

    @Test
    fun picturesAreSmallAndPlainOnesAreLeftOut() {
        val noisy = Bitmap.createBitmap(3000, 4000, Bitmap.Config.ARGB_8888).apply { Canvas(this).drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 3000f, 4000f, Color.RED, Color.CYAN, Shader.TileMode.CLAMP) }) }
        val text = Originals.small(noisy); assertTrue(text.startsWith("/9j/") && text.length <= 400_000 && '\n' !in text)
        val back = Base64.decode(text, Base64.DEFAULT).let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }; assertEquals(480 to 640, back.width to back.height)
        assertFalse(Originals.empty(noisy)); assertTrue(Originals.empty(Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }))
    }

    @Test
    fun draftsRememberWhoTookThem() {
        val d = Draft("1", "a.mp4", "", "public", 1, "", photos = PhotoPost(listOf(Photo("a.jpg", 900, 1600, taken = true), Photo("b.jpg", 900, 1600))), recorded = true)
        val back = Drafts.decode(Drafts.encode(listOf(d))).single(); assertTrue(back.recorded); assertEquals(listOf(true, false), back.photos!!.photos.map { it.taken })
        val s = OrbitState().apply { openDraft(back, uri) }; assertTrue(s.ownRecording)
        assertFalse(Drafts.decode("""[{"id":"1","file":"a.mp4"}]""").single().recorded)
    }
}
