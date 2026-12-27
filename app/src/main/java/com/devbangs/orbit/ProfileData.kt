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
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** The signed-in person's profile on the server: details, photo, cover and pinned videos. */
internal object ProfileData {
    private fun call(method: String, path: String, token: String?, type: String?, body: ByteArray?, headers: Map<String, String> = emptyMap()): String? {
        val (code, text) = Session.call(method, path, token, type, body, headers)
        return text.takeIf { code in 200..299 }
    }

    private fun authed(c: Context, method: String, path: String, type: String?, body: ByteArray?, headers: Map<String, String> = emptyMap()): Pair<Int, String> =
        Session.authedCall(c, method, path, type, body, headers)

    /** Access tokens last an hour, so each change starts by renewing the sign-in when needed. */
    private fun session(c: Context): Session.Info? = Session.ensure(c)

    suspend fun fetch(username: String, token: String? = null): JSONObject? = withContext(Dispatchers.IO) {
        val path = orbitProfileByUsernamePath(Uri.encode(username))
        call("GET", path, token, null, null)?.let { text -> runCatching { JSONArray(text).optJSONObject(0) }.getOrNull() }
    }

    /** Your profile, by account first and by username second. Null offline. Safe to call from the main thread. */
    suspend fun fetchMineOrPublic(c: Context, username: String): JSONObject? = withContext(Dispatchers.IO) {
        fetchMine(c) ?: fetch(username, session(c)?.token)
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
            url.takeIf { patch(c, s, JSONObject().put("${column}_url", url)) }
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

@Composable
internal fun RemotePicture(url: String, modifier: Modifier = Modifier) {
    val picture by produceState<Bitmap?>(pictureCache.get(url), url) {
        value = pictureCache.get(url) ?: withContext(Dispatchers.IO) {
            runCatching { URL(url).openStream().use { BitmapFactory.decodeStream(it) } }.getOrNull()
        }?.also { pictureCache.put(url, it) }
    }
    picture?.let { Image(it.asImageBitmap(), null, modifier, contentScale = ContentScale.Crop) }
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

    suspend fun refresh(handle: String) {
        if (System.currentTimeMillis() - (checked[handle] ?: 0L) < 300_000) return
        val p = ProfileData.fetch(handle) ?: return
        set(handle, if (p.isNull("avatar_url")) "" else p.optString("avatar_url"))
    }
}

/** Draws a person's photo over whatever is behind it (their initial), if they have one. */
@Composable
internal fun AvatarPhoto(handle: String, modifier: Modifier = Modifier) {
    LaunchedEffect(handle) { Avatars.refresh(handle) }
    val url = Avatars.url(handle)
    if (url.isNotBlank()) RemotePicture(url, modifier)
}
