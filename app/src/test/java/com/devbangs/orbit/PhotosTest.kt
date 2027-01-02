package com.devbangs.orbit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.ExifInterface
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
class PhotosTest {
    private val app: Context get() = ApplicationProvider.getApplicationContext()
    private fun photo(w: Int, h: Int, id: String = "$w-$h") = Photo.fresh("$id.jpg", w, h).copy(id = id)
    private val three = PhotoPost(listOf(photo(1080, 1920, "a"), photo(1080, 1920, "b").copy(ms = 2000), photo(1080, 1920, "c")), moving = false)

    @Test
    fun uprightPhotosFillTheScreenAndWideOnesAreWhole() {
        val upright = photo(3000, 4000).place(1080f, 1920f)
        assertTrue("$upright", upright.left <= 0.5f && upright.top <= 0.5f && upright.right >= 1079.5f && upright.bottom >= 1919.5f)
        val wide = photo(4000, 3000).place(1080f, 1920f)
        assertEquals(0f, wide.left, 1f); assertEquals(1080f, wide.width(), 1f); assertEquals("in the middle", 960f, wide.centerY(), 1f)
    }

    @Test
    fun aPhotoNeverLeavesItsScreenEmptyWhereItNeedNot() {
        for (p in listOf(photo(3000, 4000), photo(4000, 3000), photo(1080, 1920))) for (zoom in listOf(0.01f, 0.5f, 1f, 2f, 99f)) for (c in listOf(-3f, 0f, 0.5f, 1f, 7f)) {
            val s = p.copy(zoom = zoom, cx = c, cy = 1 - c).settled(); val at = s.place(1080f, 1920f)
            assertTrue("$s $at", s.zoom in p.whole..Photo.MOST)
            if (at.width() >= 1080f) assertTrue("$s $at", at.left <= 0.6f && at.right >= 1079.4f) else assertEquals(540f, at.centerX(), 1f)
            if (at.height() >= 1920f) assertTrue("$s $at", at.top <= 0.6f && at.bottom >= 1919.4f) else assertEquals(960f, at.centerY(), 1f)
        }
    }

    @Test
    fun eachPhotoHasItsTime() {
        assertEquals(8000L, three.totalMs)
        assertEquals(listOf(0, 0, 1, 1, 2, 2, 2), listOf(0L, 2999L, 3000L, 4999L, 5000L, 7999L, 9000L).map(three::indexAt))
        assertEquals(listOf("b", "c", "a"), three.moved(0, 2).photos.map { it.id })
        assertEquals("past the end is the end", listOf("b", "c", "a"), three.moved(0, 9).photos.map { it.id })
    }

    @Test
    fun oneFadesIntoTheNextWithoutAJump() {
        assertEquals(0f, PhotoPainter.next(three, 0, 2700L), 0f)
        assertEquals(0.5f, PhotoPainter.next(three, 0, 2850L), 0.01f)
        assertEquals("the last one stays", 0f, PhotoPainter.next(three, 2, 7999L), 0f)
        val colours = mapOf("a" to Color.RED, "b" to Color.GREEN, "c" to Color.BLUE)
        val pictures = colours.mapValues { (_, c) -> Bitmap.createBitmap(108, 192, Bitmap.Config.ARGB_8888).apply { eraseColor(c) } }
        val screen = Bitmap.createBitmap(108, 192, Bitmap.Config.ARGB_8888)
        fun at(ms: Long, post: PhotoPost = three): Int { PhotoPainter.draw(Canvas(screen), 108f, 192f, post, ms) { pictures[it.id] }; return screen.getPixel(54, 96) }
        assertEquals(Color.RED, at(1000)); assertEquals(Color.GREEN, at(4000)); assertEquals(Color.BLUE, at(7000))
        at(2850).let { assertTrue("half of each: ${Integer.toHexString(it)}", Color.red(it) in 110..145 && Color.green(it) in 110..145) }
        // Every step of a moving post is small, over the joins too.
        val moving = three.copy(moving = true)
        var before = at(0, moving)
        for (ms in 33L..7990L step 33) { val now = at(ms, moving); assertTrue("a jump at $ms", abs(Color.red(now) - Color.red(before)) < 40 && abs(Color.green(now) - Color.green(before)) < 40 && abs(Color.blue(now) - Color.blue(before)) < 40); before = now }
        fun size(i: Int, ms: Long) = PhotoPainter.drift(i, (ms - moving.startOf(i) + if (i > 0) PhotoPainter.FADE_MS else 0L).toFloat() / (moving.photos[i].ms + if (i > 0) PhotoPainter.FADE_MS else 0L))
        assertEquals("the next one goes on from where it faded in", size(1, 2999), size(1, 3000), 0.001f)
    }

    @Test
    fun aPhotoIsCopiedTheRightWayUp() = runBlocking {
        val from = File(app.cacheDir, "turned.jpg")
        // Left half red, right half blue, and a note that says: turn me a quarter to the right.
        val b = Bitmap.createBitmap(1200, 900, Bitmap.Config.ARGB_8888); Canvas(b).apply { drawColor(Color.RED); drawRect(600f, 0f, 1200f, 900f, Paint().apply { color = Color.BLUE }) }
        from.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        ExifInterface(from.path).apply { setAttribute(ExifInterface.TAG_ORIENTATION, "6"); saveAttributes() }
        val p = PhotoFiles.take(app, Uri.fromFile(from))!!
        assertEquals(900 to 1200, p.width to p.height)
        val back = PhotoFiles.read(app, p, 1200)!!
        assertTrue("red on top", Color.red(back.getPixel(450, 200)) > 200); assertTrue("blue below", Color.blue(back.getPixel(450, 1000)) > 200)
    }

