package com.devbangs.orbit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * What gives away a file that somebody else made: the name it was downloaded under, what its maker wrote inside it, and
 * marks on the picture. Other apps and stock libraries are never named to people, only here.
 */
internal object OriginSigns {
    enum class Kind { App, Stock }

    /** Marks other apps put on what is saved from them or made with them. */
    private val apps = listOf("tiktok", "douyin", "kwai", "likee", "triller", "snackvideo", "lemon8", "capcut", "inshot", "kinemaster", "filmora", "vivavideo", "vivacut", "powerdirector", "snaptik", "ssstik")
    /** These carry the maker's name beside the mark. */
    private val withName = setOf("tiktok", "douyin", "kwai", "likee", "triller", "snackvideo")
    private val stock = listOf(
        "shutterstock", "gettyimages", "istockphoto", "istock", "adobestock", "depositphotos", "dreamstime", "alamy", "123rf", "bigstock", "bigstockphoto", "pond5", "storyblocks", "videoblocks", "videohive",
        "envato", "freepik", "vecteezy", "stocksy", "eyeem", "canstockphoto", "pexels", "pixabay", "unsplash", "mixkit", "videvo", "motionarray", "artgrid", "artlist", "rawpixel", "agefotostock", "colourbox"
    )
    /** What stands beside a library's mark without making it a sentence. */
    private val beside = listOf("www", "com", "by", "images", "image", "stock", "photo", "photos", "video", "footage", "preview", "editorial", "creative", "id", "credit")

    /** Names files get when they are downloaded. A camera never writes these. */
    private val names = listOf(
        Regex("^pexels[-_]", RegexOption.IGNORE_CASE), Regex("[-_]unsplash(\\s?\\(\\d+\\))?\\.", RegexOption.IGNORE_CASE), Regex("pixabay", RegexOption.IGNORE_CASE), Regex("^mixkit[-_]", RegexOption.IGNORE_CASE),
        Regex("shutter-?stock", RegexOption.IGNORE_CASE), Regex("getty-?images", RegexOption.IGNORE_CASE), Regex("^istock", RegexOption.IGNORE_CASE), Regex("adobe-?_?stock", RegexOption.IGNORE_CASE), Regex("deposit-?photos", RegexOption.IGNORE_CASE),
        Regex("dreamstime", RegexOption.IGNORE_CASE), Regex("^alamy", RegexOption.IGNORE_CASE), Regex("^123rf", RegexOption.IGNORE_CASE), Regex("^videoblocks|^storyblocks", RegexOption.IGNORE_CASE), Regex("^vecteezy", RegexOption.IGNORE_CASE), Regex("freepik", RegexOption.IGNORE_CASE), Regex("^videohive|^envato", RegexOption.IGNORE_CASE)
    )
    private val appNames = Regex("tiktok|snaptik|ssstik|savetik|musicallydown|douyin", RegexOption.IGNORE_CASE)

    fun inName(name: String): Kind? = when { names.any { it.containsMatchIn(name) } -> Kind.Stock; appNames.containsMatchIn(name) -> Kind.App; else -> null }

    /** Written inside the file, in its credits, copyright or description. Long enough never to turn up by chance. */
    private val written = listOf(
        "shutterstock", "gettyimages", "getty images", "istockphoto", "stock.adobe.com", "adobe stock", "adobestock", "depositphotos", "dreamstime", "alamy.com", "alamy stock", "123rf.com", "pond5.com", "storyblocks", "videoblocks",
        "videohive", "envato", "freepik", "vecteezy", "stocksy", "canstockphoto", "pexels.com", "pixabay", "unsplash", "mixkit", "videvo", "motion array", "motionarray", "artgrid", "rawpixel", "agefotostock"
    )
    private val appWritten = Regex("vid:v[0-9a-f]{4}|tiktok\\.com|snaptik|ssstik")

    fun inFile(bytes: ByteArray): Kind? {
        // Text inside pictures and videos is stored one letter to a byte, or two with a zero between them.
        val text = String(bytes, Charsets.ISO_8859_1).lowercase(); val wide = if ('\u0000' in text) text.replace("\u0000", "") else text
        return when { written.any { it in text || it in wide } -> Kind.Stock; appWritten.containsMatchIn(text) -> Kind.App; else -> null }
    }

