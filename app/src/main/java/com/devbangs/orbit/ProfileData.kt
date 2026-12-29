package com.devbangs.orbit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** The signed-in person's profile on the server: details, photo, cover and pinned videos. */
internal object ProfileData {
    private fun authed(c: Context, method: String, path: String, type: String?, body: ByteArray?, headers: Map<String, String> = emptyMap()): Pair<Int, String> =
        Session.authedCall(c, method, path, type, body, headers)

    /** Access tokens last an hour, so each change starts by renewing the sign-in when needed. */
    private fun session(c: Context): Session.Info? = Session.ensure(c)

    /** Anybody's public details. With [c] the answer is kept, and is what you get when the server can't be reached. */
    suspend fun fetch(username: String, token: String? = null, c: Context? = null): JSONObject? = withContext(Dispatchers.IO) {
        val path = orbitProfileByUsernamePath(Uri.encode(username))
        val (code, text) = if (Net.offline) 0 to "" else Session.call("GET", path, token, null, null)
        val body = when {
            code in 200..299 -> text.also { if (c != null) Kept.keepAnswer(c, Session.userId(c), path, it) }
            code == 0 -> c?.let { Kept.answer(it, Session.userId(it), path) }
            else -> null
        }
        body?.let { runCatching { JSONArray(it).optJSONObject(0) }.getOrNull() }
    }

    /** What was kept of them, without asking anyone. */
    fun kept(c: Context, username: String): JSONObject? =
        Kept.answer(c, Session.userId(c), orbitProfileByUsernamePath(Uri.encode(username)))?.let { runCatching { JSONArray(it).optJSONObject(0) }.getOrNull() }

    /** Your profile, by account first and by username second. Null offline. Safe to call from the main thread. */
    suspend fun fetchMineOrPublic(c: Context, username: String): JSONObject? = withContext(Dispatchers.IO) {
        fetchMine(c) ?: fetch(username, session(c)?.token, c)
    }

    suspend fun fetchMine(c: Context): JSONObject? = withContext(Dispatchers.IO) {
        val s = session(c) ?: return@withContext null
        val path = orbitProfileByIdPath(s.id)
        val (code, text) = authed(c, "GET", path, null, null)
        text.takeIf { code in 200..299 }?.let { body -> runCatching { JSONArray(body).optJSONObject(0) }.getOrNull() }
    }

    private fun patch(c: Context, s: Session.Info, changes: JSONObject): Boolean {
        val (code, text) = authed(
            c, "PATCH", orbitProfilePatchPath(s.id), "application/json",
            changes.toString().toByteArray(), mapOf("Prefer" to "return=representation")
        )
        return code in 200..299 && JSONArray(text).length() == 1
    }

    suspend fun save(c: Context, changes: JSONObject): Boolean = withContext(Dispatchers.IO) {
        runCatching { session(c)?.let { patch(c, it, changes) } ?: false }.getOrDefault(false)
    }

    /** Uploads the cropped picture to the owner's folder and returns its address. */
    suspend fun upload(c: Context, bitmap: Bitmap, column: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val jpeg = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
            val s = session(c) ?: return@runCatching null
            val path = Session.profileStoragePath(s.id, column)
            val uploaded = authed(c, "POST", "storage/v1/object/$path", "image/jpeg", jpeg, mapOf("x-upsert" to "true"))
            if (uploaded.first !in 200..299) return@runCatching null
            // The version number makes phones fetch the new picture instead of a cached one.
            val url = "${BuildConfig.SUPABASE_URL}/storage/v1/object/public/$path?v=${System.currentTimeMillis()}"
            // It is here already, so it is never downloaded again.
            url.takeIf { patch(c, s, JSONObject().put("${column}_url", url)) }?.also { Kept.keepPicture(c, it, jpeg) }
        }.getOrNull()
    }

    /**
     * For someone with no photo yet: copies their Google account picture into Orbit and returns its address.
     * Null if they didn't sign in with Google or it couldn't be fetched. A photo they pick later replaces it.
     */
    suspend fun adoptGooglePhoto(c: Context): String? = withContext(Dispatchers.IO) {
        val bitmap = runCatching {
            val source = Session.refresh(c)?.googlePhoto.orEmpty().ifBlank { session(c)?.googlePhoto.orEmpty() }
            val address = URL(source.replace("=s96-c", "=s512-c"))
            if (address.protocol != "https" || !address.host.endsWith(".googleusercontent.com")) null
            else address.openStream().use { BitmapFactory.decodeStream(it) }
        }.getOrNull() ?: return@withContext null
        upload(c, bitmap, "avatar")
    }

    /** Reads the picked picture, shrunk so the longest side is about [maxSide]. */
    suspend fun load(c: Context, uri: Uri, maxSide: Int): Bitmap? = withContext(Dispatchers.IO) {
        runCatching { decode(c, uri, maxSide) }.getOrNull()
    }

    private fun decode(c: Context, uri: Uri, maxSide: Int): Bitmap? =
        if (Build.VERSION.SDK_INT >= 28) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, uri)) { d, info, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val scale = maxSide.toFloat() / maxOf(info.size.width, info.size.height)
                if (scale < 1f) d.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            c.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
            c.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
        }
}

