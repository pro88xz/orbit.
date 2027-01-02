package com.devbangs.orbit

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Base64
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/** The same picture is on a stock site. Its maker can say it is theirs, and then a person looks at it. */
internal class StockFound : UploadException("The same picture is on a stock site. Orbit is for photos and videos you made yourself.")

/**
 * Compares a post with the web before it is uploaded, so a refused one costs nobody their data. What Orbit's own camera
 * took is never sent. Whether this happens at all is decided on the server. When it can't be asked, the post goes ahead.
 */
internal class Originals(private val server: Server = Live) {
    /** What is asked of the server. */
    interface Server {
        suspend fun on(c: Context): Boolean
        suspend fun check(c: Context, stills: List<String>, visibility: String): Pair<String?, Boolean>?
    }
    private object Live : Server {
        override suspend fun on(c: Context) = SupabaseApi.originalsOn(c)
        override suspend fun check(c: Context, stills: List<String>, visibility: String) = SupabaseApi.checkOriginals(c, stills, visibility)
    }

    /** What the server gave for the pictures last sent, and which pictures those were. */
    var check: String? = null
        private set
    private var about = ""
    private var stock = false
    /** The maker pressed "This is mine". */
    var mine by mutableStateOf(false)
        private set
    /** Offered while the last answer was stock. */
    var canClaim by mutableStateOf(false)
        private set
    /** The question shown the first time, before anything is sent. */
    var telling by mutableStateOf<CompletableDeferred<Boolean>?>(null)
        private set

    fun claim() { mine = true; canClaim = false }

    /** Returns when the post may be uploaded. Throws [StockFound] when it may not. */
    suspend fun pass(context: Context, state: OrbitState, uri: Uri, visibility: String) {
        val key = "${state.photos?.photos?.map { it.file }}|$uri|$visibility"
        if (key != about) { about = key; check = null; mine = false; stock = false }
        canClaim = false
        if (stock) { if (mine) return; canClaim = true; throw StockFound() }
        if (check != null || !needed(state) || !server.on(context)) return
        val prefs = context.getSharedPreferences("orbit", Context.MODE_PRIVATE)
        if (!prefs.getBoolean(TOLD, false)) {
            val asked = CompletableDeferred<Boolean>().also { telling = it }
            val yes = try { asked.await() } finally { telling = null }
            if (!yes) throw UploadException("Nothing was posted.")
            prefs.edit().putBoolean(TOLD, true).apply()
        }
        val stills = try { withContext(Dispatchers.IO) { stills(context, state, uri) } } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
        if (stills.isEmpty()) return
        val answer = server.check(context, stills, visibility) ?: return
        check = answer.first
        stock = answer.second
        if (stock) { canClaim = true; throw StockFound() }
    }

    companion object {
        private const val TOLD = "knows_web_check"
        private const val SIDE = 640

        /** Text posts and what Orbit's camera recorded can't be stock. */
        fun needed(state: OrbitState): Boolean = when {
            state.words != null || state.ownRecording -> false
            state.photos != null -> state.photos!!.photos.any { !it.taken }
            else -> true
        }

        /** Whole pictures without words or looks on them, because that is how the web knows them. */
        fun stills(context: Context, state: OrbitState, uri: Uri): List<String> {
            val photos = state.photos; val clips = state.layout?.clips?.filterNotNull()
            val all = when {
                photos != null -> photos.photos.asSequence().filter { !it.taken }.distinctBy { it.file }.mapNotNull { PhotoFiles.read(context, it, SIDE) }
                clips != null -> clips.asSequence().flatMap { frames(context, Uri.parse(it.uri), listOf(0.3f, 0.7f)) }
                else -> frames(context, uri, listOf(0.2f, 0.5f, 0.8f)).asSequence()
            }
            return all.filter { !empty(it) }.map(::small).take(10).toList()
        }

        private fun frames(context: Context, uri: Uri, at: List<Float>): List<Bitmap> {
            val r = MediaMetadataRetriever()
            try {
                r.setDataSource(context, uri)
                val ms = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                return at.mapNotNull { r.getFrameAtTime((ms * it).toLong() * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) }
            } finally { r.release() }
        }

        /** Black, or one plain colour. The web is full of those, and they are nobody's. */
        fun empty(b: Bitmap): Boolean {
            val s = Bitmap.createScaledBitmap(b, 16, 16, true); var low = 255; var high = 0
            for (x in 0 until 16) for (y in 0 until 16) s.getPixel(x, y).let { p -> val l = (android.graphics.Color.red(p) * 3 + android.graphics.Color.green(p) * 6 + android.graphics.Color.blue(p)) / 10; low = minOf(low, l); high = maxOf(high, l) }
            return high - low < 16
        }

        fun small(b: Bitmap): String {
            val k = minOf(1f, SIDE.toFloat() / maxOf(b.width, b.height))
            val s = if (k < 1f) Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true) else b
            // A photo in full detail can still be large at this size. The server takes 300 KB.
            for (quality in listOf(82, 60, 35)) ByteArrayOutputStream().also { s.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray().let { if (it.size <= 290_000 || quality == 35) return Base64.encodeToString(it, Base64.NO_WRAP) }
            error("never")
        }

        fun ask(stills: List<String>, visibility: String): JSONObject = JSONObject().put("stills", JSONArray(stills)).put("visibility", visibility)
    }
}

/** Under the reason a post was refused, and the question before the first check. */
@Composable
internal fun OriginalsAsk(o: Originals, onMine: () -> Unit) {
    if (o.canClaim) Column(Modifier.padding(top = OrbitSpace.xs)) {
        OrbitButton("This is mine", role = ButtonRole.Quiet, size = ButtonSize.Small) { o.claim(); onMine() }
        Text("A person looks at it first. Nobody else can see it until then.", color = OrbitTheme.colors.muted, fontSize = OrbitType.label, modifier = Modifier.padding(top = OrbitSpace.xxs))
    }
    val asked = o.telling ?: return
    AlertDialog(
        onDismissRequest = { asked.complete(false) }, containerColor = OrbitVoid,
        title = { Text("Only originals on Orbit", color = OrbitBone, fontSize = OrbitType.section, fontWeight = FontWeight.Bold) },
        text = {
            Text(
                "Before you post, Orbit now checks that your photos and videos aren't stock. A few small pictures go to Google, which looks for the same ones on the web. Google isn't told who you are and doesn't keep them. What you take with Orbit's camera isn't sent.",
                color = OrbitBone.copy(alpha = OrbitAlpha.muted), fontSize = OrbitType.body
            )
        },
        confirmButton = { TextButton(onClick = { asked.complete(true) }) { Text("Post", color = OrbitBone, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = { asked.complete(false) }) { Text("Not now", color = OrbitBone, fontWeight = FontWeight.Bold) } }
    )
}