    /**
     * Whether a line on the picture is a mark, and not somebody talking about an app. "TikTok @ama" and "shutterstock
     * 12345" are marks. "Follow me on TikTok" and a shop called Pexels Bakery are not.
     */
    fun inLine(line: String): Kind? {
        val low = line.lowercase(); val flat = low.filter { it.isLetterOrDigit() }
        if (flat.length > 60) return null
        for ((kind, keys) in listOf(Kind.Stock to stock.sortedByDescending { it.length }, Kind.App to apps)) for (key in keys) {
            val at = find(flat, key); if (at < 0) continue
            val before = flat.substring(0, at); val after = flat.substring(at + key.length)
            if (key in withName && before.isEmpty() && '@' in low) return kind
            // The same mark again and again across a picture goes first: "stock" alone would break it up.
            var rest = (before + after).replace(key, "").filter { !it.isDigit() }
            beside.sortedByDescending { it.length }.forEach { rest = rest.replace(it, "") }
            if (rest.length <= 2) return kind
        }
        return null
    }

    /** Reading a faint mark often gets one letter wrong. Short names are too easy to find by mistake. */
    private fun find(flat: String, key: String): Int {
        flat.indexOf(key).let { if (it >= 0) return it }
        if (key.length < 6) return -1
        return (0..flat.length - key.length).firstOrNull { i -> key.indices.count { flat[i + it] != key[it] } <= 1 } ?: -1
    }

    /**
     * [frames] is what could be read in each picture, in order. A mark stays, so in a video it has to be there twice: once
     * can be a poster somebody walked past. The very end counts by itself, because that is where apps put their card.
     */
    fun inFrames(frames: List<List<String>>, video: Boolean): Kind? {
        val found = frames.map { lines -> lines.mapNotNull(::inLine) }
        for (kind in Kind.entries) {
            if (!video && found.any { kind in it }) return kind
            if (found.any { f -> f.count { it == kind } >= 3 } || found.count { kind in it } >= 2) return kind
        }
        return if (video && found.size > 1) found.last().firstOrNull() else null
    }
}

/**
 * Orbit only takes what people made themselves. This looks at a photo or video on the phone, before anything is uploaded.
 * First what takes no time, its name and what is written in it, then the picture.
 *
 * It finds marks, credits and downloads. It can't know that a clean copy without any of them is somebody else's, and a
 * modified app could skip it. For those there are reports.
 */
internal object WatermarkCheck {
    sealed interface Result {
        object Clear : Result
        data class Blocked(val kind: OriginSigns.Kind) : Result {
            /** Never names an app or a library. */
            val why: String get() = when (kind) {
                OriginSigns.Kind.App -> "It carries another app's mark. Use the original, without the mark."
                OriginSigns.Kind.Stock -> "It looks like stock. Orbit is for photos and videos you made yourself."
            }
        }
    }