// By size, not count: a list of people has far more than eight photos, and they flickered while scrolling.
private val pictureCache = object : android.util.LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 16).toInt()) {
    override fun sizeOf(key: String, value: Bitmap) = value.byteCount
}

/** A photo or cover from the network, read no larger than [widest] and kept on the phone. */
@Composable
internal fun RemotePicture(url: String, modifier: Modifier = Modifier, widest: Dp = OrbitPhoto.profile) {
    val app = LocalContext.current.applicationContext
    val pixels = with(LocalDensity.current) { widest.roundToPx() }
    val key = "$url@${Kept.sample(2048, pixels)}"
    // Asked again when the connection returns, so a photo that couldn't load doesn't stay a letter.
    // Everything before the version number is the same picture's place. While a new version loads, the last one stays. In any
    // other place nothing stays, or somebody would wear somebody else's face.
    var picture by remember(url.substringBefore("?v=")) { mutableStateOf<Pair<String, Bitmap>?>(null) }
    val ready = HeldPictures.of(url) ?: pictureCache.get(key)
    LaunchedEffect(key, Net.returns) {
        if (picture?.first == key) return@LaunchedEffect
        val now = HeldPictures.of(url) ?: pictureCache.get(key) ?: withContext(Dispatchers.IO) { Kept.fetchPicture(app, url, pixels) }?.also { pictureCache.put(key, it) }
        if (now != null) picture = key to now
    }
    (ready ?: picture?.second)?.let { Image(remember(it) { it.asImageBitmap() }, null, modifier, contentScale = ContentScale.Crop) }
}

/** Other people's photos, looked up by username and remembered for five minutes. */
internal object Avatars {
    private val urls = mutableStateMapOf<String, String>()
    private val checked = HashMap<String, Long>()

    fun url(handle: String): String = urls[handle].orEmpty()

    fun set(handle: String, url: String) {
        urls[handle] = url
        checked[handle] = System.currentTimeMillis()
    }

    /** Asks again the next time they are seen. */
    fun forget(handle: String) { urls.remove(handle); checked.remove(handle) }

    suspend fun refresh(c: Context, handle: String) {
        if (handle.isBlank() || System.currentTimeMillis() - (checked[handle] ?: 0L) < 300_000) return
        fun address(p: JSONObject) = if (p.isNull("avatar_url")) "" else p.optString("avatar_url")
        // The photo from last time shows at once. The server is asked after.
        if (handle !in urls) withContext(Dispatchers.IO) { ProfileData.kept(c, handle) }?.let { urls[handle] = address(it) }
        if (Net.offline) return
        val before = urls[handle]
        val now = address(ProfileData.fetch(handle, c = c) ?: return)
        // A photo chosen while the server was answering is newer than its answer.
        if (urls[handle] == before) set(handle, now)
    }
}

/** Draws a person's photo over whatever is behind it (their initial), if they have one. */
@Composable
internal fun AvatarPhoto(handle: String, modifier: Modifier = Modifier) {
    val app = LocalContext.current.applicationContext
    LaunchedEffect(handle, Net.returns) { Avatars.refresh(app, handle) }
    val url = Avatars.url(handle)
    if (url.isNotBlank()) RemotePicture(url, modifier)
}
