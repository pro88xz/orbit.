package com.devbangs.orbit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * What Orbit keeps on the phone so a screen has something to show without a connection: photos, covers, stills and the
 * last answer to each question it asked the server. It lives in the app's own storage and is never backed up. The
 * system empties cache folders on a phone that is running low, which is the phone that needs these most.
 */
internal object Kept {
    private const val PICTURES_MAX = 60L * 1024 * 1024
    private const val ANSWERS_MAX = 12L * 1024 * 1024
    private val names = object : android.util.LruCache<String, String>(400) {
        override fun create(key: String): String = VideoThumbs.sha256(key)
    }

    private fun root(c: Context) = File(c.applicationContext.noBackupFilesDir, "kept")
    private fun pictures(c: Context) = File(root(c), "pictures").apply { mkdirs() }

    /** Each account has its own folder, so one person never sees what another left on the same phone. */
    private fun answers(c: Context, account: String?) = File(root(c), "answers/${account?.takeIf { it.isNotBlank() }?.let(names::get) ?: "nobody"}").apply { mkdirs() }

    // ── Pictures ──

    fun pictureFile(c: Context, key: String): File = File(pictures(c), names.get(key))

    fun picture(c: Context, key: String, maxWidth: Int = 0): Bitmap? {
        val file = pictureFile(c, key)
        if (file.length() <= 0L) return null
        val shown = decode(file, maxWidth)
        if (shown == null) file.delete() else file.setLastModified(System.currentTimeMillis())
        return shown
    }

    /** Reads it no larger than it will be shown. A full size photo in a small circle costs a cheap phone its memory. */
    private fun decode(file: File, maxWidth: Int): Bitmap? = runCatching {
        val options = BitmapFactory.Options()
        if (maxWidth > 0) {
            options.inJustDecodeBounds = true
            BitmapFactory.decodeFile(file.path, options)
            options.inJustDecodeBounds = false
            options.inSampleSize = sample(options.outWidth, maxWidth)
        }
        BitmapFactory.decodeFile(file.path, options)
    }.getOrNull()

    /** The largest halving that still leaves at least [wanted] pixels across. */
    fun sample(width: Int, wanted: Int): Int {
        var s = 1
        while (wanted > 0 && width / (s * 2) >= wanted) s *= 2
        return s
    }

    /** One this phone made itself, kept as if it had been fetched. */
    fun keepPicture(c: Context, address: String, bytes: ByteArray) {
        runCatching {
            val part = File.createTempFile("part", null, pictures(c)); part.writeBytes(bytes)
            if (!part.renameTo(pictureFile(c, address))) part.delete()
            trim(pictures(c), PICTURES_MAX)
        }
    }

    /** A picture from the network, kept first and then read, so it is here next time whatever the signal. */
    fun fetchPicture(c: Context, address: String, maxWidth: Int = 0): Bitmap? {
        picture(c, address, maxWidth)?.let { return it }
        if (Net.offline || !address.startsWith("http")) return null
        val part = File.createTempFile("part", null, pictures(c))
        return try {
            val conn = (URL(address).openConnection() as HttpURLConnection).apply { connectTimeout = 12_000; readTimeout = 20_000 }
            try {
                if (conn.responseCode !in 200..299) return null
                val started = System.nanoTime()
                val size = conn.inputStream.use { i -> part.outputStream().use { i.copyTo(it) } }
                Net.measured(size, (System.nanoTime() - started) / 1_000_000)
            } finally { conn.disconnect() }
            // Checked before it is kept: a sign-in page from a public Wi-Fi is not a photo.
            if (decode(part, maxWidth) == null) return null
            val file = pictureFile(c, address)
            if (!part.renameTo(file)) return decode(part, maxWidth)
            trim(pictures(c), PICTURES_MAX)
            decode(file, maxWidth)
        } catch (_: Exception) {
            null
        } finally {
            part.delete()
        }
    }

    fun keepPicture(c: Context, key: String, picture: Bitmap) {
        runCatching {
            val part = File.createTempFile("part", null, pictures(c))
            part.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 84, it) }
            if (!part.renameTo(pictureFile(c, key))) part.delete()
            trim(pictures(c), PICTURES_MAX)
        }
    }

    // ── Answers from the server ──

    fun answer(c: Context, account: String?, question: String): String? =
        runCatching { File(answers(c, account), names.get(question)).takeIf { it.length() > 0L }?.readText() }.getOrNull()

    fun keepAnswer(c: Context, account: String?, question: String, text: String) {
        runCatching {
            val dir = answers(c, account)
            // Written whole and then put in place, so a phone that dies half way never leaves half an answer.
            val part = File.createTempFile("part", null, dir)
            part.writeText(text)
            if (!part.renameTo(File(dir, names.get(question)))) part.delete()
            trim(dir, ANSWERS_MAX)
        }
    }

    /** Signing out or deleting the account takes everything about it off this phone. Photos and stills are public. */
    fun forget(c: Context) {
        runCatching { File(root(c), "answers").deleteRecursively() }
    }

    /** Oldest use first, down to four fifths, so it doesn't have to run again for the very next file. */
    fun trim(dir: File, max: Long) {
        val files = dir.listFiles()?.filter { it.isFile } ?: return
        var total = files.sumOf { it.length() }
        if (total <= max) return
        for (f in files.sortedBy { it.lastModified() }) {
            if (total <= max / 5 * 4) break
            total -= f.length()
            f.delete()
        }
    }
}