    /** Where in the video to look. A mark can hop between corners, and an end card comes at the very end. */
    private val sampleAt = listOf(0.5f, 0.12f, 0.88f, 0.25f, 0.75f, 0.02f, 0.38f, 0.62f)
    private const val ENDS = 384 * 1024
    private val one = Mutex()
    private val known = object : LinkedHashMap<String, Result>() { override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Result>?) = size > 30 }

    /** Asked when a file is chosen and again when it is posted. The answer is only worked out once. */
    suspend fun scan(context: Context, uri: Uri): Result = one.withLock {
        known[uri.toString()] ?: look(context, uri).also { known[uri.toString()] = it }
    }

    private suspend fun look(context: Context, uri: Uri): Result = withContext(Dispatchers.Default) {
        quick(context, uri)?.let { return@withContext Result.Blocked(it) }
        val photo = withContext(Dispatchers.IO) { isPhoto(context, uri) }
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val kind = if (photo) {
                val picture = withContext(Dispatchers.IO) { photoOf(context, uri) }
                picture?.let { OriginSigns.inFrames(listOf(recognize(recognizer, it)), video = false) }
            } else inVideo(context, uri, recognizer)
            if (kind == null) Result.Clear else Result.Blocked(kind)
        } finally {
            recognizer.close()
        }
    }

    /** Not every app that hands over a file says what it is. Then the file itself is asked, or a photo would be taken for a video and never looked at. */
    internal fun isPhoto(context: Context, uri: Uri): Boolean {
        runCatching { context.contentResolver.getType(uri) }.getOrNull()?.let { if (it.startsWith("image/")) return true; if (it.startsWith("video/")) return false }
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, size) } }
        return size.outWidth > 0
    }

    /** Its name and what is written at both ends of it, which is where credits are kept. */
    private suspend fun quick(context: Context, uri: Uri): OriginSigns.Kind? = withContext(Dispatchers.IO) {
        runCatching { nameOf(context, uri)?.let(OriginSigns::inName) }.getOrNull() ?: runCatching { OriginSigns.inFile(ends(context, uri)) }.getOrNull()
    }

    private fun ends(context: Context, uri: Uri): ByteArray = context.contentResolver.openAssetFileDescriptor(uri, "r")!!.use { fd ->
        val size = fd.length
        fd.createInputStream().use { input ->
            val first = input.readUpTo(ENDS)
            if (size <= ENDS) return first
            val skip = size - ENDS - first.size
            if (skip > 0) { var left = skip; while (left > 0) { val n = input.skip(left); if (n <= 0) break; left -= n } }
            first + input.readUpTo(ENDS)
        }
    }

    private fun java.io.InputStream.readUpTo(most: Int): ByteArray {
        val all = ByteArray(most); var n = 0
        while (n < most) { val got = read(all, n, most - n); if (got < 0) break; n += got }
        return all.copyOf(n)
    }

    private suspend fun inVideo(context: Context, uri: Uri, recognizer: TextRecognizer): OriginSigns.Kind? {
        val retriever = MediaMetadataRetriever()
        try {
            withContext(Dispatchers.IO) { retriever.setDataSource(context, uri) }
            val length = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            suspend fun read(ms: Long): List<String>? = withContext(Dispatchers.IO) { retriever.getFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) }?.let { recognize(recognizer, shrink(it, 1280)) }
            if (length <= 0) return read(0)?.let { OriginSigns.inFrames(listOf(it), video = false) }
            val end = read(maxOf(0L, length - 300)) ?: emptyList()
            OriginSigns.inFrames(listOf(emptyList(), end), video = true)?.let { return it }
            val seen = ArrayList<List<String>>()
            for (at in sampleAt) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                read((length * at).toLong())?.let { seen += it }
                // As soon as it is sure, so nobody waits for the rest.
                OriginSigns.inFrames(seen + listOf(emptyList()), video = true)?.let { return it }
            }
            return null
        } finally {
            retriever.release()
        }
    }

    private fun nameOf(context: Context, uri: Uri): String? = if (uri.scheme == "file") uri.lastPathSegment else
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null }

    private fun photoOf(context: Context, uri: Uri): Bitmap? {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, size) }
        if (size.outWidth <= 0) return null
        return context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = PhotoFiles.sample(size.outWidth, size.outHeight, 1600) }) }?.let { shrink(it, 1600) }
    }

    private fun shrink(src: Bitmap, maxSide: Int): Bitmap {
        val longest = maxOf(src.width, src.height)
        if (longest <= maxSide) return src
        val k = maxSide.toFloat() / longest
        return Bitmap.createScaledBitmap(src, (src.width * k).toInt().coerceAtLeast(1), (src.height * k).toInt().coerceAtLeast(1), true)
    }

    private suspend fun recognize(recognizer: TextRecognizer, bitmap: Bitmap): List<String> =
        suspendCancellableCoroutine { cont ->
            recognizer.process(InputImage.fromBitmap(bitmap, 0))
                .addOnSuccessListener { text -> cont.resume(text.textBlocks.flatMap { b -> b.lines.map { it.text } }) }
                .addOnFailureListener { cont.resumeWithException(it) }
        }
}

/** What the posting screen goes by. Null while it is still looking. */
@Composable
internal fun rememberOrigin(state: OrbitState, uri: Uri): WatermarkCheck.Result? {
    val context = LocalContext.current
    // Orbit made a text post itself, and photos were looked at one by one when they were chosen.
    val ours = state.words != null || state.fromPhotos
    val scan by produceState<WatermarkCheck.Result?>(null, uri) {
        value = if (ours) WatermarkCheck.Result.Clear else try { WatermarkCheck.scan(context, uri) } catch (e: CancellationException) { throw e } catch (_: Exception) { WatermarkCheck.Result.Clear }
    }
    return scan
}

/** Looks at a video as soon as it is chosen, so nobody edits one they can't post. */
@Composable
internal fun OriginGuard(state: OrbitState, uri: Uri) {
    val context = LocalContext.current
    var blocked by remember(uri) { mutableStateOf<WatermarkCheck.Result.Blocked?>(null) }
    LaunchedEffect(uri) {
        blocked = try { WatermarkCheck.scan(context, uri) as? WatermarkCheck.Result.Blocked } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    }
    blocked?.let { b ->
        AlertDialog(
            onDismissRequest = { state.dropPicked() }, containerColor = OrbitVoid,
            title = { Text("This video can't be posted", color = OrbitBone, fontSize = OrbitType.section, fontWeight = FontWeight.Bold) },
            text = { Text(b.why, color = OrbitBone.copy(alpha = OrbitAlpha.muted), fontSize = OrbitType.body) },
            confirmButton = { TextButton(onClick = { state.dropPicked() }) { Text("Choose another", color = OrbitBone, fontWeight = FontWeight.Bold) } }
        )
    }
}