    @Test
    fun aPhotoIsKnownEvenWhenNobodySaysWhatItIs() {
        val photo = File(app.cacheDir, "unnamed"); Bitmap.createBitmap(600, 800, Bitmap.Config.ARGB_8888).let { b -> photo.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) } }
        assertNull("Android doesn't know", app.contentResolver.getType(Uri.fromFile(photo))); assertTrue(WatermarkCheck.isPhoto(app, Uri.fromFile(photo)))
        val video = File(app.cacheDir, "clip").apply { writeBytes(byteArrayOf(0, 0, 0, 24) + "ftypmp42".toByteArray() + ByteArray(400)) }
        assertTrue(!WatermarkCheck.isPhoto(app, Uri.fromFile(video))); assertTrue(!WatermarkCheck.isPhoto(app, Uri.parse("content://gone/1")))
    }

    @Test
    fun whatCannotBeUsedIsRefused() = runBlocking {
        val small = File(app.cacheDir, "small.jpg"); Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888).let { b -> small.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) } }
        assertNull("too small", PhotoFiles.take(app, Uri.fromFile(small)))
        val broken = File(app.cacheDir, "broken.jpg").apply { writeText("not a photo") }
        assertNull(PhotoFiles.take(app, Uri.fromFile(broken)))
        fun u(n: Int) = Uri.parse("content://x/$n")
        assertNull(Chosen.of(emptyList()))
        assertEquals(Chosen.Video(u(1)), Chosen.of(listOf(u(1) to false)))
        assertEquals(10, (Chosen.of((1..14).map { u(it) to true }) as Chosen.Photos).uris.size)
        assertTrue(Chosen.of(listOf(u(1) to true, u(2) to false)) is Chosen.No); assertTrue(Chosen.of(listOf(u(1) to false, u(2) to false)) is Chosen.No)
    }

    @Test
    fun aDraftKeepsItsPhotosAndOnlyThoseStay() {
        val draft = Draft("1", "a.mp4", "hi", "public", 1, "", photos = three.with(three.photos[1].copy(zoom = 2f, cx = 0.4f)))
        val back = Drafts.decode(Drafts.encode(listOf(draft))).single().photos!!
        assertEquals(draft.photos!!.photos.map { it.copy(id = "") }, back.photos.map { it.copy(id = "") }); assertEquals(false, back.moving)
        assertNull("a draft from before photos", Drafts.decode("""[{"id":"1","file":"a.mp4"}]""").single().photos)
        assertNull("a name that leaves the folder", PhotoPost.decode("""{"photos":[{"file":"../x","w":9,"h":9,"ms":3000,"zoom":1,"cx":0.5,"cy":0.5}]}"""))
        val folder = File(app.filesDir, "photos").apply { mkdirs() }; listOf("a.jpg", "gone.jpg").forEach { File(folder, it).writeText("x") }
        app.getSharedPreferences("orbit", Context.MODE_PRIVATE).edit().putString("drafts", Drafts.encode(listOf(draft))).commit()
        PhotoFiles.clearUnused(app); assertEquals(listOf("a.jpg"), folder.list()!!.toList())
    }

    @Test
    fun wordsAndLooksStayWhenPhotosChangeButOldTimesDoNot() {
        val state = OrbitState().apply { createOpen = true; arrange(three.photos) }
        assertTrue(state.arranging); assertNull(state.pickedVideo)
        val file = File(app.cacheDir, "one.mp4").apply { writeText("x") }
        state.usePhotos(state.photos!!, file, EditTool.Looks)
        assertTrue(state.editing); assertEquals(EditTool.Looks, state.firstTool); assertNotNull(state.pickedVideo)
        state.edit = VideoEdit(look = Look.Warm, coverMs = 5000, texts = listOf(TextItem("1", "always"), TextItem("2", "later", fromMs = 6000)))
        val same = state.photos!!.moved(0, 1); state.usePhotos(same, File(app.cacheDir, "two.mp4").apply { writeText("x") }, null)
        assertEquals("as long as before", 2, state.edit.texts.size); assertTrue("the old video is gone", !file.exists()); assertTrue(!state.editing)
        state.usePhotos(same.copy(photos = same.photos.take(1)), File(app.cacheDir, "three.mp4").apply { writeText("x") }, null)
        assertEquals(listOf("always"), state.edit.texts.map { it.text }); assertNull(state.edit.coverMs); assertEquals(Look.Warm, state.edit.look)
        state.backFromPost(); assertTrue("back from posting leads to the photos", state.arranging)
        state.dropPicked(); assertNull(state.photos); assertTrue(!state.arranging)
    }

    @Test
    fun aLongPostStillFitsInWhatOrbitTakes() {
        for (ms in listOf(1000L, 30_000L, 100_000L)) for (most in listOf(1080, 720)) assertTrue(MakeRules.photoPlan(ms, most).bitrate * (ms / 1000.0) / 8 < 45 * 1024 * 1024)
        assertEquals(8_000_000, MakeRules.photoPlan(9000, 1080).bitrate)
    }
}
