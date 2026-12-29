package com.devbangs.orbit

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.text.Normalizer
import kotlin.math.max
import kotlin.math.sqrt

/** A sound file on this phone. A [recording] is anything that isn't marked as music: a voice memo, something someone made. */
internal data class Song(val id: Long, val title: String, val artist: String, val album: String, val albumId: Long, val lengthMs: Long, val addedAt: Long, val recording: Boolean) {
    val uri: Uri get() = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
    /** What a search looks through, without accents or capitals. */
    val finds: String = Songs.plain("$title $artist $album")
}

internal enum class SongShelf(val label: String) { All("Songs"), Newest("Newest"), Artists("Artists"), Recordings("Recordings") }

/** The songs on this phone. Asked for only when someone taps Add a sound, read on the phone, and sent nowhere. */
internal object Songs {
    /** Android 13 has a question for music alone. Before that there is only one for all files. */
    val permission: String = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    fun allowed(c: Context): Boolean = ContextCompat.checkSelfPermission(c, permission) == PackageManager.PERMISSION_GRANTED

    private val MARKS = Regex("\\p{Mn}+")
    fun plain(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFD).replace(MARKS, "").lowercase()

    /** Tags are often missing or full of leftovers. What is shown is always something a person can read. */
    fun titleOf(tag: String?, file: String?): String {
        val from = tag?.trim()?.ifEmpty { null } ?: file?.substringBeforeLast('.')
        return from?.replace('_', ' ')?.replace(Regex("\\s+"), " ")?.trim()?.take(120)?.ifEmpty { null } ?: "Untitled"
    }
    fun nameOf(tag: String?): String = tag?.trim()?.takeUnless { it.isEmpty() || it.equals("<unknown>", true) }?.take(120).orEmpty()

    suspend fun load(c: Context): List<Song> = withContext(Dispatchers.IO) {
        val m = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val columns = arrayOf(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.DISPLAY_NAME, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID, MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.DATE_ADDED, MediaStore.Audio.Media.IS_MUSIC
        )
        // Ringtones and the phone's own beeps are on every phone and nobody is looking for them here.
        val where = "${MediaStore.Audio.Media.IS_RINGTONE} = 0 AND ${MediaStore.Audio.Media.IS_NOTIFICATION} = 0 AND ${MediaStore.Audio.Media.IS_ALARM} = 0 AND ${MediaStore.Audio.Media.IS_PODCAST} = 0"
        val found = ArrayList<Song>()
        runCatching {
            c.contentResolver.query(m, columns, where, null, null)?.use { q ->
                while (q.moveToNext()) {
                    ensureActive()
                    val length = q.getLong(6)
                    if (length < 1_000) continue
                    found += Song(q.getLong(0), titleOf(q.getString(1), q.getString(2)), nameOf(q.getString(3)), nameOf(q.getString(4)), q.getLong(5), length, q.getLong(7), recording = q.getInt(8) == 0)
                }
            }
        }
        found
    }

    /** What one shelf shows for these words. Every word has to be somewhere in the title, the artist or the album. */
    fun pick(all: List<Song>, shelf: SongShelf, words: String): List<Song> {
        val asked = plain(words).split(' ').filter { it.isNotEmpty() }
        val here = all.filter { s -> (s.recording == (shelf == SongShelf.Recordings) || asked.isNotEmpty() && shelf == SongShelf.All) && asked.all { it in s.finds } }
        return when (shelf) {
            SongShelf.All -> here.sortedBy { plain(it.title) }
            SongShelf.Newest, SongShelf.Recordings -> here.sortedByDescending { it.addedAt }
            SongShelf.Artists -> here.sortedWith(compareBy({ it.artist.isEmpty() }, { plain(it.artist) }, { plain(it.title) }))
        }
    }

    // Covers

    private val covers = LruCache<Long, Bitmap>(80)
    private val without = HashSet<Long>()
    private val few = Semaphore(3)

    /** The cover of the album, or null when there is none. Asked once for each album. */
    suspend fun cover(c: Context, song: Song, px: Int): Bitmap? {
        covers.get(song.albumId)?.let { return it }
        if (song.albumId in without) return null
        return few.withPermit {
            withContext(Dispatchers.IO) {
                covers.get(song.albumId) ?: runCatching {
                    if (Build.VERSION.SDK_INT >= 29) c.contentResolver.loadThumbnail(song.uri, Size(px, px), null)
                    else c.contentResolver.openInputStream(ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), song.albumId))?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 2 }) }
                }.getOrNull()?.also { covers.put(song.albumId, it) }
            }
        }.also { if (it == null) without += song.albumId }
    }
}

/** How loud a sound is, twenty times a second. Enough to draw it, and to find where it is at its strongest. */
internal class SoundShape(val levels: FloatArray, val lengthMs: Long, val done: Boolean) {
    /** 0 to 1, for the loudest moment between two times. */
    fun peak(fromMs: Double, toMs: Double): Float {
        // A song that is still being read ends early, or hasn't begun.
        val a = (fromMs / STEP_MS).toInt().coerceAtLeast(0); val b = (toMs / STEP_MS).toInt().coerceAtMost(levels.lastIndex)
        var most = 0f
        for (i in a..b) most = max(most, levels[i])
        return most
    }

