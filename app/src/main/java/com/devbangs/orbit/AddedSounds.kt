package com.devbangs.orbit

import android.content.Context
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

/** Orbit's own copies of the sounds people add. A draft may need one weeks later, long after a music app let go of it. */
internal object AddedSounds {
    /** Room to move the song later by ear, even from its very start. */
    const val LEAD_MS = 500L
    private const val MOST_BYTES = 60L * 1024 * 1024
    private fun folder(c: Context) = File(c.filesDir, "sounds").apply { mkdirs() }
    fun file(c: Context, sound: AddedSound) = File(folder(c), sound.file)

    sealed interface Taken {
        data class Ready(val sound: AddedSound) : Taken
        data class Refused(val why: String) : Taken
    }

    /** [title] is what the song list called it. A file from anywhere else goes by its own name. */
    suspend fun take(c: Context, from: Uri, title: String? = null): Taken = withContext(Dispatchers.IO) {
        val ending = MimeTypeMap.getSingleton().getExtensionFromMimeType(c.contentResolver.getType(from)) ?: "audio"
        val target = File(folder(c), "${UUID.randomUUID()}.$ending")
        var kept = false
        try {
            val input = c.contentResolver.openInputStream(from) ?: return@withContext Taken.Refused("Couldn't open that sound. Pick another one.")
            input.use { source ->
                target.outputStream().use { out ->
                    val part = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        ensureActive()
                        val n = source.read(part)
                        if (n < 0) break
                        total += n
                        if (total > MOST_BYTES) return@withContext Taken.Refused("That sound is over 60 MB. Pick a shorter one.")
                        out.write(part, 0, n)
                    }
                }
            }
            val length = playableMs(target)
            if (length < 500) return@withContext Taken.Refused("Orbit can't play that file. Pick an MP3, M4A or WAV.")
            kept = true
            Taken.Ready(AddedSound(target.name, title?.take(80) ?: nameOf(c, from), length))
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            Taken.Refused("Couldn't copy that sound. Your phone may be out of space.")
        } catch (_: Exception) {
            Taken.Refused("Couldn't open that sound. Pick another one.")
        } finally {
            if (!kept) target.delete()
        }
    }

    /**
     * Only [part] of a sound, as plain samples, with [LEAD_MS] before it and a little more after it. Jumping into the middle of some music files
     * lands near the right place and not on it. In this copy every moment is exactly where it says.
     */
    suspend fun cut(c: Context, whole: AddedSound, part: SongPart): AddedSound? = withContext(Dispatchers.IO) {
        val target = File(folder(c), "${UUID.randomUUID()}.wav")
        val from = part.fromMs - LEAD_MS; val until = minOf(part.toMs + 2_000, whole.lengthMs)
        var frames = 0L; var rate = 0; var channels = 0; var heard = -1L; var kept = false
        try {
            val done = target.outputStream().buffered(256 * 1024).use { out ->
                out.write(ByteArray(44))
                var bytes = ByteArray(0)
                SoundIn.read({ it.setDataSource(file(c, whole).path) }) { b, _ ->
                    if (rate == 0) {
                        rate = b.rate; channels = minOf(b.channels, 2)
                        // Counted from the first sample on, because the times written in a file can be rounded.
                        heard = b.atUs.coerceAtLeast(0L) * rate / 1_000_000
                        // Before the start of the song there is only silence. Many MP3s begin with a little more of it, which some phones leave out.
                        frames = (heard - from * rate / 1000).coerceAtLeast(0L); out.write(ByteArray((frames * channels * 2).toInt()))
                    }
                    val first = from.coerceAtLeast(0L) * rate / 1000; val last = until * rate / 1000
                    val a = (first - heard).coerceIn(0L, b.frames.toLong()).toInt(); val z = (last - heard).coerceIn(a.toLong(), b.frames.toLong()).toInt()
                    if (bytes.size < (z - a) * channels * 2) bytes = ByteArray((z - a) * channels * 2)
                    var k = 0
                    for (i in a until z) for (ch in 0 until channels) {
                        val v = (b.samples[i * b.channels + ch].coerceIn(-1f, 1f) * 32767).toInt(); bytes[k++] = v.toByte(); bytes[k++] = (v shr 8).toByte()
                    }
                    out.write(bytes, 0, k); frames += z - a; heard += b.frames
                    heard < last
                }
            }
            // A full phone or a damaged file: half a part is worse than none.
            if (done == null || frames == 0L) return@withContext null
            java.io.RandomAccessFile(target, "rw").use { it.write(wavHead(rate, channels, frames * channels * 2)) }
            kept = true
            AddedSound(target.name, whole.name, frames * 1000 / rate, fromMs = LEAD_MS)
        } catch (_: IOException) {
            null
        } finally {
            if (!kept) target.delete()
        }
    }

    internal fun wavHead(rate: Int, channels: Int, bytes: Long): ByteArray = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        .put("RIFF".toByteArray()).putInt((36 + bytes).toInt()).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(channels.toShort()).putInt(rate)
        .putInt(rate * channels * 2).putShort((channels * 2).toShort()).putShort(16).put("data".toByteArray()).putInt(bytes.toInt()).array()

    /** How long it plays, or 0 when this phone can't play it. Asked now, so nobody finds out when they post. */
    private fun playableMs(file: File): Long {
        val x = MediaExtractor()
        return try {
            x.setDataSource(file.path)
            val format = (0 until x.trackCount).map { x.getTrackFormat(it) }.firstOrNull { it.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/") } ?: return 0L
            val asked = MediaFormat.createAudioFormat(format.getString(MediaFormat.KEY_MIME)!!, format.getInteger(MediaFormat.KEY_SAMPLE_RATE), format.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
            val plain = asked.getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_RAW
            if (!plain && MediaCodecList(MediaCodecList.REGULAR_CODECS).findDecoderForFormat(asked) == null) 0L
            else if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) / 1000 else 0L
        } catch (_: Exception) {
            0L
        } finally {
            x.release()
        }
    }

    private fun nameOf(c: Context, from: Uri): String = runCatching {
        c.contentResolver.query(from, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull()?.substringBeforeLast('.')?.replace('_', ' ')?.trim()?.take(80)?.ifBlank { null } ?: "Your sound"

    /** Removes sounds no draft uses. Runs when Orbit starts, before anyone can be adding one. */
    fun clearUnused(c: Context) {
        val used = Drafts.everySound(c)
        folder(c).listFiles()?.forEach { if (it.name !in used) it.delete() }
    }

    fun deleteAll(c: Context) { folder(c).deleteRecursively() }
}