    companion object {
        const val STEP_MS = 50

        /** Where to start so that [needMs] of the song are its strongest, preferring the moment it lifts off. */
        fun strongest(levels: FloatArray, lengthMs: Long, needMs: Long): Long {
            val need = (needMs / STEP_MS).toInt(); val last = minOf(levels.size, (lengthMs / STEP_MS).toInt()) - need
            if (last <= 0 || need <= 0) return 0L
            val sum = DoubleArray(levels.size + 1); for (i in levels.indices) sum[i + 1] = sum[i] + levels[i]
            fun mean(a: Int, b: Int): Double { val x = a.coerceIn(0, levels.size); val y = b.coerceIn(x, levels.size); return if (y > x) (sum[y] - sum[x]) / (y - x) else 0.0 }
            val second = 1000 / STEP_MS
            var best = -1.0; var at = 0
            for (i in 0..last) {
                // Louder than the second before it: that is where the drums come in.
                val score = mean(i, i + need) + 0.5 * (mean(i, i + second) - mean(i - second, i)).coerceIn(-0.4, 0.4).let { if (i < second) 0.0 else it }
                if (score > best + 1e-6) { best = score; at = i }
            }
            return at.toLong() * STEP_MS
        }

        /**
         * Reads a whole sound and reports as it goes, so a long song is drawn while it is still being read. Ends with null
         * when the phone can't decode it, which only means there is no picture of it.
         */
        suspend fun read(file: File, onPart: (SoundShape) -> Unit): SoundShape? {
            var levels = FloatArray(0); var step = 0; var sum = 0.0; var count = 0; var frame = 0L; var loudest = 1e-4f; var told = 0; var length = 0L
            fun scaled(done: Boolean) = SoundShape(FloatArray(if (done) levels.size else step) { (levels[it] / loudest).coerceAtMost(1f) }, length, done)
            SoundIn.read({ it.setDataSource(file.path) }) { b, lengthMs ->
                if (levels.isEmpty()) { length = lengthMs; levels = FloatArray((lengthMs / STEP_MS).toInt() + 1) }
                for (i in 0 until b.frames) {
                    val v = b.mono(i); sum += v * v; count++; frame++
                    val now = (frame * 1000 / b.rate / STEP_MS).toInt()
                    if (now > step) {
                        val loud = sqrt(sum / count).toFloat()
                        if (step < levels.size) { levels[step] = loud; loudest = max(loudest, loud) }
                        step = minOf(now, levels.size); sum = 0.0; count = 0
                    }
                }
                if (step - told > 400) { told = step; onPart(scaled(false)) }
                true
            } ?: return null
            return if (levels.isEmpty()) null else scaled(true).also(onPart)
        }

        /**
         * The strongest stretch of a song, with its own start and end: usually the chorus, all of it. It is the piece that
         * stands out most from the rest for the longest, no shorter than [least] and no longer than [most].
         */
        fun best(levels: FloatArray, lengthMs: Long, least: Long = 12_000L, most: Long = 60_000L): SongPart {
            val all = minOf(levels.size, (lengthMs / STEP_MS).toInt())
            if (lengthMs <= least || all <= 0) return SongPart(0L, lengthMs.coerceAtMost(most), lengthMs)
            val sum = DoubleArray(all + 1); for (i in 0 until all) sum[i + 1] = sum[i] + levels[i]
            fun mean(a: Int, b: Int): Double { val x = a.coerceIn(0, all); val y = b.coerceIn(x, all); return if (y > x) (sum[y] - sum[x]) / (y - x) else 0.0 }
            val usual = sum[all] / all; val jump = 5; val shortest = (least / STEP_MS).toInt(); val longest = minOf((most / STEP_MS).toInt(), all)
            var score = 0.0; var a = 0; var b = 0
            for (i in 0..(all - shortest) step jump) for (n in shortest..minOf(longest, all - i) step jump) {
                val v = (mean(i, i + n) - usual) * sqrt(n.toDouble())
                if (v > score + 1e-6) { score = v; a = i; b = i + n }
            }
            // Nothing stands out: a song that is the same all the way through starts at its start.
            if (score < 0.02 * sqrt(shortest.toDouble())) return SongPart(0L, minOf(30_000L, lengthMs), lengthMs)
            // Exactly where it lifts off, and exactly where it falls away again.
            val second = 1000 / STEP_MS
            fun edge(near: Int, way: Int) = (near - second..near + second).filter { it in 0..all }.maxByOrNull { way * (mean(it, it + second) - mean(it - second, it)) } ?: near
            val from = if (a == 0) 0 else edge(a, 1); val to = if (b >= all) all else edge(b, -1)
            return SongPart(from.toLong() * STEP_MS, ((to - from).toLong() * STEP_MS).coerceIn(least, most), lengthMs)
        }
    }
}

/** A stretch of a song to record to: where it starts, how long it is, and how long the whole song is. */
internal data class SongPart(val fromMs: Long, val forMs: Long, val songMs: Long) {
    val toMs: Long get() = fromMs + forMs
    private val shortest: Long get() = minOf(SHORTEST_MS, songMs)
    /** The same length somewhere else in the song. */
    fun movedTo(ms: Long): SongPart = copy(fromMs = ms.coerceIn(0L, (songMs - forMs).coerceAtLeast(0L)))
    /** One end moves and the other stays where it is. */
    fun startingAt(ms: Long): SongPart { val s = ms.coerceIn((toMs - LONGEST_MS).coerceAtLeast(0L), (toMs - shortest).coerceAtLeast(0L)); return copy(fromMs = s, forMs = toMs - s) }
    fun endingAt(ms: Long): SongPart { val e = ms.coerceIn(minOf(fromMs + shortest, songMs), minOf(songMs, fromMs + LONGEST_MS)); return copy(forMs = e - fromMs) }
    /** Another length from the same start. It moves back only when the song would run out. */
    fun lasting(ms: Long): SongPart { val n = ms.coerceIn(shortest, minOf(songMs, LONGEST_MS)); return copy(forMs = n, fromMs = minOf(fromMs, songMs - n)) }

    companion object { const val SHORTEST_MS = 3_000L; /** As long as the camera records. */ const val LONGEST_MS = 180_000L }
}
